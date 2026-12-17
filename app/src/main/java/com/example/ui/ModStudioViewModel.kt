package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BuildRecordEntity
import com.example.data.ModPatchEntity
import com.example.data.ModProjectEntity
import com.example.data.ModRepository
import com.example.data.PatchType
import com.example.data.PreferencesRepository
import com.example.data.UserPreferences
import com.example.engine.ApkAnalysisResult
import com.example.engine.ApkEntryItem
import com.example.engine.BuildLogEntry
import com.example.engine.BuildOutputResult
import com.example.engine.HexRow
import com.example.engine.HexSearchHit
import com.example.engine.InstalledAppCandidate
import com.example.engine.ModdabilityStatus
import com.example.engine.SigningIdentity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

sealed interface EntryPreviewState {
    data object Hidden : EntryPreviewState
    data class Loading(val entry: ApkEntryItem) : EntryPreviewState
    data class ImagePreview(val entry: ApkEntryItem, val cachedFile: File) : EntryPreviewState
    data class TextPreview(val entry: ApkEntryItem, val content: String) : EntryPreviewState
    data class HexPreview(
        val entry: ApkEntryItem,
        val rawBytes: ByteArray,
        val rows: List<HexRow>,
        val searchHits: List<HexSearchHit> = emptyList()
    ) : EntryPreviewState
    data class Error(val entry: ApkEntryItem, val message: String) : EntryPreviewState
}

sealed interface BuildUiState {
    data object Idle : BuildUiState
    data class Building(val logs: List<BuildLogEntry>) : BuildUiState
    data class Success(val result: BuildOutputResult) : BuildUiState
    data class Error(val message: String, val logs: List<BuildLogEntry>) : BuildUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class ModStudioViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ModRepository(application)
    private val prefsRepository = PreferencesRepository(application)

