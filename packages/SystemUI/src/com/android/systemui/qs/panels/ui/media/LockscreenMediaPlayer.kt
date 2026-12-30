/*
 * Copyright (C) 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.qs.panels.ui.media

import android.graphics.Rect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.android.axion.blur.AxBlurLifecycle
import com.android.axion.blur.LocalAxBlurEnabled
import com.android.compose.animation.Expandable
import com.android.compose.animation.rememberExpandableController
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.media.remedia.shared.model.MediaCardActionButtonLayout
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.media.remedia.ui.compose.LocalMediaAnimationsEnabled
import com.android.systemui.qs.panels.shared.model.AxMediaSurface
import com.android.systemui.qs.panels.ui.viewmodel.AxMediaViewModel
import com.android.systemui.res.R
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow

private val CardCornerRadius = 24.dp
private val CardShape = RoundedCornerShape(CardCornerRadius)
private val CardMargin = 16.dp
private val CardMaxWidth = 480.dp
private val SideActionSize = 40.dp
private val CollapseSwipeDistance = 40.dp

private const val CONTENT_FADE_START = 0.25f
private const val PILL_WIDTH_FRACTION = 0.6f

@Composable
internal fun LockscreenMediaPlayer(
    open: StateFlow<Boolean>,
    progress: () -> Float,
    sourceBounds: () -> Rect?,
    viewModel: AxMediaViewModel,
    onCardTopChanged: (Int) -> Unit,
    onCollapse: () -> Unit,
) {
    val isOpen by open.collectAsState()
    val isDrawn by remember(progress) { derivedStateOf { progress() > 0f } }
    var hostHeight by remember { mutableIntStateOf(0) }
    Box(
        Modifier.fillMaxSize()
            .onSizeChanged { hostHeight = it.height }
            .collapseOnSwipeUp(isOpen, onCollapse, viewModel::recordCollapseSwipe)
    ) {
        if (isOpen || isDrawn) {
            PlayerContent(
                isOpen = isOpen,
                hostHeight = hostHeight,
                progress = progress,
                sourceBounds = sourceBounds,
                viewModel = viewModel,
                onCardTopChanged = onCardTopChanged,
                onCollapse = onCollapse,
            )
        }
    }
}

@Composable
private fun PlayerContent(
    isOpen: Boolean,
    hostHeight: Int,
    progress: () -> Float,
    sourceBounds: () -> Rect?,
    viewModel: AxMediaViewModel,
    onCardTopChanged: (Int) -> Unit,
    onCollapse: () -> Unit,
) {
    var lastSession by remember { mutableStateOf<MediaSessionModel?>(null) }
    val visibleSessions = viewModel.visibleSessions(AxMediaSurface.LOCKSCREEN)
    val session =
        visibleSessions.firstOrNull { it.state == MediaSessionState.Playing }
            ?: viewModel.currentSession(AxMediaSurface.LOCKSCREEN)
            ?: lastSession
    LaunchedEffect(session) { lastSession = session }

    var cardHeight by remember { mutableIntStateOf(0) }
    LaunchedEffect(hostHeight, cardHeight) {
        if (hostHeight > 0 && cardHeight > 0) onCardTopChanged(hostHeight - cardHeight)
    }

    val collapseDescription = stringResource(R.string.lockscreen_media_player_collapse)
    Box(
        Modifier.fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = isOpen,
                role = Role.Button,
                onClick = { viewModel.collapsePlayer(onCollapse) },
            )
            .semantics { contentDescription = collapseDescription }
    )
    if (session != null) {
        val pressWave = rememberMediaPressWaveState(isOpen)
        CompositionLocalProvider(
            LocalMediaAnimationsEnabled provides isOpen,
            LocalMediaButtonSquish provides true,
            LocalMediaPressWave provides pressWave,
        ) {
            MorphingCard(
                progress = progress,
                sourceBounds = sourceBounds,
                surface = { CardSurface() },
                content = {
                    CardContent(
                        session = session,
                        viewModel = viewModel,
                        interactive = isOpen,
                        modifier =
                            Modifier.onSizeChanged { cardHeight = it.height }
                                .clip(CardShape)
                                .mediaPressWave(pressWave, CardCornerRadius),
                    )
                },
            )
        }
    }
}

@Composable
private fun Modifier.collapseOnSwipeUp(
    isOpen: Boolean,
    onCollapse: () -> Unit,
    onSwipeFinished: () -> Unit,
): Modifier {
    val view = LocalView.current
    val currentIsOpen by rememberUpdatedState(isOpen)
    val currentOnCollapse by rememberUpdatedState(onCollapse)
    val currentOnSwipeFinished by rememberUpdatedState(onSwipeFinished)
    return pointerInput(view) {
        val collapseDistance = CollapseSwipeDistance.toPx()
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!currentIsOpen) return@awaitEachGesture
            view.parent?.requestDisallowInterceptTouchEvent(true)
            try {
                var sideways = false
                var swiping = false
                var collapsed = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    val drag = change.position - down.position
                    if (!sideways && !swiping) {
                        sideways = abs(drag.x) > slop && abs(drag.x) >= abs(drag.y)
                        if (!sideways && drag.y > slop) break
                        swiping = !sideways && drag.y < -slop
                    }
                    if (swiping) {
                        change.consume()
                        if (!collapsed && drag.y <= -collapseDistance) {
                            collapsed = true
                            currentOnCollapse()
                        }
                    }
                    if (!change.pressed) {
                        if (swiping) currentOnSwipeFinished()
                        break
                    }
                }
            } finally {
                view.parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
    }
}

@Composable
private fun MorphingCard(
    progress: () -> Float,
    sourceBounds: () -> Rect?,
    surface: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Layout(
        contents = listOf(surface, content),
        modifier = Modifier.fillMaxSize(),
    ) { (surfaceMeasurables, contentMeasurables), constraints ->
        val hostWidth = constraints.maxWidth
        val hostHeight = constraints.maxHeight
        val margin = CardMargin.roundToPx()
        val width =
            minOf(hostWidth - margin * 2, CardMaxWidth.roundToPx()).coerceAtLeast(1)
        val contentPlaceable =
            contentMeasurables
                .first()
                .measure(Constraints(width, width, 0, hostHeight))
        val height = contentPlaceable.height
        val left = (hostWidth - width) / 2
        val top = hostHeight - height

        val fraction = progress().coerceAtLeast(0f)
        val source = if (fraction == 1f) null else sourceBounds()
        val pillWidth = (width * PILL_WIDTH_FRACTION).roundToInt()
        val pillHeight = (CardCornerRadius * 2).roundToPx()
        val startWidth = source?.width() ?: pillWidth
        val startHeight = source?.height() ?: pillHeight
        val startLeft = source?.left ?: ((hostWidth - pillWidth) / 2)
        val startTop = source?.top ?: (top + (height - pillHeight) / 2)

        val currentWidth = lerp(startWidth, width, fraction).coerceAtLeast(1)
        val currentHeight = lerp(startHeight, height, fraction).coerceAtLeast(1)
        val currentLeft = lerp(startLeft, left, fraction)
        val currentTop = lerp(startTop, top, fraction)
        val surfacePlaceable =
            surfaceMeasurables
                .first()
                .measure(Constraints.fixed(currentWidth, currentHeight))

        layout(hostWidth, hostHeight) {
            surfacePlaceable.placeWithLayer(currentLeft, currentTop) {
                alpha = (fraction * 4f).coerceAtMost(1f)
            }
            contentPlaceable.placeWithLayer(
                currentLeft + (currentWidth - width) / 2,
                currentTop + (currentHeight - height) / 2,
            ) {
                alpha =
                    ((fraction - CONTENT_FADE_START) / (1f - CONTENT_FADE_START)).coerceIn(0f, 1f)
                val scale = currentWidth.toFloat() / width
                scaleX = scale
                scaleY = scale
            }
        }
    }
}

@Composable
private fun CardSurface() {
    AxBlurLifecycle(enabled = true) {
        Box(
            Modifier.fillMaxSize()
                .clip(CardShape)
                .border(1.dp, Color.White.copy(alpha = 0.14f), CardShape)
        ) {
            LockscreenMediaBlurBackground(
                cornerRadius = CardCornerRadius,
                overlayColor = Color.Black.copy(alpha = 0.28f).toArgb(),
                fallbackColor = Color(0xFF1D232B).toArgb(),
                surfaceColor = Color(0xCC1D232B).toArgb(),
                enabled = LocalAxBlurEnabled.current,
                blurFraction = 1f,
                onSolidSurfaceChanged = {},
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun CardContent(
    session: MediaSessionModel,
    viewModel: AxMediaViewModel,
    interactive: Boolean,
    modifier: Modifier,
) {
    val primary by
        animateColorAsState(
            session.colorScheme?.primary ?: MaterialTheme.colorScheme.primaryFixed,
            tween(250),
            label = "LockscreenMediaPlayerAccent",
        )
    val colors =
        AxMediaColors(
            primary = primary,
            onPrimary = Color.Black,
            background = Color.Transparent,
            foreground = Color.White,
        )
    val sideAction =
        session.additionalActions.firstOrNull()?.takeIf {
            session.actionButtonLayout != MediaCardActionButtonLayout.SecondaryActionsOnly
        }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .pointerInput(Unit) { detectTapGestures() }
                .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Expandable(
            controller =
                rememberExpandableController(color = { Color.Transparent }, shape = CardShape),
            modifier = Modifier.fillMaxWidth(),
            defaultMinSize = false,
            useModifierBasedImplementation = true,
        ) { expandable ->
            Column(
                Modifier.fillMaxWidth().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = interactive,
                    role = Role.Button,
                ) {
                    viewModel.openSession(session, expandable)
                }
            ) {
                AnimatedMediaText(
                    text = session.title,
                    color = Color.White,
                    style =
                        MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 18.sp,
                        ),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                AnimatedMediaText(
                    text = session.subtitle,
                    color = Color.White.copy(alpha = 0.65f),
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 15.sp),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        MediaSeekBar(
            session = session,
            viewModel = viewModel,
            colors = colors,
            dense = true,
            interactive = interactive,
            showTimestamps = true,
            modifier = Modifier.padding(top = 2.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (sideAction != null) {
                MediaAction(
                    action = sideAction,
                    viewModel = viewModel,
                    width = SideActionSize,
                    iconSize = 20.dp,
                    tint = Color.White.copy(alpha = 0.7f),
                    interactive = interactive,
                )
            } else {
                Spacer(Modifier.size(SideActionSize))
            }
            CompactMediaActions(
                session = session,
                viewModel = viewModel,
                foreground = Color.White,
                interactive = interactive,
                modifier = Modifier.weight(1f),
                playPauseSize = 44.dp,
                playPauseIconSize = 32.dp,
            )
            AlbumCoverMediaOutput(
                session = session,
                viewModel = viewModel,
                interactive = interactive,
                modifier = Modifier.size(SideActionSize),
                foreground = Color.White.copy(alpha = 0.7f),
            )
        }
    }
}
