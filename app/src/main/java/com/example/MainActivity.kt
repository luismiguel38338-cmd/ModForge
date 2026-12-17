package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.ModStudioViewModel
import com.example.ui.components.EntryPreviewDialog
import com.example.ui.components.SettingsAndSignerSheet
import com.example.ui.screens.BuildScreen
import com.example.ui.screens.InspectorScreen
import com.example.ui.screens.ProjectsScreen
import com.example.ui.screens.WorkbenchScreen
import com.example.ui.theme.ModForgeTheme

enum class StudioDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    PROJECTS("projects", R.string.nav_projects, Icons.Filled.FolderCopy, Icons.Outlined.FolderCopy),
    INSPECTOR("inspector", R.string.nav_inspector, Icons.Filled.Search, Icons.Outlined.Search),
    WORKBENCH("workbench", R.string.nav_workbench, Icons.Filled.Tune, Icons.Outlined.Tune),
    BUILD("build", R.string.nav_build, Icons.Filled.Build, Icons.Outlined.Build)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: ModStudioViewModel = viewModel()
            val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()

            ModForgeTheme(darkTheme = prefs.darkThemeEnabled) {
                ModForgeApp(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModForgeApp(viewModel: ModStudioViewModel) {
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val patchCounts by viewModel.patchCountsByProject.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val isScanningApps by viewModel.isScanningApps.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val activeAnalysis by viewModel.activeAnalysis.collectAsStateWithLifecycle()
    val activePatches by viewModel.activePatches.collectAsStateWithLifecycle()
    val activeBuilds by viewModel.activeBuilds.collectAsStateWithLifecycle()
    val isAnalyzing by viewModel.isAnalyzing.collectAsStateWithLifecycle()
    val entryPreview by viewModel.entryPreview.collectAsStateWithLifecycle()
    val buildState by viewModel.buildState.collectAsStateWithLifecycle()
    val signingIdentity by viewModel.signingIdentity.collectAsStateWithLifecycle()
    val prefs by viewModel.userPreferences.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    var currentDestination by remember { mutableStateOf(StudioDestination.PROJECTS) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    if (currentDestination != StudioDestination.PROJECTS) {
        BackHandler {
            currentDestination = StudioDestination.PROJECTS
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineSmall
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    actions = {
                        IconButton(
                            onClick = { showSettingsSheet = true },
                            modifier = Modifier.testTag("settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = "Ajustes y certificado de firma"
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        StudioDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentDestination = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        StudioDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentDestination = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                when (currentDestination) {
                    StudioDestination.PROJECTS -> ProjectsScreen(
                        projects = projects,
                        patchCounts = patchCounts,
                        installedApps = installedApps,
                        isScanningApps = isScanningApps,
                        activeProjectId = activeProject?.id,
                        isBusy = isAnalyzing,
                        onImportApkUri = { uri ->
                            viewModel.importApk(uri) {
                                currentDestination = StudioDestination.INSPECTOR
                            }
                        },
                        onImportInstalledApp = { candidate ->
                            viewModel.importInstalledCandidate(candidate) {
                                currentDestination = StudioDestination.INSPECTOR
                            }
                        },
                        onRefreshInstalledApps = viewModel::refreshInstalledApps,
                        onCreateSandbox = {
                            viewModel.createSandboxProject {
                                currentDestination = StudioDestination.INSPECTOR
                            }
                        },
                        onOpenProject = { proj ->
                            viewModel.selectProject(proj) {
                                currentDestination = StudioDestination.WORKBENCH
                            }
                        },
                        onRenameProject = viewModel::renameProject,
                        onDeleteProject = viewModel::deleteProject
                    )

                    StudioDestination.INSPECTOR -> InspectorScreen(
                        project = activeProject,
                        analysis = activeAnalysis,
                        patchCount = activePatches.size,
                        isAnalyzing = isAnalyzing,
                        onGoToProjects = { currentDestination = StudioDestination.PROJECTS },
                        onInspectEntry = viewModel::openEntryPreview
                    )

                    StudioDestination.WORKBENCH -> WorkbenchScreen(
                        project = activeProject,
                        analysis = activeAnalysis,
                        patches = activePatches,
                        onGoToProjects = { currentDestination = StudioDestination.PROJECTS },
                        onInspectEntry = viewModel::openEntryPreview,
                        onAddManifestOverride = viewModel::addManifestOverridePatch,
                        onAddAssetUri = { targetPath, title, uri ->
                            viewModel.addFileReplacementPatch(
                                entryPath = targetPath,
                                title = title,
                                description = "Asset inyectado en $targetPath",
                                fileUri = uri,
                                isNewAsset = true
                            )
                        },
                        onTogglePatch = viewModel::togglePatch,
                        onDeletePatch = viewModel::deletePatch,
                        onExportRecipeUri = viewModel::exportRecipeToUri,
                        onImportRecipeUri = viewModel::importRecipeFromUri,
                        onGoToBuild = { currentDestination = StudioDestination.BUILD }
                    )

                    StudioDestination.BUILD -> BuildScreen(
                        project = activeProject,
                        patches = activePatches,
                        builds = activeBuilds,
                        buildState = buildState,
                        signingIdentity = signingIdentity,
                        onGoToProjects = { currentDestination = StudioDestination.PROJECTS },
                        onStartBuild = viewModel::buildModdedApk,
                        onExportApkUri = viewModel::exportBuiltApkToUri,
                        onOpenSignerSettings = { showSettingsSheet = true }
                    )
                }
            }
        }
    }

    EntryPreviewDialog(
        state = entryPreview,
        onDismiss = viewModel::closeEntryPreview,
        onSaveTextPatch = viewModel::addTextEditPatch,
        onReplaceImagePatch = viewModel::addImageReplacementPatch,
        onReplaceFilePatch = { entryPath, title, desc, uri ->
            viewModel.addFileReplacementPatch(entryPath, title, desc, uri, isNewAsset = false)
        },
        onSearchHex = viewModel::searchHexInPreview,
        onSaveHexPatch = viewModel::addHexPatch
    )

    if (showSettingsSheet) {
        SettingsAndSignerSheet(
            preferences = prefs,
            signingIdentity = signingIdentity,
            onToggleDarkTheme = viewModel::toggleDarkTheme,
            onSaveSigner = { cn, org, regen ->
                viewModel.updateSignerIdentity(cn, org, regen)
            },
            onDismiss = { showSettingsSheet = false }
        )
    }
}
