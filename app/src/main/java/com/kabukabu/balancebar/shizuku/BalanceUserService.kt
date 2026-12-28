package com.kabukabu.balancebar.shizuku

import android.content.ContentResolver
import android.content.Context
import android.os.Process
import android.provider.Settings
import com.kabukabu.balancebar.IBalanceService
import com.kabukabu.balancebar.core.BalanceValue
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Shizuku 経由で shell (UID 2000) / root (UID 0) プロセス上で実行される UserService。
 * AudioSystem.setMasterBalance / getMasterBalance (@hide) の直接呼び出しと、
 * Settings.System (master_balance) 永続化を併用して確実な反映・読み戻しを行う。
 */
class BalanceUserService : IBalanceService.Stub {

    private val serviceContext: Context?

    constructor() {
        this.serviceContext = null
    }

    constructor(context: Context) {
        this.serviceContext = context
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun getUid(): Int = Process.myUid()

    override fun readBalanceWithSource(): String {
        val errors = mutableListOf<String>()

        // 1. AudioSystem.getMasterBalance() を最優先
        val audioResult = readViaAudioSystem()
        if (audioResult.value != null) {
            return "audio_system|${audioResult.value}|ok"
        }
        errors += "AudioSystem:${audioResult.error}"

        // 2. Settings.System.getFloat / getFloatForUser("master_balance")
        val settingsResult = readViaSettingsProvider()
        if (settingsResult.value != null) {
            return "settings_provider|${settingsResult.value}|${sanitize(errors.joinToString("; "))}"
        }
        errors += "SettingsProvider:${settingsResult.error}"

        // 3. `settings get system master_balance` コマンド
        val cmdResult = readViaSettingsCommand()
        if (cmdResult.value != null) {
            return "settings_cmd|${cmdResult.value}|${sanitize(errors.joinToString("; "))}"
        }
        errors += "SettingsCmd:${cmdResult.error}"

        return "none|NaN|${sanitize(errors.joinToString("; "))}"
    }

    override fun writeBalance(balance: Float): String {
        val normalized = BalanceValue.clampNormalized(balance)
        val audioResult = writeViaAudioSystem(normalized)
        val settingsResult = writeSettingsWithFallback(normalized)

        val readBack = readViaAudioSystem().value ?: readViaSettingsProvider().value ?: Float.NaN
        val audioPart = if (audioResult.ok) "ok" else "err(${sanitize(audioResult.error)})"
        val settingsPart = if (settingsResult.ok) {
            "ok(${settingsResult.method})"
        } else {
            "err(${sanitize(settingsResult.error)})"
        }

        val status = when {
            audioResult.ok && settingsResult.ok -> "ok"
            audioResult.ok || settingsResult.ok -> "partial"
            else -> "error"
        }
        return "$status|audio=$audioPart|settings=$settingsPart|actual=$readBack"
    }

    private fun readViaAudioSystem(): FloatReadResult {
        return try {
            val clazz = Class.forName(AUDIO_SYSTEM_CLASS)
            val method = clazz.getDeclaredMethod("getMasterBalance").apply { isAccessible = true }
            val result = method.invoke(null)
            if (result is Float && result.isFinite()) {
                FloatReadResult(BalanceValue.clampNormalized(result), "")
            } else {
                FloatReadResult(null, "unexpected return=$result")
            }
        } catch (t: Throwable) {
            FloatReadResult(null, describeThrowable(t))
        }
    }

    private fun writeViaAudioSystem(value: Float): WriteResult {
        return try {
            val clazz = Class.forName(AUDIO_SYSTEM_CLASS)
            val method = clazz.getDeclaredMethod("setMasterBalance", Float::class.javaPrimitiveType)
                .apply { isAccessible = true }
            val result = method.invoke(null, value)
            if (result is Int && result != 0) {
                WriteResult(false, "audio_system", "status=$result")
            } else {
                WriteResult(true, "audio_system", "")
            }
        } catch (t: Throwable) {
            WriteResult(false, "audio_system", describeThrowable(t))
        }
    }

    private fun readViaSettingsProvider(): FloatReadResult {
        val resolver = serviceContext?.contentResolver
            ?: return FloatReadResult(null, "context unavailable")

        // USER_CURRENT (-2) 向けの hidden API を優先試行
        try {
            val method = Settings.System::class.java.getDeclaredMethod(
                "getFloatForUser",
                ContentResolver::class.java,
                String::class.java,
                Int::class.javaPrimitiveType
            ).apply { isAccessible = true }
            val value = method.invoke(null, resolver, KEY_MASTER_BALANCE, USER_CURRENT)
            if (value is Float && value.isFinite()) {
                return FloatReadResult(BalanceValue.clampNormalized(value), "")
            }
        } catch (_: Throwable) {
            // 通常の getFloat へフォールバック
        }

        return try {
            val value = Settings.System.getFloat(resolver, KEY_MASTER_BALANCE)
            FloatReadResult(BalanceValue.clampNormalized(value), "")
        } catch (t: Throwable) {
            FloatReadResult(null, describeThrowable(t))
        }
    }

    private fun writeSettingsWithFallback(value: Float): WriteResult {
        val errors = mutableListOf<String>()
        val resolver = serviceContext?.contentResolver

        if (resolver != null) {
            // 1. AOSP BalanceSeekBar と同じ Settings.System.putFloatForUser
            try {
                val method = Settings.System::class.java.getDeclaredMethod(
                    "putFloatForUser",
                    ContentResolver::class.java,
                    String::class.java,
                    Float::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                ).apply { isAccessible = true }
                val ok = method.invoke(null, resolver, KEY_MASTER_BALANCE, value, USER_CURRENT) as? Boolean
                if (ok == true) {
                    return WriteResult(true, "putFloatForUser", "")
                }
                errors += "putFloatForUser=false"
            } catch (t: Throwable) {
                errors += "putFloatForUser:${describeThrowable(t)}"
            }

            // 2. 通常の Settings.System.putFloat
            try {
                val ok = Settings.System.putFloat(resolver, KEY_MASTER_BALANCE, value)
                if (ok) {
                    return WriteResult(true, "putFloat", "")
                }
                errors += "putFloat=false"
            } catch (t: Throwable) {
                errors += "putFloat:${describeThrowable(t)}"
            }
        } else {
            errors += "resolver=null"
        }

        // 3. `settings put system master_balance <val>` コマンド
        val formatted = BalanceValue.formatFloatForShell(value)
        val cmdResult = runShellCommand(listOf("settings", "put", "system", KEY_MASTER_BALANCE, formatted))
        return if (cmdResult.exitCode == 0) {
            WriteResult(true, "settings_cmd", "")
        } else {
            errors += "cmd(exit=${cmdResult.exitCode}):${cmdResult.output}"
            WriteResult(false, "settings_cmd", errors.joinToString("; "))
        }
    }

    private fun readViaSettingsCommand(): FloatReadResult {
        val cmdResult = runShellCommand(listOf("settings", "get", "system", KEY_MASTER_BALANCE))
        if (cmdResult.exitCode != 0) {
            return FloatReadResult(null, "exit=${cmdResult.exitCode} ${cmdResult.output}")
        }
        val text = cmdResult.output.trim()
        if (text.isEmpty() || text.equals("null", ignoreCase = true)) {
            return FloatReadResult(null, "unset")
        }
        val parsed = text.toFloatOrNull()
        return if (parsed != null && parsed.isFinite()) {
            FloatReadResult(BalanceValue.clampNormalized(parsed), "")
        } else {
            FloatReadResult(null, "invalid='$text'")
        }
    }

    private fun runShellCommand(args: List<String>): CommandResult {
        return try {
            val process = ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()
            val outputBuilder = StringBuilder()
            val readerThread = Thread {
                BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        if (outputBuilder.length < MAX_CMD_OUTPUT_CHARS) {
                            outputBuilder.append(line).append(' ')
                        }
                        line = reader.readLine()
                    }
                }
            }.apply { start() }

            val finished = process.waitFor(CMD_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                readerThread.join(300)
                return CommandResult(-1, "timeout")
            }
            readerThread.join(500)
            CommandResult(process.exitValue(), outputBuilder.toString().trim())
        } catch (t: Throwable) {
            CommandResult(-1, describeThrowable(t))
        }
    }

    private fun describeThrowable(t: Throwable): String {
        val cause = t.cause ?: t
        return "${cause.javaClass.simpleName}:${cause.message.orEmpty()}"
    }

    private fun sanitize(raw: String): String =
        raw.replace('|', '/').replace('\n', ' ').replace('\r', ' ').take(180)

    private data class FloatReadResult(val value: Float?, val error: String)
    private data class WriteResult(val ok: Boolean, val method: String, val error: String)
    private data class CommandResult(val exitCode: Int, val output: String)

    companion object {
        private const val AUDIO_SYSTEM_CLASS = "android.media.AudioSystem"
        private const val KEY_MASTER_BALANCE = "master_balance"
        private const val USER_CURRENT = -2
        private const val CMD_TIMEOUT_SECONDS = 3L
        private const val MAX_CMD_OUTPUT_CHARS = 512
    }
}
