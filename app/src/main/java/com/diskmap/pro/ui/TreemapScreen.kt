package com.diskmap.pro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diskmap.pro.core.FileCategory
import com.diskmap.pro.core.FsEntry
import com.diskmap.pro.core.formatBytes

private data class Tile(val entry: FsEntry, val rect: Rect)

private val PALETTE = listOf(
    Color(0xFF1565C0), Color(0xFF2E7D32), Color(0xFFEF6C00), Color(0xFF6A1B9A),
    Color(0xFFC62828), Color(0xFF00838F), Color(0xFF4E342E), Color(0xFF37474F),
)

/**
 * Treemap с бинарным делением: список делится пополам по весу,
 * направление разреза выбирается по большей стороне прямоугольника.
 */
private fun layoutTreemap(items: List<FsEntry>, bounds: Rect): List<Tile> {
    val sorted = items.filter { it.sizeBytes > 0 }.sortedByDescending { it.sizeBytes }
    val out = mutableListOf<Tile>()

    fun place(list: List<FsEntry>, r: Rect) {
        if (list.isEmpty() || r.width <= 1f || r.height <= 1f) return
        if (list.size == 1) {
            out += Tile(list[0], r)
            return
        }
        val total = list.sumOf { it.sizeBytes }.toDouble()
        var acc = 0.0
        var split = 1
        for (i in list.indices) {
            acc += list[i].sizeBytes
            if (acc >= total / 2) {
                split = (i + 1).coerceIn(1, list.size - 1)
                break
            }
        }
        val first = list.subList(0, split)
        val second = list.subList(split, list.size)
        val frac = (first.sumOf { it.sizeBytes } / total).toFloat()
        if (r.width >= r.height) {
            val w = r.width * frac
            place(first, Rect(r.left, r.top, r.left + w, r.bottom))
            place(second, Rect(r.left + w, r.top, r.right, r.bottom))
        } else {
            val h = r.height * frac
            place(first, Rect(r.left, r.top, r.right, r.top + h))
            place(second, Rect(r.left, r.top + h, r.right, r.bottom))
        }
    }

    place(sorted, bounds)
    return out
}

@Composable
fun TreemapScreen(vm: MainViewModel) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val tiles = remember(vm.entries, size) {
        layoutTreemap(vm.entries, Rect(0f, 0f, size.width.toFloat(), size.height.toFloat()))
    }
    val measurer = rememberTextMeasurer()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = com.diskmap.pro.ui.NAV_CLEARANCE),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Карта памяти", style = MaterialTheme.typography.headlineSmall)
        Text(
            "${vm.path} · ${formatBytes(vm.entries.sumOf { it.sizeBytes })}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (vm.path != vm.scanRoot) {
                OutlinedButton(onClick = { vm.up() }) { Text("Наверх") }
            }
            Button(onClick = { vm.computeCategories() }, enabled = !vm.categoriesBusy) {
                Text(if (vm.categoriesBusy) "Считаю…" else "Категории")
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(24.dp))
                .onSizeChanged { size = it },
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(tiles) {
                        detectTapGestures { offset ->
                            tiles.firstOrNull { it.rect.contains(offset) }?.let { t ->
                                if (t.entry.isDir) vm.open(t.entry.path) else vm.showInfo(t.entry)
                            }
                        }
                    },
            ) {
                tiles.forEachIndexed { i, t ->
                    val color = PALETTE[i % PALETTE.size]
                    drawRect(color = color, topLeft = t.rect.topLeft, size = t.rect.size)
                    drawRect(
                        color = Color.White.copy(alpha = 0.5f),
                        topLeft = t.rect.topLeft,
                        size = t.rect.size,
                        style = Stroke(width = 2f),
                    )
                    val w = t.rect.width
                    val h = t.rect.height
                    if (w > 72f && h > 36f) {
                        val layout = measurer.measure(
                            text = "${t.entry.name}\n${formatBytes(t.entry.sizeBytes)}",
                            style = TextStyle(color = Color.White, fontSize = 12.sp),
                            overflow = TextOverflow.Ellipsis,
                            constraints = Constraints(
                                maxWidth = (w - 12f).toInt().coerceAtLeast(1),
                                maxHeight = (h - 12f).toInt().coerceAtLeast(1),
                            ),
                        )
                        drawText(layout, topLeft = t.rect.topLeft + Offset(6f, 6f))
                    }
                }
            }
        }

        if (vm.categories.isNotEmpty()) {
            CategoryList(vm.categories)
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun CategoryList(categories: Map<FileCategory, Long>) {
    val total = categories.values.sum().coerceAtLeast(1L)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        categories.entries.sortedByDescending { it.value }.forEach { (cat, bytes) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(cat.label, modifier = Modifier.width(120.dp), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(
                    progress = { bytes.toFloat() / total },
                    modifier = Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)),
                )
                Spacer(Modifier.width(8.dp))
                Text(formatBytes(bytes), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
