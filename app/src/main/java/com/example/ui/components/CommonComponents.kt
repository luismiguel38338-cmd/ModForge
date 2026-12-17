package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.data.ModProjectEntity
import com.example.data.UserPreferences
import com.example.engine.EngineType
import com.example.engine.SigningIdentity
import com.example.ui.EntryPreviewState
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File

@Composable
fun ProjectAvatarIcon(
    iconPath: String?,
    appLabel: String,
    modifier: Modifier = Modifier,
    sizeDp: Int = 48
) {
    val file = iconPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
    Surface(
        modifier = modifier.size(sizeDp.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
    ) {
        if (file != null) {
            AsyncImage(
                model = file,
                contentDescription = "Icono de $appLabel",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.Android,
                    contentDescription = "Icono genérico de $appLabel",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size((sizeDp * 0.56f).dp)
                )
            }
        }
    }
}

@Composable
fun EngineBadgeChip(engineCode: String, modifier: Modifier = Modifier) {
    val engine = runCatching { EngineType.valueOf(engineCode) }.getOrDefault(EngineType.ANDROID_NATIVE)
    val isGameEngine = engine != EngineType.ANDROID_NATIVE
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = if (isGameEngine) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        border = BorderStroke(
            1.dp,
            if (isGameEngine) MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        )
    ) {
        Text(
            text = engine.badgeCode,
            style = MaterialTheme.typography.labelSmall,
            color = if (isGameEngine) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onPrimaryContainer
            },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun ActiveProjectBanner(
    project: ModProjectEntity?,
    patchCount: Int,
    onSelectProjectClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (project != null) {
                ProjectAvatarIcon(iconPath = project.iconPath, appLabel = project.appLabel, sizeDp = 40)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${project.packageName} • $patchCount parches",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                EngineBadgeChip(engineCode = project.engineCode)
            } else {
                Icon(
                    imageVector = Icons.Filled.AutoFixHigh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Selecciona o importa un APK para comenzar",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onSelectProjectClick,
                    modifier = Modifier.testTag("pick_project_banner_button")
                ) {
                    Text("Proyectos")
                }
            }
        }
    }
}

