package com.kabukabu.balancebar.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kabukabu.balancebar.R
import com.kabukabu.balancebar.core.ApplyOutcome
import com.kabukabu.balancebar.core.BalanceController
import com.kabukabu.balancebar.core.BalanceUiState
import com.kabukabu.balancebar.core.BalanceValue
import com.kabukabu.balancebar.core.DevicePreset
import com.kabukabu.balancebar.core.HapticHelper
import com.kabukabu.balancebar.core.HapticLevel
import com.kabukabu.balancebar.core.HapticStrength
import com.kabukabu.balancebar.core.PlaybackDeviceDetector
import com.kabukabu.balancebar.core.TestToneChannel
import com.kabukabu.balancebar.shizuku.ShizukuBridge
import com.kabukabu.balancebar.shizuku.ShizukuStatus
import com.kabukabu.balancebar.ui.theme.LocalBalanceColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BalanceScreen(
    controller: BalanceController
) {
    val uiState by controller.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val balanceColors = LocalBalanceColors.current
    val colorScheme = MaterialTheme.colorScheme

    var showDirectInputDialog by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.errorMessage) {
        val message = uiState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        controller.clearError()
    }

    val isConnected = uiState.shizukuStatus is ShizukuStatus.Connected
    val percent = uiState.balancePercent
    val hapticLevel = uiState.hapticLevel

    fun handleUnavailableInteraction() {
        when (uiState.shizukuStatus) {
            is ShizukuStatus.PermissionRequired -> controller.requestShizukuPermission()
            ShizukuStatus.NotRunning -> {
                scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.error_shizuku_not_running))
                }
            }

            is ShizukuStatus.Unsupported -> {
                scope.launch {
                    val detail = (uiState.shizukuStatus as ShizukuStatus.Unsupported).detail
                    snackbarHostState.showSnackbar(context.getString(R.string.error_shizuku_unsupported, detail))
                }
            }

            is ShizukuStatus.Connected -> Unit
        }
    }

    fun emitStepHaptic(prev: Int, next: Int) {
        val strength = when {
            next == prev -> HapticStrength.EDGE_STRONG
            next == 0 -> HapticStrength.DETENT_STRONG
            next == BalanceValue.MIN_PERCENT || next == BalanceValue.MAX_PERCENT ->
                HapticStrength.EDGE_STRONG
            (prev < 0 && next > 0) || (prev > 0 && next < 0) ->
                HapticStrength.DETENT_STRONG
            else -> HapticStrength.TICK
        }
        HapticHelper.performViewHaptic(view, strength, hapticLevel)
    }

    /**
     * ± ボタンの1ステップ反映。長押し中はライブ更新のみ行い、
     * 指を離したタイミングで commitCurrentStep() により1回だけ確定保存する。
     */
    fun stepLiveBy(delta: Int) {
        if (!isConnected) {
            handleUnavailableInteraction()
            return
        }
        val prev = controller.uiState.value.balancePercent
        val next = BalanceValue.clampPercent(prev + delta)
        emitStepHaptic(prev, next)
        if (next != prev) {
            controller.applyBalanceLive(next)
        }
    }

    fun commitCurrentValue() {
        if (!isConnected) return
        val target = controller.uiState.value.balancePercent
        scope.launch {
            controller.applyBalanceCommit(target)
        }
    }

    fun jumpToValue(target: Int) {
        if (!isConnected) {
            handleUnavailableInteraction()
            return
        }
        val clamped = BalanceValue.clampPercent(target)
        val prev = controller.uiState.value.balancePercent
        val strength = when {
            clamped == 0 -> HapticStrength.DETENT_STRONG
            clamped == prev -> HapticStrength.TICK
            else -> HapticStrength.CLICK
        }
        HapticHelper.performViewHaptic(view, strength, hapticLevel)
        controller.applyBalanceLive(clamped)
        scope.launch {
            controller.applyBalanceCommit(clamped)
        }
    }

    if (showDirectInputDialog) {
        DirectBalanceInputDialog(
            initialPercent = percent,
            onDismiss = { showDirectInputDialog = false },
            onConfirm = { next ->
                showDirectInputDialog = false
                jumpToValue(next)
            }
        )
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontWeight = FontWeight.SemiBold
                    )
                },
                actions = {
                    IconButton(onClick = {
                        HapticHelper.performViewHaptic(view, HapticStrength.TICK, hapticLevel)
                        controller.refreshShizukuAndSync()
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.action_refresh)
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = colorScheme.surface
                )
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        containerColor = colorScheme.surface
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Shizuku 状態カード
            ShizukuStatusCard(
                uiState = uiState,
                onRequestPermission = { controller.requestShizukuPermission() },
                onRefresh = { controller.refreshShizukuAndSync() },
                onOpenShizuku = {
                    val launchIntent = context.packageManager
                        .getLaunchIntentForPackage(ShizukuBridge.SHIZUKU_PACKAGE)
                        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (launchIntent != null) {
                        context.startActivity(launchIntent)
                    }
                }
            )

            // 2. メイン操作カード（数値直接入力・L/R比率・− バー ＋・クイックジャンプ・操作・確認音）
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val valueColor = when {
                        percent < 0 -> balanceColors.leftAccent
                        percent > 0 -> balanceColors.rightAccent
                        else -> colorScheme.onSurface
                    }

                    // 現在値（タップで数値直接入力ダイアログを開く）
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                if (!isConnected) {
                                    handleUnavailableInteraction()
                                } else {
                                    HapticHelper.performViewHaptic(view, HapticStrength.CLICK, hapticLevel)
                                    showDirectInputDialog = true
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = BalanceValue.formatLabel(context, percent),
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = valueColor,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = stringResource(R.string.tap_value_to_edit_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // L% / R% チャンネル出力目安（強調色変化）
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChannelPill(
                            label = "L",
                            percentText = "${BalanceValue.leftOutputPercent(percent)}%",
                            highlighted = percent < 0,
                            isLeft = true
                        )
                        Text(
                            text = stringResource(R.string.channel_output_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant
                        )
                        ChannelPill(
                            label = "R",
                            percentText = "${BalanceValue.rightOutputPercent(percent)}%",
                            highlighted = percent > 0,
                            isLeft = false
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // − / 中央原点カプセルバー / +
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RepeatStepButton(
                            iconRes = R.drawable.ic_minus,
                            contentDescription = stringResource(R.string.action_step_left),
                            enabled = isConnected && percent > BalanceValue.MIN_PERCENT,
                            accentColor = balanceColors.leftContainer,
                            contentColor = balanceColors.onLeftContainer,
                            onStep = { stepLiveBy(-uiState.appStepPercent) },
                            onStepEnd = { commitCurrentValue() },
                            onDisabledClick = {
                                if (!isConnected) handleUnavailableInteraction()
                                else HapticHelper.performViewHaptic(view, HapticStrength.EDGE_STRONG, hapticLevel)
                            }
                        )

                        CenteredBalanceSlider(
                            valuePercent = percent,
                            enabled = isConnected,
                            centerSnapThreshold = uiState.centerSnapThreshold,
                            stepPercent = uiState.appStepPercent,
                            snapToStep = uiState.sliderSnapToStep,
                            hapticLevel = hapticLevel,
                            onValuePreview = { next ->
                                controller.applyBalanceLive(next)
                            },
                            onValueCommit = { finalPercent ->
                                if (!isConnected) {
                                    handleUnavailableInteraction()
                                } else {
                                    scope.launch {
                                        val outcome = controller.applyBalanceCommit(finalPercent)
                                        if (outcome is ApplyOutcome.ShizukuUnavailable) {
                                            handleUnavailableInteraction()
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )

                        RepeatStepButton(
                            iconRes = R.drawable.ic_plus,
                            contentDescription = stringResource(R.string.action_step_right),
                            enabled = isConnected && percent < BalanceValue.MAX_PERCENT,
                            accentColor = balanceColors.rightContainer,
                            contentColor = balanceColors.onRightContainer,
                            onStep = { stepLiveBy(uiState.appStepPercent) },
                            onStepEnd = { commitCurrentValue() },
                            onDisabledClick = {
                                if (!isConnected) handleUnavailableInteraction()
                                else HapticHelper.performViewHaptic(view, HapticStrength.EDGE_STRONG, hapticLevel)
                            }
                        )
                    }

                    // 端ラベル
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.axis_left_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (percent < 0) FontWeight.Bold else FontWeight.Normal,
                            color = if (percent < 0) balanceColors.leftAccent else colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.axis_center_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (percent == 0) FontWeight.Bold else FontWeight.Normal,
                            color = if (percent == 0) colorScheme.onSurface else colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(R.string.axis_right_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (percent > 0) FontWeight.Bold else FontWeight.Normal,
                            color = if (percent > 0) balanceColors.rightAccent else colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // クイックジャンプチップ (L50 / L25 / 中央 / R25 / R50)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        BalanceValue.QUICK_JUMP_VALUES.forEach { presetValue ->
                            FilterChip(
                                selected = percent == presetValue,
                                onClick = { jumpToValue(presetValue) },
                                label = {
                                    Text(
                                        text = BalanceValue.formatCompact(context, presetValue),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFeatureSettings = "tnum"
                                        )
                                    )
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // 便利アクション行: 中央リセット / 左右反転 / 1つ前に戻す
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { jumpToValue(0) },
                            enabled = percent != 0 || !isConnected,
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1.1f)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_center_reset),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.action_reset_center),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                if (!isConnected) {
                                    handleUnavailableInteraction()
                                    return@OutlinedButton
                                }
                                HapticHelper.performViewHaptic(view, HapticStrength.CLICK, hapticLevel)
                                scope.launch { controller.invertBalance() }
                            },
                            enabled = isConnected && percent != 0,
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_swap_horiz),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.action_invert_lr),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                if (!isConnected) {
                                    handleUnavailableInteraction()
                                    return@OutlinedButton
                                }
                                HapticHelper.performViewHaptic(view, HapticStrength.CLICK, hapticLevel)
                                scope.launch { controller.undoLastChange() }
                            },
                            enabled = isConnected && uiState.previousBalancePercent != null,
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(0.85f)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_undo),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.action_undo),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Spacer(modifier = Modifier.height(12.dp))

                    // テストトーン確認行 (L / 両ch / R)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_volume_up),
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.test_tone_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TestToneChipButton(
                            label = stringResource(R.string.test_tone_left),
                            onClick = {
                                HapticHelper.performViewHaptic(view, HapticStrength.TICK, hapticLevel)
                                controller.playTestTone(TestToneChannel.LEFT)
                            }
                        )
                        TestToneChipButton(
                            label = stringResource(R.string.test_tone_center),
                            onClick = {
                                HapticHelper.performViewHaptic(view, HapticStrength.TICK, hapticLevel)
                                controller.playTestTone(TestToneChannel.CENTER)
                            }
                        )
                        TestToneChipButton(
                            label = stringResource(R.string.test_tone_right),
                            onClick = {
                                HapticHelper.performViewHaptic(view, HapticStrength.TICK, hapticLevel)
                                controller.playTestTone(TestToneChannel.RIGHT)
                            }
                        )
                    }
                }
            }

            // 3. 触覚と細かい調節カード
            FineTuningSettingsCard(
                hapticLevel = uiState.hapticLevel,
                centerSnapThreshold = uiState.centerSnapThreshold,
                sliderSnapToStep = uiState.sliderSnapToStep,
                onHapticLevelChange = { nextLevel ->
                    controller.setHapticLevel(nextLevel)
                    if (nextLevel != HapticLevel.OFF) {
                        HapticHelper.performViewHaptic(view, HapticStrength.CLICK, nextLevel)
                    }
                },
                onCenterSnapChange = { threshold ->
                    HapticHelper.performViewHaptic(view, HapticStrength.TICK, hapticLevel)
                    controller.setCenterSnapThreshold(threshold)
                },
                onSliderSnapToStepChange = { enabled ->
                    HapticHelper.performViewHaptic(view, HapticStrength.TICK, hapticLevel)
                    controller.setSliderSnapToStep(enabled)
                }
            )

            // 4. 刻み値設定カード (アプリ / ウィジェット別)
            StepSettingsCard(
                appStep = uiState.appStepPercent,
                widgetStep = uiState.widgetStepPercent,
                onAppStepChange = {
                    HapticHelper.performViewHaptic(view, HapticStrength.TICK, hapticLevel)
                    controller.setAppStep(it)
                },
                onWidgetStepChange = {
                    HapticHelper.performViewHaptic(view, HapticStrength.TICK, hapticLevel)
                    controller.setWidgetStep(it)
                }
            )

            // 5. 再生デバイス / プリセットカード
            DevicePresetCard(
                uiState = uiState,
                onAutoApplyChange = {
                    HapticHelper.performViewHaptic(view, HapticStrength.TICK, hapticLevel)
                    controller.setAutoApplyPreset(it)
                },
                onSaveCurrent = {
                    HapticHelper.performViewHaptic(view, HapticStrength.CLICK, hapticLevel)
                    controller.saveCurrentDevicePreset()
                },
                onApplyPreset = { preset ->
                    if (!isConnected) {
                        handleUnavailableInteraction()
                    } else {
                        HapticHelper.performViewHaptic(view, HapticStrength.CLICK, hapticLevel)
                        scope.launch { controller.applyPreset(preset) }
                    }
                },
                onDeletePreset = {
                    HapticHelper.performViewHaptic(view, HapticStrength.TICK, hapticLevel)
                    controller.deletePreset(it.deviceKey)
                }
            )

            // 6. 同期元・状態補足カード
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = colorScheme.surfaceContainer
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.label_read_source),
                            style = MaterialTheme.typography.labelMedium,
                            color = colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = BalanceValue.sourceDisplayName(context, uiState.source),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface
                        )
                    }
                    AnimatedVisibility(visible = !uiState.statusNote.isNullOrBlank()) {
                        Text(
                            text = uiState.statusNote.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (uiState.statusNoteIsWarning) {
                                balanceColors.warnColor
                            } else {
                                balanceColors.okColor
                            }
                        )
                    }
                    Text(
                        text = stringResource(R.string.widget_tip_text),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun TestToneChipButton(
    label: String,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        modifier = Modifier.height(34.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1
        )
    }
}

