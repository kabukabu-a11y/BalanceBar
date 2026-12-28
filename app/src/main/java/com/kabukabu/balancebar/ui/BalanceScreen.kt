package com.kabukabu.balancebar.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kabukabu.balancebar.R
import com.kabukabu.balancebar.core.ApplyOutcome
import com.kabukabu.balancebar.core.BalanceController
import com.kabukabu.balancebar.core.BalanceUiState
import com.kabukabu.balancebar.core.BalanceValue
import com.kabukabu.balancebar.core.DevicePreset
import com.kabukabu.balancebar.core.PlaybackDeviceDetector
import com.kabukabu.balancebar.core.HapticHelper
import com.kabukabu.balancebar.core.HapticStrength
import com.kabukabu.balancebar.shizuku.ShizukuBridge
import com.kabukabu.balancebar.shizuku.ShizukuStatus
import com.kabukabu.balancebar.ui.theme.LocalBalanceColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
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

    LaunchedEffect(uiState.errorMessage) {
        val message = uiState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        controller.clearError()
    }

    val isConnected = uiState.shizukuStatus is ShizukuStatus.Connected
    val percent = uiState.balancePercent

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

    fun stepBy(delta: Int) {
        if (!isConnected) {
            handleUnavailableInteraction()
            return
        }
        val prev = controller.uiState.value.balancePercent
        val next = BalanceValue.clampPercent(prev + delta)
        if (next == prev) {
            HapticHelper.performViewHaptic(view, HapticStrength.EDGE_STRONG)
            return
        }
        when {
            next == 0 -> HapticHelper.performViewHaptic(view, HapticStrength.DETENT_STRONG)
            next == BalanceValue.MIN_PERCENT || next == BalanceValue.MAX_PERCENT ->
                HapticHelper.performViewHaptic(view, HapticStrength.EDGE_STRONG)
            (prev < 0 && next > 0) || (prev > 0 && next < 0) ->
                HapticHelper.performViewHaptic(view, HapticStrength.DETENT_STRONG)
            else -> HapticHelper.performViewHaptic(view, HapticStrength.TICK)
        }
        controller.applyBalanceLive(next)
        scope.launch {
            controller.applyBalanceCommit(next)
        }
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
                    IconButton(onClick = { controller.refreshShizukuAndSync() }) {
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

            // 2. メイン操作カード（数値・L/R比率・− バー ＋・リセット）
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val valueColor = when {
                        percent < 0 -> balanceColors.leftAccent
                        percent > 0 -> balanceColors.rightAccent
                        else -> colorScheme.onSurface
                    }

                    // 現在値（大きな表示）
                    Text(
                        text = BalanceValue.formatLabel(context, percent),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = valueColor,
                        textAlign = TextAlign.Center
                    )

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
                            onStep = { stepBy(-uiState.appStepPercent) },
                            onDisabledClick = {
                                if (!isConnected) handleUnavailableInteraction()
                                else HapticHelper.performViewHaptic(view, HapticStrength.EDGE_STRONG)
                            }
                        )

                        CenteredBalanceSlider(
                            valuePercent = percent,
                            enabled = isConnected,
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
                            onStep = { stepBy(uiState.appStepPercent) },
                            onDisabledClick = {
                                if (!isConnected) handleUnavailableInteraction()
                                else HapticHelper.performViewHaptic(view, HapticStrength.EDGE_STRONG)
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

                    Spacer(modifier = Modifier.height(20.dp))

                    // リセットボタン
                    FilledTonalButton(
                        onClick = {
                            if (!isConnected) {
                                handleUnavailableInteraction()
                                return@FilledTonalButton
                            }
                            HapticHelper.performViewHaptic(view, HapticStrength.DETENT_STRONG)
                            controller.applyBalanceLive(0)
                            scope.launch {
                                controller.applyBalanceCommit(0)
                            }
                        },
                        enabled = percent != 0 || !isConnected,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_center_reset),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_reset_center),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // 3. 刻み値設定カード (アプリ / ウィジェット別)
            StepSettingsCard(
                appStep = uiState.appStepPercent,
                widgetStep = uiState.widgetStepPercent,
                onAppStepChange = { controller.setAppStep(it) },
                onWidgetStepChange = { controller.setWidgetStep(it) }
            )

            // 4. 再生デバイス / プリセットカード
            DevicePresetCard(
                uiState = uiState,
                onAutoApplyChange = { controller.setAutoApplyPreset(it) },
                onSaveCurrent = { controller.saveCurrentDevicePreset() },
                onApplyPreset = { preset ->
                    if (!isConnected) handleUnavailableInteraction()
                    else scope.launch { controller.applyPreset(preset) }
                },
                onDeletePreset = { controller.deletePreset(it.deviceKey) }
            )

            // 5. 同期元・状態補足カード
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
                            color = balanceColors.warnColor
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
 */
@Composable
private fun RepeatStepButton(
    iconRes: Int,
    contentDescription: String,
    enabled: Boolean,
    accentColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    onStep: () -> Unit,
    onDisabledClick: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnStep by rememberUpdatedState(onStep)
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
                        delay(380L)
                        while (latestEnabled) {
                            latestOnStep()
                            delay(110L)
                        }
                    }
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                        }
                    } finally {
                        repeatJob.cancel()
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preset.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (preset.deviceKey == device?.key) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                }
                            )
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
