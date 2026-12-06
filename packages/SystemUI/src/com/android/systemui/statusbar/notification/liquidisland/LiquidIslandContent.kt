/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.notification.liquidisland

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Parcelable
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.Log
import android.util.LruCache
import com.android.internal.graphics.ColorUtils
import com.android.systemui.res.R
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import java.util.Date
import kotlin.math.abs

sealed interface LiquidIslandAction {
    val label: CharSequence

    data class Standard(
        override val label: CharSequence,
        val index: Int,
        val action: Notification.Action,
    ) : LiquidIslandAction

    data class Reply(
        override val label: CharSequence,
        val index: Int,
        val action: Notification.Action,
        val input: RemoteInput,
        val choices: List<CharSequence>,
    ) : LiquidIslandAction {
        val allowsFreeForm: Boolean
            get() = input.allowFreeFormInput
    }

    data class Call(
        override val label: CharSequence,
        val intent: PendingIntent,
        val kind: Kind,
    ) : LiquidIslandAction {
        enum class Kind {
            ANSWER,
            DECLINE,
            HANG_UP,
        }
    }
}

data class LiquidIslandContent(
    val key: String,
    val postTime: Long,
    val appName: CharSequence,
    val title: CharSequence,
    val text: CharSequence,
    val expandedText: CharSequence,
    val time: CharSequence?,
    val redacted: Boolean,
    val actions: List<LiquidIslandAction>,
    val appIcon: Drawable?,
    val largeIcon: Drawable?,
    val iconColor: Int?,
    val isRinging: Boolean,
) {
    val accessibilityText: CharSequence
        get() = TextUtils.concat(appName, ", ", title, ", ", text)
}

class LiquidIslandContentFactory(private val context: Context) {
    private val iconColors = LruCache<String, Int>(ICON_COLOR_CACHE_SIZE)

    fun create(entry: NotificationEntry, redacted: Boolean): LiquidIslandContent {
        val sbn = entry.sbn
        val notification = sbn.notification
        val extras = notification.extras
        val packageContext =
            try {
                sbn.getPackageContext(context)
            } catch (e: RuntimeException) {
                context
            }
        val appName =
            try {
                notification.loadHeaderAppName(packageContext)
            } catch (e: RuntimeException) {
                null
            }?.takeUnless { it.isBlank() } ?: sbn.packageName
        val time =
            if (notification.showsTime()) {
                DateFormat.getTimeFormat(context).format(Date(notification.`when`))
            } else {
                null
            }
        val appIcon = loadAppIcon(entry, packageContext)
        val iconColor = iconColor(sbn.packageName, sbn.normalizedUserId, appIcon)
        val isRinging = isRinging(notification)
        if (redacted) {
            val hidden = context.getString(R.string.liquid_island_contents_hidden)
            return LiquidIslandContent(
                key = entry.key,
                postTime = sbn.postTime,
                appName = appName,
                title = appName,
                text = hidden,
                expandedText = hidden,
                time = time,
                redacted = true,
                actions = emptyList(),
                appIcon = appIcon,
                largeIcon = null,
                iconColor = iconColor,
                isRinging = isRinging,
            )
        }

        val messages =
            Notification.MessagingStyle.Message.getMessagesFromBundleArray(
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
            )
        val lastMessage = messages.lastOrNull()
        val baseTitle =
            extras.getCharSequence(Notification.EXTRA_TITLE_BIG).takeUnless { it.isNullOrBlank() }
                ?: extras.getCharSequence(Notification.EXTRA_TITLE).takeUnless { it.isNullOrBlank() }
        val title: CharSequence
        val text: CharSequence
        val expandedText: CharSequence
        var personIcon: Icon? = null
        if (notification.isStyle(Notification.MessagingStyle::class.java) && lastMessage != null) {
            val conversation = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            val isGroup =
                extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) &&
                    !conversation.isNullOrBlank()
            val sender = lastMessage.senderPerson?.name?.takeUnless { it.isBlank() }
            personIcon = lastMessage.senderPerson?.icon
            title = (if (isGroup) conversation else sender ?: conversation) ?: baseTitle ?: appName
            text = messageLine(lastMessage, if (isGroup) sender else null)
            expandedText =
                TextUtils.join(
                    "\n",
                    messages.takeLast(MAX_MESSAGES).map {
                        messageLine(it, if (isGroup) it.senderPerson?.name else null)
                    },
                )
        } else {
            title = baseTitle ?: appName
            val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            val bodyText =
                extras.getCharSequence(Notification.EXTRA_TEXT).takeUnless { it.isNullOrBlank() }
                    ?: lines?.firstOrNull()
                    ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
                    ?: ""
            text = withProgress(bodyText, extras)
            expandedText =
                extras.getCharSequence(Notification.EXTRA_BIG_TEXT).takeUnless { it.isNullOrBlank() }
                    ?: lines?.takeIf { it.isNotEmpty() }?.let { TextUtils.join("\n", it) }
                    ?: text
        }

