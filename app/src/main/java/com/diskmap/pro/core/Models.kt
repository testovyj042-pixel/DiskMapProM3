package com.diskmap.pro.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val STANDARD_ROOT = "/storage/emulated/0"
const val SYSTEM_ROOT = "/"
const val MB = 1024L * 1024L

/** Режим доступа к файловой системе, от самого мощного к самому слабому. */
enum class AccessMode(val label: String) {
    ROOT("Root (su)"),
    SHIZUKU("Shizuku"),
    STANDARD("Обычный (все файлы)")
}

data class FsEntry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val sizeBytes: Long,
    /** Для файла — 1, для папки — число вложенных файлов. */
    val fileCount: Long = 1,
    /** Время изменения в миллисекундах. */
    val modified: Long = 0,
)

data class FileRecord(val path: String, val sizeBytes: Long)

data class FsInfo(
    val path: String,
    val permissions: String,
    val uid: String,
    val gid: String,
    val modified: Long,
    val sizeBytes: Long,
    val fileCount: Long,
    val dirCount: Long,
)

enum class SortMode(val label: String) {
    SIZE_DESC("От самых жирных"),
    SIZE_ASC("От мелких к большим"),
    NAME("По имени"),
    DATE("По дате изменения"),
    COUNT("По числу файлов"),
}

fun List<FsEntry>.sortedBy(mode: SortMode): List<FsEntry> = when (mode) {
    SortMode.SIZE_DESC -> sortedByDescending { it.sizeBytes }
    SortMode.SIZE_ASC -> sortedBy { it.sizeBytes }
    SortMode.NAME -> sortedBy { it.name.lowercase() }
    SortMode.DATE -> sortedByDescending { it.modified }
    SortMode.COUNT -> sortedByDescending { it.fileCount }
}

enum class FileCategory(val label: String, val exts: Set<String>) {
    VIDEO("Видео", setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "m4v")),
    PHOTO("Фото", setOf("jpg", "jpeg", "png", "heic", "webp", "gif", "bmp", "raw", "dng")),
    AUDIO("Аудио", setOf("mp3", "wav", "flac", "ogg", "m4a", "aac", "opus")),
    ARCHIVE("Архивы и APK", setOf("zip", "rar", "7z", "tar", "gz", "xz", "apk", "apks", "xapk", "aab")),
    DOCUMENT("Документы", setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "odt", "epub", "fb2")),
    CACHE("Кэш и мусор", setOf("tmp", "log", "bak", "dmp")),
    OTHER("Прочее", emptySet());

    companion object {
        fun of(path: String): FileCategory {
            if (path.contains("/cache/", ignoreCase = true)) return CACHE
            val ext = extOf(path)
            return entries.firstOrNull { ext in it.exts } ?: OTHER
        }
    }
}

enum class MegaGroup(val title: String) {
    LARGE("Тяжёлые файлы больше 100 МБ"),
    MESSENGER("Кэш мессенджеров и соцсетей"),
    APK("Установочные APK / APKS / XAPK"),
    DUPLICATES("Дубликаты (совпадение SHA-256)"),
    TEMP("Временные файлы .tmp и .log"),
    EMPTY_DIRS("Пустые папки"),
}

data class MegaResult(val group: MegaGroup, val items: List<FileRecord>) {
    val bytes: Long get() = items.sumOf { it.sizeBytes }
}

/** Пути, которые нельзя удалять ни при каком режиме. */
private val PROTECTED_EXACT = setOf("/", "/data", "/storage", "/storage/emulated", STANDARD_ROOT, "/sdcard")
private val PROTECTED_PREFIX = listOf("/system", "/boot", "/vendor", "/product", "/odm", "/system_ext")

fun isProtected(path: String): Boolean {
    val p = path.trimEnd('/').ifEmpty { "/" }
    return p in PROTECTED_EXACT || PROTECTED_PREFIX.any { p == it || p.startsWith("$it/") }
}

fun extOf(path: String): String =
    path.substringAfterLast('/').substringAfterLast('.', "").lowercase()

fun joinPath(base: String, name: String): String =
    if (base.endsWith("/")) base + name else "$base/$name"

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes Б"
    val units = listOf("КБ", "МБ", "ГБ", "ТБ")
    var v = bytes / 1024.0
    var i = 0
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024
        i++
    }
    return String.format(Locale.forLanguageTag("ru-RU"), "%.1f %s", v, units[i])
}

fun formatDate(millis: Long): String {
    if (millis <= 0) return "н/д"
    return SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.forLanguageTag("ru-RU")).format(Date(millis))
}
