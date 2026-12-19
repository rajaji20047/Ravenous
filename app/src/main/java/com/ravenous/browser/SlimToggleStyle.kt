package com.ravenous.browser

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.widget.Switch
import androidx.core.graphics.ColorUtils

object SlimToggleStyle {
    private class LineTrack(
        private val density: Float,
        private val colors: ColorStateList
    ) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2f * density
            strokeCap = Paint.Cap.ROUND
            color = colors.defaultColor
        }

        override fun draw(canvas: Canvas) {
            val inset = 8f * density
            canvas.drawLine(
                bounds.left + inset,
                bounds.exactCenterY(),
                bounds.right - inset,
                bounds.exactCenterY(),
                paint
            )
        }

        override fun getIntrinsicHeight(): Int = (16f * density + 0.5f).toInt()
        override fun getIntrinsicWidth(): Int = (64f * density + 0.5f).toInt()
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        override fun isStateful(): Boolean = true

        override fun onStateChange(state: IntArray): Boolean {
            val next = colors.getColorForState(state, colors.defaultColor)
            if (paint.color == next) return false
            paint.color = next
            invalidateSelf()
            return true
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }
    }

    fun apply(toggle: Switch, isDark: Boolean, accentColor: Int) {
        val density = toggle.resources.displayMetrics.density
        val uncheckedThumb = if (isDark) Color.rgb(102, 112, 124) else Color.rgb(245, 246, 248)
        val uncheckedTrack = if (isDark) Color.rgb(117, 126, 138) else Color.rgb(132, 142, 154)

        fun dp(value: Int): Int = (value * density + 0.5f).toInt()

        fun colors(checked: Int, unchecked: Int): ColorStateList = ColorStateList(
            arrayOf(
                intArrayOf(-android.R.attr.state_enabled, android.R.attr.state_checked),
                intArrayOf(-android.R.attr.state_enabled),
                intArrayOf(android.R.attr.state_checked),
                intArrayOf()
            ),
            intArrayOf(
                ColorUtils.setAlphaComponent(checked, 97),
                ColorUtils.setAlphaComponent(unchecked, 97),
                checked,
                unchecked
            )
        )

        toggle.showText = false
        toggle.thumbDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setSize(dp(16), dp(16))
        }
        toggle.thumbTintList = colors(accentColor, uncheckedThumb)
        toggle.trackTintList = null
        toggle.trackDrawable = LineTrack(density, colors(accentColor, uncheckedTrack))
        toggle.splitTrack = true
        toggle.switchMinWidth = dp(64)
        toggle.switchPadding = dp(16)
        toggle.minWidth = dp(64)
        toggle.minHeight = dp(48)
        toggle.backgroundTintList = null

        val rippleColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(
                ColorUtils.setAlphaComponent(accentColor, 40),
                ColorUtils.setAlphaComponent(uncheckedThumb, 30)
            )
        )
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        }
        toggle.background = RippleDrawable(rippleColors, null, mask)
    }
}
