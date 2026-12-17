package com.example.engine

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

/**
 * Discovers launcher apps via Play-compliant <queries> (ACTION_MAIN + CATEGORY_LAUNCHER)
 * and evaluates whether each APK can be reliably modded or must show a red incompatibility alert.
 */
class InstalledAppsScanner(private val context: Context) {

    private val knownProtectors = listOf(
        "libpairipcore.so" to "Protección Google Play Pairip (integridad nativa)",
        "libjiagu" to "Packer/Ofuscación Qihoo 360 (libjiagu)",
        "libDexHelper" to "Packer/Cifrado Bangcle (libDexHelper)",
        "libshell" to "Packer/Protección Tencent Legu (libshell)",
        "libexec.so" to "Packer nativo protegido (libexec)",
        "libtup.so" to "Packer nativo protegido (libtup)",
        "libnesec.so" to "Protección anti-tamper NetEase",
        "libprotectClass" to "Cifrado de clases DEX protegido"
    )

    suspend fun scanInstalledLauncherApps(): List<InstalledAppCandidate> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        val iconCacheDir = File(context.cacheDir, "installed_icons").apply { mkdirs() }
        val seenPackages = mutableSetOf<String>()
        val candidates = mutableListOf<InstalledAppCandidate>()

        for (ri in resolved) {
            val appInfo = ri.activityInfo?.applicationInfo ?: continue
            val pkg = appInfo.packageName ?: continue
            if (pkg == context.packageName || !seenPackages.add(pkg)) continue

            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
            val versionName = runCatching {
                val pInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                pInfo.versionName ?: "1.0"
            }.getOrDefault("1.0")

            val sourcePath = appInfo.publicSourceDir ?: appInfo.sourceDir.orEmpty()
            val sourceFile = if (sourcePath.isNotBlank()) File(sourcePath) else null
            val isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val isSplitBundle = !appInfo.splitSourceDirs.isNullOrEmpty()
            val fileSize = sourceFile?.takeIf { it.exists() }?.length() ?: 0L

            val report = evaluateInstalledCandidate(
                sourceFile = sourceFile,
                isSystemApp = isSystemApp,
                isSplitBundle = isSplitBundle
            )

            val iconFile = File(iconCacheDir, "${pkg.replace('.', '_')}.png")
            if (!iconFile.exists()) {
                runCatching {
                    val drawable = appInfo.loadIcon(pm)
                    saveDrawable(drawable, iconFile)
                }
            }

            candidates.add(
                InstalledAppCandidate(
                    packageName = pkg,
                    appLabel = label,
                    versionName = versionName,
                    sourceApkPath = sourcePath,
                    fileSizeBytes = fileSize,
                    isSystemApp = isSystemApp,
                    isSplitBundle = isSplitBundle,
                    cachedIconPath = iconFile.takeIf { it.exists() && it.length() > 0L }?.absolutePath,
                    moddability = report
                )
            )
        }

        // Put moddable apps first, then alphabetical
        candidates.sortedWith(
            compareBy<InstalledAppCandidate> { it.moddability.status != ModdabilityStatus.MODDABLE }
                .thenBy { it.appLabel.lowercase() }
        )
    }

    private fun evaluateInstalledCandidate(
        sourceFile: File?,
        isSystemApp: Boolean,
        isSplitBundle: Boolean
    ): ModdabilityReport {
        val reasons = mutableListOf<String>()

        if (isSystemApp) {
            reasons.add("Aplicación protegida del sistema / partición de solo lectura.")
        }
        if (isSplitBundle) {
            reasons.add("Usa Split APKs (App Bundle dividido); recompilar solo base.apk rompería recursos o librerías.")
        }
        if (sourceFile == null || !sourceFile.exists() || !sourceFile.canRead()) {
            reasons.add("El archivo APK base no es legible desde almacenamiento.")
        } else if (!isSystemApp && !isSplitBundle) {
            // Quick lightweight ZIP check for packers / missing manifest
            val zipCheck = checkApkEntriesForProtection(sourceFile)
            reasons.addAll(zipCheck)
        }

        return if (reasons.isEmpty()) {
            ModdabilityReport(
                status = ModdabilityStatus.MODDABLE,
                headline = "APK único compatible para mods reales",
                reasons = listOf("Estructura APK estándar legible, modificable y re-firmable.")
            )
        } else {
            ModdabilityReport(
                status = ModdabilityStatus.NOT_MODDABLE,
                headline = "No se puede crear mod para esta app",
                reasons = reasons
            )
        }
    }

    fun evaluateApkFile(apkFile: File, entryPaths: List<String>, hasManifest: Boolean): ModdabilityReport {
        val reasons = mutableListOf<String>()
        if (!apkFile.exists() || !apkFile.canRead() || apkFile.length() < 64L) {
            reasons.add("El archivo APK está vacío o no se puede leer.")
        }
        if (!hasManifest) {
            reasons.add("No contiene AndroidManifest.xml (posible Split Config APK en lugar de APK base).")
        }
        val hasDex = entryPaths.any { it.endsWith(".dex") }
        val hasResources = entryPaths.any { it == "resources.arsc" || it.startsWith("res/") || it.startsWith("assets/") }
        if (!hasDex && !hasResources) {
            reasons.add("No contiene código DEX ni recursos modificables.")
        }
        for (path in entryPaths) {
            for ((sig, desc) in knownProtectors) {
                if (path.contains(sig, ignoreCase = true)) {
                    reasons.add(desc)
                }
            }
        }
        val distinctReasons = reasons.distinct()
        return if (distinctReasons.isEmpty()) {
            ModdabilityReport(
                status = ModdabilityStatus.MODDABLE,
                headline = "APK listo para modificar y compilar",
                reasons = listOf("Manifiesto, recursos y archivo ZIP válidos para parcheo v1+v2.")
            )
        } else {
            ModdabilityReport(
                status = ModdabilityStatus.NOT_MODDABLE,
                headline = "No se puede crear mod para esta app",
                reasons = distinctReasons
            )
        }
    }

    private fun checkApkEntriesForProtection(apkFile: File): List<String> {
        val issues = mutableListOf<String>()
        runCatching {
            ZipFile(apkFile).use { zip ->
                var hasManifest = false
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (name == "AndroidManifest.xml") hasManifest = true
                    for ((sig, desc) in knownProtectors) {
                        if (name.contains(sig, ignoreCase = true)) {
                            issues.add(desc)
                        }
                    }
                }
                if (!hasManifest) {
                    issues.add("Falta AndroidManifest.xml en el archivo APK.")
                }
            }
        }.onFailure {
            issues.add("Archivo APK cifrado o estructura ZIP protegida.")
        }
        return issues.distinct()
    }

    private fun saveDrawable(drawable: Drawable, outFile: File) {
        val bmp = if (drawable is BitmapDrawable && drawable.bitmap != null) {
            drawable.bitmap
        } else {
            val w = drawable.intrinsicWidth.coerceIn(64, 192)
            val h = drawable.intrinsicHeight.coerceIn(64, 192)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { canvasBmp ->
                val canvas = Canvas(canvasBmp)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
            }
        }
        FileOutputStream(outFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
    }
}
