package com.example.data

import android.content.Context
import android.net.Uri
import com.example.engine.ApkAnalysisResult
import com.example.engine.ApkAnalyzer
import com.example.engine.ApkSignerAndBuilder
import com.example.engine.BuildLogEntry
import com.example.engine.BuildOutputResult
import com.example.engine.InstalledAppCandidate
import com.example.engine.InstalledAppsScanner
import com.example.engine.ModRecipeSerializer
import com.example.engine.ModdabilityStatus
import com.example.engine.SandboxApkGenerator
import com.example.engine.SigningIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class ModRepository(private val context: Context) {

    private val db = ModForgeDatabase.getInstance(context)
    private val projectDao = db.projectDao()
    private val patchDao = db.patchDao()
    private val buildDao = db.buildRecordDao()

    val analyzer = ApkAnalyzer(context)
    val signerAndBuilder = ApkSignerAndBuilder(context)
    private val installedScanner = InstalledAppsScanner(context)

    fun observeAllProjects(): Flow<List<ModProjectEntity>> = projectDao.observeAllProjects()

    fun observeAllPatches(): Flow<List<ModPatchEntity>> = patchDao.observeAllPatches()

    fun observeProject(projectId: Long): Flow<ModProjectEntity?> = projectDao.observeProjectById(projectId)

    fun observePatches(projectId: Long): Flow<List<ModPatchEntity>> = patchDao.observePatchesForProject(projectId)

    fun observeBuilds(projectId: Long): Flow<List<BuildRecordEntity>> = buildDao.observeBuildsForProject(projectId)

    suspend fun scanInstalledLauncherApps(): List<InstalledAppCandidate> =
        installedScanner.scanInstalledLauncherApps()

    suspend fun importApkFromUri(uri: Uri, customProjectName: String? = null): Pair<ModProjectEntity, ApkAnalysisResult> =
        withContext(Dispatchers.IO) {
            val workspaceId = "proj_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
            val workspaceDir = File(context.filesDir, "workspaces/$workspaceId").apply { mkdirs() }
            val baseApk = File(workspaceDir, "base.apk")
            val copied = analyzer.copyApkFromUri(uri, baseApk)
            require(copied && baseApk.exists() && baseApk.length() > 0L) {
                "No se pudo leer el archivo APK seleccionado."
            }
            val analysis = analyzer.analyzeApk(baseApk, workspaceDir)
            val entity = ModProjectEntity(
                name = customProjectName?.takeIf { it.isNotBlank() } ?: "${analysis.appLabel} Mod",
                packageName = analysis.packageName,
                appLabel = analysis.appLabel,
                versionName = analysis.versionName,
                versionCode = analysis.versionCode,
                engineCode = analysis.engineType.name,
                abisCsv = analysis.abis.joinToString(","),
                baseApkPath = baseApk.absolutePath,
                workspaceDir = workspaceDir.absolutePath,
                iconPath = analysis.iconPath,
                outputApkPath = null,
                fileSizeBytes = analysis.fileSizeBytes,
                entryCount = analysis.entryCount,
                dexCount = analysis.dexCount,
                isSandbox = false,
                isModdable = analysis.moddability.status == ModdabilityStatus.MODDABLE,
                moddabilityReason = analysis.moddability.reasons.joinToString(" • ")
            )
            val id = projectDao.insertProject(entity)
            entity.copy(id = id) to analysis
        }

    suspend fun importInstalledApp(candidate: InstalledAppCandidate): Pair<ModProjectEntity, ApkAnalysisResult> =
        withContext(Dispatchers.IO) {
            val workspaceId = "app_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
            val workspaceDir = File(context.filesDir, "workspaces/$workspaceId").apply { mkdirs() }
            val baseApk = File(workspaceDir, "base.apk")
            val copied = analyzer.copyApkFromPath(candidate.sourceApkPath, baseApk)
            require(copied && baseApk.exists() && baseApk.length() > 0L) {
                "No se pudo acceder al APK de ${candidate.appLabel}."
            }
            val extraReasons = if (candidate.moddability.status == ModdabilityStatus.NOT_MODDABLE) {
                candidate.moddability.reasons
            } else {
                emptyList()
            }
            val analysis = analyzer.analyzeApk(baseApk, workspaceDir, extraUnmoddableReasons = extraReasons)
            val entity = ModProjectEntity(
                name = "${candidate.appLabel} Mod",
                packageName = analysis.packageName,
                appLabel = candidate.appLabel,
                versionName = analysis.versionName,
                versionCode = analysis.versionCode,
                engineCode = analysis.engineType.name,
                abisCsv = analysis.abis.joinToString(","),
                baseApkPath = baseApk.absolutePath,
                workspaceDir = workspaceDir.absolutePath,
                iconPath = analysis.iconPath ?: candidate.cachedIconPath,
                outputApkPath = null,
                fileSizeBytes = analysis.fileSizeBytes,
                entryCount = analysis.entryCount,
                dexCount = analysis.dexCount,
                isSandbox = false,
                isModdable = analysis.moddability.status == ModdabilityStatus.MODDABLE,
                moddabilityReason = analysis.moddability.reasons.joinToString(" • ")
            )
            val id = projectDao.insertProject(entity)
            entity.copy(id = id) to analysis
        }

    suspend fun createSandboxProject(): Pair<ModProjectEntity, ApkAnalysisResult> =
        withContext(Dispatchers.IO) {
            val workspaceId = "sandbox_${System.currentTimeMillis()}"
            val workspaceDir = File(context.filesDir, "workspaces/$workspaceId").apply { mkdirs() }
            val baseApk = File(workspaceDir, "base.apk")
            SandboxApkGenerator.generateSandboxApk(baseApk)
            val analysis = analyzer.analyzeApk(baseApk, workspaceDir)
            val entity = ModProjectEntity(
                name = "PixelQuest Mod Demo",
                packageName = analysis.packageName,
                appLabel = analysis.appLabel,
                versionName = analysis.versionName,
                versionCode = analysis.versionCode,
                engineCode = analysis.engineType.name,
                abisCsv = analysis.abis.joinToString(","),
                baseApkPath = baseApk.absolutePath,
                workspaceDir = workspaceDir.absolutePath,
                iconPath = analysis.iconPath,
                outputApkPath = null,
                fileSizeBytes = analysis.fileSizeBytes,
                entryCount = analysis.entryCount,
                dexCount = analysis.dexCount,
                isSandbox = true,
                isModdable = true,
                moddabilityReason = analysis.moddability.reasons.joinToString(" • ")
            )
            val id = projectDao.insertProject(entity)
            entity.copy(id = id) to analysis
        }

    suspend fun loadAnalysisForProject(project: ModProjectEntity): ApkAnalysisResult {
        val extra = if (!project.isModdable && project.moddabilityReason.isNotBlank()) {
            project.moddabilityReason.split(" • ")
        } else {
            emptyList()
        }
        return analyzer.analyzeApk(File(project.baseApkPath), File(project.workspaceDir), extra)
    }

    suspend fun deleteProject(project: ModProjectEntity) = withContext(Dispatchers.IO) {
        projectDao.deleteProjectById(project.id)
        File(project.workspaceDir).deleteRecursively()
    }

    suspend fun renameProject(project: ModProjectEntity, newName: String) {
        projectDao.updateProject(
            project.copy(
                name = newName.trim().ifBlank { project.name },
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveManifestOverridePatch(
        project: ModProjectEntity,
        newAppLabel: String,
        newPackageName: String,
        newVersionName: String
    ): Long {
        val json = JSONObject().apply {
            put("appLabel", newAppLabel.trim())
            put("packageName", newPackageName.trim())
            put("versionName", newVersionName.trim())
        }.toString()
        val id = patchDao.insertPatch(
            ModPatchEntity(
                projectId = project.id,
                title = "Identidad: ${newAppLabel.ifBlank { project.appLabel }}",
                description = "Modificación binaria AXML (nombre/paquete/versión)",
                type = PatchType.MANIFEST_OVERRIDE,
                targetEntryPath = "AndroidManifest.xml",
                textPayload = json
            )
        )
        projectDao.updateProject(project.copy(updatedAt = System.currentTimeMillis()))
        return id
    }

    suspend fun saveBinaryReplacementPatch(
        project: ModProjectEntity,
        title: String,
        description: String,
        type: PatchType,
        targetEntryPath: String,
        sourceUri: Uri
    ): Long = withContext(Dispatchers.IO) {
        val patchDir = File(project.workspaceDir, "patches").apply { mkdirs() }
        val payloadFile = File(patchDir, "payload_${System.currentTimeMillis()}.bin")
        context.contentResolver.openInputStream(sourceUri)?.use { input ->
            FileOutputStream(payloadFile).use { out -> input.copyTo(out) }
        } ?: error("No se pudo copiar el archivo seleccionado.")

        val id = patchDao.insertPatch(
            ModPatchEntity(
                projectId = project.id,
                title = title,
                description = description,
                type = type,
                targetEntryPath = targetEntryPath,
                localPayloadPath = payloadFile.absolutePath
            )
        )
        projectDao.updateProject(project.copy(updatedAt = System.currentTimeMillis()))
        id
    }

    suspend fun saveTextEditPatch(
        project: ModProjectEntity,
        title: String,
        description: String,
        targetEntryPath: String,
        editedText: String
    ): Long {
        val id = patchDao.insertPatch(
            ModPatchEntity(
                projectId = project.id,
                title = title,
                description = description,
                type = PatchType.EDIT_TEXT,
                targetEntryPath = targetEntryPath,
                textPayload = editedText
            )
        )
        projectDao.updateProject(project.copy(updatedAt = System.currentTimeMillis()))
        return id
    }

    suspend fun saveHexPatch(
        project: ModProjectEntity,
        title: String,
        description: String,
        targetEntryPath: String,
        offset: Long,
        originalHex: String,
        replacementHex: String
    ): Long {
        val id = patchDao.insertPatch(
            ModPatchEntity(
                projectId = project.id,
                title = title,
                description = description,
                type = PatchType.HEX_BYTES,
                targetEntryPath = targetEntryPath,
                hexOffset = offset,
                hexOriginal = originalHex,
                hexReplacement = replacementHex
            )
        )
        projectDao.updateProject(project.copy(updatedAt = System.currentTimeMillis()))
        return id
    }

    suspend fun togglePatch(patchId: Long, enabled: Boolean) {
        patchDao.setPatchEnabled(patchId, enabled)
    }

    suspend fun deletePatch(patch: ModPatchEntity) {
        if (patch.localPayloadPath.isNotBlank()) {
            File(patch.localPayloadPath).delete()
        }
        patchDao.deletePatchById(patch.id)
    }

    suspend fun buildModdedApk(
        project: ModProjectEntity,
        commonName: String,
        organization: String,
        onLog: suspend (BuildLogEntry) -> Unit
    ): BuildOutputResult = withContext(Dispatchers.IO) {
        val patches = patchDao.getPatchesForProject(project.id)
        val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeName = project.packageName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outApk = File(exportsDir, "${safeName}_mod_${project.id}.apk")

        val result = signerAndBuilder.buildAndSignApk(
            baseApk = File(project.baseApkPath),
            outputApk = outApk,
            patches = patches,
            commonName = commonName,
            organization = organization,
            onLog = onLog
        )

        projectDao.updateProject(
            project.copy(
                outputApkPath = outApk.absolutePath,
                updatedAt = System.currentTimeMillis()
            )
        )
        buildDao.insertBuild(
            BuildRecordEntity(
                projectId = project.id,
                outputApkPath = outApk.absolutePath,
                outputSizeBytes = result.outputSizeBytes,
                appliedPatchesCount = result.appliedPatchesCount,
                signatureScheme = result.signatureScheme,
                sha256Digest = result.sha256Digest
            )
        )
        result
    }

    suspend fun exportRecipeToUri(project: ModProjectEntity, destUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            val patches = patchDao.getPatchesForProject(project.id)
            val json = ModRecipeSerializer.exportRecipeJson(
                projectName = project.name,
                targetPackage = project.packageName,
                targetVersion = project.versionName,
                patches = patches
            )
            context.contentResolver.openOutputStream(destUri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                true
            } ?: false
        }

    suspend fun importRecipeFromUri(project: ModProjectEntity, sourceUri: Uri): Int =
        withContext(Dispatchers.IO) {
            val json = context.contentResolver.openInputStream(sourceUri)?.bufferedReader()?.use { it.readText() }
                ?: return@withContext 0
            val patchDir = File(project.workspaceDir, "patches")
            val imported = ModRecipeSerializer.importRecipeJson(json, project.id, patchDir)
            imported.forEach { patchDao.insertPatch(it) }
            projectDao.updateProject(project.copy(updatedAt = System.currentTimeMillis()))
            imported.size
        }

    suspend fun copyFileToUri(sourceFile: File, destUri: Uri): Boolean = withContext(Dispatchers.IO) {
        if (!sourceFile.exists()) return@withContext false
        context.contentResolver.openOutputStream(destUri)?.use { out ->
            sourceFile.inputStream().use { input -> input.copyTo(out, bufferSize = 64 * 1024) }
            true
        } ?: false
    }

    suspend fun getSigningIdentity(cn: String, org: String): SigningIdentity =
        signerAndBuilder.getOrCreateSigningIdentity(cn, org)

    suspend fun regenerateSigningIdentity(cn: String, org: String): SigningIdentity =
        signerAndBuilder.regenerateSigningIdentity(cn, org)
}
