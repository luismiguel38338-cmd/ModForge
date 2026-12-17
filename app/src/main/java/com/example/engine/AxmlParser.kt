package com.example.engine

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin Binary Android XML (AXML) parser, patcher, and minimal AXML generator.
 */
object AxmlParser {

    private const val CHUNK_AXML_FILE = 0x00080003
    private const val CHUNK_STRING_POOL = 0x001C0001
    private const val CHUNK_RESOURCE_IDS = 0x00080180
    private const val CHUNK_START_NAMESPACE = 0x00100100
    private const val CHUNK_END_NAMESPACE = 0x00100101
    private const val CHUNK_START_TAG = 0x00100102
    private const val CHUNK_END_TAG = 0x00100103
    private const val CHUNK_TEXT = 0x00100104

    private const val TYPE_NULL = 0x00
    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_STRING = 0x03
    private const val TYPE_FLOAT = 0x04
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12

    fun parse(data: ByteArray): ManifestAnalysis {
        if (data.size < 8) {
            return emptyAnalysis("Archivo AndroidManifest.xml demasiado pequeño")
        }
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.getInt(0)
        if (fileType != CHUNK_AXML_FILE) {
            val text = data.toString(StandardCharsets.UTF_8)
            if (text.trimStart().startsWith("<")) {
                return parsePlainXmlFallback(text)
            }
            return emptyAnalysis("Encabezado binario AXML inválido: 0x${fileType.toString(16)}")
        }

        var strings = emptyList<String>()
        val xmlBuilder = StringBuilder()
        xmlBuilder.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")

        var packageName = ""
        var versionName = "1.0"
        var versionCode = 1L
        var minSdk: Int? = null
        var targetSdk: Int? = null
        var appLabelRaw = ""
        var debuggable = false
        var allowBackup = true

        val permissions = linkedSetOf<String>()
        val activities = linkedSetOf<String>()
        val services = linkedSetOf<String>()
        val receivers = linkedSetOf<String>()
        val providers = linkedSetOf<String>()

        val namespaces = mutableMapOf<String, String>()
        var indent = 0
        var offset = 8

        try {
            while (offset + 8 <= data.size) {
                val chunkType = buf.getInt(offset)
                val chunkSize = buf.getInt(offset + 4)
                if (chunkSize < 8 || offset + chunkSize > data.size) break

                when (chunkType) {
                    CHUNK_STRING_POOL -> {
                        strings = parseStringPool(data, offset, chunkSize)
                    }
                    CHUNK_RESOURCE_IDS -> Unit
                    CHUNK_START_NAMESPACE -> {
                        val prefixIdx = buf.getInt(offset + 16)
                        val uriIdx = buf.getInt(offset + 20)
                        val prefix = strings.getOrNull(prefixIdx).orEmpty()
                        val uri = strings.getOrNull(uriIdx).orEmpty()
                        if (prefix.isNotEmpty() && uri.isNotEmpty()) {
                            namespaces[uri] = prefix
                        }
                    }
                    CHUNK_END_NAMESPACE -> Unit
                    CHUNK_START_TAG -> {
                        val nsIdx = buf.getInt(offset + 16)
                        val nameIdx = buf.getInt(offset + 20)
                        val attrStart = buf.getShort(offset + 24).toInt() and 0xFFFF
                        val attrSize = buf.getShort(offset + 26).toInt() and 0xFFFF
                        val attrCount = buf.getShort(offset + 28).toInt() and 0xFFFF

                        val tagName = strings.getOrNull(nameIdx) ?: "tag"
                        val tagNsPrefix = strings.getOrNull(nsIdx)?.let { namespaces[it] }
                        val fullTag = if (!tagNsPrefix.isNullOrEmpty()) "$tagNsPrefix:$tagName" else tagName

                        xmlBuilder.append("  ".repeat(indent)).append("<").append(fullTag)
                        if (indent == 0 && namespaces.isNotEmpty()) {
                            for ((uri, prefix) in namespaces) {
                                xmlBuilder.append("\n  xmlns:$prefix=\"$uri\"")
                            }
                        }

                        var attrOffset = offset + 16 + attrStart
                        if (attrStart == 0) attrOffset = offset + 36
                        val step = if (attrSize >= 20) attrSize else 20

                        val tagAttrs = mutableMapOf<String, String>()
                        for (i in 0 until attrCount) {
                            if (attrOffset + 20 > offset + chunkSize) break
                            val aNsIdx = buf.getInt(attrOffset)
                            val aNameIdx = buf.getInt(attrOffset + 4)
                            val aRawValIdx = buf.getInt(attrOffset + 8)
                            val aTypedDataType = (buf.get(attrOffset + 15).toInt() and 0xFF)
                            val aData = buf.getInt(attrOffset + 16)

                            val aName = strings.getOrNull(aNameIdx) ?: "attr_$i"
                            val aNsUri = if (aNsIdx >= 0) strings.getOrNull(aNsIdx) else null
                            val aPrefix = aNsUri?.let { namespaces[it] }
                            val attrKey = if (!aPrefix.isNullOrEmpty()) "$aPrefix:$aName" else aName

                            val attrValue = when {
                                aRawValIdx >= 0 && aRawValIdx < strings.size -> strings[aRawValIdx]
                                aTypedDataType == TYPE_STRING -> strings.getOrNull(aData) ?: ""
                                aTypedDataType == TYPE_INT_BOOLEAN -> if (aData != 0) "true" else "false"
                                aTypedDataType == TYPE_INT_DEC -> aData.toString()
                                aTypedDataType == TYPE_INT_HEX -> "0x${aData.toString(16)}"
                                aTypedDataType == TYPE_REFERENCE -> "@0x${aData.toString(16)}"
                                aTypedDataType == TYPE_FLOAT -> java.lang.Float.intBitsToFloat(aData).toString()
                                aTypedDataType == TYPE_NULL -> ""
                                else -> "0x${aData.toString(16)}"
                            }
                            tagAttrs[aName] = attrValue
                            xmlBuilder.append("\n").append("  ".repeat(indent + 1))
                                .append(attrKey).append("=\"").append(escapeXml(attrValue)).append("\"")

                            attrOffset += step
                        }
                        xmlBuilder.append(">\n")
                        indent++

                        when (tagName) {
                            "manifest" -> {
                                tagAttrs["package"]?.let { if (it.isNotBlank()) packageName = it }
                                tagAttrs["versionName"]?.let { if (it.isNotBlank()) versionName = it }
                                tagAttrs["versionCode"]?.toLongOrNull()?.let { versionCode = it }
                            }
                            "uses-sdk" -> {
                                tagAttrs["minSdkVersion"]?.toIntOrNull()?.let { minSdk = it }
                                tagAttrs["targetSdkVersion"]?.toIntOrNull()?.let { targetSdk = it }
                            }
                            "application" -> {
                                tagAttrs["label"]?.let { appLabelRaw = it }
                                tagAttrs["debuggable"]?.let { debuggable = it == "true" }
                                tagAttrs["allowBackup"]?.let { allowBackup = it == "true" }
                            }
                            "uses-permission", "uses-permission-sdk-23" -> {
                                tagAttrs["name"]?.let { if (it.isNotBlank()) permissions.add(it) }
                            }
                            "activity", "activity-alias" -> {
                                tagAttrs["name"]?.let { if (it.isNotBlank()) activities.add(it) }
                            }
                            "service" -> {
                                tagAttrs["name"]?.let { if (it.isNotBlank()) services.add(it) }
                            }
                            "receiver" -> {
                                tagAttrs["name"]?.let { if (it.isNotBlank()) receivers.add(it) }
                            }
                            "provider" -> {
                                tagAttrs["name"]?.let { if (it.isNotBlank()) providers.add(it) }
                            }
                        }
                    }
                    CHUNK_END_TAG -> {
                        indent = (indent - 1).coerceAtLeast(0)
                        val nsIdx = buf.getInt(offset + 16)
                        val nameIdx = buf.getInt(offset + 20)
                        val tagName = strings.getOrNull(nameIdx) ?: "tag"
                        val tagNsPrefix = strings.getOrNull(nsIdx)?.let { namespaces[it] }
                        val fullTag = if (!tagNsPrefix.isNullOrEmpty()) "$tagNsPrefix:$tagName" else tagName
                        xmlBuilder.append("  ".repeat(indent)).append("</").append(fullTag).append(">\n")
                    }
                    CHUNK_TEXT -> {
                        val textIdx = buf.getInt(offset + 16)
                        val textVal = strings.getOrNull(textIdx)
                        if (!textVal.isNullOrBlank()) {
                            xmlBuilder.append("  ".repeat(indent)).append(escapeXml(textVal)).append("\n")
                        }
                    }
                }
                offset += chunkSize
            }
        } catch (_: Exception) {
            // Keep partial parsed output if any malformed chunk occurs
        }

        return ManifestAnalysis(
            packageName = packageName,
            versionName = versionName,
            versionCode = versionCode,
            minSdk = minSdk,
            targetSdk = targetSdk,
            appLabelRaw = appLabelRaw,
            debuggable = debuggable,
            allowBackup = allowBackup,
            permissions = permissions.toList(),
            activities = activities.toList(),
            services = services.toList(),
            receivers = receivers.toList(),
            providers = providers.toList(),
            formattedXml = xmlBuilder.toString().take(48_000)
        )
    }

