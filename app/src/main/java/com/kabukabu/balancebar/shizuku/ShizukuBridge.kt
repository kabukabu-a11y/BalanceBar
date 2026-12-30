package com.kabukabu.balancebar.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.kabukabu.balancebar.BuildConfig
import com.kabukabu.balancebar.IBalanceService
import com.kabukabu.balancebar.core.BalanceSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

sealed class ShizukuStatus {
    data object NotRunning : ShizukuStatus()
    data class PermissionRequired(val shouldShowRationale: Boolean) : ShizukuStatus()
    data class Connected(val uid: Int?) : ShizukuStatus()
    data class Unsupported(val detail: String) : ShizukuStatus()
}

data class ServiceReadResult(
    val value: Float?,
    val source: BalanceSource,
    val detail: String
)

data class ServiceWriteResult(
    val status: String, // "ok" | "partial" | "error"
    val audioDetail: String,
    val settingsDetail: String,
    val actualValue: Float?,
    val rawMessage: String
)

class ShizukuBridge(context: Context) {

    private val appContext = context.applicationContext
    private val serviceMutex = Mutex()

    private val _status = MutableStateFlow<ShizukuStatus>(ShizukuStatus.NotRunning)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    @Volatile
    private var boundService: IBalanceService? = null

    @Volatile
    private var pendingConnection: CompletableDeferred<IBalanceService>? = null

    private var onPermissionGrantedCallback: (() -> Unit)? = null
    private var onBinderAvailableCallback: (() -> Unit)? = null

