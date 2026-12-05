/*
 * SPDX-FileCopyrightText: 2026 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.lineageos.settings.powertools.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.lineageos.settings.R
import org.lineageos.settings.powertools.CpuClusterPreset
import org.lineageos.settings.powertools.DynamicCluster
import org.lineageos.settings.powertools.GpuPreset
import org.lineageos.settings.powertools.PowerToolsConfig
import org.lineageos.settings.powertools.PowerToolsPreset
import org.lineageos.settings.powertools.PowerToolsUtils
import org.lineageos.settings.ui.ExpressiveScaffold
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PerformanceScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val clusters = remember { PowerToolsUtils.discoverClusters() }
    val gpuFreqs = remember { PowerToolsUtils.discoverGpuFreqsMHz() }

    var perfMode by remember {
        mutableStateOf(
            PowerToolsUtils.isPerformanceModeEnabled(context) ||
                PowerToolsUtils.isManualPerformanceModeActive()
        )
    }
    var applyOnBoot by remember { mutableStateOf(PowerToolsUtils.isApplyOnBootEnabled(context)) }
    var activePresetName by remember { mutableStateOf(PowerToolsUtils.getActivePresetName(context)) }
    var savedPresets by remember { mutableStateOf(PowerToolsUtils.getSavedPresets(context)) }

    val clusterStates = remember {
        mutableStateMapOf<String, CpuClusterPreset>().apply {
            clusters.forEach { put(it.id, PowerToolsUtils.readCurrentClusterState(it)) }
        }
    }
    var gpuState by remember { mutableStateOf(PowerToolsUtils.readCurrentGpuState(gpuFreqs)) }

    var showSaveDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }

    fun buildCurrentConfig(): PowerToolsConfig = PowerToolsConfig(
        performanceMode = perfMode,
        cpuClusters = clusterStates.toMap(),
        gpu = gpuState,
    )

    fun refreshFromHardware() {
        clusters.forEach { clusterStates[it.id] = PowerToolsUtils.readCurrentClusterState(it) }
        gpuState = PowerToolsUtils.readCurrentGpuState(gpuFreqs)
        perfMode = PowerToolsUtils.isPerformanceModeEnabled(context) ||
            PowerToolsUtils.isManualPerformanceModeActive()
        activePresetName = PowerToolsUtils.getActivePresetName(context)
        savedPresets = PowerToolsUtils.getSavedPresets(context)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val json = PowerToolsUtils.exportConfigJson(buildCurrentConfig())
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
                true
            }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    if (ok) R.string.powertools_export_success else R.string.powertools_export_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            val config = raw?.let { PowerToolsUtils.importConfigJson(it) }
            if (config == null) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, R.string.powertools_import_failed, Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            val result = PowerToolsUtils.applyConfig(context, config, clusters, gpuFreqs)
            withContext(Dispatchers.Main) {
                refreshFromHardware()
                Toast.makeText(
                    context,
                    if (result.hasPartialFailure) R.string.powertools_partial_apply else R.string.powertools_import_success,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    ExpressiveScaffold(
        title = stringResource(R.string.powertools_title),
        onBack = onBack,
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Presets & Backup Card
            item(key = "presets_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.powertools_presets_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (activePresetName.isNotBlank()) {
                                        activePresetName
                                    } else {
                                        stringResource(R.string.powertools_custom_config)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        PowerToolsUtils.resetAll(context, clusters, gpuFreqs)
                                        withContext(Dispatchers.Main) {
                                            refreshFromHardware()
                                            Toast.makeText(
                                                context,
                                                R.string.powertools_reset_done,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.powertools_reset_all))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FileDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.powertools_import))
                            }
                            Button(
                                onClick = { exportLauncher.launch("powertools_preset.json") },
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FileUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.powertools_export))
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                presetNameInput = ""
                                showSaveDialog = true
                            },
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Save,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.powertools_save_preset))
                        }

                        if (savedPresets.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                savedPresets.forEach { preset ->
                                    val selected = activePresetName.equals(preset.name, ignoreCase = true)
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            scope.launch(Dispatchers.IO) {
                                                PowerToolsUtils.applyConfig(
                                                    context,
                                                    preset.config,
                                                    clusters,
                                                    gpuFreqs,
                                                    preset.name
                                                )
                                                withContext(Dispatchers.Main) {
                                                    refreshFromHardware()
                                                }
                                            }
                                        },
                                        label = { Text(preset.name) },
                                        trailingIcon = {
                                            IconButton(
                                                onClick = {
                                                    PowerToolsUtils.deletePreset(context, preset.name)
                                                    savedPresets = PowerToolsUtils.getSavedPresets(context)
                                                    if (selected) activePresetName = ""
                                                },
                                                modifier = Modifier.size(18.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = stringResource(R.string.powertools_delete_preset),
                                                    modifier = Modifier.size(14.dp),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = stringResource(R.string.powertools_apply_on_boot),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = stringResource(R.string.powertools_apply_on_boot_summary),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = applyOnBoot,
                                onCheckedChange = { checked ->
                                    applyOnBoot = checked
                                    PowerToolsUtils.setApplyOnBoot(context, checked)
                                },
                            )
                        }
                    }
                }
            }

            // Performance Mode Card
            item(key = "perf_mode_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.powertools_perf_mode_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PerfModePill(
                                label = stringResource(R.string.powertools_mode_default),
                                selected = !perfMode,
                                onClick = {
                                    perfMode = false
                                    activePresetName = ""
                                    scope.launch(Dispatchers.IO) {
                                        PowerToolsUtils.setPerformanceMode(context, false)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            PerfModePill(
                                label = stringResource(R.string.powertools_mode_performance),
                                selected = perfMode,
                                onClick = {
                                    perfMode = true
                                    activePresetName = ""
                                    scope.launch(Dispatchers.IO) {
                                        PowerToolsUtils.setPerformanceMode(context, true)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (perfMode) {
                            Text(
                                text = stringResource(R.string.thermal_perf_mode_override_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // CPU Cluster Section Header
            if (clusters.isNotEmpty()) {
                item(key = "cpu_section_header") {
                    Text(
                        text = stringResource(R.string.powertools_cpu_section),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }

                items(items = clusters, key = { it.id }) { cluster ->
                    val current = clusterStates[cluster.id] ?: CpuClusterPreset(
                        cluster.defaultMinFreqKHz,
                        cluster.defaultMaxFreqKHz,
                        cluster.defaultGovernor
                    )
                    CpuClusterCard(
                        cluster = cluster,
                        state = current,
                        onApply = { minF, maxF, gov ->
                            clusterStates[cluster.id] = CpuClusterPreset(minF, maxF, gov)
                            activePresetName = ""
                            scope.launch(Dispatchers.IO) {
                                PowerToolsUtils.applyClusterConfig(context, cluster, minF, maxF, gov)
                            }
                        },
                    )
                }
            }

            // GPU Control Section
            if (gpuFreqs.isNotEmpty() && gpuState != null) {
                item(key = "gpu_section_header") {
                    Text(
                        text = stringResource(R.string.powertools_gpu_section),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }

                item(key = "gpu_card") {
                    val currentGpu = gpuState!!
                    GpuControlCard(
                        availableFreqsMHz = gpuFreqs,
                        state = currentGpu,
                        onApply = { minM, maxM ->
                            gpuState = GpuPreset(minM, maxM)
                            activePresetName = ""
                            scope.launch(Dispatchers.IO) {
                                PowerToolsUtils.applyGpuConfig(context, minM, maxM)
                            }
                        },
                    )
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text(stringResource(R.string.powertools_save_preset)) },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.powertools_preset_name_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    enabled = presetNameInput.isNotBlank(),
                    onClick = {
                        val name = presetNameInput.trim()
                        PowerToolsUtils.savePreset(context, name, buildCurrentConfig())
                        savedPresets = PowerToolsUtils.getSavedPresets(context)
                        activePresetName = name
                        showSaveDialog = false
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun PerfModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        selected = selected,
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = modifier.height(46.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CpuClusterCard(
    cluster: DynamicCluster,
    state: CpuClusterPreset,
    onApply: (minFreqKHz: Int, maxFreqKHz: Int, governor: String?) -> Unit,
) {
    val freqs = cluster.availableFreqsKHz
    val minIdxInitial = freqs.indexOfFirst { it >= state.minFreqKHz }.let { if (it < 0) 0 else it }
    val maxIdxInitial = freqs.indexOfFirst { it >= state.maxFreqKHz }.let { if (it < 0) freqs.lastIndex else it }

    var minIdx by remember(state.minFreqKHz, freqs) { mutableIntStateOf(minIdxInitial) }
    var maxIdx by remember(state.maxFreqKHz, freqs) { mutableIntStateOf(maxIdxInitial) }
    var govMenuExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = cluster.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            // Min Frequency Slider
            FreqStepSlider(
                label = stringResource(R.string.powertools_min_freq),
                valueLabel = formatKHz(freqs.getOrElse(minIdx) { state.minFreqKHz }),
                selectedIndex = minIdx,
                maxIndex = freqs.lastIndex,
                onIndexChanging = { newIdx ->
                    minIdx = newIdx
                    if (newIdx > maxIdx) maxIdx = newIdx
                },
                onIndexCommitted = {
                    val lo = freqs[minIdx]
                    val hi = freqs[maxIdx]
                    onApply(lo, hi, state.governor)
                },
            )

            // Max Frequency Slider
            FreqStepSlider(
                label = stringResource(R.string.powertools_max_freq),
                valueLabel = formatKHz(freqs.getOrElse(maxIdx) { state.maxFreqKHz }),
                selectedIndex = maxIdx,
                maxIndex = freqs.lastIndex,
                onIndexChanging = { newIdx ->
                    maxIdx = newIdx
                    if (newIdx < minIdx) minIdx = newIdx
                },
                onIndexCommitted = {
                    val lo = freqs[minIdx]
                    val hi = freqs[maxIdx]
                    onApply(lo, hi, state.governor)
                },
            )

            if (cluster.availableGovernors.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.powertools_governor),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box {
                        OutlinedButton(
                            onClick = { govMenuExpanded = true },
                            shape = CircleShape,
                        ) {
                            Text(state.governor ?: cluster.defaultGovernor)
                        }
                        DropdownMenu(
                            expanded = govMenuExpanded,
                            onDismissRequest = { govMenuExpanded = false },
                        ) {
                            cluster.availableGovernors.forEach { gov ->
                                DropdownMenuItem(
                                    text = { Text(gov) },
                                    onClick = {
                                        govMenuExpanded = false
                                        onApply(freqs[minIdx], freqs[maxIdx], gov)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GpuControlCard(
    availableFreqsMHz: List<Int>,
    state: GpuPreset,
    onApply: (minFreqMHz: Int, maxFreqMHz: Int) -> Unit,
) {
    val minIdxInitial = availableFreqsMHz.indexOfFirst { it >= state.minFreqMHz }.let { if (it < 0) 0 else it }
    val maxIdxInitial = availableFreqsMHz.indexOfFirst { it >= state.maxFreqMHz }.let {
        if (it < 0) availableFreqsMHz.lastIndex else it
    }

    var minIdx by remember(state.minFreqMHz, availableFreqsMHz) { mutableIntStateOf(minIdxInitial) }
    var maxIdx by remember(state.maxFreqMHz, availableFreqsMHz) { mutableIntStateOf(maxIdxInitial) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.powertools_gpu_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            FreqStepSlider(
                label = stringResource(R.string.powertools_min_freq),
                valueLabel = "${availableFreqsMHz.getOrElse(minIdx) { state.minFreqMHz }} MHz",
                selectedIndex = minIdx,
                maxIndex = availableFreqsMHz.lastIndex,
                onIndexChanging = { newIdx ->
                    minIdx = newIdx
                    if (newIdx > maxIdx) maxIdx = newIdx
                },
                onIndexCommitted = {
                    onApply(availableFreqsMHz[minIdx], availableFreqsMHz[maxIdx])
                },
            )

            FreqStepSlider(
                label = stringResource(R.string.powertools_max_freq),
                valueLabel = "${availableFreqsMHz.getOrElse(maxIdx) { state.maxFreqMHz }} MHz",
                selectedIndex = maxIdx,
                maxIndex = availableFreqsMHz.lastIndex,
                onIndexChanging = { newIdx ->
                    maxIdx = newIdx
                    if (newIdx < minIdx) minIdx = newIdx
                },
                onIndexCommitted = {
                    onApply(availableFreqsMHz[minIdx], availableFreqsMHz[maxIdx])
                },
            )
        }
    }
}

@Composable
private fun FreqStepSlider(
    label: String,
    valueLabel: String,
    selectedIndex: Int,
    maxIndex: Int,
    onIndexChanging: (Int) -> Unit,
    onIndexCommitted: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (maxIndex > 0) {
            Slider(
                value = selectedIndex.toFloat(),
                onValueChange = { onIndexChanging(it.roundToInt().coerceIn(0, maxIndex)) },
                onValueChangeFinished = onIndexCommitted,
                valueRange = 0f..maxIndex.toFloat(),
                steps = (maxIndex - 1).coerceAtLeast(0),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun formatKHz(freqKHz: Int): String = if (freqKHz >= 1_000_000) {
    String.format(Locale.US, "%.2f GHz", freqKHz / 1_000_000.0)
} else {
    "${freqKHz / 1_000} MHz"
}
