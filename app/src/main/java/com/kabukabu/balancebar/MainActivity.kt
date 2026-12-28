package com.kabukabu.balancebar

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kabukabu.balancebar.shizuku.ShizukuStatus
import com.kabukabu.balancebar.ui.BalanceScreen
import com.kabukabu.balancebar.ui.theme.BalanceBarTheme

class MainActivity : ComponentActivity() {

    private var promptPermissionFromWidget = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        promptPermissionFromWidget = intent?.getBooleanExtra(EXTRA_REQUEST_SHIZUKU_FROM_WIDGET, false) == true

        val controller = (application as BalanceApp).balanceController
        setContent {
            BalanceBarTheme {
                BalanceScreen(controller = controller)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_REQUEST_SHIZUKU_FROM_WIDGET, false)) {
            promptPermissionFromWidget = true
        }
    }

    override fun onResume() {
        super.onResume()
        val controller = (application as BalanceApp).balanceController
        controller.refreshShizukuAndSync()

        if (promptPermissionFromWidget) {
            promptPermissionFromWidget = false
            val status = controller.shizukuBridge.refreshStatus()
            if (status is ShizukuStatus.PermissionRequired) {
                controller.requestShizukuPermission()
            }
        }
    }

    companion object {
        const val EXTRA_REQUEST_SHIZUKU_FROM_WIDGET = "com.kabukabu.balancebar.extra.REQUEST_SHIZUKU_FROM_WIDGET"
    }
}
