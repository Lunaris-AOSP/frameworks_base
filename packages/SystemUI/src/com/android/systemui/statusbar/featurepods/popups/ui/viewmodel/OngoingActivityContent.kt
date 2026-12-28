/* Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.statusbar.featurepods.popups.ui.viewmodel

internal data class OngoingActivityContent(
    val chipText: String?,
    val title: String,
    val text: String,
)

internal fun ongoingActivityContent(
    shortText: String,
    title: String,
    text: String,
    appName: String,
    progress: Float?,
    indeterminate: Boolean,
): OngoingActivityContent {
    val short = shortText.trim().takeIf { it.isNotEmpty() }
    val body = text.trim()
    val popupTitle = title.trim().ifBlank { body.ifBlank { appName } }
    return OngoingActivityContent(
        chipText =
            short
                ?: when {
                    indeterminate -> null
                    progress != null -> "${(progress.coerceIn(0f, 1f) * 100).toInt()}%"
                    else -> popupTitle
                },
        title = popupTitle,
        text = body.takeUnless { it == popupTitle }.orEmpty(),
    )
}

internal data class OngoingTransferInfo(
    val isUpload: Boolean = false,
    val hasTransferIcon: Boolean = false,
)

private val DEFAULT_TRANSFER_INFO = OngoingTransferInfo()
private val UPLOAD_ICON_TRANSFER_INFO = OngoingTransferInfo(isUpload = true, hasTransferIcon = true)
private val DOWNLOAD_ICON_TRANSFER_INFO =
    OngoingTransferInfo(isUpload = false, hasTransferIcon = true)
private val UPLOAD_TRANSFER_INFO = OngoingTransferInfo(isUpload = true)

private val UPLOAD_ACTIVE_PATTERN =
    Regex("""\b(uploading|uploaded|sending|backing\s+up)\b""", RegexOption.IGNORE_CASE)
private val DOWNLOAD_ACTIVE_PATTERN =
    Regex("""\b(downloading|downloaded|receiving)\b""", RegexOption.IGNORE_CASE)
private val UPLOAD_NOUN_PATTERN = Regex("""\buploads?\b""", RegexOption.IGNORE_CASE)
private val DOWNLOAD_NOUN_PATTERN = Regex("""\bdownloads?\b""", RegexOption.IGNORE_CASE)

internal fun ongoingTransferInfo(
    iconResId: Int = 0,
    iconEntryName: String? = null,
    shortText: String = "",
    title: String = "",
    text: String = "",
    subText: String? = null,
    bigText: String? = null,
    tickerText: String? = null,
    channelId: String? = null,
    tag: String? = null,
): OngoingTransferInfo {
    when (iconResId) {
        android.R.drawable.stat_sys_upload,
        android.R.drawable.stat_sys_upload_done -> return UPLOAD_ICON_TRANSFER_INFO
        android.R.drawable.stat_sys_download,
        android.R.drawable.stat_sys_download_done -> return DOWNLOAD_ICON_TRANSFER_INFO
    }
    if (!iconEntryName.isNullOrEmpty()) {
        val isUploadIcon = iconEntryName.contains("upload", ignoreCase = true)
        val isDownloadIcon = iconEntryName.contains("download", ignoreCase = true)
        if (isUploadIcon != isDownloadIcon) {
            return if (isUploadIcon) UPLOAD_ICON_TRANSFER_INFO else DOWNLOAD_ICON_TRANSFER_INFO
        }
    }

    matchTransferDirection(UPLOAD_ACTIVE_PATTERN, DOWNLOAD_ACTIVE_PATTERN, shortText, title)?.let {
        return if (it) UPLOAD_TRANSFER_INFO else DEFAULT_TRANSFER_INFO
    }
    matchTransferDirection(
            UPLOAD_ACTIVE_PATTERN,
            DOWNLOAD_ACTIVE_PATTERN,
            text,
            subText,
            bigText,
            tickerText,
        )
        ?.let {
            return if (it) UPLOAD_TRANSFER_INFO else DEFAULT_TRANSFER_INFO
        }
    matchTransferDirection(UPLOAD_NOUN_PATTERN, DOWNLOAD_NOUN_PATTERN, shortText, title)?.let {
        return if (it) UPLOAD_TRANSFER_INFO else DEFAULT_TRANSFER_INFO
    }
    matchTransferDirection(
            UPLOAD_NOUN_PATTERN,
            DOWNLOAD_NOUN_PATTERN,
            text,
            subText,
            bigText,
            tickerText,
        )
        ?.let {
            return if (it) UPLOAD_TRANSFER_INFO else DEFAULT_TRANSFER_INFO
        }

    val isUploadMeta =
        (!channelId.isNullOrBlank() && channelId.contains("upload", ignoreCase = true)) ||
            (!tag.isNullOrBlank() && tag.contains("upload", ignoreCase = true))
    val isDownloadMeta =
        (!channelId.isNullOrBlank() && channelId.contains("download", ignoreCase = true)) ||
            (!tag.isNullOrBlank() && tag.contains("download", ignoreCase = true))
    if (isUploadMeta != isDownloadMeta) {
        return if (isUploadMeta) UPLOAD_TRANSFER_INFO else DEFAULT_TRANSFER_INFO
    }

    return DEFAULT_TRANSFER_INFO
}

private fun matchTransferDirection(
    uploadPattern: Regex,
    downloadPattern: Regex,
    vararg fields: String?,
): Boolean? {
    var hasUpload = false
    var hasDownload = false
    for (field in fields) {
        if (field.isNullOrBlank()) continue
        if (!hasUpload && uploadPattern.containsMatchIn(field)) hasUpload = true
        if (!hasDownload && downloadPattern.containsMatchIn(field)) hasDownload = true
        if (hasUpload && hasDownload) return null
    }
    return if (hasUpload != hasDownload) hasUpload else null
}
