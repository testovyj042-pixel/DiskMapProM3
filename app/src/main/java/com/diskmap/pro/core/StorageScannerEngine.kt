package com.diskmap.pro.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/** Виртуальные псевдо-ФС ядра: их нельзя обходить, иначе обход зависнет на бесконечных файлах. */
val VIRTUAL_DIRS = setOf("/proc", "/sys", "/dev", "/acct", "/config")

private val APK_EXT = setOf("apk", "apks", "xapk")
private val TEMP_EXT = setOf("tmp", "log")
private val MESSENGER_PACKAGES = listOf(
    "org.telegram.messenger",
    "com.whatsapp",
    "com.vkontakte.android",
    "com.zhiliaoapp.musically",
    "com.ss.android.ugc.trill",
    "com.instagram.android",
    "com.facebook.orca",
)
private val DU_LINE = Regex("""^\s*(\d+)\s+(.+)$""")

/** Экранирование пути для одинарных кавычек shell: ' -> '\'' */
private fun sq(s: String): String = "'" + s.replace("'", "'\\''") + "'"

private fun pruneExpr(): String =
    "\\( " + VIRTUAL_DIRS.joinToString(" -o ") { "-path ${sq(it)}" } + " \\) -prune -o"

fun isMessengerCache(path: String): Boolean {
    val p = path.lowercase()
    return MESSENGER_PACKAGES.any { p.contains(it) } && p.contains("/cache")
}

/**
 * Единый движок сканирования.
 * ROOT и SHIZUKU работают через shell-скрипты (du, find, stat, rm),
 * STANDARD — через java.io.File и обход дерева в Kotlin.
 */
class StorageScannerEngine(private val mode: AccessMode) {

    private val useShell: Boolean get() = mode != AccessMode.STANDARD

    /** Содержимое папки с размерами. Для папок размер считается параллельно. */
    suspend fun list(path: String): List<FsEntry> = withContext(Dispatchers.IO) {
        if (useShell) listShell(path) else listJava(path)
    }

    private fun listShell(path: String): List<FsEntry> {
        // Если сканируем сам корень /, виртуальные псевдо-ФС пропускаем ДО du/find,
        // иначе du успевает надолго залипнуть на /proc ещё до того, как результат отбросят.
        val root = path.trimEnd('/').ifEmpty { "/" }
        val skipNames = if (root == SYSTEM_ROOT) VIRTUAL_DIRS.map { it.removePrefix("/") }.toSet() else emptySet()
        val skipCase = if (skipNames.isNotEmpty()) {
            "  case \"\$f\" in ${skipNames.joinToString("|") { sq(it) }}) continue ;; esac\n"
        } else ""
        val script = buildString {
            append("cd ${sq(path)} 2>/dev/null || exit 0\n")
            append("for f in .[!.]* ..?* *; do\n")
            append("  [ -e \"\$f\" ] || [ -L \"\$f\" ] || continue\n")
            append(skipCase)
            append("  t=\$(stat -c %Y \"\$f\" 2>/dev/null || echo 0)\n")
            append("  if [ -d \"\$f\" ] && [ ! -L \"\$f\" ]; then\n")
            // timeout защищает от зависания на одной проблемной папке (сетевые диски, битые точки монтирования)
            append("    s=\$(timeout 8 du -sk \"\$f\" 2>/dev/null | cut -f1)\n")
            append("    c=\$(timeout 8 find \"\$f\" -type f 2>/dev/null | wc -l)\n")
            append("    printf 'D|%s|%s|%s|%s\\n' \"\${s:-0}\" \"\${c:-0}\" \"\$t\" \"\$f\"\n")
            append("  else\n")
            append("    s=\$(wc -c < \"\$f\" 2>/dev/null)\n")
            append("    printf 'F|%s|1|%s|%s\\n' \"\${s:-0}\" \"\$t\" \"\$f\"\n")
            append("  fi\n")
            append("done\n")
        }
        return ShellRunner.run(mode, script).mapNotNull { line ->
            val p = line.split('|', limit = 5)
            if (p.size < 5) return@mapNotNull null
            val name = p[4]
            val full = joinPath(path, name)
            if (full in VIRTUAL_DIRS) return@mapNotNull null
            val isDir = p[0] == "D"
            val raw = p[1].trim().toLongOrNull() ?: 0L
            FsEntry(
                name = name,
                path = full,
                isDir = isDir,
                sizeBytes = if (isDir) raw * 1024 else raw,
                fileCount = p[2].trim().toLongOrNull() ?: 0L,
                modified = (p[3].trim().toLongOrNull() ?: 0L) * 1000,
            )
        }
    }

