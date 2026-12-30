package com.kabukabu.balancebar.core

import android.content.Context
import com.kabukabu.balancebar.R
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class BalanceDirection {
    LEFT,
    CENTER,
    RIGHT
}

enum class BalanceSource(val wireKey: String) {
    AUDIO_SYSTEM("audio_system"),
    SETTINGS_PROVIDER("settings_provider"),
    SETTINGS_CMD("settings_cmd"),
    LOCAL_SETTINGS("local_settings"),
    SAVED_PREFS("saved_prefs"),
    DEFAULT("default");

    companion object {
        fun fromWireKey(key: String): BalanceSource =
            entries.firstOrNull { it.wireKey == key } ?: DEFAULT
    }
}

object BalanceValue {
    const val MIN_PERCENT = -100
    const val MAX_PERCENT = 100
    const val STEP_PERCENT = 5
    const val DEFAULT_STEP_PERCENT = 5
    val STEP_CHOICES = listOf(1, 2, 5, 10, 20)

    const val CENTER_SNAP_THRESHOLD = 2
    const val DEFAULT_CENTER_SNAP = 2
    val CENTER_SNAP_CHOICES = listOf(0, 2, 4, 6)
    val QUICK_JUMP_VALUES = listOf(-50, -25, 0, 25, 50)

    fun clampStep(value: Int): Int = value.coerceIn(1, 50)

    fun clampCenterSnap(value: Int): Int = value.coerceIn(0, 10)

    fun clampPercent(value: Int): Int = value.coerceIn(MIN_PERCENT, MAX_PERCENT)

    fun clampNormalized(value: Float): Float {
        if (!value.isFinite()) return 0.0f
        val clamped = value.coerceIn(-1.0f, 1.0f)
        return if (clamped == -0.0f) 0.0f else clamped
    }

    fun toNormalized(percent: Int): Float = clampNormalized(clampPercent(percent) / 100.0f)

    fun fromNormalized(value: Float): Int {
        if (!value.isFinite()) return 0
        return clampPercent((value * 100.0f).roundToInt())
    }

    fun formatFloatForShell(value: Float): String {
        val normalized = clampNormalized(value)
        if (normalized == 0.0f) return "0.0"
        return String.format(Locale.US, "%.2f", normalized)
    }

    fun direction(percent: Int): BalanceDirection = when {
        percent < 0 -> BalanceDirection.LEFT
        percent > 0 -> BalanceDirection.RIGHT
        else -> BalanceDirection.CENTER
    }

    /**
     * Android AudioFlinger のバランス減衰挙動に合わせた左右出力目安 (%)。
     * 中央(0)=L100%/R100%、左100(-100)=L100%/R0%、右100(+100)=L0%/R100%。
     */
    fun leftOutputPercent(percent: Int): Int = (100 - clampPercent(percent)).coerceIn(0, 100)

    fun rightOutputPercent(percent: Int): Int = (100 + clampPercent(percent)).coerceIn(0, 100)

    fun snapNearCenter(percent: Int, threshold: Int = CENTER_SNAP_THRESHOLD): Int {
        val clamped = clampPercent(percent)
        val snap = clampCenterSnap(threshold)
        return if (snap > 0 && abs(clamped) <= snap) 0 else clamped
    }

    /** 指定ステップ幅の倍数に丸める（ステップ吸着モード用）。 */
    fun snapToStep(percent: Int, step: Int): Int {
        val safeStep = clampStep(step)
        val rounded = (percent.toFloat() / safeStep).roundToInt() * safeStep
        return clampPercent(rounded)
    }

    /**
     * 0 付近でも正負対称にティック境界を判定するためのバケット番号。
     * Kotlin の `/` は 0 方向切り捨てで -4..+4 が同一バケットになるため floorDiv を用いる。
     */
    fun tickBucket(percent: Int, step: Int): Int {
        val safeStep = clampStep(step)
        return Math.floorDiv(clampPercent(percent), safeStep)
    }

    fun formatLabel(context: Context, percent: Int): String = when {
        percent < 0 -> context.getString(R.string.balance_left_value, abs(percent))
        percent > 0 -> context.getString(R.string.balance_right_value, percent)
        else -> context.getString(R.string.balance_center)
    }

    fun formatCompact(context: Context, percent: Int): String = when {
        percent < 0 -> context.getString(R.string.balance_left_compact, abs(percent))
        percent > 0 -> context.getString(R.string.balance_right_compact, percent)
        else -> context.getString(R.string.balance_center)
    }

    fun sourceDisplayName(context: Context, source: BalanceSource): String = when (source) {
        BalanceSource.AUDIO_SYSTEM -> context.getString(R.string.source_audio_system)
        BalanceSource.SETTINGS_PROVIDER -> context.getString(R.string.source_settings_provider)
        BalanceSource.SETTINGS_CMD -> context.getString(R.string.source_settings_cmd)
        BalanceSource.LOCAL_SETTINGS -> context.getString(R.string.source_local_settings)
        BalanceSource.SAVED_PREFS -> context.getString(R.string.source_saved_prefs)
        BalanceSource.DEFAULT -> context.getString(R.string.source_default)
    }
}
