/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.featurepods.popups.ui.model

import com.android.systemui.statusbar.featurepods.popups.shared.model.PopupActionRole

internal val PopupChipModel.Shown.sourceAppName: String?
    get() =
        when (val content = popupContent) {
            is PopupContentModel.SystemEvent -> content.appName
            is PopupContentModel.LiveScore -> content.model.appName
            else -> null
        }

internal fun PopupChipModel.Shown.redacted(hiddenText: String): PopupChipModel.Shown =
    when (val content = popupContent) {
        is PopupContentModel.SystemEvent -> redactedEvent(content, hiddenText)
        is PopupContentModel.LiveScore ->
            copy(
                chipText = null,
                contentDescription = content.model.appName,
                popupContent =
                    content.copy(
                        model =
                            content.model.copy(
                                title = content.model.appName,
                                score = "",
                                subtitle = hiddenText,
                            )
                    ),
            )
        is PopupContentModel.Alarm -> {
            val title = content.model.title
            copy(
                chipText = title,
                contentDescription = title,
                popupContent =
                    content.copy(
                        model =
                            content.model.copy(
                                chipTimeText = title,
                                fullTimeText = title,
                                dayText = "",
                            )
                    ),
            )
        }
        else -> this
    }

private fun PopupChipModel.Shown.redactedEvent(
    content: PopupContentModel.SystemEvent,
    hiddenText: String,
): PopupChipModel.Shown {
    val appName = content.appName.orEmpty()
    return when (content.kind) {
        SystemEventKind.Notification,
        SystemEventKind.Ongoing ->
            copy(
                chipText =
                    if (content.kind == SystemEventKind.Notification) chipText
                    else content.progress?.let { "${(it * 100).toInt()}%" },
                contentDescription = "$appName: $hiddenText",
                popupContent =
                    content.copy(
                        title = appName,
                        text = hiddenText,
                        actions = content.actions.filter { it.role == PopupActionRole.OpenApp },
                        icon =
                            if (content.kind == SystemEventKind.Notification) null
                            else icons.firstOrNull()?.icon,
                        appIcon = content.appIcon ?: icons.firstOrNull()?.icon,
                        hasTransferIcon = false,
                        prominentText = null,
                        image = null,
                        reply = null,
                        live = null,
                        otpCode = null,
                        onCopyOtp = null,
                    ),
            )
        SystemEventKind.Call ->
            copy(
                contentDescription = listOfNotNull(appName, content.prominentText).joinToString(": "),
                popupContent =
                    content.copy(
                        title = appName,
                        text = "",
                        actions = content.actions.filter { it.role != PopupActionRole.CallMessage },
                        icon = content.appIcon,
                        appName = null,
                        callPhoneNumber = null,
                        callContactUri = null,
                        callHasRealPhoto = false,
                        callHasCallerImage = false,
                    ),
            )
        SystemEventKind.Timer ->
            copy(contentDescription = content.title, popupContent = content.copy(text = ""))
        SystemEventKind.Recording ->
            copy(
                contentDescription = content.prominentText ?: content.title,
                popupContent =
                    content.copy(
                        text = "",
                        actions = content.actions.filter { it.role in RECORDING_CONTROLS },
                    ),
            )
        else -> this
    }
}

internal fun PopupChipModel.Shown.withoutContent(contentDescription: String?): PopupChipModel.Shown =
    copy(
        chipText = notificationCount?.coerceAtLeast(1)?.toString(),
        contentDescription = contentDescription,
        popupContent = PopupContentModel.None,
        isPopupShown = false,
        isPopupStacked = false,
        showPopup = {},
        showStackedPopup = {},
        hidePopup = {},
        autoPopupRequest = null,
        autoPopupDurationMs = 0L,
        dismissNotification = null,
    )

private val RECORDING_CONTROLS =
    setOf(
        PopupActionRole.PauseRecording,
        PopupActionRole.ResumeRecording,
        PopupActionRole.StopRecording,
    )
