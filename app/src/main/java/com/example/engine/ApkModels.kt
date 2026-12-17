package com.example.engine

enum class EngineType(
    val displayName: String,
    val badgeCode: String,
    val modTips: List<String>
) {
    ANDROID_NATIVE(
        displayName = "Android Nativo (Kotlin/Java)",
        badgeCode = "NATIVE",
        modTips = listOf(
            "Edita nombre de la app, versión y flags en AndroidManifest.xml (AXML)",
            "Reemplaza iconos, imágenes y drawables en res/ sin recompilar DEX",
            "Edita archivos JSON, XML o HTML dentro de assets/"
        )
    ),
    UNITY_IL2CPP(
        displayName = "Unity Engine (IL2CPP / Mono)",
        badgeCode = "UNITY",
        modTips = listOf(
            "Busca archivos de configuración o texturas en assets/bin/Data/",
            "Usa el visor Hex para parchear libil2cpp.so o global-metadata.dat",
            "Personaliza nombre de la app, iconos y pantallas de carga"
        )
    ),
    FLUTTER(
        displayName = "Flutter (Dart AOT)",
        badgeCode = "FLUTTER",
        modTips = listOf(
            "Explora assets/flutter_assets/ para modificar fuentes, JSON e imágenes",
            "Reemplaza AssetManifest.json o assets gráficos al instante",
            "Inspecciona libapp.so en el editor hexadecimal"
        )
    ),
    REACT_NATIVE(
        displayName = "React Native (JS Bundle)",
        badgeCode = "RN-JS",
        modTips = listOf(
            "Edita o reemplaza assets/index.android.bundle directamente",
            "Modifica recursos estáticos y configuraciones en res/raw/",
            "Personaliza nombre, iconos y pantalla de inicio"
        )
    ),
    GODOT(
        displayName = "Godot Engine",
        badgeCode = "GODOT",
        modTips = listOf(
            "Inspecciona archivos .pck o configuraciones dentro de assets/",
            "Aplica parches hexadecimales o reemplaza recursos gráficos"
        )
    ),
    COCOS2D(
        displayName = "Cocos2d-x",
        badgeCode = "COCOS",
        modTips = listOf(
            "Edita scripts Lua/JS, JSON de niveles y sprites en assets/",
            "Reemplaza texturas PNG/WebP conservando dimensiones"
        )
    ),
    CORDOVA_WEB(
        displayName = "WebView / Híbrida",
        badgeCode = "WEB",
        modTips = listOf(
            "Edita archivos HTML, CSS y JavaScript dentro de assets/www/",
            "Inyecta estilos personalizados o temas oscuros en CSS"
        )
    )
}

enum class ModdabilityStatus(val label: String) {
    MODDABLE("Modificable"),
    NOT_MODDABLE("No modificable")
}

data class ModdabilityReport(
    val status: ModdabilityStatus,
    val headline: String,
    val reasons: List<String>
)

data class InstalledAppCandidate(
    val packageName: String,
    val appLabel: String,
    val versionName: String,
    val sourceApkPath: String,
    val fileSizeBytes: Long,
    val isSystemApp: Boolean,
    val isSplitBundle: Boolean,
    val cachedIconPath: String?,
    val moddability: ModdabilityReport
)

enum class EntryCategory(val label: String) {
    ALL("Todos"),
    ASSETS("Assets"),
    RESOURCES("Recursos"),
    CODE("DEX / Libs"),
    MANIFEST("Manifiesto"),
    META("Firma / Meta")
}

data class ApkEntryItem(
    val path: String,
    val name: String,
    val directory: String,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val crc: Long,
    val isStored: Boolean,
    val category: EntryCategory,
    val isImage: Boolean,
    val isText: Boolean,
    val isBinary: Boolean
)

data class ManifestAnalysis(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int?,
    val targetSdk: Int?,
    val appLabelRaw: String,
    val debuggable: Boolean,
    val allowBackup: Boolean,
    val permissions: List<String>,
    val activities: List<String>,
    val services: List<String>,
    val receivers: List<String>,
    val providers: List<String>,
    val formattedXml: String
)

data class ApkAnalysisResult(
    val packageName: String,
    val appLabel: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val fileSizeBytes: Long,
    val dexCount: Int,
    val entryCount: Int,
    val engineType: EngineType,
    val abis: List<String>,
    val isSigned: Boolean,
    val iconPath: String?,
    val manifestAnalysis: ManifestAnalysis,
    val moddability: ModdabilityReport,
    val entries: List<ApkEntryItem>
)

data class HexRow(
    val offset: Long,
    val hexBytes: List<String>,
    val ascii: String
)

data class HexSearchHit(
    val offset: Long,
    val previewHex: String
)

data class SigningIdentity(
    val commonName: String = "ModForge Studio",
    val organization: String = "Local Dev Signer",
    val sha256Fingerprint: String = ""
)

data class BuildLogEntry(
    val step: String,
    val detail: String,
    val isSuccess: Boolean = true
)

data class BuildOutputResult(
    val outputApkPath: String,
    val outputSizeBytes: Long,
    val appliedPatchesCount: Int,
    val signatureScheme: String,
    val sha256Digest: String,
    val logs: List<BuildLogEntry>
)
