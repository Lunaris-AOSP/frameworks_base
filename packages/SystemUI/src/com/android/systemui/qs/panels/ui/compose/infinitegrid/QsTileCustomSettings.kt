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
package com.android.systemui.qs.panels.ui.compose.infinitegrid

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.concurrent.ConcurrentHashMap

private object QsSettingsObserverCache {
    private data class Entry(
        @Volatile var value: Any?,
        val listeners: MutableSet<(Any?) -> Unit> = ConcurrentHashMap.newKeySet(),
        var observer: ContentObserver? = null,
        var refCount: Int = 0,
    )

    private val entries = ConcurrentHashMap<String, Entry>()

    @Suppress("UNCHECKED_CAST")
    fun <T> peek(cacheKey: String): T? = entries[cacheKey]?.value as? T

    @Synchronized
    fun <T> subscribe(
        context: Context,
        cacheKey: String,
        uri: Uri,
        userAll: Boolean,
        read: (Context) -> T,
        onChange: (T) -> Unit,
    ): Pair<T, (Any?) -> Unit> {
        val appContext = context.applicationContext
        val cr = appContext.contentResolver
        val entry =
            entries.getOrPut(cacheKey) {
                Entry(value = read(appContext)).also { e ->
                    val observer =
                        object : ContentObserver(null) {
                            override fun onChange(selfChange: Boolean) {
                                appContext.mainExecutor.execute {
                                    val newValue = read(appContext)
                                    synchronized(this@QsSettingsObserverCache) {
                                        e.value = newValue
                                    }
                                    e.listeners.forEach { it(newValue) }
                                }
                            }
                        }
                    e.observer = observer
                    if (userAll) {
                        cr.registerContentObserver(uri, false, observer, UserHandle.USER_ALL)
                    } else {
                        cr.registerContentObserver(uri, false, observer)
                    }
                }
            }
        entry.refCount++

        @Suppress("UNCHECKED_CAST")
        val listener: (Any?) -> Unit = { onChange(it as T) }
        entry.listeners.add(listener)

        @Suppress("UNCHECKED_CAST")
        return (entry.value as T) to listener
    }

    @Synchronized
    fun unsubscribe(context: Context, cacheKey: String, listener: (Any?) -> Unit) {
        val entry = entries[cacheKey] ?: return
        entry.listeners.remove(listener)
        entry.refCount--
        if (entry.refCount <= 0) {
            entry.observer?.let {
                context.applicationContext.contentResolver.unregisterContentObserver(it)
            }
            entries.remove(cacheKey)
        }
    }
}

@Composable
internal fun <T> rememberObservedSetting(key: String, default: T, read: (Context) -> T): T {
    val context = LocalContext.current
    val cacheKey = remember(key) { "system:$key" }
    var value by
        remember(context, cacheKey) {
            mutableStateOf(
                QsSettingsObserverCache.peek<T>(cacheKey)
                    ?: try {
                        read(context.applicationContext)
                    } catch (_: Throwable) {
                        default
                    }
            )
        }

    DisposableEffect(context, cacheKey) {
        val (initial, listener) =
            QsSettingsObserverCache.subscribe(
                context = context,
                cacheKey = cacheKey,
                uri = Settings.System.getUriFor(key),
                userAll = true,
                read = { ctx -> try { read(ctx) } catch (_: Throwable) { default } },
                onChange = { newValue -> value = newValue },
            )
        value = initial
        onDispose { QsSettingsObserverCache.unsubscribe(context, cacheKey, listener) }
    }

    return value
}

@Composable
internal fun <T> rememberObservedGlobalSetting(key: String, default: T, transform: (Int) -> T): T {
    val context = LocalContext.current
    val cacheKey = remember(key) { "global:$key" }
    val readRaw: (Context) -> Int? = { ctx ->
        try {
            Settings.Global.getInt(ctx.contentResolver, key, 0)
        } catch (_: Throwable) {
            null
        }
    }
    var raw by
        remember(context, cacheKey) {
            mutableStateOf(
                QsSettingsObserverCache.peek<Int>(cacheKey) ?: readRaw(context.applicationContext)
            )
        }

    DisposableEffect(context, cacheKey) {
        val (initial, listener) =
            QsSettingsObserverCache.subscribe(
                context = context,
                cacheKey = cacheKey,
                uri = Settings.Global.getUriFor(key),
                userAll = false,
                read = readRaw,
                onChange = { newValue -> raw = newValue },
            )
        raw = initial
        onDispose { QsSettingsObserverCache.unsubscribe(context, cacheKey, listener) }
    }

    return try {
        raw?.let(transform) ?: default
    } catch (_: Throwable) {
        default
    }
}
