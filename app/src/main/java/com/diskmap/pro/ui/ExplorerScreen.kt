package com.diskmap.pro.ui

import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.diskmap.pro.core.AccessMode
import com.diskmap.pro.core.FsEntry
import com.diskmap.pro.core.SYSTEM_ROOT
import com.diskmap.pro.core.STANDARD_ROOT
import com.diskmap.pro.core.SortMode
import com.diskmap.pro.core.formatBytes
import com.diskmap.pro.core.formatDate
import com.diskmap.pro.core.isProtected
import com.diskmap.pro.core.extOf
import com.diskmap.pro.core.joinPath
import com.diskmap.pro.core.sortedBy
import androidx.compose.ui.draw.clip
import java.io.File

/** Нижний отступ, чтобы контент не прятался под плавающей панелью. */
val NAV_CLEARANCE = 112.dp

/**
 * Открывает файл системным приложением через FileProvider (работает для любых путей,
 * включая /data и /system при Root, т.к. authority настроен на весь корень устройства).
 */
fun openFileExternally(context: Context, path: String, onNoHandler: () -> Unit) {
    val file = File(path)
    val uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull() ?: return onNoHandler()

    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extOf(path)) ?: "*/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val handled = runCatching { context.startActivity(intent) }.isSuccess
    if (!handled) onNoHandler()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExplorerScreen(vm: MainViewModel) {
    val context = LocalContext.current
    BackHandler(enabled = vm.path != vm.scanRoot) { vm.up() }

    val list = remember(vm.entries, vm.sort) { vm.entries.sortedBy(vm.sort) }
    val total = remember(list) { list.sumOf { it.sizeBytes }.coerceAtLeast(1L) }
    var pending by remember { mutableStateOf<PendingAction?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = NAV_CLEARANCE),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item { RootSwitcher(vm) }

        if (!vm.allFilesOk && vm.mode == AccessMode.STANDARD) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Нужен доступ ко всем файлам", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Без него список папок будет неполным.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { openAllFilesSettings(context) }) { Text("Открыть настройки") }
                    }
                }
            }
        }

        item { Breadcrumbs(vm) }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                items(SortMode.entries) { s ->
                    FilterChip(
                        selected = vm.sort == s,
                        onClick = { vm.sort = s },
                        label = { Text(s.label) },
                    )
                }
            }
        }

        if (vm.loading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) }
        }

        items(list, key = { it.path }) { entry ->
            EntryRow(
                entry = entry,
                parentTotal = total,
                onOpen = { vm.open(entry.path) },
                onInfo = { vm.showInfo(entry) },
                onOpenFile = {
                    openFileExternally(context, entry.path) {
                        vm.message = "Нет приложения, которое может открыть «${entry.name}»"
                    }
                },
            )
        }

        if (list.isEmpty() && !vm.loading) {
            item {
                Text(
                    "Папка пуста или нет доступа",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(24.dp),
                )
            }
        }
    }

    InfoSheet(vm = vm, onRequest = { pending = it })
    ConfirmDialog(action = pending, onDismiss = { pending = null })
}

@Composable
private fun RootSwitcher(vm: MainViewModel) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Корень сканирования · режим: ${vm.mode.label}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = vm.scanRoot == STANDARD_ROOT,
                    onClick = { vm.changeScanRoot(STANDARD_ROOT) },
                    label = { Text("Память (/storage/emulated/0)") },
                )
                FilterChip(
                    selected = vm.scanRoot == SYSTEM_ROOT,
                    onClick = { vm.changeScanRoot(SYSTEM_ROOT) },
                    enabled = vm.rootOk,
                    label = { Text("Весь корень (/) · Root") },
                )
            }
        }
    }
}

@Composable
private fun Breadcrumbs(vm: MainViewModel) {
    val crumbs = remember(vm.path, vm.scanRoot) { buildCrumbs(vm.scanRoot, vm.path) }
    LazyRow(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(vertical = 4.dp),
    ) {
        items(crumbs) { (label, target) ->
            AssistChip(onClick = { vm.open(target) }, label = { Text(label) })
        }
    }
}

