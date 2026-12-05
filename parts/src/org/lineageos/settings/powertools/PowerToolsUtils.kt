/*
 * SPDX-FileCopyrightText: 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemProperties
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object PowerToolsUtils {

    private const val TAG = "PowerToolsUtils"
    private const val PREFS_NAME = "powertools_prefs"

    private const val KEY_PERF_MODE = "perf_mode_enabled"
    private const val KEY_APPLY_ON_BOOT = "apply_on_boot"
    private const val KEY_BOOT_IN_PROGRESS = "boot_apply_in_progress"
    private const val KEY_ACTIVE_PRESET = "active_preset_name"
    private const val KEY_HAS_SAVED_CONFIG = "has_saved_config"
    private const val KEY_SAVED_PRESETS = "saved_presets_json"
    private const val KEY_GPU_MIN = "gpu_min_freq"
    private const val KEY_GPU_MAX = "gpu_max_freq"

    private const val PROP_PERF_MODE_ACTIVE = "sys.perf_mode_active"
    private const val THERMAL_SCONFIG = "/sys/class/thermal/thermal_message/sconfig"
    private const val CPUFREQ_DIR = "/sys/devices/system/cpu/cpufreq"
    private const val GPU_AVAIL_FREQS = "/sys/class/kgsl/kgsl-3d0/gpu_available_frequencies"
    private const val GPU_MIN_NODE = "/sys/class/kgsl/kgsl-3d0/devfreq/min_freq"
    private const val GPU_MAX_NODE = "/sys/class/kgsl/kgsl-3d0/devfreq/max_freq"

    private fun getPrefs(context: Context): SharedPreferences =
        context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @JvmStatic
    fun isManualPerformanceModeActive(): Boolean =
        SystemProperties.get(PROP_PERF_MODE_ACTIVE, "1") == "2"

    fun isPerformanceModeEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_PERF_MODE, false)

    fun isApplyOnBootEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean(KEY_APPLY_ON_BOOT, false)

    fun setApplyOnBoot(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_APPLY_ON_BOOT, enabled).apply()
    }

    fun getActivePresetName(context: Context): String =
        getPrefs(context).getString(KEY_ACTIVE_PRESET, "") ?: ""

    fun discoverClusters(): List<DynamicCluster> {
        val dir = File(CPUFREQ_DIR)
        val policyDirs = dir.listFiles { f -> f.isDirectory && f.name.startsWith("policy") }
            ?.sortedBy { it.name.removePrefix("policy").toIntOrNull() ?: Int.MAX_VALUE }
            ?: return emptyList()

        val result = mutableListOf<DynamicCluster>()
        val total = policyDirs.size
        policyDirs.forEachIndexed { idx, policyDir ->
            val availFreqs = readFileText("${policyDir.absolutePath}/scaling_available_frequencies")
                .split(Regex("\\s+"))
                .mapNotNull { it.toIntOrNull() }
                .distinct()
                .sorted()
            if (availFreqs.isEmpty()) return@forEachIndexed

            val availGovs = readFileText("${policyDir.absolutePath}/scaling_available_governors")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .distinct()

            val minNow = readFileText("${policyDir.absolutePath}/scaling_min_freq").toIntOrNull()
                ?: availFreqs.first()
            val maxNow = readFileText("${policyDir.absolutePath}/scaling_max_freq").toIntOrNull()
                ?: availFreqs.last()
            val govNow = readFileText("${policyDir.absolutePath}/scaling_governor").trim()
                .ifEmpty { availGovs.firstOrNull().orEmpty() }

            val friendlyName = when {
                total == 1 -> "CPU Cluster"
                idx == 0 -> "LITTLE Cluster"
                idx == total - 1 -> "Prime Cluster"
                else -> "Big Cluster"
            }
            result += DynamicCluster(
                id = policyDir.name,
                name = friendlyName,
                policyPath = policyDir.absolutePath,
                availableFreqsKHz = availFreqs,
                availableGovernors = availGovs,
                defaultMinFreqKHz = availFreqs.first(),
                defaultMaxFreqKHz = availFreqs.last(),
                defaultGovernor = govNow,
            )
            // Keep minNow/maxNow usage explicit for lint clarity
            if (minNow < 0 || maxNow < 0) Log.d(TAG, "Unexpected freq on ${policyDir.name}")
        }
        return result
    }

    fun discoverGpuFreqsMHz(): List<Int> {
        val raw = readFileText(GPU_AVAIL_FREQS)
        return raw.split(Regex("\\s+"))
            .mapNotNull { it.toLongOrNull() }
            .map { (it / 1_000_000L).toInt() }
            .filter { it > 0 }
            .distinct()
            .sorted()
    }

    fun readCurrentClusterState(cluster: DynamicCluster): CpuClusterPreset {
        val min = readFileText(cluster.minNode).toIntOrNull() ?: cluster.defaultMinFreqKHz
        val max = readFileText(cluster.maxNode).toIntOrNull() ?: cluster.defaultMaxFreqKHz
        val gov = readFileText(cluster.govNode).trim().ifEmpty { cluster.defaultGovernor }
        return CpuClusterPreset(minFreqKHz = min, maxFreqKHz = max, governor = gov)
    }

    fun readCurrentGpuState(gpuFreqs: List<Int>): GpuPreset? {
        if (gpuFreqs.isEmpty()) return null
        val minHz = readFileText(GPU_MIN_NODE).toLongOrNull()
        val maxHz = readFileText(GPU_MAX_NODE).toLongOrNull()
        val minMHz = minHz?.let { (it / 1_000_000L).toInt() } ?: gpuFreqs.first()
        val maxMHz = maxHz?.let { (it / 1_000_000L).toInt() } ?: gpuFreqs.last()
        return GpuPreset(minFreqMHz = minMHz, maxFreqMHz = maxMHz)
    }

    fun setPerformanceMode(context: Context, enabled: Boolean) {
        getPrefs(context).edit()
            .putBoolean(KEY_PERF_MODE, enabled)
            .putBoolean(KEY_HAS_SAVED_CONFIG, true)
            .putString(KEY_ACTIVE_PRESET, "")
            .apply()
        applyPerformanceModeSys(enabled)
    }

    private fun applyPerformanceModeSys(enabled: Boolean) {
        runCatching {
            if (enabled) {
                SystemProperties.set(PROP_PERF_MODE_ACTIVE, "2")
                writeNode(THERMAL_SCONFIG, "6")
            } else {
                SystemProperties.set(PROP_PERF_MODE_ACTIVE, "1")
                writeNode(THERMAL_SCONFIG, "0")
            }
        }.onFailure {
            Log.w(TAG, "Failed to update performance mode", it)
        }
    }

    fun applyClusterConfig(
        context: Context,
        cluster: DynamicCluster,
        minFreqKHz: Int,
        maxFreqKHz: Int,
        governor: String?,
    ): Boolean {
        val lo = minOf(minFreqKHz, maxFreqKHz)
        val hi = maxOf(minFreqKHz, maxFreqKHz)
        val curMin = readFileText(cluster.minNode).toIntOrNull()
        val okFreqs = if (curMin != null && hi < curMin) {
            writeNode(cluster.minNode, lo.toString()) && writeNode(cluster.maxNode, hi.toString())
        } else {
            val wMax = writeNode(cluster.maxNode, hi.toString())
            val wMin = writeNode(cluster.minNode, lo.toString())
            if (curMin == null) writeNode(cluster.maxNode, hi.toString())
            wMax && wMin
        }
        val okGov = if (!governor.isNullOrBlank() && governor in cluster.availableGovernors) {
            writeNode(cluster.govNode, governor)
        } else {
            true
        }
        saveClusterPref(context, cluster.id, CpuClusterPreset(lo, hi, governor))
        return okFreqs && okGov
    }

    fun applyGpuConfig(context: Context, minFreqMHz: Int, maxFreqMHz: Int): Boolean {
        val loMHz = minOf(minFreqMHz, maxFreqMHz)
        val hiMHz = maxOf(minFreqMHz, maxFreqMHz)
        val loHz = loMHz.toLong() * 1_000_000L
        val hiHz = hiMHz.toLong() * 1_000_000L
        val curMin = readFileText(GPU_MIN_NODE).toLongOrNull()
        val ok = if (curMin != null && hiHz < curMin) {
            writeNode(GPU_MIN_NODE, loHz.toString()) && writeNode(GPU_MAX_NODE, hiHz.toString())
        } else {
            val wMax = writeNode(GPU_MAX_NODE, hiHz.toString())
            val wMin = writeNode(GPU_MIN_NODE, loHz.toString())
            if (curMin == null) writeNode(GPU_MAX_NODE, hiHz.toString())
            wMax && wMin
        }
        getPrefs(context).edit()
            .putInt(KEY_GPU_MIN, loMHz)
            .putInt(KEY_GPU_MAX, hiMHz)
            .putBoolean(KEY_HAS_SAVED_CONFIG, true)
            .putString(KEY_ACTIVE_PRESET, "")
            .apply()
        return ok
    }

    fun resetAll(context: Context, clusters: List<DynamicCluster>, gpuFreqs: List<Int>): PowerToolsApplyResult {
        var ok = 0
        var total = 1
        setPerformanceMode(context, false)
        ok++
        clusters.forEach { cluster ->
            total++
            val defaultGov = when {
                "walt" in cluster.availableGovernors -> "walt"
                "schedutil" in cluster.availableGovernors -> "schedutil"
                else -> cluster.availableGovernors.firstOrNull()
            }
            if (applyClusterConfig(context, cluster, cluster.defaultMinFreqKHz, cluster.defaultMaxFreqKHz, defaultGov)) {
                ok++
            }
        }
        if (gpuFreqs.isNotEmpty()) {
            total++
            if (applyGpuConfig(context, gpuFreqs.first(), gpuFreqs.last())) {
                ok++
            }
        }
        getPrefs(context).edit()
            .putString(KEY_ACTIVE_PRESET, "")
            .putBoolean(KEY_HAS_SAVED_CONFIG, false)
            .apply()
        return PowerToolsApplyResult(ok, total)
    }

    fun getSavedPresets(context: Context): List<PowerToolsPreset> {
        val raw = getPrefs(context).getString(KEY_SAVED_PRESETS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = obj.optString("name").trim()
                val cfgObj = obj.optJSONObject("config") ?: return@mapNotNull null
                if (name.isEmpty()) return@mapNotNull null
                PowerToolsPreset(name = name, config = parseConfigJson(cfgObj))
            }
        }.getOrDefault(emptyList())
    }

    fun savePreset(context: Context, name: String, config: PowerToolsConfig) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val list = getSavedPresets(context).filterNot { it.name.equals(trimmed, ignoreCase = true) }.toMutableList()
        list.add(PowerToolsPreset(trimmed, config))
        persistPresets(context, list)
        getPrefs(context).edit().putString(KEY_ACTIVE_PRESET, trimmed).apply()
    }

    fun deletePreset(context: Context, name: String) {
        val list = getSavedPresets(context).filterNot { it.name.equals(name, ignoreCase = true) }
        persistPresets(context, list)
        if (getActivePresetName(context).equals(name, ignoreCase = true)) {
            getPrefs(context).edit().putString(KEY_ACTIVE_PRESET, "").apply()
        }
    }

    fun applyConfig(
        context: Context,
        config: PowerToolsConfig,
        clusters: List<DynamicCluster>,
        gpuFreqs: List<Int>,
        presetName: String = "",
    ): PowerToolsApplyResult {
        var ok = 0
        var total = 1
        applyPerformanceModeSys(config.performanceMode)
        ok++

        val editor = getPrefs(context).edit()
            .putBoolean(KEY_PERF_MODE, config.performanceMode)
            .putString(KEY_ACTIVE_PRESET, presetName)
            .putBoolean(KEY_HAS_SAVED_CONFIG, true)

        clusters.forEach { cluster ->
            val preset = config.cpuClusters[cluster.id] ?: return@forEach
            total++
            val minF = preset.minFreqKHz.coerceIn(cluster.availableFreqsKHz.first(), cluster.availableFreqsKHz.last())
            val maxF = preset.maxFreqKHz.coerceIn(cluster.availableFreqsKHz.first(), cluster.availableFreqsKHz.last())
            val gov = preset.governor?.takeIf { it in cluster.availableGovernors }
            if (applyClusterConfig(context, cluster, minF, maxF, gov)) ok++
        }

        if (config.gpu != null && gpuFreqs.isNotEmpty()) {
            total++
            val minG = config.gpu.minFreqMHz.coerceIn(gpuFreqs.first(), gpuFreqs.last())
            val maxG = config.gpu.maxFreqMHz.coerceIn(gpuFreqs.first(), gpuFreqs.last())
            if (applyGpuConfig(context, minG, maxG)) ok++
        }

        editor.apply()
        return PowerToolsApplyResult(ok, total)
    }

    fun exportConfigJson(config: PowerToolsConfig): String = configToJson(config).toString(2)

    fun importConfigJson(rawJson: String): PowerToolsConfig? = runCatching {
        val obj = JSONObject(rawJson)
        val cfgObj = if (obj.has("config")) obj.getJSONObject("config") else obj
        parseConfigJson(cfgObj)
    }.getOrNull()

    @JvmStatic
    fun applyOnBoot(context: Context) {
        val prefs = getPrefs(context)
        if (!prefs.getBoolean(KEY_APPLY_ON_BOOT, false)) return
        if (!prefs.getBoolean(KEY_HAS_SAVED_CONFIG, false)) return
        if (prefs.getBoolean(KEY_BOOT_IN_PROGRESS, false)) {
            Log.w(TAG, "Previous boot apply did not finish cleanly, disabling apply-on-boot guard")
            prefs.edit()
                .putBoolean(KEY_BOOT_IN_PROGRESS, false)
                .putBoolean(KEY_APPLY_ON_BOOT, false)
                .apply()
            return
        }
        prefs.edit().putBoolean(KEY_BOOT_IN_PROGRESS, true).commit()
        try {
            val clusters = discoverClusters()
            val gpuFreqs = discoverGpuFreqsMHz()
            val perfMode = prefs.getBoolean(KEY_PERF_MODE, false)
            applyPerformanceModeSys(perfMode)

            clusters.forEach { cluster ->
                val minF = prefs.getInt("cpu_${cluster.id}_min", -1)
                val maxF = prefs.getInt("cpu_${cluster.id}_max", -1)
                val gov = prefs.getString("cpu_${cluster.id}_gov", null)
                if (minF > 0 && maxF > 0) {
                    applyClusterConfig(context, cluster, minF, maxF, gov)
                }
            }

            if (gpuFreqs.isNotEmpty() && prefs.contains(KEY_GPU_MIN) && prefs.contains(KEY_GPU_MAX)) {
                val gMin = prefs.getInt(KEY_GPU_MIN, gpuFreqs.first())
                val gMax = prefs.getInt(KEY_GPU_MAX, gpuFreqs.last())
                applyGpuConfig(context, gMin, gMax)
            }
        } finally {
            prefs.edit().putBoolean(KEY_BOOT_IN_PROGRESS, false).commit()
        }
    }

    private fun saveClusterPref(context: Context, clusterId: String, preset: CpuClusterPreset) {
        val editor = getPrefs(context).edit()
            .putInt("cpu_${clusterId}_min", preset.minFreqKHz)
            .putInt("cpu_${clusterId}_max", preset.maxFreqKHz)
            .putBoolean(KEY_HAS_SAVED_CONFIG, true)
            .putString(KEY_ACTIVE_PRESET, "")
        if (!preset.governor.isNullOrBlank()) {
            editor.putString("cpu_${clusterId}_gov", preset.governor)
        }
        editor.apply()
    }

    private fun persistPresets(context: Context, presets: List<PowerToolsPreset>) {
        val arr = JSONArray()
        presets.forEach { p ->
            arr.put(JSONObject().apply {
                put("name", p.name)
                put("config", configToJson(p.config))
            })
        }
        getPrefs(context).edit().putString(KEY_SAVED_PRESETS, arr.toString()).apply()
    }

    private fun configToJson(config: PowerToolsConfig): JSONObject {
        val obj = JSONObject()
        obj.put("performanceMode", config.performanceMode)
        val cpuObj = JSONObject()
        config.cpuClusters.forEach { (id, preset) ->
            cpuObj.put(id, JSONObject().apply {
                put("minFreqKHz", preset.minFreqKHz)
                put("maxFreqKHz", preset.maxFreqKHz)
                if (!preset.governor.isNullOrBlank()) put("governor", preset.governor)
            })
        }
        obj.put("cpuClusters", cpuObj)
        config.gpu?.let { gpu ->
            obj.put("gpu", JSONObject().apply {
                put("minFreqMHz", gpu.minFreqMHz)
                put("maxFreqMHz", gpu.maxFreqMHz)
            })
        }
        return obj
    }

    private fun parseConfigJson(obj: JSONObject): PowerToolsConfig {
        val perf = obj.optBoolean("performanceMode", false)
        val cpuMap = mutableMapOf<String, CpuClusterPreset>()
        obj.optJSONObject("cpuClusters")?.let { cpuObj ->
            val keys = cpuObj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val cObj = cpuObj.optJSONObject(id) ?: continue
                val minF = cObj.optInt("minFreqKHz", -1)
                val maxF = cObj.optInt("maxFreqKHz", -1)
                if (minF > 0 && maxF > 0) {
                    cpuMap[id] = CpuClusterPreset(
                        minFreqKHz = minF,
                        maxFreqKHz = maxF,
                        governor = cObj.optString("governor").takeIf { it.isNotBlank() },
                    )
                }
            }
        }
        val gpu = obj.optJSONObject("gpu")?.let { gObj ->
            val minM = gObj.optInt("minFreqMHz", -1)
            val maxM = gObj.optInt("maxFreqMHz", -1)
            if (minM > 0 && maxM > 0) GpuPreset(minM, maxM) else null
        }
        return PowerToolsConfig(performanceMode = perf, cpuClusters = cpuMap, gpu = gpu)
    }

    private fun readFileText(path: String): String = runCatching {
        val f = File(path)
        if (f.exists() && f.canRead()) f.readText().trim() else ""
    }.getOrDefault("")

    fun writeNode(path: String, value: String): Boolean = runCatching {
        val f = File(path)
        if (!f.exists() || !f.canWrite()) return false
        f.writeText(value)
        true
    }.onFailure {
        Log.w(TAG, "Failed to write '$value' to $path", it)
    }.getOrDefault(false)
}
