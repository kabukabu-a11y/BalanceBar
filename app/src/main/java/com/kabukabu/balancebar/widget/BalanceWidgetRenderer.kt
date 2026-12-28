package com.kabukabu.balancebar.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.TypedValue
import androidx.core.content.ContextCompat
import com.kabukabu.balancebar.R
import com.kabukabu.balancebar.core.BalanceValue
import kotlin.math.abs

/**
 * ウィジェットの中央原点カプセルバーを高DPI Bitmap として描画する。
 * 本体 Compose UI（CenteredBalanceSlider）と同じ造形・色ルールで統一。
 */
object BalanceWidgetRenderer {

    fun renderBarBitmap(
        context: Context,
        balancePercent: Int,
        isConnected: Boolean,
        widthDp: Int
    ): Bitmap {
        val density = context.resources.displayMetrics.density
        val clampedWidthDp = widthDp.coerceIn(110, 420)
        val widthPx = (clampedWidthDp * density).toInt().coerceIn(220, 1080)
        val heightPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            40f,
            context.resources.displayMetrics
        ).toInt().coerceAtLeast(80)

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val clamped = BalanceValue.clampPercent(balancePercent)
        val trackColor = ContextCompat.getColor(context, R.color.widget_track_bg)
        val leftColor = ContextCompat.getColor(context, R.color.widget_accent_left)
        val rightColor = ContextCompat.getColor(context, R.color.widget_accent_right)
        val centerColor = ContextCompat.getColor(context, R.color.widget_text_primary)
        val tickColor = ContextCompat.getColor(context, R.color.widget_tick)
        val cardColor = ContextCompat.getColor(context, R.color.widget_card_bg)

        val activeColor = when {
            clamped < 0 -> leftColor
            clamped > 0 -> rightColor
            else -> centerColor
        }
        val fillAlpha = if (isConnected) 255 else 120

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val inset = 9f * density
        val trackHeight = 24f * density
        val centerY = heightPx / 2f
        val trackTop = centerY - trackHeight / 2f
        val trackBottom = centerY + trackHeight / 2f
        val trackLeft = inset
        val trackRight = widthPx - inset
        val trackWidth = (trackRight - trackLeft).coerceAtLeast(1f)
        val trackRadius = trackHeight / 2f
        val centerX = trackLeft + trackWidth / 2f
        val currentX = trackLeft + trackWidth * ((clamped + 100f) / 200f)

        // 背景カプセルトラック
        paint.style = Paint.Style.FILL
        paint.color = trackColor
        canvas.drawRoundRect(
            RectF(trackLeft, trackTop, trackRight, trackBottom),
            trackRadius,
            trackRadius,
            paint
        )

        // 25% 刻みのティックドット
        paint.color = tickColor
        val tickRadius = 1.6f * density
        for (tick in listOf(-75f, -50f, -25f, 25f, 50f, 75f)) {
            val tx = trackLeft + trackWidth * ((tick + 100f) / 200f)
            canvas.drawCircle(tx, centerY, tickRadius, paint)
        }

        // 中央起点のアクティブ塗り
        if (abs(clamped) > 0) {
            paint.color = activeColor
            paint.alpha = fillAlpha
            val minFill = 4f * density
            val fillLeft = minOf(centerX, currentX)
            val fillRight = maxOf(centerX, currentX).coerceAtLeast(fillLeft + minFill)
            canvas.drawRoundRect(
                RectF(fillLeft, trackTop, fillRight, trackBottom),
                trackRadius * 0.65f,
                trackRadius * 0.65f,
                paint
            )
            paint.alpha = 255
        }

        // 中央目盛り線（デテント）
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = (if (clamped == 0) 2.6f else 1.8f) * density
        paint.color = centerColor
        paint.alpha = if (clamped == 0) 235 else 130
        val lineHalf = trackHeight / 2f + 3f * density
        canvas.drawLine(centerX, centerY - lineHalf, centerX, centerY + lineHalf, paint)
        paint.alpha = 255

        // つまみハンドル（外縁ギャップ付きカプセル）
        paint.style = Paint.Style.FILL
        val thumbW = 5.5f * density
        val thumbH = 31f * density
        val gap = 2.2f * density
        paint.color = cardColor
        canvas.drawRoundRect(
            RectF(
                currentX - thumbW / 2f - gap,
                centerY - thumbH / 2f - gap,
                currentX + thumbW / 2f + gap,
                centerY + thumbH / 2f + gap
            ),
            (thumbW + gap * 2f) / 2f,
            (thumbW + gap * 2f) / 2f,
            paint
        )

        paint.color = activeColor
        paint.alpha = if (isConnected) 255 else 140
        canvas.drawRoundRect(
            RectF(
                currentX - thumbW / 2f,
                centerY - thumbH / 2f,
                currentX + thumbW / 2f,
                centerY + thumbH / 2f
            ),
            thumbW / 2f,
            thumbW / 2f,
            paint
        )

        return bitmap
    }
}
