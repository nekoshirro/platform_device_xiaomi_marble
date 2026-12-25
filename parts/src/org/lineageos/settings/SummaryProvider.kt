/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.UserHandle
import android.provider.Settings
import org.lineageos.settings.charge.ChargingUtils
import org.lineageos.settings.saturation.SaturationUtils
import org.lineageos.settings.thermal.ThermalUtils

/**
 * Live subtitles for the Parts entries in Settings.
 */
class SummaryProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        val summary = when (method) {
            METHOD_THERMAL -> context.getString(
                if (ThermalUtils.getInstance(context).enabled) R.string.tile_on else R.string.tile_off
            )
            METHOD_REFRESH_RATE -> getRefreshRateSummary(context)
            METHOD_CHARGING -> ChargingUtils.getSummary(context)
            METHOD_SATURATION -> "${SaturationUtils.get(context)}%"
            else -> return null
        }
        return Bundle().apply { putString(KEY_SUMMARY, summary) }
    }

    private fun getRefreshRateSummary(context: Context): String {
        val raw = Settings.System.getStringForUser(
            context.contentResolver, "per_app_refresh_rate", UserHandle.USER_CURRENT
        ).orEmpty()
        val count = raw.split(",").count { entry ->
            val idx = entry.indexOf('=')
            idx > 0 && idx < entry.length - 1 && (entry.substring(idx + 1).trim().toIntOrNull() ?: 0) > 0
        }
        return when (count) {
            0 -> context.getString(R.string.per_app_rr_default)
            1 -> context.getString(R.string.per_app_rr_summary_one)
            else -> context.getString(R.string.per_app_rr_summary_many, count)
        }
    }

    override fun query(
        uri: Uri, projection: Array<String>?, selection: String?,
        selectionArgs: Array<String>?, sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0

    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?
    ): Int = 0

    companion object {
        private const val KEY_SUMMARY = "com.android.settings.summary"
        private const val METHOD_THERMAL = "thermalSummary"
        private const val METHOD_REFRESH_RATE = "refreshRateSummary"
        private const val METHOD_SATURATION = "saturationSummary"
        private const val METHOD_CHARGING = "chargingSummary"
    }
}
