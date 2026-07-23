package com.example

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.example.service.UDiskBroadcastReceiver
import com.example.ui.CourseViewModel
import com.example.ui.components.BentoHomeScreen
import com.example.ui.theme.CoursePlayerTheme

class MainActivity : ComponentActivity() {

    private val viewModel: CourseViewModel by viewModels {
        CourseViewModel.Factory(application)
    }
    private var uDiskReceiver: UDiskBroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            enableEdgeToEdge()
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // Register U-Disk Broadcast Receiver safely for media mount/unmount events
        try {
            uDiskReceiver = UDiskBroadcastReceiver { isMounted ->
                viewModel.setUDiskStatus(isMounted)
                if (isMounted) {
                    viewModel.rescanStorage()
                    android.widget.Toast.makeText(this, "检测到新U盘已连接", android.widget.Toast.LENGTH_SHORT).show()
                }
            }

            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_MEDIA_MOUNTED)
                addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                addDataScheme("file")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.registerReceiver(
                    this,
                    uDiskReceiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED
                )
            } else {
                registerReceiver(uDiskReceiver, filter)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        setContent {
            CoursePlayerTheme {
                BentoHomeScreen(viewModel = viewModel)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        uDiskReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