    private val userServiceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(appContext, BalanceUserService::class.java))
            .daemon(false)
            .processNameSuffix("balance_service")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val stub = service?.let { IBalanceService.Stub.asInterface(it) }
            val pending = pendingConnection
            if (stub != null) {
                boundService = stub
                val uid = try {
                    stub.uid
                } catch (_: Throwable) {
                    null
                }
                _status.value = ShizukuStatus.Connected(uid)
                pending?.complete(stub)
            } else {
                pending?.completeExceptionally(IllegalStateException("UserService binder is null"))
            }
            if (pendingConnection === pending) {
                pendingConnection = null
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
            val pending = pendingConnection
            pending?.cancel()
            if (pendingConnection === pending) {
                pendingConnection = null
            }
            refreshStatus()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
        onBinderAvailableCallback?.invoke()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        boundService = null
        val pending = pendingConnection
        pending?.cancel()
        if (pendingConnection === pending) {
            pendingConnection = null
        }
        _status.value = ShizukuStatus.NotRunning
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                refreshStatus()
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    onPermissionGrantedCallback?.invoke()
                }
            }
        }

    fun registerListeners(
        onBinderAvailable: () -> Unit,
        onPermissionGranted: () -> Unit
    ) {
        onBinderAvailableCallback = onBinderAvailable
        onPermissionGrantedCallback = onPermissionGranted
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        } catch (_: Throwable) {
            _status.value = ShizukuStatus.NotRunning
        }
        refreshStatus()
    }

    fun isShizukuManagerInstalled(): Boolean {
        return try {
            appContext.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun refreshStatus(): ShizukuStatus {
        val next = evaluateStatus()
        _status.value = next
        return next
    }

    private fun evaluateStatus(): ShizukuStatus {
        return try {
            if (!Shizuku.pingBinder()) {
                boundService = null
                ShizukuStatus.NotRunning
            } else if (Shizuku.isPreV11()) {
                ShizukuStatus.Unsupported("Shizuku v11+")
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                val uid = try {
                    boundService?.takeIf { it.asBinder().pingBinder() }?.uid ?: Shizuku.getUid()
                } catch (_: Throwable) {
                    null
                }
                ShizukuStatus.Connected(uid)
            } else {
                val rationale = try {
                    Shizuku.shouldShowRequestPermissionRationale()
                } catch (_: Throwable) {
                    false
                }
                boundService = null
                ShizukuStatus.PermissionRequired(shouldShowRationale = rationale)
            }
        } catch (_: Throwable) {
            boundService = null
            ShizukuStatus.NotRunning
        }
    }

    /**
     * アプリ内から直接 Shizuku の権限リクエストダイアログを表示する。
     */
    fun requestPermission(): Boolean {
        return try {
            if (!Shizuku.pingBinder()) {
                _status.value = ShizukuStatus.NotRunning
                false
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshStatus()
                true
            } else {
                Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
                true
            }
        } catch (_: Throwable) {
            refreshStatus()
            false
        }
    }

    suspend fun readBalance(): ServiceReadResult? = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            val service = ensureService() ?: return@withContext null
            try {
                val raw = service.readBalanceWithSource().orEmpty()
                val parts = raw.split('|', limit = 3)
                val sourceKey = parts.getOrNull(0).orEmpty()
                val valueFloat = parts.getOrNull(1)?.toFloatOrNull()?.takeIf { it.isFinite() }
                val detail = parts.getOrNull(2).orEmpty()
                return@withContext if (sourceKey == "none" || valueFloat == null) {
                    ServiceReadResult(null, BalanceSource.DEFAULT, detail.ifBlank { raw })
                } else {
                    ServiceReadResult(valueFloat, BalanceSource.fromWireKey(sourceKey), detail)
                }
            } catch (t: Throwable) {
                lastError = t
                invalidateService()
                if (attempt == 1) {
                    return@withContext ServiceReadResult(
                        null,
                        BalanceSource.DEFAULT,
                        t.message ?: t.javaClass.simpleName
                    )
                }
            }
        }
        ServiceReadResult(null, BalanceSource.DEFAULT, lastError?.message ?: "ipc_error")
    }

    suspend fun writeBalance(normalizedBalance: Float): ServiceWriteResult = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        repeat(2) { attempt ->
            val service = ensureService()
                ?: return@withContext ServiceWriteResult(
                    status = "error",
                    audioDetail = "service_unavailable",
                    settingsDetail = "service_unavailable",
                    actualValue = null,
                    rawMessage = "UserService connection failed"
                )
            try {
                val raw = service.writeBalance(normalizedBalance).orEmpty()
                val parts = raw.split('|')
                val status = parts.getOrNull(0).orEmpty().ifBlank { "error" }
                val audio = parts.firstOrNull { it.startsWith("audio=") }?.removePrefix("audio=").orEmpty()
                val settings = parts.firstOrNull { it.startsWith("settings=") }?.removePrefix("settings=").orEmpty()
                val actual = parts.firstOrNull { it.startsWith("actual=") }
                    ?.removePrefix("actual=")
                    ?.toFloatOrNull()
                    ?.takeIf { it.isFinite() }
                return@withContext ServiceWriteResult(
                    status = status,
                    audioDetail = audio,
                    settingsDetail = settings,
                    actualValue = actual,
                    rawMessage = raw
                )
            } catch (t: Throwable) {
                lastError = t
                invalidateService()
                if (attempt == 1) {
                    return@withContext ServiceWriteResult(
                        status = "error",
                        audioDetail = "ipc_error",
                        settingsDetail = "ipc_error",
                        actualValue = null,
                        rawMessage = t.message ?: t.javaClass.simpleName
                    )
                }
            }
        }
        ServiceWriteResult(
            status = "error",
            audioDetail = "ipc_error",
            settingsDetail = "ipc_error",
            actualValue = null,
            rawMessage = lastError?.message ?: "ipc_error"
        )
    }

    private suspend fun ensureService(): IBalanceService? = serviceMutex.withLock {
        if (refreshStatus() !is ShizukuStatus.Connected) {
            return@withLock null
        }

        val current = boundService
        if (current != null && tryPing(current)) {
            return@withLock current
        }
        boundService = null

        val deferred = CompletableDeferred<IBalanceService>()
        pendingConnection = deferred
        try {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        } catch (_: Throwable) {
            if (pendingConnection === deferred) {
                pendingConnection = null
            }
            return@withLock null
        }

        val connected = withTimeoutOrNull(SERVICE_CONNECT_TIMEOUT_MS) {
            try {
                deferred.await()
            } catch (_: Throwable) {
                null
            }
        }
        if (connected == null && pendingConnection === deferred) {
            pendingConnection = null
        }
        connected
    }

    private fun tryPing(service: IBalanceService): Boolean = try {
        service.asBinder().pingBinder()
    } catch (_: Throwable) {
        false
    }

    private fun invalidateService() {
        boundService = null
        refreshStatus()
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.manager"
        private const val REQUEST_CODE_SHIZUKU = 4101
        private const val SERVICE_CONNECT_TIMEOUT_MS = 5000L
    }
}
