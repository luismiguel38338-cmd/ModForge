package com.example.engine

import android.util.Base64
import com.example.data.ModPatchEntity
import com.example.data.PatchType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Serializes and deserializes portable .modpatch JSON recipes so modders can back up or share patches.
 */
object ModRecipeSerializer {

    fun exportRecipeJson(
        projectName: String,
        targetPackage: String,
        targetVersion: String,
        patches: List<ModPatchEntity>
    ): String {
        val root = JSONObject().apply {
            put("format", "modforge-patch-v1")
            put("projectName", projectName)
            put("targetPackage", targetPackage)
            put("targetVersion", targetVersion)
            put("exportedAt", System.currentTimeMillis())
        }
        val arr = JSONArray()
        for (p in patches) {
            val item = JSONObject().apply {
                put("title", p.title)
                put("description", p.description)
                put("type", p.type.name)
                put("targetEntryPath", p.targetEntryPath)
                put("enabled", p.enabled)
                put("textPayload", p.textPayload)
                put("hexOffset", p.hexOffset)
                put("hexOriginal", p.hexOriginal)
                put("hexReplacement", p.hexReplacement)
                if (p.localPayloadPath.isNotBlank()) {
                    val f = File(p.localPayloadPath)
                    if (f.exists() && f.length() <= 2 * 1024 * 1024) {
                        put("binaryBase64", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
                    }
                }
            }
            arr.put(item)
        }
        root.put("patches", arr)
        return root.toString(2)
    }

    fun importRecipeJson(
        jsonString: String,
        projectId: Long,
        patchPayloadDir: File
    ): List<ModPatchEntity> {
        patchPayloadDir.mkdirs()
        val root = JSONObject(jsonString)
        val arr = root.optJSONArray("patches") ?: return emptyList()
        val result = mutableListOf<ModPatchEntity>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val typeStr = obj.optString("type", PatchType.EDIT_TEXT.name)
            val type = runCatching { PatchType.valueOf(typeStr) }.getOrDefault(PatchType.EDIT_TEXT)
            var localPath = ""
            val b64 = obj.optString("binaryBase64", "")
            if (b64.isNotBlank()) {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                val outFile = File(patchPayloadDir, "imported_${System.currentTimeMillis()}_$i.bin")
                outFile.writeBytes(bytes)
                localPath = outFile.absolutePath
            }
            result.add(
                ModPatchEntity(
                    projectId = projectId,
                    title = obj.optString("title", "Parche importado #${i + 1}"),
                    description = obj.optString("description", ""),
                    type = type,
                    targetEntryPath = obj.optString("targetEntryPath", ""),
                    localPayloadPath = localPath,
                    textPayload = obj.optString("textPayload", ""),
                    hexOffset = obj.optLong("hexOffset", 0L),
                    hexOriginal = obj.optString("hexOriginal", ""),
                    hexReplacement = obj.optString("hexReplacement", ""),
                    enabled = obj.optBoolean("enabled", true)
                )
            )
        }
        return result
    }
}