/** Хлебные крошки: первая — корень сканирования, дальше каждый сегмент пути. */
private fun buildCrumbs(root: String, path: String): List<Pair<String, String>> {
    val rootLabel = if (root == SYSTEM_ROOT) "/" else "Память"
    val out = mutableListOf(rootLabel to root)
    var current = root
    path.removePrefix(root).trim('/').split('/').filter { it.isNotEmpty() }.forEach { seg ->
        current = joinPath(current, seg)
        out += seg to current
    }
    return out
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    entry: FsEntry,
    parentTotal: Long,
    onOpen: () -> Unit,
    onInfo: () -> Unit,
    onOpenFile: () -> Unit,
) {
    val share = (entry.sizeBytes.toFloat() / parentTotal).coerceIn(0f, 1f)
    val accent = if (entry.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
    val countLabel = if (entry.isDir) "объектов: ${entry.fileCount}" else "файл"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                // Тап по файлу открывает его системным приложением; по папке — заходит внутрь.
                // Инфо и удаление остаются по долгому нажатию или кнопке «i».
                onClick = { if (entry.isDir) onOpen() else onOpenFile() },
                onLongClick = onInfo,
            ),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))) {
            // Полоска — доля веса относительно текущей папки
            Box(
                Modifier
                    .matchParentSize()
                    .fillMaxWidth(share)
                    .background(accent.copy(alpha = 0.14f)),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (entry.isDir) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = accent,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${formatBytes(entry.sizeBytes)} · ${"%.1f".format(share * 100)}% · $countLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onInfo) {
                    Icon(Icons.Filled.Info, contentDescription = "Подробнее")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InfoSheet(vm: MainViewModel, onRequest: (PendingAction) -> Unit) {
    val entry = vm.infoEntry ?: return
    val protected = isProtected(entry.path)

    ModalBottomSheet(onDismissRequest = { vm.closeInfo() }) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(entry.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(
                entry.path,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))

            val i = vm.info
            if (i == null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                InfoRow("Размер", "${formatBytes(i.sizeBytes)} (${i.sizeBytes} байт)")
                InfoRow("Права доступа", i.permissions)
                InfoRow("Владелец uid / gid", "${i.uid} / ${i.gid}")
                InfoRow("Изменён", formatDate(i.modified))
                InfoRow("Файлов внутри", i.fileCount.toString())
                InfoRow("Папок внутри", i.dirCount.toString())
            }

            if (protected) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Это системный раздел Android. Удаление или очистка может сделать " +
                        "устройство неработоспособным, вплоть до невозможности загрузки. " +
                        "Защиты от этого в приложении нет — действуйте только если понимаете риск.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(20.dp))
            if (entry.isDir) {
                OutlinedButton(
                    onClick = {
                        onRequest(
                            PendingAction(
                                title = if (protected) "Очистить СИСТЕМНЫЙ раздел?" else "Очистить содержимое?",
                                text = if (protected) {
                                    "«${entry.path}» — системный раздел. Очистка его содержимого " +
                                        "может привести к невозможности загрузки устройства. Продолжить?"
                                } else {
                                    "Все файлы и папки внутри «${entry.name}» будут удалены. Сама папка останется."
                                },
                                confirmLabel = "Очистить",
                                destructive = true,
                                action = { vm.clearFolder(entry) },
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Очистить содержимое") }
                Spacer(Modifier.height(8.dp))
            }
            Button(
                onClick = {
                    onRequest(
                        PendingAction(
                            title = if (protected) "Удалить СИСТЕМНЫЙ объект?" else "Удалить навсегда?",
                            text = if (protected) {
                                "«${entry.path}» — часть системного раздела Android. Удаление может " +
                                    "сделать устройство неработоспособным вплоть до необходимости перепрошивки. " +
                                    "Это действие необратимо. Продолжить?"
                            } else {
                                "«${entry.name}» будет удалён без возможности восстановления."
                            },
                            confirmLabel = "Удалить",
                            destructive = true,
                            action = { vm.deletePaths(listOf(entry.path)) },
                        ),
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Удалить навсегда") }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