    val userPreferences: StateFlow<UserPreferences> = prefsRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val projects: StateFlow<List<ModProjectEntity>> = repository.observeAllProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val patchCountsByProject: StateFlow<Map<Long, Int>> = repository.observeAllPatches()
        .map { list -> list.groupingBy { it.projectId }.eachCount() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _selectedProjectId = MutableStateFlow<Long?>(null)

    val activeProject: StateFlow<ModProjectEntity?> = _selectedProjectId
        .flatMapLatest { id -> if (id == null) flowOf(null) else repository.observeProject(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activePatches: StateFlow<List<ModPatchEntity>> = _selectedProjectId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.observePatches(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeBuilds: StateFlow<List<BuildRecordEntity>> = _selectedProjectId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else repository.observeBuilds(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _installedApps = MutableStateFlow<List<InstalledAppCandidate>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppCandidate>> = _installedApps.asStateFlow()

    private val _isScanningApps = MutableStateFlow(false)
    val isScanningApps: StateFlow<Boolean> = _isScanningApps.asStateFlow()

    private val _activeAnalysis = MutableStateFlow<ApkAnalysisResult?>(null)
    val activeAnalysis: StateFlow<ApkAnalysisResult?> = _activeAnalysis.asStateFlow()

    private val _isAnalyzing = MutableStateFlow(false)
    val isAnalyzing: StateFlow<Boolean> = _isAnalyzing.asStateFlow()

    private val _entryPreview = MutableStateFlow<EntryPreviewState>(EntryPreviewState.Hidden)
    val entryPreview: StateFlow<EntryPreviewState> = _entryPreview.asStateFlow()

    private val _buildState = MutableStateFlow<BuildUiState>(BuildUiState.Idle)
    val buildState: StateFlow<BuildUiState> = _buildState.asStateFlow()

    private val _signingIdentity = MutableStateFlow(SigningIdentity())
    val signingIdentity: StateFlow<SigningIdentity> = _signingIdentity.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    init {
        viewModelScope.launch {
            val prefs = userPreferences.value
            runCatching {
                repository.getSigningIdentity(prefs.signerCommonName, prefs.signerOrganization)
            }.onSuccess { _signingIdentity.value = it }
        }
        viewModelScope.launch {
            val existing = repository.observeAllProjects().first()
            if (existing.isEmpty() && !prefsRepository.isInitialSeedDone()) {
                runCatching {
                    val (project, analysis) = repository.createSandboxProject()
                    repository.saveTextEditPatch(
                        project = project,
                        title = "Monedas y Velocidad Mod",
                        description = "Ajusta monedas iniciales y activa skins en assets/game_config.json",
                        targetEntryPath = "assets/game_config.json",
                        editedText = """
                            {
                              "gameTitle": "PixelQuest ModForge Edition",
                              "difficulty": "custom",
                              "startingCoins": 99999,
                              "playerSpeedMultiplier": 1.35,
                              "unlockAllSkins": true
                            }
                        """.trimIndent()
                    )
                    repository.saveManifestOverridePatch(
                        project = project,
                        newAppLabel = "PixelQuest Mod",
                        newPackageName = "com.sandbox.pixelquest.mod",
                        newVersionName = "1.4.2-MOD"
                    )
                    prefsRepository.markInitialSeedDone()
                    _selectedProjectId.value = project.id
                    _activeAnalysis.value = analysis
                }
            } else if (existing.isNotEmpty() && _selectedProjectId.value == null) {
                val first = existing.first()
                _selectedProjectId.value = first.id
                runCatching { repository.loadAnalysisForProject(first) }
                    .onSuccess { _activeAnalysis.value = it }
            }
        }
        refreshInstalledApps()
    }

    fun refreshInstalledApps() {
        viewModelScope.launch {
            _isScanningApps.value = true
            runCatching {
                repository.scanInstalledLauncherApps()
            }.onSuccess { list ->
                _installedApps.value = list
            }.onFailure {
                _snackbarMessage.value = "No se pudieron escanear las apps instaladas"
            }
            _isScanningApps.value = false
        }
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun importApk(uri: Uri, onReady: () -> Unit = {}) {
        viewModelScope.launch {
            _isAnalyzing.value = true
            runCatching {
                repository.importApkFromUri(uri)
            }.onSuccess { (project, analysis) ->
                _selectedProjectId.value = project.id
                _activeAnalysis.value = analysis
                _buildState.value = BuildUiState.Idle
                _snackbarMessage.value = if (analysis.moddability.status == ModdabilityStatus.MODDABLE) {
                    "APK listo para mod: ${project.appLabel}"
                } else {
                    "Alerta: ${project.appLabel} no se puede modificar"
                }
                onReady()
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Error al importar el archivo APK"
            }
            _isAnalyzing.value = false
        }
    }

    fun importInstalledCandidate(candidate: InstalledAppCandidate, onReady: () -> Unit = {}) {
        viewModelScope.launch {
            _isAnalyzing.value = true
            runCatching {
                repository.importInstalledApp(candidate)
            }.onSuccess { (project, analysis) ->
                _selectedProjectId.value = project.id
                _activeAnalysis.value = analysis
                _buildState.value = BuildUiState.Idle
                _snackbarMessage.value = "Proyecto creado desde ${candidate.appLabel}"
                onReady()
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "No se pudo importar el APK de ${candidate.appLabel}"
            }
            _isAnalyzing.value = false
        }
    }

    fun createSandboxProject(onReady: () -> Unit = {}) {
        viewModelScope.launch {
            _isAnalyzing.value = true
            runCatching {
                repository.createSandboxProject()
            }.onSuccess { (project, analysis) ->
                _selectedProjectId.value = project.id
                _activeAnalysis.value = analysis
                _buildState.value = BuildUiState.Idle
                _snackbarMessage.value = "APK Sandbox listo para modificar"
                onReady()
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "No se pudo crear el APK Sandbox"
            }
            _isAnalyzing.value = false
        }
    }

    fun selectProject(project: ModProjectEntity, onLoaded: () -> Unit = {}) {
        _selectedProjectId.value = project.id
        _buildState.value = BuildUiState.Idle
        viewModelScope.launch {
            _isAnalyzing.value = true
            runCatching {
                repository.loadAnalysisForProject(project)
            }.onSuccess { analysis ->
                _activeAnalysis.value = analysis
                onLoaded()
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Error al analizar el proyecto"
            }
            _isAnalyzing.value = false
        }
    }

    fun renameProject(project: ModProjectEntity, newName: String) {
        viewModelScope.launch {
            repository.renameProject(project, newName)
            _snackbarMessage.value = "Proyecto renombrado"
        }
    }

    fun deleteProject(project: ModProjectEntity) {
        viewModelScope.launch {
            if (_selectedProjectId.value == project.id) {
                _selectedProjectId.value = null
                _activeAnalysis.value = null
                _buildState.value = BuildUiState.Idle
            }
            repository.deleteProject(project)
            _snackbarMessage.value = "Proyecto eliminado"
        }
    }

    fun openEntryPreview(entry: ApkEntryItem) {
        val project = activeProject.value ?: return
        _entryPreview.value = EntryPreviewState.Loading(entry)
        viewModelScope.launch {
            val apkFile = File(project.baseApkPath)
            runCatching {
                when {
                    entry.isImage -> {
                        val previewDir = File(getApplication<Application>().cacheDir, "entry_preview").apply { mkdirs() }
                        val safeName = entry.path.replace('/', '_')
                        val outFile = File(previewDir, safeName)
                        repository.analyzer.extractEntryToCache(apkFile, entry.path, outFile)
                            ?: error("No se pudo extraer la imagen")
                        EntryPreviewState.ImagePreview(entry, outFile)
                    }
                    entry.isText -> {
                        val text = repository.analyzer.readEntryText(apkFile, entry.path)
                        EntryPreviewState.TextPreview(entry, text)
                    }
                    else -> {
                        val bytes = repository.analyzer.readEntryBytes(apkFile, entry.path, maxBytes = 64 * 1024)
                        val rows = repository.analyzer.formatHexRows(bytes, startOffset = 0L, bytesPerRow = 8)
                        EntryPreviewState.HexPreview(entry, bytes, rows)
                    }
                }
            }.onSuccess { state ->
                _entryPreview.value = state
            }.onFailure { err ->
                _entryPreview.value = EntryPreviewState.Error(entry, err.message ?: "Error al leer entrada")
            }
        }
    }

    fun closeEntryPreview() {
        _entryPreview.value = EntryPreviewState.Hidden
    }

    fun searchHexInPreview(query: String) {
        val current = _entryPreview.value as? EntryPreviewState.HexPreview ?: return
        val hits = repository.analyzer.searchHexPattern(current.rawBytes, query)
        _entryPreview.value = current.copy(searchHits = hits)
    }

    fun addManifestOverridePatch(newLabel: String, newPackage: String, newVersion: String) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                repository.saveManifestOverridePatch(
                    project = project,
                    newAppLabel = newLabel,
                    newPackageName = newPackage,
                    newVersionName = newVersion
                )
            }.onSuccess {
                _snackbarMessage.value = "Parche de identidad AXML agregado"
            }.onFailure {
                _snackbarMessage.value = it.message ?: "Error al guardar parche de manifiesto"
            }
        }
    }

    fun addImageReplacementPatch(entryPath: String, title: String, description: String, imageUri: Uri) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                repository.saveBinaryReplacementPatch(
                    project = project,
                    title = title,
                    description = description,
                    type = PatchType.REPLACE_IMAGE,
                    targetEntryPath = entryPath,
                    sourceUri = imageUri
                )
            }.onSuccess {
                _entryPreview.value = EntryPreviewState.Hidden
                _snackbarMessage.value = "Parche de imagen agregado a la cola"
            }.onFailure {
                _snackbarMessage.value = it.message ?: "Error al guardar parche de imagen"
            }
        }
    }