        val largeIcon =
            (personIcon ?: notification.getLargeIcon())?.let { loadIcon(it, packageContext) }
        return LiquidIslandContent(
            key = entry.key,
            postTime = sbn.postTime,
            appName = appName,
            title = title,
            text = text,
            expandedText = expandedText,
            time = time,
            redacted = false,
            actions = buildActions(notification),
            appIcon = appIcon,
            largeIcon = largeIcon,
            iconColor = iconColor,
            isRinging = isRinging,
        )
    }

    private fun isRinging(notification: Notification): Boolean {
        if (notification.isStyle(Notification.CallStyle::class.java)) {
            return notification.extras.getInt(Notification.EXTRA_CALL_TYPE) ==
                Notification.CallStyle.CALL_TYPE_INCOMING
        }
        return Notification.CATEGORY_CALL == notification.category &&
            notification.fullScreenIntent != null
    }

    private fun iconColor(packageName: String, userId: Int, icon: Drawable?): Int? {
        icon ?: return null
        val key = "$packageName:$userId"
        val cached = iconColors.get(key)
        if (cached != null) return cached.takeUnless { it == Color.TRANSPARENT }
        val color = dominantColor(icon)
        iconColors.put(key, color ?: Color.TRANSPARENT)
        return color
    }

    private fun dominantColor(icon: Drawable): Int? {
        val sample = icon.constantState?.newDrawable()?.mutate() ?: return null
        val pixels = IntArray(COLOR_SAMPLE_SIZE * COLOR_SAMPLE_SIZE)
        val bitmap =
            try {
                Bitmap.createBitmap(COLOR_SAMPLE_SIZE, COLOR_SAMPLE_SIZE, Bitmap.Config.ARGB_8888)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Unable to sample app icon color", e)
                return null
            }
        try {
            sample.setBounds(0, 0, COLOR_SAMPLE_SIZE, COLOR_SAMPLE_SIZE)
            sample.draw(Canvas(bitmap))
            bitmap.getPixels(pixels, 0, COLOR_SAMPLE_SIZE, 0, 0, COLOR_SAMPLE_SIZE, COLOR_SAMPLE_SIZE)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to sample app icon color", e)
            return null
        } finally {
            bitmap.recycle()
        }
        val weights = FloatArray(HUE_BUCKETS)
        val red = FloatArray(HUE_BUCKETS)
        val green = FloatArray(HUE_BUCKETS)
        val blue = FloatArray(HUE_BUCKETS)
        var neutralRed = 0f
        var neutralGreen = 0f
        var neutralBlue = 0f
        var neutralCount = 0
        var opaqueCount = 0
        val hsl = FloatArray(3)
        for (pixel in pixels) {
            if (Color.alpha(pixel) < MIN_SAMPLE_ALPHA) continue
            opaqueCount++
            ColorUtils.colorToHSL(pixel, hsl)
            if (hsl[1] < MIN_SATURATION || hsl[2] < MIN_LIGHTNESS || hsl[2] > MAX_LIGHTNESS) {
                neutralRed += Color.red(pixel)
                neutralGreen += Color.green(pixel)
                neutralBlue += Color.blue(pixel)
                neutralCount++
                continue
            }
            val bucket = ((hsl[0] / 360f) * HUE_BUCKETS).toInt().coerceIn(0, HUE_BUCKETS - 1)
            val weight = hsl[1] * (1f - abs(hsl[2] - 0.5f))
            weights[bucket] += weight
            red[bucket] += Color.red(pixel) * weight
            green[bucket] += Color.green(pixel) * weight
            blue[bucket] += Color.blue(pixel) * weight
        }
        if (opaqueCount == 0) return null
        var best = 0
        var bestScore = -1f
        for (i in 0 until HUE_BUCKETS) {
            val score =
                weights[i] +
                    (weights[(i + HUE_BUCKETS - 1) % HUE_BUCKETS] +
                        weights[(i + 1) % HUE_BUCKETS]) * NEIGHBOR_WEIGHT
            if (score > bestScore) {
                bestScore = score
                best = i
            }
        }
        if (weights[best] >= opaqueCount * MIN_COLORFUL_SHARE) {
            var w = 0f
            var r = 0f
            var g = 0f
            var b = 0f
            for (offset in -1..1) {
                val i = (best + offset + HUE_BUCKETS) % HUE_BUCKETS
                w += weights[i]
                r += red[i]
                g += green[i]
                b += blue[i]
            }
            return Color.rgb((r / w).toInt(), (g / w).toInt(), (b / w).toInt())
        }
        if (neutralCount == 0) return null
        return Color.rgb(
            (neutralRed / neutralCount).toInt(),
            (neutralGreen / neutralCount).toInt(),
            (neutralBlue / neutralCount).toInt(),
        )
    }

    private fun messageLine(
        message: Notification.MessagingStyle.Message,
        sender: CharSequence?,
    ): CharSequence {
        val body = message.text ?: ""
        return if (sender.isNullOrBlank()) body else TextUtils.concat(sender, ": ", body)
    }

    private fun withProgress(text: CharSequence, extras: android.os.Bundle): CharSequence {
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        if (max <= 0 || extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)) return text
        val percent = (extras.getInt(Notification.EXTRA_PROGRESS, 0) * 100L / max).coerceIn(0, 100)
        return if (text.isBlank()) "$percent%" else TextUtils.concat(text, " · ", "$percent%")
    }

    private fun buildActions(notification: Notification): List<LiquidIslandAction> {
        val result = mutableListOf<LiquidIslandAction>()
        if (notification.isStyle(Notification.CallStyle::class.java)) {
            val extras = notification.extras
            val decline =
                extras.getParcelable(Notification.EXTRA_DECLINE_INTENT, PendingIntent::class.java)
            val hangUp =
                extras.getParcelable(Notification.EXTRA_HANG_UP_INTENT, PendingIntent::class.java)
            val answer =
                extras.getParcelable(Notification.EXTRA_ANSWER_INTENT, PendingIntent::class.java)
            when {
                decline != null ->
                    result +=
                        LiquidIslandAction.Call(
                            context.getString(R.string.liquid_island_decline),
                            decline,
                            LiquidIslandAction.Call.Kind.DECLINE,
                        )
                hangUp != null ->
                    result +=
                        LiquidIslandAction.Call(
                            context.getString(R.string.liquid_island_hang_up),
                            hangUp,
                            LiquidIslandAction.Call.Kind.HANG_UP,
                        )
            }
            if (answer != null) {
                result +=
                    LiquidIslandAction.Call(
                        context.getString(R.string.liquid_island_answer),
                        answer,
                        LiquidIslandAction.Call.Kind.ANSWER,
                    )
            }
        }
        notification.actions?.forEachIndexed { index, action ->
            if (result.size >= MAX_ACTIONS) return@forEachIndexed
            if (action.actionIntent == null || action.isContextual) return@forEachIndexed
            val label = action.title?.toString()?.takeUnless { it.isBlank() } ?: return@forEachIndexed
            val inputs = action.remoteInputs
            if (inputs.isNullOrEmpty()) {
                result += LiquidIslandAction.Standard(label, index, action)
                return@forEachIndexed
            }
            val input =
                inputs.lastOrNull { it.allowFreeFormInput }
                    ?: inputs.firstOrNull { !it.choices.isNullOrEmpty() }
                    ?: return@forEachIndexed
            result +=
                LiquidIslandAction.Reply(
                    label,
                    index,
                    action,
                    input,
                    input.choices?.toList().orEmpty().take(MAX_ACTIONS),
                )
        }
        return result
    }

    private fun loadAppIcon(entry: NotificationEntry, packageContext: Context): Drawable? {
        val sbn = entry.sbn
        val notification = sbn.notification
        return try {
            val pm = context.packageManager
            val info: ApplicationInfo =
                notification.extras.getParcelable(
                    Notification.EXTRA_BUILDER_APPLICATION_INFO,
                    ApplicationInfo::class.java,
                ) ?: pm.getApplicationInfoAsUser(sbn.packageName, 0, sbn.normalizedUserId)
            pm.getUserBadgedIcon(pm.getApplicationIcon(info), sbn.user)
        } catch (e: PackageManager.NameNotFoundException) {
            notification.smallIcon?.let { loadIcon(it, packageContext) }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to load app icon of ${sbn.packageName}", e)
            notification.smallIcon?.let { loadIcon(it, packageContext) }
        }
    }

    private fun loadIcon(icon: Icon, packageContext: Context): Drawable? =
        try {
            icon.loadDrawable(packageContext)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to load notification icon", e)
            null
        }

    private companion object {
        const val TAG = "LiquidIslandContent"
        const val MAX_ACTIONS = 3
        const val MAX_MESSAGES = 3
        const val COLOR_SAMPLE_SIZE = 24
        const val HUE_BUCKETS = 24
        const val MIN_SAMPLE_ALPHA = 128
        const val MIN_SATURATION = 0.22f
        const val MIN_LIGHTNESS = 0.1f
        const val MAX_LIGHTNESS = 0.92f
        const val MIN_COLORFUL_SHARE = 0.03f
        const val NEIGHBOR_WEIGHT = 0.5f
        const val ICON_COLOR_CACHE_SIZE = 24
    }
}
