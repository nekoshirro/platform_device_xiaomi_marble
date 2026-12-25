/*
 * SPDX-FileCopyrightText: 2026 Bianca Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.refreshrate

import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.settingslib.spa.framework.theme.SettingsShape
import com.android.settingslib.spa.framework.theme.SettingsSpace
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.lineageos.settings.R
import org.lineageos.settings.ui.ExpressiveAppIcon
import org.lineageos.settings.ui.ExpressiveConfirmDialog
import org.lineageos.settings.ui.ExpressiveCorners
import org.lineageos.settings.ui.ExpressiveFooter
import org.lineageos.settings.ui.ExpressiveLoadingBox
import org.lineageos.settings.ui.ExpressiveRow
import org.lineageos.settings.ui.ExpressiveScaffold
import org.lineageos.settings.ui.ExpressiveSearchField
import org.lineageos.settings.ui.ExpressiveSegment
import org.lineageos.settings.ui.ExpressiveStatusChip
import org.lineageos.settings.ui.ExpressiveTheme
import org.lineageos.settings.ui.ExpressiveTone
import org.lineageos.settings.ui.expressiveInset
import org.lineageos.settings.ui.rememberClickSound

private const val SETTING_KEY = "per_app_refresh_rate"

private data class AppRefreshRateItem(
    val packageName: String,
    val label: String,
    val icon: Drawable,
    val rateHz: Int,
)

class PerAppRefreshRateActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val supportedRates = (display?.supportedModes ?: emptyArray())
            .map { it.refreshRate.roundToInt() }
            .filter { it >= 30 }
            .distinct()
            .sorted()
            .ifEmpty { listOf(60, 90, 120) }

        setContent {
            ExpressiveTheme {
                PerAppRefreshRateScreen(
                    context = this,
                    supportedRates = supportedRates,
                    onBack = { finish() },
                )
            }
        }
    }
}

private fun loadRateMap(context: Context): MutableMap<String, Int> {
    val map = mutableMapOf<String, Int>()
    val raw = Settings.System.getStringForUser(
        context.contentResolver, SETTING_KEY, UserHandle.USER_CURRENT
    ) ?: return map
    raw.split(",").forEach { entry ->
        val idx = entry.indexOf('=')
        if (idx > 0 && idx < entry.length - 1) {
            val pkg = entry.substring(0, idx).trim()
            val hz = entry.substring(idx + 1).trim().toIntOrNull()
            if (pkg.isNotEmpty() && hz != null && hz > 0) {
                map[pkg] = hz
            }
        }
    }
    return map
}

private fun saveRateMap(context: Context, map: Map<String, Int>) {
    val encoded = map.entries
        .filter { it.value > 0 }
        .sortedBy { it.key }
        .joinToString(",") { "${it.key}=${it.value}" }
    Settings.System.putStringForUser(
        context.contentResolver, SETTING_KEY, encoded, UserHandle.USER_CURRENT
    )
}

@Composable
private fun PerAppRefreshRateScreen(
    context: Context,
    supportedRates: List<Int>,
    onBack: () -> Unit,
) {
    var allApps by remember { mutableStateOf<List<AppRefreshRateItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedPackage by rememberSaveable { mutableStateOf<String?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            val rates = loadRateMap(context)
            val launcherApps = context.getSystemService(LauncherApps::class.java)
            launcherApps?.getActivityList(null, Process.myUserHandle())
                .orEmpty()
                .distinctBy { it.componentName.packageName }
                .map { info ->
                    val pkg = info.componentName.packageName
                    AppRefreshRateItem(
                        packageName = pkg,
                        label = info.label.toString(),
                        icon = info.getIcon(0),
                        rateHz = rates[pkg] ?: 0,
                    )
                }
                .sortedBy { it.label.lowercase() }
        }
        allApps = loaded
        isLoading = false
    }

    val apps = remember(allApps, query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) allApps
        else allApps.filter {
            it.label.contains(trimmed, ignoreCase = true) ||
                it.packageName.contains(trimmed, ignoreCase = true)
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(query) { listState.scrollToItem(0) }

    fun updateAppRate(packageName: String, rateHz: Int) {
        val map = loadRateMap(context)
        if (rateHz <= 0) map.remove(packageName) else map[packageName] = rateHz
        saveRateMap(context, map)
        allApps = allApps.map { if (it.packageName == packageName) it.copy(rateHz = rateHz) else it }
    }

    fun resetAll() {
        saveRateMap(context, emptyMap())
        allApps = allApps.map { it.copy(rateHz = 0) }
    }

    ExpressiveScaffold(
        title = stringResource(R.string.per_app_rr_title),
        onBack = onBack,
        actions = {
            if (allApps.any { it.rateHz > 0 }) {
                IconButton(onClick = { showResetDialog = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.per_app_rr_reset),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
            contentPadding = PaddingValues(
                top = SettingsSpace.extraSmall4,
                bottom = SettingsSpace.medium1,
            ),
            verticalArrangement = Arrangement.spacedBy(SettingsSpace.extraSmall1),
        ) {
            when {
                isLoading -> item(key = "loading") { ExpressiveLoadingBox() }
                allApps.isEmpty() -> item(key = "empty") {
                    ExpressiveFooter(stringResource(R.string.apps_empty))
                }
                else -> {
                    item(key = "search") {
                        ExpressiveSearchField(
                            query = query,
                            onQueryChange = { query = it },
                            modifier = Modifier
                                .expressiveInset()
                                .padding(bottom = SettingsSpace.extraSmall4),
                        )
                    }
                    if (apps.isEmpty()) {
                        item(key = "no_results") {
                            ExpressiveFooter(stringResource(R.string.apps_empty))
                        }
                    }
                    itemsIndexed(apps, key = { _, app -> app.packageName }) { index, app ->
                        ExpressiveSegment(index = index, count = apps.size) {
                            ExpressiveRow(
                                title = app.label,
                                onClick = { selectedPackage = app.packageName },
                                modifier = Modifier
                                    .animateItem()
                                    .expressiveInset(),
                                leading = { ExpressiveAppIcon(app.icon) },
                                trailing = {
                                    ExpressiveStatusChip(
                                        text = if (app.rateHz <= 0) {
                                            stringResource(R.string.per_app_rr_default)
                                        } else {
                                            stringResource(R.string.per_app_rr_hz, app.rateHz)
                                        },
                                        tone = if (app.rateHz <= 0) {
                                            ExpressiveTone.Neutral
                                        } else {
                                            ExpressiveTone.Positive
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    allApps.firstOrNull { it.packageName == selectedPackage }?.let { app ->
        RefreshRateSheet(
            app = app,
            options = listOf(0) + supportedRates,
            onRateSelected = { updateAppRate(app.packageName, it) },
            onDismiss = { selectedPackage = null },
        )
    }

    if (showResetDialog) {
        ExpressiveConfirmDialog(
            title = stringResource(R.string.per_app_rr_reset),
            message = stringResource(R.string.per_app_rr_reset_message),
            confirmText = stringResource(android.R.string.yes),
            dismissText = stringResource(android.R.string.no),
            destructive = true,
            onConfirm = { resetAll() },
            onDismiss = { showResetDialog = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RefreshRateSheet(
    app: AppRefreshRateItem,
    options: List<Int>,
    onRateSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val clickSound = rememberClickSound()
    val scheme = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = SettingsSpace.small1)
                .padding(bottom = SettingsSpace.medium1),
            verticalArrangement = Arrangement.spacedBy(SettingsSpace.small1),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(SettingsSpace.small1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExpressiveAppIcon(app.icon)
                Column {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.per_app_rr_choose),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(SettingsSpace.extraSmall4),
            ) {
                options.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(SettingsSpace.extraSmall4)) {
                        row.forEach { hz ->
                            val selected = hz == app.rateHz
                            Surface(
                                selected = selected,
                                onClick = {
                                    clickSound()
                                    onRateSelected(hz)
                                    scope.launch { sheetState.hide() }
                                        .invokeOnCompletion { onDismiss() }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics { role = Role.RadioButton },
                                shape = if (selected) {
                                    SettingsShape.CornerExtraLarge1
                                } else {
                                    ExpressiveCorners.single
                                },
                                color = if (selected) scheme.primary else scheme.surfaceBright,
                                contentColor = if (selected) scheme.onPrimary else scheme.onSurface,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = SettingsSpace.extraSmall4,
                                            vertical = SettingsSpace.small1,
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(SettingsSpace.extraSmall4),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Icon(
                                        imageVector = if (hz == 0) {
                                            Icons.Rounded.AutoAwesome
                                        } else {
                                            Icons.Rounded.Speed
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(28.dp),
                                    )
                                    Text(
                                        text = if (hz == 0) {
                                            stringResource(R.string.per_app_rr_default)
                                        } else {
                                            stringResource(R.string.per_app_rr_hz, hz)
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
