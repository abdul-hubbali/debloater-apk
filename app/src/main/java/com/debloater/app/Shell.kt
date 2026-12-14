package com.debloater.app

import android.os.Build
import java.util.concurrent.TimeUnit

/** Which privilege backend is active. */
enum class Backend { NONE, ROOT, SHIZUKU }

/** Result of a shell command. */
data class CmdResult(val cmd: String, val code: Int, val out: String, val err: String) {
    val ok: Boolean get() = code == 0
    val output: String get() = (out + "\n" + err).trim()
}

/**
 * Runs shell commands either as root (su) or through Shizuku (ADB-level).
 * No commands are run unless a backend is available.
 */
object Shell {
    @Volatile var backend: Backend = Backend.NONE
        private set

    fun detect(): Backend {
        backend = when {
            hasRoot() -> Backend.ROOT
            hasShizuku() -> Backend.SHIZUKU
            else -> Backend.NONE
        }
        return backend
    }

    fun hasRoot(): Boolean = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
        val out = p.inputStream.bufferedReader().readText()
        val ok = p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() == 0 && out.contains("uid=0")
        if (p.isAlive) p.destroy()
        ok
    } catch (_: Throwable) { false }

    fun hasShizuku(): Boolean = try {
        rikka.shizuku.Shizuku.pingBinder() &&
            rikka.shizuku.Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    fun sh(command: String, timeoutSec: Long = 60): CmdResult {
        return when (backend) {
            Backend.ROOT -> runRoot(command, timeoutSec)
            Backend.SHIZUKU -> runShizuku(command, timeoutSec)
            Backend.NONE -> CmdResult(command, 127, "", "No root/Shizuku backend available")
        }
    }

    private fun runRoot(command: String, timeoutSec: Long): CmdResult {
        return try {
            val p = ProcessBuilder("su", "-c", command).redirectErrorStream(false).start()
            val finished = p.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                p.destroyForcibly()
                return CmdResult(command, -1, "", "Timed out")
            }
            val out = p.inputStream.bufferedReader().readText().trimEnd()
            val err = p.errorStream.bufferedReader().readText().trimEnd()
            CmdResult(command, p.exitValue(), out, err)
        } catch (t: Throwable) {
            CmdResult(command, 1, "", t.message ?: "failed")
        }
    }

    private fun runShizuku(command: String, timeoutSec: Long): CmdResult {
        return try {
            val proc = rikka.shizuku.Shizuku.newProcess(arrayOf("sh", "-c", command), null, null)
            val outBuf = StringBuffer()
            val errBuf = StringBuffer()
            val tOut = Thread { try { proc.inputStream.bufferedReader().forEachLine { outBuf.append(it).append('\n') } } catch (_: Throwable) {} }
            val tErr = Thread { try { proc.errorStream.bufferedReader().forEachLine { errBuf.append(it).append('\n') } } catch (_: Throwable) {} }
            tOut.start(); tErr.start()
            val finished = proc.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                try { proc.destroy() } catch (_: Throwable) {}
                tOut.join(500); tErr.join(500)
                return CmdResult(command, -1, outBuf.toString().trimEnd(), "Timed out")
            }
            tOut.join(2000); tErr.join(2000)
            val code = try { proc.exitValue() } catch (_: Throwable) { -1 }
            CmdResult(command, code, outBuf.toString().trimEnd(), errBuf.toString().trimEnd())
        } catch (t: Throwable) {
            CmdResult(command, 1, "", "Shizuku exec failed: ${t.message}")
        }
    }

    fun deviceInfo(): Map<String, String> = mapOf(
        "model" to (Build.MODEL ?: ""),
        "brand" to (Build.BRAND ?: ""),
        "manufacturer" to (Build.MANUFACTURER ?: ""),
        "device" to (Build.DEVICE ?: ""),
        "android" to (Build.VERSION.RELEASE ?: ""),
        "sdk" to (Build.VERSION.SDK_INT.toString())
    )
}
