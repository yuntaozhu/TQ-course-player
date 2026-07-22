package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class UsbMountReceiver(
    private val onMediaStateChanged: (Boolean, String?) -> Unit
) : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val uri = intent.data
        val path = uri?.path

        Log.d("UsbMountReceiver", "Received action: $action, path: $path")

        when (action) {
            Intent.ACTION_MEDIA_MOUNTED -> {
                onMediaStateChanged(true, path)
            }
            Intent.ACTION_MEDIA_UNMOUNTED,
            Intent.ACTION_MEDIA_REMOVED,
            Intent.ACTION_MEDIA_BAD_REMOVAL -> {
                onMediaStateChanged(false, path)
            }
        }
    }
}
