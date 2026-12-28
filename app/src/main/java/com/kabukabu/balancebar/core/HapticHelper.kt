package com.kabukabu.balancebar.core

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

enum class HapticStrength {
    TICK,
    DETENT_STRONG,
    EDGE_STRONG
}

object HapticHelper {

    fun performViewHaptic(view: View, strength: HapticStrength) {
        val constant = when (strength) {
            HapticStrength.TICK ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    HapticFeedbackConstants.TEXT_HANDLE_MOVE
                } else {
                    HapticFeedbackConstants.CLOCK_TICK
                }

            HapticStrength.DETENT_STRONG -> HapticFeedbackConstants.LONG_PRESS
            HapticStrength.EDGE_STRONG -> HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(constant)
    }

    fun performWidgetHaptic(context: Context, strength: HapticStrength) {
        val vibrator = resolveVibrator(context) ?: return
        if (!vibrator.hasVibrator()) return

        try {
            val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                when (strength) {
                    HapticStrength.TICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                    HapticStrength.DETENT_STRONG -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                    HapticStrength.EDGE_STRONG -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
                }
            } else {
                when (strength) {
                    HapticStrength.TICK -> VibrationEffect.createOneShot(12L, 80)
                    HapticStrength.DETENT_STRONG -> VibrationEffect.createOneShot(28L, 190)
                    HapticStrength.EDGE_STRONG -> VibrationEffect.createWaveform(longArrayOf(0L, 20L, 45L, 24L), intArrayOf(0, 180, 0, 220), -1)
                }
            }
            vibrator.vibrate(effect)
        } catch (_: Throwable) {
            // 端末依存のバイブレータ例外は操作を妨げないよう無視
        }
    }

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
