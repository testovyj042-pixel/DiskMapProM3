package com.diskmap.pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.diskmap.pro.core.AccessMode
import com.diskmap.pro.core.Privileges

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp, end = 16.dp, top = 12.dp, bottom = NAV_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Доступ и Настройки", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Текущий режим: ${vm.mode.label}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        item {
            AccessCard(
                title = "Root (KernelSU / Magisk / Temp Root)",
                status = if (vm.rootOk) "Выдан: доступен весь корень /" else "Не получен",
                ok = vm.rootOk,
                hint = "Даёт доступ к /data, /system, /sdcard/Android/data и /data/local/tmp. " +
                    "Выполняет du, find и rm через su.",
            ) {
                Button(onClick = { vm.checkRoot() }) { Text("Запросить su") }
            }
        }

        item {
            AccessCard(
                title = "Shizuku",
                status = when {
                    vm.shizukuOk -> "Выдано разрешение"
                    vm.shizukuRunning -> "Сервис запущен, разрешение не выдано"
                    else -> "Сервис не запущен"
                },
                ok = vm.shizukuOk,
                hint = "Открывает Android/data и Android/obb без Root. Нужен запущенный Shizuku " +
                    "(через Wireless debugging или ADB).",
            ) {
                Button(onClick = {
                    if (vm.shizukuRunning) Privileges.requestShizuku()
                    else vm.message = "Сначала запустите Shizuku в приложении Shizuku"
                }) { Text("Подключить Shizuku") }
            }
        }

        item {
            AccessCard(
                title = "Доступ ко всем файлам (MANAGE_EXTERNAL_STORAGE)",
                status = if (vm.allFilesOk) "Выдано" else "Не выдано",
                ok = vm.allFilesOk,
                hint = "Работа с /storage/emulated/0 через java.io.File.",
            ) {
                OutlinedButton(onClick = { openAllFilesSettings(context) }) { Text("Открыть настройки") }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Системные разделы", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Жёсткой блокировки удаления нет: с Root можно удалить что угодно, включая " +
                            "/system, /boot, /vendor, /data и /storage. Для таких путей приложение " +
                            "показывает усиленное предупреждение перед удалением вместо обычного. " +
                            "Неправильное удаление системных файлов может сделать устройство неработоспособным.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Виртуальные папки /proc, /sys, /dev, /acct и /config не сканируются, " +
                            "иначе обход завис бы на файлах ядра.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccessCard(
    title: String,
    status: String,
    ok: Boolean,
    hint: String,
    action: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (ok) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(status, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) { action() }
        }
    }
}
