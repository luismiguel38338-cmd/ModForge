package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class PatchType(val label: String) {
    MANIFEST_OVERRIDE("Identidad / Manifiesto AXML"),
    REPLACE_IMAGE("Reemplazo de Imagen"),
    REPLACE_FILE("Reemplazo de Archivo"),
    EDIT_TEXT("Editor de Texto / Config"),
    HEX_BYTES("Parche Hex / Binario"),
    ADD_FILE("Inyección de Asset")
}

@Entity(tableName = "mod_projects")
data class ModProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val packageName: String,
    val appLabel: String,
    val versionName: String,
    val versionCode: Long,
    val engineCode: String,
    val abisCsv: String,
    val baseApkPath: String,
    val workspaceDir: String,
    val iconPath: String?,
    val outputApkPath: String?,
    val fileSizeBytes: Long,
    val entryCount: Int,
    val dexCount: Int,
    val isSandbox: Boolean = false,
    val isModdable: Boolean = true,
    val moddabilityReason: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "mod_patches",
    foreignKeys = [
        ForeignKey(
            entity = ModProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class ModPatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long,
    val title: String,
    val description: String,
    val type: PatchType,
    val targetEntryPath: String,
    val localPayloadPath: String = "",
    val textPayload: String = "",
    val hexOffset: Long = 0L,
    val hexOriginal: String = "",
    val hexReplacement: String = "",
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "build_records",
    foreignKeys = [
        ForeignKey(
            entity = ModProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class BuildRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long,
    val outputApkPath: String,
    val outputSizeBytes: Long,
    val appliedPatchesCount: Int,
    val signatureScheme: String,
    val sha256Digest: String,
    val builtAt: Long = System.currentTimeMillis()
)
