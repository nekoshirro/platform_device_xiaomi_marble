/*
 * SPDX-FileCopyrightText: The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.charge

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log

/** Re-applies Charge Boost after charger handshake and enforces thermal charge guards. */
class ChargeBoostService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val applyAll = Runnable {
        ChargeBoostUtils.nudgeAuthentication(this)
        ChargeBoostUtils.applyBoost(this)
    }
    private val enforceHeatPause = Runnable {
        if (ChargingUtils.heatPaused && ChargingUtils.isHeatPauseEnabled(this)) {
            ChargingUtils.applyHeatPause(this, pause = true)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> scheduleApply()
                Intent.ACTION_POWER_DISCONNECTED -> {
                    handler.removeCallbacks(applyAll)
                    handler.removeCallbacks(enforceHeatPause)
                    if (ChargingUtils.heatPaused) {
                        ChargingUtils.heatPaused = false
                        ChargingUtils.applyHeatPause(this@ChargeBoostService, pause = false)
                    }
                }
                Intent.ACTION_BATTERY_CHANGED -> checkTemperature(intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        val sticky = registerReceiver(receiver, filter)
        if (sticky != null) {
            checkTemperature(sticky)
            if (sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) > 0) {
                scheduleApply()
            }
        }
    }

    private fun scheduleApply() {
        handler.removeCallbacks(applyAll)
        APPLY_DELAYS_MS.forEach { handler.postDelayed(applyAll, it) }
    }

    private fun checkTemperature(status: Intent) {
        val temp = status.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) > 0
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)

        // 1. Charge Boost guard (>= 42C hold off, <= 40C resume)
        var hot = ChargeBoostUtils.hot
        if (!hot && temp >= ChargeBoostUtils.TEMP_HOT) {
            hot = true
        } else if (hot && temp <= ChargeBoostUtils.TEMP_RESUME) {
            hot = false
        }
        if (hot != ChargeBoostUtils.hot) {
            ChargeBoostUtils.hot = hot
            Log.i(TAG, "Battery at ${temp / 10f}C, boost ${if (hot) "held off" else "resumed"}")
            ChargeBoostUtils.applyBoost(this)
        }

        // 2. Pause when hot guard (>= 43C suspend charging, <= 40C resume)
        if (!ChargingUtils.isHeatPauseEnabled(this) || !plugged) {
            if (ChargingUtils.heatPaused) {
                ChargingUtils.heatPaused = false
                handler.removeCallbacks(enforceHeatPause)
                ChargingUtils.applyHeatPause(this, pause = false, batteryLevel = level)
            }
            return
        }

        var pause = ChargingUtils.heatPaused
        if (!pause && temp >= ChargingUtils.HEAT_PAUSE_TEMP) {
            pause = true
        } else if (pause && temp <= ChargingUtils.HEAT_RESUME_TEMP) {
            pause = false
        }
        if (pause != ChargingUtils.heatPaused) {
            ChargingUtils.heatPaused = pause
            Log.i(TAG, "Battery at ${temp / 10f}C, charging ${if (pause) "paused" else "resumed"}")
            ChargingUtils.applyHeatPause(this, pause = pause, batteryLevel = level)
        }
        if (ChargingUtils.heatPaused) {
            handler.removeCallbacks(enforceHeatPause)
            handler.postDelayed(enforceHeatPause, 500L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        handler.removeCallbacks(applyAll)
        handler.removeCallbacks(enforceHeatPause)
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ChargeBoostService"
        private val APPLY_DELAYS_MS = longArrayOf(2000, 5000, 12000)
    }
}
