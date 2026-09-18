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
import android.view.KeyEvent
import android.widget.Toast
import com.example.service.UDiskBroadcastReceiver
import com.example.ui.ClassroomCommand
import com.example.ui.CourseViewModel
import com.example.ui.PlaybackMode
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

    private var lastNextPageTime = 0L
    private var bKeyKeyDownTime = 0L

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Intercept remote keys in any mode if a course is actively playing
        if (viewModel.activePlayingCourse.value == null) {
            return super.dispatchKeyEvent(event)
        }

        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    if (event.repeatCount == 0) {
                        val now = System.currentTimeMillis()
                        if (now - lastNextPageTime < 400) {
                            // Double-click detected -> Praise
                            viewModel.handleRemoteCommand(ClassroomCommand.PRAISE)
                            lastNextPageTime = 0L // Reset
                        } else {
                            viewModel.handleRemoteCommand(ClassroomCommand.NEXT)
                            lastNextPageTime = now
                        }
                    }
                    return true
                }
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                    if (event.repeatCount == 0) {
                        viewModel.handleRemoteCommand(ClassroomCommand.PREV)
                    }
                    return true
                }
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DPAD_CENTER -> {
                    if (event.repeatCount == 0) {
                        viewModel.handleRemoteCommand(ClassroomCommand.READ)
                    }
                    return true
                }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SETTINGS -> {
                    if (event.repeatCount == 0) {
                        viewModel.showModeSelectionDialog.value = true
                    }
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_MUTE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (event.repeatCount == 0) {
                        viewModel.handleRemoteCommand(ClassroomCommand.STOP)
                    }
                    return true
                }
                KeyEvent.KEYCODE_B, KeyEvent.KEYCODE_PERIOD -> {
                    if (event.repeatCount == 0) {
                        bKeyKeyDownTime = System.currentTimeMillis()
                    } else if (bKeyKeyDownTime != 0L && System.currentTimeMillis() - bKeyKeyDownTime > 2000) {
                        // Long press 2s -> Emergency Stop
                        viewModel.handleRemoteCommand(ClassroomCommand.EMERGENCY_STOP)
                        bKeyKeyDownTime = 0L
                    }
                    return true
                }
            }
        } else if (event.action == KeyEvent.ACTION_UP) {
            if (event.keyCode == KeyEvent.KEYCODE_B || event.keyCode == KeyEvent.KEYCODE_PERIOD) {
                if (bKeyKeyDownTime != 0L && System.currentTimeMillis() - bKeyKeyDownTime < 2000) {
                    // Short press -> Stop Audio/Action
                    viewModel.handleRemoteCommand(ClassroomCommand.STOP)
                }
                bKeyKeyDownTime = 0L
                return true
            }
        }

        return super.dispatchKeyEvent(event)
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
