package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ModProjectEntity
import com.example.engine.InstalledAppCandidate
import com.example.engine.ModdabilityStatus
import com.example.ui.components.EngineBadgeChip
import com.example.ui.components.ProjectAvatarIcon
import com.example.ui.components.RenameProjectDialog
import com.example.ui.components.UnmoddableRedAlertCard

@Composable
fun ProjectsScreen(
    projects: List<ModProjectEntity>,
    patchCounts: Map<Long, Int>,
    installedApps: List<InstalledAppCandidate>,
    isScanningApps: Boolean,
    activeProjectId: Long?,
    isBusy: Boolean,
    onImportApkUri: (Uri) -> Unit,
    onImportInstalledApp: (InstalledAppCandidate) -> Unit,
    onRefreshInstalledApps: () -> Unit,
    onCreateSandbox: () -> Unit,
    onOpenProject: (ModProjectEntity) -> Unit,
    onRenameProject: (ModProjectEntity, String) -> Unit,
    onDeleteProject: (ModProjectEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val apkPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportApkUri(uri)
    }

    var sectionIndex by remember { mutableIntStateOf(0) } // 0 = Proyectos, 1 = Apps del dispositivo
    var appFilterQuery by remember { mutableStateOf("") }
    var projectToRename by remember { mutableStateOf<ModProjectEntity?>(null) }
    var projectToDelete by remember { mutableStateOf<ModProjectEntity?>(null) }
    var redAlertCandidate by remember { mutableStateOf<InstalledAppCandidate?>(null) }

    val filteredApps = remember(installedApps, appFilterQuery) {
        if (appFilterQuery.isBlank()) installedApps
        else installedApps.filter {
            it.appLabel.contains(appFilterQuery, ignoreCase = true) ||
                it.packageName.contains(appFilterQuery, ignoreCase = true)
        }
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
                HeroForgeCard(
                    projectCount = projects.size,
                    totalPatches = patchCounts.values.sum(),
                    isBusy = isBusy,
                    onImportApkClick = {
                        apkPickerLauncher.launch(
                            arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                        )
                    },
                    onCreateSandboxClick = onCreateSandbox
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = sectionIndex == 0,
                        onClick = { sectionIndex = 0 },
                        label = { Text("Mis Proyectos (${projects.size})") },
                        modifier = Modifier.testTag("section_projects_chip")
                    )
                    FilterChip(
                        selected = sectionIndex == 1,
                        onClick = { sectionIndex = 1 },
                        leadingIcon = {
                            Icon(Icons.Filled.Apps, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Apps Instaladas (${installedApps.size})") },
                        modifier = Modifier.testTag("section_installed_apps_chip")
                    )
                }
            }

            if (sectionIndex == 0) {
                if (projects.isEmpty()) {
                    item {
                        EmptyWorkbenchCard(
                            onImportClick = {
                                apkPickerLauncher.launch(
                                    arrayOf("application/vnd.android.package-archive", "*/*")
                                )
                            },
                            onSandboxClick = onCreateSandbox
                        )
                    }
                } else {
                    items(projects, key = { it.id }) { project ->
                        ProjectCard(
                            project = project,
                            patchCount = patchCounts[project.id] ?: 0,
                            isActive = project.id == activeProjectId,
                            onOpen = { onOpenProject(project) },
                            onRename = { projectToRename = project },
                            onDelete = { projectToDelete = project }
                        )
                    }
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = appFilterQuery,
                            onValueChange = { appFilterQuery = it },
                            placeholder = { Text("Buscar app instalada o paquete") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onRefreshInstalledApps) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Actualizar lista de apps")
                        }
                    }
                    val moddableCount = installedApps.count { it.moddability.status == ModdabilityStatus.MODDABLE }
                    val blockedCount = installedApps.size - moddableCount
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "$moddableCount modificables • $blockedCount con alerta roja (sistema/split/protegidas)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (isScanningApps) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (filteredApps.isEmpty()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Text(
                                text = "No se encontraron apps compatibles con esa búsqueda. También puedes importar cualquier archivo .apk directamente con el botón 'Importar APK'.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(filteredApps, key = { it.packageName }) { app ->
                        InstalledAppCandidateCard(
                            candidate = app,
                            isBusy = isBusy,
                            onSelectModdable = { onImportInstalledApp(app) },
                            onShowRedAlert = { redAlertCandidate = app }
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(72.dp)) }
        }
    }

    redAlertCandidate?.let { blocked ->
        AlertDialog(
            onDismissRequest = { redAlertCandidate = null },
            icon = {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "No se puede crear mod",
                    color = MaterialTheme.colorScheme.error
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${blocked.appLabel} (${blocked.packageName})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    UnmoddableRedAlertCard(
                        headline = blocked.moddability.headline,
                        reasons = blocked.moddability.reasons
                    )
                    Text(
                        text = "Si dispones de un archivo APK único sin Split Bundles ni cifrado anti-tamper, impórtalo con 'Importar APK'.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { redAlertCandidate = null },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Entendido")
                }
            }
        )
    }

    projectToRename?.let { target ->
        RenameProjectDialog(
            currentName = target.name,
            onDismiss = { projectToRename = null },
            onConfirm = { newName ->
                onRenameProject(target, newName)
                projectToRename = null
            }
        )
    }

    projectToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { projectToDelete = null },
            title = { Text("Eliminar proyecto") },
            text = { Text("Se eliminará '${target.name}' junto con sus parches y archivos temporales.") },
            confirmButton = {
                Button(onClick = {
                    onDeleteProject(target)
                    projectToDelete = null
                }) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { projectToDelete = null }) {
                    Text("Cancelar")
                }
            }
        )
    }
}

