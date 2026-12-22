package com.diskmap.pro.core

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.lang.reflect.Method

/**
 * Выполняет shell-скрипт в одной сессии: режим ROOT — через `su`,
 * режим SHIZUKU — через процесс shell-пользователя (uid 2000), STANDARD — через обычный `sh`.
 * Скрипт передаётся через stdin, поэтому кавычки в путях не ломают команду.
 */
object ShellRunner {

    /** Shizuku API 13 скрывает публичный newProcess, но метод стабилен и используется многими приложениями. */
    private val shizukuNewProcess: Method? by lazy {
        runCatching {
            Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            ).apply { isAccessible = true }
        }.getOrNull()
    }

    private fun open(mode: AccessMode): Process = when (mode) {
        AccessMode.ROOT -> ProcessBuilder("su").redirectErrorStream(true).start()
        AccessMode.STANDARD -> ProcessBuilder("sh").redirectErrorStream(true).start()
        AccessMode.SHIZUKU -> {
            val m = shizukuNewProcess ?: error("Shizuku API недоступен в этой сборке")
            m.invoke(null, arrayOf("sh"), null, null) as Process
        }
    }

    /** Блокирующий вызов: запускать только из Dispatchers.IO. */
    fun run(mode: AccessMode, script: String): List<String> {
        val process = open(mode)
        try {
            process.outputStream.bufferedWriter().use { w ->
                w.write(script)
                w.write("\nexit\n")
            }
            return process.inputStream.bufferedReader().readLines()
        } finally {
            process.destroy()
        }
    }

    /** Есть ли Root: su должен вернуть uid 0. Вызывает диалог предоставления прав в KernelSU/Magisk. */
    fun rootAvailable(): Boolean = runCatching {
        run(AccessMode.ROOT, "id -u\n").any { it.trim() == "0" }
    }.getOrDefault(false)
}

object Privileges {
    fun shizukuRunning(): Boolean =
        runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun shizukuGranted(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun requestShizuku() {
        runCatching { Shizuku.requestPermission(SHIZUKU_REQUEST_CODE) }
    }

    const val SHIZUKU_REQUEST_CODE = 1001
}
