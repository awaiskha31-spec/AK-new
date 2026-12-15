package com.example.util

import com.example.data.entity.VehicleDocument
import java.net.URLDecoder
import java.net.URLEncoder

data class KycDocumentSides(
    val frontUri: String = "",
    val frontMime: String = "",
    val frontName: String = "",
    val backUri: String = "",
    val backMime: String = "",
    val backName: String = ""
) {
    val hasFront: Boolean get() = frontUri.isNotBlank()
    val hasBack: Boolean get() = backUri.isNotBlank()
    val hasAny: Boolean get() = hasFront || hasBack

    val primaryUri: String get() = frontUri.ifBlank { backUri }
    val primaryMime: String get() = if (hasFront) frontMime else backMime
    val primaryName: String get() = if (hasFront) frontName else backName

    val sideSummaryLabel: String
        get() = when {
            hasFront && hasBack -> "Front + Back"
            hasFront -> "Front Side"
            hasBack -> "Back Side"
            else -> "No File"
        }
}

/**
 * Pure-Kotlin serializer/deserializer storing optional Front & Back side attachments
 * inside VehicleDocument's existing columns (fileUri, mimeType, fileName) without altering Room schema.
 * Fully backwards-compatible with legacy single-URI documents.
 */
object KycDocumentSideCodec {
    private const val PREFIX = "AKM_KYC_V2::"

    fun isPdfAttachment(uri: String, mimeType: String, fileName: String): Boolean {
        return mimeType.contains("pdf", ignoreCase = true) ||
            uri.endsWith(".pdf", ignoreCase = true) ||
            fileName.endsWith(".pdf", ignoreCase = true)
    }

    fun isFrontPdf(sides: KycDocumentSides): Boolean =
        sides.hasFront && isPdfAttachment(sides.frontUri, sides.frontMime, sides.frontName)

    fun isBackPdf(sides: KycDocumentSides): Boolean =
        sides.hasBack && isPdfAttachment(sides.backUri, sides.backMime, sides.backName)

    private fun enc(value: String): String =
        runCatching { URLEncoder.encode(value, "UTF-8") }.getOrDefault(value)

    private fun dec(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    fun encode(sides: KycDocumentSides): Triple<String, String, String> {
        val fUri = sides.frontUri.trim()
        val bUri = sides.backUri.trim()
        if (fUri.isBlank() && bUri.isBlank()) {
            return Triple("", "", "")
        }

        val payload = buildString {
            append(PREFIX)
            append("fUri=").append(enc(fUri))
            append("&fMime=").append(enc(sides.frontMime.trim()))
            append("&fName=").append(enc(sides.frontName.trim()))
            append("&bUri=").append(enc(bUri))
            append("&bMime=").append(enc(sides.backMime.trim()))
            append("&bName=").append(enc(sides.backName.trim()))
        }

        val summaryMime = when {
            fUri.isNotBlank() && bUri.isNotBlank() -> {
                if (isFrontPdf(sides) && isBackPdf(sides)) "application/pdf"
                else if (isFrontPdf(sides) || isBackPdf(sides)) "multipart/mixed"
                else "image/jpeg"
            }
            fUri.isNotBlank() -> sides.frontMime.ifBlank { "image/jpeg" }
            else -> sides.backMime.ifBlank { "image/jpeg" }
        }

        val summaryName = when {
            fUri.isNotBlank() && bUri.isNotBlank() -> {
                val fLabel = sides.frontName.ifBlank { "Front" }
                val bLabel = sides.backName.ifBlank { "Back" }
                "$fLabel + $bLabel"
            }
            fUri.isNotBlank() -> sides.frontName.ifBlank { "Front Side" }
            else -> sides.backName.ifBlank { "Back Side" }
        }

        return Triple(payload, summaryMime, summaryName)
    }

    fun decode(fileUri: String, mimeType: String = "", fileName: String = ""): KycDocumentSides {
        val raw = fileUri.trim()
        if (raw.isBlank()) return KycDocumentSides()
        if (!raw.startsWith(PREFIX)) {
            return KycDocumentSides(
                frontUri = raw,
                frontMime = mimeType,
                frontName = fileName
            )
        }

        val body = raw.removePrefix(PREFIX)
        val map = mutableMapOf<String, String>()
        body.split("&").forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
                val k = part.substring(0, idx)
                val v = dec(part.substring(idx + 1))
                map[k] = v
            }
        }
        return KycDocumentSides(
            frontUri = map["fUri"].orEmpty(),
            frontMime = map["fMime"].orEmpty(),
            frontName = map["fName"].orEmpty(),
            backUri = map["bUri"].orEmpty(),
            backMime = map["bMime"].orEmpty(),
            backName = map["bName"].orEmpty()
        )
    }

    fun decode(doc: VehicleDocument): KycDocumentSides =
        decode(doc.fileUri, doc.mimeType, doc.fileName)
}
