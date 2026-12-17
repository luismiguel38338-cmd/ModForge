package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.ModPatchEntity
import com.example.data.PatchType
import com.example.engine.ApkAnalyzer
import com.example.engine.ApkSignerAndBuilder
import com.example.engine.AxmlParser
import com.example.engine.InstalledAppsScanner
import com.example.engine.ModRecipeSerializer
import com.example.engine.ModdabilityStatus
import com.example.engine.SandboxApkGenerator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModForgeEngineTest {

    @Test
    fun `real compiled debug apk can be analyzed patched and recompiled without failing`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val realApk = File("build/outputs/apk/debug/app-debug.apk").let {
            if (it.exists()) it else File("app/build/outputs/apk/debug/app-debug.apk")
        }
        assertTrue("Expected real debug APK at ${realApk.absolutePath}", realApk.exists())

        val tempDir = File(context.cacheDir, "real_apk_test_${System.currentTimeMillis()}").apply { mkdirs() }
        val outApk = File(tempDir, "real_modded.apk")

        val analyzer = ApkAnalyzer(context)
        val analysis = analyzer.analyzeApk(realApk, tempDir)
        assertEquals("com.aistudio.modforge.vxqrkt", analysis.packageName)
        assertEquals(ModdabilityStatus.MODDABLE, analysis.moddability.status)
        assertTrue(analysis.entries.isNotEmpty())

        val patches = listOf(
            ModPatchEntity(
                id = 10L,
                projectId = 1L,
                title = "Identidad Mod Real",
                description = "Cambia nombre y versión en AndroidManifest.xml real",
                type = PatchType.MANIFEST_OVERRIDE,
                targetEntryPath = "AndroidManifest.xml",
                textPayload = """{"appLabel":"ModForge Pro","packageName":"com.aistudio.modforge.modded","versionName":"2.0-MOD"}"""
            ),
            ModPatchEntity(
                id = 11L,
                projectId = 1L,
                title = "Inject Mod Asset",
                description = "Add custom mod metadata",
                type = PatchType.ADD_FILE,
                targetEntryPath = "assets/mod_info.json",
                localPayloadPath = File(tempDir, "mod_info.json").apply {
                    writeText("""{"moddedBy":"ModForge"}""")
                }.absolutePath
            )
        )

        val signer = ApkSignerAndBuilder(context)
        val result = signer.buildAndSignApk(
            baseApk = realApk,
            outputApk = outApk,
            patches = patches,
            onLog = {}
        )

        assertTrue(outApk.exists() && outApk.length() > 100_000L)
        assertEquals(2, result.appliedPatchesCount)

        ZipFile(outApk).use { zip ->
            val manifestBytes = zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes()
            val parsed = AxmlParser.parse(manifestBytes)
            assertEquals("com.aistudio.modforge.modded", parsed.packageName)
            assertEquals("2.0-MOD", parsed.versionName)
            assertEquals("ModForge Pro", parsed.appLabelRaw)
            assertTrue(zip.getEntry("assets/mod_info.json") != null)
            assertTrue(zip.getEntry("META-INF/MANIFEST.MF") != null)
            assertTrue(zip.getEntry("META-INF/CERT.SF") != null)
            assertTrue(zip.getEntry("META-INF/CERT.RSA") != null)
        }

        tempDir.deleteRecursively()
    }

    @Test
    fun `sandbox apk generation manifest override patching and v1 v2 signing succeed`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_engine_${System.currentTimeMillis()}").apply { mkdirs() }
        val baseApk = File(tempDir, "base.apk")
        val outApk = File(tempDir, "modded.apk")

        SandboxApkGenerator.generateSandboxApk(baseApk)
        assertTrue(baseApk.exists() && baseApk.length() > 0L)

        val analyzer = ApkAnalyzer(context)
        val analysis = analyzer.analyzeApk(baseApk, tempDir)
        assertEquals("com.sandbox.pixelquest", analysis.packageName)
        assertEquals(ModdabilityStatus.MODDABLE, analysis.moddability.status)
        assertTrue(analysis.manifestAnalysis.formattedXml.contains("com.sandbox.pixelquest"))
        assertTrue(analysis.entries.any { it.path == "assets/game_config.json" })

        val patches = listOf(
            ModPatchEntity(
                id = 1L,
                projectId = 1L,
                title = "Boost Coins",
                description = "Increase starting coins",
                type = PatchType.EDIT_TEXT,
                targetEntryPath = "assets/game_config.json",
                textPayload = """{"startingCoins": 99999}"""
            ),
            ModPatchEntity(
                id = 2L,
                projectId = 1L,
                title = "GodMode Byte Patch",
                description = "Patch libpixelquest.so",
                type = PatchType.HEX_BYTES,
                targetEntryPath = "lib/arm64-v8a/libpixelquest.so",
                hexOffset = 109L,
                hexReplacement = "31"
            ),
            ModPatchEntity(
                id = 3L,
                projectId = 1L,
                title = "Identidad Mod",
                description = "Override AXML label, package and version",
                type = PatchType.MANIFEST_OVERRIDE,
                targetEntryPath = "AndroidManifest.xml",
                textPayload = """{"appLabel":"PixelQuest Modded","packageName":"com.modded.pixelquest","versionName":"9.9-MOD"}"""
            )
        )

        val signer = ApkSignerAndBuilder(context)
        val buildRes = signer.buildAndSignApk(
            baseApk = baseApk,
            outputApk = outApk,
            patches = patches,
            onLog = {}
        )

        assertTrue(outApk.exists() && outApk.length() > 0L)
        assertEquals(3, buildRes.appliedPatchesCount)

        ZipFile(outApk).use { zip ->
            assertTrue(zip.getEntry("META-INF/MANIFEST.MF") != null)
            assertTrue(zip.getEntry("META-INF/CERT.SF") != null)
            assertTrue(zip.getEntry("META-INF/CERT.RSA") != null)
            val cfg = zip.getInputStream(zip.getEntry("assets/game_config.json")).bufferedReader().readText()
            assertTrue(cfg.contains("99999"))

            val patchedManifestBytes = zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes()
            val parsedManifest = AxmlParser.parse(patchedManifestBytes)
            assertEquals("com.modded.pixelquest", parsedManifest.packageName)
            assertEquals("9.9-MOD", parsedManifest.versionName)
            assertEquals("PixelQuest Modded", parsedManifest.appLabelRaw)
        }

        val apkBytes = outApk.readBytes()
        val magic = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
        val hasV2Magic = apkBytes.indices.any { i ->
            i + magic.size <= apkBytes.size &&
                magic.indices.all { j -> apkBytes[i + j] == magic[j] }
        }
        assertTrue("Expected APK Sig Block 42 magic", hasV2Magic)

        val json = ModRecipeSerializer.exportRecipeJson("Test", "com.sandbox.pixelquest", "1.4.2", patches)
        val imported = ModRecipeSerializer.importRecipeJson(json, 99L, File(tempDir, "imported"))
        assertEquals(3, imported.size)

        val scanner = InstalledAppsScanner(context)
        val protectedReport = scanner.evaluateApkFile(
            apkFile = baseApk,
            entryPaths = listOf("AndroidManifest.xml", "classes.dex", "lib/arm64-v8a/libpairipcore.so"),
            hasManifest = true
        )
        assertEquals(ModdabilityStatus.NOT_MODDABLE, protectedReport.status)

        val splitReport = scanner.evaluateApkFile(
            apkFile = baseApk,
            entryPaths = listOf("res/drawable/icon.png"),
            hasManifest = false
        )
        assertEquals(ModdabilityStatus.NOT_MODDABLE, splitReport.status)

        tempDir.deleteRecursively()
    }
}
