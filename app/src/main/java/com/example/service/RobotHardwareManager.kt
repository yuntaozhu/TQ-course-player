package com.example.service

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object RobotHardwareManager {
    private const val TAG = "RobotHardwareManager"
    private val executor = Executors.newSingleThreadExecutor()
    private var robotManager: Any? = null
    private var handControlMethod: java.lang.reflect.Method? = null
    private var headControlMethod: java.lang.reflect.Method? = null
    private var motorControlMethod: java.lang.reflect.Method? = null
    private var motorSpeedMethod: java.lang.reflect.Method? = null

    init {
        initRobotManagerReflection()
    }

    private fun initRobotManagerReflection() {
        try {
            val smClass = Class.forName("android.hardware.RobotManager")
            // Or try getting from context system service
            Log.i(TAG, "Successfully found android.hardware.RobotManager class via reflection")
        } catch (e: Exception) {
            Log.w(TAG, "android.hardware.RobotManager not directly loadable, will use HTTP fallback or reflection per call", e)
        }
    }

    private fun getManager(context: Context): Any? {
        if (robotManager == null) {
            try {
                // Try context getSystemService("robot") or similar
                robotManager = context.getSystemService("robot")
                if (robotManager == null) {
                    val clazz = Class.forName("android.hardware.RobotManager")
                    // If it has getInstance or constructor
                    val getInst = clazz.methods.find { it.name == "getInstance" || it.name == "getDefault" }
                    if (getInst != null) {
                        robotManager = getInst.invoke(null)
                    } else {
                        try {
                            robotManager = clazz.newInstance()
                        } catch (_: Exception) {}
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Could not instantiate RobotManager via reflection: ${e.message}")
            }
        }
        return robotManager
    }

    /**
     * Hand control:
     * 1: left arm up, 2: left arm down, 4: right arm up, 8: left arm reset, 9: right arm reset, 0: both arms reset, 7: both arms stop
     */
    fun controlHand(context: Context, type: Int, param: Int) {
        Log.i(TAG, "controlHand: type=$type, param=$param")
        // Safety constraint check: cautious with down (2 or 5)
        if (type == 2 || type == 5) {
            Log.w(TAG, "Safety warning: lowering arm invoked. Use with care.")
        }
        executor.execute {
            var invoked = false
            try {
                val mgr = getManager(context)
                if (mgr != null) {
                    if (handControlMethod == null) {
                        handControlMethod = mgr.javaClass.methods.find { it.name == "robot_hand_control" || it.name.contains("hand", ignoreCase = true) }
                    }
                    if (handControlMethod != null) {
                        try {
                            handControlMethod?.invoke(mgr, type, param)
                        } catch (e: Exception) {
                            try {
                                handControlMethod?.invoke(mgr, type)
                            } catch (e2: Exception) {
                                handControlMethod?.invoke(mgr, param)
                            }
                        }
                        invoked = true
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error invoking robot_hand_control via reflection", e)
            }

            if (!invoked) {
                sendHttpAction("hand_${type}_${param}")
            }
        }
    }

    /**
     * Head control:
     * 0: center, 1: left, 2: right, 4: head up, 5: head down
     * Strict prohibition on calibration command (2, 1) in regular broadcast/courseware.
     */
    fun controlHead(context: Context, type: Int, param: Int) {
        if (type == 2 && param == 1) {
            Log.e(TAG, "BLOCKED: Forbidden head calibration command robot_head_control(2, 1) invoked!")
            return
        }
        Log.i(TAG, "controlHead: type=$type, param=$param")
        executor.execute {
            var invoked = false
            try {
                val mgr = getManager(context)
                if (mgr != null) {
                    if (headControlMethod == null) {
                        headControlMethod = mgr.javaClass.methods.find { it.name == "robot_head_control" || it.name.contains("head", ignoreCase = true) }
                    }
                    if (headControlMethod != null) {
                        try {
                            headControlMethod?.invoke(mgr, type, param)
                        } catch (e: Exception) {
                            try {
                                headControlMethod?.invoke(mgr, type)
                            } catch (e2: Exception) {
                                headControlMethod?.invoke(mgr, param)
                            }
                        }
                        invoked = true
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error invoking robot_head_control via reflection", e)
            }

            if (!invoked) {
                sendHttpAction("head_${type}_${param}")
            }
        }
    }

    /**
     * Motor speed set
     */
    fun setMotorSpeed(context: Context, speed: Int) {
        Log.i(TAG, "setMotorSpeed: speed=$speed")
        executor.execute {
            try {
                val mgr = getManager(context)
                if (mgr != null) {
                    if (motorSpeedMethod == null) {
                        motorSpeedMethod = mgr.javaClass.methods.find { it.name == "robot_motor_set_speed" }
                    }
                    motorSpeedMethod?.invoke(mgr, speed)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error setting motor speed", e)
            }
        }
    }

    /**
     * Motor control:
     * 0: stop, 1: forward, 2: backward, 3: left, 4: right
     */
    fun controlMotor(context: Context, dir: Int, param: Int) {
        Log.i(TAG, "controlMotor: dir=$dir, param=$param")
        executor.execute {
            var invoked = false
            try {
                val mgr = getManager(context)
                if (mgr != null) {
                    if (motorControlMethod == null) {
                        motorControlMethod = mgr.javaClass.methods.find { it.name == "robot_motor_control" }
                    }
                    if (motorControlMethod != null) {
                        motorControlMethod?.invoke(mgr, dir, param)
                        invoked = true
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error invoking robot_motor_control", e)
            }

            if (!invoked) {
                sendHttpAction("motor_${dir}_${param}")
            }
        }
    }

    /**
     * Safety motion reset on exit or pause:
     * Dual arms reset robot_hand_control(0, 0), head center robot_head_control(0, 0), motor emergency stop robot_motor_control(0, 0)
     */
    fun resetAllHardware(context: Context) {
        Log.i(TAG, "Executing safety hardware reset (hands center/reset, head center, motor stop)...")
        controlHand(context, 0, 0)
        controlHead(context, 0, 0)
        controlMotor(context, 0, 0)
    }

    private fun sendHttpAction(actionName: String) {
        try {
            val url = URL("http://127.0.0.1:8080/action?name=$actionName")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 800
            conn.readTimeout = 800
            val responseCode = conn.responseCode
            Log.d(TAG, "HTTP fallback action $actionName response: $responseCode")
            conn.disconnect()
        } catch (e: Exception) {
            Log.d(TAG, "HTTP fallback action $actionName skipped or failed: ${e.message}")
        }
    }

    fun speakTts(text: String) {
        executor.execute {
            try {
                val url = URL("http://127.0.0.1:8080/tts?text=${java.net.URLEncoder.encode(text, "UTF-8")}")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 800
                conn.readTimeout = 800
                conn.responseCode
                conn.disconnect()
            } catch (e: Exception) {
                Log.d(TAG, "HTTP TTS fallback failed: ${e.message}")
            }
        }
    }
}
