/*
 * SPDX-FileCopyrightText: 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.powertools

data class DynamicCluster(
    val id: String,
    val name: String,
    val policyPath: String,
    val availableFreqsKHz: List<Int>,
    val availableGovernors: List<String>,
    val defaultMinFreqKHz: Int,
    val defaultMaxFreqKHz: Int,
    val defaultGovernor: String,
) {
    val minNode: String get() = "$policyPath/scaling_min_freq"
    val maxNode: String get() = "$policyPath/scaling_max_freq"
    val govNode: String get() = "$policyPath/scaling_governor"
}

data class CpuClusterPreset(
    val minFreqKHz: Int,
    val maxFreqKHz: Int,
    val governor: String? = null,
)

data class GpuPreset(
    val minFreqMHz: Int,
    val maxFreqMHz: Int,
)

data class PowerToolsConfig(
    val performanceMode: Boolean = false,
    val cpuClusters: Map<String, CpuClusterPreset> = emptyMap(),
    val gpu: GpuPreset? = null,
)

data class PowerToolsPreset(
    val name: String,
    val config: PowerToolsConfig,
)

data class PowerToolsApplyResult(
    val successCount: Int,
    val totalCount: Int,
) {
    val hasPartialFailure: Boolean
        get() = totalCount > 0 && successCount < totalCount
}
