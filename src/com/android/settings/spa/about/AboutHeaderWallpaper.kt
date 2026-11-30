/*
 * Copyright (C) 2026 The uwuAOSP Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.spa.about

import android.app.KeyguardManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.RemoteException
import android.util.Log
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
import android.view.WindowManagerGlobal
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class HeaderWallpaperSource(
    val captureLiveFrame: Boolean,
    val drawable: Drawable?,
    val retryOnNextLoad: Boolean = false,
)

/** A live wallpaper's service thumbnail is an icon/preview, not its current composition. */
internal fun loadHeaderWallpaperSource(
    context: Context,
    manager: WallpaperManager,
): HeaderWallpaperSource {
    val info =
        try {
            manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)
        } catch (exception: RuntimeException) {
            Log.w(TAG, "Unable to identify the header wallpaper", exception)
            null
        }
    // Capture only a confirmed live engine, excluding Emoji wallpapers.
    if (info == null) {
        return HeaderWallpaperSource(
            captureLiveFrame = false,
            drawable = manager.getDrawable(WallpaperManager.FLAG_SYSTEM),
        )
    }
    val isEmoji = info.packageName == EMOJI_WALLPAPER_PACKAGE
    if (isEmoji) {
        loadEmojiHeaderWallpaper(context)?.let { image ->
            return HeaderWallpaperSource(captureLiveFrame = false, drawable = image)
        }
    }
    val color = manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb()
        ?: Color.TRANSPARENT
    return HeaderWallpaperSource(
        captureLiveFrame = !isEmoji,
        drawable = ColorDrawable(color),
        retryOnNextLoad = isEmoji,
    )
}

/** Reveal only the wallpaper layer while acquiring a frame; restore caller-owned window flags. */
internal class HeaderWallpaperWindow(private val window: Window) : AutoCloseable {
    private val alreadyShown = window.attributes.flags and FLAG_SHOW_WALLPAPER != 0

    init {
        if (!alreadyShown) window.addFlags(FLAG_SHOW_WALLPAPER)
    }

    override fun close() {
        if (!alreadyShown) window.clearFlags(FLAG_SHOW_WALLPAPER)
    }
}

internal object AboutHeaderWallpaper {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val preview = MutableStateFlow<HeaderWallpaperSource?>(null)
    private val captureMutex = Mutex()
    private var loadJob: Job? = null
    private var receiverRegistered = false

    @JvmStatic
    fun preload(activity: ComponentActivity) {
        activity.lifecycleScope.launch {
            observeWallpaper(activity.applicationContext, activity.lifecycle, activity.window)
        }
    }

    @Composable
    fun rememberDrawable(context: Context, window: Window?): Drawable? {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val source by preview.collectAsStateWithLifecycle()
        val drawable = source?.drawable

        LaunchedEffect(context, lifecycle, window) {
            observeWallpaper(context.applicationContext, lifecycle, window)
        }
        return remember(context, drawable) {
            drawable?.constantState?.newDrawable(context.resources)?.mutate() ?: drawable
        }
    }

    private suspend fun observeWallpaper(context: Context, lifecycle: Lifecycle, window: Window?) {
        if (!receiverRegistered) {
            context.registerReceiver(
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        val which = intent.getIntExtra(
                            WallpaperManager.EXTRA_WHICH_WALLPAPER_CHANGED,
                            WallpaperManager.FLAG_SYSTEM,
                        )
                        if (which and WallpaperManager.FLAG_SYSTEM != 0) {
                            loadJob?.cancel()
                            preview.value = null
                            loadSource(context.applicationContext)
                        }
                    }
                },
                IntentFilter(Intent.ACTION_WALLPAPER_CHANGED),
                Context.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }

        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            loadSource(context)
            preview.collectLatest { source ->
                if (source?.captureLiveFrame == true && window != null) {
                    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        captureFrame(context, window, source)
                    }
                }
            }
        }
    }

    // Decode once across the homepage-to-About handoff, using only the application context.
    private fun loadSource(context: Context) {
        val source = preview.value
        if (loadJob?.isActive == true ||
            (source?.drawable != null && !source.retryOnNextLoad)
        ) return

        loadJob = scope.launch {
            try {
                preview.value = withContext(Dispatchers.IO) {
                    loadHeaderWallpaperSource(context, WallpaperManager.getInstance(context))
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: RuntimeException) {
                Log.w(TAG, "Unable to load the header wallpaper", exception)
            }
        }
    }

    private suspend fun captureFrame(context: Context, window: Window, source: HeaderWallpaperSource) {
        captureMutex.withLock {
            if (preview.value !== source) return@withLock

            val keyguard = context.getSystemService(KeyguardManager::class.java)
            if (keyguard?.isKeyguardLocked == true) return@withLock

            val wallpaperWindow = HeaderWallpaperWindow(window)
            try {
                repeat(30) { attempt ->
                    // Wait for WindowManager to apply FLAG_SHOW_WALLPAPER.
                    delay(if (attempt == 0) 50L else 100L)
                    val bitmap = withContext(Dispatchers.IO) {
                        WindowManagerGlobal.getWindowManagerService()?.screenshotWallpaper()
                    }
                    if (preview.value !== source || keyguard?.isKeyguardLocked == true) {
                        return@withLock
                    }
                    if (bitmap != null) {
                        preview.value = HeaderWallpaperSource(
                            captureLiveFrame = false,
                            drawable = BitmapDrawable(context.resources, bitmap),
                        )
                        return@withLock
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: RemoteException) {
                Log.w(TAG, "Unable to capture the live wallpaper layer", exception)
            } catch (exception: RuntimeException) {
                Log.w(TAG, "Unable to capture the live wallpaper layer", exception)
            } finally {
                wallpaperWindow.close()
            }
        }
    }
}

private const val TAG = "AboutHeaderWallpaper"
private const val EMOJI_WALLPAPER_PACKAGE = "com.google.android.apps.emojiwallpaper"
