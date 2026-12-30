package com.kabukabu.balancebar.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kabukabu.balancebar.R
import com.kabukabu.balancebar.core.BalanceValue
import com.kabukabu.balancebar.core.HapticHelper
import com.kabukabu.balancebar.core.HapticLevel
import com.kabukabu.balancebar.core.HapticStrength
import com.kabukabu.balancebar.ui.theme.LocalBalanceColors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * M3 Expressive の太いカプセル型・中央原点スライダー。
 * - 左寄り / 右寄りで塗り色が変わる
 * - 中央の目盛り（デテント）と 25% 刻みティック
 * - ドラッグ中の値インジケータ吹き出しとつまみ伸縮
 * - 設定に応じた中央スナップ・ステップ吸着・触覚フィードバック
 */
@Composable
fun CenteredBalanceSlider(
    valuePercent: Int,
    onValuePreview: (Int) -> Unit,
    onValueCommit: (Int) -> Unit,
    enabled: Boolean,
    centerSnapThreshold: Int = BalanceValue.DEFAULT_CENTER_SNAP,
    stepPercent: Int = BalanceValue.DEFAULT_STEP_PERCENT,
    snapToStep: Boolean = false,
    hapticLevel: HapticLevel = HapticLevel.MEDIUM,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val balanceColors = LocalBalanceColors.current
    val colorScheme = MaterialTheme.colorScheme

    val latestValue by rememberUpdatedState(valuePercent)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestCenterSnap by rememberUpdatedState(centerSnapThreshold)
    val latestStep by rememberUpdatedState(stepPercent)
    val latestSnapToStep by rememberUpdatedState(snapToStep)
    val latestHapticLevel by rememberUpdatedState(hapticLevel)
    val latestOnPreview by rememberUpdatedState(onValuePreview)
    val latestOnCommit by rememberUpdatedState(onValueCommit)

    var isDragging by remember { mutableStateOf(false) }

    val thumbWidth by animateDpAsState(
        targetValue = if (isDragging) 10.dp else 7.dp,
        label = "thumbWidth"
    )
    val thumbHeight by animateDpAsState(
        targetValue = if (isDragging) 56.dp else 50.dp,
        label = "thumbHeight"
    )

    val trackHeight = 42.dp
    val horizontalInset = 12.dp
    val insetPx = with(density) { horizontalInset.toPx() }
    val trackHeightPx = with(density) { trackHeight.toPx() }

    val activeFillColor = when {
        valuePercent < 0 -> balanceColors.leftAccent
        valuePercent > 0 -> balanceColors.rightAccent
        else -> balanceColors.centerDot
    }

    val clampedValue = BalanceValue.clampPercent(valuePercent)
    val a11yDescription = context.getString(R.string.slider_a11y_description)

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
                .semantics {
                    contentDescription = a11yDescription
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = clampedValue.toFloat(),
                        range = BalanceValue.MIN_PERCENT.toFloat()..BalanceValue.MAX_PERCENT.toFloat(),
                        steps = 0
                    )
                    setProgress { target ->
                        val next = BalanceValue.clampPercent(target.roundToInt())
                        latestOnPreview(next)
                        latestOnCommit(next)
                        true
                    }
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            val totalWidthPx = with(density) { maxWidth.toPx() }
            val usableWidthPx = (totalWidthPx - insetPx * 2f).coerceAtLeast(1f)
            val fraction = (clampedValue - BalanceValue.MIN_PERCENT) / 200f
            val thumbCenterX = insetPx + usableWidthPx * fraction
            val bubbleText = BalanceValue.formatCompact(context, clampedValue)

            // ドラッグ時の値インジケータ吹き出し
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        val estimatedWidthDp = (bubbleText.length * 10 + 26).coerceIn(52, 92)
                        val bubbleHalfPx = with(density) { (estimatedWidthDp / 2f).dp.toPx() }
                        val x = (thumbCenterX - bubbleHalfPx)
                            .roundToInt()
                            .coerceIn(0, (totalWidthPx - bubbleHalfPx * 2f).roundToInt().coerceAtLeast(0))
                        IntOffset(x, 0)
                    }
            ) {
                if (isDragging) {
                    val bubbleBg = when {
                        clampedValue < 0 -> balanceColors.leftAccent
                        clampedValue > 0 -> balanceColors.rightAccent
                        else -> colorScheme.inverseSurface
                    }
                    val bubbleFg = when {
                        clampedValue < 0 -> colorScheme.onPrimary
                        clampedValue > 0 -> colorScheme.onTertiary
                        else -> colorScheme.inverseOnSurface
                    }
                    Box(
                        modifier = Modifier
                            .shadow(elevation = 4.dp, shape = RoundedCornerShape(999.dp))
                            .background(color = bubbleBg, shape = RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = bubbleText,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = bubbleFg,
                            maxLines = 1
                        )
                    }
                }
            }

            // タップ & ドラッグ共通の操作トラック
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (!latestEnabled) {
                                // 無効状態でも通知のため commit を呼ぶ（親側で権限ダイアログ等を開く）
                                latestOnCommit(latestValue)
                                return@awaitEachGesture
                            }

                            val width = size.width.toFloat()
                            val usable = (width - insetPx * 2f).coerceAtLeast(1f)

                            fun xToPercent(x: Float): Int {
                                val ratio = ((x - insetPx) / usable).coerceIn(0f, 1f)
                                val raw = (BalanceValue.MIN_PERCENT + ratio * 200f).roundToInt()
                                val stepped = if (latestSnapToStep) {
                                    BalanceValue.snapToStep(raw, latestStep)
                                } else {
                                    raw
                                }
                                return BalanceValue.snapNearCenter(stepped, latestCenterSnap)
                            }

                            fun emitWithHaptic(prev: Int, next: Int) {
                                if (next == prev) return
                                val tickStep = if (latestSnapToStep) {
                                    BalanceValue.clampStep(latestStep)
                                } else {
                                    BalanceValue.STEP_PERCENT
                                }
                                val strength = when {
                                    next == 0 && prev != 0 -> HapticStrength.DETENT_STRONG
                                    (next == BalanceValue.MIN_PERCENT || next == BalanceValue.MAX_PERCENT) &&
                                        prev != next -> HapticStrength.EDGE_STRONG
                                    (prev < 0 && next > 0) || (prev > 0 && next < 0) ->
                                        HapticStrength.DETENT_STRONG
                                    latestSnapToStep -> HapticStrength.TICK
                                    BalanceValue.tickBucket(next, tickStep) !=
                                        BalanceValue.tickBucket(prev, tickStep) -> HapticStrength.TICK
                                    else -> null
                                }
                                if (strength != null) {
                                    HapticHelper.performViewHaptic(view, strength, latestHapticLevel)
                                }
                            }

                            isDragging = true
                            var current = latestValue
                            try {
                                val startTarget = xToPercent(down.position.x)
                                emitWithHaptic(current, startTarget)
                                current = startTarget
                                latestOnPreview(current)

                                val activePointerId = down.id
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == activePointerId }
                                        ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    change.consume()
                                    val next = xToPercent(change.position.x)
                                    if (next != current) {
                                        emitWithHaptic(current, next)
                                        current = next
                                        latestOnPreview(current)
                                    }
                                }
                            } finally {
                                isDragging = false
                            }
                            latestOnCommit(current)
                        }
                    }
            ) {
                val centerY = size.height / 2f
                val trackLeft = insetPx
                val trackRight = size.width - insetPx
                val trackWidth = (trackRight - trackLeft).coerceAtLeast(1f)
                val trackTop = centerY - trackHeightPx / 2f
                val trackRadius = trackHeightPx / 2f
                val centerX = trackLeft + trackWidth / 2f
                val currentX = trackLeft + trackWidth * ((clampedValue + 100f) / 200f)

                // 背景カプセルトラック
                drawRoundRect(
                    color = balanceColors.trackBackground,
                    topLeft = Offset(trackLeft, trackTop),
                    size = Size(trackWidth, trackHeightPx),
                    cornerRadius = CornerRadius(trackRadius, trackRadius)
                )

                // 25% 刻みの目盛りドット（中央以外）
                val tickPositions = listOf(-75f, -50f, -25f, 25f, 50f, 75f)
                val tickRadius = 2.2.dp.toPx()
                for (tick in tickPositions) {
                    val tx = trackLeft + trackWidth * ((tick + 100f) / 200f)
                    drawCircle(
                        color = balanceColors.tickColor,
                        radius = tickRadius,
                        center = Offset(tx, centerY)
                    )
                }

                // 中央起点のアクティブ塗り
                if (abs(clampedValue) > 0) {
                    val fillLeft = minOf(centerX, currentX)
                    val fillWidth = abs(currentX - centerX).coerceAtLeast(6.dp.toPx())
                    val fillColor = if (enabled) activeFillColor else activeFillColor.copy(alpha = 0.45f)
                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(fillLeft, trackTop),
                        size = Size(fillWidth, trackHeightPx),
                        cornerRadius = CornerRadius(trackRadius * 0.6f, trackRadius * 0.6f)
                    )
                }

                // 中央の明確な目盛り線（デテント）
                val centerLineHalfH = (trackHeightPx / 2f) + 4.dp.toPx()
                drawLine(
                    color = if (clampedValue == 0) {
                        balanceColors.centerDot
                    } else {
                        colorScheme.onSurface.copy(alpha = 0.48f)
                    },
                    start = Offset(centerX, centerY - centerLineHalfH),
                    end = Offset(centerX, centerY + centerLineHalfH),
                    strokeWidth = if (clampedValue == 0) 3.dp.toPx() else 2.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // 中央にいるときはドットインジケータも強調
                if (clampedValue == 0) {
                    drawCircle(
                        color = colorScheme.surface,
                        radius = 8.dp.toPx(),
                        center = Offset(centerX, centerY)
                    )
                }

                // M3 Expressive 風の縦長カプセルつまみ（ハンドル）
                val tw = thumbWidth.toPx()
                val th = thumbHeight.toPx()
                val handleBorder = 3.dp.toPx()
                val handleLeft = currentX - tw / 2f
                val handleTop = centerY - th / 2f

                // 外縁ギャップ（トラックとコントラストを出す）
                drawRoundRect(
                    color = colorScheme.surfaceContainerLow,
                    topLeft = Offset(handleLeft - handleBorder, handleTop - handleBorder),
                    size = Size(tw + handleBorder * 2f, th + handleBorder * 2f),
                    cornerRadius = CornerRadius((tw + handleBorder * 2f) / 2f, (tw + handleBorder * 2f) / 2f)
                )
                drawRoundRect(
                    color = if (enabled) activeFillColor else activeFillColor.copy(alpha = 0.5f),
                    topLeft = Offset(handleLeft, handleTop),
                    size = Size(tw, th),
                    cornerRadius = CornerRadius(tw / 2f, tw / 2f)
                )
            }
        }
    }
}