    /**
     * Rewrites binary AndroidManifest.xml (AXML) to apply real modifications to
     * package name, versionName, and application label (even when label was a @resId reference!).
     */
    fun patchManifestAxml(
        originalData: ByteArray,
        newPackageName: String?,
        newVersionName: String?,
        newAppLabel: String?
    ): ByteArray {
        if (originalData.size < 16) return originalData
        val buf = ByteBuffer.wrap(originalData).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.getInt(0) != CHUNK_AXML_FILE) return originalData

        // Locate StringPool chunk right after AXML header
        var spOffset = -1
        var spSize = 0
        var offset = 8
        while (offset + 8 <= originalData.size) {
            val cType = buf.getInt(offset)
            val cSize = buf.getInt(offset + 4)
            if (cSize < 8 || offset + cSize > originalData.size) break
            if (cType == CHUNK_STRING_POOL) {
                spOffset = offset
                spSize = cSize
                break
            }
            offset += cSize
        }
        if (spOffset < 0) return originalData

        val spHeaderSize = buf.getShort(spOffset + 2).toInt() and 0xFFFF
        val stringCount = buf.getInt(spOffset + 8)
        val styleCount = buf.getInt(spOffset + 12)
        val flags = buf.getInt(spOffset + 16)
        val stringsStart = buf.getInt(spOffset + 20)
        val stylesStart = buf.getInt(spOffset + 24)
        val isUtf8 = (flags and 0x00000100) != 0

