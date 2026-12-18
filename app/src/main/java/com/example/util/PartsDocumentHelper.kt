package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.data.entity.Estimate
import com.example.data.entity.EstimateItem
import com.example.data.entity.InventoryStockItem
import com.example.data.entity.OemPart
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.suspendCancellableCoroutine
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.SAXParserFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

data class ParsedPartItem(
    val partName: String,
    val oemNumber: String = "",
    val quantity: Int = 1,
    val rate: Double = 0.0,
    val make: String = "",
    val model: String = "",
    val location: String = "",
    val quality: String = ""
)

data class DocumentImportResult(
    val fileName: String,
    val fileFormat: String, // "PDF" or "EXCEL"
    val items: List<ParsedPartItem>,
    val errorMessage: String? = null
)

data class OcrLineBox(
    val text: String,
    val left: Int,
    val top: Int,
    val bottom: Int
)

object PartsDocumentHelper {

    private val pdfBoxInitialized = AtomicBoolean(false)

    private fun ensurePdfBoxInitialized(context: Context) {
        if (pdfBoxInitialized.compareAndSet(false, true)) {
            PDFBoxResourceLoader.init(context.applicationContext)
        }
    }

    suspend fun parsePartsDocumentAsync(context: Context, uri: Uri): DocumentImportResult {
        val fileName = resolveDisplayName(context, uri)
        val mimeType = context.contentResolver.getType(uri)?.lowercase(Locale.US).orEmpty()
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)

        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return DocumentImportResult(fileName, "UNKNOWN", emptyList(), "Unable to read selected file.")

            if (bytes.isEmpty()) {
                return DocumentImportResult(fileName, "UNKNOWN", emptyList(), "Selected file is empty.")
            }

            val isImage = ext in setOf("jpg", "jpeg", "png", "webp", "bmp", "heic", "heif") ||
                    mimeType.startsWith("image/") ||
                    isImageMagicBytes(bytes)

            if (isImage) {
                val inputImage = InputImage.fromFilePath(context, uri)
                val visionText = recognizeTextSuspend(inputImage)
                val reconstructed = reconstructRowsFromVisionText(visionText)
                val parsed = parseLinesFromPdfText(reconstructed)
                return DocumentImportResult(
                    fileName = fileName,
                    fileFormat = "IMAGE",
                    items = parsed,
                    errorMessage = if (parsed.isEmpty()) {
                        "No clear spare parts rows detected in this image. Please upload a clearer photo of the parts list or invoice."
                    } else null
                )
            }

