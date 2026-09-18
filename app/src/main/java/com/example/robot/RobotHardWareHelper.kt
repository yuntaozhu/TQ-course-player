package com.example.robot

import android.content.Context
import android.util.Log
import com.example.service.RobotHardwareManager

/**
 * Static hardware control helper wrapper for D7 Robot.
 * Binds RobotHardwareManager and maintains application context for static invocation.
 */
object RobotHardWareHelper {
    private const val TAG = "RobotHardWareHelper"
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        Log.i(TAG, "RobotHardWareHelper initialized with Application Context.")
    }

    /**
     * Binds head control: 0: Center, 1: Left, 2: Right, 4: Up, 5: Down
     */
    fun controlHead(action: Int, param: Int = 0) {
        val ctx = appContext
        if (ctx != null) {
            RobotHardwareManager.controlHead(ctx, action, param)
        } else {
            Log.w(TAG, "controlHead: Ignored. Helper not initialized.")
        }
    }

    /**
     * Binds hand control: 0: Reset, 1: Left up, 4: Right up, 8: Left reset, 9: Right reset, 7: Stop
     */
    fun controlHand(action: Int, param: Int = 0) {
        val ctx = appContext
        if (ctx != null) {
            RobotHardwareManager.controlHand(ctx, action, param)
        } else {
            Log.w(TAG, "controlHand: Ignored. Helper not initialized.")
        }
    }
}
