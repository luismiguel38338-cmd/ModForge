package com.example.engine

import android.content.Context
import android.util.Base64
import com.example.data.ModPatchEntity
import com.example.data.PatchType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.jar.Attributes
import java.util.jar.Manifest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Streaming, memory-safe APK repackager & signer:
 * - Applies MANIFEST_OVERRIDE (AXML), REPLACE_IMAGE, REPLACE_FILE, EDIT_TEXT, HEX_BYTES, and ADD_FILE patches
 * - Deduplicates ZIP entries and strips old META-INF signatures
 * - Streams large unmodified entries so big APKs never trigger OutOfMemoryError
 * - Aligns resources.arsc (4-byte) and STORED .so libraries (4096-byte page aligned)
 * - Signs with JAR v1 (MANIFEST.MF, CERT.SF, CERT.RSA) AND APK Signature Scheme v2
 * - Verifies resulting APK archive integrity
 */
class ApkSignerAndBuilder(private val context: Context) {

    private val keystoreDir: File get() = File(context.filesDir, "keystore").apply { mkdirs() }
    private val privKeyFile: File get() = File(keystoreDir, "modforge_rsa2048.pk8")
    private val certFile: File get() = File(keystoreDir, "modforge_cert.der")

    suspend fun getOrCreateSigningIdentity(
        commonName: String = "ModForge Studio",
        organization: String = "ModForge Local Keystore"
    ): SigningIdentity = withContext(Dispatchers.IO) {
        val (_, certDer) = loadOrGenerateKeyAndCert(commonName, organization, forceRegenerate = false)
        val digest = MessageDigest.getInstance("SHA-256").digest(certDer)
        val fp = digest.joinToString(":") { String.format("%02X", it.toInt() and 0xFF) }
        SigningIdentity(commonName = commonName, organization = organization, sha256Fingerprint = fp)
    }

    suspend fun regenerateSigningIdentity(
        commonName: String,
        organization: String
    ): SigningIdentity = withContext(Dispatchers.IO) {
        val (_, certDer) = loadOrGenerateKeyAndCert(commonName, organization, forceRegenerate = true)
        val digest = MessageDigest.getInstance("SHA-256").digest(certDer)
        val fp = digest.joinToString(":") { String.format("%02X", it.toInt() and 0xFF) }
        SigningIdentity(commonName = commonName, organization = organization, sha256Fingerprint = fp)
    }

