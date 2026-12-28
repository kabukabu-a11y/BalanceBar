package com.kabukabu.balancebar

import android.app.Application
import com.kabukabu.balancebar.core.BalanceController
import com.kabukabu.balancebar.core.BalanceStore
import com.kabukabu.balancebar.shizuku.ShizukuBridge

class BalanceApp : Application() {

    lateinit var balanceStore: BalanceStore
        private set

    lateinit var shizukuBridge: ShizukuBridge
        private set

    lateinit var balanceController: BalanceController
        private set

    override fun onCreate() {
        super.onCreate()
        balanceStore = BalanceStore(this)
        shizukuBridge = ShizukuBridge(this)
        balanceController = BalanceController(this, balanceStore, shizukuBridge)
        balanceController.initialize()
    }
}
