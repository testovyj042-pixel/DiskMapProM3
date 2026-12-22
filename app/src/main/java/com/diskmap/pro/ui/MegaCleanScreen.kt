package com.diskmap.pro.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diskmap.pro.core.MegaResult
import com.diskmap.pro.core.formatBytes

@Composable
fun MegaCleanScreen(vm: MainViewModel) {
    var pending by remember { mutableStateOf<PendingAction?>(null) }
    val totalBytes = vm.megaResults.sumOf { it.bytes }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp, end = 16.dp, top = 12.dp, bottom = NAV_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("Мега-Очистка", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Сканирует корень «${vm.scanRoot}» и группирует мусор по категориям. " +
                    "Ничего не удаляется без подтверждения.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { vm.runMega() },
                enabled = !vm.megaBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (vm.megaBusy) "Сканирование…" else "Сканировать в один тап")
            }
            if (vm.megaBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            if (vm.megaResults.isNotEmpty()) {
                Text(
                    "Можно освободить: ${formatBytes(totalBytes)}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }

        items(vm.megaResults, key = { it.group.name }) { result ->
            MegaCard(result = result, onDelete = {
                pending = PendingAction(
                    title = "Удалить группу?",
                    text = "«${result.group.title}»: ${result.items.size} объектов, " +
                        "${formatBytes(result.bytes)}. Действие необратимо.",
                    confirmLabel = "Удалить",
                    destructive = true,
                    action = { vm.deleteMegaGroup(result.group) },
                )
            })
        }
    }

    ConfirmDialog(action = pending, onDismiss = { pending = null })
}

@Composable
private fun MegaCard(result: MegaResult, onDelete: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(result.group.title, style = MaterialTheme.typography.titleMedium)
            Text(
                "${result.items.size} объектов · ${formatBytes(result.bytes)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            result.items.take(20).forEach { item ->
                Text(
                    "${item.path} · ${formatBytes(item.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (result.items.size > 20) {
                Text("…и ещё ${result.items.size - 20}", style = MaterialTheme.typography.bodySmall)
            }
            if (result.items.isNotEmpty()) {
                Button(
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Удалить найденное") }
            }
        }
    }
}
