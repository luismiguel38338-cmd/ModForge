package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ModPatchEntity
import com.example.data.ModProjectEntity
import com.example.data.PatchType
import com.example.engine.ApkAnalysisResult
import com.example.engine.ApkEntryItem
import com.example.engine.ModdabilityStatus
import com.example.ui.components.ActiveProjectBanner
import com.example.ui.components.UnmoddableRedAlertCard

@Composable
fun WorkbenchScreen(
    project: ModProjectEntity?,
    analysis: ApkAnalysisResult?,
    patches: List<ModPatchEntity>,
    onGoToProjects: () -> Unit,
    onInspectEntry: (ApkEntryItem) -> Unit,
    onAddManifestOverride: (newLabel: String, newPackage: String, newVersion: String) -> Unit,
    onAddAssetUri: (targetPath: String, title: String, uri: Uri) -> Unit,
    onTogglePatch: (Long, Boolean) -> Unit,
    onDeletePatch: (ModPatchEntity) -> Unit,
    onExportRecipeUri: (Uri) -> Unit,
    onImportRecipeUri: (Uri) -> Unit,
    onGoToBuild: () -> Unit,
    modifier: Modifier = Modifier
) {
    var pickerMode by remember { mutableStateOf<String?>(null) } // "text", "image", "binary"
    var showAddAssetDialog by remember { mutableStateOf(false) }
    var showManifestDialog by remember { mutableStateOf(false) }
    var pendingNewAssetPath by remember { mutableStateOf("assets/custom_mod.json") }
    var pendingNewAssetTitle by remember { mutableStateOf("Asset personalizado") }

    val addAssetLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onAddAssetUri(
                pendingNewAssetPath.trim().ifBlank { "assets/custom_mod.bin" },
                pendingNewAssetTitle.trim().ifBlank { "Inyección de asset" },
                uri
            )
        }
    }

    val exportRecipeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) onExportRecipeUri(uri)
    }

    val importRecipeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportRecipeUri(uri)
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ActiveProjectBanner(
                    project = project,
                    patchCount = patches.size,
                    onSelectProjectClick = onGoToProjects
                )
            }

            if (project == null || analysis == null) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Sin proyecto activo", style = MaterialTheme.typography.titleLarge)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Selecciona un APK en Proyectos para desbloquear las plantillas de modding y la cola de parches.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(onClick = onGoToProjects) {
                                Text("Ir a Proyectos")
                            }
                        }
                    }
                }
                return@LazyColumn
            }

            if (!project.isModdable || analysis.moddability.status == ModdabilityStatus.NOT_MODDABLE) {
                item {
                    UnmoddableRedAlertCard(
                        headline = analysis.moddability.headline,
                        reasons = analysis.moddability.reasons
                    )
                }
            }

            item {
                Text("Herramientas Reales de Modding", style = MaterialTheme.typography.titleLarge)
            }

            item {
                ModTemplateTile(
                    icon = Icons.Filled.Badge,
                    title = "Identidad y Manifiesto AXML",
                    subtitle = "Cambia el nombre visible, versión o packageName directamente en el binario AndroidManifest.xml",
                    onClick = { showManifestDialog = true },
                    enabled = project.isModdable,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("template_manifest_button")
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ModTemplateTile(
                        icon = Icons.Filled.Code,
                        title = "Config / JSON",
                        subtitle = "${analysis.entries.count { it.isText }} editables",
                        onClick = { pickerMode = "text" },
                        enabled = project.isModdable,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("template_text_button")
                    )
                    ModTemplateTile(
                        icon = Icons.Filled.Image,
                        title = "Imagen / Icono",
                        subtitle = "${analysis.entries.count { it.isImage }} gráficos",
                        onClick = { pickerMode = "image" },
                        enabled = project.isModdable,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("template_image_button")
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ModTemplateTile(
                        icon = Icons.Filled.Memory,
                        title = "Parche Hex / SO",
                        subtitle = "${analysis.entries.count { it.path.endsWith(".so") || it.path.endsWith(".dex") }} binarios",
                        onClick = { pickerMode = "binary" },
                        enabled = project.isModdable,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("template_hex_button")
                    )
                    ModTemplateTile(
                        icon = Icons.Filled.AddCircleOutline,
                        title = "Inyectar Asset",
                        subtitle = "Añadir archivo nuevo",
                        onClick = { showAddAssetDialog = true },
                        enabled = project.isModdable,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("template_inject_button")
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            exportRecipeLauncher.launch("${project.packageName}.modpatch")
                        },
                        enabled = patches.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Exportar Receta")
                    }
                    OutlinedButton(
                        onClick = { importRecipeLauncher.launch(arrayOf("application/json", "*/*")) },
                        enabled = project.isModdable,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Importar Receta")
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cola de Parches (${patches.count { it.enabled }}/${patches.size} activos)",
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (patches.isNotEmpty() && project.isModdable) {
                        FilledTonalButton(
                            onClick = onGoToBuild,
                            modifier = Modifier.testTag("go_to_build_button")
                        ) {
                            Text("Compilar")
                        }
                    }
                }
            }

            if (patches.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = "Aún no has agregado parches. Usa las herramientas de arriba o abre cualquier archivo desde el Inspector para modificarlo.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(patches, key = { it.id }) { patch ->
                    PatchQueueCard(
                        patch = patch,
                        onToggle = { enabled -> onTogglePatch(patch.id, enabled) },
                        onDelete = { onDeletePatch(patch) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(72.dp)) }
        }
    }

    if (showManifestDialog && project != null) {
        var newLabel by remember(project.id) { mutableStateOf(project.appLabel) }
        var newPkg by remember(project.id) { mutableStateOf(project.packageName) }
        var newVer by remember(project.id) { mutableStateOf("${project.versionName}-MOD") }

        AlertDialog(
            onDismissRequest = { showManifestDialog = false },
            title = { Text("Modificar Identidad (AXML)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newLabel,
                        onValueChange = { newLabel = it },
                        label = { Text("Nombre visible de la app") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPkg,
                        onValueChange = { newPkg = it },
                        label = { Text("Package Name (clonado)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newVer,
                        onValueChange = { newVer = it },
                        label = { Text("Version Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onAddManifestOverride(newLabel, newPkg, newVer)
                    showManifestDialog = false
                }) {
                    Text("Guardar Parche")
                }
            },
            dismissButton = {
                TextButton(onClick = { showManifestDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }

    pickerMode?.let { mode ->
        val entries = when (mode) {
            "text" -> analysis?.entries?.filter { it.isText }.orEmpty()
            "image" -> analysis?.entries?.filter { it.isImage }.orEmpty()
            else -> analysis?.entries?.filter {
                it.path.endsWith(".so") || it.path.endsWith(".dex") || it.path.endsWith(".dat") || it.isBinary
            }.orEmpty()
        }
        val title = when (mode) {
            "text" -> "Elige archivo de texto / JSON"
            "image" -> "Elige imagen a reemplazar"
            else -> "Elige binario para parche Hex"
        }
        AlertDialog(
            onDismissRequest = { pickerMode = null },
            title = { Text(title) },
            text = {
                if (entries.isEmpty()) {
                    Text("No se encontraron entradas compatibles en este APK.")
                } else {
                    LazyColumn(
                        modifier = Modifier.height(300.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(entries.take(60), key = { it.path }) { entry ->
                            Surface(
                                onClick = {
                                    pickerMode = null
                                    onInspectEntry(entry)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${entry.path} • ${formatSize(entry.uncompressedSize)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickerMode = null }) {
                    Text("Cerrar")
                }
            }
        )
    }

    if (showAddAssetDialog) {
        AlertDialog(
            onDismissRequest = { showAddAssetDialog = false },
            title = { Text("Inyectar nuevo asset en APK") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pendingNewAssetTitle,
                        onValueChange = { pendingNewAssetTitle = it },
                        label = { Text("Nombre del parche") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pendingNewAssetPath,
                        onValueChange = { pendingNewAssetPath = it },
                        label = { Text("Ruta destino dentro del APK") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showAddAssetDialog = false
                    addAssetLauncher.launch(arrayOf("*/*"))
                }) {
                    Text("Elegir Archivo")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddAssetDialog = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun ModTemplateTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = if (enabled) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PatchQueueCard(
    patch: ModPatchEntity,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (patch.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outline
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = patch.type.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = patch.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = patch.targetEntryPath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (patch.type == PatchType.HEX_BYTES) {
                    Text(
                        text = "Offset 0x${patch.hexOffset.toString(16).uppercase()} → ${patch.hexReplacement}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Switch(
                checked = patch.enabled,
                onCheckedChange = onToggle
            )
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Eliminar parche",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
