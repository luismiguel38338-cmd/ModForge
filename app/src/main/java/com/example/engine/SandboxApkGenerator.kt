package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates a self-contained, valid Sandbox APK archive so users can immediately test
 * AXML inspection, JSON/config modding, image replacement, hex binary patching, and v1+v2 signing.
 */
object SandboxApkGenerator {

    suspend fun generateSandboxApk(targetFile: File): File = withContext(Dispatchers.IO) {
        targetFile.parentFile?.mkdirs()

        val manifestBytes = AxmlParser.buildMinimalSandboxManifestAxml(
            packageName = "com.sandbox.pixelquest",
            versionName = "1.4.2-demo",
            versionCode = 142,
            minSdk = 24,
            targetSdk = 35
        )

        val gameConfigJson = """
            {
              "gameTitle": "PixelQuest Sandbox",
              "difficulty": "normal",
              "startingCoins": 250,
              "playerSpeedMultiplier": 1.0,
              "unlockAllSkins": false,
              "theme": {
                "primaryHex": "#00E5FF",
                "accentHex": "#FF9E00",
                "darkModeDefault": true
              },
              "hud": {
                "showFpsCounter": false,
                "compactControls": false
              }
            }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val localizationJson = """
            {
              "welcome_banner": "Bienvenido a PixelQuest",
              "play_button": "JUGAR AHORA",
              "shop_title": "Tienda de Mejoras",
              "mod_watermark": "Versión Original Sandbox"
            }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val shaderSource = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform float uGlowIntensity;
            void main() {
                gl_FragColor = vec4(0.0, 0.9 * uGlowIntensity, 1.0, 1.0);
            }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        // Minimal ELF-like + config binary blob for Hex Patcher testing
        val sampleLibBytes = ByteArray(512).apply {
            // ELF magic header
            this[0] = 0x7F; this[1] = 'E'.code.toByte(); this[2] = 'L'.code.toByte(); this[3] = 'F'.code.toByte()
            this[4] = 2; this[5] = 1; this[6] = 1
            val marker = "PIXELQUEST_CFG_V1:SPEED=100;COINS=250;GODMODE=0;".toByteArray(StandardCharsets.US_ASCII)
            System.arraycopy(marker, 0, this, 64, marker.size)
        }

        // Minimal DEX magic header placeholder for realistic structure inspection
        val dexHeader = ByteArray(112).apply {
            val magic = "dex\n035\u0000".toByteArray(StandardCharsets.US_ASCII)
            System.arraycopy(magic, 0, this, 0, magic.size)
        }

        // Minimal valid ARSC table header
        val arscStub = byteArrayOf(0x02, 0x00, 0x0C, 0x00, 0x0C, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)

        val iconPng = renderSamplePng(256, 256, isBanner = false)
        val bannerPng = renderSamplePng(640, 320, isBanner = true)

        ZipOutputStream(FileOutputStream(targetFile)).use { zos ->
            writeDeflated(zos, "AndroidManifest.xml", manifestBytes)
            writeStoredAligned(zos, "resources.arsc", arscStub, currentOffset = 0L)
            writeDeflated(zos, "classes.dex", dexHeader)
            writeDeflated(zos, "assets/game_config.json", gameConfigJson)
            writeDeflated(zos, "assets/localization_es.json", localizationJson)
            writeDeflated(zos, "assets/shaders/glow.frag", shaderSource)
            writeDeflated(zos, "res/drawable/ic_launcher_sandbox.png", iconPng)
            writeDeflated(zos, "res/drawable/banner_menu.png", bannerPng)
            writeDeflated(zos, "lib/arm64-v8a/libpixelquest.so", sampleLibBytes)
        }

        targetFile
    }

    private fun writeDeflated(zos: ZipOutputStream, name: String, data: ByteArray) {
        val entry = ZipEntry(name).apply { method = ZipEntry.DEFLATED }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    private fun writeStoredAligned(zos: ZipOutputStream, name: String, data: ByteArray, currentOffset: Long) {
        val crc = CRC32().apply { update(data) }.value
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = data.size.toLong()
            this.crc = crc
            if (currentOffset >= 0) {
                extra = ByteArray(0)
            }
        }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    private fun renderSamplePng(width: Int, height: Int, isBanner: Boolean): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#0D1520"))

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
            style = Paint.Style.STROKE
            strokeWidth = if (isBanner) 8f else 10f
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF9E00")
            style = Paint.Style.FILL
        }

        if (isBanner) {
            canvas.drawRoundRect(RectF(24f, 24f, width - 24f, height - 24f), 28f, 28f, accentPaint)
            canvas.drawCircle(width * 0.25f, height * 0.5f, 56f, fillPaint)
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 42f
                isFakeBoldText = true
            }
            canvas.drawText("PIXELQUEST", width * 0.38f, height * 0.47f, textPaint)
            textPaint.textSize = 24f
            textPaint.color = Color.parseColor("#00E5FF")
            canvas.drawText("SANDBOX DEMO APK", width * 0.38f, height * 0.62f, textPaint)
        } else {
            canvas.drawRoundRect(RectF(28f, 28f, width - 28f, height - 28f), 48f, 48f, accentPaint)
            canvas.drawCircle(width / 2f, height / 2f, 56f, fillPaint)
        }

        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }
}
