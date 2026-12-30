package com.kabukabu.balancebar.core

import android.content.Context
import android.provider.Settings
import com.kabukabu.balancebar.R
import com.kabukabu.balancebar.shizuku.ShizukuBridge
import com.kabukabu.balancebar.shizuku.ShizukuStatus
import com.kabukabu.balancebar.widget.BalanceWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BalanceUiState(
    val balancePercent: Int = 0,
    val previousBalancePercent: Int? = null,
    val appStepPercent: Int = BalanceValue.DEFAULT_STEP_PERCENT,
    val widgetStepPercent: Int = BalanceValue.DEFAULT_STEP_PERCENT,
    val autoApplyPreset: Boolean = true,
    val hapticLevel: HapticLevel = HapticLevel.MEDIUM,
    val centerSnapThreshold: Int = BalanceValue.DEFAULT_CENTER_SNAP,
    val sliderSnapToStep: Boolean = false,
    val currentDevice: PlaybackDevice? = null,
    val presets: List<DevicePreset> = emptyList(),
    val source: BalanceSource = BalanceSource.DEFAULT,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NotRunning,
    val isShizukuInstalled: Boolean = false,
    val isSyncing: Boolean = false,
    val errorMessage: String? = null,
    val statusNote: String? = null,
    val statusNoteIsWarning: Boolean = false
)

sealed class ApplyOutcome {
    data class Applied(val actualPercent: Int, val partialWarning: String?) : ApplyOutcome()
    data class ShizukuUnavailable(val status: ShizukuStatus) : ApplyOutcome()
    data class Failed(val message: String) : ApplyOutcome()
}

