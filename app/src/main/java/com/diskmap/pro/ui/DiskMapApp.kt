package com.diskmap.pro.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.diskmap.pro.ui.theme.DiskMapTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze

/** Описание подтверждаемого действия: показывается диалогом, и только после «Да» вызывается action. */
data class PendingAction(
    val title: String,
    val text: String,
    val confirmLabel: String,
    val destructive: Boolean,
    val action: () -> Unit,
)

@Composable
fun ConfirmDialog(action: PendingAction?, onDismiss: () -> Unit) {
    if (action == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(action.title) },
        text = { Text(action.text) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    action.action()
                },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (action.destructive) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                ),
            ) { Text(action.confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

/** Открывает экран «Доступ ко всем файлам» для этого приложения. */
fun openAllFilesSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }.onFailure {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
fun DiskMapApp(vm: MainViewModel) {
    DiskMapTheme {
        var tab by rememberSaveable { mutableStateOf(Tab.EXPLORER) }
        val snackbar = remember { SnackbarHostState() }
        val hazeState = remember { HazeState() }

        LaunchedEffect(vm.message) {
            val text = vm.message
            if (text != null) {
                vm.message = null
                snackbar.showSnackbar(text)
            }
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
        ) { inner ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inner),
            ) {
                // Контент помечен .haze(...) — Haze захватывает его пиксели, чтобы панель ниже
                // могла показать настоящее размытие того, что находится у неё за спиной.
                Box(modifier = Modifier.fillMaxSize().haze(hazeState)) {
                    when (tab) {
                        Tab.EXPLORER -> ExplorerScreen(vm)
                        Tab.MAP -> TreemapScreen(vm)
                        Tab.MEGA -> MegaCleanScreen(vm)
                        Tab.SETTINGS -> SettingsScreen(vm)
                    }
                }
                FloatingNavBar(
                    selected = tab,
                    onSelect = { tab = it },
                    hazeState = hazeState,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}