@Composable
fun EntryPreviewDialog(
    state: EntryPreviewState,
    onDismiss: () -> Unit,
    onSaveTextPatch: (entryPath: String, title: String, desc: String, editedText: String) -> Unit,
    onReplaceImagePatch: (entryPath: String, title: String, desc: String, imageUri: Uri) -> Unit,
    onReplaceFilePatch: (entryPath: String, title: String, desc: String, fileUri: Uri) -> Unit,
    onSearchHex: (String) -> Unit,
    onSaveHexPatch: (entryPath: String, title: String, desc: String, offset: Long, origHex: String, newHex: String) -> Unit
) {
    if (state is EntryPreviewState.Hidden) return

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null && state is EntryPreviewState.ImagePreview) {
            onReplaceImagePatch(
                state.entry.path,
                "Reemplazo visual: ${state.entry.name}",
                "Imagen reemplazada con selector seguro",
                uri
            )
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val entry = when (state) {
                is EntryPreviewState.HexPreview -> state.entry
                is EntryPreviewState.TextPreview -> state.entry
                is EntryPreviewState.ImagePreview -> state.entry
                is EntryPreviewState.Loading -> state.entry
                is EntryPreviewState.Error -> state.entry
                EntryPreviewState.Hidden -> null
            }
            if (entry != null) {
                onReplaceFilePatch(
                    entry.path,
                    "Reemplazo binario: ${entry.name}",
                    "Archivo reemplazado vía Storage Access Framework",
                    uri
                )
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                val entryName = when (state) {
                    is EntryPreviewState.Loading -> state.entry.path
                    is EntryPreviewState.ImagePreview -> state.entry.path
                    is EntryPreviewState.TextPreview -> state.entry.path
                    is EntryPreviewState.HexPreview -> state.entry.path
                    is EntryPreviewState.Error -> state.entry.path
                    EntryPreviewState.Hidden -> ""
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entryName.substringAfterLast('/'),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = entryName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_entry_preview_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar vista previa")
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

                when (state) {
                    EntryPreviewState.Hidden -> Unit
                    is EntryPreviewState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    is EntryPreviewState.Error -> {
                        Text(
                            text = state.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    is EntryPreviewState.ImagePreview -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(240.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = state.cachedFile,
                                    contentDescription = "Vista previa de ${state.entry.name}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(12.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Tamaño original: ${state.entry.uncompressedSize} bytes",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = {
                                        photoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("replace_image_picker_button")
                                ) {
                                    Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Elegir Imagen")
                                }
                                OutlinedButton(
                                    onClick = { filePicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Archivo SAF")
                                }
                            }
                        }
                    }

                    is EntryPreviewState.TextPreview -> {
                        var edited by remember(state.entry.path) { mutableStateOf(state.content) }
                        var patchTitle by remember(state.entry.path) {
                            mutableStateOf("Editar ${state.entry.name}")
                        }
                        Column(modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = patchTitle,
                                onValueChange = { patchTitle = it },
                                label = { Text("Nombre del parche") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = edited,
                                onValueChange = { edited = it },
                                label = { Text("Contenido (UTF-8)") },
                                textStyle = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(290.dp)
                                    .testTag("text_patch_editor_input")
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { filePicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Importar Archivo")
                                }
                                Button(
                                    onClick = {
                                        onSaveTextPatch(
                                            state.entry.path,
                                            patchTitle.ifBlank { "Editar ${state.entry.name}" },
                                            "Edición directa de ${state.entry.path}",
                                            edited
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("save_text_patch_button")
                                ) {
                                    Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Guardar Parche")
                                }
                            }
                        }
                    }

                    is EntryPreviewState.HexPreview -> {
                        var query by remember { mutableStateOf("") }
                        var hexOffsetText by remember { mutableStateOf("0") }
                        var newBytesHex by remember { mutableStateOf("") }
                        var showHexPatchForm by remember { mutableStateOf(false) }

                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    placeholder = { Text("Buscar Hex (7F 45) o ASCII") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                FilledTonalButton(
                                    onClick = { onSearchHex(query) },
                                    modifier = Modifier.testTag("hex_search_button")
                                ) {
                                    Icon(Icons.Filled.Search, contentDescription = "Buscar", modifier = Modifier.size(18.dp))
                                }
                            }

                            if (state.searchHits.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    state.searchHits.take(8).forEach { hit ->
                                        Surface(
                                            onClick = {
                                                hexOffsetText = "0x${hit.offset.toString(16).uppercase()}"
                                                showHexPatchForm = true
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = "@0x${hit.offset.toString(16).uppercase()}",
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(210.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                LazyColumn(modifier = Modifier.padding(8.dp)) {
                                    items(state.rows.take(160)) { row ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = String.format("%04X", row.offset),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.width(44.dp)
                                            )
                                            Text(
                                                text = row.hexBytes.joinToString(" "),
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = row.ascii,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.width(70.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            if (showHexPatchForm) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = hexOffsetText,
                                        onValueChange = { hexOffsetText = it },
                                        label = { Text("Offset (dec o 0x)") },
                                        singleLine = true,
                                        modifier = Modifier.weight(0.9f)
                                    )
                                    OutlinedTextField(
                                        value = newBytesHex,
                                        onValueChange = { newBytesHex = it },
                                        label = { Text("Bytes Hex (ej: 39 39)") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1.3f)
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(
                                    onClick = {
                                        val parsedOffset = hexOffsetText.trim().let { raw ->
                                            if (raw.startsWith("0x", ignoreCase = true)) {
                                                raw.drop(2).toLongOrNull(16)
                                            } else {
                                                raw.toLongOrNull()
                                            }
                                        } ?: 0L
                                        val cleanHex = newBytesHex.replace(" ", "").uppercase()
                                        if (cleanHex.length >= 2 && cleanHex.length % 2 == 0) {
                                            onSaveHexPatch(
                                                state.entry.path,
                                                "Hex @0x${parsedOffset.toString(16).uppercase()}",
                                                "Parche binario en ${state.entry.name}",
                                                parsedOffset,
                                                "",
                                                cleanHex
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("apply_hex_patch_button")
                                ) {
                                    Text("Agregar Parche Hex")
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { filePicker.launch(arrayOf("*/*")) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Reemplazar")
                                    }
                                    Button(
                                        onClick = { showHexPatchForm = true },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("open_hex_patch_form_button")
                                    ) {
                                        Icon(Icons.Filled.Memory, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Parchear Bytes")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAndSignerSheet(
    preferences: UserPreferences,
    signingIdentity: SigningIdentity,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSaveSigner: (cn: String, org: String, regenerate: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var cn by remember(preferences.signerCommonName) { mutableStateOf(preferences.signerCommonName) }
    var org by remember(preferences.signerOrganization) { mutableStateOf(preferences.signerOrganization) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Ajustes de Estudio y Firma",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(14.dp))

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (preferences.darkThemeEnabled) Icons.Filled.DarkMode else Icons.Filled.LightMode,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tema Oscuro Obsidian", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Estética de alto contraste para edición técnica",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = preferences.darkThemeEnabled,
                        onCheckedChange = onToggleDarkTheme,
                        modifier = Modifier.testTag("theme_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Key, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Certificado de Firma Local (RSA-2048)", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = cn,
                        onValueChange = { cn = it },
                        label = { Text("Nombre Común (CN)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = org,
                        onValueChange = { org = it },
                        label = { Text("Organización (O)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (signingIdentity.sha256Fingerprint.isNotBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Huella SHA-256:\n${signingIdentity.sha256Fingerprint}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { onSaveSigner(cn, org, true) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Regenerar Clave")
                        }
                        Button(
                            onClick = { onSaveSigner(cn, org, false) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Guardar Datos")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text("Uso Ético y Cumplimiento", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.play_compliance_note) +
                                " Diseñado para personalización de apps propias, traducciones de comunidad y prototipado.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

@Composable
fun RenameProjectDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renombrar proyecto") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nombre del mod") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(name) }) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun UnmoddableRedAlertCard(
    headline: String,
    reasons: List<String>,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("unmoddable_red_alert"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = "Alerta de aplicación no modificable",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.height(4.dp))
                reasons.forEach { reason ->
                    Text(
                        text = "• $reason",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