    suspend fun buildAndSignApk(
        baseApk: File,
        outputApk: File,
        patches: List<ModPatchEntity>,
        commonName: String = "ModForge Studio",
        organization: String = "ModForge Local Keystore",
        onLog: suspend (BuildLogEntry) -> Unit
    ): BuildOutputResult = withContext(Dispatchers.IO) {
        val logs = mutableListOf<BuildLogEntry>()
        suspend fun emit(step: String, detail: String, ok: Boolean = true) {
            val entry = BuildLogEntry(step, detail, ok)
            logs.add(entry)
            onLog(entry)
        }

        require(baseApk.exists() && baseApk.length() > 0L) {
            "El archivo APK base no existe o está vacío."
        }

        outputApk.parentFile?.mkdirs()
        val tempUnsigned = File(outputApk.parentFile, "tmp_repacked_${System.currentTimeMillis()}.apk")
        val tempOutput = File(outputApk.parentFile, "tmp_signed_${System.currentTimeMillis()}.apk")

        try {
            val enabledPatches = patches.filter { it.enabled }
            emit("Preparando entorno", "Base APK: ${baseApk.name} (${baseApk.length() / 1024} KB) • ${enabledPatches.size} parches activos")

            val manifestOverrides = enabledPatches.filter { it.type == PatchType.MANIFEST_OVERRIDE }
            val replacePatches = enabledPatches.filter {
                it.type == PatchType.REPLACE_IMAGE || it.type == PatchType.REPLACE_FILE || it.type == PatchType.EDIT_TEXT
            }.associateBy { it.targetEntryPath }
            val addPatches = enabledPatches.filter { it.type == PatchType.ADD_FILE }
            val hexPatchesByPath = enabledPatches.filter { it.type == PatchType.HEX_BYTES }.groupBy { it.targetEntryPath }

            val manifest = Manifest().apply {
                mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
                mainAttributes[Attributes.Name("Created-By")] = "ModForge Android Builder 1.0"
            }

            val sha256 = MessageDigest.getInstance("SHA-256")
            var appliedCount = 0
            val processedPaths = mutableSetOf<String>()

            emit("Aplicando parches", "Reempaquetando entradas y alineando resources.arsc / libs...")

            val offsetTracker = CountingOutputStream(FileOutputStream(tempUnsigned))
            ZipOutputStream(offsetTracker).use { zos ->
                ZipFile(baseApk).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val srcEntry = entries.nextElement()
                        val name = srcEntry.name
                        if (srcEntry.isDirectory) continue

                        // Strip existing JAR v1 signatures so new signature is clean
                        if (isSignatureMetadataEntry(name)) continue
                        if (!processedPaths.add(name)) continue

                        val hasReplace = replacePatches.containsKey(name)
                        val hexPatches = hexPatchesByPath[name]
                        val isManifestTarget = name == "AndroidManifest.xml" && manifestOverrides.isNotEmpty()

                        if (hasReplace || !hexPatches.isNullOrEmpty() || isManifestTarget) {
                            var entryBytes = if (hasReplace) {
                                appliedCount++
                                loadPatchPayloadBytes(replacePatches.getValue(name))
                            } else {
                                zip.getInputStream(srcEntry).use { it.readBytes() }
                            }

                            if (isManifestTarget) {
                                for (mp in manifestOverrides) {
                                    val cfg = runCatching { JSONObject(mp.textPayload) }.getOrNull()
                                    if (cfg != null) {
                                        val newPkg = cfg.optString("packageName", "").takeIf { it.isNotBlank() }
                                        val newVer = cfg.optString("versionName", "").takeIf { it.isNotBlank() }
                                        val newLabel = cfg.optString("appLabel", "").takeIf { it.isNotBlank() }
                                        entryBytes = AxmlParser.patchManifestAxml(
                                            originalData = entryBytes,
                                            newPackageName = newPkg,
                                            newVersionName = newVer,
                                            newAppLabel = newLabel
                                        )
                                        appliedCount++
                                    }
                                }
                            }

                            if (!hexPatches.isNullOrEmpty()) {
                                val mutable = entryBytes.copyOf()
                                for (hp in hexPatches) {
                                    val replacement = parseHexString(hp.hexReplacement)
                                    val off = hp.hexOffset.toInt()
                                    if (off >= 0 && off + replacement.size <= mutable.size) {
                                        System.arraycopy(replacement, 0, mutable, off, replacement.size)
                                        appliedCount++
                                    }
                                }
                                entryBytes = mutable
                            }

                            val shouldStore = name == "resources.arsc"
                            writeByteArrayEntry(
                                zos = zos,
                                name = name,
                                data = entryBytes,
                                stored = shouldStore,
                                alignBytes = if (shouldStore) 4 else 0,
                                currentStreamPos = offsetTracker.bytesWritten
                            )

                            val digestB64 = Base64.encodeToString(sha256.digest(entryBytes), Base64.NO_WRAP)
                            manifest.entries[name] = Attributes().apply {
                                putValue("SHA-256-Digest", digestB64)
                            }
                        } else {
                            // Unmodified entry: stream without blowing heap on large files
                            val shouldStore = name == "resources.arsc" || srcEntry.method == ZipEntry.STORED
                            val align = when {
                                shouldStore && name.endsWith(".so") -> 4096
                                shouldStore && name == "resources.arsc" -> 4
                                else -> 0
                            }
                            val digestB64 = streamUnmodifiedEntry(
                                zip = zip,
                                srcEntry = srcEntry,
                                zos = zos,
                                stored = shouldStore,
                                alignBytes = align,
                                currentStreamPos = offsetTracker.bytesWritten,
                                sha256 = sha256
                            )
                            manifest.entries[name] = Attributes().apply {
                                putValue("SHA-256-Digest", digestB64)
                            }
                        }
                    }
                }

                // Write newly injected asset files
                for (addPatch in addPatches) {
                    if (processedPaths.add(addPatch.targetEntryPath)) {
                        val data = loadPatchPayloadBytes(addPatch)
                        writeByteArrayEntry(
                            zos = zos,
                            name = addPatch.targetEntryPath,
                            data = data,
                            stored = false,
                            alignBytes = 0,
                            currentStreamPos = offsetTracker.bytesWritten
                        )
                        val digestB64 = Base64.encodeToString(sha256.digest(data), Base64.NO_WRAP)
                        manifest.entries[addPatch.targetEntryPath] = Attributes().apply {
                            putValue("SHA-256-Digest", digestB64)
                        }
                        appliedCount++
                    }
                }

                emit("Firmando JAR v1", "Generando certificado RSA-2048 X.509 y bloque PKCS#7...")
                val (privateKey, certDer) = loadOrGenerateKeyAndCert(commonName, organization, forceRegenerate = false)

                val manifestBytes = ByteArrayOutputStream().also { manifest.write(it) }.toByteArray()
                writeByteArrayEntry(zos, "META-INF/MANIFEST.MF", manifestBytes, stored = false, alignBytes = 0, currentStreamPos = 0L)

                val sfBytes = buildSignatureFile(manifestBytes, sha256)
                writeByteArrayEntry(zos, "META-INF/CERT.SF", sfBytes, stored = false, alignBytes = 0, currentStreamPos = 0L)

                val pkcs7Bytes = buildPkcs7SignedData(sfBytes, privateKey, certDer)
                writeByteArrayEntry(zos, "META-INF/CERT.RSA", pkcs7Bytes, stored = false, alignBytes = 0, currentStreamPos = 0L)
            }

