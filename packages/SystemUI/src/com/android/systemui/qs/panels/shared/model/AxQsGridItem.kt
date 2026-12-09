/*
 * Copyright 2025-2026 AxionOS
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

package com.android.systemui.qs.panels.shared.model

import androidx.compose.runtime.Immutable
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel

@Immutable
data class AxQsGridItem<T>(
    val id: String,
    val span: AxQsSpan,
    val minSpan: AxQsSpan,
    val maxSpan: AxQsSpan,
    val value: T,
    val position: AxQsGridPosition? = null,
)

@Immutable
sealed interface AxQsGridValue {
    @Immutable data class Tile(val viewModel: TileViewModel) : AxQsGridValue

    @Immutable data class Control(val control: AxQsControl) : AxQsGridValue

    @Immutable data class Stack(val tiles: List<TileViewModel>) : AxQsGridValue

    @Immutable
    data class Folder(val folder: LunarisQsTileFolder, val tiles: List<TileViewModel>) :
        AxQsGridValue
}

enum class AxMediaSurface(val dismissible: Boolean) {
    CONTROL(false),
    SEPARATE_QQS(true),
    LOCKSCREEN(true),
}
