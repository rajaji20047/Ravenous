package com.ravenous.browser

import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.core.graphics.ColorUtils

/**
 * Crystal-glass design system tokens & drawables for Ravenous Browser.
 * Uses medium-intensity frosted blur on Android 12+ (API 31+) with crisp
 * specular rim strokes and high-contrast translucent surfaces on all versions.
 */
object GlassUi {
    const val WALLPAPER_BLUR_RADIUS = 18f
    const val WINDOW_BLUR_RADIUS = 38

    private val privateBase = Color.rgb(20, 15, 34)
    private val darkBase = Color.rgb(13, 15, 22)
    private val lightBase = Color.rgb(244, 246, 250)

    fun surface(light: Boolean, privateMode: Boolean): Int = when {
        privateMode -> privateBase
        light -> lightBase
        else -> darkBase
    }

    fun bar(light: Boolean, privateMode: Boolean): Int = when {
        privateMode -> ColorUtils.setAlphaComponent(Color.rgb(26, 20, 44), 232)
        light -> ColorUtils.setAlphaComponent(Color.rgb(248, 250, 253), 234)
        else -> ColorUtils.setAlphaComponent(Color.rgb(17, 20, 29), 232)
    }

    fun panelFill(light: Boolean, privateMode: Boolean): Int = when {
        privateMode -> ColorUtils.setAlphaComponent(Color.rgb(52, 41, 76), 196)
        light -> ColorUtils.setAlphaComponent(Color.WHITE, 212)
        else -> ColorUtils.setAlphaComponent(Color.rgb(34, 39, 54), 196)
    }

    fun rim(light: Boolean, privateMode: Boolean): Int = when {
        privateMode -> Color.argb(66, 214, 194, 255)
        light -> Color.argb(175, 255, 255, 255)
        else -> Color.argb(46, 255, 255, 255)
    }

    fun subtleBorder(light: Boolean, privateMode: Boolean): Int = when {
        privateMode -> Color.argb(58, 195, 164, 255)
        light -> Color.argb(26, 22, 27, 35)
        else -> Color.argb(40, 255, 255, 255)
    }

    fun divider(light: Boolean, privateMode: Boolean): Int = when {
        privateMode -> Color.argb(55, 195, 164, 255)
        light -> Color.argb(22, 22, 27, 35)
        else -> Color.argb(30, 255, 255, 255)
    }

    fun ink(light: Boolean): Int = if (light) Color.rgb(16, 21, 30) else Color.rgb(246, 248, 252)

    fun muted(light: Boolean): Int = if (light) Color.rgb(86, 95, 112) else Color.rgb(174, 181, 196)

    fun onAccent(accent: Int): Int =
        if (ColorUtils.calculateLuminance(accent) > 0.5) Color.rgb(16, 21, 30) else Color.WHITE

    fun glassCard(
        density: Float,
        light: Boolean,
        privateMode: Boolean,
        radiusDp: Int = 18
    ): GradientDrawable {
        val top = when {
            privateMode -> Color.argb(208, 60, 47, 88)
            light -> Color.argb(232, 255, 255, 255)
            else -> Color.argb(206, 40, 46, 63)
        }
        val bottom = when {
            privateMode -> Color.argb(184, 38, 30, 58)
            light -> Color.argb(198, 236, 240, 248)
            else -> Color.argb(184, 25, 29, 41)
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(top, bottom)).apply {
            cornerRadius = radiusDp * density
            setStroke((1f * density).toInt().coerceAtLeast(1), subtleBorder(light, privateMode))
        }
    }

    fun glassPill(
        density: Float,
        light: Boolean,
        privateMode: Boolean,
        radiusDp: Int = 24
    ): GradientDrawable {
        val top = when {
            privateMode -> Color.argb(214, 58, 45, 86)
            light -> Color.argb(238, 255, 255, 255)
            else -> Color.argb(212, 39, 45, 62)
        }
        val bottom = when {
            privateMode -> Color.argb(190, 40, 31, 60)
            light -> Color.argb(208, 233, 238, 246)
            else -> Color.argb(190, 26, 30, 42)
        }
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
            cornerRadius = radiusDp * density
            setStroke((1f * density).toInt().coerceAtLeast(1), rim(light, privateMode))
        }
    }

    fun glassSheet(
        density: Float,
        light: Boolean,
        privateMode: Boolean,
        radiusDp: Int = 22
    ): GradientDrawable {
        val top = when {
            privateMode -> Color.argb(236, 52, 41, 78)
            light -> Color.argb(244, 255, 255, 255)
            else -> Color.argb(234, 34, 39, 54)
        }
        val bottom = when {
            privateMode -> Color.argb(228, 30, 23, 46)
            light -> Color.argb(236, 235, 240, 248)
            else -> Color.argb(226, 20, 24, 34)
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(top, bottom)).apply {
            cornerRadius = radiusDp * density
            setStroke((1f * density).toInt().coerceAtLeast(1), rim(light, privateMode))
        }
    }

    fun glassHomeSearch(density: Float): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(
            Color.argb(176, 34, 38, 52),
            Color.argb(148, 18, 21, 30)
        )
    ).apply {
        cornerRadius = 30f * density
        setStroke((1f * density).toInt().coerceAtLeast(1), Color.argb(96, 255, 255, 255))
    }

    fun glassHomeTile(density: Float): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(
            Color.argb(178, 44, 49, 66),
            Color.argb(144, 24, 28, 40)
        )
    ).apply {
        cornerRadius = 18f * density
        setStroke((1f * density).toInt().coerceAtLeast(1), Color.argb(80, 255, 255, 255))
    }

    fun glassAccentButton(density: Float, accent: Int, radiusDp: Int = 14): GradientDrawable {
        val top = ColorUtils.blendARGB(accent, Color.WHITE, 0.14f)
        val bottom = ColorUtils.blendARGB(accent, Color.BLACK, 0.10f)
        val rimColor = ColorUtils.setAlphaComponent(Color.WHITE, 72)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(top, bottom)).apply {
            cornerRadius = radiusDp * density
            setStroke((1f * density).toInt().coerceAtLeast(1), rimColor)
        }
    }

    fun glassIconCircle(
        density: Float,
        light: Boolean,
        privateMode: Boolean
    ): GradientDrawable = glassPill(density, light, privateMode, radiusDp = 22)

    fun homeBackdrop(light: Boolean, privateMode: Boolean): GradientDrawable {
        val colors = when {
            privateMode -> intArrayOf(
                Color.argb(175, 28, 18, 48),
                Color.argb(145, 16, 12, 28)
            )
            light -> intArrayOf(
                Color.argb(122, 16, 22, 34),
                Color.argb(150, 12, 16, 26)
            )
            else -> intArrayOf(
                Color.argb(142, 12, 15, 24),
                Color.argb(176, 8, 10, 16)
            )
        }
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors)
    }

    fun applyWallpaperBlur(view: View, radiusPx: Float = WALLPAPER_BLUR_RADIUS) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            view.setRenderEffect(
                if (radiusPx > 0f) {
                    RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
                } else {
                    null
                }
            )
        }
    }

    fun applyWindowBlur(window: Window?, radiusPx: Int = WINDOW_BLUR_RADIUS) {
        window ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = radiusPx
                }
            }
        }
    }

    fun applyTransparentSystemBars(window: Window) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                window.isStatusBarContrastEnforced = false
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
    }
}