    fun addFileReplacementPatch(
        entryPath: String,
        title: String,
        description: String,
        fileUri: Uri,
        isNewAsset: Boolean = false
    ) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                repository.saveBinaryReplacementPatch(
                    project = project,
                    title = title,
                    description = description,
                    type = if (isNewAsset) PatchType.ADD_FILE else PatchType.REPLACE_FILE,
                    targetEntryPath = entryPath,
                    sourceUri = fileUri
                )
            }.onSuccess {
                _entryPreview.value = EntryPreviewState.Hidden
                _snackbarMessage.value = if (isNewAsset) "Asset añadido al proyecto" else "Parche de archivo agregado"
            }.onFailure {
                _snackbarMessage.value = it.message ?: "Error al guardar parche"
            }
        }
    }

    fun addTextEditPatch(entryPath: String, title: String, description: String, editedText: String) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                repository.saveTextEditPatch(
                    project = project,
                    title = title,
                    description = description,
                    targetEntryPath = entryPath,
                    editedText = editedText
                )
            }.onSuccess {
                _entryPreview.value = EntryPreviewState.Hidden
                _snackbarMessage.value = "Parche de texto/config guardado"
            }.onFailure {
                _snackbarMessage.value = it.message ?: "Error al guardar parche de texto"
            }
        }
    }

    fun addHexPatch(
        entryPath: String,
        title: String,
        description: String,
        offset: Long,
        originalHex: String,
        replacementHex: String
    ) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                repository.saveHexPatch(
                    project = project,
                    title = title,
                    description = description,
                    targetEntryPath = entryPath,
                    offset = offset,
                    originalHex = originalHex,
                    replacementHex = replacementHex
                )
            }.onSuccess {
                _entryPreview.value = EntryPreviewState.Hidden
                _snackbarMessage.value = "Parche hexadecimal guardado"
            }.onFailure {
                _snackbarMessage.value = it.message ?: "Error al guardar parche hexadecimal"
            }
        }
    }

    fun togglePatch(patchId: Long, enabled: Boolean) {
        viewModelScope.launch {
            repository.togglePatch(patchId, enabled)
        }
    }

    fun deletePatch(patch: ModPatchEntity) {
        viewModelScope.launch {
            repository.deletePatch(patch)
            _snackbarMessage.value = "Parche eliminado"
        }
    }

    fun buildModdedApk() {
        val project = activeProject.value ?: return
        if (!project.isModdable) {
            _snackbarMessage.value = "Esta app tiene alerta roja de incompatibilidad y no puede compilarse"
            return
        }
        val prefs = userPreferences.value
        val logs = mutableListOf<BuildLogEntry>()
        _buildState.value = BuildUiState.Building(emptyList())
        viewModelScope.launch {
            runCatching {
                repository.buildModdedApk(
                    project = project,
                    commonName = prefs.signerCommonName,
                    organization = prefs.signerOrganization
                ) { entry ->
                    logs.add(entry)
                    _buildState.value = BuildUiState.Building(logs.toList())
                }
            }.onSuccess { result ->
                _buildState.value = BuildUiState.Success(result)
                _snackbarMessage.value = "APK compilado y firmado con éxito"
            }.onFailure { err ->
                _buildState.value = BuildUiState.Error(err.message ?: "Error de compilación", logs.toList())
                _snackbarMessage.value = "Falló la compilación: ${err.message}"
            }
        }
    }

    fun exportBuiltApkToUri(destUri: Uri) {
        val project = activeProject.value ?: return
        val path = project.outputApkPath ?: return
        viewModelScope.launch {
            val ok = repository.copyFileToUri(File(path), destUri)
            _snackbarMessage.value = if (ok) {
                "APK modificado guardado en el destino seleccionado"
            } else {
                "No se pudo guardar el APK"
            }
        }
    }

    fun exportRecipeToUri(destUri: Uri) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            val ok = repository.exportRecipeToUri(project, destUri)
            _snackbarMessage.value = if (ok) "Receta .modpatch exportada" else "Error al exportar receta"
        }
    }

    fun importRecipeFromUri(sourceUri: Uri) {
        val project = activeProject.value ?: return
        viewModelScope.launch {
            runCatching {
                repository.importRecipeFromUri(project, sourceUri)
            }.onSuccess { count ->
                _snackbarMessage.value = "$count parches importados al proyecto"
            }.onFailure {
                _snackbarMessage.value = "Error al importar receta .modpatch"
            }
        }
    }

    fun toggleDarkTheme(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepository.setDarkTheme(enabled)
        }
    }

    fun updateSignerIdentity(commonName: String, organization: String, regenerateKey: Boolean) {
        viewModelScope.launch {
            prefsRepository.updateSignerIdentity(commonName, organization)
            val identity = if (regenerateKey) {
                repository.regenerateSigningIdentity(commonName, organization)
            } else {
                repository.getSigningIdentity(commonName, organization)
            }
            _signingIdentity.value = identity
            _snackbarMessage.value = if (regenerateKey) {
                "Nuevo certificado RSA-2048 generado"
            } else {
                "Identidad del firmante actualizada"
            }
        }
    }
}