        val strings = parseStringPool(originalData, spOffset, spSize).toMutableList()

        // Walk tags on a mutable copy of the rest of the AXML file to find target string indices
        val tailCopy = originalData.copyOfRange(spOffset + spSize, originalData.size)
        val tailBuf = ByteBuffer.wrap(tailCopy).order(ByteOrder.LITTLE_ENDIAN)

        var pkgStrIdx = -1
        var verStrIdx = -1
        var labelAttrOffsetInTail = -1
        var labelExistingStrIdx = -1

        var tOff = 0
        while (tOff + 8 <= tailCopy.size) {
            val cType = tailBuf.getInt(tOff)
            val cSize = tailBuf.getInt(tOff + 4)
            if (cSize < 8 || tOff + cSize > tailCopy.size) break
            if (cType == CHUNK_START_TAG) {
                val nameIdx = tailBuf.getInt(tOff + 20)
                val tagName = strings.getOrNull(nameIdx)
                val attrStart = tailBuf.getShort(tOff + 24).toInt() and 0xFFFF
                val attrSize = tailBuf.getShort(tOff + 26).toInt() and 0xFFFF
                val attrCount = tailBuf.getShort(tOff + 28).toInt() and 0xFFFF
                var aOff = tOff + (if (attrStart == 0) 36 else 16 + attrStart)
                val step = if (attrSize >= 20) attrSize else 20
                for (i in 0 until attrCount) {
                    if (aOff + 20 > tOff + cSize) break
                    val aNameIdx = tailBuf.getInt(aOff + 4)
                    val aRawIdx = tailBuf.getInt(aOff + 8)
                    val aType = tailCopy[aOff + 15].toInt() and 0xFF
                    val aData = tailBuf.getInt(aOff + 16)
                    val aName = strings.getOrNull(aNameIdx)

                    if (tagName == "manifest" && aName == "package" && aRawIdx >= 0) {
                        pkgStrIdx = aRawIdx
                    } else if (tagName == "manifest" && aName == "versionName") {
                        if (aRawIdx >= 0) pkgStrIdx // noop
                        verStrIdx = if (aRawIdx >= 0) aRawIdx else if (aType == TYPE_STRING) aData else -1
                    } else if (tagName == "application" && aName == "label") {
                        labelAttrOffsetInTail = aOff
                        if (aRawIdx >= 0) labelExistingStrIdx = aRawIdx
                        else if (aType == TYPE_STRING && aData >= 0) labelExistingStrIdx = aData
                    }
                    aOff += step
                }
            }
            tOff += cSize
        }

