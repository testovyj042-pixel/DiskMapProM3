package com.diskmap.pro

import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.diskmap.pro.ui.DiskMapApp
import com.diskmap.pro.ui.MainViewModel
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    /** Когда пользователь ответил на запрос Shizuku — пересчитываем режим доступа. */
    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        vm.refreshAccess(Environment.isExternalStorageManager())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(shizukuListener)
        setContent {
            DiskMapApp(vm)
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshAccess(Environment.isExternalStorageManager())
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuListener)
        super.onDestroy()
    }
}
