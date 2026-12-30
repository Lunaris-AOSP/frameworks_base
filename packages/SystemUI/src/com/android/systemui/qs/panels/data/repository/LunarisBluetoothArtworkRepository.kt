/*
 * Copyright (C) 2024-2026 Lunaris AOSP
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.qs.panels.data.repository

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import com.android.settingslib.bluetooth.CachedBluetoothDevice
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.qs.panels.shared.model.LunarisQsBluetoothDeviceDetails
import com.android.systemui.qs.panels.shared.model.LunarisQsBluetoothPart
import com.android.systemui.statusbar.policy.BluetoothController
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

@SysUISingleton
class LunarisBluetoothArtworkRepository
@Inject
constructor(
    @Application private val context: Context,
    private val bluetoothController: BluetoothController,
    @Application applicationScope: CoroutineScope,
    @Main mainDispatcher: CoroutineDispatcher,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) {
    private data class DeviceRequest(
        val cachedDevice: CachedBluetoothDevice?,
        val mainIconRevision: Int,
        val leftIconRevision: Int,
        val rightIconRevision: Int,
        val caseIconRevision: Int,
        val batteryRevision: Int,
    )

    private data class ArtworkCacheKey(
        val metadataKey: Int,
        val uri: Uri,
        val revision: Int,
    )

    private fun selectDevice(devices: List<CachedBluetoothDevice>): CachedBluetoothDevice? {
        if (devices.isEmpty()) return null
        if (devices.size == 1) return devices[0]
        return devices.firstOrNull {
            it.isActiveDevice(BluetoothProfile.LE_AUDIO) ||
                it.isActiveDevice(BluetoothProfile.A2DP)
        } ?: devices.firstOrNull {
            it.isActiveDevice(BluetoothProfile.HEARING_AID) ||
                it.isActiveDevice(BluetoothProfile.HEADSET)
        } ?: devices[0]
    }

    private val requests =
        conflatedCallbackFlow<DeviceRequest> {
            var observedDevice: CachedBluetoothDevice? = null
            var mainIconRevision = 0
            var leftIconRevision = 0
            var rightIconRevision = 0
            var caseIconRevision = 0
            var batteryRevision = 0
            var listening = true

            fun sendRequest() {
                trySend(
                    DeviceRequest(
                        cachedDevice = observedDevice,
                        mainIconRevision = mainIconRevision,
                        leftIconRevision = leftIconRevision,
                        rightIconRevision = rightIconRevision,
                        caseIconRevision = caseIconRevision,
                        batteryRevision = batteryRevision,
                    )
                )
            }

            val metadataListener =
                BluetoothAdapter.OnMetadataChangedListener { device, key, _ ->
                    if (!listening || device != observedDevice?.device) return@OnMetadataChangedListener
                    when (key) {
                        BluetoothDevice.METADATA_MAIN_ICON -> {
                            mainIconRevision++
                            sendRequest()
                        }
                        BluetoothDevice.METADATA_UNTETHERED_LEFT_ICON -> {
                            leftIconRevision++
                            sendRequest()
                        }
                        BluetoothDevice.METADATA_UNTETHERED_RIGHT_ICON -> {
                            rightIconRevision++
                            sendRequest()
                        }
                        BluetoothDevice.METADATA_UNTETHERED_CASE_ICON -> {
                            caseIconRevision++
                            sendRequest()
                        }
                        BluetoothDevice.METADATA_UNTETHERED_LEFT_BATTERY,
                        BluetoothDevice.METADATA_UNTETHERED_RIGHT_BATTERY,
                        BluetoothDevice.METADATA_UNTETHERED_CASE_BATTERY,
                        BluetoothDevice.METADATA_UNTETHERED_LEFT_CHARGING,
                        BluetoothDevice.METADATA_UNTETHERED_RIGHT_CHARGING,
                        BluetoothDevice.METADATA_UNTETHERED_CASE_CHARGING -> {
                            batteryRevision++
                            sendRequest()
                        }
                    }
                }

            val deviceCallback =
                CachedBluetoothDevice.Callback {
                    if (listening && observedDevice != null) {
                        batteryRevision++
                        sendRequest()
                    }
                }

            fun stopObserving() {
                observedDevice?.let { device ->
                    try {
                        bluetoothController.removeOnMetadataChangedListener(device, metadataListener)
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "Unable to remove Bluetooth artwork listener", e)
                    }
                    try {
                        device.unregisterCallback(deviceCallback)
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "Unable to remove Bluetooth device callback", e)
                    }
                }
                observedDevice = null
            }

            fun refresh() {
                if (!listening) return
                val device =
                    if (bluetoothController.isBluetoothEnabled) {
                        selectDevice(bluetoothController.connectedDevices)
                    } else {
                        null
                    }
                if (device != observedDevice) {
                    stopObserving()
                    observedDevice = device
                    device?.let {
                        try {
                            bluetoothController.addOnMetadataChangedListener(
                                it,
                                context.mainExecutor,
                                metadataListener,
                            )
                        } catch (e: RuntimeException) {
                            Log.w(TAG, "Unable to observe Bluetooth artwork", e)
                        }
                        try {
                            it.registerCallback(context.mainExecutor, deviceCallback)
                        } catch (e: RuntimeException) {
                            Log.w(TAG, "Unable to observe Bluetooth device attributes", e)
                        }
                    }
                }
                if (device != null) {
                    batteryRevision++
                }
                sendRequest()
            }

            val callback =
                object : BluetoothController.Callback {
                    override fun onBluetoothStateChange(enabled: Boolean) = refresh()
                    override fun onBluetoothDevicesChanged() = refresh()
                }
            bluetoothController.addCallback(callback)
            refresh()
            awaitClose {
                listening = false
                bluetoothController.removeCallback(callback)
                stopObserving()
            }
        }.flowOn(mainDispatcher)

    private var cachedAddress: String? = null
    private val artworkCache = HashMap<ArtworkCacheKey, Drawable>()
    private val persistedUris = ConcurrentHashMap.newKeySet<Uri>()

    val deviceDetails: StateFlow<LunarisQsBluetoothDeviceDetails> =
        requests
            .distinctUntilChanged()
            .transformLatest { request ->
                val cachedDevice = request.cachedDevice
                val rawDevice = cachedDevice?.device
                if (cachedDevice == null || rawDevice == null) {
                    cachedAddress = null
                    artworkCache.clear()
                    emit(LunarisQsBluetoothDeviceDetails())
                    return@transformLatest
                }

                val address = rawDevice.address
                if (address != cachedAddress) {
                    cachedAddress = address
                    artworkCache.clear()
                }

                val levelsInfo =
                    try {
                        cachedDevice.getBatteryLevelsInfo()
                    } catch (_: RuntimeException) {
                        null
                    }

                val leftBattery =
                    readBatteryMetadata(rawDevice, BluetoothDevice.METADATA_UNTETHERED_LEFT_BATTERY)
                        ?: levelsInfo?.leftBatteryLevel?.takeIf { it in 0..100 }
                val rightBattery =
                    readBatteryMetadata(rawDevice, BluetoothDevice.METADATA_UNTETHERED_RIGHT_BATTERY)
                        ?: levelsInfo?.rightBatteryLevel?.takeIf { it in 0..100 }
                val caseBattery =
                    readBatteryMetadata(rawDevice, BluetoothDevice.METADATA_UNTETHERED_CASE_BATTERY)
                        ?: levelsInfo?.caseBatteryLevel?.takeIf { it in 0..100 }

                val mainArtwork =
                    resolveArtwork(
                        device = rawDevice,
                        metadataKey = BluetoothDevice.METADATA_MAIN_ICON,
                        revision = request.mainIconRevision,
                    )

                val leftBud =
                    leftBattery?.let { level ->
                        LunarisQsBluetoothPart(
                            batteryLevel = level,
                            isCharging =
                                readChargingMetadata(
                                    rawDevice,
                                    BluetoothDevice.METADATA_UNTETHERED_LEFT_CHARGING,
                                ),
                            artwork =
                                resolveArtwork(
                                    device = rawDevice,
                                    metadataKey = BluetoothDevice.METADATA_UNTETHERED_LEFT_ICON,
                                    revision = request.leftIconRevision,
                                ),
                        )
                    }

                val rightBud =
                    rightBattery?.let { level ->
                        LunarisQsBluetoothPart(
                            batteryLevel = level,
                            isCharging =
                                readChargingMetadata(
                                    rawDevice,
                                    BluetoothDevice.METADATA_UNTETHERED_RIGHT_CHARGING,
                                ),
                            artwork =
                                resolveArtwork(
                                    device = rawDevice,
                                    metadataKey = BluetoothDevice.METADATA_UNTETHERED_RIGHT_ICON,
                                    revision = request.rightIconRevision,
                                ),
                        )
                    }

                val casePart =
                    caseBattery?.let { level ->
                        LunarisQsBluetoothPart(
                            batteryLevel = level,
                            isCharging =
                                readChargingMetadata(
                                    rawDevice,
                                    BluetoothDevice.METADATA_UNTETHERED_CASE_CHARGING,
                                ),
                            artwork =
                                resolveArtwork(
                                    device = rawDevice,
                                    metadataKey = BluetoothDevice.METADATA_UNTETHERED_CASE_ICON,
                                    revision = request.caseIconRevision,
                                ),
                        )
                    }

                emit(
                    LunarisQsBluetoothDeviceDetails(
                        mainArtwork = mainArtwork,
                        leftBud = leftBud,
                        rightBud = rightBud,
                        caseBattery = casePart,
                    )
                )
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(
                applicationScope,
                SharingStarted.WhileSubscribed(
                    stopTimeoutMillis = 60_000L,
                    replayExpirationMillis = Long.MAX_VALUE,
                ),
                LunarisQsBluetoothDeviceDetails(),
            )

    val artwork: StateFlow<Drawable?> =
        deviceDetails
            .map { it.mainArtwork }
            .distinctUntilChanged()
            .stateIn(
                applicationScope,
                SharingStarted.WhileSubscribed(
                    stopTimeoutMillis = 60_000L,
                    replayExpirationMillis = Long.MAX_VALUE,
                ),
                null,
            )

    private fun resolveArtwork(
        device: BluetoothDevice,
        metadataKey: Int,
        revision: Int,
    ): Drawable? {
        val uri = readIconUri(device, metadataKey) ?: return null
        val key = ArtworkCacheKey(metadataKey, uri, revision)
        artworkCache[key]?.let { return it }
        val loaded = loadArtwork(uri)
        if (loaded != null) {
            artworkCache.keys.removeAll { it.metadataKey == metadataKey }
            artworkCache[key] = loaded
        }
        return loaded
    }

    private fun readIconUri(device: BluetoothDevice, key: Int): Uri? =
        try {
            device
                .getMetadata(key)
                ?.toString(Charsets.UTF_8)
                ?.takeIf(String::isNotBlank)
                ?.let(Uri::parse)
                ?.takeIf { it.scheme == "content" || it.scheme == "android.resource" }
        } catch (_: RuntimeException) {
            null
        }

    private fun readBatteryMetadata(device: BluetoothDevice, key: Int): Int? =
        try {
            device.getMetadata(key)?.toString(Charsets.UTF_8)?.trim()?.toIntOrNull()?.takeIf {
                it in 0..100
            }
        } catch (_: RuntimeException) {
            null
        }

    private fun readChargingMetadata(device: BluetoothDevice, key: Int): Boolean =
        try {
            device
                .getMetadata(key)
                ?.toString(Charsets.UTF_8)
                ?.trim()
                .equals("true", ignoreCase = true)
        } catch (_: RuntimeException) {
            false
        }

    private fun loadArtwork(uri: Uri): Drawable? =
        try {
            if (uri.scheme == "content" && persistedUris.add(uri)) {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                } catch (_: SecurityException) {
                }
            }
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val largest = maxOf(info.size.width, info.size.height)
                if (largest > IMAGE_SIZE_PX) {
                    val scale = IMAGE_SIZE_PX.toFloat() / largest
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            BitmapDrawable(context.resources, bitmap)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to load Bluetooth artwork", e)
            null
        }

    private companion object {
        const val TAG = "LunarisBluetoothArtwork"
        const val IMAGE_SIZE_PX = 256
    }
}
