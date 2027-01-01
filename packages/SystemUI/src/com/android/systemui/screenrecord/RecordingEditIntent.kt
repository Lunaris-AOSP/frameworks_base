/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.screenrecord

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.android.systemui.res.R

object RecordingEditIntent {

    @JvmStatic
    fun create(context: Context, uri: Uri): Intent {
        val edit =
            Intent(Intent.ACTION_EDIT)
                .setDataAndType(uri, "video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val editor =
            ComponentName.unflattenFromString(
                context.getString(R.string.config_preferredScreenRecordingEditor)
            )
        if (editor != null) {
            val direct =
                Intent(edit)
                    .setComponent(editor)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            if (context.packageManager.resolveActivity(direct, 0) != null) return direct
        }
        return Intent.createChooser(edit, context.getString(R.string.screen_record_edit))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
