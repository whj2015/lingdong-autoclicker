package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ClickMode
import com.example.data.model.ClickPreset
import com.example.data.model.DiagnosticEvent
import com.example.data.model.DiagnosticSeverity
import com.example.ui.auth.GoogleSignInActionButton
import com.example.ui.auth.isFirebaseAuthAvailable
import com.example.ui.viewmodel.UiState
import java.util.Locale
import java.util.UUID

private enum class PresetFilter(val label: String) {
    ALL("全部"),
    FAVORITE("收藏"),
    SINGLE("单点"),
    MULTI("多点")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PresetsScreen(
    presetsState: UiState<List<ClickPreset>>,
    activeConfig: ClickPreset,
    isSignedIn: Boolean,
    userEmail: String,
    onApplyPreset: (ClickPreset) -> Unit,
    onToggleFavorite: (ClickPreset) -> Unit,
    onDuplicatePreset: (ClickPreset) -> Unit,
    onDeletePreset: (ClickPreset) -> Unit,
    onSaveCurrentAsNew: (String, String, String?) -> Unit,
    onExportAllJson: () -> String,
    onExportSingleJson: (ClickPreset) -> String,
    onImportJson: (String) -> Unit,
    onRecordDiagnostic: (DiagnosticEvent) -> Unit,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onSyncLocalToCloud: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cloudBackupSupported = remember(context) { isFirebaseAuthAvailable(context) }
    var selectedFilter by remember { mutableStateOf(PresetFilter.ALL) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    var exportPreviewJson by remember { mutableStateOf<String?>(null) }

    // Zero-permission SAF JSON File Export
    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val payload = pendingExportJson
        pendingExportJson = null
        if (uri != null && payload != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(payload.toByteArray(Charsets.UTF_8))
                }
                onRecordDiagnostic(
                    DiagnosticEvent(
                        id = UUID.randomUUID().toString(),
                        code = "SYS_EXPORT_FILE",
                        severity = DiagnosticSeverity.INFO,
                        category = "导出配置",
                        title = "已导出 JSON 配置文件",
                        detail = "成功写入本地文档，可发送至其他设备导入。",
                        suggestion = "在目标设备点击「导入配置」选择该文件即可同步。"
                    )
                )
            } catch (e: Exception) {
                onRecordDiagnostic(
                    DiagnosticEvent(
                        id = UUID.randomUUID().toString(),
                        code = "ERR_EXPORT_IO",
                        severity = DiagnosticSeverity.ERROR,
                        category = "导出配置",
                        title = "写入导出文件失败",
                        detail = e.localizedMessage ?: e.toString(),
                        suggestion = "请改用「复制/分享 JSON 文本」方式传输配置。"
                    )
                )
            }
        }
    }

    // Zero-permission SAF JSON File Import
    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val content = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                onImportJson(content)
            } catch (e: Exception) {
                onRecordDiagnostic(
                    DiagnosticEvent(
                        id = UUID.randomUUID().toString(),
                        code = "ERR_IMPORT_IO",
                        severity = DiagnosticSeverity.ERROR,
                        category = "导入配置",
                        title = "读取配置文件失败",
                        detail = e.localizedMessage ?: e.toString(),
                        suggestion = "请确认所选文件可读，或直接粘贴 JSON 文本导入。"
                    )
                )
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Cloud Sync & Import/Export Header Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isSignedIn) stringResource(R.string.presets_title) else "本地配置方案",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isSignedIn) {
                                    "已开启云端同步 · ${userEmail.ifBlank { "Google 个人空间" }}"
                                } else {
                                    "免登录本地模式 · 登录账号即可云端备份个人方案"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (!isSignedIn && cloudBackupSupported) {
                        GoogleSignInActionButton(
                            label = "登录 Google 账号备份方案（可选）",
                            onAuthSuccess = onAuthSuccess,
                            onAuthError = onAuthError,
                            testTag = "presets_google_sign_in_button"
                        )
                    } else if (isSignedIn) {
                        OutlinedButton(
                            onClick = onSyncLocalToCloud,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .testTag("presets_sync_local_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("将本地自定义方案备份到云端")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showImportDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("presets_import_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.presets_import))
                        }
                        OutlinedButton(
                            onClick = {
                                exportPreviewJson = onExportAllJson()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("presets_export_all_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.presets_export_all))
                        }
                    }
                }
            }

            // Filter Chips
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PresetFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.label) },
                        modifier = Modifier.testTag("preset_filter_${filter.name.lowercase()}")
                    )
                }
            }

            // Presets Content State
            when (presetsState) {
                UiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator()
                            Text("正在同步云端配置方案…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                is UiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "同步异常：${presetsState.message}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
                is UiState.Success -> {
                    val filtered = presetsState.data.filter { preset ->
                        when (selectedFilter) {
                            PresetFilter.ALL -> true
                            PresetFilter.FAVORITE -> preset.favorite
                            PresetFilter.SINGLE -> preset.clickModeEnum == ClickMode.SINGLE
                            PresetFilter.MULTI -> preset.clickModeEnum == ClickMode.MULTI
                        }
                    }

                    if (filtered.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.presets_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.presets_empty_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = 84.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(filtered, key = { it.id.ifBlank { it.name } }) { preset ->
                                val isActive = activeConfig.id.isNotBlank() && activeConfig.id == preset.id
                                PresetCard(
                                    preset = preset,
                                    isActive = isActive,
                                    onApply = { onApplyPreset(preset) },
                                    onToggleFavorite = { onToggleFavorite(preset) },
                                    onDuplicate = { onDuplicatePreset(preset) },
                                    onExport = { exportPreviewJson = onExportSingleJson(preset) },
                                    onDelete = { onDeletePreset(preset) }
                                )
                            }
                        }
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { showCreateDialog = true },
            icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
            text = { Text(stringResource(R.string.presets_new)) },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("presets_create_fab")
        )
    }

    if (showCreateDialog) {
        SavePresetDialog(
            initialName = "自定义方案 ${(presetsState as? UiState.Success)?.data?.size?.plus(1) ?: 1}",
            initialDescription = if (isSignedIn) "基于当前工坊参数创建的云端方案" else "基于当前工坊参数创建的本地方案",
            existingPresetId = null,
            isSignedIn = isSignedIn,
            onDismiss = { showCreateDialog = false },
            onSave = { name, desc, _ ->
                showCreateDialog = false
                onSaveCurrentAsNew(name, desc, null)
            }
        )
    }

    if (showImportDialog) {
        ImportPresetDialog(
            onDismiss = { showImportDialog = false },
            onPickFile = {
                showImportDialog = false
                openDocLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            onImportRawText = { text ->
                showImportDialog = false
                onImportJson(text)
            }
        )
    }

    if (exportPreviewJson != null) {
        val jsonText = exportPreviewJson.orEmpty()
        AlertDialog(
            onDismissRequest = { exportPreviewJson = null },
            title = { Text("导出配置 JSON（多设备共享）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "可保存为 .json 文件、复制到剪贴板，或直接分享给其他设备导入。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = jsonText,
                        onValueChange = {},
                        readOnly = true,
                        maxLines = 8,
                        textStyle = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            copyToClipboard(context, "灵动连点配置", jsonText)
                            exportPreviewJson = null
                        }
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("复制")
                    }
                    TextButton(
                        onClick = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "灵动连点配置方案 JSON")
                                putExtra(Intent.EXTRA_TEXT, jsonText)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "分享配置方案"))
                            exportPreviewJson = null
                        }
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("分享")
                    }
                    Button(
                        onClick = {
                            pendingExportJson = jsonText
                            exportPreviewJson = null
                            createDocLauncher.launch("lingdong_clicker_presets.json")
                        }
                    ) {
                        Text("存为文件")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { exportPreviewJson = null }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetCard(
    preset: ClickPreset,
    isActive: Boolean,
    onApply: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("preset_card_${preset.id}"),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        ),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isActive) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = stringResource(R.string.presets_active),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (preset.description.isNotBlank()) {
                        Text(
                            text = preset.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (preset.favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = "收藏方案",
                        tint = if (preset.favorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Telemetry Parameter Badges
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PresetMetaChip(preset.clickModeEnum.displayName)
                PresetMetaChip("${preset.intervalMs}ms · ${String.format(Locale.US, "%.1f", preset.targetCps)} CPS")
                PresetMetaChip("${preset.points.size} 个点位")
                if (preset.antiDetectEnabled) {
                    PresetMetaChip("防检测 ±${preset.randomOffsetPx}px")
                }
                PresetMetaChip(preset.stopModeEnum.displayName)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onApply,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.height(44.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isActive) stringResource(R.string.presets_active) else stringResource(R.string.presets_apply))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    IconButton(onClick = onExport, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = "导出单个方案", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDuplicate, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "复制方案", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除方案", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetMetaChip(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ImportPresetDialog(
    onDismiss: () -> Unit,
    onPickFile: () -> Unit,
    onImportRawText: (String) -> Unit
) {
    var rawJson by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入配置方案") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onPickFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.FileDownload, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("从设备选择 .json 文件")
                }
                Text(
                    text = "或直接粘贴 JSON 配置文本：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = { rawJson = it },
                    placeholder = { Text("{\"presets\": [...]}") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_json_text_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onImportRawText(rawJson) },
                enabled = rawJson.isNotBlank(),
                modifier = Modifier.testTag("import_json_confirm_button")
            ) {
                Text("解析并导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}