        // Apply string updates (append new string if needed for label)
        if (!newPackageName.isNullOrBlank() && pkgStrIdx in strings.indices) {
            strings[pkgStrIdx] = newPackageName.trim()
        }
        if (!newVersionName.isNullOrBlank() && verStrIdx in strings.indices) {
            strings[verStrIdx] = newVersionName.trim()
        }
        if (!newAppLabel.isNullOrBlank() && labelAttrOffsetInTail >= 0) {
            val targetIdx = if (labelExistingStrIdx in strings.indices) {
                strings[labelExistingStrIdx] = newAppLabel.trim()
                labelExistingStrIdx
            } else {
                strings.add(newAppLabel.trim())
                strings.lastIndex
            }
            // Ensure attribute points to string value (TYPE_STRING)
            tailBuf.putInt(labelAttrOffsetInTail + 8, targetIdx)
            tailCopy[labelAttrOffsetInTail + 15] = TYPE_STRING.toByte()
            tailBuf.putInt(labelAttrOffsetInTail + 16, targetIdx)
        }

        // Rebuild StringPool preserving styles block if present
        val oldStylesBytes = if (styleCount > 0 && stylesStart in stringsStart until spSize) {
            originalData.copyOfRange(spOffset + stylesStart, spOffset + spSize)
        } else {
            ByteArray(0)
        }
        val newStringPool = rebuildStringPool(
            strings = strings,
            styleCount = styleCount,
            flags = flags,
            headerSize = spHeaderSize,
            isUtf8 = isUtf8,
            stylesTrailer = oldStylesBytes
        )

