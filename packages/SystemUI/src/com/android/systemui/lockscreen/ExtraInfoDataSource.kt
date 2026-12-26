/* SPDX-License-Identifier: Apache-2.0 */
package com.android.systemui.lockscreen

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.usage.NetworkStatsManager
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerExecutor
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.view.KeyEvent
import com.android.internal.util.lunaris.OmniJawsClient
import com.android.settingslib.bluetooth.BluetoothUtils
import com.android.settingslib.bluetooth.CachedBluetoothDevice
import com.android.systemui.media.NotificationMediaManager
import com.android.systemui.statusbar.phone.LyricsFetcher
import com.android.systemui.statusbar.policy.BluetoothController
import java.io.File
import java.util.Calendar
import org.lunaris.extrainfowidgets.InfoBluetooth
import org.lunaris.extrainfowidgets.InfoData
import org.lunaris.extrainfowidgets.InfoWeather
import org.lunaris.extrainfowidgets.InfoWidget

internal class ExtraInfoDataSource(
    private val context: Context,
    private val userId: Int,
    widgets: List<InfoWidget>,
    private val bluetooth: BluetoothController,
    private val onData: (InfoData) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("ExtraInfoWidgets")
    private lateinit var worker: Handler
    @Volatile private var running = false
    @Volatile private var awake = false
    private var stepsAvailable = false
    private var current = InfoData()
    private var observedMedia: MediaController? = null
    private val mediaSessions = context.getSystemService(MediaSessionManager::class.java)

    private data class ArtworkKey(
        val mediaId: String?,
        val title: String?,
        val artist: String?,
        val album: String?,
        val uris: List<Uri>,
    )

    private var artworkKey: ArtworkKey? = null
    private var artwork: Bitmap? = null
    private val mediaCallback =
        object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                if (!running || !awake) return
                clearArtwork()
                current = withMetadata(current, metadata)
                publish()
                refresh()
            }

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                if (!running || !awake) return
                val isPlaying =
                    state?.let { NotificationMediaManager.isPlayingState(it.state) } ?: false
                current = withMetadata(current, observedMedia?.metadata).copy(playing = isPlaying)
                publish()
                refresh()
            }

            override fun onSessionDestroyed() {
                observedMedia?.unregisterCallback(this)
                observedMedia = null
                clearArtwork()
                current = withMetadata(current, null).copy(playing = false)
                publish()
                refresh()
            }
        }
    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            updateMediaController(controllers.orEmpty())
        }
    private var slowUpdate = 0L
    private val types =
        widgets
            .flatMap { widget ->
                widget.design.getJSONArray("layers").let { layers ->
                    (0 until layers.length()).map { layers.getJSONObject(it).getString("type") }
                }
            }
            .toSet()
    private val needsMedia =
        types.any { it.startsWith("MEDIA_") } ||
            widgets.any { widget ->
                val layers = widget.design.getJSONArray("layers")
                (0 until layers.length()).any {
                    layers.getJSONObject(it).optString("tile").startsWith("MEDIA")
                }
            }
    private val needsWeather = types.any { it.startsWith("WEATHER_") }
    private val needsLyrics = types.any { it.startsWith("LYRIC_") }
    private val lyricsFetcher by lazy { LyricsFetcher.getInstance(context) }
    @Volatile private var lyricsRegistered = false
    private val lyricsCallback =
        object : LyricsFetcher.Callback {
            override fun onLyricPosition(
                lines: List<LyricsFetcher.LyricLine>,
                index: Int,
                advance: Boolean,
            ) {
                setLyrics(
                    lines.isNotEmpty(),
                    lines.getOrNull(index)?.text,
                    if (index >= 0) lines.getOrNull(index + 1)?.text else null,
                )
            }

            override fun onPlainLyricsAvailable(plainLyrics: String) = setLyrics(false, null, null)

            override fun onLyricsCleared() = setLyrics(false, null, null)
        }
    private val needsBluetooth =
        types.any { it.startsWith("BT_DEVICE_") } ||
            widgets.any { widget ->
                val layers = widget.design.getJSONArray("layers")
                (0 until layers.length()).any {
                    layers.getJSONObject(it).optString("format") == "bluetooth"
                }
            }
    private val needsBluetoothImage = "BT_DEVICE_IMAGE" in types
    private val needsCpu =
        "CPU_USAGE" in types ||
            widgets.any { widget ->
                val layers = widget.design.getJSONArray("layers")
                (0 until layers.length()).any {
                    layers.getJSONObject(it).optString("format") == "cpu"
                }
            }
    private val needsRam =
        "RAM_USAGE" in types ||
            widgets.any { widget ->
                val layers = widget.design.getJSONArray("layers")
                (0 until layers.length()).any {
                    layers.getJSONObject(it).optString("format") == "ram"
                }
            }
    private val activityManager by lazy {
        context.getSystemService(ActivityManager::class.java)
    }
    private val memoryInfo by lazy { ActivityManager.MemoryInfo() }
    private val procStat = File("/proc/stat")
    private val whitespace = Regex("\\s+")
    private var lastCpuTotal = 0L
    private var lastCpuIdle = 0L
    private val cpuMaxFreqs: LongArray by lazy {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        LongArray(cores) { core ->
            runCatching {
                    File("/sys/devices/system/cpu/cpu$core/cpufreq/cpuinfo_max_freq")
                        .readText()
                        .trim()
                        .toLong()
                }
                .getOrDefault(0L)
        }
    }
    private val cpuCurFreqFiles: Array<File> by lazy {
        Array(cpuMaxFreqs.size) { core ->
            File("/sys/devices/system/cpu/cpu$core/cpufreq/scaling_cur_freq")
        }
    }
    private val statsUpdate =
        object : Runnable {
            override fun run() {
                if (!running || !awake || (!needsCpu && !needsRam)) return
                val nextCpu = if (needsCpu) readCpu() else current.cpu
                val nextRam = if (needsRam) readRam() else current.ram
                if (nextCpu != current.cpu || nextRam != current.ram) {
                    current = current.copy(cpu = nextCpu, ram = nextRam)
                    publish()
                }
                worker.postDelayed(this, 2000L)
            }
        }
    private var lastBluetoothName: String? = null
    private var lastBluetoothDevice: BluetoothDevice? = null
    private var bluetoothImageDevice: BluetoothDevice? = null
    private var bluetoothImageUri: Uri? = null
    private var bluetoothImage: Bitmap? = null
    private val bluetoothUpdate = Runnable {
        if (running) {
            current = current.copy(bluetooth = readBluetooth())
            publish()
        }
    }
    private var weatherObserved = false
    private val weatherClient by lazy { OmniJawsClient() }
    private val weatherUpdate = Runnable {
        if (running) {
            current = withWeather(current)
            publish()
        }
    }
    private val weatherObserver =
        object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                refreshWeather()
            }
        }
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val stepsListener =
        object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

            override fun onSensorChanged(event: SensorEvent) {
                if (!running) return
                val counter = event.values.firstOrNull()?.toInt() ?: return
                current = current.copy(steps = DailySteps.record(context, userId, counter))
                publish()
            }
        }
    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!running) return
                if (intent.action == Intent.ACTION_USER_UNLOCKED) {
                    observeWeather()
                    refreshWeather()
                }
                if (
                    intent.action == OmniJawsClient.WEATHER_UPDATE ||
                        intent.action == OmniJawsClient.WEATHER_ERROR
                ) {
                    refreshWeather()
                    return
                }
                worker.post {
                    if (intent.action == Intent.ACTION_USER_UNLOCKED) clearArtwork()
                    if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                        current = withBattery(current, intent)
                        publish()
                    } else {
                        if (types.any { it.startsWith("ALARM_") }) {
                            current = withAlarm(current)
                            publish()
                        }
                        slowUpdate = 0
                        refresh()
                    }
                }
            }
        }
    private val update =
        object : Runnable {
            override fun run() {
                if (!running || !awake) return
                current = runCatching { read() }.getOrDefault(current)
                publish()
                worker.postDelayed(this, 5000)
            }
        }

    fun start() {
        if (running) return
        running = true
        thread.start()
        worker = Handler(thread.looper)
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_USER_UNLOCKED)
                addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
                if (needsWeather) {
                    addAction(OmniJawsClient.WEATHER_UPDATE)
                    addAction(OmniJawsClient.WEATHER_ERROR)
                }
            }
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        if (needsWeather) {
            observeWeather()
            refreshWeather()
        }
        if ("STEPS" in types) {
            worker.post {
                if (!running) return@post
                stepsAvailable =
                    runCatching {
                            sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)?.let {
                                sensorManager.registerListener(
                                    stepsListener,
                                    it,
                                    SensorManager.SENSOR_DELAY_NORMAL,
                                    60_000_000,
                                    worker,
                                )
                            } ?: false
                        }
                        .getOrDefault(false)
                current =
                    current.copy(
                        steps = if (stepsAvailable) DailySteps.today(context, userId) else null
                    )
            }
        }
        refreshBluetooth()
        if (needsMedia) {
            runCatching {
                mediaSessions?.addOnActiveSessionsChangedListener(
                    null,
                    UserHandle.of(userId),
                    HandlerExecutor(worker),
                    sessionsListener,
                )
            }
        }
        updateLyrics()
        refresh()
    }

    fun setAwake(value: Boolean) {
        val waking = value && !awake
        awake = value
        updateLyrics()
        if (running) {
            if (waking) {
                observeWeather()
                refreshWeather()
            }
            worker.post {
                worker.removeCallbacks(update)
                worker.removeCallbacks(statsUpdate)
                if (waking) {
                    clearArtwork()
                    lastCpuTotal = 0L
                    lastCpuIdle = 0L
                }
                if (running && awake) {
                    worker.post(update)
                    if (needsCpu || needsRam) worker.postDelayed(statsUpdate, 2000L)
                }
            }
        }
    }

    fun refresh() {
        if (!running || !awake) return
        worker.post {
            worker.removeCallbacks(update)
            if (running && awake) worker.post(update)
        }
    }

    fun refreshBluetooth() {
        if (!running || !needsBluetooth) return
        worker.removeCallbacks(bluetoothUpdate)
        worker.post(bluetoothUpdate)
    }

    fun stop() {
        if (!running) return
        running = false
        updateLyrics()
        context.unregisterReceiver(receiver)
        if (needsWeather) {
            runCatching { context.contentResolver.unregisterContentObserver(weatherObserver) }
            weatherObserved = false
        }
        if (needsMedia) {
            runCatching { mediaSessions?.removeOnActiveSessionsChangedListener(sessionsListener) }
        }
        worker.removeCallbacksAndMessages(null)
        worker.post {
            runCatching { sensorManager?.unregisterListener(stepsListener) }
            runCatching { observedMedia?.unregisterCallback(mediaCallback) }
            observedMedia = null
            clearArtwork()
            thread.quitSafely()
        }
    }

    private fun updateLyrics() {
        val register = needsLyrics && running && awake
        if (register == lyricsRegistered) return
        lyricsRegistered = register
        if (register) {
            lyricsFetcher.addCallback(lyricsCallback)
        } else {
            lyricsFetcher.removeCallback(lyricsCallback)
            setLyrics(false, null, null)
        }
    }

    private fun setLyrics(available: Boolean, line: String?, next: String?) {
        if (!running) return
        worker.post {
            if (!running) return@post
            val updated =
                current.copy(
                    lyrics = available && lyricsRegistered,
                    lyricLine = line?.takeIf { available },
                    lyricNext = next?.takeIf { available },
                )
            if (updated == current) return@post
            current = updated
            publish()
        }
    }

    private fun publish() {
        val snapshot = current
        main.post { if (running) onData(snapshot) }
    }

    private fun observeWeather() {
        if (!running || !needsWeather || weatherObserved) return
        weatherObserved =
            runCatching {
                    context.contentResolver.registerContentObserver(
                        OmniJawsClient.WEATHER_URI,
                        true,
                        weatherObserver,
                    )
                    context.contentResolver.registerContentObserver(
                        OmniJawsClient.SETTINGS_URI,
                        true,
                        weatherObserver,
                    )
                    true
                }
                .getOrElse {
                    runCatching {
                        context.contentResolver.unregisterContentObserver(weatherObserver)
                    }
                    false
                }
    }

    private fun refreshWeather() {
        if (!running || !needsWeather) return
        worker.removeCallbacks(weatherUpdate)
        worker.post(weatherUpdate)
    }

    private fun withWeather(base: InfoData): InfoData =
        runCatching {
                weatherClient.queryWeather(context)
                val weather = weatherClient.weatherInfo
                base.copy(
                    weather =
                        weather?.let {
                            InfoWeather(
                                temperature =
                                    it.temp
                                        ?.takeIf { value -> value.isNotBlank() && value != "-" }
                                        ?.let { value -> "$value${it.tempUnits.orEmpty()}" },
                                condition = it.condition,
                                conditionCode = it.conditionCode,
                                icon =
                                    weatherClient.getWeatherConditionImage(
                                        context,
                                        it.conditionCode,
                                    ),
                            )
                        }
                )
            }
            .getOrElse { base.copy(weather = null) }

    private fun withBattery(base: InfoData, intent: Intent): InfoData {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return base.copy(
            battery = level.takeIf { it >= 0 }?.let { (it * 100 / scale).coerceIn(0, 100) },
            charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
            temperature =
                if (intent.hasExtra(BatteryManager.EXTRA_TEMPERATURE))
                    intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10
                else null,
        )
    }

    private fun withAlarm(base: InfoData): InfoData {
        val alarm =
            runCatching {
                    context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime
                }
                .getOrNull()
        return base.copy(
            alarm = alarm,
            alarmText = alarm?.let { DateFormat.getTimeFormat(context).format(it) },
        )
    }

    private fun readBluetooth(): InfoBluetooth? =
        runCatching {
                if (!bluetooth.isBluetoothEnabled)
                    return@runCatching InfoBluetooth(
                        name = lastBluetoothName,
                        enabled = false,
                        image = bluetoothImage,
                    )
                val device =
                    bluetooth.connectedDevices
                        .filter { it.isConnected }
                        .maxByOrNull(::bluetoothPriority)
                        ?: return@runCatching InfoBluetooth(
                            name = lastBluetoothName ?: recentBluetoothName(),
                            image = readBluetoothImage(lastBluetoothDevice),
                        )
                val name = device.name.also { lastBluetoothName = it }
                val raw = device.device.also { lastBluetoothDevice = it }
                InfoBluetooth(
                    name = name,
                    connected = true,
                    battery = bluetoothBattery(device),
                    charging =
                        listOf(
                                BluetoothDevice.METADATA_MAIN_CHARGING,
                                BluetoothDevice.METADATA_UNTETHERED_LEFT_CHARGING,
                                BluetoothDevice.METADATA_UNTETHERED_RIGHT_CHARGING,
                            )
                            .any { BluetoothUtils.getBooleanMetaData(raw, it) },
                    image = readBluetoothImage(raw),
                )
            }
            .getOrNull()

    private fun readBluetoothImage(device: BluetoothDevice?): Bitmap? {
        if (!needsBluetoothImage) return null
        val uri =
            BluetoothUtils.getStringMetaData(device, BluetoothDevice.METADATA_MAIN_ICON)
                ?.takeIf(String::isNotBlank)
                ?.let(Uri::parse)
        if (uri == null && device == bluetoothImageDevice) return bluetoothImage
        bluetoothImageDevice = device
        if (uri != bluetoothImageUri || bluetoothImage == null) {
            bluetoothImageUri = uri
            bluetoothImage = uri?.let(::loadBluetoothImage)
        }
        return bluetoothImage
    }

    private fun loadBluetoothImage(uri: Uri): Bitmap? {
        if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        return loadBitmapFromUri(uri)?.also { it.setHasMipMap(true) }
    }

    private fun recentBluetoothName(): String? {
        val recent =
            context
                .getSystemService(BluetoothManager::class.java)
                ?.adapter
                ?.mostRecentlyConnectedDevices
                .orEmpty()
        val device =
            recent.firstOrNull {
                it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO
            } ?: recent.firstOrNull()
        lastBluetoothDevice = device
        return device?.let { it.alias ?: it.name }?.also { lastBluetoothName = it }
    }

    private fun bluetoothBattery(device: CachedBluetoothDevice): Int? {
        val raw = device.device
        fun meta(key: Int) = BluetoothUtils.getIntMetaData(raw, key).takeIf { it in 0..100 }
        if (
            BluetoothUtils.getBooleanMetaData(raw, BluetoothDevice.METADATA_IS_UNTETHERED_HEADSET)
        ) {
            val buds =
                listOfNotNull(
                    meta(BluetoothDevice.METADATA_UNTETHERED_LEFT_BATTERY),
                    meta(BluetoothDevice.METADATA_UNTETHERED_RIGHT_BATTERY),
                )
            (buds.minOrNull() ?: meta(BluetoothDevice.METADATA_UNTETHERED_CASE_BATTERY))?.let {
                return it
            }
        }
        return device.minBatteryLevelWithMemberDevices.takeIf { it in 0..100 }
            ?: meta(BluetoothDevice.METADATA_MAIN_BATTERY)
    }

    private fun bluetoothPriority(device: CachedBluetoothDevice): Int =
        when {
            device.isActiveDevice(BluetoothProfile.A2DP) ||
                device.isActiveDevice(BluetoothProfile.LE_AUDIO) ||
                device.isActiveDevice(BluetoothProfile.HEADSET) -> 3
            device.isConnectedA2dpDevice ||
                device.isConnectedLeAudioDevice ||
                device.isConnectedHfpDevice -> 2
            device.minBatteryLevelWithMemberDevices >= 0 -> 1
            else -> 0
        }

    private fun extractTitle(metadata: MediaMetadata?): String? =
        metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf { it.isNotBlank() }
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: metadata?.description?.title?.toString()?.takeIf { it.isNotBlank() }

    private fun extractArtist(metadata: MediaMetadata?): String? =
        metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.takeIf {
                it.isNotBlank()
            }
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.takeIf {
                it.isNotBlank()
            }
            ?: metadata?.description?.subtitle?.toString()?.takeIf { it.isNotBlank() }
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_AUTHOR)?.takeIf { it.isNotBlank() }
            ?: metadata?.getString(MediaMetadata.METADATA_KEY_COMPOSER)?.takeIf { it.isNotBlank() }

    private fun extractArt(metadata: MediaMetadata?): Bitmap? {
        if (metadata == null) {
            clearArtwork()
            return null
        }
        val direct =
            sequenceOf(
                    metadata.getBitmap(MediaMetadata.METADATA_KEY_ART),
                    metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART),
                    metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
                    metadata.description?.iconBitmap,
                )
                .filterNotNull()
                .firstOrNull { !it.isRecycled }
        if (direct != null) {
            clearArtwork()
            return direct
        }

        val uris =
            listOfNotNull(
                    metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI),
                    metadata.getString(MediaMetadata.METADATA_KEY_ART_URI),
                    metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI),
                    metadata.description?.iconUri?.toString(),
                )
                .filter { it.isNotBlank() }
                .mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
                .distinct()
        val key =
            ArtworkKey(
                metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
                extractTitle(metadata),
                extractArtist(metadata),
                metadata.getString(MediaMetadata.METADATA_KEY_ALBUM),
                uris,
            )
        if (key != artworkKey || artwork == null || artwork?.isRecycled == true) {
            artworkKey = key
            artwork = uris.firstNotNullOfOrNull(::loadBitmapFromUri)
        }
        return artwork
    }

    private fun clearArtwork() {
        artworkKey = null
        artwork = null
    }

    private fun loadBitmapFromUri(uri: Uri): Bitmap? =
        runCatching {
                if (
                    uri.scheme in
                        listOf(
                            ContentResolver.SCHEME_CONTENT,
                            ContentResolver.SCHEME_ANDROID_RESOURCE,
                            ContentResolver.SCHEME_FILE,
                        )
                ) {
                    ImageDecoder.decodeBitmap(
                        ImageDecoder.createSource(context.contentResolver, uri)
                    ) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val maxDim = 512
                        val width = info.size.width
                        val height = info.size.height
                        if (width > maxDim || height > maxDim) {
                            val scale = maxDim.toFloat() / maxOf(width, height)
                            decoder.setTargetSize(
                                (width * scale).toInt().coerceAtLeast(1),
                                (height * scale).toInt().coerceAtLeast(1),
                            )
                        }
                    }
                } else null
            }
            .getOrNull()

    private fun withMetadata(base: InfoData, metadata: MediaMetadata?): InfoData =
        base.copy(
            mediaTitle = extractTitle(metadata),
            mediaArtist = extractArtist(metadata),
            art = extractArt(metadata),
        )

    private fun read(): InfoData {
        var next = current
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        battery?.let { next = withBattery(next, it) }
        if ("STEPS" in types) {
            if (!stepsAvailable) next = next.copy(steps = null)
            else if (DailySteps.today(context, userId) == null) next = next.copy(steps = 0)
        }
        if (types.any { it.startsWith("ALARM_") }) next = withAlarm(next)
        if (needsBluetooth) next = next.copy(bluetooth = readBluetooth())
        if (needsCpu) next = next.copy(cpu = readCpu())
        if (needsRam) next = next.copy(ram = readRam())
        if (needsMedia) {
            val controller = mediaController()
            val isPlaying =
                controller?.playbackState?.let { NotificationMediaManager.isPlayingState(it.state) }
                    ?: false
            next = withMetadata(next, controller?.metadata).copy(playing = isPlaying)
        }
        val now = System.currentTimeMillis()
        if (now - slowUpdate >= 60_000 || now < slowUpdate) {
            slowUpdate = now
            if ("DATA_USAGE" in types)
                next =
                    next.copy(
                        usage =
                            runCatching {
                                    val start =
                                        Calendar.getInstance()
                                            .apply {
                                                set(Calendar.DAY_OF_MONTH, 1)
                                                set(Calendar.HOUR_OF_DAY, 0)
                                                set(Calendar.MINUTE, 0)
                                                set(Calendar.SECOND, 0)
                                                set(Calendar.MILLISECOND, 0)
                                            }
                                            .timeInMillis
                                    context
                                        .getSystemService(NetworkStatsManager::class.java)
                                        .querySummaryForDevice(
                                            ConnectivityManager.TYPE_MOBILE,
                                            null,
                                            start,
                                            now,
                                        )
                                        .let { it.rxBytes + it.txBytes }
                                }
                                .getOrNull()
                    )
            if (types.any { it.startsWith("EVENT_") }) {
                val event =
                    if (context.getSystemService(UserManager::class.java).isUserUnlocked)
                        nextEvent(now)
                    else null
                next = next.copy(eventTitle = event?.first, eventTime = event?.second)
            }
        }
        return next
    }

    private fun readRam(): Int? =
        runCatching {
                val am = activityManager ?: return null
                am.getMemoryInfo(memoryInfo)
                val total = memoryInfo.totalMem
                if (total <= 0L) return null
                (((total - memoryInfo.availMem) * 100L) / total).toInt().coerceIn(0, 100)
            }
            .getOrNull()

    private fun readCpu(): Int? {
        val stat = readCpuStat()
        if (stat != null) return stat
        return readCpuFreq()
    }

    private fun readCpuStat(): Int? =
        runCatching {
                val line = procStat.bufferedReader().use { it.readLine() } ?: return null
                if (!line.startsWith("cpu ")) return null
                val parts = line.trim().split(whitespace)
                if (parts.size < 5) return null
                val user = parts[1].toLong()
                val nice = parts[2].toLong()
                val system = parts[3].toLong()
                val idle = parts[4].toLong()
                val iowait = parts.getOrNull(5)?.toLongOrNull() ?: 0L
                val irq = parts.getOrNull(6)?.toLongOrNull() ?: 0L
                val softirq = parts.getOrNull(7)?.toLongOrNull() ?: 0L
                val steal = parts.getOrNull(8)?.toLongOrNull() ?: 0L
                val totalIdle = idle + iowait
                val total = user + nice + system + totalIdle + irq + softirq + steal
                val prevTotal = lastCpuTotal
                val prevIdle = lastCpuIdle
                lastCpuTotal = total
                lastCpuIdle = totalIdle
                if (prevTotal == 0L || total <= prevTotal) return null
                val deltaTotal = total - prevTotal
                val deltaIdle = (totalIdle - prevIdle).coerceAtLeast(0L)
                (((deltaTotal - deltaIdle) * 100L) / deltaTotal).toInt().coerceIn(0, 100)
            }
            .getOrNull()

    private fun readCpuFreq(): Int? =
        runCatching {
                var sum = 0L
                var count = 0
                for (core in cpuMaxFreqs.indices) {
                    val max = cpuMaxFreqs[core]
                    if (max <= 0L) continue
                    val cur =
                        runCatching { cpuCurFreqFiles[core].readText().trim().toLong() }.getOrNull()
                            ?: continue
                    sum += ((cur * 100L) / max).coerceIn(0L, 100L)
                    count++
                }
                if (count > 0) (sum / count).toInt().coerceIn(0, 100) else null
            }
            .getOrNull()

    private fun nextEvent(now: Long): Pair<String, String>? =
        runCatching {
                val uri =
                    CalendarContract.Instances.CONTENT_URI.buildUpon()
                        .apply {
                            ContentUris.appendId(this, now)
                            ContentUris.appendId(this, now + 7 * 86_400_000)
                        }
                        .build()
                context.contentResolver
                    .query(
                        uri,
                        arrayOf(
                            CalendarContract.Instances.TITLE,
                            CalendarContract.Instances.BEGIN,
                            CalendarContract.Instances.ALL_DAY,
                        ),
                        "${CalendarContract.Instances.VISIBLE}=1 AND ${CalendarContract.Instances.END}>? AND " +
                            "${CalendarContract.Instances.SELF_ATTENDEE_STATUS}!=?",
                        arrayOf(
                            now.toString(),
                            CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED.toString(),
                        ),
                        "${CalendarContract.Instances.BEGIN} ASC",
                    )
                    ?.use { cursor ->
                        if (!cursor.moveToFirst()) null
                        else {
                            val start = cursor.getLong(1)
                            val date =
                                DateFormat.getMediumDateFormat(context)
                                    .apply {
                                        if (cursor.getInt(2) == 1)
                                            timeZone = java.util.TimeZone.getTimeZone("UTC")
                                    }
                                    .format(start)
                            val time =
                                if (cursor.getInt(2) == 1) date
                                else "$date ${DateFormat.getTimeFormat(context).format(start)}"
                            cursor.getString(0) to time
                        }
                    }
            }
            .getOrNull()

    private fun updateMediaController(controllers: List<MediaController>? = null) {
        if (!running || !awake) return
        val controller = mediaController(controllers)
        val isPlaying =
            controller?.playbackState?.let { NotificationMediaManager.isPlayingState(it.state) }
                ?: false
        current = withMetadata(current, controller?.metadata).copy(playing = isPlaying)
        publish()
    }

    private fun mediaController(providedSessions: List<MediaController>? = null): MediaController? {
        val selected =
            runCatching {
                    val sessions =
                        providedSessions
                            ?: mediaSessions
                                ?.getActiveSessionsForUser(null, UserHandle.of(userId))
                                .orEmpty()

                    sessions.firstOrNull {
                        val s = it.playbackState?.state ?: 0
                        NotificationMediaManager.isPlayingState(s)
                    }
                        ?: sessions.firstOrNull {
                            it.playbackState?.state == PlaybackState.STATE_PAUSED
                        }
                        ?: sessions.firstOrNull()
                }
                .getOrNull()

        if (selected?.sessionToken != observedMedia?.sessionToken) {
            observedMedia?.unregisterCallback(mediaCallback)
            observedMedia = selected
            clearArtwork()
            selected?.registerCallback(mediaCallback, worker)
        }
        return observedMedia
    }

    fun mediaAction(action: String) {
        if (!running || !awake) return
        worker.post {
            runCatching {
                if (!running || !awake || ActivityManager.getCurrentUser() != userId) {
                    return@runCatching
                }
                val controller = mediaController()
                val state = controller?.playbackState
                val isPlaying =
                    state?.let { NotificationMediaManager.isPlayingState(it.state) } ?: false
                val keyCode =
                    when (action) {
                        "MEDIA_PREVIOUS" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        "MEDIA_NEXT" -> KeyEvent.KEYCODE_MEDIA_NEXT
                        "MEDIA" ->
                            when {
                                state == null -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                                isPlaying -> KeyEvent.KEYCODE_MEDIA_PAUSE
                                else -> KeyEvent.KEYCODE_MEDIA_PLAY
                            }
                        else -> return@runCatching
                    }
                val supportedAction =
                    when (keyCode) {
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        KeyEvent.KEYCODE_MEDIA_NEXT -> PlaybackState.ACTION_SKIP_TO_NEXT
                        KeyEvent.KEYCODE_MEDIA_PAUSE ->
                            PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
                        else -> PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE
                    }
                val handled =
                    controller != null &&
                        ((state?.actions ?: 0L) and supportedAction) != 0L &&
                        runCatching {
                                when (keyCode) {
                                    KeyEvent.KEYCODE_MEDIA_PREVIOUS ->
                                        controller.transportControls.skipToPrevious()
                                    KeyEvent.KEYCODE_MEDIA_NEXT ->
                                        controller.transportControls.skipToNext()
                                    KeyEvent.KEYCODE_MEDIA_PAUSE ->
                                        controller.transportControls.pause()
                                    else -> controller.transportControls.play()
                                }
                            }
                            .isSuccess
                if (!handled) {
                    dispatchMediaKey(controller, keyCode)
                }
            }
            refresh()
        }
    }

    private fun dispatchMediaKey(controller: MediaController?, keyCode: Int) {
        runCatching {
            if (!running || !awake || ActivityManager.getCurrentUser() != userId) return
            val sessions = mediaSessions ?: return
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
            val up = KeyEvent.changeAction(down, KeyEvent.ACTION_UP)
            if (
                controller != null &&
                    sessions.dispatchMediaKeyEventToSessionAsSystemService(
                        down,
                        controller.sessionToken,
                    )
            ) {
                sessions.dispatchMediaKeyEventToSessionAsSystemService(up, controller.sessionToken)
            } else {
                sessions.dispatchMediaKeyEventAsSystemService(down)
                sessions.dispatchMediaKeyEventAsSystemService(up)
            }
        }
    }
}