            parseBytesToPartsDocument(context, fileName, mimeType, ext, bytes)
        } catch (e: Exception) {
            DocumentImportResult(
                fileName = fileName,
                fileFormat = if (ext == "pdf") "PDF" else if (mimeType.startsWith("image/")) "IMAGE" else "EXCEL",
                items = emptyList(),
                errorMessage = e.localizedMessage ?: "Failed to parse $fileName"
            )
        }
    }

    fun parsePartsDocument(context: Context, uri: Uri): DocumentImportResult {
        val fileName = resolveDisplayName(context, uri)
        val mimeType = context.contentResolver.getType(uri)?.lowercase(Locale.US).orEmpty()
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)

        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return DocumentImportResult(fileName, "UNKNOWN", emptyList(), "Unable to read selected file.")

            if (bytes.isEmpty()) {
                return DocumentImportResult(fileName, "UNKNOWN", emptyList(), "Selected file is empty.")
            }
            parseBytesToPartsDocument(context, fileName, mimeType, ext, bytes)
        } catch (e: Exception) {
            DocumentImportResult(
                fileName = fileName,
                fileFormat = if (ext == "pdf") "PDF" else "EXCEL",
                items = emptyList(),
                errorMessage = e.localizedMessage ?: "Failed to parse $fileName"
            )
        }
    }

    private fun parseBytesToPartsDocument(
        context: Context,
        fileName: String,
        mimeType: String,
        ext: String,
        bytes: ByteArray
    ): DocumentImportResult {
        val isPdf = ext == "pdf" || mimeType.contains("pdf") ||
                (bytes.size >= 4 && bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() &&
                        bytes[2] == 'D'.code.toByte() && bytes[3] == 'F'.code.toByte())

        val isZipXlsx = ext == "xlsx" || mimeType.contains("spreadsheetml") ||
                (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())

        return when {
            isPdf -> {
                ensurePdfBoxInitialized(context)
                val text = ByteArrayInputStream(bytes).use { stream ->
                    PDDocument.load(stream).use { doc ->
                        PDFTextStripper().apply {
                            sortByPosition = true
                        }.getText(doc)
                    }
                }
                val parsed = parseLinesFromPdfText(text)
                DocumentImportResult(
                    fileName = fileName,
                    fileFormat = "PDF",
                    items = parsed,
                    errorMessage = if (parsed.isEmpty()) "No spare parts rows detected in PDF. If this PDF is a scanned photo, try uploading it as an Image screenshot." else null
                )
            }

            isZipXlsx -> {
                val grid = parseXlsxGrid(ByteArrayInputStream(bytes))
                val parsed = parseRowsFromGrid(grid)
                DocumentImportResult(
                    fileName = fileName,
                    fileFormat = "EXCEL",
                    items = parsed,
                    errorMessage = if (parsed.isEmpty()) "No spare parts rows found in Excel sheet." else null
                )
            }

            ext == "csv" || ext == "tsv" || ext == "txt" || mimeType.contains("csv") || mimeType.contains("text/") -> {
                val text = bytes.toString(Charsets.UTF_8)
                val grid = parseDelimitedText(text)
                val parsed = parseRowsFromGrid(grid)
                DocumentImportResult(
                    fileName = fileName,
                    fileFormat = "EXCEL",
                    items = parsed,
                    errorMessage = if (parsed.isEmpty()) "No spare parts rows found in CSV/text sheet." else null
                )
            }

            ext == "xls" || mimeType.contains("ms-excel") || mimeType.contains("excel") -> {
                val text = bytes.toString(Charsets.UTF_8)
                val grid = when {
                    text.contains("<Row", ignoreCase = true) && text.contains("<Cell", ignoreCase = true) ->
                        parseSpreadsheetXmlGrid(text)
                    text.contains("<tr", ignoreCase = true) && text.contains("<td", ignoreCase = true) ->
                        parseHtmlTableGrid(text)
                    else -> parseDelimitedText(text)
                }
                val parsed = if (grid.isNotEmpty()) parseRowsFromGrid(grid) else parseLinesFromPdfText(text)
                DocumentImportResult(
                    fileName = fileName,
                    fileFormat = "EXCEL",
                    items = parsed,
                    errorMessage = if (parsed.isEmpty()) "Legacy binary .xls could not be parsed. Please save/export as .xlsx or .csv and upload." else null
                )
            }

            else -> {
                val text = bytes.toString(Charsets.UTF_8)
                val grid = parseDelimitedText(text)
                val parsed = parseRowsFromGrid(grid)
                DocumentImportResult(
                    fileName = fileName,
                    fileFormat = "EXCEL",
                    items = parsed,
                    errorMessage = if (parsed.isEmpty()) "Unsupported or empty file format ($fileName)." else null
                )
            }
        }
    }

    private fun isImageMagicBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val isJpeg = (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xD8
        val isPng = (bytes[0].toInt() and 0xFF) == 0x89 && bytes[1] == 'P'.code.toByte() &&
                bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()
        val isWebp = bytes.size >= 12 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte()
        return isJpeg || isPng || isWebp
    }

    private suspend fun recognizeTextSuspend(inputImage: InputImage): Text {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return suspendCancellableCoroutine { cont ->
            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    recognizer.close()
                    if (cont.isActive) cont.resume(visionText)
                }
                .addOnFailureListener { e ->
                    recognizer.close()
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }
    }

    private fun reconstructRowsFromVisionText(visionText: Text): String {
        val boxes = mutableListOf<OcrLineBox>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val rect = line.boundingBox
                if (rect != null && line.text.isNotBlank()) {
                    boxes.add(OcrLineBox(line.text.trim(), rect.left, rect.top, rect.bottom))
                }
            }
        }
        return if (boxes.isEmpty()) visionText.text else reconstructRowsFromBoundingBoxes(boxes)
    }

    internal fun reconstructRowsFromBoundingBoxes(boxes: List<OcrLineBox>): String {
        if (boxes.isEmpty()) return ""
        val sorted = boxes.sortedWith(compareBy<OcrLineBox> { (it.top + it.bottom) / 2 }.thenBy { it.left })
        val rows = mutableListOf<MutableList<OcrLineBox>>()

        for (box in sorted) {
            val centerY = (box.top + box.bottom) / 2f
            val height = (box.bottom - box.top).coerceAtLeast(12).toFloat()
            val matchingRow = rows.lastOrNull()?.let { row ->
                val rowCenterY = row.map { (it.top + it.bottom) / 2f }.average().toFloat()
                val rowAvgHeight = row.map { (it.bottom - it.top).coerceAtLeast(12) }.average().toFloat()
                val tolerance = maxOf(10f, maxOf(height, rowAvgHeight) * 0.55f)
                if (abs(centerY - rowCenterY) <= tolerance) row else null
            }
            if (matchingRow != null) {
                matchingRow.add(box)
            } else {
                rows.add(mutableListOf(box))
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.left }.joinToString("   ") { it.text }
        }
    }

    fun copyUriToInternalPhoto(
        context: Context,
        uri: Uri,
        subDir: String = "oem_photos",
        prefix: String = "part"
    ): String? {
        return try {
            val dir = File(context.filesDir, subDir).apply { if (!exists()) mkdirs() }
            val targetFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")

            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

            val maxDim = 1280
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            if (bitmap != null) {
                FileOutputStream(targetFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
                }
                bitmap.recycle()
            } else {
                FileOutputStream(targetFile).use { out -> out.write(bytes) }
            }
            Uri.fromFile(targetFile).toString()
        } catch (_: Exception) {
            null
        }
    }

    fun copyUriToInternalDocument(
        context: Context,
        uri: Uri,
        subDir: String = "vehicle_docs",
        prefix: String = "doc"
    ): Triple<String, String, String>? {
        return try {
            val dir = File(context.filesDir, subDir).apply { if (!exists()) mkdirs() }
            val originalName = resolveDisplayName(context, uri)
            val resolvedMime = context.contentResolver.getType(uri)?.lowercase(Locale.US).orEmpty()
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            if (bytes.isEmpty()) return null

            val isPdf = resolvedMime.contains("pdf") ||
                originalName.endsWith(".pdf", ignoreCase = true) ||
                (bytes.size >= 4 && bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() &&
                    bytes[2] == 'D'.code.toByte() && bytes[3] == 'F'.code.toByte())

            if (isPdf) {
                val targetFile = File(dir, "${prefix}_${System.currentTimeMillis()}.pdf")
                FileOutputStream(targetFile).use { out ->
                    out.write(bytes)
                    out.flush()
                }
                Triple(Uri.fromFile(targetFile).toString(), "application/pdf", originalName)
            } else {
                val targetFile = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val maxDim = 1800
                var sampleSize = 1
                while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                if (bitmap != null) {
                    FileOutputStream(targetFile).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                    }
                    bitmap.recycle()
                } else {
                    FileOutputStream(targetFile).use { out -> out.write(bytes) }
                }
                Triple(Uri.fromFile(targetFile).toString(), "image/jpeg", originalName)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun inferOemMakeAndCategory(partName: String, fallbackMake: String = "Universal"): Pair<String, String> {
        val lower = partName.lowercase(Locale.US)
        val detectedMake = when {
            lower.contains("tata") || lower.contains("nexon") || lower.contains("harrier") || lower.contains("punch") || lower.contains("tiago") || lower.contains("altroz") -> "Tata"
            lower.contains("hyundai") || lower.contains("creta") || lower.contains("i20") || lower.contains("i10") || lower.contains("verna") || lower.contains("venue") -> "Hyundai"
            lower.contains("maruti") || lower.contains("suzuki") || lower.contains("swift") || lower.contains("ertiga") || lower.contains("baleno") || lower.contains("dzire") || lower.contains("brezza") -> "Maruti Suzuki"
            lower.contains("mahindra") || lower.contains("scorpio") || lower.contains("xuv") || lower.contains("thar") || lower.contains("bolero") -> "Mahindra"
            lower.contains("honda") || lower.contains("city") || lower.contains("amaze") -> "Honda"
            lower.contains("toyota") || lower.contains("innova") || lower.contains("fortuner") -> "Toyota"
            lower.contains("kia") || lower.contains("seltos") || lower.contains("sonet") -> "Kia"
            else -> fallbackMake
        }
        val detectedCategory = when {
            lower.contains("front bumper") || (lower.contains("bumper") && !lower.contains("rear")) -> "Front Bumper"
            lower.contains("rear bumper") -> "Rear Bumper"
            lower.contains("bonnet") || lower.contains("hood") -> "Bonnet"
            lower.contains("fender") -> "Fender"
            lower.contains("headlight") || lower.contains("headlamp") -> "Headlight"
            lower.contains("tail") && (lower.contains("lamp") || lower.contains("light")) -> "Tail Lamp"
            lower.contains("radiator") -> "Radiator"
            lower.contains("condenser") -> "Condenser"
            lower.contains("airbag") -> "Airbag Parts"
            lower.contains("orvm") || lower.contains("mirror") -> "Mirror / ORVM"
            lower.contains("suspension") || lower.contains("lower arm") || lower.contains("shocker") || lower.contains("strut") -> "Suspension Parts"
            lower.contains("door") -> "Door Parts"
            lower.contains("ac ") || lower.contains("compressor") -> "AC Parts"
            lower.contains("engine") -> "Engine Parts"
            else -> "Other"
        }
        return detectedMake to detectedCategory
    }

    fun resolveDisplayName(context: Context, uri: Uri): String {
        if (uri.scheme == "file") {
            return File(uri.path ?: "parts_list").name
        }
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    cursor.getString(idx)
                } else null
            } ?: uri.lastPathSegment ?: "parts_list"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "parts_list"
        }
    }

    // --- OpenXML (.xlsx) Reader using ZipInputStream + XmlPullParser ---

    internal fun parseXlsxGrid(inputStream: InputStream): List<List<String>> {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(inputStream).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    entries[entry.name.lowercase(Locale.US)] = zip.readBytes()
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val sharedStringsBytes = entries["xl/sharedstrings.xml"]
        val sharedStrings = if (sharedStringsBytes != null) {
            parseSharedStrings(ByteArrayInputStream(sharedStringsBytes))
        } else {
            emptyList()
        }

        // Pick sheet1.xml first, or any worksheet XML
        val sheetKey = entries.keys.firstOrNull { it == "xl/worksheets/sheet1.xml" }
            ?: entries.keys.sorted().firstOrNull { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
            ?: return emptyList()

        val sheetBytes = entries[sheetKey] ?: return emptyList()
        return parseWorksheetXml(ByteArrayInputStream(sheetBytes), sharedStrings)
    }

    private fun parseSharedStrings(inputStream: InputStream): List<String> {
        val result = mutableListOf<String>()
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newSAXParser()

        parser.parse(inputStream, object : DefaultHandler() {
            private var inSi = false
            private var inT = false
            private val sb = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = (qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()).substringAfterLast(':')
                when (tag) {
                    "si" -> {
                        inSi = true
                        sb.setLength(0)
                    }
                    "t" -> if (inSi) inT = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inSi && inT) {
                    sb.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = (qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()).substringAfterLast(':')
                when (tag) {
                    "t" -> inT = false
                    "si" -> {
                        if (inSi) {
                            result.add(sb.toString().trim())
                            inSi = false
                        }
                    }
                }
            }
        })
        return result
    }

    private fun parseWorksheetXml(
        inputStream: InputStream,
        sharedStrings: List<String>
    ): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newSAXParser()

        parser.parse(inputStream, object : DefaultHandler() {
            private var currentRow: MutableList<String>? = null
            private var currentColIndex = -1
            private var currentCellType = ""
            private var capturingValue = false
            private val valueBuilder = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = (qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()).substringAfterLast(':')
                when (tag) {
                    "row" -> currentRow = mutableListOf()
                    "c" -> {
                        val cellRef = attributes?.getValue("r").orEmpty()
                        currentColIndex = if (cellRef.isNotEmpty()) columnRefToIndex(cellRef) else (currentRow?.size ?: 0)
                        currentCellType = attributes?.getValue("t").orEmpty()
                        valueBuilder.setLength(0)
                        capturingValue = false
                    }
                    "v" -> {
                        valueBuilder.setLength(0)
                        capturingValue = true
                    }
                    "t" -> if (currentCellType == "inlineStr") {
                        capturingValue = true
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (capturingValue) {
                    valueBuilder.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = (qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()).substringAfterLast(':')
                when (tag) {
                    "v", "t" -> capturingValue = false
                    "c" -> {
                        val row = currentRow
                        if (row != null && currentColIndex >= 0) {
                            while (row.size <= currentColIndex) {
                                row.add("")
                            }
                            val rawValue = valueBuilder.toString()
                            val resolved = when (currentCellType) {
                                "s" -> {
                                    val idx = rawValue.trim().toIntOrNull()
                                    if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else rawValue
                                }
                                "b" -> if (rawValue.trim() == "1") "TRUE" else "FALSE"
                                else -> rawValue.trim()
                            }
                            row[currentColIndex] = resolved
                        }
                    }
                    "row" -> {
                        val row = currentRow
                        if (row != null && row.any { it.isNotBlank() }) {
                            rows.add(row)
                        }
                        currentRow = null
                    }
                }
            }
        })
        return rows
    }

    internal fun columnRefToIndex(cellRef: String): Int {
        var col = 0
        for (ch in cellRef) {
            if (ch.isLetter()) {
                col = col * 26 + (ch.uppercaseChar() - 'A' + 1)
            } else {
                break
            }
        }
        return (col - 1).coerceAtLeast(0)
    }

    // --- CSV / TSV / SpreadsheetML / HTML Table Parsers ---

    internal fun parseDelimitedText(text: String): List<List<String>> {
        val cleanText = text.removePrefix("\uFEFF")
        val lines = cleanText.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()

        val firstSample = lines.take(5).joinToString("\n")
        val delimiter = when {
            firstSample.count { it == '\t' } >= lines.take(5).size -> '\t'
            firstSample.count { it == ';' } >= lines.take(5).size && firstSample.count { it == ',' } == 0 -> ';'
            else -> ','
        }

        return lines.map { parseCsvLine(it, delimiter) }
    }

    private fun parseCsvLine(line: String, delimiter: Char): List<String> {
        val cells = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    cells.add(sb.toString().trim())
                    sb.setLength(0)
                }
                else -> sb.append(ch)
            }
            i++
        }
        cells.add(sb.toString().trim())
        return cells
    }

    private fun parseSpreadsheetXmlGrid(xml: String): List<List<String>> {
        val rowRegex = Regex("<Row[^>]*>(.*?)</Row>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val dataRegex = Regex("<Data[^>]*>(.*?)</Data>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        return rowRegex.findAll(xml).map { rowMatch ->
            dataRegex.findAll(rowMatch.groupValues[1]).map {
                it.groupValues[1].replace(Regex("<[^>]+>"), "").trim()
            }.toList()
        }.filter { row -> row.any { it.isNotBlank() } }.toList()
    }

    private fun parseHtmlTableGrid(html: String): List<List<String>> {
        val rowRegex = Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val cellRegex = Regex("<t[dh][^>]*>(.*?)</t[dh]>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        return rowRegex.findAll(html).map { rowMatch ->
            cellRegex.findAll(rowMatch.groupValues[1]).map {
                it.groupValues[1].replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
            }.toList()
        }.filter { row -> row.any { it.isNotBlank() } }.toList()
    }

    // --- Smart Column Detection for Grid Data (Excel / CSV) ---

    internal fun normalizeOemCell(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        // Fix Excel storing integer OEM numbers like "5424541001.0" or "5.424541001E9"
        if (Regex("^\\d+\\.0+$").matches(trimmed)) {
            return trimmed.substringBefore('.')
        }
        if (Regex("^\\d+(\\.\\d+)?[Ee][+-]?\\d+$").matches(trimmed)) {
            val bd = runCatching { java.math.BigDecimal(trimmed).toBigInteger().toString() }.getOrNull()
            if (!bd.isNullOrBlank()) return bd
        }
        return trimmed
    }

    internal fun parseRowsFromGrid(grid: List<List<String>>): List<ParsedPartItem> {
        if (grid.isEmpty()) return emptyList()

        var headerRowIndex = -1
        var srCol = -1
        var nameCol = -1
        var oemCol = -1
        var qtyCol = -1
        var rateCol = -1
        var makeCol = -1
        var modelCol = -1
        var locationCol = -1
        var qualityCol = -1

        // Look through first 15 rows for header names
        for (r in 0 until minOf(15, grid.size)) {
            val row = grid[r]
            var detectedName = -1
            var detectedOem = -1
            var detectedQty = -1
            var detectedRate = -1
            var detectedSr = -1
            var detectedAmountFallback = -1
            var detectedMake = -1
            var detectedModel = -1
            var detectedLocation = -1
            var detectedQuality = -1

            row.forEachIndexed { idx, raw ->
                val cell = raw.trim().removePrefix("\uFEFF").lowercase(Locale.US)
                    .replace(Regex("\\s+"), " ")
                when {
                    cell == "#" || cell == "sr" || cell == "sr." || cell == "sr no" || cell == "sr. no" ||
                        cell == "sr.no" || cell == "s.no" || cell == "sl no" || cell == "sl.no" || cell == "s no" ->
                        detectedSr = idx
                    cell.contains("part name") || cell.contains("parts name") || cell.contains("spare part") ||
                        cell.contains("description") || cell.contains("item name") || cell.contains("particular") ||
                        cell == "part" || cell == "parts" || cell == "item" || cell == "name" ->
                        if (detectedName == -1) detectedName = idx
                    cell.contains("oem") || cell.contains("part no") || cell.contains("parts no") ||
                        cell.contains("part number") || cell.contains("parts number") ||
                        cell.contains("part_no") || cell.contains("parts_no") ||
                        cell.contains("oe no") || cell.contains("sku") ||
                        cell.contains("part code") || cell.contains("parts code") || cell == "code" ->
                        if (detectedOem == -1) detectedOem = idx
                    cell.contains("quality") || cell.contains("grade") || cell.contains("condition") ||
                        cell.contains("make/quality") || cell.contains("type/quality") ->
                        if (detectedQuality == -1) detectedQuality = idx
                    cell.contains("qty") || cell.contains("qnty") || cell.contains("quantity") ||
                        cell.contains("stock") || cell == "nos" || cell == "nos." || cell == "pcs" || cell == "unit" ->
                        if (detectedQty == -1) detectedQty = idx
                    cell.contains("rate") || cell.contains("unit price") || cell.contains("item price") ||
                        cell.contains("mrp") || cell.contains("sell") || cell == "price" || cell == "cost" ->
                        if (detectedRate == -1) detectedRate = idx
                    cell.contains("amount") || cell.contains("total") ->
                        if (detectedAmountFallback == -1) detectedAmountFallback = idx
                    cell.contains("company") || cell == "make" || cell == "brand" || cell.contains("vehicle make") ->
                        if (detectedMake == -1) detectedMake = idx
                    cell == "model" || cell.contains("vehicle model") || cell.contains("car model") ->
                        if (detectedModel == -1) detectedModel = idx
                    cell.contains("location") || cell.contains("rack") || cell.contains("shelf") || cell == "bin" ->
                        if (detectedLocation == -1) detectedLocation = idx
                }
            }

            if (row.count { it.isNotBlank() } >= 2 &&
                ((detectedName != -1 && (detectedOem != -1 || detectedQty != -1 || detectedRate != -1 || detectedQuality != -1 || detectedSr != -1)) ||
                    (detectedOem != -1 && (detectedQty != -1 || detectedRate != -1)) ||
                    (detectedName != -1 && row.count { it.isNotBlank() } >= 2))
            ) {
                headerRowIndex = r
                srCol = detectedSr
                nameCol = detectedName
                oemCol = detectedOem
                qtyCol = detectedQty
                rateCol = if (detectedRate != -1) detectedRate else detectedAmountFallback
                makeCol = detectedMake
                modelCol = detectedModel
                locationCol = detectedLocation
                qualityCol = detectedQuality
                break
            }
        }

        val dataRows = if (headerRowIndex != -1) grid.drop(headerRowIndex + 1) else grid
        val parsed = mutableListOf<ParsedPartItem>()

        for (row in dataRows) {
            val nonEmpty = row.map { it.trim() }.filter { it.isNotEmpty() }
            if (nonEmpty.isEmpty()) continue

            if (nameCol != -1) {
                val partName = row.getOrNull(nameCol)?.trim().orEmpty()
                if (partName.isBlank() || isNonPartSummaryOrHeaderLine(partName.lowercase(Locale.US))) continue
                if (partName.all { it.isDigit() || it == '.' }) continue

                val rawOem = if (oemCol != -1) row.getOrNull(oemCol)?.trim().orEmpty() else ""
                val oem = normalizeOemCell(rawOem)
                val qtyRaw = if (qtyCol != -1) parseNumericValue(row.getOrNull(qtyCol))?.toInt() else null
                val qty = (qtyRaw ?: 1).coerceIn(0, 99999)
                val rateVal = if (rateCol != -1) parseNumericValue(row.getOrNull(rateCol)) ?: 0.0 else 0.0
                val makeVal = if (makeCol != -1) row.getOrNull(makeCol)?.trim().orEmpty() else ""
                val modelVal = if (modelCol != -1) row.getOrNull(modelCol)?.trim().orEmpty() else ""
                val locVal = if (locationCol != -1) row.getOrNull(locationCol)?.trim().orEmpty() else ""
                val qualVal = if (qualityCol != -1) row.getOrNull(qualityCol)?.trim().orEmpty() else ""

                parsed.add(
                    ParsedPartItem(
                        partName = partName,
                        oemNumber = oem,
                        quantity = qty,
                        rate = rateVal,
                        make = makeVal,
                        model = modelVal,
                        location = locVal,
                        quality = qualVal
                    )
                )
            } else {
                val lowerJoined = nonEmpty.joinToString(" ").lowercase(Locale.US)
                if (isNonPartSummaryOrHeaderLine(lowerJoined)) continue
                val heuristic = parseColumnsToPart(nonEmpty) ?: parseSingleTableLine(nonEmpty.joinToString("   "))
                if (heuristic != null) {
                    parsed.add(heuristic)
                }
            }
        }
        return parsed
    }

    // --- Smart PDF Text Table Parser ---

    internal fun parseLinesFromPdfText(rawText: String): List<ParsedPartItem> {
        val result = mutableListOf<ParsedPartItem>()
        val lines = rawText.lines()
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.length < 3) continue
            val lower = line.lowercase(Locale.US)
            if (isNonPartSummaryOrHeaderLine(lower)) continue
            val item = parseSingleTableLine(line)
            if (item != null) {
                result.add(item)
            }
        }
        return result
    }

    private fun isNonPartSummaryOrHeaderLine(lower: String): Boolean {
        val trimmed = lower.trim()
        if (trimmed == "total" ||
            Regex("^(net\\s+|sub\\s*|grand\\s+)?total(\\s*[:\\-=]|\\s+[\\d.,₹rsinr\\s-]+)?$").matches(trimmed) ||
            Regex("^(c|s|i)?gst(\\s*@?\\s*\\d+(?:\\.\\d+)?%?)?(\\s*[:\\-=]|\\s+[\\d.,₹rsinr\\s-]+)*$").matches(trimmed) ||
            Regex("^(discount|round\\s*off|net\\s+payable|amount\\s+payable)(\\s*[:\\-=]|\\s+[\\d.,₹rsinr\\s-]+)*$").matches(trimmed)
        ) {
            return true
        }
        val skipPhrases = listOf(
            "ak motors", "amravati", "navsari ring road", "mannat palace", "helpline",
            "estimate no", "customer:", "mobile:", "vehicle:", "variant:", "status:",
            "spare part description", "oem part no", "terms & conditions", "estimates are valid",
            "oem spare parts are ordered", "hidden accidental damages", "customer signature",
            "for ak motors", "parts total", "labour charges", "denting & sheet",
            "painting & primer", "mechanical & electrical", "consumables / other",
            "special discount", "grand estimate", "grand total", "sub total", "subtotal",
            "total amount", "gstin", "invoice no", "purchase order", "authorized signatory",
            "sr no", "s.no", "part name", "parts name", "parts number", "parts quality", "parts rate", "labour & workshop"
        )
        return skipPhrases.any { trimmed.contains(it) }
    }

    internal fun parseSingleTableLine(rawLine: String): ParsedPartItem? {
        val cleanedLine = rawLine.trim()
            .replace("₹", " ")
            .replace("Rs.", " ", ignoreCase = true)
            .replace("INR", " ", ignoreCase = true)
            .trim()
        if (cleanedLine.isBlank()) return null

        // Check if delimited by tabs or 2+ spaces or pipes
        val columns = cleanedLine.split(Regex("\\t|\\s{2,}|\\s*\\|\\s*"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (columns.size >= 2) {
            return parseColumnsToPart(columns)
        }

        // Single-space separated line (e.g. "1 Front Bumper Assembly 5424541001 2 4,900.00 9,800.00")
        val tokens = cleanedLine.split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        if (tokens.isEmpty()) return null

        // Strip leading serial number ("1", "1.", "01)")
        if (tokens.size >= 2 && tokens[0].trimEnd('.', ')').all { it.isDigit() } && tokens[0].length <= 3) {
            tokens.removeAt(0)
        }
        if (tokens.isEmpty()) return null

        // Pull trailing numeric tokens (Amount/Total, Rate, Qty) from right to left
        val trailingNumbers = mutableListOf<Double>()
        while (tokens.size > 1) {
            val num = parseNumericValue(tokens.last())
            if (num != null && !looksLikeOemCode(tokens.last())) {
                trailingNumbers.add(0, num)
                tokens.removeAt(tokens.lastIndex)
                if (trailingNumbers.size >= 3) break
            } else {
                break
            }
        }

        // Now check if last remaining token looks like an OEM Part Number (has digits + letters or len >= 6 digits)
        var oemNo = ""
        if (tokens.size > 1 && looksLikeOemCode(tokens.last())) {
            oemNo = tokens.removeAt(tokens.lastIndex)
        }

        val partName = tokens.joinToString(" ").trim(' ', '-', ':', '|')
        if (partName.length < 2 || partName.all { it.isDigit() || it == '.' }) return null

        var qty = 1
        var rate = 0.0

        when (trailingNumbers.size) {
            1 -> {
                val n = trailingNumbers[0]
                if (n <= 20 && abs(n - n.toInt()) < 0.001) {
                    qty = n.toInt().coerceAtLeast(1)
                } else {
                    rate = n
                }
            }
            2 -> {
                val n0 = trailingNumbers[0]
                val n1 = trailingNumbers[1]
                if (n0 <= 100 && abs(n0 - n0.toInt()) < 0.001 && n1 >= n0) {
                    qty = n0.toInt().coerceAtLeast(1)
                    rate = n1
                } else {
                    rate = n0
                }
            }
            3 -> {
                val qCandidate = trailingNumbers[0].toInt().coerceIn(1, 999)
                val rCandidate = trailingNumbers[1]
                val totalCandidate = trailingNumbers[2]
                qty = qCandidate
                rate = when {
                    abs(qCandidate * rCandidate - totalCandidate) <= maxOf(5.0, totalCandidate * 0.02) -> rCandidate
                    rCandidate <= 0.0 && totalCandidate > 0.0 && qCandidate > 0 -> totalCandidate / qCandidate.toDouble()
                    else -> rCandidate
                }
            }
        }

        return ParsedPartItem(
            partName = partName,
            oemNumber = normalizeOemCell(oemNo),
            quantity = qty,
            rate = rate
        )
    }

    private fun parseColumnsToPart(rawCols: List<String>): ParsedPartItem? {
        val cols = rawCols.toMutableList()
        if (cols.size >= 2 && cols[0].trimEnd('.', ')').all { it.isDigit() } && cols[0].length <= 3) {
            cols.removeAt(0)
        }
        if (cols.isEmpty()) return null

        val trailingNums = mutableListOf<Double>()
        while (cols.size > 1) {
            val n = parseNumericValue(cols.last())
            if (n != null && !looksLikeOemCode(cols.last())) {
                trailingNums.add(0, n)
                cols.removeAt(cols.lastIndex)
                if (trailingNums.size >= 3) break
            } else {
                break
            }
        }

        var oemNo = ""
        if (cols.size > 1 && looksLikeOemCode(cols.last())) {
            oemNo = cols.removeAt(cols.lastIndex)
        } else if (cols.size >= 3 && cols[1].length in 4..24) {
            oemNo = cols.removeAt(1)
        }

        val partName = cols.joinToString(" ").trim()
        if (partName.length < 2 || partName.all { it.isDigit() || it == '.' }) return null

        var qty = 1
        var rate = 0.0
        when (trailingNums.size) {
            1 -> rate = trailingNums[0]
            2 -> {
                if (trailingNums[0] <= 100 && abs(trailingNums[0] - trailingNums[0].toInt()) < 0.001) {
                    qty = trailingNums[0].toInt().coerceAtLeast(1)
                    rate = trailingNums[1]
                } else {
                    rate = trailingNums[0]
                }
            }
            3 -> {
                qty = trailingNums[0].toInt().coerceIn(1, 999)
                rate = trailingNums[1]
            }
        }

        return ParsedPartItem(
            partName = partName,
            oemNumber = normalizeOemCell(oemNo),
            quantity = qty,
            rate = rate
        )
    }

    private fun looksLikeOemCode(token: String): Boolean {
        val cleaned = token.trim(',', ';', '(', ')')
        if (cleaned.length < 5) return false
        val hasLetter = cleaned.any { it.isLetter() }
        val hasDigit = cleaned.any { it.isDigit() }
        // Either alphanumeric SKU like 71711M74L00 / 97606-M1000, OR pure 6-14 digit integer without commas/decimals
        return (hasLetter && hasDigit && cleaned.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '/' }) ||
                (!cleaned.contains(',') && !cleaned.contains('.') && cleaned.length in 6..14 && cleaned.all { it.isDigit() })
    }

    internal fun parseNumericValue(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .replace("₹", "")
            .replace("Rs.", "", ignoreCase = true)
            .replace("INR", "", ignoreCase = true)
            .replace(",", "")
            .trim()
        if (cleaned.isEmpty()) return null
        return cleaned.toDoubleOrNull()
    }

    // --- OpenXML (.xlsx) Excel Exporter ---

    fun generateEstimateExcel(
        context: Context,
        estimate: Estimate,
        items: List<EstimateItem>
    ): File {
        val safeReg = estimate.registrationNumber.replace(Regex("[^A-Za-z0-9_-]"), "")
        val suffix = estimate.estimateNumber.takeLast(4).replace(Regex("[^A-Za-z0-9_-]"), "")
        val fileName = "AKM_PARTS_EST_${safeReg}_${suffix}.xlsx"
        val outFile = File(context.cacheDir, fileName)
        writeEstimateWorkbook(outFile, estimate, items)
        return outFile
    }

    internal fun writeEstimateWorkbook(
        outFile: File,
        estimate: Estimate,
        items: List<EstimateItem>
    ) {
        val rows = buildExcelRows(estimate, items)
        val sheetXml = buildSheetXml(rows, listOf(6, 36, 20, 8, 14, 16))
        writeXlsxFile(outFile, "Estimate Parts", sheetXml)
    }

    fun generateOemCatalogueExcel(
        context: Context,
        parts: List<OemPart>
    ): File {
        val fileName = "AKM_OEM_SPARES_MASTER_${parts.size}.xlsx"
        val outFile = File(context.cacheDir, fileName)
        writeOemCatalogueWorkbook(outFile, parts)
        return outFile
    }

    internal fun writeOemCatalogueWorkbook(
        outFile: File,
        parts: List<OemPart>
    ) {
        val rows = mutableListOf<List<ExcelCell>>()
        rows.add(listOf(ExcelCell.Text("AK MOTORS AMRAVATI - OEM SPARE PARTS MASTER CATALOGUE", styleIndex = 1)))
        rows.add(listOf(ExcelCell.Text("Navsari Ring Road, In Front of Mannat Palace, Amravati - 444601 | Ph: +91 8788552484")))
        rows.add(emptyList())
        rows.add(
            listOf(
                ExcelCell.Text("#", styleIndex = 2),
                ExcelCell.Text("Part Name", styleIndex = 2),
                ExcelCell.Text("OEM Part No.", styleIndex = 2),
                ExcelCell.Text("Make", styleIndex = 2),
                ExcelCell.Text("Model", styleIndex = 2),
                ExcelCell.Text("Category", styleIndex = 2),
                ExcelCell.Text("Stock", styleIndex = 2),
                ExcelCell.Text("Rack", styleIndex = 2),
                ExcelCell.Text("Buy Rate (INR)", styleIndex = 2),
                ExcelCell.Text("Sell Rate (INR)", styleIndex = 2),
                ExcelCell.Text("Supplier", styleIndex = 2)
            )
        )
        parts.forEachIndexed { idx, part ->
            rows.add(
                listOf(
                    ExcelCell.Num((idx + 1).toDouble()),
                    ExcelCell.Text(part.partName),
                    ExcelCell.Text(part.oemPartNumber),
                    ExcelCell.Text(part.vehicleMake),
                    ExcelCell.Text(part.vehicleModel),
                    ExcelCell.Text(part.category),
                    ExcelCell.Num(part.stockQuantity.toDouble()),
                    ExcelCell.Text(part.rackLocation),
                    ExcelCell.Num(part.defaultPurchasePrice, styleIndex = 3),
                    ExcelCell.Num(part.defaultSellingPrice, styleIndex = 3),
                    ExcelCell.Text(part.preferredSupplier)
                )
            )
        }
        val sheetXml = buildSheetXml(rows, listOf(6, 32, 20, 15, 16, 16, 8, 12, 14, 14, 22))
        writeXlsxFile(outFile, "OEM Master", sheetXml)
    }

    fun generatePhysicalInventoryExcel(
        context: Context,
        items: List<InventoryStockItem>,
        companyFilter: String = "All"
    ): File {
        val safeComp = companyFilter.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val fileName = "AKM_INSTORE_STOCK_${safeComp}_${System.currentTimeMillis().toString().takeLast(5)}.xlsx"
        val outFile = File(context.cacheDir, fileName)
        writePhysicalInventoryWorkbook(outFile, items)
        return outFile
    }

    internal fun writePhysicalInventoryWorkbook(outFile: File, items: List<InventoryStockItem>) {
        val rows = mutableListOf<List<ExcelCell>>()
        rows.add(listOf(ExcelCell.Text("AK MOTORS AMRAVATI - CENTRAL PHYSICAL INVENTORY (IN-STORE STOCK)", styleIndex = 1)))
        rows.add(listOf(ExcelCell.Text("Navsari Ring Road, In Front of Mannat Palace, Amravati - 444601 | Ph: +91 8788552484")))
        rows.add(emptyList())
        rows.add(
            listOf(
                ExcelCell.Text("#", styleIndex = 2),
                ExcelCell.Text("Company", styleIndex = 2),
                ExcelCell.Text("Model", styleIndex = 2),
                ExcelCell.Text("Part Name", styleIndex = 2),
                ExcelCell.Text("Part Number", styleIndex = 2),
                ExcelCell.Text("Price", styleIndex = 2),
                ExcelCell.Text("Stock Quantity", styleIndex = 2),
                ExcelCell.Text("Location", styleIndex = 2),
                ExcelCell.Text("Stock Value", styleIndex = 2),
                ExcelCell.Text("Notes", styleIndex = 2)
            )
        )
        var totalValue = 0.0
        var totalQty = 0
        items.forEachIndexed { idx, item ->
            val lineValue = item.price * item.stockQuantity
            totalValue += lineValue
            totalQty += item.stockQuantity
            rows.add(
                listOf(
                    ExcelCell.Num((idx + 1).toDouble()),
                    ExcelCell.Text(item.companyMake),
                    ExcelCell.Text(item.vehicleModel),
                    ExcelCell.Text(item.partName),
                    ExcelCell.Text(item.oemPartNumber),
                    ExcelCell.Num(item.price, styleIndex = 3),
                    ExcelCell.Num(item.stockQuantity.toDouble()),
                    ExcelCell.Text(item.location),
                    ExcelCell.Num(lineValue, styleIndex = 3),
                    ExcelCell.Text(item.notes)
                )
            )
        }
        rows.add(emptyList())
        rows.add(
            listOf(
                ExcelCell.Text(""),
                ExcelCell.Text("TOTAL STOCK SUMMARY", styleIndex = 1),
                ExcelCell.Text("${items.size} SKUs"),
                ExcelCell.Text(""),
                ExcelCell.Text(""),
                ExcelCell.Text(""),
                ExcelCell.Num(totalQty.toDouble(), styleIndex = 1),
                ExcelCell.Text(""),
                ExcelCell.Num(totalValue, styleIndex = 4),
                ExcelCell.Text("")
            )
        )
        val sheetXml = buildSheetXml(rows, listOf(6, 16, 16, 32, 20, 14, 14, 15, 16, 24))
        writeXlsxFile(outFile, "In-Store Stock", sheetXml)
    }

    private fun writeXlsxFile(outFile: File, sheetName: String, sheetXml: String) {
        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="${escapeXml(sheetName)}" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""

        ZipOutputStream(FileOutputStream(outFile)).use { zip ->
            writeZipEntry(zip, "[Content_Types].xml", CONTENT_TYPES_XML)
            writeZipEntry(zip, "_rels/.rels", ROOT_RELS_XML)
            writeZipEntry(zip, "xl/workbook.xml", workbookXml)
            writeZipEntry(zip, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML)
            writeZipEntry(zip, "xl/styles.xml", STYLES_XML)
            writeZipEntry(zip, "xl/worksheets/sheet1.xml", sheetXml)
        }
    }

    private sealed class ExcelCell(val styleIndex: Int) {
        class Text(val value: String, styleIndex: Int = 0) : ExcelCell(styleIndex)
        class Num(val value: Double, styleIndex: Int = 0) : ExcelCell(styleIndex)
    }

    private fun buildExcelRows(estimate: Estimate, items: List<EstimateItem>): List<List<ExcelCell>> {
        val rows = mutableListOf<List<ExcelCell>>()
        rows.add(listOf(ExcelCell.Text("AK MOTORS AMRAVATI - DISTRIBUTION ESTIMATE & PARTS LIST", styleIndex = 1)))
        rows.add(listOf(ExcelCell.Text("Navsari Ring Road, In Front of Mannat Palace, Amravati - 444601 | Ph: +91 8788552484")))
        rows.add(
            listOf(
                ExcelCell.Text("Estimate No: ${estimate.estimateNumber}"),
                ExcelCell.Text("Date: ${estimate.estimateDate}"),
                ExcelCell.Text("Vehicle: ${estimate.registrationNumber}"),
                ExcelCell.Text("Model: ${estimate.makeAndModel}"),
                ExcelCell.Text("Customer: ${estimate.customerName.ifEmpty { "N/A" }}")
            )
        )
        rows.add(emptyList())
        rows.add(
            listOf(
                ExcelCell.Text("#", styleIndex = 2),
                ExcelCell.Text("Part Name", styleIndex = 2),
                ExcelCell.Text("OEM Part No.", styleIndex = 2),
                ExcelCell.Text("Qty", styleIndex = 2),
                ExcelCell.Text("Rate (INR)", styleIndex = 2),
                ExcelCell.Text("Amount (INR)", styleIndex = 2)
            )
        )

        var partsTotal = 0.0
        items.forEachIndexed { idx, it ->
            val rate = if (it.sellingPrice > 0) it.sellingPrice else it.purchasePrice
            val amount = it.quantity * rate
            partsTotal += amount
            rows.add(
                listOf(
                    ExcelCell.Num((idx + 1).toDouble()),
                    ExcelCell.Text(it.partName),
                    ExcelCell.Text(it.oemNumber),
                    ExcelCell.Num(it.quantity.toDouble()),
                    ExcelCell.Num(rate, styleIndex = 3),
                    ExcelCell.Num(amount, styleIndex = 3)
                )
            )
        }

        val workshopTotal = estimate.labourCharges + estimate.dentingCharges +
                estimate.paintingCharges + estimate.mechanicalCharges + estimate.otherCharges
        val grandTotal = (partsTotal + workshopTotal - estimate.discount).coerceAtLeast(0.0)

        rows.add(emptyList())
        rows.add(listOf(ExcelCell.Text(""), ExcelCell.Text("Spare Parts Subtotal", styleIndex = 1), ExcelCell.Text(""), ExcelCell.Text(""), ExcelCell.Text(""), ExcelCell.Num(partsTotal, styleIndex = 4)))
        if (workshopTotal > 0) {
            rows.add(listOf(ExcelCell.Text(""), ExcelCell.Text("Labour & Workshop Charges"), ExcelCell.Text(""), ExcelCell.Text(""), ExcelCell.Text(""), ExcelCell.Num(workshopTotal, styleIndex = 3)))
        }
        if (estimate.discount > 0) {
            rows.add(listOf(ExcelCell.Text(""), ExcelCell.Text("Discount (-)"), ExcelCell.Text(""), ExcelCell.Text(""), ExcelCell.Text(""), ExcelCell.Num(-estimate.discount, styleIndex = 3)))
        }
        rows.add(listOf(ExcelCell.Text(""), ExcelCell.Text("GRAND ESTIMATE TOTAL", styleIndex = 1), ExcelCell.Text(""), ExcelCell.Text(""), ExcelCell.Text(""), ExcelCell.Num(grandTotal, styleIndex = 4)))
        return rows
    }

    private fun buildSheetXml(rows: List<List<ExcelCell>>, colWidths: List<Int>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<cols>")
        colWidths.forEachIndexed { idx, width ->
            val c = idx + 1
            sb.append("""<col min="$c" max="$c" width="$width" customWidth="1"/>""")
        }
        sb.append("</cols>")
        sb.append("<sheetData>")
        rows.forEachIndexed { rowIdx, cells ->
            val rNum = rowIdx + 1
            sb.append("""<row r="$rNum">""")
            cells.forEachIndexed { colIdx, cell ->
                val ref = "${indexToColRef(colIdx)}$rNum"
                when (cell) {
                    is ExcelCell.Text -> {
                        sb.append("""<c r="$ref" t="inlineStr" s="${cell.styleIndex}"><is><t>${escapeXml(cell.value)}</t></is></c>""")
                    }
                    is ExcelCell.Num -> {
                        sb.append("""<c r="$ref" s="${cell.styleIndex}"><v>${cell.value}</v></c>""")
                    }
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun indexToColRef(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun escapeXml(input: String): String {
        return buildString(input.length) {
            for (ch in input) {
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> if (ch.code >= 0x20 || ch == '\t' || ch == '\n' || ch == '\r') append(ch)
                }
            }
        }
    }

    private fun writeZipEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, chooserTitle))
        }.onFailure {
            Toast.makeText(context, "No app available to share this file", Toast.LENGTH_SHORT).show()
        }
    }

    fun downloadFileToPublicFolder(context: Context, sourceFile: File, mimeType: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, sourceFile.name)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AKMotors")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore insert failed")
                resolver.openOutputStream(itemUri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(itemUri, values, null, null)
                Toast.makeText(context, "Saved to Downloads/AKMotors/${sourceFile.name}", Toast.LENGTH_LONG).show()
                true
            } else {
                @Suppress("DEPRECATION")
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!downloadsDir.exists()) downloadsDir.mkdirs()
                val targetFile = File(downloadsDir, sourceFile.name)
                sourceFile.copyTo(targetFile, overwrite = true)
                Toast.makeText(context, "Saved to Downloads: ${targetFile.name}", Toast.LENGTH_LONG).show()
                true
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Saved in app cache: ${sourceFile.name}", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private const val CONTENT_TYPES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

    private const val ROOT_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private const val WORKBOOK_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Estimate Parts" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""

    private const val WORKBOOK_RELS_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

    private const val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <numFmts count="1">
    <numFmt numFmtId="164" formatCode="₹#,##0.00"/>
  </numFmts>
  <fonts count="3">
    <font><sz val="11"/><color rgb="FF1E293B"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF3B0764"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
  </fonts>
  <fills count="4">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF6D28D9"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFEDE9FE"/></patternFill></fill>
  </fills>
  <borders count="1">
    <border><left/><right/><top/><bottom/><diagonal/></border>
  </borders>
  <cellStyleXfs count="1">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
  </cellStyleXfs>
  <cellXfs count="5">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>
    <xf numFmtId="0" fontId="2" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
    <xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
    <xf numFmtId="164" fontId="1" fillId="3" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1"/>
  </cellXfs>
</styleSheet>"""
}