        val prefixBytes = originalData.copyOfRange(0, spOffset)
        val totalSize = prefixBytes.size + newStringPool.size + tailCopy.size
        return ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(prefixBytes)
            put(newStringPool)
            put(tailCopy)
            putInt(4, totalSize)
        }.array()
    }

    private fun rebuildStringPool(
        strings: List<String>,
        styleCount: Int,
        flags: Int,
        headerSize: Int,
        isUtf8: Boolean,
        stylesTrailer: ByteArray
    ): ByteArray {
        val offsetsTableSize = (strings.size + styleCount) * 4
        val strDataOut = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)

        for ((idx, s) in strings.withIndex()) {
            offsets[idx] = strDataOut.size()
            if (isUtf8) {
                val utf16Len = s.length
                val utf8 = s.toByteArray(StandardCharsets.UTF_8)
                writeVarIntU16(strDataOut, utf16Len)
                writeVarIntU16(strDataOut, utf8.size)
                strDataOut.write(utf8)
                strDataOut.write(0)
            } else {
                val utf16 = s.toByteArray(StandardCharsets.UTF_16LE)
                val len = s.length
                if (len >= 0x8000) {
                    val hi = ((len ushr 16) and 0x7FFF) or 0x8000
                    val lo = len and 0xFFFF
                    strDataOut.write(hi and 0xFF)
                    strDataOut.write((hi ushr 8) and 0xFF)
                    strDataOut.write(lo and 0xFF)
                    strDataOut.write((lo ushr 8) and 0xFF)
                } else {
                    strDataOut.write(len and 0xFF)
                    strDataOut.write((len ushr 8) and 0xFF)
                }
                strDataOut.write(utf16)
                strDataOut.write(0)
                strDataOut.write(0)
            }
        }
        while (strDataOut.size() % 4 != 0) strDataOut.write(0)
        val strData = strDataOut.toByteArray()

        val stringsStart = headerSize + offsetsTableSize
        val newStylesStart = if (stylesTrailer.isNotEmpty()) stringsStart + strData.size else 0
        val chunkSize = stringsStart + strData.size + stylesTrailer.size

        // Copy style offsets if styleCount > 0 (unlikely in AndroidManifest, safe fallback)
        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0001.toShort())
            putShort(headerSize.toShort())
            putInt(chunkSize)
            putInt(strings.size)
            putInt(styleCount)
            putInt(flags)
            putInt(stringsStart)
            putInt(newStylesStart)
            offsets.forEach { putInt(it) }
            repeat(styleCount) { putInt(0) }
            put(strData)
            if (stylesTrailer.isNotEmpty()) put(stylesTrailer)
        }.array()
    }

    private fun writeVarIntU16(out: ByteArrayOutputStream, value: Int) {
        if (value > 0x7F) {
            out.write(((value ushr 8) and 0x7F) or 0x80)
            out.write(value and 0xFF)
        } else {
            out.write(value and 0x7F)
        }
    }

    private fun parseStringPool(data: ByteArray, offset: Int, chunkSize: Int): List<String> {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(offset + 2).toInt() and 0xFFFF
        val stringCount = buf.getInt(offset + 8)
        val flags = buf.getInt(offset + 16)
        val stringsStart = buf.getInt(offset + 20)
        val isUtf8 = (flags and 0x00000100) != 0

        val offsetsBase = offset + headerSize
        val stringsDataBase = offset + stringsStart
        val result = ArrayList<String>(stringCount.coerceIn(0, 10_000))

        for (i in 0 until stringCount) {
            if (offsetsBase + (i + 1) * 4 > offset + chunkSize) break
            val relOff = buf.getInt(offsetsBase + i * 4)
            var pos = stringsDataBase + relOff
            if (pos < 0 || pos >= offset + chunkSize) {
                result.add("")
                continue
            }
            if (isUtf8) {
                val u16Len1 = data[pos].toInt() and 0xFF
                pos += if ((u16Len1 and 0x80) != 0) 2 else 1
                if (pos >= offset + chunkSize) {
                    result.add("")
                    continue
                }
                val u8Len1 = data[pos].toInt() and 0xFF
                val byteLen = if ((u8Len1 and 0x80) != 0 && pos + 1 < data.size) {
                    val hi = u8Len1 and 0x7F
                    val lo = data[pos + 1].toInt() and 0xFF
                    pos += 2
                    (hi shl 8) or lo
                } else {
                    pos += 1
                    u8Len1
                }
                val safeEnd = (pos + byteLen).coerceAtMost(offset + chunkSize)
                result.add(String(data, pos, (safeEnd - pos).coerceAtLeast(0), StandardCharsets.UTF_8))
            } else {
                if (pos + 2 > offset + chunkSize) {
                    result.add("")
                    continue
                }
                val first = buf.getShort(pos).toInt() and 0xFFFF
                val charLen = if ((first and 0x8000) != 0 && pos + 4 <= offset + chunkSize) {
                    val second = buf.getShort(pos + 2).toInt() and 0xFFFF
                    pos += 4
                    ((first and 0x7FFF) shl 16) or second
                } else {
                    pos += 2
                    first
                }
                val byteLen = charLen * 2
                val safeEnd = (pos + byteLen).coerceAtMost(offset + chunkSize)
                result.add(String(data, pos, (safeEnd - pos).coerceAtLeast(0), StandardCharsets.UTF_16LE))
            }
        }
        return result
    }

    private fun parsePlainXmlFallback(xml: String): ManifestAnalysis {
        val pkg = Regex("""package\s*=\s*"([^"]+)"""").find(xml)?.groupValues?.getOrNull(1).orEmpty()
        val ver = Regex("""versionName\s*=\s*"([^"]+)"""").find(xml)?.groupValues?.getOrNull(1) ?: "1.0"
        val perms = Regex("""uses-permission[^>]*android:name\s*=\s*"([^"]+)"""").findAll(xml)
            .map { it.groupValues[1] }.toList()
        return ManifestAnalysis(
            packageName = pkg,
            versionName = ver,
            versionCode = 1L,
            minSdk = 24,
            targetSdk = 35,
            appLabelRaw = pkg,
            debuggable = xml.contains("debuggable=\"true\""),
            allowBackup = !xml.contains("allowBackup=\"false\""),
            permissions = perms,
            activities = emptyList(),
            services = emptyList(),
            receivers = emptyList(),
            providers = emptyList(),
            formattedXml = xml
        )
    }

    private fun emptyAnalysis(reason: String) = ManifestAnalysis(
        packageName = "",
        versionName = "—",
        versionCode = 0L,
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
        formattedXml = "<!-- $reason -->"
    )

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")

    fun buildMinimalSandboxManifestAxml(
        packageName: String,
        versionName: String,
        versionCode: Int,
        minSdk: Int,
        targetSdk: Int
    ): ByteArray {
        val androidNs = "http://schemas.android.com/apk/res/android"
        val strings = listOf(
            "versionCode",
            "versionName",
            "minSdkVersion",
            "targetSdkVersion",
            "label",
            "allowBackup",
            "name",
            "exported",
            "android",
            androidNs,
            "manifest",
            "package",
            packageName,
            versionName,
            "uses-sdk",
            "uses-permission",
            "android.permission.INTERNET",
            "application",
            "PixelQuest Sandbox",
            "activity",
            ".MainActivity",
            "intent-filter",
            "action",
            "android.intent.action.MAIN",
            "category",
            "android.intent.category.LAUNCHER"
        )
        val resIds = intArrayOf(
            0x0101021b, 0x0101021c, 0x0101020c, 0x01010270,
            0x01010001, 0x01010280, 0x01010003, 0x01010010
        )

        val stringPoolChunk = encodeStringPoolUtf16(strings)
        val resIdsChunk = ByteBuffer.allocate(8 + resIds.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(CHUNK_RESOURCE_IDS)
            putInt(8 + resIds.size * 4)
            resIds.forEach { putInt(it) }
        }.array()

        val body = ByteArrayOutputStream()
        body.write(encodeStartNamespace(8, 9))
        body.write(
            encodeStartTag(
                nsIdx = -1,
                nameIdx = 10,
                attrs = listOf(
                    AxmlAttr(-1, 11, 12, TYPE_STRING, 12),
                    AxmlAttr(9, 0, -1, TYPE_INT_DEC, versionCode),
                    AxmlAttr(9, 1, 13, TYPE_STRING, 13)
                )
            )
        )
        body.write(
            encodeStartTag(
                nsIdx = -1,
                nameIdx = 14,
                attrs = listOf(
                    AxmlAttr(9, 2, -1, TYPE_INT_DEC, minSdk),
                    AxmlAttr(9, 3, -1, TYPE_INT_DEC, targetSdk)
                )
            )
        )
        body.write(encodeEndTag(-1, 14))
        body.write(
            encodeStartTag(
                nsIdx = -1,
                nameIdx = 15,
                attrs = listOf(AxmlAttr(9, 6, 16, TYPE_STRING, 16))
            )
        )
        body.write(encodeEndTag(-1, 15))
        body.write(
            encodeStartTag(
                nsIdx = -1,
                nameIdx = 17,
                attrs = listOf(
                    AxmlAttr(9, 4, 18, TYPE_STRING, 18),
                    AxmlAttr(9, 5, -1, TYPE_INT_BOOLEAN, -1)
                )
            )
        )
        body.write(
            encodeStartTag(
                nsIdx = -1,
                nameIdx = 19,
                attrs = listOf(
                    AxmlAttr(9, 6, 20, TYPE_STRING, 20),
                    AxmlAttr(9, 7, -1, TYPE_INT_BOOLEAN, -1)
                )
            )
        )
        body.write(encodeStartTag(-1, 21, emptyList()))
        body.write(encodeStartTag(-1, 22, listOf(AxmlAttr(9, 6, 23, TYPE_STRING, 23))))
        body.write(encodeEndTag(-1, 22))
        body.write(encodeStartTag(-1, 24, listOf(AxmlAttr(9, 6, 25, TYPE_STRING, 25))))
        body.write(encodeEndTag(-1, 24))
        body.write(encodeEndTag(-1, 21))
        body.write(encodeEndTag(-1, 19))
        body.write(encodeEndTag(-1, 17))
        body.write(encodeEndTag(-1, 10))
        body.write(encodeEndNamespace(8, 9))

        val bodyBytes = body.toByteArray()
        val totalSize = 8 + stringPoolChunk.size + resIdsChunk.size + bodyBytes.size
        return ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(CHUNK_AXML_FILE)
            putInt(totalSize)
            put(stringPoolChunk)
            put(resIdsChunk)
            put(bodyBytes)
        }.array()
    }

    private data class AxmlAttr(
        val nsIdx: Int,
        val nameIdx: Int,
        val rawValueIdx: Int,
        val valueType: Int,
        val valueData: Int
    )

    private fun encodeStringPoolUtf16(strings: List<String>): ByteArray {
        val headerSize = 28
        val offsetsSize = strings.size * 4
        val strBytesOut = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for ((idx, s) in strings.withIndex()) {
            offsets[idx] = strBytesOut.size()
            val utf16 = s.toByteArray(StandardCharsets.UTF_16LE)
            val len = s.length
            strBytesOut.write(len and 0xFF)
            strBytesOut.write((len ushr 8) and 0xFF)
            strBytesOut.write(utf16)
            strBytesOut.write(0)
            strBytesOut.write(0)
        }
        while (strBytesOut.size() % 4 != 0) strBytesOut.write(0)
        val strData = strBytesOut.toByteArray()
        val stringsStart = headerSize + offsetsSize
        val chunkSize = stringsStart + strData.size
        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0001.toShort())
            putShort(headerSize.toShort())
            putInt(chunkSize)
            putInt(strings.size)
            putInt(0)
            putInt(0)
            putInt(stringsStart)
            putInt(0)
            offsets.forEach { putInt(it) }
            put(strData)
        }.array()
    }

    private fun encodeStartNamespace(prefixIdx: Int, uriIdx: Int): ByteArray =
        ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(CHUNK_START_NAMESPACE)
            putInt(24)
            putInt(1)
            putInt(-1)
            putInt(prefixIdx)
            putInt(uriIdx)
        }.array()

    private fun encodeEndNamespace(prefixIdx: Int, uriIdx: Int): ByteArray =
        ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(CHUNK_END_NAMESPACE)
            putInt(24)
            putInt(1)
            putInt(-1)
            putInt(prefixIdx)
            putInt(uriIdx)
        }.array()

    private fun encodeStartTag(nsIdx: Int, nameIdx: Int, attrs: List<AxmlAttr>): ByteArray {
        val size = 36 + attrs.size * 20
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(CHUNK_START_TAG)
            putInt(size)
            putInt(1)
            putInt(-1)
            putInt(nsIdx)
            putInt(nameIdx)
            putShort(0x0014.toShort())
            putShort(0x0014.toShort())
            putShort(attrs.size.toShort())
            putShort(0)
            putShort(0)
            putShort(0)
            for (a in attrs) {
                putInt(a.nsIdx)
                putInt(a.nameIdx)
                putInt(a.rawValueIdx)
                putShort(8)
                put(0.toByte())
                put(a.valueType.toByte())
                putInt(a.valueData)
            }
        }.array()
    }

    private fun encodeEndTag(nsIdx: Int, nameIdx: Int): ByteArray =
        ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(CHUNK_END_TAG)
            putInt(24)
            putInt(1)
            putInt(-1)
            putInt(nsIdx)
            putInt(nameIdx)
        }.array()
}
