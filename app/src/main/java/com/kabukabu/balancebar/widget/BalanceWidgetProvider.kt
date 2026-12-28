package com.kabukabu.balancebar.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.kabukabu.balancebar.BalanceApp
import com.kabukabu.balancebar.MainActivity
import com.kabukabu.balancebar.R
import com.kabukabu.balancebar.core.ApplyOutcome
import com.kabukabu.balancebar.core.BalanceValue
import com.kabukabu.balancebar.core.HapticHelper
import com.kabukabu.balancebar.core.HapticStrength
import com.kabukabu.balancebar.shizuku.ShizukuStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BalanceWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val app = context.applicationContext as BalanceApp
        for (appWidgetId in appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, appWidgetId, app)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val app = context.applicationContext as BalanceApp
        updateSingleWidget(context, appWidgetManager, appWidgetId, app)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in handledActions) return

        val pendingResult = goAsync()
        val app = context.applicationContext as BalanceApp
        val controller = app.balanceController

        widgetScope.launch {
            try {
                when (action) {
                    ACTION_DECREMENT -> handleStepAction(
                        context, app, -app.balanceStore.getSettings().widgetStepPercent
                    )
                    ACTION_INCREMENT -> handleStepAction(
                        context, app, app.balanceStore.getSettings().widgetStepPercent
                    )
                    ACTION_RESET -> handleResetAction(context, app)
                    ACTION_REFRESH -> controller.syncFromDevice()
                }
            } finally {
                updateAllWidgets(context)
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleStepAction(context: Context, app: BalanceApp, delta: Int) {
        val controller = app.balanceController
        val status = controller.shizukuBridge.refreshStatus()
        if (status !is ShizukuStatus.Connected) {
            openMainAppForShizuku(context)
            return
        }

        controller.refreshCurrentDevice(applyPresetOnChange = true)
        val prev = controller.uiState.value.balancePercent
        val outcome = controller.nudgeBalance(delta)
        when (outcome) {
            is ApplyOutcome.Applied -> {
                val strength = when {
                    outcome.actualPercent == 0 && prev != 0 -> HapticStrength.DETENT_STRONG
                    outcome.actualPercent == BalanceValue.MIN_PERCENT ||
                        outcome.actualPercent == BalanceValue.MAX_PERCENT -> HapticStrength.EDGE_STRONG
                    (prev < 0 && outcome.actualPercent > 0) ||
                        (prev > 0 && outcome.actualPercent < 0) -> HapticStrength.DETENT_STRONG
                    else -> HapticStrength.TICK
                }
                HapticHelper.performWidgetHaptic(context, strength)
            }

            is ApplyOutcome.ShizukuUnavailable -> openMainAppForShizuku(context)
            is ApplyOutcome.Failed -> {
                HapticHelper.performWidgetHaptic(context, HapticStrength.EDGE_STRONG)
                openMainAppForShizuku(context)
            }
        }
    }

    private suspend fun handleResetAction(context: Context, app: BalanceApp) {
        val controller = app.balanceController
        val status = controller.shizukuBridge.refreshStatus()
        if (status !is ShizukuStatus.Connected) {
            openMainAppForShizuku(context)
            return
        }

        val outcome = controller.applyBalanceCommit(0)
        if (outcome is ApplyOutcome.Applied) {
            HapticHelper.performWidgetHaptic(context, HapticStrength.DETENT_STRONG)
        } else {
            openMainAppForShizuku(context)
        }
    }

    private fun openMainAppForShizuku(context: Context) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_REQUEST_SHIZUKU_FROM_WIDGET, true)
        }
        context.startActivity(intent)
    }

    companion object {
        const val ACTION_DECREMENT = "com.kabukabu.balancebar.ACTION_WIDGET_DECREMENT"
        const val ACTION_INCREMENT = "com.kabukabu.balancebar.ACTION_WIDGET_INCREMENT"
        const val ACTION_RESET = "com.kabukabu.balancebar.ACTION_WIDGET_RESET"
        const val ACTION_REFRESH = "com.kabukabu.balancebar.ACTION_WIDGET_REFRESH"

        private val handledActions = setOf(
            ACTION_DECREMENT,
            ACTION_INCREMENT,
            ACTION_RESET,
            ACTION_REFRESH
        )

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun updateAllWidgets(context: Context) {
            // ウィジェット更新の失敗でアプリ起動を巻き込まない
            try {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext)
                val component = ComponentName(appContext, BalanceWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isEmpty()) return
                val app = appContext as? BalanceApp ?: return
                for (id in ids) {
                    updateSingleWidget(appContext, manager, id, app)
                }
            } catch (_: Throwable) {
                // 次回の更新機会に任せる
            }
        }

        private fun updateSingleWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            app: BalanceApp
        ) {
            val state = app.balanceController.uiState.value
            val percent = state.balancePercent
            val isConnected = state.shizukuStatus is ShizukuStatus.Connected

            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
            // 左右の丸ボタン(48dp×2)＋パディング/間隔(約56dp)を差し引いたバー領域幅を算出
            val barWidthDp = (minWidthDp - 152).coerceIn(110, 400)

            val views = RemoteViews(context.packageName, R.layout.widget_balance)
            views.setTextViewText(R.id.widget_value_text, BalanceValue.formatLabel(context, percent))
            views.setTextViewText(
                R.id.widget_lr_text,
                context.getString(
                    R.string.widget_lr_format,
                    BalanceValue.leftOutputPercent(percent),
                    BalanceValue.rightOutputPercent(percent)
                )
            )

            val valueColorRes = when {
                percent < 0 -> R.color.widget_accent_left
                percent > 0 -> R.color.widget_accent_right
                else -> R.color.widget_text_primary
            }
            views.setTextColor(R.id.widget_value_text, ContextCompat.getColor(context, valueColorRes))

            val statusText = when (state.shizukuStatus) {
                is ShizukuStatus.Connected -> context.getString(R.string.widget_status_ok)
                is ShizukuStatus.PermissionRequired -> context.getString(R.string.widget_status_permission)
                is ShizukuStatus.Unsupported -> context.getString(R.string.widget_status_offline)
                ShizukuStatus.NotRunning -> context.getString(R.string.widget_status_offline)
            }
            val statusColorRes = when (state.shizukuStatus) {
                is ShizukuStatus.Connected -> R.color.widget_status_ok
                is ShizukuStatus.PermissionRequired -> R.color.widget_status_warn
                else -> R.color.widget_status_error
            }
            views.setTextViewText(R.id.widget_status_text, statusText)
            views.setTextColor(R.id.widget_status_text, ContextCompat.getColor(context, statusColorRes))

            // 高DPI 中央原点カプセルバー描画
            val barBitmap = BalanceWidgetRenderer.renderBarBitmap(
                context = context,
                balancePercent = percent,
                isConnected = isConnected,
                widthDp = barWidthDp
            )
            views.setImageViewBitmap(R.id.widget_bar_image, barBitmap)

            // タップアクション設定
            views.setOnClickPendingIntent(R.id.widget_bar_image, buildOpenAppIntent(context, 100))
            views.setOnClickPendingIntent(R.id.widget_header_area, buildOpenAppIntent(context, 101))
            views.setOnClickPendingIntent(R.id.widget_btn_minus, buildActionIntent(context, ACTION_DECREMENT, 201))
            views.setOnClickPendingIntent(R.id.widget_btn_plus, buildActionIntent(context, ACTION_INCREMENT, 202))
            views.setOnClickPendingIntent(R.id.widget_btn_reset, buildActionIntent(context, ACTION_RESET, 203))

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun buildOpenAppIntent(context: Context, requestCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun buildActionIntent(
            context: Context,
            action: String,
            requestCode: Int
        ): PendingIntent {
            val intent = Intent(context, BalanceWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
