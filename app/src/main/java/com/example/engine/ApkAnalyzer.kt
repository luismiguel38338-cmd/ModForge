package com.example.engine

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class ApkAnalyzer(private val context: Context) {

    private val scanner = InstalledAppsScanner(context)

    suspend fun copyApkFromUri(uri: Uri, targetFile: File): Boolean = withContext(Dispatchers.IO) {
        targetFile.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(targetFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
            true
        } ?: false
    }

    suspend fun copyApkFromPath(sourcePath: String, targetFile: File): Boolean = withContext(Dispatchers.IO) {
        val src = File(sourcePath)
        if (!src.exists() || !src.canRead()) return@withContext false
        targetFile.parentFile?.mkdirs()
        FileInputStream(src).use { input ->
            FileOutputStream(targetFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        true
    }

    suspend fun analyzeApk(
        apkFile: File,
        workspaceDir: File,
        extraUnmoddableReasons: List<String> = emptyList()
    ): ApkAnalysisResult = withContext(Dispatchers.IO) {
        val entries = mutableListOf<ApkEntryItem>()
        var manifestBytes: ByteArray? = null
        var dexCount = 0
        val abis = linkedSetOf<String>()
        var hasCert = false
        var hasFlutter = false
        var hasUnity = false
        var hasReactNative = false
        var hasGodot = false
        var hasCocos = false
        var hasCordova = false

        ZipFile(apkFile).use { zip ->
            val enumEntries = zip.entries()
            while (enumEntries.hasMoreElements()) {
                val entry = enumEntries.nextElement()
                if (entry.isDirectory) continue
                val path = entry.name
                val name = path.substringAfterLast('/')
                val directory = path.substringBeforeLast('/', "")

                if (path == "AndroidManifest.xml") {
                    manifestBytes = zip.getInputStream(entry).use { it.readBytes() }
                }
                if (path.matches(Regex("""classes\d*\.dex"""))) {
                    dexCount++
                }
                if (path.startsWith("lib/")) {
                    val abi = path.removePrefix("lib/").substringBefore('/')
                    if (abi.isNotBlank() && abi != path) abis.add(abi)
                }
                if (path.startsWith("META-INF/") &&
                    (path.endsWith(".RSA") || path.endsWith(".DSA") || path.endsWith(".EC"))
                ) {
                    hasCert = true
                }
                when {
                    path.contains("libflutter.so") || path.contains("flutter_assets/") -> hasFlutter = true
                    path.contains("libunity.so") || path.contains("libil2cpp.so") || path.contains("assets/bin/Data/") -> hasUnity = true
                    path.endsWith("index.android.bundle") -> hasReactNative = true
                    path.contains("libgodot_android.so") -> hasGodot = true
                    path.contains("libcocos") -> hasCocos = true
                    path.startsWith("assets/www/") -> hasCordova = true
                }

                val lower = name.lowercase()
                val isImage = lower.endsWith(".png") || lower.endsWith(".jpg") ||
                    lower.endsWith(".jpeg") || lower.endsWith(".webp")
                val isText = lower.endsWith(".json") || lower.endsWith(".txt") ||
                    lower.endsWith(".cfg") || lower.endsWith(".ini") ||
                    lower.endsWith(".properties") || lower.endsWith(".html") ||
                    lower.endsWith(".css") || lower.endsWith(".js") ||
                    lower.endsWith(".lua") || lower.endsWith(".glsl") ||
                    lower.endsWith(".frag") || lower.endsWith(".vert")
                val category = when {
                    path == "AndroidManifest.xml" -> EntryCategory.MANIFEST
                    path.startsWith("assets/") -> EntryCategory.ASSETS
                    path.startsWith("res/") || path == "resources.arsc" -> EntryCategory.RESOURCES
                    path.endsWith(".dex") || path.startsWith("lib/") -> EntryCategory.CODE
                    path.startsWith("META-INF/") -> EntryCategory.META
                    else -> EntryCategory.RESOURCES
                }

                entries.add(
                    ApkEntryItem(
                        path = path,
                        name = name,
                        directory = directory,
                        compressedSize = entry.compressedSize.coerceAtLeast(0L),
                        uncompressedSize = entry.size.coerceAtLeast(0L),
                        crc = entry.crc,
                        isStored = entry.method == ZipEntry.STORED,
                        category = category,
                        isImage = isImage,
                        isText = isText,
                        isBinary = !isImage && !isText
                    )
                )
            }
        }

        val manifestAnalysis = manifestBytes?.let { AxmlParser.parse(it) }
            ?: ManifestAnalysis(
                packageName = "",
                versionName = "1.0",
                versionCode = 1L,
                minSdk = null,
                targetSdk = null,
                appLabelRaw = "",
                debuggable = false,
                allowBackup = true,
                permissions = emptyList(),
                activities = emptyList(),
                services = emptyList(),
                receivers = emptyList(),
                providers = emptyList(),
                formattedXml = "<!-- No se encontró AndroidManifest.xml -->"
            )

        val pm = context.packageManager
        val pkgInfo = getArchiveInfoCompat(pm, apkFile.absolutePath)
        var appLabel = manifestAnalysis.appLabelRaw.ifBlank {
            manifestAnalysis.packageName.ifBlank { apkFile.nameWithoutExtension }
        }
        var pkgName = manifestAnalysis.packageName
        var verName = manifestAnalysis.versionName
        var verCode = manifestAnalysis.versionCode
        var minSdk = manifestAnalysis.minSdk ?: 24
        var targetSdk = manifestAnalysis.targetSdk ?: 35
        var savedIconPath: String? = null

        if (pkgInfo != null) {
            pkgName = pkgInfo.packageName ?: pkgName
            verName = pkgInfo.versionName ?: verName
            verCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            pkgInfo.applicationInfo?.let { appInfo ->
                appInfo.sourceDir = apkFile.absolutePath
                appInfo.publicSourceDir = apkFile.absolutePath
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    minSdk = appInfo.minSdkVersion
                }
                targetSdk = appInfo.targetSdkVersion
                runCatching {
                    val loadedLabel = appInfo.loadLabel(pm).toString()
                    if (loadedLabel.isNotBlank() && loadedLabel != pkgName) {
                        appLabel = loadedLabel
                    }
                }
                runCatching {
                    val drawable = appInfo.loadIcon(pm)
                    val iconFile = File(workspaceDir, "app_icon.png")
                    saveDrawableToPng(drawable, iconFile)
                    if (iconFile.exists() && iconFile.length() > 0L) {
                        savedIconPath = iconFile.absolutePath
                    }
                }
            }
        }

        if (savedIconPath == null) {
            val fallbackIconEntry = entries
                .filter { it.isImage && (it.name.contains("launcher") || it.name.contains("logo") || it.name.contains("icon")) }
                .maxByOrNull { it.uncompressedSize }
            if (fallbackIconEntry != null) {
                ZipFile(apkFile).use { zip ->
                    zip.getEntry(fallbackIconEntry.path)?.let { ze ->
                        val iconFile = File(workspaceDir, "app_icon.png")
                        zip.getInputStream(ze).use { input ->
                            FileOutputStream(iconFile).use { out -> input.copyTo(out) }
                        }
                        savedIconPath = iconFile.absolutePath
                    }
                }
            }
        }

        val detectedEngine = when {
            hasUnity -> EngineType.UNITY_IL2CPP
            hasFlutter -> EngineType.FLUTTER
            hasReactNative -> EngineType.REACT_NATIVE
            hasGodot -> EngineType.GODOT
            hasCocos -> EngineType.COCOS2D
            hasCordova -> EngineType.CORDOVA_WEB
            else -> EngineType.ANDROID_NATIVE
        }

        val baseModdability = scanner.evaluateApkFile(
            apkFile = apkFile,
            entryPaths = entries.map { it.path },
            hasManifest = manifestBytes != null
        )
        val combinedModdability = if (extraUnmoddableReasons.isEmpty()) {
            baseModdability
        } else {
            val merged = (extraUnmoddableReasons + if (baseModdability.status == ModdabilityStatus.NOT_MODDABLE) baseModdability.reasons else emptyList()).distinct()
            ModdabilityReport(
                status = ModdabilityStatus.NOT_MODDABLE,
                headline = "No se puede crear mod para esta app",
                reasons = merged
            )
        }

        ApkAnalysisResult(
            packageName = pkgName.ifBlank { "com.unknown.app" },
            appLabel = appLabel.ifBlank { pkgName.ifBlank { apkFile.nameWithoutExtension } },
            versionName = verName,
            versionCode = verCode,
            minSdk = minSdk,
            targetSdk = targetSdk,
            fileSizeBytes = apkFile.length(),
            dexCount = dexCount,
            entryCount = entries.size,
            engineType = detectedEngine,
            abis = abis.toList(),
            isSigned = hasCert,
            iconPath = savedIconPath,
            manifestAnalysis = manifestAnalysis,
            moddability = combinedModdability,
            entries = entries.sortedBy { it.path }
        )
    }

    suspend fun readEntryBytes(apkFile: File, entryPath: String, maxBytes: Int = 512 * 1024): ByteArray =
        withContext(Dispatchers.IO) {
            ZipFile(apkFile).use { zip ->
                val entry = zip.getEntry(entryPath) ?: return@use ByteArray(0)
                zip.getInputStream(entry).use { input ->
                    val buffer = ByteArray(maxBytes.coerceAtMost(entry.size.toInt().coerceAtLeast(maxBytes)))
                    var total = 0
                    while (total < buffer.size) {
                        val read = input.read(buffer, total, buffer.size - total)
                        if (read <= 0) break
                        total += read
                    }
                    buffer.copyOf(total)
                }
            }
        }

    suspend fun readEntryText(apkFile: File, entryPath: String): String =
        withContext(Dispatchers.IO) {
            val bytes = readEntryBytes(apkFile, entryPath, maxBytes = 256 * 1024)
            bytes.toString(StandardCharsets.UTF_8)
        }

    suspend fun extractEntryToCache(apkFile: File, entryPath: String, outFile: File): File? =
        withContext(Dispatchers.IO) {
            outFile.parentFile?.mkdirs()
            ZipFile(apkFile).use { zip ->
                val entry = zip.getEntry(entryPath) ?: return@use null
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(outFile).use { out -> input.copyTo(out) }
                }
                outFile
            }
        }

    fun formatHexRows(bytes: ByteArray, startOffset: Long = 0L, bytesPerRow: Int = 8): List<HexRow> {
        val rows = ArrayList<HexRow>((bytes.size / bytesPerRow) + 1)
        var i = 0
        while (i < bytes.size) {
            val end = (i + bytesPerRow).coerceAtMost(bytes.size)
            val hexList = ArrayList<String>(bytesPerRow)
            val ascii = StringBuilder(bytesPerRow)
            for (j in i until end) {
                val b = bytes[j].toInt() and 0xFF
                hexList.add(String.format("%02X", b))
                ascii.append(if (b in 32..126) b.toChar() else '.')
            }
            rows.add(HexRow(offset = startOffset + i, hexBytes = hexList, ascii = ascii.toString()))
            i += bytesPerRow
        }
        return rows
    }

    fun searchHexPattern(bytes: ByteArray, queryHexOrAscii: String): List<HexSearchHit> {
        val trimmed = queryHexOrAscii.trim()
        if (trimmed.isEmpty()) return emptyList()

        val cleanedHex = trimmed.replace(" ", "").replace("0x", "", ignoreCase = true)
        val pattern: ByteArray = if (cleanedHex.length >= 2 && cleanedHex.length % 2 == 0 &&
            cleanedHex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        ) {
            ByteArray(cleanedHex.length / 2) { idx ->
                cleanedHex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        } else {
            trimmed.toByteArray(StandardCharsets.UTF_8)
        }

        if (pattern.isEmpty() || pattern.size > bytes.size) return emptyList()
        val hits = mutableListOf<HexSearchHit>()
        for (i in 0..(bytes.size - pattern.size)) {
            var match = true
            for (j in pattern.indices) {
                if (bytes[i + j] != pattern[j]) {
                    match = false
                    break
                }
            }
            if (match) {
                val previewLen = 12.coerceAtMost(bytes.size - i)
                val preview = (0 until previewLen).joinToString(" ") {
                    String.format("%02X", bytes[i + it].toInt() and 0xFF)
                }
                hits.add(HexSearchHit(offset = i.toLong(), previewHex = preview))
                if (hits.size >= 40) break
            }
        }
        return hits
    }

    @Suppress("DEPRECATION")
    private fun getArchiveInfoCompat(pm: PackageManager, path: String): PackageInfo? {
        val flags = PackageManager.GET_ACTIVITIES or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or
            PackageManager.GET_PERMISSIONS
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageArchiveInfo(path, flags)
        }
    }

    private fun saveDrawableToPng(drawable: Drawable, outFile: File) {
        val bitmap = if (drawable is BitmapDrawable && drawable.bitmap != null) {
            drawable.bitmap
        } else {
            val w = drawable.intrinsicWidth.coerceAtLeast(128)
            val h = drawable.intrinsicHeight.coerceAtLeast(128)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
            }
        }
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
}