@Composable
private fun DirectBalanceInputDialog(
    initialPercent: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var isLeft by remember(initialPercent) { mutableStateOf(initialPercent < 0) }
    var text by remember(initialPercent) {
        mutableStateOf(kotlin.math.abs(initialPercent).toString())
    }
    var isError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.direct_input_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isLeft,
                        onClick = { isLeft = true },
                        label = { Text(text = stringResource(R.string.axis_left_label)) }
                    )
                    FilterChip(
                        selected = !isLeft,
                        onClick = { isLeft = false },
                        label = { Text(text = stringResource(R.string.axis_right_label)) }
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { raw ->
                        if (raw.startsWith("-")) {
                            isLeft = true
                        } else if (raw.startsWith("+")) {
                            isLeft = false
                        }
                        text = raw.filter { it.isDigit() }.take(3)
                        isError = false
                    },
                    label = { Text(text = stringResource(R.string.direct_input_label)) },
                    singleLine = true,
                    isError = isError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = if (isError) {
                        { Text(text = stringResource(R.string.direct_input_error)) }
                    } else {
                        null
                    }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val mag = text.trim().toIntOrNull()
                    if (mag == null || mag !in 0..BalanceValue.MAX_PERCENT) {
                        isError = true
                    } else {
                        val signed = if (mag == 0) 0 else if (isLeft) -mag else mag
                        onConfirm(signed)
                    }
                }
            ) {
                Text(text = stringResource(R.string.action_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FineTuningSettingsCard(
    hapticLevel: HapticLevel,
    centerSnapThreshold: Int,
    sliderSnapToStep: Boolean,
    onHapticLevelChange: (HapticLevel) -> Unit,
    onCenterSnapChange: (Int) -> Unit,
    onSliderSnapToStepChange: (Boolean) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.fine_tuning_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.haptic_level_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val levelLabels = listOf(
                        HapticLevel.OFF to R.string.haptic_level_off,
                        HapticLevel.LIGHT to R.string.haptic_level_light,
                        HapticLevel.MEDIUM to R.string.haptic_level_medium,
                        HapticLevel.STRONG to R.string.haptic_level_strong
                    )
                    levelLabels.forEach { (level, labelRes) ->
                        FilterChip(
                            selected = hapticLevel == level,
                            onClick = { onHapticLevelChange(level) },
                            label = { Text(text = stringResource(labelRes)) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.center_snap_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BalanceValue.CENTER_SNAP_CHOICES.forEach { threshold ->
                        FilterChip(
                            selected = centerSnapThreshold == threshold,
                            onClick = { onCenterSnapChange(threshold) },
                            label = {
                                Text(
                                    text = if (threshold == 0) {
                                        stringResource(R.string.center_snap_off)
                                    } else {
                                        stringResource(R.string.center_snap_value_format, threshold)
                                    }
                                )
                            }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.slider_snap_step_label),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = sliderSnapToStep,
                    onCheckedChange = onSliderSnapToStepChange
                )
            }

            Text(
                text = stringResource(R.string.fine_tuning_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ChannelPill(
    label: String,
    percentText: String,
    highlighted: Boolean,
    isLeft: Boolean
) {
    val balanceColors = LocalBalanceColors.current
    val colorScheme = MaterialTheme.colorScheme
    val bgColor = when {
        highlighted && isLeft -> balanceColors.leftContainer
        highlighted && !isLeft -> balanceColors.rightContainer
        else -> colorScheme.surfaceContainerHigh
    }
    val fgColor = when {
        highlighted && isLeft -> balanceColors.onLeftContainer
        highlighted && !isLeft -> balanceColors.onRightContainer
        else -> colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = fgColor
        )
        Text(
            text = percentText,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            color = fgColor
        )
    }
}

/**
 * タップで1段階、長押しで連続変化する丸ボタン。
 * 押下中はライブ反映のみ行い、指を離したときに1回だけ onStepEnd で確定保存する。
 */
@Composable
private fun RepeatStepButton(
    iconRes: Int,
    contentDescription: String,
    enabled: Boolean,
    accentColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    onStep: () -> Unit,
    onStepEnd: () -> Unit,
    onDisabledClick: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnStep by rememberUpdatedState(onStep)
    val latestOnStepEnd by rememberUpdatedState(onStepEnd)
    val latestOnDisabled by rememberUpdatedState(onDisabledClick)

    val bg = if (enabled) accentColor else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(bg)
            .semantics {
                this.role = Role.Button
                this.contentDescription = contentDescription
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!latestEnabled) {
                        latestOnDisabled()
                        return@awaitEachGesture
                    }
                    latestOnStep()
                    val repeatJob: Job = scope.launch {
                        delay(360L)
                        var ticks = 0
                        while (latestEnabled) {
                            latestOnStep()
                            ticks++
                            delay(if (ticks >= 8) 75L else 110L)
                        }
                    }
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            // ボタン領域から大きく外れたら連続変化を終了
                            val outOfBounds = change.position.x < -size.width * 0.5f ||
                                change.position.x > size.width * 1.5f ||
                                change.position.y < -size.height * 0.5f ||
                                change.position.y > size.height * 1.5f
                            if (outOfBounds) break
                        }
                    } finally {
                        repeatJob.cancel()
                        latestOnStepEnd()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun ShizukuStatusCard(
    uiState: BalanceUiState,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit,
    onOpenShizuku: () -> Unit
) {
    val balanceColors = LocalBalanceColors.current
    val colorScheme = MaterialTheme.colorScheme
    val status = uiState.shizukuStatus

    val (containerColor, iconTint, iconVector, title, body) = when (status) {
        is ShizukuStatus.Connected -> {
            val uidLabel = when (status.uid) {
                0 -> stringResource(R.string.shizuku_uid_root)
                2000 -> stringResource(R.string.shizuku_uid_shell)
                null -> stringResource(R.string.shizuku_uid_unknown)
                else -> stringResource(R.string.shizuku_uid_other, status.uid)
            }
            StatusVisual(
                container = balanceColors.okContainer,
                tint = balanceColors.okColor,
                icon = Icons.Rounded.CheckCircle,
                title = stringResource(R.string.shizuku_status_connected),
                body = uidLabel
            )
        }

        is ShizukuStatus.PermissionRequired -> StatusVisual(
            container = balanceColors.warnContainer,
            tint = balanceColors.warnColor,
            icon = Icons.Rounded.Warning,
            title = stringResource(R.string.shizuku_status_permission_needed),
            body = if (status.shouldShowRationale) {
                stringResource(R.string.shizuku_permission_rationale)
            } else {
                stringResource(R.string.shizuku_permission_body)
            }
        )

        is ShizukuStatus.Unsupported -> StatusVisual(
            container = colorScheme.errorContainer,
            tint = colorScheme.error,
            icon = Icons.Rounded.Warning,
            title = stringResource(R.string.shizuku_status_unsupported),
            body = stringResource(R.string.error_shizuku_unsupported, status.detail)
        )

        ShizukuStatus.NotRunning -> StatusVisual(
            container = colorScheme.errorContainer,
            tint = colorScheme.error,
            icon = Icons.Rounded.Warning,
            title = stringResource(R.string.shizuku_status_not_running),
            body = stringResource(R.string.shizuku_not_running_body)
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = iconVector,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(26.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }

            when (status) {
                is ShizukuStatus.PermissionRequired -> {
                    Button(
                        onClick = onRequestPermission,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.action_grant_shizuku))
                    }
                }

                ShizukuStatus.NotRunning -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRefresh,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(text = stringResource(R.string.action_recheck))
                        }
                        if (uiState.isShizukuInstalled) {
                            Button(
                                onClick = onOpenShizuku,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = colorScheme.error),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(text = stringResource(R.string.action_open_shizuku))
                            }
                        }
                    }
                }

                else -> Unit
            }
        }
    }
}

private data class StatusVisual(
    val container: androidx.compose.ui.graphics.Color,
    val tint: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String,
    val body: String
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepSettingsCard(
    appStep: Int,
    widgetStep: Int,
    onAppStepChange: (Int) -> Unit,
    onWidgetStepChange: (Int) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.step_settings_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            StepChoiceRow(
                label = stringResource(R.string.step_app_label),
                selected = appStep,
                onSelect = onAppStepChange
            )
            StepChoiceRow(
                label = stringResource(R.string.step_widget_label),
                selected = widgetStep,
                onSelect = onWidgetStepChange
            )
            Text(
                text = stringResource(R.string.step_settings_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepChoiceRow(label: String, selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BalanceValue.STEP_CHOICES.forEach { choice ->
                FilterChip(
                    selected = selected == choice,
                    onClick = { onSelect(choice) },
                    label = { Text(text = stringResource(R.string.step_value_format, choice)) }
                )
            }
        }
    }
}

@Composable
private fun DevicePresetCard(
    uiState: BalanceUiState,
    onAutoApplyChange: (Boolean) -> Unit,
    onSaveCurrent: () -> Unit,
    onApplyPreset: (DevicePreset) -> Unit,
    onDeletePreset: (DevicePreset) -> Unit
) {
    val context = LocalContext.current
    val balanceColors = LocalBalanceColors.current
    val colorScheme = MaterialTheme.colorScheme
    val device = uiState.currentDevice
    val currentPreset = uiState.presets.firstOrNull { it.deviceKey == device?.key }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.device_preset_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (device == null) {
                Text(
                    text = stringResource(R.string.device_unknown),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = stringResource(
                        R.string.device_current_format,
                        stringResource(PlaybackDeviceDetector.kindLabelRes(device.kind)),
                        device.displayName
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = if (currentPreset != null) {
                        stringResource(
                            R.string.device_preset_saved_format,
                            BalanceValue.formatLabel(context, currentPreset.percent)
                        )
                    } else {
                        stringResource(R.string.device_preset_none)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.preset_auto_apply_label),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = uiState.autoApplyPreset,
                    onCheckedChange = onAutoApplyChange
                )
            }

            OutlinedButton(
                onClick = onSaveCurrent,
                enabled = device != null,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = stringResource(R.string.preset_save_current))
            }

            if (uiState.presets.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.preset_list_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant
                )
                uiState.presets.forEach { preset ->
                    val isCurrent = preset.deviceKey == device?.key
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = preset.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                )
                                if (isCurrent) {
                                    Text(
                                        text = stringResource(R.string.device_in_use_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = balanceColors.okColor,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(balanceColors.okContainer)
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = stringResource(
                                    R.string.preset_item_format,
                                    stringResource(PlaybackDeviceDetector.kindLabelRes(preset.kind)),
                                    BalanceValue.formatLabel(context, preset.percent)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { onApplyPreset(preset) }) {
                            Text(text = stringResource(R.string.preset_apply))
                        }
                        TextButton(onClick = { onDeletePreset(preset) }) {
                            Text(text = stringResource(R.string.preset_delete))
                        }
                    }
                }
            }

            Text(
                text = stringResource(R.string.preset_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant
            )
        }
    }
}
