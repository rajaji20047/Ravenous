package com.ravenous.browser

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.widget.Switch
import androidx.core.graphics.ColorUtils

/**
 * Modern frosted glass pill toggle redesign (52x30dp track, crisp elevated circular thumb,
 * specular rim stroke, vibrant accent glow when ON, translucent frosted slate when OFF).
 */
object SlimToggleStyle {
    fun apply(toggle: Switch, isDark: Boolean, accentColor: Int) {
        val density = toggle.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density + 0.5f).toInt()
        fun dpf(value: Float): Float = value * density

        val onTrackTop = ColorUtils.blendARGB(accentColor, Color.WHITE, 0.14f)
        val onTrackBottom = ColorUtils.blendARGB(accentColor, Color.BLACK, 0.08f)
        val onRim = ColorUtils.setAlphaComponent(Color.WHITE, 92)

        val offTrackTop = if (isDark) Color.argb(190, 64, 70, 88) else Color.argb(215, 208, 214, 226)
        val offTrackBottom = if (isDark) Color.argb(175, 42, 47, 62) else Color.argb(200, 186, 194, 210)
        val offRim = if (isDark) Color.argb(66, 255, 255, 255) else Color.argb(140, 255, 255, 255)

        val disabledOn = ColorUtils.setAlphaComponent(accentColor, 105)
        val disabledOff = if (isDark) Color.argb(80, 72, 78, 96) else Color.argb(90, 175, 182, 196)

        fun pillTrack(top: Int, bottom: Int, stroke: Int): GradientDrawable =
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpf(15f)
                setSize(dp(52), dp(30))
                setStroke(dp(1).coerceAtLeast(1), stroke)
            }

        val track = StateListDrawable().apply {
            addState(
                intArrayOf(-android.R.attr.state_enabled, android.R.attr.state_checked),
                pillTrack(disabledOn, disabledOn, Color.argb(40, 255, 255, 255))
            )
            addState(
                intArrayOf(-android.R.attr.state_enabled),
                pillTrack(disabledOff, disabledOff, offRim)
            )
            addState(
                intArrayOf(android.R.attr.state_checked),
                pillTrack(onTrackTop, onTrackBottom, onRim)
            )
            addState(
                intArrayOf(),
                pillTrack(offTrackTop, offTrackBottom, offRim)
            )
        }

        fun pillThumb(fill: Int, stroke: Int): InsetDrawable {
            val circle = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fill)
                setSize(dp(22), dp(22))
                setStroke(dp(1).coerceAtLeast(1), stroke)
            }
            return InsetDrawable(circle, dp(4), dp(4), dp(4), dp(4))
        }

        val thumb = StateListDrawable().apply {
            addState(
                intArrayOf(-android.R.attr.state_enabled),
                pillThumb(Color.argb(180, 232, 236, 244), Color.argb(40, 0, 0, 0))
            )
            addState(
                intArrayOf(android.R.attr.state_checked),
                pillThumb(Color.WHITE, Color.argb(48, 0, 0, 0))
            )
            addState(
                intArrayOf(),
                pillThumb(
                    if (isDark) Color.rgb(232, 236, 244) else Color.WHITE,
                    Color.argb(38, 16, 21, 30)
                )
            )
        }

        toggle.showText = false
        toggle.textOn = ""
        toggle.textOff = ""
        toggle.thumbTintList = null
        toggle.trackTintList = null
        toggle.thumbDrawable = thumb
        toggle.trackDrawable = track
        toggle.splitTrack = false
        toggle.switchMinWidth = dp(52)
        toggle.switchPadding = dp(14)
        toggle.minWidth = dp(52)
        toggle.minHeight = dp(48)
        toggle.backgroundTintList = null

        val rippleColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(
                ColorUtils.setAlphaComponent(accentColor, 46),
                ColorUtils.setAlphaComponent(if (isDark) Color.WHITE else Color.rgb(80, 90, 110), 30)
            )
        )
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(14f)
            setColor(Color.WHITE)
        }
        toggle.background = RippleDrawable(rippleColors, null, mask)
    }
}
