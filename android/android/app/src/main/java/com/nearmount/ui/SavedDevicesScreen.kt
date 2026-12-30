package com.nearmount.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text as PlainText
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nearmount.NativeCore
import com.nearmount.R
import com.nearmount.language.AppLanguage
import com.nearmount.language.Keys
import com.nearmount.ui.LocalizedText as Text
import java.io.File

private data class TrustedClient(
    val id: String,
    val name: String?,
)

/** Reads trusted desktop identities and display names stored by the server core. */
private fun loadTrustedClients(sharedRoot: String): List<TrustedClient> =
    runCatching {
        val file = File(File(sharedRoot, ".nearmount"), "trusted-clients")
        if (!file.isFile) return@runCatching emptyList()
        file.readLines()
            .mapNotNull { line ->
                val parts = line.split('\t', limit = 2)
                val id = parts[0].trim()
                if (id.isEmpty()) {
                    null
                } else {
                    TrustedClient(
                        id = id,
                        name = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() },
                    )
                }
            }
            .distinctBy { it.id }
    }.getOrDefault(emptyList())

/**
 * Saved trusted devices: a single grouped tonal surface with standard list
 * items, overflow forget action and long-press multi-selection.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SavedDevicesScreen(
    nativeCore: NativeCore,
    sharedRoot: String,
    onBack: () -> Unit,
) {
    var clients by remember(sharedRoot) { mutableStateOf(loadTrustedClients(sharedRoot)) }
    var selectionMode by remember(sharedRoot) { mutableStateOf(false) }
    var selectedIds by remember(sharedRoot) { mutableStateOf(emptySet<String>()) }

    fun exitSelection() {
        selectionMode = false
        selectedIds = emptySet()
    }

    fun toggleSelection(id: String) {
        val next = if (id in selectedIds) selectedIds - id else selectedIds + id
        selectedIds = next
        if (next.isEmpty()) selectionMode = false
    }

    fun forgetSelected() {
        selectedIds.forEach { id ->
            runCatching { nativeCore.forgetTrustedClient(sharedRoot, id) }
        }
        clients = loadTrustedClients(sharedRoot)
        exitSelection()
    }

    BackHandler {
        if (selectionMode) exitSelection() else onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (selectionMode) {
                            AppLanguage.tr(Keys.K133_CIHAZ_SECILDI, selectedIds.size)
                        } else {
                            AppLanguage.tr(Keys.K126_KAYITLI_CIHAZLAR)
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { if (selectionMode) exitSelection() else onBack() }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = AppLanguage.tr(Keys.K004_GERI),
                        )
                    }
                },
                actions = {
                    if (selectionMode) {
                        IconButton(onClick = {
                            val allIds = clients.map { it.id }.toSet()
                            if (selectedIds.containsAll(allIds)) {
                                exitSelection()
                            } else {
                                selectedIds = allIds
                            }
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_checklist),
                                contentDescription = AppLanguage.tr(Keys.K134_TOPLU_SEC),
                                tint = if (selectedIds.size == clients.size) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        IconButton(
                            onClick = { forgetSelected() },
                            enabled = selectedIds.isNotEmpty(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete),
                                contentDescription = AppLanguage.tr(Keys.K132_SECILENLERI_SIL),
                                tint = if (selectedIds.isNotEmpty()) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        if (clients.isEmpty()) {
            SavedDevicesEmptyState(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "intro") {
                    Text(
                        AppLanguage.tr(Keys.K128_GUVENILEN_CIHAZLAR_BURADA_LISTELENIR),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                    )
                }
                item(key = "list") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column {
                            clients.forEachIndexed { index, client ->
                                if (index > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
                                }
                                TrustedDeviceRow(
                                    client = client,
                                    selectionMode = selectionMode,
                                    selected = client.id in selectedIds,
                                    onToggleSelection = { toggleSelection(client.id) },
                                    onLongPress = {
                                        if (!selectionMode) {
                                            selectionMode = true
                                            selectedIds = setOf(client.id)
                                        } else {
                                            toggleSelection(client.id)
                                        }
                                    },
                                    onForget = {
                                        runCatching {
                                            nativeCore.forgetTrustedClient(sharedRoot, client.id)
                                        }
                                        clients = loadTrustedClients(sharedRoot)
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
private fun SavedDevicesEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.size(72.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_shield),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        Spacer(Modifier.size(16.dp))
        Text(
            AppLanguage.tr(Keys.K127_KAYITLI_CIHAZ_BULUNMAMAKTADIR),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(8.dp))
        Text(
            AppLanguage.tr(Keys.K128_GUVENILEN_CIHAZLAR_BURADA_LISTELENIR),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrustedDeviceRow(
    client: TrustedClient,
    selectionMode: Boolean,
    selected: Boolean,
    onToggleSelection: () -> Unit,
    onLongPress: () -> Unit,
    onForget: () -> Unit,
) {
    var menuExpanded by remember(client.id) { mutableStateOf(false) }

    ListItem(
        modifier = Modifier.combinedClickable(
            onClick = { if (selectionMode) onToggleSelection() },
            onLongClick = onLongPress,
        ),
        colors = ListItemDefaults.colors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                Color.Transparent
            },
        ),
        leadingContent = {
            if (selectionMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelection() },
                )
            } else {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_devices),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        },
        headlineContent = {
            PlainText(
                client.name ?: AppLanguage.tr(Keys.K129_GUVENILEN_CIHAZ),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            if (!selectionMode) {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_more_vert),
                            contentDescription = AppLanguage.tr(Keys.K131_DIGER_SECENEKLER),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    AppLanguage.tr(Keys.K130_CIHAZI_UNUT),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_delete),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onForget()
                            },
                        )
                    }
                }
            }
        },
    )
}
