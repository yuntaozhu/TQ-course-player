package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast

class UDiskBroadcastReceiver(private val onUDiskStatusChanged: (Boolean) -> Unit) : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == Intent.ACTION_MEDIA_MOUNTED || action == Intent.ACTION_MEDIA_UNMOUNTED) {
            val isMounted = (action == Intent.ACTION_MEDIA_MOUNTED)
            Log.d("UDiskReceiver", "UDisk status changed: mounted=$isMounted")
            onUDiskStatusChanged(isMounted)
        }
    }
}