@Composable
private fun InstalledAppCandidateCard(
    candidate: InstalledAppCandidate,
    isBusy: Boolean,
    onSelectModdable: () -> Unit,
    onShowRedAlert: () -> Unit
) {
    val isModdable = candidate.moddability.status == ModdabilityStatus.MODDABLE
    val borderColor = if (isModdable) {
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.error
    }

    Card(
        onClick = { if (isModdable) onSelectModdable() else onShowRedAlert() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isModdable) {
                MaterialTheme.colorScheme.surface
            } else {
                MaterialTheme.colorScheme.error.copy(alpha = 0.08f)
            }
        ),
        border = BorderStroke(if (isModdable) 1.dp else 1.5.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("installed_app_${candidate.packageName}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProjectAvatarIcon(
                    iconPath = candidate.cachedIconPath,
                    appLabel = candidate.appLabel,
                    sizeDp = 46
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = candidate.appLabel,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${candidate.packageName} • v${candidate.versionName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isModdable) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isModdable) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                            contentDescription = null,
                            tint = if (isModdable) MaterialTheme.colorScheme.tertiary else Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = candidate.moddability.status.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isModdable) MaterialTheme.colorScheme.onTertiaryContainer else Color.White
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            if (!isModdable) {
                Text(
                    text = "ALERTA: ${candidate.moddability.reasons.firstOrNull() ?: "No compatible para mod"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "APK único • ${formatSize(candidate.fileSizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    FilledTonalButton(
                        onClick = onSelectModdable,
                        enabled = !isBusy,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Crear Mod")
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroForgeCard(
    projectCount: Int,
    totalPatches: Int,
    isBusy: Boolean,
    onImportApkClick: () -> Unit,
    onCreateSandboxClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_forge_hero),
                contentDescription = "Estudio de modding ModForge",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xCC0A0F1A),
                                Color(0x990A0F1A),
                                Color(0xEE0A0F1A)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "APK STUDIO • FIRMA v1 + v2",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    Text(
                        text = "$projectCount proyectos • $totalPatches parches",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFCBD5E1)
                    )
                }

                Column {
                    Text(
                        text = "Crea y compila mods reales para tus apps",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Inspecciona el manifiesto AXML, modifica identidad, recursos, JSON o bytes hex y firma APKs verificados.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFCBD5E1),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onImportApkClick,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_apk_button")
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_import_apk))
                    }
                    FilledTonalButton(
                        onClick = onCreateSandboxClick,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sandbox_apk_button")
                    ) {
                        Icon(Icons.Filled.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_load_sandbox))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyWorkbenchCard(
    onImportClick: () -> Unit,
    onSandboxClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_empty_workbench),
                contentDescription = "Ilustración del taller vacío",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(14.dp))
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.empty_projects_title),
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.empty_projects_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onImportClick,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Seleccionar .apk")
                }
                Button(
                    onClick = onSandboxClick,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cargar Demo")
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(
    project: ModProjectEntity,
    patchCount: Int,
    isActive: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val borderColor = when {
        !project.isModdable -> MaterialTheme.colorScheme.error
        isActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    Card(
        onClick = onOpen,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                !project.isModdable -> MaterialTheme.colorScheme.error.copy(alpha = 0.08f)
                isActive -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
                else -> MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(if (isActive || !project.isModdable) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("project_card_${project.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProjectAvatarIcon(iconPath = project.iconPath, appLabel = project.appLabel, sizeDp = 50)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = project.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (project.isSandbox) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Text(
                                    text = "DEMO",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        } else if (!project.isModdable) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.error
                            ) {
                                Text(
                                    text = "ALERTA",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = project.packageName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EngineBadgeChip(engineCode = project.engineCode)
                        Text(
                            text = "v${project.versionName} • ${formatSize(project.fileSizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onRename) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "Renombrar proyecto",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Eliminar proyecto",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (!project.isModdable && project.moddabilityReason.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Alerta: ${project.moddabilityReason}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${project.entryCount} archivos • ${project.dexCount} DEX • $patchCount parches",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(
                    onClick = onOpen,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isActive) "Activo" else "Abrir Taller")
                }
            }
        }
    }
}

fun formatSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.1f MB", bytes / (1024f * 1024f))
    }
}