    private suspend fun listJava(path: String): List<FsEntry> = coroutineScope {
        val gate = Semaphore(6)
        File(path).listFiles().orEmpty()
            .filter { it.path !in VIRTUAL_DIRS }
            .map { f ->
                async {
                    gate.withPermit {
                        val isLink = Files.isSymbolicLink(f.toPath())
                        if (f.isDirectory && !isLink) {
                            val st = walkStats(f)
                            FsEntry(f.name, f.path, true, st.bytes, st.files, f.lastModified())
                        } else {
                            FsEntry(f.name, f.path, false, f.length(), 1, f.lastModified())
                        }
                    }
                }
            }
            .awaitAll()
    }

    /** Размер папки, число файлов и подпапок — обход без рекурсии, чтобы не словить StackOverflow. */
    private class Stats(val bytes: Long, val files: Long, val dirs: Long)

    private fun walkStats(root: File): Stats {
        var bytes = 0L
        var files = 0L
        var dirs = 0L
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val d = stack.removeLast()
            for (k in d.listFiles().orEmpty()) {
                if (Files.isSymbolicLink(k.toPath())) continue
                if (k.isDirectory) {
                    dirs++
                    stack.add(k)
                } else {
                    files++
                    bytes += k.length()
                }
            }
        }
        return Stats(bytes, files, dirs)
    }

    /** Все файлы под корнем с размерами. Лимит защищает память на огромных деревьях. */
    suspend fun walkFiles(root: String, limit: Int = 300_000): List<FileRecord> = withContext(Dispatchers.IO) {
        if (useShell) {
            // timeout на весь обход: битая сетевая точка монтирования не должна вешать мега-сканер навсегда
            val script = "timeout 180 find ${sq(root)} ${pruneExpr()} -type f -exec du -k {} + 2>/dev/null\n"
            ShellRunner.run(mode, script).asSequence().mapNotNull { line ->
                val m = DU_LINE.find(line) ?: return@mapNotNull null
                FileRecord(m.groupValues[2], m.groupValues[1].toLong() * 1024)
            }.take(limit).toList()
        } else {
            val out = ArrayList<FileRecord>()
            val stack = ArrayDeque<File>()
            stack.add(File(root))
            while (stack.isNotEmpty() && out.size < limit) {
                val d = stack.removeLast()
                for (k in d.listFiles().orEmpty()) {
                    if (k.path in VIRTUAL_DIRS || Files.isSymbolicLink(k.toPath())) continue
                    if (k.isDirectory) stack.add(k) else out.add(FileRecord(k.path, k.length()))
                }
            }
            out
        }
    }

    suspend fun emptyDirs(root: String): List<String> = withContext(Dispatchers.IO) {
        if (useShell) {
            ShellRunner.run(mode, "timeout 60 find ${sq(root)} ${pruneExpr()} -type d -empty -print 2>/dev/null\n")
                .map { it.trim() }
                .filter { it.isNotBlank() && it != root }
        } else {
            val out = mutableListOf<String>()
            val stack = ArrayDeque<File>()
            stack.add(File(root))
            while (stack.isNotEmpty()) {
                val d = stack.removeLast()
                val kids = d.listFiles().orEmpty()
                if (kids.isEmpty() && d.path != root) out += d.path
                for (k in kids) {
                    if (k.isDirectory && !Files.isSymbolicLink(k.toPath()) && k.path !in VIRTUAL_DIRS) stack.add(k)
                }
            }
            out
        }
    }

    /** SHA-256 для списка файлов. В shell-режиме используется sha256sum, иначе MessageDigest. */
    suspend fun hashFiles(paths: List<String>): Map<String, String> = withContext(Dispatchers.IO) {
        if (useShell) {
            val script = paths.joinToString("") { "sha256sum ${sq(it)} 2>/dev/null\n" }
            // формат строки sha256sum: "<64 hex>  <путь>"; ключ результата — путь, значение — хэш
            ShellRunner.run(mode, script).mapNotNull { line ->
                val hash = line.take(64)
                val p = line.drop(64).trimStart()
                if (hash.length == 64 && p.isNotEmpty() && hash.all { it.isDigit() || it in 'a'..'f' }) p to hash else null
            }.toMap()
        } else {
            paths.mapNotNull { p -> sha256(File(p))?.let { p to it } }.toMap()
        }
    }

    private fun sha256(f: File): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    suspend fun info(path: String): FsInfo = withContext(Dispatchers.IO) {
        if (useShell) {
            val q = sq(path)
            val script = buildString {
                append("echo \"M|\$(stat -c '%A|%u|%g|%Y' $q 2>/dev/null)\"\n")
                append("echo \"S|\$(du -sk $q 2>/dev/null | cut -f1)\"\n")
                append("echo \"F|\$(find $q -type f 2>/dev/null | wc -l)\"\n")
                append("echo \"D|\$(find $q -type d 2>/dev/null | wc -l)\"\n")
            }
            val map = ShellRunner.run(mode, script).associate { it.substringBefore('|') to it.substringAfter('|') }
            val meta = map["M"].orEmpty().split('|')
            FsInfo(
                path = path,
                permissions = meta.getOrNull(0)?.takeIf { it.isNotBlank() } ?: "н/д",
                uid = meta.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "н/д",
                gid = meta.getOrNull(2)?.takeIf { it.isNotBlank() } ?: "н/д",
                modified = (meta.getOrNull(3)?.toLongOrNull() ?: 0L) * 1000,
                sizeBytes = (map["S"]?.trim()?.toLongOrNull() ?: 0L) * 1024,
                fileCount = map["F"]?.trim()?.toLongOrNull() ?: 0L,
                dirCount = ((map["D"]?.trim()?.toLongOrNull() ?: 1L) - 1).coerceAtLeast(0L),
            )
        } else {
            val f = File(path)
            val st = if (f.isDirectory) walkStats(f) else Stats(f.length(), 1, 0)
            FsInfo(path, "н/д", "н/д", "н/д", f.lastModified(), st.bytes, st.files, st.dirs)
        }
    }

    /**
     * Удаляет объекты целиком. Защиты системных разделов на уровне движка нет —
     * пользователь подтверждает удаление в UI, в т.ч. для системных путей (isProtected только маркирует их там).
     */
    suspend fun deleteAll(paths: List<String>): Int = withContext(Dispatchers.IO) {
        val safe = paths.filter { it.isNotBlank() }
        if (useShell) {
            safe.chunked(100).forEach { chunk ->
                ShellRunner.run(mode, "rm -rf -- ${chunk.joinToString(" ") { sq(it) }}\n")
            }
        } else {
            safe.forEach { File(it).deleteRecursively() }
        }
        safe.size
    }

    /** Очищает содержимое папки, саму папку оставляет. Без защиты на уровне движка — см. deleteAll. */
    suspend fun clearContents(path: String): Boolean = withContext(Dispatchers.IO) {
        if (useShell) {
            ShellRunner.run(
                mode,
                "cd ${sq(path)} 2>/dev/null || exit 0\n" +
                    "for f in .[!.]* ..?* *; do\n" +
                    "  [ -e \"\$f\" ] || [ -L \"\$f\" ] || continue\n" +
                    "  rm -rf -- \"\$f\"\n" +
                    "done\n",
            )
        } else {
            File(path).listFiles().orEmpty().forEach { it.deleteRecursively() }
        }
        true
    }

    /** Мега-сканер: группирует всё найденное по категориям безопасной очистки. */
    suspend fun mega(root: String): List<MegaResult> {
        val files = walkFiles(root)
        val results = mutableListOf<MegaResult>()
        results += MegaResult(
            MegaGroup.LARGE,
            files.filter { it.sizeBytes >= 100 * MB }.sortedByDescending { it.sizeBytes },
        )
        results += MegaResult(MegaGroup.MESSENGER, files.filter { isMessengerCache(it.path) })
        results += MegaResult(MegaGroup.APK, files.filter { extOf(it.path) in APK_EXT })
        results += MegaResult(MegaGroup.TEMP, files.filter { extOf(it.path) in TEMP_EXT })
        results += MegaResult(MegaGroup.EMPTY_DIRS, emptyDirs(root).map { FileRecord(it, 0L) })
        results += MegaResult(MegaGroup.DUPLICATES, duplicates(files.filter { it.sizeBytes >= 64 * 1024 }))
        return results
    }

    /** Лишние копии: в каждой группе одинаковых хэшей оставляем первый файл, остальные возвращаем. */
    private suspend fun duplicates(candidates: List<FileRecord>): List<FileRecord> {
        val bySize = candidates.groupBy { it.sizeBytes }.filterValues { it.size > 1 }
        val paths = bySize.values.flatten().map { it.path }.take(20_000)
        if (paths.isEmpty()) return emptyList()
        val hashes = hashFiles(paths)
        val extra = mutableListOf<FileRecord>()
        for (group in bySize.values) {
            val byHash = group
                .mapNotNull { r -> hashes[r.path]?.let { h -> r to h } }
                .groupBy({ it.second }, { it.first })
            byHash.values.forEach { same -> if (same.size > 1) extra += same.drop(1) }
        }
        return extra
    }
}
