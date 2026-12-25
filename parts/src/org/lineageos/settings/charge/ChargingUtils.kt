/*
 * SPDX-FileCopyrightText: The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.charge

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log
import androidx.preference.PreferenceManager
import com.android.internal.lineage.health.HealthInterface
import kotlin.math.abs
import org.lineageos.settings.R
import org.lineageos.settings.utils.FileUtils

/**
 * Charging settings backed by Lineage HealthInterface (charging limit) and local
 * thermal pause (input_suspend at >= 43C, resume <= 40C) for devices without bypass charging.
 */
object ChargingUtils {
    private const val TAG = "ChargingUtils"

    const val MIN_LIMIT = 70
    const val MAX_LIMIT = 100

    const val KEY_HEAT_PAUSE = "charging_heat_pause_enabled"
    const val HEAT_PAUSE_TEMP = 430 // 43.0 C
    const val HEAT_RESUME_TEMP = 400 // 40.0 C

    private const val NODE_INPUT_SUSPEND = "/sys/class/qcom-battery/input_suspend"

    @Volatile
    var heatPaused = false

    private fun health(context: Context): HealthInterface? =
        runCatching { HealthInterface.getInstance(context) }.getOrNull()

    fun isLimitSupported(context: Context): Boolean =
        health(context)?.isChargingControlSupported == true

    fun isLimitEnabled(context: Context): Boolean {
        val h = health(context) ?: return false
        return h.enabled && h.mode == HealthInterface.MODE_LIMIT
    }

    fun setLimitEnabled(context: Context, enabled: Boolean) {
        val h = health(context) ?: return
        if (enabled) {
            h.setMode(HealthInterface.MODE_LIMIT)
        }
        h.setEnabled(enabled)
    }

    fun getLimit(context: Context): Int =
        (health(context)?.limit ?: MAX_LIMIT).coerceIn(MIN_LIMIT, MAX_LIMIT)

    fun setLimit(context: Context, limit: Int) {
        health(context)?.setLimit(limit.coerceIn(MIN_LIMIT, MAX_LIMIT))
    }

    fun isHeatPauseSupported(): Boolean = FileUtils.fileExists(NODE_INPUT_SUSPEND)

    fun isHeatPauseEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean(KEY_HEAT_PAUSE, false)

    fun setHeatPauseEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putBoolean(KEY_HEAT_PAUSE, enabled).apply()
        if (enabled) {
            ChargeBoostUtils.startService(context)
        } else if (heatPaused) {
            heatPaused = false
            applyHeatPause(context, pause = false)
        }
    }

    fun applyHeatPause(context: Context, pause: Boolean, batteryLevel: Int = -1) {
        if (!isHeatPauseSupported()) return
        if (pause) {
            val ok = FileUtils.writeLine(NODE_INPUT_SUSPEND, "1")
            Log.i(TAG, "Heat pause engaged (input_suspend=1, ok=$ok)")
        } else {
            val heldByLimit = isLimitEnabled(context) &&
                batteryLevel in 0..100 && batteryLevel >= getLimit(context)
            if (!heldByLimit) {
                val ok = FileUtils.writeLine(NODE_INPUT_SUSPEND, "0")
                Log.i(TAG, "Heat pause released (input_suspend=0, ok=$ok)")
            }
        }
    }

    /** Subtitle of the Charging entry in Settings. */
    fun getSummary(context: Context): String = when {
        heatPaused -> context.getString(R.string.charging_status_heat_paused)
        isLimitEnabled(context) ->
            context.getString(R.string.charging_limit_value, getLimit(context))
        ChargeBoostUtils.isSupported() && ChargeBoostUtils.isEnabled(context) ->
            context.getString(R.string.charge_boost_title)
        else -> context.getString(R.string.charging_summary)
    }

    fun readBattery(context: Context): BatteryReading {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val microamps = context.getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
        return BatteryReading(
            plugged = (status?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
            status = status?.getIntExtra(BatteryManager.EXTRA_STATUS, 0) ?: 0,
            amps = if (microamps == Int.MIN_VALUE) 0f else abs(microamps / 1_000_000f),
            volts = (status?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000f,
            celsius = (status?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f,
        )
    }
}

data class BatteryReading(
    val plugged: Boolean = false,
    val status: Int = 0,
    val amps: Float = 0f,
    val volts: Float = 0f,
    val celsius: Float = 0f,
) {
    val watts: Float get() = amps * volts
}