class BalanceController(
    context: Context,
    private val store: BalanceStore,
    val shizukuBridge: ShizukuBridge
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var liveThrottleJob: Job? = null
    private var liveWriteJob: Job? = null
    private var syncJob: Job? = null
    private var toneJob: Job? = null
    private var pendingLivePercent: Int? = null
    private var lastLiveSendMs = 0L
    private var applySeq = 0L

    private val _uiState = MutableStateFlow(
        BalanceUiState(
            balancePercent = store.getCurrent().percent,
            appStepPercent = store.getSettings().appStepPercent,
            widgetStepPercent = store.getSettings().widgetStepPercent,
            autoApplyPreset = store.getSettings().autoApplyPreset,
            hapticLevel = store.getSettings().hapticLevel,
            centerSnapThreshold = store.getSettings().centerSnapThreshold,
            sliderSnapToStep = store.getSettings().sliderSnapToStep,
            currentDevice = PlaybackDeviceDetector.currentDevice(appContext),
            presets = store.getSettings().presets,
            source = store.getCurrent().source,
            shizukuStatus = shizukuBridge.status.value,
            isShizukuInstalled = shizukuBridge.isShizukuManagerInstalled()
        )
    )
    val uiState: StateFlow<BalanceUiState> = _uiState.asStateFlow()

    private var audioDeviceCallback: android.media.AudioDeviceCallback? = null
    private var lastDeviceKey: String? = null
    private var deviceCheckJob: Job? = null
    private var initialized = false

    fun initialize() {
        // コレクタはコンストラクタ内 (init) では開始しない。
        // Dispatchers.Main.immediate では scope.launch がその場で実行され、
        // StateFlow の初回値で updateAllWidgets が走るが、その時点では
        // BalanceApp.balanceController (lateinit) への代入が終わっておらず、
        // ウィジェット配置済みだと UninitializedPropertyAccessException で
        // 起動直後に落ちる (v0.2.0 起動不可の原因)。
        if (initialized) return
        initialized = true
        scope.launch {
            shizukuBridge.status.collect { status ->
                _uiState.update {
                    it.copy(
                        shizukuStatus = status,
                        isShizukuInstalled = shizukuBridge.isShizukuManagerInstalled()
                    )
                }
                BalanceWidgetProvider.updateAllWidgets(appContext)
            }
        }
        scope.launch {
            store.settings.collect { settings ->
                _uiState.update {
                    it.copy(
                        appStepPercent = settings.appStepPercent,
                        widgetStepPercent = settings.widgetStepPercent,
                        autoApplyPreset = settings.autoApplyPreset,
                        hapticLevel = settings.hapticLevel,
                        centerSnapThreshold = settings.centerSnapThreshold,
                        sliderSnapToStep = settings.sliderSnapToStep,
                        presets = settings.presets
                    )
                }
            }
        }
        scope.launch {
            store.state.collect { stored ->
                _uiState.update {
                    it.copy(
                        balancePercent = stored.percent,
                        source = stored.source
                    )
                }
            }
        }
        lastDeviceKey = _uiState.value.currentDevice?.key
        if (audioDeviceCallback == null) {
            audioDeviceCallback = PlaybackDeviceDetector.registerCallback(appContext) {
                // 接続直後はルーティングが安定しないことがあるので少し待って判定
                deviceCheckJob?.cancel()
                deviceCheckJob = scope.launch {
                    delay(600L)
                    refreshCurrentDevice(applyPresetOnChange = true)
                }
            }
        }
        shizukuBridge.registerListeners(
            onBinderAvailable = {
                scope.launch { syncFromDevice() }
            },
            onPermissionGranted = {
                scope.launch { syncFromDevice() }
            }
        )
        scope.launch { syncFromDevice() }
    }

    fun refreshShizukuAndSync() {
        shizukuBridge.refreshStatus()
        _uiState.update {
            it.copy(isShizukuInstalled = shizukuBridge.isShizukuManagerInstalled())
        }
        // 実機同期とデバイス変更チェックを直列実行し、statusNote 消去や古い値への上書き競合を防ぐ
        syncJob?.cancel()
        syncJob = scope.launch {
            syncFromDevice()
            refreshCurrentDevice(applyPresetOnChange = true)
        }
    }

    fun requestShizukuPermission(): Boolean {
        val started = shizukuBridge.requestPermission()
        if (!started) {
            _uiState.update {
                it.copy(errorMessage = appContext.getString(R.string.error_shizuku_not_running))
            }
        }
        return started
    }

    fun setAppStep(stepPercent: Int) = store.setAppStep(stepPercent)

    fun setWidgetStep(stepPercent: Int) {
        store.setWidgetStep(stepPercent)
        BalanceWidgetProvider.updateAllWidgets(appContext)
    }

    fun setAutoApplyPreset(enabled: Boolean) = store.setAutoApplyPreset(enabled)

    fun setHapticLevel(level: HapticLevel) = store.setHapticLevel(level)

    fun setCenterSnapThreshold(threshold: Int) = store.setCenterSnapThreshold(threshold)

    fun setSliderSnapToStep(enabled: Boolean) = store.setSliderSnapToStep(enabled)

    fun playTestTone(channel: TestToneChannel) {
        toneJob?.cancel()
        toneJob = scope.launch {
            BalanceTonePlayer.play(channel)
        }
    }

    /** 現在デバイスのプリセットとして現在値を保存する。 */
    fun saveCurrentDevicePreset() {
        val device = _uiState.value.currentDevice ?: PlaybackDeviceDetector.currentDevice(appContext)
            ?: return
        store.savePreset(device, _uiState.value.balancePercent)
    }

    fun deletePreset(deviceKey: String) = store.deletePreset(deviceKey)

    suspend fun applyPreset(preset: DevicePreset): ApplyOutcome {
        val isCurrentDevice = preset.deviceKey == _uiState.value.currentDevice?.key
        return applyBalanceCommit(
            percent = preset.percent,
            saveToCurrentDevicePreset = isCurrentDevice
        )
    }

    /** 左右の偏りを反転させる (例: 左 15 <-> 右 15)。 */
    suspend fun invertBalance(): ApplyOutcome {
        val current = _uiState.value.balancePercent
        if (current == 0) return ApplyOutcome.Applied(0, null)
        return applyBalanceCommit(-current)
    }

    /** 直前の確定値へ戻す (Undo)。 */
    suspend fun undoLastChange(): ApplyOutcome? {
        val prev = _uiState.value.previousBalancePercent ?: return null
        return applyBalanceCommit(prev)
    }

    /**
     * 再生デバイスを再検知する。デバイスが変わっていてプリセットがあり、
     * 自動適用ONかつShizuku接続中なら、そのプリセットを適用する。
     * 戻り値はプリセットを適用したかどうか。
     */
    suspend fun refreshCurrentDevice(applyPresetOnChange: Boolean): Boolean {
        val device = PlaybackDeviceDetector.currentDevice(appContext)
        val previousKey = lastDeviceKey
        _uiState.update { it.copy(currentDevice = device) }
        val changed = previousKey != null && device?.key != previousKey
        lastDeviceKey = device?.key
        if (!applyPresetOnChange || !changed || device == null) {
            BalanceWidgetProvider.updateAllWidgets(appContext)
            return false
        }
        val settings = store.getSettings()
        if (!settings.autoApplyPreset) {
            BalanceWidgetProvider.updateAllWidgets(appContext)
            return false
        }
        val preset = settings.presetFor(device.key) ?: run {
            BalanceWidgetProvider.updateAllWidgets(appContext)
            return false
        }
        if (preset.percent == _uiState.value.balancePercent) {
            BalanceWidgetProvider.updateAllWidgets(appContext)
            return false
        }
        if (shizukuBridge.refreshStatus() !is ShizukuStatus.Connected) {
            BalanceWidgetProvider.updateAllWidgets(appContext)
            return false
        }
        val outcome = applyBalanceCommit(
            percent = preset.percent,
            saveToCurrentDevicePreset = false
        )
        if (outcome is ApplyOutcome.Applied) {
            _uiState.update {
                it.copy(
                    statusNote = appContext.getString(
                        R.string.preset_applied_note, device.displayName
                    ),
                    statusNoteIsWarning = false
                )
            }
            return true
        }
        return false
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    /**
     * 読み戻し優先順:
     * 1. Shizuku UserService (AudioSystem.getMasterBalance -> Settings.System -> settings get)
     * 2. アプリ自身の Settings.System.getFloat("master_balance")
     * 3. SharedPreferences 保存値
     */
    suspend fun syncFromDevice() {
        _uiState.update { it.copy(isSyncing = true) }
        val status = shizukuBridge.refreshStatus()

        if (status is ShizukuStatus.Connected) {
            val result = shizukuBridge.readBalance()
            if (result != null && result.value != null) {
                val percent = BalanceValue.fromNormalized(result.value)
                store.save(percent, result.source)
                val isFallbackWarning = result.source != BalanceSource.AUDIO_SYSTEM && result.detail.isNotBlank()
                _uiState.update {
                    it.copy(
                        balancePercent = percent,
                        source = result.source,
                        isSyncing = false,
                        statusNote = if (isFallbackWarning) result.detail else null,
                        statusNoteIsWarning = isFallbackWarning
                    )
                }
                BalanceWidgetProvider.updateAllWidgets(appContext)
                return
            }
        }

        // フォールバック 2: 通常権限で Settings.System の読み取りを試みる
        val localFloat = readLocalSystemSetting()
        if (localFloat != null) {
            val percent = BalanceValue.fromNormalized(localFloat)
            store.save(percent, BalanceSource.LOCAL_SETTINGS)
            _uiState.update {
                it.copy(
                    balancePercent = percent,
                    source = BalanceSource.LOCAL_SETTINGS,
                    isSyncing = false
                )
            }
            BalanceWidgetProvider.updateAllWidgets(appContext)
            return
        }

        // フォールバック 3: 保存値（現在値を保持）
        val saved = store.getCurrent()
        _uiState.update {
            it.copy(
                balancePercent = saved.percent,
                source = if (saved.lastUpdatedMs > 0L) BalanceSource.SAVED_PREFS else BalanceSource.DEFAULT,
                isSyncing = false
            )
        }
        BalanceWidgetProvider.updateAllWidgets(appContext)
    }

    /**
     * スライダードラッグ・長押し中のライブ更新（UIは即時、Shizuku書込は 50ms 間隔でスロットル）。
     */
    fun applyBalanceLive(percent: Int) {
        val clamped = BalanceValue.clampPercent(percent)
        _uiState.update { it.copy(balancePercent = clamped) }

        val status = shizukuBridge.status.value
        if (status !is ShizukuStatus.Connected) {
            return
        }

        pendingLivePercent = clamped
        val elapsed = System.currentTimeMillis() - lastLiveSendMs
        if (elapsed >= LIVE_THROTTLE_MS) {
            sendLiveNow(clamped)
        } else if (liveThrottleJob == null || liveThrottleJob?.isActive != true) {
            liveThrottleJob = scope.launch {
                delay((LIVE_THROTTLE_MS - elapsed).coerceAtLeast(10L))
                val target = pendingLivePercent ?: return@launch
                sendLiveNow(target)
            }
        }
    }

    private fun sendLiveNow(percent: Int) {
        lastLiveSendMs = System.currentTimeMillis()
        pendingLivePercent = null
        val seq = ++applySeq
        liveWriteJob = scope.launch {
            val res = shizukuBridge.writeBalance(BalanceValue.toNormalized(percent))
            if (seq == applySeq && res.status == "error") {
                _uiState.update {
                    it.copy(errorMessage = appContext.getString(R.string.error_apply_failed, res.rawMessage))
                }
            }
        }
    }

    suspend fun applyBalanceCommit(
        percent: Int,
        saveToCurrentDevicePreset: Boolean = true
    ): ApplyOutcome {
        liveThrottleJob?.cancel()
        pendingLivePercent = null
        // 進行中のライブ書込があれば完了を待ってから確定値を書き、順序逆転を防ぐ
        liveWriteJob?.join()
        val seq = ++applySeq

        val clamped = BalanceValue.clampPercent(percent)
        val previousCommitted = store.getCurrent().percent
        val status = shizukuBridge.refreshStatus()
        if (status !is ShizukuStatus.Connected) {
            val msg = when (status) {
                is ShizukuStatus.PermissionRequired -> appContext.getString(R.string.error_shizuku_permission)
                is ShizukuStatus.Unsupported -> appContext.getString(R.string.error_shizuku_unsupported, status.detail)
                ShizukuStatus.NotRunning -> appContext.getString(R.string.error_shizuku_not_running)
                is ShizukuStatus.Connected -> ""
            }
            _uiState.update { it.copy(errorMessage = msg) }
            BalanceWidgetProvider.updateAllWidgets(appContext)
            return ApplyOutcome.ShizukuUnavailable(status)
        }

        val writeResult = shizukuBridge.writeBalance(BalanceValue.toNormalized(clamped))
        if (seq != applySeq) {
            return ApplyOutcome.Applied(clamped, null)
        }
        if (writeResult.status == "error") {
            val err = appContext.getString(R.string.error_apply_failed, writeResult.rawMessage)
            _uiState.update { it.copy(errorMessage = err) }
            // 失敗時は実機値へ戻して表示と実値のズレを防ぐ
            syncFromDevice()
            return ApplyOutcome.Failed(err)
        }

        val actualPercent = writeResult.actualValue?.let { BalanceValue.fromNormalized(it) } ?: clamped
        val source = when {
            writeResult.audioDetail == "ok" -> BalanceSource.AUDIO_SYSTEM
            writeResult.settingsDetail.contains("settings_cmd") -> BalanceSource.SETTINGS_CMD
            else -> BalanceSource.SETTINGS_PROVIDER
        }
        store.save(actualPercent, source)
        if (saveToCurrentDevicePreset) {
            // 手動で決めた値は現在デバイスのプリセットとして覚える
            (_uiState.value.currentDevice ?: PlaybackDeviceDetector.currentDevice(appContext))
                ?.let { store.savePreset(it, actualPercent) }
        }

        val partialNote = if (writeResult.status == "partial") {
            appContext.getString(
                R.string.warning_partial_apply,
                writeResult.audioDetail,
                writeResult.settingsDetail
            )
        } else {
            null
        }

        _uiState.update { state ->
            state.copy(
                balancePercent = actualPercent,
                previousBalancePercent = if (actualPercent != previousCommitted) {
                    previousCommitted
                } else {
                    state.previousBalancePercent
                },
                source = source,
                errorMessage = null,
                statusNote = partialNote,
                statusNoteIsWarning = partialNote != null
            )
        }
        BalanceWidgetProvider.updateAllWidgets(appContext)
        return ApplyOutcome.Applied(actualPercent, partialNote)
    }

    suspend fun nudgeBalance(deltaPercent: Int): ApplyOutcome {
        val current = _uiState.value.balancePercent
        val target = BalanceValue.clampPercent(current + deltaPercent)
        return applyBalanceCommit(target)
    }

    private fun readLocalSystemSetting(): Float? {
        return try {
            val value = Settings.System.getFloat(appContext.contentResolver, KEY_MASTER_BALANCE)
            if (value.isFinite()) BalanceValue.clampNormalized(value) else null
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val KEY_MASTER_BALANCE = "master_balance"
        private const val LIVE_THROTTLE_MS = 50L
    }
}
