/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.pipeline.duo.ui.composable

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.Ref
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoStatusModel
import com.android.systemui.statusbar.pipeline.duo.shared.model.DuoTransition

@Composable
fun DuoStatusTransition(
    duo: DuoStatusModel?,
    modifier: Modifier = Modifier,
    content: @Composable (DuoStatusModel?) -> Unit,
) {
    val lastDuo = remember { Ref<DuoStatusModel>() }
    if (duo != null) lastDuo.value = duo

    AnimatedContent(
        targetState = duo != null,
        modifier = modifier,
        transitionSpec = {
            (fadeIn(tween(DuoTransition.DURATION_MS, easing = FastOutSlowInEasing)) togetherWith
                fadeOut(tween(DuoTransition.DURATION_MS, easing = FastOutSlowInEasing))) using
                SizeTransform(clip = false) { _, _ ->
                    tween(DuoTransition.DURATION_MS, easing = FastOutSlowInEasing)
                }
        },
        contentAlignment = Alignment.CenterEnd,
        label = "DuoStatusTransition",
    ) { isDuo ->
        content(if (isDuo) duo ?: lastDuo.value else null)
    }
}
