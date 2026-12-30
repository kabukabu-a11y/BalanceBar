package com.kabukabu.balancebar.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class StoredBalance(
    val percent: Int = 0,
    val source: BalanceSource = BalanceSource.DEFAULT,
    val lastUpdatedMs: Long = 0L
)

/** 再生デバイス別プリセット */
data class DevicePreset(
    val deviceKey: String,
    val displayName: String,
    val kind: PlaybackDeviceKind,
    val percent: Int,
    val updatedAtMs: Long = 0L
)

data class BalanceSettings(
    /** アプリ内 ± ボタン1回で動く値 */
    val appStepPercent: Int = BalanceValue.DEFAULT_STEP_PERCENT,
    /** ウィジェット ± ボタン1回で動く値 */
    val widgetStepPercent: Int = BalanceValue.DEFAULT_STEP_PERCENT,
    /** デバイスが切り替わったらプリセットを自動適用する */
    val autoApplyPreset: Boolean = true,
    /** 触覚フィードバックの強さ (OFF / 弱 / 標準 / 強) */
    val hapticLevel: HapticLevel = HapticLevel.MEDIUM,
    /** スライダーの中央スナップ幅 (0 = OFF) */
    val centerSnapThreshold: Int = BalanceValue.DEFAULT_CENTER_SNAP,
    /** スライダーをアプリ内刻み値に吸着させるか */
    val sliderSnapToStep: Boolean = false,
    val presets: List<DevicePreset> = emptyList()
) {
    fun presetFor(deviceKey: String?): DevicePreset? =
        presets.firstOrNull { it.deviceKey == deviceKey }
}

class BalanceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(readInitial())
    val state: StateFlow<StoredBalance> = _state.asStateFlow()

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<BalanceSettings> = _settings.asStateFlow()

    private fun readInitial(): StoredBalance {
        return try {
            val percent = BalanceValue.clampPercent(prefs.getInt(KEY_BALANCE_PERCENT, 0))
            val sourceKey = prefs.getString(KEY_BALANCE_SOURCE, BalanceSource.DEFAULT.wireKey)
                ?: BalanceSource.DEFAULT.wireKey
            val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
            StoredBalance(
                percent = percent,
                source = BalanceSource.fromWireKey(sourceKey),
                lastUpdatedMs = updatedAt
            )
        } catch (_: Throwable) {
            StoredBalance()
        }
    }

    fun getCurrent(): StoredBalance = _state.value

    fun save(percent: Int, source: BalanceSource) {
        val clamped = BalanceValue.clampPercent(percent)
        val now = System.currentTimeMillis()
        prefs.edit()
            .putInt(KEY_BALANCE_PERCENT, clamped)
            .putString(KEY_BALANCE_SOURCE, source.wireKey)
            .putLong(KEY_UPDATED_AT, now)
            .apply()
        _state.value = StoredBalance(
            percent = clamped,
            source = source,
            lastUpdatedMs = now
        )
    }

    // ---- 設定 (刻み値 / 触覚 / 細かい調節 / プリセット) ----

    fun getSettings(): BalanceSettings = _settings.value

    fun setAppStep(stepPercent: Int) {
        val step = BalanceValue.clampStep(stepPercent)
        prefs.edit().putInt(KEY_APP_STEP, step).apply()
        _settings.value = _settings.value.copy(appStepPercent = step)
    }

    fun setWidgetStep(stepPercent: Int) {
        val step = BalanceValue.clampStep(stepPercent)
        prefs.edit().putInt(KEY_WIDGET_STEP, step).apply()
        _settings.value = _settings.value.copy(widgetStepPercent = step)
    }

    fun setAutoApplyPreset(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_APPLY_PRESET, enabled).apply()
        _settings.value = _settings.value.copy(autoApplyPreset = enabled)
    }

    fun setHapticLevel(level: HapticLevel) {
        prefs.edit().putString(KEY_HAPTIC_LEVEL, level.wireKey).apply()
        _settings.value = _settings.value.copy(hapticLevel = level)
    }

    fun setCenterSnapThreshold(threshold: Int) {
        val clamped = BalanceValue.clampCenterSnap(threshold)
        prefs.edit().putInt(KEY_CENTER_SNAP, clamped).apply()
        _settings.value = _settings.value.copy(centerSnapThreshold = clamped)
    }

    fun setSliderSnapToStep(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SLIDER_SNAP_STEP, enabled).apply()
        _settings.value = _settings.value.copy(sliderSnapToStep = enabled)
    }

    /** 現在デバイスのプリセットを保存 (既存があれば上書き)。 */
    fun savePreset(device: PlaybackDevice, percent: Int) {
        val preset = DevicePreset(
            deviceKey = device.key,
            displayName = device.displayName,
            kind = device.kind,
            percent = BalanceValue.clampPercent(percent),
            updatedAtMs = System.currentTimeMillis()
        )
        val next = _settings.value.presets.filterNot { it.deviceKey == device.key } + preset
        persistPresets(next)
    }

    fun deletePreset(deviceKey: String) {
        persistPresets(_settings.value.presets.filterNot { it.deviceKey == deviceKey })
    }

    private fun persistPresets(presets: List<DevicePreset>) {
        val sorted = presets.sortedByDescending { it.updatedAtMs }
        val array = JSONArray()
        for (p in sorted) {
            array.put(
                JSONObject()
                    .put("key", p.deviceKey)
                    .put("name", p.displayName)
                    .put("kind", p.kind.name)
                    .put("percent", p.percent)
                    .put("updatedAtMs", p.updatedAtMs)
            )
        }
        prefs.edit().putString(KEY_PRESETS_JSON, array.toString()).apply()
        _settings.value = _settings.value.copy(presets = sorted)
    }

    private fun readSettings(): BalanceSettings {
        val presets = mutableListOf<DevicePreset>()
        try {
            val raw = prefs.getString(KEY_PRESETS_JSON, null)
            if (!raw.isNullOrBlank()) {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val key = obj.optString("key")
                    if (key.isBlank()) continue
                    presets += DevicePreset(
                        deviceKey = key,
                        displayName = obj.optString("name", key),
                        kind = runCatching {
                            PlaybackDeviceKind.valueOf(obj.optString("kind"))
                        }.getOrDefault(PlaybackDeviceKind.OTHER),
                        percent = BalanceValue.clampPercent(obj.optInt("percent", 0)),
                        updatedAtMs = obj.optLong("updatedAtMs", 0L)
                    )
                }
            }
        } catch (_: Throwable) {
            // 壊れた保存値は無視して初期状態から始める
        }
        return try {
            BalanceSettings(
                appStepPercent = BalanceValue.clampStep(
                    prefs.getInt(KEY_APP_STEP, BalanceValue.DEFAULT_STEP_PERCENT)
                ),
                widgetStepPercent = BalanceValue.clampStep(
                    prefs.getInt(KEY_WIDGET_STEP, BalanceValue.DEFAULT_STEP_PERCENT)
                ),
                autoApplyPreset = prefs.getBoolean(KEY_AUTO_APPLY_PRESET, true),
                hapticLevel = HapticLevel.fromWireKey(
                    prefs.getString(KEY_HAPTIC_LEVEL, HapticLevel.MEDIUM.wireKey)
                ),
                centerSnapThreshold = BalanceValue.clampCenterSnap(
                    prefs.getInt(KEY_CENTER_SNAP, BalanceValue.DEFAULT_CENTER_SNAP)
                ),
                sliderSnapToStep = prefs.getBoolean(KEY_SLIDER_SNAP_STEP, false),
                presets = presets.sortedByDescending { it.updatedAtMs }
            )
        } catch (_: Throwable) {
            BalanceSettings(presets = presets.sortedByDescending { it.updatedAtMs })
        }
    }

    companion object {
        private const val PREFS_NAME = "balance_bar_prefs"
        private const val KEY_BALANCE_PERCENT = "balance_percent"
        private const val KEY_BALANCE_SOURCE = "balance_source"
        private const val KEY_UPDATED_AT = "updated_at_ms"
        private const val KEY_APP_STEP = "app_step_percent"
        private const val KEY_WIDGET_STEP = "widget_step_percent"
        private const val KEY_AUTO_APPLY_PRESET = "auto_apply_preset"
        private const val KEY_HAPTIC_LEVEL = "haptic_level"
        private const val KEY_CENTER_SNAP = "center_snap_threshold"
        private const val KEY_SLIDER_SNAP_STEP = "slider_snap_to_step"
        private const val KEY_PRESETS_JSON = "device_presets_json"
    }
}
