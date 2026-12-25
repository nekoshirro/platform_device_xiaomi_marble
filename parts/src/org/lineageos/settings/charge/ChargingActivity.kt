/*
 * SPDX-FileCopyrightText: The Evolution X Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.charge

import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.lineageos.settings.R
import org.lineageos.settings.ui.ExpressiveFooter
import org.lineageos.settings.ui.ExpressiveGroup
import org.lineageos.settings.ui.ExpressiveRow
import org.lineageos.settings.ui.ExpressiveScaffold
import org.lineageos.settings.ui.ExpressiveScreen
import org.lineageos.settings.ui.ExpressiveSliderRow
import org.lineageos.settings.ui.ExpressiveSwitchRow
import org.lineageos.settings.ui.ExpressiveTheme

class ChargingActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            battery = ChargingUtils.readBattery(this@ChargingActivity)
            heatPaused = ChargingUtils.heatPaused
            handler.postDelayed(this, REFRESH_MS)
        }
    }

    private var limitEnabled by mutableStateOf(false)
    private var limit by mutableIntStateOf(ChargingUtils.MAX_LIMIT)
    private var heatPause by mutableStateOf(false)
    private var heatPaused by mutableStateOf(false)
    private var battery by mutableStateOf(BatteryReading())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val limitSupported = ChargingUtils.isLimitSupported(this)
        val heatPauseSupported = ChargingUtils.isHeatPauseSupported()

        setContent {
            ExpressiveTheme {
                ExpressiveScaffold(
                    title = stringResource(R.string.charging_title),
                    onBack = { finish() },
                ) { padding ->
                    ExpressiveScreen(modifier = Modifier.padding(padding)) {
                        LimitGroup(limitSupported, heatPauseSupported)
                        ChargeBoostGroup()
                        BatteryGroup()
                        ExpressiveFooter(stringResource(R.string.charging_footer))
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        limitEnabled = ChargingUtils.isLimitEnabled(this)
        limit = ChargingUtils.getLimit(this)
        heatPause = ChargingUtils.isHeatPauseEnabled(this)
        tick.run()
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
        super.onStop()
    }

    @Composable
    private fun LimitGroup(limitSupported: Boolean, heatPauseSupported: Boolean) {
        ExpressiveGroup(title = stringResource(R.string.charging_limit_category)) {
            item {
                ExpressiveSwitchRow(
                    titleText = stringResource(R.string.charging_limit_title),
                    summaryText = stringResource(
                        if (limitSupported) R.string.charging_limit_summary
                        else R.string.charging_unsupported
                    ),
                    isChecked = limitEnabled && limitSupported,
                    isEnabled = limitSupported,
                    onChange = {
                        ChargingUtils.setLimitEnabled(this@ChargingActivity, it)
                        limitEnabled = it
                    },
                )
            }
            item {
                ExpressiveSliderRow(
                    title = stringResource(R.string.charging_limit_level_title),
                    value = limit,
                    valueRange = ChargingUtils.MIN_LIMIT..ChargingUtils.MAX_LIMIT,
                    valueLabel = { "$it%" },
                    enabled = limitSupported && limitEnabled,
                    onValueChange = { limit = it },
                    onValueChangeFinished = {
                        ChargingUtils.setLimit(this@ChargingActivity, it)
                    },
                )
            }
            item {
                ExpressiveSwitchRow(
                    titleText = stringResource(R.string.charging_heat_title),
                    summaryText = stringResource(
                        if (heatPauseSupported) R.string.charging_heat_summary
                        else R.string.charging_unsupported
                    ),
                    isChecked = heatPause && heatPauseSupported,
                    isEnabled = heatPauseSupported,
                    onChange = {
                        ChargingUtils.setHeatPauseEnabled(this@ChargingActivity, it)
                        heatPause = it
                    },
                )
            }
        }
    }

    @Composable
    private fun BatteryGroup() {
        val status = when {
            !battery.plugged -> R.string.charging_status_unplugged
            heatPaused -> R.string.charging_status_heat_paused
            battery.status == BatteryManager.BATTERY_STATUS_FULL -> R.string.charging_status_full
            battery.status == BatteryManager.BATTERY_STATUS_CHARGING ->
                R.string.charging_status_charging
            else -> R.string.charging_status_paused
        }
        ExpressiveGroup(title = stringResource(R.string.charging_battery_category)) {
            item { ValueRow(R.string.charging_status_title, stringResource(status)) }
            item {
                ValueRow(
                    R.string.charging_power_title,
                    stringResource(R.string.charging_power_value, battery.watts),
                )
            }
            item {
                ValueRow(
                    R.string.charging_current_title,
                    stringResource(R.string.charging_current_value, battery.amps),
                )
            }
            item {
                ValueRow(
                    R.string.charging_voltage_title,
                    stringResource(R.string.charging_voltage_value, battery.volts),
                )
            }
            item {
                ValueRow(
                    R.string.charging_temperature_title,
                    stringResource(R.string.charging_temperature_value, battery.celsius),
                )
            }
        }
    }

    @Composable
    private fun ValueRow(titleRes: Int, value: String) {
        ExpressiveRow(title = stringResource(titleRes), trailing = { Text(value) })
    }

    companion object {
        private const val REFRESH_MS = 1000L
    }
}
