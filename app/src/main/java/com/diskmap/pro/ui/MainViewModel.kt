package com.diskmap.pro.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.diskmap.pro.core.AccessMode
import com.diskmap.pro.core.FileCategory
import com.diskmap.pro.core.FsEntry
import com.diskmap.pro.core.FsInfo
import com.diskmap.pro.core.MegaGroup
import com.diskmap.pro.core.MegaResult
import com.diskmap.pro.core.Privileges
import com.diskmap.pro.core.STANDARD_ROOT
import com.diskmap.pro.core.SYSTEM_ROOT
import com.diskmap.pro.core.ShellRunner
import com.diskmap.pro.core.SortMode
import com.diskmap.pro.core.StorageScannerEngine
import com.diskmap.pro.core.isProtected
import com.diskmap.pro.core.joinPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Состояние всего приложения. Все тяжёлые операции идут через StorageScannerEngine в Dispatchers.IO. */
class MainViewModel : ViewModel() {

    // --- доступ ---
    var rootOk by mutableStateOf(false)
        private set
    var shizukuOk by mutableStateOf(false)
        private set
    var shizukuRunning by mutableStateOf(false)
        private set
    var allFilesOk by mutableStateOf(false)
        private set
    var mode by mutableStateOf(AccessMode.STANDARD)
        private set

    // --- проводник ---
    var scanRoot by mutableStateOf(STANDARD_ROOT)
        private set
    var path by mutableStateOf(STANDARD_ROOT)
        private set
    var entries by mutableStateOf<List<FsEntry>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var sort by mutableStateOf(SortMode.SIZE_DESC)
    var infoEntry by mutableStateOf<FsEntry?>(null)
        private set
    var info by mutableStateOf<FsInfo?>(null)
        private set

    // --- карта памяти ---
    var categories by mutableStateOf<Map<FileCategory, Long>>(emptyMap())
        private set
    var categoriesBusy by mutableStateOf(false)
        private set

    // --- мега-очистка ---
    var megaResults by mutableStateOf<List<MegaResult>>(emptyList())
        private set
    var megaBusy by mutableStateOf(false)
        private set

    var message by mutableStateOf<String?>(null)

    private var rootChecked = false
    private var listJob: Job? = null

    init {
        reload()
    }

    /** Вызывается при старте и при каждом возврате в приложение (в т.ч. после выдачи прав). */
    fun refreshAccess(allFiles: Boolean) {
        allFilesOk = allFiles
        shizukuRunning = Privileges.shizukuRunning()
        shizukuOk = Privileges.shizukuGranted()
        if (!rootChecked) {
            rootChecked = true
            checkRoot()
        } else {
            applyMode()
        }
    }

    /** Запрос Root: при первом вызове KernelSU/Magisk покажет диалог su. */
    fun checkRoot() {
        viewModelScope.launch {
            rootOk = withContext(Dispatchers.IO) { ShellRunner.rootAvailable() }
            applyMode()
        }
    }

    private fun applyMode() {
        val newMode = when {
            rootOk -> AccessMode.ROOT
            shizukuOk -> AccessMode.SHIZUKU
            else -> AccessMode.STANDARD
        }
        val changed = newMode != mode
        mode = newMode
        if (!rootOk && scanRoot == SYSTEM_ROOT) {
            scanRoot = STANDARD_ROOT
            path = STANDARD_ROOT
            reload()
        } else if (changed) {
            reload()
        }
    }

    fun changeScanRoot(root: String) {
        if (root == SYSTEM_ROOT && !rootOk) {
            message = "Корень / доступен только с Root"
            return
        }
        scanRoot = root
        path = root
        reload()
    }

    fun open(p: String) {
        path = p
        reload()
    }

    fun up() {
        if (path == scanRoot) return
        val parent = path.substringBeforeLast('/', "").ifEmpty { "/" }
        path = if (parent.length < scanRoot.length) scanRoot else parent
        reload()
    }

    fun reload() {
        listJob?.cancel()
        val p = path
        val m = mode
        listJob = viewModelScope.launch {
            loading = true
            try {
                entries = StorageScannerEngine(m).list(p)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                entries = emptyList()
                message = "Не удалось прочитать папку: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                loading = false
            }
        }
    }

    fun showInfo(entry: FsEntry) {
        infoEntry = entry
        info = null
        val m = mode
        viewModelScope.launch {
            try {
                info = StorageScannerEngine(m).info(entry.path)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Не удалось получить сведения: ${e.message ?: "ошибка"}"
                infoEntry = null
            }
        }
    }

    fun closeInfo() {
        infoEntry = null
        info = null
    }

    fun deletePaths(paths: List<String>) {
        val m = mode
        viewModelScope.launch {
            try {
                val n = StorageScannerEngine(m).deleteAll(paths)
                message = "Удалено объектов: $n"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Ошибка удаления: ${e.message ?: "неизвестно"}"
            }
            closeInfo()
            reload()
        }
    }

    fun clearFolder(entry: FsEntry) {
        if (isProtected(entry.path)) {
            message = "Системный раздел защищён от очистки"
            return
        }
        val m = mode
        viewModelScope.launch {
            try {
                StorageScannerEngine(m).clearContents(entry.path)
                message = "Содержимое очищено: ${entry.name}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Ошибка очистки: ${e.message ?: "неизвестно"}"
            }
            closeInfo()
            reload()
        }
    }

    fun computeCategories() {
        val p = path
        val m = mode
        categoriesBusy = true
        viewModelScope.launch {
            try {
                val files = StorageScannerEngine(m).walkFiles(p)
                categories = files
                    .groupBy { FileCategory.of(it.path) }
                    .mapValues { (_, list) -> list.sumOf { it.sizeBytes } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Не удалось посчитать категории: ${e.message ?: "ошибка"}"
            } finally {
                categoriesBusy = false
            }
        }
    }

    fun runMega() {
        val root = scanRoot
        val m = mode
        megaBusy = true
        viewModelScope.launch {
            try {
                megaResults = StorageScannerEngine(m).mega(root)
                val total = megaResults.sumOf { it.bytes }
                message = "Найдено для очистки: ${com.diskmap.pro.core.formatBytes(total)}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Ошибка сканирования: ${e.message ?: "неизвестно"}"
            } finally {
                megaBusy = false
            }
        }
    }

    fun deleteMegaGroup(group: MegaGroup) {
        val items = megaResults.firstOrNull { it.group == group }?.items ?: return
        val paths = items.map { it.path }
        megaResults = megaResults.map { if (it.group == group) it.copy(items = emptyList()) else it }
        deletePaths(paths)
    }

    /** Путь для вложенного элемента — нужен карточкам проводника. */
    fun childPath(name: String): String = joinPath(path, name)
}