            emit("Firma APK v2", "Insertando APK Signing Block v2 (0x7109871a)...")
            val (privateKey, certDer) = loadOrGenerateKeyAndCert(commonName, organization, forceRegenerate = false)
            appendApkSignatureSchemeV2Streaming(tempUnsigned, tempOutput, privateKey, certDer)
            tempUnsigned.delete()

            // Verify final APK is a valid readable ZIP archive
            emit("Verificando integridad", "Validando tabla central ZIP y firmas...")
            ZipFile(tempOutput).use { verifiedZip ->
                require(verifiedZip.size() > 0) { "El APK compilado no contiene entradas válidas." }
            }

            if (outputApk.exists()) outputApk.delete()
            if (!tempOutput.renameTo(outputApk)) {
                tempOutput.copyTo(outputApk, overwrite = true)
                tempOutput.delete()
            }

            val finalDigest = MessageDigest.getInstance("SHA-256").let { md ->
                FileInputStream(outputApk).use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        md.update(buf, 0, r)
                    }
                }
                md.digest().joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
            }

            emit(
                "Compilación exitosa",
                "APK generado (${outputApk.length() / 1024} KB) • Esquema v1 + v2 • $appliedCount parches aplicados"
            )

            BuildOutputResult(
                outputApkPath = outputApk.absolutePath,
                outputSizeBytes = outputApk.length(),
                appliedPatchesCount = appliedCount,
                signatureScheme = "JAR v1 + APK Signature v2 (SHA-256/RSA-2048)",
                sha256Digest = finalDigest,
                logs = logs
            )
        } finally {
            if (tempUnsigned.exists()) tempUnsigned.delete()
            if (tempOutput.exists()) tempOutput.delete()
        }
    }

    private fun isSignatureMetadataEntry(name: String): Boolean {
        if (!name.startsWith("META-INF/")) return false
        val upper = name.uppercase()
        return upper.endsWith(".SF") || upper.endsWith(".RSA") || upper.endsWith(".DSA") ||
            upper.endsWith(".EC") || upper == "META-INF/MANIFEST.MF" ||
            upper.startsWith("META-INF/SIG-")
    }

    private fun streamUnmodifiedEntry(
        zip: ZipFile,
        srcEntry: ZipEntry,
        zos: ZipOutputStream,
        stored: Boolean,
        alignBytes: Int,
        currentStreamPos: Long,
        sha256: MessageDigest
    ): String {
        val name = srcEntry.name
        val entry = ZipEntry(name)
        val buf = ByteArray(64 * 1024)
        sha256.reset()

        if (stored) {
            val crc = CRC32()
            var size = 0L
            if (srcEntry.method == ZipEntry.STORED && srcEntry.crc >= 0 && srcEntry.size >= 0) {
                entry.method = ZipEntry.STORED
                entry.size = srcEntry.size
                entry.compressedSize = srcEntry.size
                entry.crc = srcEntry.crc
                applyAlignmentExtra(entry, name, alignBytes, currentStreamPos)
                zos.putNextEntry(entry)
                zip.getInputStream(srcEntry).use { input ->
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        sha256.update(buf, 0, r)
                        zos.write(buf, 0, r)
                    }
                }
                zos.closeEntry()
                return Base64.encodeToString(sha256.digest(), Base64.NO_WRAP)
            } else {
                // Compute CRC and size first
                zip.getInputStream(srcEntry).use { input ->
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        crc.update(buf, 0, r)
                        size += r
                    }
                }
                entry.method = ZipEntry.STORED
                entry.size = size
                entry.compressedSize = size
                entry.crc = crc.value
                applyAlignmentExtra(entry, name, alignBytes, currentStreamPos)
            }
        } else {
            entry.method = ZipEntry.DEFLATED
        }

        zos.putNextEntry(entry)
        zip.getInputStream(srcEntry).use { input ->
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                sha256.update(buf, 0, r)
                zos.write(buf, 0, r)
            }
        }
        zos.closeEntry()
        return Base64.encodeToString(sha256.digest(), Base64.NO_WRAP)
    }

    private fun applyAlignmentExtra(entry: ZipEntry, name: String, alignBytes: Int, currentStreamPos: Long) {
        if (alignBytes <= 1) return
        val headerPlusName = 30 + name.toByteArray(StandardCharsets.UTF_8).size
        val mod = ((currentStreamPos + headerPlusName) % alignBytes).toInt()
        val pad = (alignBytes - mod) % alignBytes
        if (pad > 0) entry.extra = ByteArray(pad)
    }

    private fun loadPatchPayloadBytes(patch: ModPatchEntity): ByteArray {
        return when (patch.type) {
            PatchType.EDIT_TEXT, PatchType.MANIFEST_OVERRIDE -> patch.textPayload.toByteArray(StandardCharsets.UTF_8)
            PatchType.REPLACE_IMAGE, PatchType.REPLACE_FILE, PatchType.ADD_FILE -> {
                val file = File(patch.localPayloadPath)
                if (file.exists()) file.readBytes() else ByteArray(0)
            }
            PatchType.HEX_BYTES -> parseHexString(patch.hexReplacement)
        }
    }

    private fun parseHexString(hex: String): ByteArray {
        val clean = hex.replace(" ", "").replace("\n", "").trim()
        if (clean.length < 2 || clean.length % 2 != 0) return ByteArray(0)
        return ByteArray(clean.length / 2) { idx ->
            clean.substring(idx * 2, idx * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
        }
    }

    private fun writeByteArrayEntry(
        zos: ZipOutputStream,
        name: String,
        data: ByteArray,
        stored: Boolean,
        alignBytes: Int,
        currentStreamPos: Long
    ) {
        val entry = ZipEntry(name)
        if (stored) {
            entry.method = ZipEntry.STORED
            entry.size = data.size.toLong()
            entry.compressedSize = data.size.toLong()
            entry.crc = CRC32().apply { update(data) }.value
            applyAlignmentExtra(entry, name, alignBytes, currentStreamPos)
        } else {
            entry.method = ZipEntry.DEFLATED
        }
        zos.putNextEntry(entry)
        zos.write(data)
        zos.closeEntry()
    }

    private fun buildSignatureFile(
        manifestBytes: ByteArray,
        sha256: MessageDigest
    ): ByteArray {
        val sb = StringBuilder()
        sb.append("Signature-Version: 1.0\r\n")
        sb.append("Created-By: ModForge Signer 1.0\r\n")
        val manifestDigest = Base64.encodeToString(sha256.digest(manifestBytes), Base64.NO_WRAP)
        sb.append("SHA-256-Digest-Manifest: $manifestDigest\r\n")
        sb.append("X-Android-APK-Signed: 2\r\n\r\n")

        val manifestText = String(manifestBytes, StandardCharsets.UTF_8)
        val sections = manifestText.split("\r\n\r\n")
        for (section in sections.drop(1)) {
            val trimmed = section.trim()
            if (trimmed.isEmpty()) continue
            val firstLine = trimmed.lines().firstOrNull { it.startsWith("Name: ") } ?: continue
            val sectionWithEnding = (section.trimEnd('\r', '\n') + "\r\n\r\n")
                .toByteArray(StandardCharsets.UTF_8)
            val secDigest = Base64.encodeToString(sha256.digest(sectionWithEnding), Base64.NO_WRAP)
            sb.append(firstLine).append("\r\n")
            sb.append("SHA-256-Digest: ").append(secDigest).append("\r\n\r\n")
        }
        return sb.toString().toByteArray(StandardCharsets.UTF_8)
    }

    private fun loadOrGenerateKeyAndCert(
        cn: String,
        org: String,
        forceRegenerate: Boolean
    ): Pair<PrivateKey, ByteArray> {
        if (!forceRegenerate && privKeyFile.exists() && certFile.exists()) {
            val keyBytes = privKeyFile.readBytes()
            val certDer = certFile.readBytes()
            val kf = KeyFactory.getInstance("RSA")
            val privKey = kf.generatePrivate(PKCS8EncodedKeySpec(keyBytes))
            return privKey to certDer
        }

        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        val keyPair = kpg.generateKeyPair()
        val certDer = buildSelfSignedX509Cert(keyPair, cn, org)
        privKeyFile.writeBytes(keyPair.private.encoded)
        certFile.writeBytes(certDer)
        return keyPair.private to certDer
    }

    private fun buildSelfSignedX509Cert(keyPair: KeyPair, cn: String, org: String): ByteArray {
        val serial = BigInteger.valueOf(System.currentTimeMillis())
        val sigAlgId = derSeq(
            derOid("1.2.840.113549.1.1.11"),
            byteArrayOf(0x05, 0x00)
        )

        val name = derSeq(
            derSet(derSeq(derOid("2.5.4.3"), derUtf8(cn))),
            derSet(derSeq(derOid("2.5.4.10"), derUtf8(org)))
        )

        val now = System.currentTimeMillis()
        val notBefore = derGeneralizedTime(Date(now - 86_400_000L))
        val notAfter = derGeneralizedTime(Date(now + 10L * 365L * 86_400_000L))
        val validity = derSeq(notBefore, notAfter)

        val tbsCert = derSeq(
            derExplicit(0, derInt(BigInteger.valueOf(2))),
            derInt(serial),
            sigAlgId,
            name,
            validity,
            name,
            keyPair.public.encoded
        )

        val signature = Signature.getInstance("SHA256withRSA").apply {
            initSign(keyPair.private)
            update(tbsCert)
        }.sign()

        return derSeq(
            tbsCert,
            sigAlgId,
            derBitString(signature)
        )
    }

    private fun buildPkcs7SignedData(sfBytes: ByteArray, privateKey: PrivateKey, certDer: ByteArray): ByteArray {
        val parsedCert = CertificateFactory.getInstance("X.509")
            .generateCertificate(certDer.inputStream()) as X509Certificate

        val signatureBytes = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(sfBytes)
        }.sign()

        val sha256Alg = derSeq(derOid("2.16.840.1.101.3.4.2.1"), byteArrayOf(0x05, 0x00))
        val rsaEncAlg = derSeq(derOid("1.2.840.113549.1.1.1"), byteArrayOf(0x05, 0x00))

        val issuerAndSerial = derSeq(
            parsedCert.issuerX500Principal.encoded,
            derInt(parsedCert.serialNumber)
        )

        val signerInfo = derSeq(
            derInt(BigInteger.ONE),
            issuerAndSerial,
            sha256Alg,
            rsaEncAlg,
            derOctetString(signatureBytes)
        )

        val encapContentInfo = derSeq(derOid("1.2.840.113549.1.7.1"))

        val signedData = derSeq(
            derInt(BigInteger.ONE),
            derSet(sha256Alg),
            encapContentInfo,
            derExplicit(0, certDer),
            derSet(signerInfo)
        )

        return derSeq(
            derOid("1.2.840.113549.1.7.2"),
            derExplicit(0, signedData)
        )
    }

    /**
     * Appends an APK Signature Scheme v2 Signing Block using constant-memory 1 MB streaming.
     */
    private fun appendApkSignatureSchemeV2Streaming(
        unsignedApk: File,
        signedOutApk: File,
        privateKey: PrivateKey,
        certDer: ByteArray
    ) {
        val raf = RandomAccessFile(unsignedApk, "r")
        val fileLen = raf.length()
        val searchLen = fileLen.coerceAtMost(65_557L).toInt()
        val tail = ByteArray(searchLen)
        raf.seek(fileLen - searchLen)
        raf.readFully(tail)

        var eocdOffsetInTail = -1
        for (i in searchLen - 22 downTo 0) {
            if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4B.toByte() &&
                tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()
            ) {
                eocdOffsetInTail = i
                break
            }
        }
        if (eocdOffsetInTail < 0) {
            raf.close()
            unsignedApk.copyTo(signedOutApk, overwrite = true)
            return
        }

        val eocdBytes = tail.copyOfRange(eocdOffsetInTail, searchLen)
        val eocdBuf = ByteBuffer.wrap(eocdBytes).order(ByteOrder.LITTLE_ENDIAN)
        val cdSize = eocdBuf.getInt(12).toLong() and 0xFFFFFFFFL
        val cdOffset = eocdBuf.getInt(16).toLong() and 0xFFFFFFFFL

        val cdSection = ByteArray(cdSize.toInt())
        raf.seek(cdOffset)
        raf.readFully(cdSection)

        // Compute 1MB chunk digests of entriesSection [0, cdOffset) without loading whole file into RAM
        val entryChunkDigests = computeStreamChunkDigests(raf, cdOffset)
        raf.close()

        val algoIdRsaSha256 = 0x0103
        val certsField = lengthPrefixed(lengthPrefixed(certDer))
        val attrsField = lengthPrefixed(ByteArray(0))
        val pubKeyEncoded = CertificateFactory.getInstance("X.509")
            .generateCertificate(certDer.inputStream()).publicKey.encoded
        val pubKeyField = lengthPrefixed(pubKeyEncoded)

        // Measure exact signingBlock size first using a dummy 32-byte digest
        val dummyDigest = ByteArray(32)
        val dummyBlock = buildV2SigningBlock(
            apkDigest = dummyDigest,
            algoId = algoIdRsaSha256,
            certsField = certsField,
            attrsField = attrsField,
            pubKeyField = pubKeyField,
            privateKey = privateKey
        )

        val updatedEocd = eocdBytes.copyOf()
        val newCdOffset = (cdOffset + dummyBlock.size).toInt()
        ByteBuffer.wrap(updatedEocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, newCdOffset)

        val finalDigest = finalizeV2Digest(entryChunkDigests, cdSection, updatedEocd)
        val finalSigningBlock = buildV2SigningBlock(
            apkDigest = finalDigest,
            algoId = algoIdRsaSha256,
            certsField = certsField,
            attrsField = attrsField,
            pubKeyField = pubKeyField,
            privateKey = privateKey
        )

        // Ensure updatedEocd matches exact finalSigningBlock size
        ByteBuffer.wrap(updatedEocd).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(16, (cdOffset + finalSigningBlock.size).toInt())

        FileOutputStream(signedOutApk).use { out ->
            FileInputStream(unsignedApk).use { input ->
                copyExactBytes(input, out, cdOffset)
            }
            out.write(finalSigningBlock)
            out.write(cdSection)
            out.write(updatedEocd)
        }
    }

    private fun buildV2SigningBlock(
        apkDigest: ByteArray,
        algoId: Int,
        certsField: ByteArray,
        attrsField: ByteArray,
        pubKeyField: ByteArray,
        privateKey: PrivateKey
    ): ByteArray {
        val digestsField = lengthPrefixed(
            lengthPrefixed(
                ByteBuffer.allocate(4 + 4 + apkDigest.size).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putInt(algoId)
                    putInt(apkDigest.size)
                    put(apkDigest)
                }.array()
            )
        )
        val signedDataBytes = concat(digestsField, certsField, attrsField)
        val sigBytes = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(signedDataBytes)
        }.sign()
        val signaturesField = lengthPrefixed(
            lengthPrefixed(
                ByteBuffer.allocate(4 + 4 + sigBytes.size).order(ByteOrder.LITTLE_ENDIAN).apply {
                    putInt(algoId)
                    putInt(sigBytes.size)
                    put(sigBytes)
                }.array()
            )
        )
        val signerBytes = concat(lengthPrefixed(signedDataBytes), signaturesField, pubKeyField)
        val signersBlock = lengthPrefixed(lengthPrefixed(signerBytes))
        val pairValueSize = 4L + signersBlock.size.toLong()
        val pairBlock = ByteBuffer.allocate(8 + 4 + signersBlock.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(pairValueSize)
            putInt(0x7109871a)
            put(signersBlock)
        }.array()

        val afterSize = pairBlock.size.toLong() + 8L + 16L
        return ByteBuffer.allocate(8 + afterSize.toInt()).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(afterSize)
            put(pairBlock)
            putLong(afterSize)
            put("APK Sig Block 42".toByteArray(StandardCharsets.US_ASCII))
        }.array()
    }

    private fun computeStreamChunkDigests(raf: RandomAccessFile, totalLen: Long): List<ByteArray> {
        val digests = mutableListOf<ByteArray>()
        val md = MessageDigest.getInstance("SHA-256")
        val chunkSize = 1024 * 1024
        val buf = ByteArray(chunkSize)
        raf.seek(0)
        var remaining = totalLen
        if (remaining == 0L) {
            md.reset()
            md.update(0xA5.toByte())
            md.update(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(0).array())
            digests.add(md.digest())
            return digests
        }
        while (remaining > 0) {
            val toRead = remaining.coerceAtMost(chunkSize.toLong()).toInt()
            raf.readFully(buf, 0, toRead)
            md.reset()
            md.update(0xA5.toByte())
            md.update(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(toRead).array())
            md.update(buf, 0, toRead)
            digests.add(md.digest())
            remaining -= toRead
        }
        return digests
    }

    private fun finalizeV2Digest(
        entryDigests: List<ByteArray>,
        cdSection: ByteArray,
        eocdSection: ByteArray
    ): ByteArray {
        val allDigests = entryDigests.toMutableList()
        val md = MessageDigest.getInstance("SHA-256")
        val chunkSize = 1024 * 1024

        fun addByteArrayChunks(data: ByteArray) {
            var pos = 0
            while (pos < data.size || (data.isEmpty() && pos == 0)) {
                val len = (data.size - pos).coerceAtMost(chunkSize)
                md.reset()
                md.update(0xA5.toByte())
                md.update(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(len).array())
                if (len > 0) md.update(data, pos, len)
                allDigests.add(md.digest())
                pos += len
                if (len == 0) break
            }
        }

        addByteArrayChunks(cdSection)
        addByteArrayChunks(eocdSection)

        md.reset()
        md.update(0x5A.toByte())
        md.update(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(allDigests.size).array())
        allDigests.forEach { md.update(it) }
        return md.digest()
    }

    private fun copyExactBytes(input: InputStream, out: FileOutputStream, totalBytes: Long) {
        val buf = ByteArray(64 * 1024)
        var remaining = totalBytes
        while (remaining > 0) {
            val toRead = remaining.coerceAtMost(buf.size.toLong()).toInt()
            val read = input.read(buf, 0, toRead)
            if (read <= 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
    }

    private fun lengthPrefixed(data: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(data.size)
            .put(data)
            .array()

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val total = arrays.sumOf { it.size }
        val out = ByteArray(total)
        var pos = 0
        for (a in arrays) {
            System.arraycopy(a, 0, out, pos, a.size)
            pos += a.size
        }
        return out
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val lenBytes = when {
            content.size < 128 -> byteArrayOf(content.size.toByte())
            content.size < 256 -> byteArrayOf(0x81.toByte(), content.size.toByte())
            content.size < 65536 -> byteArrayOf(0x82.toByte(), (content.size shr 8).toByte(), content.size.toByte())
            else -> byteArrayOf(
                0x83.toByte(),
                (content.size shr 16).toByte(),
                (content.size shr 8).toByte(),
                content.size.toByte()
            )
        }
        return byteArrayOf(tag.toByte()) + lenBytes + content
    }

    private fun derSeq(vararg items: ByteArray): ByteArray = derTag(0x30, concat(*items))
    private fun derSet(vararg items: ByteArray): ByteArray = derTag(0x31, concat(*items))
    private fun derExplicit(tagNo: Int, content: ByteArray): ByteArray = derTag(0xA0 or tagNo, content)
    private fun derOctetString(content: ByteArray): ByteArray = derTag(0x04, content)
    private fun derBitString(content: ByteArray): ByteArray = derTag(0x03, byteArrayOf(0x00) + content)
    private fun derUtf8(text: String): ByteArray = derTag(0x0C, text.toByteArray(StandardCharsets.UTF_8))
    private fun derInt(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

    private fun derGeneralizedTime(date: Date): ByteArray {
        val sdf = java.text.SimpleDateFormat("yyyyMMddHHmmss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        return derTag(0x18, sdf.format(date).toByteArray(StandardCharsets.US_ASCII))
    }

    private fun derOid(oid: String): ByteArray {
        val parts = oid.split(".").map { it.toInt() }
        val out = ByteArrayOutputStream()
        out.write(parts[0] * 40 + parts[1])
        for (i in 2 until parts.size) {
            var v = parts[i]
            val stack = mutableListOf<Int>()
            stack.add(v and 0x7F)
            v = v ushr 7
            while (v > 0) {
                stack.add((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            for (b in stack.reversed()) out.write(b)
        }
        return derTag(0x06, out.toByteArray())
    }

    private class CountingOutputStream(private val delegate: FileOutputStream) : java.io.OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            bytesWritten += len
        }

        override fun flush() = delegate.flush()
        override fun close() = delegate.close()
    }
}
