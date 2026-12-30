package com.kabukabu.balancebar.core

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

enum class HapticLevel(val wireKey: String) {
    OFF("off"),
    LIGHT("light"),
    MEDIUM("medium"),
    STRONG("strong");

    companion object {
        fun fromWireKey(key: String?): HapticLevel =
            entries.firstOrNull { it.wireKey == key } ?: MEDIUM
    }
}

enum class HapticStrength {
    TICK,
    CLICK,
    DETENT_STRONG,
    EDGE_STRONG
}

object HapticHelper {

    fun performViewHaptic(
        view: View,
        strength: HapticStrength,
        level: HapticLevel = HapticLevel.MEDIUM
    ) {
        if (level == HapticLevel.OFF) return
        if (vibrateWithLevel(view.context, strength, level)) {
            return
        }
        performFallbackViewFeedback(view, strength)
    }

    fun performWidgetHaptic(
        context: Context,
        strength: HapticStrength,
        level: HapticLevel = HapticLevel.MEDIUM
    ) {
        if (level == HapticLevel.OFF) return
        vibrateWithLevel(context, strength, level)
    }

    private fun vibrateWithLevel(
        context: Context,
        strength: HapticStrength,
        level: HapticLevel
    ): Boolean {
        val vibrator = resolveVibrator(context) ?: return false
        if (!vibrator.hasVibrator()) return false

        return try {
            val effect = buildEffect(vibrator, strength, level) ?: return false
            vibrator.vibrate(effect)
            true
        } catch (_: Throwable) {
            // 端末依存のバイブレータ例外は操作を妨げないようフォールバックへ任せる
            false
        }
    }

    private fun buildEffect(
        vibrator: Vibrator,
        strength: HapticStrength,
        level: HapticLevel
    ): VibrationEffect? {
        val scale = when (level) {
            HapticLevel.OFF -> return null
            HapticLevel.LIGHT -> 0.38f
            HapticLevel.MEDIUM -> 0.68f
            HapticLevel.STRONG -> 1.0f
        }

        // API 30+ (Android 11+): リニアモーター等の高品質プリミティブ合成を優先使用
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            buildPrimitiveComposition(vibrator, strength, scale)?.let { return it }
        }

        // 振幅制御対応端末はレベルに応じて滑らかに強弱を付け分ける
        if (vibrator.hasAmplitudeControl()) {
            return when (strength) {
                HapticStrength.TICK -> VibrationEffect.createOneShot(
                    durationMsFor(level, light = 8L, medium = 11L, strong = 15L),
                    amplitudeFor(scale, base = 135)
                )

                HapticStrength.CLICK -> VibrationEffect.createOneShot(
                    durationMsFor(level, light = 12L, medium = 16L, strong = 22L),
                    amplitudeFor(scale, base = 180)
                )

                HapticStrength.DETENT_STRONG -> VibrationEffect.createOneShot(
                    durationMsFor(level, light = 16L, medium = 24L, strong = 32L),
                    amplitudeFor(scale, base = 230)
                )

                HapticStrength.EDGE_STRONG -> {
                    val firstAmp = amplitudeFor(scale, base = 190)
                    val secondAmp = amplitudeFor(scale, base = 245)
                    VibrationEffect.createWaveform(
                        longArrayOf(0L, 16L, 38L, 20L),
                        intArrayOf(0, firstAmp, 0, secondAmp),
                        -1
                    )
                }
            }
        }

        // 振幅制御非対応端末は定義済みエフェクトまたは短い OneShot にフォールバック
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (strength) {
                HapticStrength.TICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                HapticStrength.CLICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                HapticStrength.DETENT_STRONG -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                HapticStrength.EDGE_STRONG -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
            }
        } else {
            when (strength) {
                HapticStrength.TICK -> VibrationEffect.createOneShot(10L, VibrationEffect.DEFAULT_AMPLITUDE)
                HapticStrength.CLICK -> VibrationEffect.createOneShot(16L, VibrationEffect.DEFAULT_AMPLITUDE)
                HapticStrength.DETENT_STRONG -> VibrationEffect.createOneShot(26L, VibrationEffect.DEFAULT_AMPLITUDE)
                HapticStrength.EDGE_STRONG -> VibrationEffect.createWaveform(
                    longArrayOf(0L, 18L, 42L, 22L),
                    -1
                )
            }
        }
    }

    private fun buildPrimitiveComposition(
        vibrator: Vibrator,
        strength: HapticStrength,
        scale: Float
    ): VibrationEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            when (strength) {
                HapticStrength.TICK -> {
                    val primitive = when {
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK) ->
                            VibrationEffect.Composition.PRIMITIVE_LOW_TICK

                        vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK) ->
                            VibrationEffect.Composition.PRIMITIVE_TICK

                        else -> return null
                    }
                    VibrationEffect.startComposition()
                        .addPrimitive(primitive, (scale * 0.75f).coerceIn(0.2f, 1.0f))
                        .compose()
                }

                HapticStrength.CLICK -> {
                    if (!vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
                        return null
                    }
                    VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, (scale * 0.85f).coerceIn(0.25f, 1.0f))
                        .compose()
                }

                HapticStrength.DETENT_STRONG -> {
                    val hasThud = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD)
                    val hasClick = vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)
                    when {
                        hasClick && hasThud -> VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale)
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, (scale * 0.7f).coerceIn(0.25f, 1.0f), 12)
                            .compose()

                        hasClick -> VibrationEffect.startComposition()
                            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale)
                            .compose()

                        else -> null
                    }
                }

                HapticStrength.EDGE_STRONG -> {
                    if (!vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
                        return null
                    }
                    VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, (scale * 0.85f).coerceIn(0.3f, 1.0f))
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, scale, 36)
                        .compose()
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun performFallbackViewFeedback(view: View, strength: HapticStrength) {
        val constant = when (strength) {
            HapticStrength.TICK -> when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                    HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 ->
                    HapticFeedbackConstants.TEXT_HANDLE_MOVE
                else -> HapticFeedbackConstants.CLOCK_TICK
            }

            HapticStrength.CLICK -> HapticFeedbackConstants.CONTEXT_CLICK

            HapticStrength.DETENT_STRONG ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.CONFIRM
                } else {
                    HapticFeedbackConstants.LONG_PRESS
                }

            HapticStrength.EDGE_STRONG ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.REJECT
                } else {
                    HapticFeedbackConstants.LONG_PRESS
                }
        }
        view.performHapticFeedback(constant)
    }

    private fun durationMsFor(level: HapticLevel, light: Long, medium: Long, strong: Long): Long =
        when (level) {
            HapticLevel.OFF -> 0L
            HapticLevel.LIGHT -> light
            HapticLevel.MEDIUM -> medium
            HapticLevel.STRONG -> strong
        }

    private fun amplitudeFor(scale: Float, base: Int): Int =
        (base * scale).toInt().coerceIn(24, 255)

    @Suppress("DEPRECATION")
    private fun resolveVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
