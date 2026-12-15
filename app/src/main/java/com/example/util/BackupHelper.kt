package com.example.util

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.room.withTransaction
import com.example.data.dao.GarageDao
import com.example.data.database.AppDatabase
import com.example.data.entity.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupPreview(
    val workshopName: String,
    val backupFormatVersion: Int,
    val schemaVersion: Int,
    val createdAt: Long,
    val appVersion: String,
    val vehiclesCount: Int,
    val oemPartsCount: Int,
    val estimatesCount: Int,
    val requirementsCount: Int,
    val stockItemsCount: Int,
    val expensesCount: Int,
    val paymentsCount: Int,
    val suppliersCount: Int,
    val purchaseOrdersCount: Int,
    val totalRecords: Int,
    val vehiclePhotosCount: Int = 0,
    val vehicleDocsCount: Int = 0,
    val usedCarPartsCount: Int = 0,
    val deletedEstimatesCount: Int = 0,
    val mediaFilesCount: Int = 0,
    val backupFormatType: String = "JSON"
)

data class BackupDatabaseCounts(
    val vehicles: Int,
    val oemParts: Int,
    val estimates: Int,
    val requirements: Int,
    val inventory: Int,
    val expenses: Int,
    val suppliers: Int,
    val purchaseOrders: Int,
    val vehiclePhotos: Int = 0,
    val vehicleDocs: Int = 0,
    val usedCarParts: Int = 0
) {
    val totalCoreRecords: Int
        get() = vehicles + oemParts + estimates + requirements + inventory + expenses + suppliers + purchaseOrders +
            vehiclePhotos + vehicleDocs + usedCarParts
}

object BackupHelper {

    const val BACKUP_FORMAT_VERSION = 2
    const val ROOM_SCHEMA_VERSION = 6
    const val ZIP_JSON_ENTRY = "backup_data.json"
    const val MEDIA_TOKEN_PREFIX = "media_asset/"

    suspend fun getDatabaseCounts(dao: GarageDao): BackupDatabaseCounts {
        return BackupDatabaseCounts(
            vehicles = dao.getAllVehiclesImmediate().size,
            oemParts = dao.getAllOemPartsImmediate().size,
            estimates = dao.getAllEstimatesImmediate().size,
            requirements = dao.getAllRequirementsImmediate().size,
            inventory = dao.getAllPhysicalInventoryImmediate().size,
            expenses = dao.getAllExpensesImmediate().size,
            suppliers = dao.getAllSuppliersImmediate().size,
            purchaseOrders = dao.getAllPurchaseOrdersImmediate().size,
            vehiclePhotos = dao.getAllVehiclePhotosImmediate().size,
            vehicleDocs = dao.getAllVehicleDocumentsImmediate().size,
            usedCarParts = dao.getAllUsedCarPartsImmediate().size
        )
    }

    /**
     * Legacy JSON-only export kept for compatibility and pure-JVM verification.
     */
    suspend fun exportToJson(
        dao: GarageDao,
        appVersion: String = "7.0",
        prefs: SharedPreferences? = null
    ): Pair<String, BackupPreview> {
        val snapshot = captureSnapshot(dao)
        return serializeSnapshotToJson(
            snapshot = snapshot,
            appVersion = appVersion,
            mediaFilesCount = 0,
            backupFormatType = "JSON",
            preferencesJson = prefs?.let { capturePreferencesJson(it) }
        )
    }

    /**
     * Full ZIP Archive Export including all 21 Room tables, Workshop Theme/Settings prefs,
     * + ALL Vehicle Photos, Vehicle DPs, KYC Documents (Front/Back Images & PDFs),
     * Used Car Parts Photos, Expense Receipts, Part Receiving Photos, Inventory, OEM & Trash Photos.
     */
    suspend fun exportFullArchiveToFile(
        context: Context,
        dao: GarageDao,
        targetFile: File,
        appVersion: String = "7.0",
        prefs: SharedPreferences? = null
    ): BackupPreview {
        FileOutputStream(targetFile).use { fos ->
            return exportFullArchiveToStream(context, dao, fos, appVersion, prefs)
        }
    }

    suspend fun exportFullArchiveToStream(
        context: Context,
        dao: GarageDao,
        outputStream: OutputStream,
        appVersion: String = "7.0",
        prefs: SharedPreferences? = null
    ): BackupPreview {
        val raw = captureSnapshot(dao)
        val packedCache = LinkedHashMap<String, String>()
        var seqCounter = 1

        ZipOutputStream(BufferedOutputStream(outputStream)).use { zos ->
            fun packMediaUri(rawUri: String, folder: String, defaultExt: String = "jpg"): String {
                val trimmed = rawUri.trim()
                if (trimmed.isBlank()) return ""
                if (trimmed.startsWith(MEDIA_TOKEN_PREFIX)) return trimmed
                packedCache[trimmed]?.let { return it }

                val resolved = openMediaInputAndExt(context, trimmed, defaultExt) ?: return trimmed
                val (stream, ext) = resolved
                val safeFolder = folder.replace(Regex("[^A-Za-z0-9_-]"), "")
                val safeSeq = (seqCounter++).toString().padStart(4, '0')
                val entryName = "${MEDIA_TOKEN_PREFIX}${safeFolder}/akm_${safeSeq}.${ext}"

                val packed = runCatching {
                    stream.use { input ->
                        zos.putNextEntry(ZipEntry(entryName))
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zos.write(buffer, 0, read)
                        }
                        zos.closeEntry()
                    }
                    true
                }.getOrDefault(false)

                return if (packed) {
                    packedCache[trimmed] = entryName
                    entryName
                } else {
                    trimmed
                }
            }

            val mappedSnapshot = raw.copy(
                vehicles = raw.vehicles.map { v ->
                    if (v.mainPhotoUri.isBlank()) v else v.copy(mainPhotoUri = packMediaUri(v.mainPhotoUri, "vehicle_dps", "jpg"))
                },
                vehiclePhotos = raw.vehiclePhotos.map { p ->
                    if (p.photoUri.isBlank()) p else p.copy(photoUri = packMediaUri(p.photoUri, "vehicle_photos", "jpg"))
                },
                vehicleDocs = raw.vehicleDocs.map { doc ->
                    rewriteDocumentMediaUris(doc) { uri, isPdf ->
                        packMediaUri(uri, "vehicle_docs", if (isPdf) "pdf" else "jpg")
                    }
                },
                usedCarParts = raw.usedCarParts.map { up ->
                    if (up.photoUri.isBlank()) up else up.copy(photoUri = packMediaUri(up.photoUri, "used_parts", "jpg"))
                },
                expenses = raw.expenses.map { exp ->
                    if (exp.receiptPhotoUri.isBlank()) exp else exp.copy(receiptPhotoUri = packMediaUri(exp.receiptPhotoUri, "expense_photos", "jpg"))
                },
                receivingLogs = raw.receivingLogs.map { log ->
                    if (log.photoUri.isBlank()) log else log.copy(photoUri = packMediaUri(log.photoUri, "receiving_photos", "jpg"))
                },
                inventory = raw.inventory.map { inv ->
                    if (inv.photoUri.isBlank()) inv else inv.copy(photoUri = packMediaUri(inv.photoUri, "inventory_photos", "jpg"))
                },
                oemParts = raw.oemParts.map { oem ->
                    if (oem.imageUri.isBlank()) oem else oem.copy(imageUri = packMediaUri(oem.imageUri, "oem_photos", "jpg"))
                },
                deletedVehicles = raw.deletedVehicles.map { dv ->
                    if (dv.mainPhotoUri.isBlank()) dv else dv.copy(mainPhotoUri = packMediaUri(dv.mainPhotoUri, "vehicle_dps", "jpg"))
                },
                deletedParts = raw.deletedParts.map { dp ->
                    if (dp.photoUri.isBlank()) dp else dp.copy(photoUri = packMediaUri(dp.photoUri, "deleted_parts", "jpg"))
                }
            )

            val (jsonString, preview) = serializeSnapshotToJson(
                snapshot = mappedSnapshot,
                appVersion = appVersion,
                mediaFilesCount = packedCache.size,
                backupFormatType = "ZIP+MEDIA",
                preferencesJson = prefs?.let { capturePreferencesJson(it) }
            )

            zos.putNextEntry(ZipEntry(ZIP_JSON_ENTRY))
            zos.write(jsonString.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.flush()

            return preview
        }
    }

    /**
     * Stages a picked ContentResolver Uri to a local cache file once so DocumentProvider
     * read permissions cannot expire between Preview and Confirm Restore.
     */
    fun stageUriToTempFile(context: Context, uri: Uri, stagingFile: File): File {
        stagingFile.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(stagingFile).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
                output.flush()
            }
        } ?: throw IllegalArgumentException("Unable to open selected backup file")
        if (!stagingFile.exists() || stagingFile.length() == 0L) {
            throw IllegalArgumentException("Selected backup file is empty")
        }
        return stagingFile
    }

    /**
     * Reads preview metadata from either a Full `.zip` media backup or a legacy `.json` backup.
     */
    fun parseArchivePreview(context: Context, uri: Uri): BackupPreview {
        context.contentResolver.openInputStream(uri)?.use { rawStream ->
            return parseArchivePreviewFromStream(rawStream)
        } ?: throw IllegalArgumentException("Unable to open selected backup file")
    }

    fun parseArchivePreviewFromFile(file: File): BackupPreview {
        if (!file.exists() || file.length() == 0L) {
            throw IllegalArgumentException("Backup file is missing or empty")
        }
        FileInputStream(file).use { rawStream ->
            return parseArchivePreviewFromStream(rawStream)
        }
    }

    private fun parseArchivePreviewFromStream(rawStream: InputStream): BackupPreview {
        val bis = BufferedInputStream(rawStream)
        if (isZipStream(bis)) {
            var primaryJsonText: String? = null
            var fallbackJsonText: String? = null
            var mediaCount = 0
            ZipInputStream(bis).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val normName = normalizeZipPath(entry.name)
                        val lower = normName.lowercase()
                        when {
                            normName == ZIP_JSON_ENTRY || normName.endsWith("/$ZIP_JSON_ENTRY") -> {
                                primaryJsonText = readStreamText(zis)
                            }
                            lower.endsWith(".json") && !normName.startsWith("__MACOSX") -> {
                                val candidate = readStreamText(zis)
                                if (fallbackJsonText == null || candidate.contains("\"vehicles\"") || candidate.contains("\"tables\"")) {
                                    fallbackJsonText = candidate
                                }
                            }
                            !normName.startsWith("__MACOSX") -> {
                                mediaCount++
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
            val resolvedJson = primaryJsonText ?: fallbackJsonText
                ?: throw IllegalArgumentException("ZIP backup does not contain $ZIP_JSON_ENTRY or a valid JSON database.")
            val base = parsePreview(resolvedJson)
            return base.copy(
                mediaFilesCount = maxOf(base.mediaFilesCount, mediaCount),
                backupFormatType = "ZIP+MEDIA"
            )
        } else {
            val content = bis.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return parsePreview(content)
        }
    }

    /**
     * Restores from either a Full `.zip` media backup (extracting all photos & PDFs to internal storage)
     * or a legacy `.json` backup.
     */
    suspend fun restoreFromUri(
        context: Context,
        db: AppDatabase,
        dao: GarageDao,
        uri: Uri,
        prefs: SharedPreferences? = null
    ): BackupPreview {
        context.contentResolver.openInputStream(uri)?.use { rawStream ->
            return restoreFromStream(context, db, dao, rawStream, prefs)
        } ?: throw IllegalArgumentException("Could not open selected backup file")
    }

    suspend fun restoreFromFile(
        context: Context,
        db: AppDatabase,
        dao: GarageDao,
        file: File,
        prefs: SharedPreferences? = null
    ): BackupPreview {
        if (!file.exists() || file.length() == 0L) {
            throw IllegalArgumentException("Backup file is missing or empty")
        }
        FileInputStream(file).use { rawStream ->
            return restoreFromStream(context, db, dao, rawStream, prefs)
        }
    }

    private suspend fun restoreFromStream(
        context: Context,
        db: AppDatabase,
        dao: GarageDao,
        rawStream: InputStream,
        prefs: SharedPreferences? = null
    ): BackupPreview {
        var primaryJson: String? = null
        var fallbackJson: String? = null
        val restoredPaths = HashMap<String, String>()
        val basenameLookup = HashMap<String, String>()
        var extractedMediaCount = 0
        var wasZip = false

        val bis = BufferedInputStream(rawStream)
        if (isZipStream(bis)) {
            wasZip = true
            val filesRootCanonical = context.filesDir.canonicalPath
            ZipInputStream(bis).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory) {
                        val normName = normalizeZipPath(entry.name)
                        val lower = normName.lowercase()
                        when {
                            normName.startsWith("__MACOSX") || normName.isBlank() -> Unit
                            normName == ZIP_JSON_ENTRY || normName.endsWith("/$ZIP_JSON_ENTRY") -> {
                                primaryJson = readStreamText(zis)
                            }
                            lower.endsWith(".json") -> {
                                val candidate = readStreamText(zis)
                                if (fallbackJson == null || candidate.contains("\"vehicles\"") || candidate.contains("\"tables\"")) {
                                    fallbackJson = candidate
                                }
                            }
                            else -> {
                                val relPath = when {
                                    normName.startsWith(MEDIA_TOKEN_PREFIX) -> normName.removePrefix(MEDIA_TOKEN_PREFIX)
                                    normName.startsWith("files/") -> normName.removePrefix("files/")
                                    else -> "restored_media/$normName"
                                }.trimStart('/')
                                if (relPath.isNotBlank()) {
                                    val targetFile = File(context.filesDir, relPath)
                                    // Guard against Zip-Slip path traversal
                                    if (targetFile.canonicalPath.startsWith(filesRootCanonical + File.separator)) {
                                        targetFile.parentFile?.mkdirs()
                                        FileOutputStream(targetFile).use { fos ->
                                            val buf = ByteArray(16 * 1024)
                                            while (true) {
                                                val n = zis.read(buf)
                                                if (n <= 0) break
                                                fos.write(buf, 0, n)
                                            }
                                            fos.flush()
                                        }
                                        val abs = targetFile.absolutePath
                                        extractedMediaCount++
                                        restoredPaths[entry.name] = abs
                                        restoredPaths[normName] = abs
                                        restoredPaths["$MEDIA_TOKEN_PREFIX$relPath"] = abs
                                        restoredPaths[relPath] = abs
                                        val base = targetFile.name
                                        if (base.isNotBlank() && !basenameLookup.containsKey(base)) {
                                            basenameLookup[base] = abs
                                        }
                                    }
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }
        } else {
            primaryJson = bis.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

        val resolvedJson = primaryJson ?: fallbackJson
            ?: throw IllegalArgumentException("Backup file contains no valid database data.")
        val basePreview = parsePreview(resolvedJson)
        val snapshot = deserializeSnapshotFromJson(resolvedJson)

        fun resolveRestoredUri(token: String): String {
            val trimmed = token.trim()
            if (trimmed.isBlank()) return ""
            val normToken = normalizeZipPath(trimmed)
            restoredPaths[trimmed]?.let { return it }
            restoredPaths[normToken]?.let { return it }

            val filesMarkerIdx = normToken.indexOf("/files/")
            if (filesMarkerIdx >= 0) {
                val afterFiles = normToken.substring(filesMarkerIdx + "/files/".length)
                restoredPaths[afterFiles]?.let { return it }
                restoredPaths["$MEDIA_TOKEN_PREFIX$afterFiles"]?.let { return it }
                val localInFiles = File(context.filesDir, afterFiles)
                if (localInFiles.exists()) return localInFiles.absolutePath
            }

            if (normToken.startsWith(MEDIA_TOKEN_PREFIX)) {
                val rel = normToken.removePrefix(MEDIA_TOKEN_PREFIX)
                val direct = File(context.filesDir, rel)
                if (direct.exists()) return direct.absolutePath
                val inRestored = File(context.filesDir, "restored_media/$normToken")
                if (inRestored.exists()) return inRestored.absolutePath
            }

            val lastSeg = normToken.substringAfterLast('/')
            if (lastSeg.isNotBlank()) {
                basenameLookup[lastSeg]?.let { return it }
            }
            return trimmed
        }

        val finalSnapshot = if (wasZip || snapshot.containsMediaTokens()) {
            snapshot.copy(
                vehicles = snapshot.vehicles.map { it.copy(mainPhotoUri = resolveRestoredUri(it.mainPhotoUri)) },
                vehiclePhotos = snapshot.vehiclePhotos.map { it.copy(photoUri = resolveRestoredUri(it.photoUri)) },
                vehicleDocs = snapshot.vehicleDocs.map { doc ->
                    rewriteDocumentMediaUris(doc) { uriToken, _ -> resolveRestoredUri(uriToken) }
                },
                usedCarParts = snapshot.usedCarParts.map { it.copy(photoUri = resolveRestoredUri(it.photoUri)) },
                expenses = snapshot.expenses.map { it.copy(receiptPhotoUri = resolveRestoredUri(it.receiptPhotoUri)) },
                receivingLogs = snapshot.receivingLogs.map { it.copy(photoUri = resolveRestoredUri(it.photoUri)) },
                inventory = snapshot.inventory.map { it.copy(photoUri = resolveRestoredUri(it.photoUri)) },
                oemParts = snapshot.oemParts.map { it.copy(imageUri = resolveRestoredUri(it.imageUri)) },
                deletedVehicles = snapshot.deletedVehicles.map { it.copy(mainPhotoUri = resolveRestoredUri(it.mainPhotoUri)) },
                deletedParts = snapshot.deletedParts.map { it.copy(photoUri = resolveRestoredUri(it.photoUri)) }
            )
        } else {
            snapshot
        }

        insertSnapshotAtomically(db, dao, finalSnapshot)
        if (prefs != null) {
            restorePreferencesFromJson(resolvedJson, prefs)
        }

        return basePreview.copy(
            mediaFilesCount = if (wasZip) extractedMediaCount else basePreview.mediaFilesCount,
            backupFormatType = if (wasZip) "ZIP+MEDIA" else basePreview.backupFormatType
        )
    }

    /**
     * Pure-Kotlin helper that rewrites both Front & Back URIs inside AKM_KYC_V2:: or legacy docs
     * without altering Room columns or losing PDF/image metadata.
     */
    fun rewriteDocumentMediaUris(
        doc: VehicleDocument,
        transform: (uri: String, isPdf: Boolean) -> String
    ): VehicleDocument {
        val raw = doc.fileUri.trim()
        if (raw.isBlank()) return doc

        val sides = KycDocumentSideCodec.decode(doc)
        val newFront = if (sides.hasFront) transform(sides.frontUri, KycDocumentSideCodec.isFrontPdf(sides)) else ""
        val newBack = if (sides.hasBack) transform(sides.backUri, KycDocumentSideCodec.isBackPdf(sides)) else ""

        return if (raw.startsWith("AKM_KYC_V2::") || (sides.hasFront && sides.hasBack) || sides.hasBack) {
            val (encoded, summaryMime, summaryName) = KycDocumentSideCodec.encode(
                sides.copy(frontUri = newFront, backUri = newBack)
            )
            doc.copy(
                fileUri = encoded,
                mimeType = summaryMime.ifBlank { doc.mimeType },
                fileName = summaryName.ifBlank { doc.fileName }
            )
        } else {
            doc.copy(fileUri = newFront)
        }
    }

    private fun cleanJsonText(raw: String): String {
        val noBom = if (raw.startsWith("\uFEFF")) raw.substring(1) else raw
        return noBom.trim()
    }

    private fun resolveTablesObject(root: JSONObject): JSONObject {
        root.optJSONObject("tables")?.let { return it }
        root.optJSONObject("data")?.let { return it }
        if (hasAnyKnownTable(root)) return root
        throw IllegalArgumentException("Invalid backup file: missing tables section.")
    }

    private fun hasAnyKnownTable(obj: JSONObject): Boolean {
        val knownKeys = listOf(
            "vehicles", "vehicle_photos", "oem_parts", "estimates", "estimate_items",
            "vehicle_part_requirements", "part_receiving_logs", "suppliers",
            "purchase_orders", "purchase_order_items", "expenses", "customer_payments",
            "part_returns", "uploaded_parts_batches", "uploaded_parts_entries",
            "physical_inventory", "deleted_vehicles", "deleted_parts",
            "deleted_estimates", "vehicle_documents", "used_car_parts"
        )
        return knownKeys.any { obj.has(it) }
    }

    fun parsePreview(jsonString: String): BackupPreview {
        val root = JSONObject(cleanJsonText(jsonString))
        val tables = resolveTablesObject(root)
        if (!hasAnyKnownTable(tables)) {
            throw IllegalArgumentException("This file does not look like an AK Motors ERP backup.")
        }

        val vehicles = tables.optJSONArray("vehicles")?.length() ?: 0
        val vehiclePhotos = tables.optJSONArray("vehicle_photos")?.length() ?: 0
        val oemParts = tables.optJSONArray("oem_parts")?.length() ?: 0
        val estimates = tables.optJSONArray("estimates")?.length() ?: 0
        val estimateItems = tables.optJSONArray("estimate_items")?.length() ?: 0
        val requirements = tables.optJSONArray("vehicle_part_requirements")?.length() ?: 0
        val logs = tables.optJSONArray("part_receiving_logs")?.length() ?: 0
        val suppliers = tables.optJSONArray("suppliers")?.length() ?: 0
        val pos = tables.optJSONArray("purchase_orders")?.length() ?: 0
        val poItems = tables.optJSONArray("purchase_order_items")?.length() ?: 0
        val expenses = tables.optJSONArray("expenses")?.length() ?: 0
        val payments = tables.optJSONArray("customer_payments")?.length() ?: 0
        val returns = tables.optJSONArray("part_returns")?.length() ?: 0
        val batches = tables.optJSONArray("uploaded_parts_batches")?.length() ?: 0
        val entries = tables.optJSONArray("uploaded_parts_entries")?.length() ?: 0
        val stock = tables.optJSONArray("physical_inventory")?.length() ?: 0
        val delVeh = tables.optJSONArray("deleted_vehicles")?.length() ?: 0
        val delParts = tables.optJSONArray("deleted_parts")?.length() ?: 0
        val delEst = tables.optJSONArray("deleted_estimates")?.length() ?: 0
        val docs = tables.optJSONArray("vehicle_documents")?.length() ?: 0
        val usedParts = tables.optJSONArray("used_car_parts")?.length() ?: 0

        val total = vehicles + vehiclePhotos + oemParts + estimates + estimateItems +
            requirements + logs + suppliers + pos + poItems + expenses + payments +
            returns + batches + entries + stock + delVeh + delParts + delEst + docs + usedParts

        return BackupPreview(
            workshopName = root.safeString("workshopName", "AK MOTORS AMRAVATI"),
            backupFormatVersion = root.safeInt("backupFormatVersion", BACKUP_FORMAT_VERSION),
            schemaVersion = root.safeInt("schemaVersion", ROOM_SCHEMA_VERSION),
            createdAt = root.safeLong("createdAt", System.currentTimeMillis()),
            appVersion = root.safeString("appVersion", "6.0"),
            vehiclesCount = vehicles,
            oemPartsCount = oemParts,
            estimatesCount = estimates,
            requirementsCount = requirements,
            stockItemsCount = stock,
            expensesCount = expenses,
            paymentsCount = payments,
            suppliersCount = suppliers,
            purchaseOrdersCount = pos,
            totalRecords = total,
            vehiclePhotosCount = vehiclePhotos,
            vehicleDocsCount = docs,
            usedCarPartsCount = usedParts,
            deletedEstimatesCount = delEst,
            mediaFilesCount = root.safeInt("mediaFilesCount", 0),
            backupFormatType = root.safeString("backupFormatType", "JSON")
        )
    }

    suspend fun restoreFromJson(
        db: AppDatabase,
        dao: GarageDao,
        jsonString: String,
        prefs: SharedPreferences? = null
    ): BackupPreview {
        val cleaned = cleanJsonText(jsonString)
        val preview = parsePreview(cleaned)
        val snapshot = deserializeSnapshotFromJson(cleaned)
        insertSnapshotAtomically(db, dao, snapshot)
        if (prefs != null) {
            restorePreferencesFromJson(cleaned, prefs)
        }
        return preview
    }

    private data class BackupSnapshot(
        val vehicles: List<Vehicle>,
        val vehiclePhotos: List<VehiclePhoto>,
        val oemParts: List<OemPart>,
        val estimates: List<Estimate>,
        val estimateItems: List<EstimateItem>,
        val requirements: List<VehiclePartRequirement>,
        val receivingLogs: List<PartReceivingLog>,
        val suppliers: List<Supplier>,
        val purchaseOrders: List<PurchaseOrder>,
        val poItems: List<PurchaseOrderItem>,
        val expenses: List<Expense>,
        val payments: List<CustomerPayment>,
        val partReturns: List<PartReturn>,
        val uploadedBatches: List<UploadedPartsBatch>,
        val uploadedEntries: List<UploadedPartEntry>,
        val inventory: List<InventoryStockItem>,
        val deletedVehicles: List<DeletedVehicleRecord>,
        val deletedParts: List<DeletedPartRecord>,
        val deletedEstimates: List<DeletedEstimateRecord>,
        val vehicleDocs: List<VehicleDocument>,
        val usedCarParts: List<UsedCarPart>
    ) {
        fun containsMediaTokens(): Boolean {
            return vehicles.any { it.mainPhotoUri.startsWith(MEDIA_TOKEN_PREFIX) } ||
                vehiclePhotos.any { it.photoUri.startsWith(MEDIA_TOKEN_PREFIX) } ||
                vehicleDocs.any { it.fileUri.contains(MEDIA_TOKEN_PREFIX) } ||
                usedCarParts.any { it.photoUri.startsWith(MEDIA_TOKEN_PREFIX) } ||
                expenses.any { it.receiptPhotoUri.startsWith(MEDIA_TOKEN_PREFIX) } ||
                receivingLogs.any { it.photoUri.startsWith(MEDIA_TOKEN_PREFIX) } ||
                inventory.any { it.photoUri.startsWith(MEDIA_TOKEN_PREFIX) } ||
                oemParts.any { it.imageUri.startsWith(MEDIA_TOKEN_PREFIX) } ||
                deletedVehicles.any { it.mainPhotoUri.startsWith(MEDIA_TOKEN_PREFIX) } ||
                deletedParts.any { it.photoUri.startsWith(MEDIA_TOKEN_PREFIX) }
        }
    }

    private suspend fun captureSnapshot(dao: GarageDao): BackupSnapshot {
        return BackupSnapshot(
            vehicles = dao.getAllVehiclesImmediate(),
            vehiclePhotos = dao.getAllVehiclePhotosImmediate(),
            oemParts = dao.getAllOemPartsImmediate(),
            estimates = dao.getAllEstimatesImmediate(),
            estimateItems = dao.getAllEstimateItemsImmediate(),
            requirements = dao.getAllRequirementsImmediate(),
            receivingLogs = dao.getAllReceivingLogsImmediate(),
            suppliers = dao.getAllSuppliersImmediate(),
            purchaseOrders = dao.getAllPurchaseOrdersImmediate(),
            poItems = dao.getAllPoItemsImmediate(),
            expenses = dao.getAllExpensesImmediate(),
            payments = dao.getAllCustomerPaymentsImmediate(),
            partReturns = dao.getAllPartReturnsImmediate(),
            uploadedBatches = dao.getAllUploadedBatchesImmediate(),
            uploadedEntries = dao.getAllUploadedEntriesImmediate(),
            inventory = dao.getAllPhysicalInventoryImmediate(),
            deletedVehicles = dao.getAllDeletedVehiclesImmediate(),
            deletedParts = dao.getAllDeletedPartsImmediate(),
            deletedEstimates = dao.getAllDeletedEstimatesImmediate(),
            vehicleDocs = dao.getAllVehicleDocumentsImmediate(),
            usedCarParts = dao.getAllUsedCarPartsImmediate()
        )
    }

    private fun serializeSnapshotToJson(
        snapshot: BackupSnapshot,
        appVersion: String,
        mediaFilesCount: Int,
        backupFormatType: String,
        preferencesJson: JSONObject? = null
    ): Pair<String, BackupPreview> {
        val createdAt = System.currentTimeMillis()
        val totalRecords = snapshot.vehicles.size + snapshot.vehiclePhotos.size + snapshot.oemParts.size +
            snapshot.estimates.size + snapshot.estimateItems.size + snapshot.requirements.size +
            snapshot.receivingLogs.size + snapshot.suppliers.size + snapshot.purchaseOrders.size +
            snapshot.poItems.size + snapshot.expenses.size + snapshot.payments.size +
            snapshot.partReturns.size + snapshot.uploadedBatches.size + snapshot.uploadedEntries.size +
            snapshot.inventory.size + snapshot.deletedVehicles.size + snapshot.deletedParts.size +
            snapshot.deletedEstimates.size + snapshot.vehicleDocs.size + snapshot.usedCarParts.size

        val tables = JSONObject().apply {
            put("vehicles", JSONArray().apply { snapshot.vehicles.forEach { put(vehicleToJson(it)) } })
            put("vehicle_photos", JSONArray().apply { snapshot.vehiclePhotos.forEach { put(vehiclePhotoToJson(it)) } })
            put("oem_parts", JSONArray().apply { snapshot.oemParts.forEach { put(oemPartToJson(it)) } })
            put("estimates", JSONArray().apply { snapshot.estimates.forEach { put(estimateToJson(it)) } })
            put("estimate_items", JSONArray().apply { snapshot.estimateItems.forEach { put(estimateItemToJson(it)) } })
            put("vehicle_part_requirements", JSONArray().apply { snapshot.requirements.forEach { put(requirementToJson(it)) } })
            put("part_receiving_logs", JSONArray().apply { snapshot.receivingLogs.forEach { put(receivingLogToJson(it)) } })
            put("suppliers", JSONArray().apply { snapshot.suppliers.forEach { put(supplierToJson(it)) } })
            put("purchase_orders", JSONArray().apply { snapshot.purchaseOrders.forEach { put(poToJson(it)) } })
            put("purchase_order_items", JSONArray().apply { snapshot.poItems.forEach { put(poItemToJson(it)) } })
            put("expenses", JSONArray().apply { snapshot.expenses.forEach { put(expenseToJson(it)) } })
            put("customer_payments", JSONArray().apply { snapshot.payments.forEach { put(paymentToJson(it)) } })
            put("part_returns", JSONArray().apply { snapshot.partReturns.forEach { put(partReturnToJson(it)) } })
            put("uploaded_parts_batches", JSONArray().apply { snapshot.uploadedBatches.forEach { put(uploadedBatchToJson(it)) } })
            put("uploaded_parts_entries", JSONArray().apply { snapshot.uploadedEntries.forEach { put(uploadedEntryToJson(it)) } })
            put("physical_inventory", JSONArray().apply { snapshot.inventory.forEach { put(inventoryToJson(it)) } })
            put("deleted_vehicles", JSONArray().apply { snapshot.deletedVehicles.forEach { put(deletedVehicleToJson(it)) } })
            put("deleted_parts", JSONArray().apply { snapshot.deletedParts.forEach { put(deletedPartToJson(it)) } })
            put("deleted_estimates", JSONArray().apply { snapshot.deletedEstimates.forEach { put(deletedEstimateToJson(it)) } })
            put("vehicle_documents", JSONArray().apply { snapshot.vehicleDocs.forEach { put(vehicleDocumentToJson(it)) } })
            put("used_car_parts", JSONArray().apply { snapshot.usedCarParts.forEach { put(usedCarPartToJson(it)) } })
        }

        val root = JSONObject().apply {
            put("workshopName", "AK MOTORS AMRAVATI")
            put("backupFormatVersion", BACKUP_FORMAT_VERSION)
            put("backupFormatType", backupFormatType)
            put("schemaVersion", ROOM_SCHEMA_VERSION)
            put("appVersion", appVersion)
            put("createdAt", createdAt)
            put("totalRecords", totalRecords)
            put("mediaFilesCount", mediaFilesCount)
            if (preferencesJson != null) {
                put("preferences", preferencesJson)
            }
            put("tables", tables)
        }

        val preview = BackupPreview(
            workshopName = "AK MOTORS AMRAVATI",
            backupFormatVersion = BACKUP_FORMAT_VERSION,
            schemaVersion = ROOM_SCHEMA_VERSION,
            createdAt = createdAt,
            appVersion = appVersion,
            vehiclesCount = snapshot.vehicles.size,
            oemPartsCount = snapshot.oemParts.size,
            estimatesCount = snapshot.estimates.size,
            requirementsCount = snapshot.requirements.size,
            stockItemsCount = snapshot.inventory.size,
            expensesCount = snapshot.expenses.size,
            paymentsCount = snapshot.payments.size,
            suppliersCount = snapshot.suppliers.size,
            purchaseOrdersCount = snapshot.purchaseOrders.size,
            totalRecords = totalRecords,
            vehiclePhotosCount = snapshot.vehiclePhotos.size,
            vehicleDocsCount = snapshot.vehicleDocs.size,
            usedCarPartsCount = snapshot.usedCarParts.size,
            deletedEstimatesCount = snapshot.deletedEstimates.size,
            mediaFilesCount = mediaFilesCount,
            backupFormatType = backupFormatType
        )
        return root.toString(2) to preview
    }

    private fun capturePreferencesJson(prefs: SharedPreferences): JSONObject = JSONObject().apply {
        put("theme_mode", prefs.getString("theme_mode", "LIGHT_GLASS") ?: "LIGHT_GLASS")
        put("follow_system_dark", prefs.getBoolean("follow_system_dark", false))
        put("use_system_dynamic_color", prefs.getBoolean("use_system_dynamic_color", false))
        if (prefs.contains("custom_primary_argb")) put("custom_primary_argb", prefs.getLong("custom_primary_argb", 0L))
        if (prefs.contains("custom_accent_argb")) put("custom_accent_argb", prefs.getLong("custom_accent_argb", 0L))
        put("tint_system_bars", prefs.getBoolean("tint_system_bars", false))
        put("app_lock_timeout_ms", prefs.getLong("app_lock_timeout_ms", 0L))
    }

    private fun restorePreferencesFromJson(jsonString: String, prefs: SharedPreferences) {
        runCatching {
            val root = JSONObject(cleanJsonText(jsonString))
            val prefObj = root.optJSONObject("preferences") ?: return
            val ed = prefs.edit()
            if (prefObj.has("theme_mode") && !prefObj.isNull("theme_mode")) {
                ed.putString("theme_mode", prefObj.safeString("theme_mode", "LIGHT_GLASS"))
            }
            if (prefObj.has("follow_system_dark")) {
                ed.putBoolean("follow_system_dark", prefObj.safeBoolean("follow_system_dark", false))
            }
            if (prefObj.has("use_system_dynamic_color")) {
                ed.putBoolean("use_system_dynamic_color", prefObj.safeBoolean("use_system_dynamic_color", false))
            }
            if (prefObj.has("custom_primary_argb") && !prefObj.isNull("custom_primary_argb")) {
                ed.putLong("custom_primary_argb", prefObj.optLong("custom_primary_argb"))
            } else if (prefObj.has("custom_primary_argb")) {
                ed.remove("custom_primary_argb")
            }
            if (prefObj.has("custom_accent_argb") && !prefObj.isNull("custom_accent_argb")) {
                ed.putLong("custom_accent_argb", prefObj.optLong("custom_accent_argb"))
            } else if (prefObj.has("custom_accent_argb")) {
                ed.remove("custom_accent_argb")
            }
            if (prefObj.has("tint_system_bars")) {
                ed.putBoolean("tint_system_bars", prefObj.safeBoolean("tint_system_bars", false))
            }
            if (prefObj.has("app_lock_timeout_ms") && !prefObj.isNull("app_lock_timeout_ms")) {
                ed.putLong("app_lock_timeout_ms", prefObj.safeLong("app_lock_timeout_ms", 0L))
            }
            ed.apply()
        }
    }

    private fun deserializeSnapshotFromJson(jsonString: String): BackupSnapshot {
        val root = JSONObject(cleanJsonText(jsonString))
        val tables = resolveTablesObject(root)
        return BackupSnapshot(
            vehicles = mapArray(tables.optJSONArray("vehicles"), ::jsonToVehicle),
            vehiclePhotos = mapArray(tables.optJSONArray("vehicle_photos"), ::jsonToVehiclePhoto),
            oemParts = mapArray(tables.optJSONArray("oem_parts"), ::jsonToOemPart),
            estimates = mapArray(tables.optJSONArray("estimates"), ::jsonToEstimate),
            estimateItems = mapArray(tables.optJSONArray("estimate_items"), ::jsonToEstimateItem),
            requirements = mapArray(tables.optJSONArray("vehicle_part_requirements"), ::jsonToRequirement),
            receivingLogs = mapArray(tables.optJSONArray("part_receiving_logs"), ::jsonToReceivingLog),
            suppliers = mapArray(tables.optJSONArray("suppliers"), ::jsonToSupplier),
            purchaseOrders = mapArray(tables.optJSONArray("purchase_orders"), ::jsonToPo),
            poItems = mapArray(tables.optJSONArray("purchase_order_items"), ::jsonToPoItem),
            expenses = mapArray(tables.optJSONArray("expenses"), ::jsonToExpense),
            payments = mapArray(tables.optJSONArray("customer_payments"), ::jsonToPayment),
            partReturns = mapArray(tables.optJSONArray("part_returns"), ::jsonToPartReturn),
            uploadedBatches = mapArray(tables.optJSONArray("uploaded_parts_batches"), ::jsonToUploadedBatch),
            uploadedEntries = mapArray(tables.optJSONArray("uploaded_parts_entries"), ::jsonToUploadedEntry),
            inventory = mapArray(tables.optJSONArray("physical_inventory"), ::jsonToInventory),
            deletedVehicles = mapArray(tables.optJSONArray("deleted_vehicles"), ::jsonToDeletedVehicle),
            deletedParts = mapArray(tables.optJSONArray("deleted_parts"), ::jsonToDeletedPart),
            deletedEstimates = mapArray(tables.optJSONArray("deleted_estimates"), ::jsonToDeletedEstimate),
            vehicleDocs = mapArray(tables.optJSONArray("vehicle_documents"), ::jsonToVehicleDocument),
            usedCarParts = mapArray(tables.optJSONArray("used_car_parts"), ::jsonToUsedCarPart)
        )
    }

    private suspend fun insertSnapshotAtomically(
        db: AppDatabase,
        dao: GarageDao,
        snapshot: BackupSnapshot
    ) {
        db.withTransaction {
            dao.clearUploadedEntries()
            dao.clearUploadedBatches()
            dao.clearEstimateItems()
            dao.clearEstimates()
            dao.clearPartReturns()
            dao.clearReceivingLogs()
            dao.clearRequirements()
            dao.clearPoItems()
            dao.clearPurchaseOrders()
            dao.clearCustomerPayments()
            dao.clearExpenses()
            dao.clearVehiclePhotos()
            dao.clearVehicleDocuments()
            dao.clearUsedCarParts()
            dao.clearVehicles()
            dao.clearOemParts()
            dao.clearSuppliers()
            dao.clearPhysicalInventory()
            dao.clearDeletedVehicles()
            dao.clearDeletedParts()
            dao.clearDeletedEstimates()

            if (snapshot.vehicles.isNotEmpty()) dao.insertAllVehicles(snapshot.vehicles)
            if (snapshot.vehiclePhotos.isNotEmpty()) dao.insertAllVehiclePhotos(snapshot.vehiclePhotos)
            if (snapshot.oemParts.isNotEmpty()) dao.insertAllOemParts(snapshot.oemParts)
            if (snapshot.estimates.isNotEmpty()) dao.insertAllEstimates(snapshot.estimates)
            if (snapshot.estimateItems.isNotEmpty()) dao.insertEstimateItems(snapshot.estimateItems)
            if (snapshot.requirements.isNotEmpty()) dao.insertRequirements(snapshot.requirements)
            if (snapshot.receivingLogs.isNotEmpty()) dao.insertAllReceivingLogs(snapshot.receivingLogs)
            if (snapshot.suppliers.isNotEmpty()) dao.insertAllSuppliers(snapshot.suppliers)
            if (snapshot.purchaseOrders.isNotEmpty()) dao.insertAllPurchaseOrders(snapshot.purchaseOrders)
            if (snapshot.poItems.isNotEmpty()) dao.insertPoItems(snapshot.poItems)
            if (snapshot.expenses.isNotEmpty()) dao.insertAllExpenses(snapshot.expenses)
            if (snapshot.payments.isNotEmpty()) dao.insertAllCustomerPayments(snapshot.payments)
            if (snapshot.partReturns.isNotEmpty()) dao.insertAllPartReturns(snapshot.partReturns)
            if (snapshot.uploadedBatches.isNotEmpty()) dao.insertAllUploadedBatches(snapshot.uploadedBatches)
            if (snapshot.uploadedEntries.isNotEmpty()) dao.insertUploadedEntries(snapshot.uploadedEntries)
            if (snapshot.inventory.isNotEmpty()) dao.insertAllInventoryItems(snapshot.inventory)
            if (snapshot.deletedVehicles.isNotEmpty()) dao.insertAllDeletedVehicles(snapshot.deletedVehicles)
            if (snapshot.deletedParts.isNotEmpty()) dao.insertAllDeletedParts(snapshot.deletedParts)
            if (snapshot.deletedEstimates.isNotEmpty()) dao.insertAllDeletedEstimates(snapshot.deletedEstimates)
            if (snapshot.vehicleDocs.isNotEmpty()) dao.insertAllVehicleDocuments(snapshot.vehicleDocs)
            if (snapshot.usedCarParts.isNotEmpty()) dao.insertAllUsedCarParts(snapshot.usedCarParts)
        }
    }

    private fun isZipStream(bis: BufferedInputStream): Boolean {
        bis.mark(4)
        val header = ByteArray(4)
        val read = bis.read(header)
        bis.reset()
        return read >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
    }

    private fun readStreamText(input: InputStream): String {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            baos.write(buf, 0, n)
        }
        return baos.toString("UTF-8")
    }

    private fun normalizeZipPath(path: String): String {
        var clean = path.replace('\\', '/').trim()
        while (clean.startsWith("./")) clean = clean.removePrefix("./")
        return clean.trimStart('/')
    }

    private fun openMediaInputAndExt(
        context: Context,
        rawUri: String,
        defaultExt: String
    ): Pair<InputStream, String>? {
        return runCatching {
            when {
                rawUri.startsWith("content://") -> {
                    val uri = Uri.parse(rawUri)
                    val mime = context.contentResolver.getType(uri).orEmpty()
                    val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                        ?.takeIf { it.isNotBlank() }
                        ?: defaultExt
                    val stream = context.contentResolver.openInputStream(uri) ?: return null
                    stream to ext.lowercase()
                }
                rawUri.startsWith("file://") -> {
                    val path = Uri.parse(rawUri).path ?: return null
                    val file = File(path)
                    if (!file.exists() || !file.isFile) return null
                    val ext = file.extension.ifBlank { defaultExt }.lowercase()
                    file.inputStream() to ext
                }
                rawUri.startsWith(MEDIA_TOKEN_PREFIX) -> {
                    val rel = rawUri.removePrefix(MEDIA_TOKEN_PREFIX)
                    val file = File(context.filesDir, rel).takeIf { it.exists() && it.isFile }
                        ?: File(context.filesDir, "restored_media/$rawUri").takeIf { it.exists() && it.isFile }
                        ?: return null
                    val ext = file.extension.ifBlank { defaultExt }.lowercase()
                    file.inputStream() to ext
                }
                else -> {
                    val direct = File(rawUri)
                    val file = when {
                        direct.exists() && direct.isFile -> direct
                        else -> File(context.filesDir, rawUri.trimStart('/')).takeIf { it.exists() && it.isFile }
                            ?: return null
                    }
                    val ext = file.extension.ifBlank { defaultExt }.lowercase()
                    file.inputStream() to ext
                }
            }
        }.getOrNull()
    }

    private fun JSONObject.safeString(key: String, default: String = ""): String {
        if (!has(key) || isNull(key)) return default
        val v = optString(key, default)
        return if (v == "null") default else v
    }

    private fun JSONObject.safeNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key, "")
        return if (v.isBlank() || v == "null") null else v
    }

    private fun JSONObject.safeInt(key: String, default: Int = 0): Int =
        if (!has(key) || isNull(key)) default else optInt(key, default)

    private fun JSONObject.safeLong(key: String, default: Long = 0L): Long =
        if (!has(key) || isNull(key)) default else optLong(key, default)

    private fun JSONObject.safeDouble(key: String, default: Double = 0.0): Double {
        if (!has(key) || isNull(key)) return default
        val v = optDouble(key, default)
        return if (v.isNaN()) default else v
    }

    private fun JSONObject.safeBoolean(key: String, default: Boolean = false): Boolean =
        if (!has(key) || isNull(key)) default else optBoolean(key, default)

    private inline fun <T> mapArray(arr: JSONArray?, mapper: (JSONObject) -> T): List<T> {
        if (arr == null || arr.length() == 0) return emptyList()
        val list = ArrayList<T>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            runCatching { mapper(obj) }.getOrNull()?.let { list.add(it) }
        }
        return list
    }

    private fun vehicleToJson(v: Vehicle) = JSONObject().apply {
        put("id", v.id)
        put("registrationNumber", v.registrationNumber)
        put("make", v.make)
        put("model", v.model)
        put("variant", v.variant)
        put("manufacturingYear", v.manufacturingYear)
        put("registrationYear", v.registrationYear)
        put("fuelType", v.fuelType)
        put("transmission", v.transmission)
        put("ownership", v.ownership)
        put("engineNumber", v.engineNumber)
        put("chassisNumber", v.chassisNumber)
        put("rcAvailable", v.rcAvailable)
        put("purchaseDate", v.purchaseDate)
        put("purchaseAmount", v.purchaseAmount)
        put("sellerName", v.sellerName)
        put("sellerMobile", v.sellerMobile)
        put("vehicleLocation", v.vehicleLocation)
        put("vehicleCondition", v.vehicleCondition)
        put("arrivalDate", v.arrivalDate)
        put("expectedDeliveryDate", v.expectedDeliveryDate)
        put("repairStatus", v.repairStatus)
        put("notes", v.notes)
        put("mainPhotoUri", v.mainPhotoUri)
        put("isArchived", v.isArchived)
        put("createdAt", v.createdAt)
        put("updatedAt", v.updatedAt)
    }

    private fun jsonToVehicle(o: JSONObject): Vehicle {
        val now = System.currentTimeMillis()
        val resolvedId = o.safeString("id").ifBlank { o.safeString("_id") }.ifBlank { "AKM-RES-$now" }
        return Vehicle(
            id = resolvedId,
            registrationNumber = o.safeString("registrationNumber"),
            make = o.safeString("make"),
            model = o.safeString("model"),
            variant = o.safeString("variant"),
            manufacturingYear = o.safeInt("manufacturingYear", 2023),
            registrationYear = o.safeInt("registrationYear", 2023),
            fuelType = o.safeString("fuelType", "Diesel"),
            transmission = o.safeString("transmission", "Manual"),
            ownership = o.safeString("ownership", "1st Owner"),
            engineNumber = o.safeString("engineNumber"),
            chassisNumber = o.safeString("chassisNumber"),
            rcAvailable = o.safeBoolean("rcAvailable", true),
            purchaseDate = o.safeString("purchaseDate"),
            purchaseAmount = o.safeDouble("purchaseAmount", 0.0),
            sellerName = o.safeString("sellerName"),
            sellerMobile = o.safeString("sellerMobile"),
            vehicleLocation = o.safeString("vehicleLocation", "Amravati Yard"),
            vehicleCondition = o.safeString("vehicleCondition").ifBlank { o.safeString("condition", "Accidental") },
            arrivalDate = o.safeString("arrivalDate"),
            expectedDeliveryDate = o.safeString("expectedDeliveryDate"),
            repairStatus = o.safeString("repairStatus", "Purchased"),
            notes = o.safeString("notes"),
            mainPhotoUri = o.safeString("mainPhotoUri").ifBlank { o.safeString("photoUri") },
            isArchived = o.safeBoolean("isArchived", false),
            createdAt = o.safeLong("createdAt", now),
            updatedAt = o.safeLong("updatedAt", now)
        )
    }

    private fun vehiclePhotoToJson(p: VehiclePhoto) = JSONObject().apply {
        put("id", p.id)
        put("vehicleId", p.vehicleId)
        put("category", p.category)
        put("photoUri", p.photoUri)
        put("caption", p.caption)
        put("uploadedAt", p.uploadedAt)
    }

    private fun jsonToVehiclePhoto(o: JSONObject) = VehiclePhoto(
        id = o.safeLong("id", 0L),
        vehicleId = o.safeString("vehicleId"),
        category = o.safeString("category", "Damage Photos"),
        photoUri = o.safeString("photoUri").ifBlank { o.safeString("uri") },
        caption = o.safeString("caption"),
        uploadedAt = o.safeLong("uploadedAt", System.currentTimeMillis())
    )

    private fun oemPartToJson(p: OemPart) = JSONObject().apply {
        put("id", p.id)
        put("vehicleMake", p.vehicleMake)
        put("vehicleModel", p.vehicleModel)
        put("variant", p.variant)
        put("partName", p.partName)
        put("oemPartNumber", p.oemPartNumber)
        put("alternatePartNumber", p.alternatePartNumber)
        put("category", p.category)
        put("defaultPurchasePrice", p.defaultPurchasePrice)
        put("defaultSellingPrice", p.defaultSellingPrice)
        put("preferredSupplier", p.preferredSupplier)
        put("remarks", p.remarks)
        put("imageUri", p.imageUri)
        put("stockQuantity", p.stockQuantity)
        put("rackLocation", p.rackLocation)
        put("updatedAt", p.updatedAt)
    }

    private fun jsonToOemPart(o: JSONObject) = OemPart(
        id = o.safeLong("id", 0L),
        vehicleMake = o.safeString("vehicleMake", "Universal"),
        vehicleModel = o.safeString("vehicleModel", "All Models"),
        variant = o.safeString("variant"),
        partName = o.safeString("partName"),
        oemPartNumber = o.safeString("oemPartNumber").ifBlank { o.safeString("oemNumber") },
        alternatePartNumber = o.safeString("alternatePartNumber"),
        category = o.safeString("category", "Other"),
        defaultPurchasePrice = o.safeDouble("defaultPurchasePrice", 0.0),
        defaultSellingPrice = o.safeDouble("defaultSellingPrice", 0.0),
        preferredSupplier = o.safeString("preferredSupplier"),
        remarks = o.safeString("remarks"),
        imageUri = o.safeString("imageUri"),
        stockQuantity = o.safeInt("stockQuantity", 0),
        rackLocation = o.safeString("rackLocation"),
        updatedAt = o.safeLong("updatedAt", System.currentTimeMillis())
    )

    private fun estimateToJson(e: Estimate) = JSONObject().apply {
        put("id", e.id)
        put("estimateNumber", e.estimateNumber)
        put("vehicleId", e.vehicleId)
        put("registrationNumber", e.registrationNumber)
        put("makeAndModel", e.makeAndModel)
        put("variant", e.variant)
        put("customerName", e.customerName)
        put("customerMobile", e.customerMobile)
        put("estimateDate", e.estimateDate)
        put("estimateStatus", e.estimateStatus)
        put("labourCharges", e.labourCharges)
        put("dentingCharges", e.dentingCharges)
        put("paintingCharges", e.paintingCharges)
        put("mechanicalCharges", e.mechanicalCharges)
        put("otherCharges", e.otherCharges)
        put("discount", e.discount)
        put("internalRemarks", e.internalRemarks)
        put("createdAt", e.createdAt)
    }

    private fun jsonToEstimate(o: JSONObject): Estimate {
        val now = System.currentTimeMillis()
        val resolvedId = o.safeString("id").ifBlank { o.safeString("estimateNumber") }.ifBlank { "AKM-EST-$now" }
        return Estimate(
            id = resolvedId,
            estimateNumber = o.safeString("estimateNumber").ifBlank { resolvedId },
            vehicleId = o.safeString("vehicleId"),
            registrationNumber = o.safeString("registrationNumber"),
            makeAndModel = o.safeString("makeAndModel"),
            variant = o.safeString("variant"),
            customerName = o.safeString("customerName"),
            customerMobile = o.safeString("customerMobile"),
            estimateDate = o.safeString("estimateDate"),
            estimateStatus = o.safeString("estimateStatus", "Draft"),
            labourCharges = o.safeDouble("labourCharges", 0.0),
            dentingCharges = o.safeDouble("dentingCharges", 0.0),
            paintingCharges = o.safeDouble("paintingCharges", 0.0),
            mechanicalCharges = o.safeDouble("mechanicalCharges", 0.0),
            otherCharges = o.safeDouble("otherCharges", 0.0),
            discount = o.safeDouble("discount", 0.0),
            internalRemarks = o.safeString("internalRemarks"),
            createdAt = o.safeLong("createdAt", now)
        )
    }

    private fun estimateItemToJson(it: EstimateItem) = JSONObject().apply {
        put("id", it.id)
        put("estimateId", it.estimateId)
        put("vehicleId", it.vehicleId)
        put("partName", it.partName)
        put("oemNumber", it.oemNumber)
        put("quantity", it.quantity)
        put("purchasePrice", it.purchasePrice)
        put("sellingPrice", it.sellingPrice)
    }

    private fun jsonToEstimateItem(o: JSONObject) = EstimateItem(
        id = o.safeLong("id", 0L),
        estimateId = o.safeString("estimateId"),
        vehicleId = o.safeString("vehicleId"),
        partName = o.safeString("partName"),
        oemNumber = o.safeString("oemNumber").ifBlank { o.safeString("oemPartNumber") },
        quantity = o.safeInt("quantity", 1).coerceAtLeast(1),
        purchasePrice = o.safeDouble("purchasePrice", 0.0),
        sellingPrice = o.safeDouble("sellingPrice", 0.0)
    )

    private fun requirementToJson(r: VehiclePartRequirement) = JSONObject().apply {
        put("id", r.id)
        put("vehicleId", r.vehicleId)
        put("registrationNumber", r.registrationNumber)
        put("makeAndModel", r.makeAndModel)
        put("estimateNumber", r.estimateNumber)
        put("partName", r.partName)
        put("oemNumber", r.oemNumber)
        put("requiredQuantity", r.requiredQuantity)
        put("orderedQuantity", r.orderedQuantity)
        put("receivedQuantity", r.receivedQuantity)
        put("installedQuantity", r.installedQuantity)
        put("returnedQuantity", r.returnedQuantity)
        put("purchasePrice", r.purchasePrice)
        put("sellingPrice", r.sellingPrice)
        put("preferredSupplier", r.preferredSupplier)
        put("priority", r.priority)
        put("status", r.status)
        put("requirementDate", r.requirementDate)
        put("notes", r.notes)
        put("createdAt", r.createdAt)
    }

    private fun jsonToRequirement(o: JSONObject) = VehiclePartRequirement(
        id = o.safeLong("id", 0L),
        vehicleId = o.safeString("vehicleId"),
        registrationNumber = o.safeString("registrationNumber"),
        makeAndModel = o.safeString("makeAndModel"),
        estimateNumber = o.safeString("estimateNumber"),
        partName = o.safeString("partName"),
        oemNumber = o.safeString("oemNumber").ifBlank { o.safeString("oemPartNumber") },
        requiredQuantity = o.safeInt("requiredQuantity", 1).coerceAtLeast(1),
        orderedQuantity = o.safeInt("orderedQuantity", 0),
        receivedQuantity = o.safeInt("receivedQuantity", 0),
        installedQuantity = o.safeInt("installedQuantity", 0),
        returnedQuantity = o.safeInt("returnedQuantity", 0),
        purchasePrice = o.safeDouble("purchasePrice", 0.0),
        sellingPrice = o.safeDouble("sellingPrice", 0.0),
        preferredSupplier = o.safeString("preferredSupplier"),
        priority = o.safeString("priority", "Normal"),
        status = o.safeString("status", "PENDING"),
        requirementDate = o.safeString("requirementDate"),
        notes = o.safeString("notes"),
        createdAt = o.safeLong("createdAt", System.currentTimeMillis())
    )

    private fun receivingLogToJson(l: PartReceivingLog) = JSONObject().apply {
        put("id", l.id)
        put("requirementId", l.requirementId)
        put("vehicleId", l.vehicleId)
        put("registrationNumber", l.registrationNumber)
        put("partName", l.partName)
        put("oemNumber", l.oemNumber)
        put("supplier", l.supplier)
        put("invoiceNumber", l.invoiceNumber)
        put("invoiceDate", l.invoiceDate)
        put("actualReceivedDate", l.actualReceivedDate)
        put("receivedQuantity", l.receivedQuantity)
        put("purchasePrice", l.purchasePrice)
        put("partCondition", l.partCondition)
        put("receivedBy", l.receivedBy)
        put("remarks", l.remarks)
        put("photoUri", l.photoUri)
        put("createdAt", l.createdAt)
    }

    private fun jsonToReceivingLog(o: JSONObject) = PartReceivingLog(
        id = o.safeLong("id", 0L),
        requirementId = o.safeLong("requirementId", 0L),
        vehicleId = o.safeString("vehicleId"),
        registrationNumber = o.safeString("registrationNumber"),
        partName = o.safeString("partName"),
        oemNumber = o.safeString("oemNumber").ifBlank { o.safeString("oemPartNumber") },
        supplier = o.safeString("supplier"),
        invoiceNumber = o.safeString("invoiceNumber"),
        invoiceDate = o.safeString("invoiceDate"),
        actualReceivedDate = o.safeString("actualReceivedDate"),
        receivedQuantity = o.safeInt("receivedQuantity", 1),
        purchasePrice = o.safeDouble("purchasePrice", 0.0),
        partCondition = o.safeString("partCondition", "Good"),
        receivedBy = o.safeString("receivedBy", "AK MOTORS AMRAVATI"),
        remarks = o.safeString("remarks"),
        photoUri = o.safeString("photoUri"),
        createdAt = o.safeLong("createdAt", System.currentTimeMillis())
    )

    private fun supplierToJson(s: Supplier) = JSONObject().apply {
        put("id", s.id)
        put("name", s.name)
        put("contactPerson", s.contactPerson)
        put("mobileNumber", s.mobileNumber)
        put("whatsAppNumber", s.whatsAppNumber)
        put("address", s.address)
        put("gstNumber", s.gstNumber)
        put("email", s.email)
        put("partsSupplied", s.partsSupplied)
        put("rating", s.rating.toDouble())
    }

    private fun jsonToSupplier(o: JSONObject) = Supplier(
        id = o.safeLong("id", 0L),
        name = o.safeString("name"),
        contactPerson = o.safeString("contactPerson"),
        mobileNumber = o.safeString("mobileNumber"),
        whatsAppNumber = o.safeString("whatsAppNumber"),
        address = o.safeString("address", "Amravati"),
        gstNumber = o.safeString("gstNumber"),
        email = o.safeString("email"),
        partsSupplied = o.safeString("partsSupplied", "OEM Body & Mechanical"),
        rating = o.safeDouble("rating", 5.0).toFloat()
    )

    private fun poToJson(po: PurchaseOrder) = JSONObject().apply {
        put("id", po.id)
        put("poNumber", po.poNumber)
        put("supplierId", po.supplierId)
        put("supplierName", po.supplierName)
        put("orderDate", po.orderDate)
        put("expectedDeliveryDate", po.expectedDeliveryDate)
        put("totalAmount", po.totalAmount)
        put("status", po.status)
        put("invoiceNumber", po.invoiceNumber)
        put("paymentStatus", po.paymentStatus)
        put("notes", po.notes)
        put("createdAt", po.createdAt)
    }

    private fun jsonToPo(o: JSONObject): PurchaseOrder {
        val now = System.currentTimeMillis()
        val resolvedId = o.safeString("id").ifBlank { o.safeString("poNumber") }.ifBlank { "AKM-PO-$now" }
        return PurchaseOrder(
            id = resolvedId,
            poNumber = o.safeString("poNumber").ifBlank { resolvedId },
            supplierId = o.safeLong("supplierId", 0L),
            supplierName = o.safeString("supplierName"),
            orderDate = o.safeString("orderDate"),
            expectedDeliveryDate = o.safeString("expectedDeliveryDate"),
            totalAmount = o.safeDouble("totalAmount", 0.0),
            status = o.safeString("status", "Placed"),
            invoiceNumber = o.safeString("invoiceNumber"),
            paymentStatus = o.safeString("paymentStatus", "Unpaid"),
            notes = o.safeString("notes"),
            createdAt = o.safeLong("createdAt", now)
        )
    }

    private fun poItemToJson(it: PurchaseOrderItem) = JSONObject().apply {
        put("id", it.id)
        put("poId", it.poId)
        put("vehicleId", it.vehicleId)
        put("vehicleNumber", it.vehicleNumber)
        put("makeAndModel", it.makeAndModel)
        put("partName", it.partName)
        put("oemNumber", it.oemNumber)
        put("quantity", it.quantity)
        put("receivedQuantity", it.receivedQuantity)
        put("purchasePrice", it.purchasePrice)
    }

    private fun jsonToPoItem(o: JSONObject) = PurchaseOrderItem(
        id = o.safeLong("id", 0L),
        poId = o.safeString("poId"),
        vehicleId = o.safeString("vehicleId"),
        vehicleNumber = o.safeString("vehicleNumber"),
        makeAndModel = o.safeString("makeAndModel"),
        partName = o.safeString("partName"),
        oemNumber = o.safeString("oemNumber"),
        quantity = o.safeInt("quantity", 1),
        receivedQuantity = o.safeInt("receivedQuantity", 0),
        purchasePrice = o.safeDouble("purchasePrice", 0.0)
    )

    private fun expenseToJson(e: Expense) = JSONObject().apply {
        put("id", e.id)
        put("vehicleId", e.vehicleId ?: JSONObject.NULL)
        put("vehicleRegistration", e.vehicleRegistration ?: JSONObject.NULL)
        put("title", e.title)
        put("category", e.category)
        put("amount", e.amount)
        put("date", e.date)
        put("paymentMode", e.paymentMode)
        put("remarks", e.remarks)
        put("receiptPhotoUri", e.receiptPhotoUri)
        put("createdAt", e.createdAt)
    }

    private fun jsonToExpense(o: JSONObject) = Expense(
        id = o.safeLong("id", 0L),
        vehicleId = o.safeNullableString("vehicleId"),
        vehicleRegistration = o.safeNullableString("vehicleRegistration"),
        title = o.safeString("title"),
        category = o.safeString("category", "Other"),
        amount = o.safeDouble("amount", 0.0),
        date = o.safeString("date"),
        paymentMode = o.safeString("paymentMode", "Cash"),
        remarks = o.safeString("remarks"),
        receiptPhotoUri = o.safeString("receiptPhotoUri"),
        createdAt = o.safeLong("createdAt", System.currentTimeMillis())
    )

    private fun paymentToJson(p: CustomerPayment) = JSONObject().apply {
        put("id", p.id)
        put("vehicleId", p.vehicleId)
        put("vehicleRegistration", p.vehicleRegistration)
        put("amount", p.amount)
        put("date", p.date)
        put("paymentMode", p.paymentMode)
        put("receiptNumber", p.receiptNumber)
        put("notes", p.notes)
        put("createdAt", p.createdAt)
    }

    private fun jsonToPayment(o: JSONObject) = CustomerPayment(
        id = o.safeLong("id", 0L),
        vehicleId = o.safeString("vehicleId"),
        vehicleRegistration = o.safeString("vehicleRegistration"),
        amount = o.safeDouble("amount", 0.0),
        date = o.safeString("date"),
        paymentMode = o.safeString("paymentMode", "UPI"),
        receiptNumber = o.safeString("receiptNumber"),
        notes = o.safeString("notes"),
        createdAt = o.safeLong("createdAt", System.currentTimeMillis())
    )

    private fun partReturnToJson(r: PartReturn) = JSONObject().apply {
        put("id", r.id)
        put("requirementId", r.requirementId)
        put("vehicleId", r.vehicleId)
        put("partName", r.partName)
        put("oemNumber", r.oemNumber)
        put("supplier", r.supplier)
        put("returnQuantity", r.returnQuantity)
        put("returnDate", r.returnDate)
        put("reason", r.reason)
        put("refundAmount", r.refundAmount)
        put("replacementDetails", r.replacementDetails)
        put("remarks", r.remarks)
        put("createdAt", r.createdAt)
    }

    private fun jsonToPartReturn(o: JSONObject) = PartReturn(
        id = o.safeLong("id", 0L),
        requirementId = o.safeLong("requirementId", 0L),
        vehicleId = o.safeString("vehicleId"),
        partName = o.safeString("partName"),
        oemNumber = o.safeString("oemNumber"),
        supplier = o.safeString("supplier"),
        returnQuantity = o.safeInt("returnQuantity", 1),
        returnDate = o.safeString("returnDate"),
        reason = o.safeString("reason", "Damaged Part"),
        refundAmount = o.safeDouble("refundAmount", 0.0),
        replacementDetails = o.safeString("replacementDetails"),
        remarks = o.safeString("remarks"),
        createdAt = o.safeLong("createdAt", System.currentTimeMillis())
    )

    private fun uploadedBatchToJson(b: UploadedPartsBatch) = JSONObject().apply {
        put("id", b.id)
        put("estimateId", b.estimateId)
        put("vehicleId", b.vehicleId)
        put("fileName", b.fileName)
        put("fileFormat", b.fileFormat)
        put("itemCount", b.itemCount)
        put("uploadedAt", b.uploadedAt)
    }

    private fun jsonToUploadedBatch(o: JSONObject) = UploadedPartsBatch(
        id = o.safeLong("id", 0L),
        estimateId = o.safeString("estimateId"),
        vehicleId = o.safeString("vehicleId"),
        fileName = o.safeString("fileName"),
        fileFormat = o.safeString("fileFormat", "PDF"),
        itemCount = o.safeInt("itemCount", 0),
        uploadedAt = o.safeLong("uploadedAt", System.currentTimeMillis())
    )

    private fun uploadedEntryToJson(e: UploadedPartEntry) = JSONObject().apply {
        put("id", e.id)
        put("batchId", e.batchId)
        put("estimateId", e.estimateId)
        put("partName", e.partName)
        put("oemNumber", e.oemNumber)
        put("quantity", e.quantity)
        put("rate", e.rate)
    }

    private fun jsonToUploadedEntry(o: JSONObject) = UploadedPartEntry(
        id = o.safeLong("id", 0L),
        batchId = o.safeLong("batchId", 0L),
        estimateId = o.safeString("estimateId"),
        partName = o.safeString("partName"),
        oemNumber = o.safeString("oemNumber"),
        quantity = o.safeInt("quantity", 1),
        rate = o.safeDouble("rate", 0.0)
    )

    private fun inventoryToJson(i: InventoryStockItem) = JSONObject().apply {
        put("id", i.id)
        put("companyMake", i.companyMake)
        put("vehicleModel", i.vehicleModel)
        put("partName", i.partName)
        put("oemPartNumber", i.oemPartNumber)
        put("price", i.price)
        put("stockQuantity", i.stockQuantity)
        put("minStockAlert", i.minStockAlert)
        put("location", i.location)
        put("photoUri", i.photoUri)
        put("notes", i.notes)
        put("updatedAt", i.updatedAt)
    }

    private fun jsonToInventory(o: JSONObject) = InventoryStockItem(
        id = o.safeLong("id", 0L),
        companyMake = o.safeString("companyMake", "Universal"),
        vehicleModel = o.safeString("vehicleModel"),
        partName = o.safeString("partName"),
        oemPartNumber = o.safeString("oemPartNumber").ifBlank { o.safeString("oemNumber") },
        price = o.safeDouble("price", 0.0),
        stockQuantity = o.safeInt("stockQuantity", 0),
        minStockAlert = o.safeInt("minStockAlert", 2),
        location = o.safeString("location"),
        photoUri = o.safeString("photoUri"),
        notes = o.safeString("notes"),
        updatedAt = o.safeLong("updatedAt", System.currentTimeMillis())
    )

    private fun deletedVehicleToJson(v: DeletedVehicleRecord) = JSONObject().apply {
        put("archiveId", v.archiveId)
        put("vehicleId", v.vehicleId)
        put("registrationNumber", v.registrationNumber)
        put("make", v.make)
        put("model", v.model)
        put("variant", v.variant)
        put("manufacturingYear", v.manufacturingYear)
        put("registrationYear", v.registrationYear)
        put("fuelType", v.fuelType)
        put("transmission", v.transmission)
        put("ownership", v.ownership)
        put("engineNumber", v.engineNumber)
        put("chassisNumber", v.chassisNumber)
        put("rcAvailable", v.rcAvailable)
        put("purchaseDate", v.purchaseDate)
        put("purchaseAmount", v.purchaseAmount)
        put("sellerName", v.sellerName)
        put("sellerMobile", v.sellerMobile)
        put("vehicleLocation", v.vehicleLocation)
        put("vehicleCondition", v.vehicleCondition)
        put("arrivalDate", v.arrivalDate)
        put("expectedDeliveryDate", v.expectedDeliveryDate)
        put("repairStatus", v.repairStatus)
        put("notes", v.notes)
        put("mainPhotoUri", v.mainPhotoUri)
        put("deletedAt", v.deletedAt)
    }

    private fun jsonToDeletedVehicle(o: JSONObject) = DeletedVehicleRecord(
        archiveId = o.safeLong("archiveId", 0L),
        vehicleId = o.safeString("vehicleId").ifBlank { o.safeString("id") },
        registrationNumber = o.safeString("registrationNumber"),
        make = o.safeString("make"),
        model = o.safeString("model"),
        variant = o.safeString("variant"),
        manufacturingYear = o.safeInt("manufacturingYear", 2023),
        registrationYear = o.safeInt("registrationYear", 2023),
        fuelType = o.safeString("fuelType", "Diesel"),
        transmission = o.safeString("transmission", "Manual"),
        ownership = o.safeString("ownership", "1st Owner"),
        engineNumber = o.safeString("engineNumber"),
        chassisNumber = o.safeString("chassisNumber"),
        rcAvailable = o.safeBoolean("rcAvailable", true),
        purchaseDate = o.safeString("purchaseDate"),
        purchaseAmount = o.safeDouble("purchaseAmount", 0.0),
        sellerName = o.safeString("sellerName"),
        sellerMobile = o.safeString("sellerMobile"),
        vehicleLocation = o.safeString("vehicleLocation", "Amravati Yard"),
        vehicleCondition = o.safeString("vehicleCondition", "Accidental"),
        arrivalDate = o.safeString("arrivalDate"),
        expectedDeliveryDate = o.safeString("expectedDeliveryDate"),
        repairStatus = o.safeString("repairStatus", "Purchased"),
        notes = o.safeString("notes"),
        mainPhotoUri = o.safeString("mainPhotoUri"),
        deletedAt = o.safeLong("deletedAt", System.currentTimeMillis())
    )

    private fun deletedPartToJson(p: DeletedPartRecord) = JSONObject().apply {
        put("archiveId", p.archiveId)
        put("sourceType", p.sourceType)
        put("companyMake", p.companyMake)
        put("vehicleModel", p.vehicleModel)
        put("vehicleId", p.vehicleId)
        put("registrationNumber", p.registrationNumber)
        put("estimateNumber", p.estimateNumber)
        put("partName", p.partName)
        put("oemPartNumber", p.oemPartNumber)
        put("category", p.category)
        put("quantity", p.quantity)
        put("purchasePrice", p.purchasePrice)
        put("sellingPrice", p.sellingPrice)
        put("location", p.location)
        put("supplier", p.supplier)
        put("photoUri", p.photoUri)
        put("notes", p.notes)
        put("deletedAt", p.deletedAt)
    }

    private fun jsonToDeletedPart(o: JSONObject) = DeletedPartRecord(
        archiveId = o.safeLong("archiveId", 0L),
        sourceType = o.safeString("sourceType", "OEM"),
        companyMake = o.safeString("companyMake"),
        vehicleModel = o.safeString("vehicleModel"),
        vehicleId = o.safeString("vehicleId"),
        registrationNumber = o.safeString("registrationNumber"),
        estimateNumber = o.safeString("estimateNumber"),
        partName = o.safeString("partName"),
        oemPartNumber = o.safeString("oemPartNumber").ifBlank { o.safeString("oemNumber") },
        category = o.safeString("category", "Other"),
        quantity = o.safeInt("quantity", 1),
        purchasePrice = o.safeDouble("purchasePrice", 0.0),
        sellingPrice = o.safeDouble("sellingPrice", 0.0),
        location = o.safeString("location"),
        supplier = o.safeString("supplier"),
        photoUri = o.safeString("photoUri"),
        notes = o.safeString("notes"),
        deletedAt = o.safeLong("deletedAt", System.currentTimeMillis())
    )

    private fun deletedEstimateToJson(e: DeletedEstimateRecord) = JSONObject().apply {
        put("archiveId", e.archiveId)
        put("estimateId", e.estimateId)
        put("estimateNumber", e.estimateNumber)
        put("vehicleId", e.vehicleId)
        put("registrationNumber", e.registrationNumber)
        put("makeAndModel", e.makeAndModel)
        put("variant", e.variant)
        put("customerName", e.customerName)
        put("customerMobile", e.customerMobile)
        put("estimateDate", e.estimateDate)
        put("estimateStatus", e.estimateStatus)
        put("labourCharges", e.labourCharges)
        put("dentingCharges", e.dentingCharges)
        put("paintingCharges", e.paintingCharges)
        put("mechanicalCharges", e.mechanicalCharges)
        put("otherCharges", e.otherCharges)
        put("discount", e.discount)
        put("internalRemarks", e.internalRemarks)
        put("originalCreatedAt", e.originalCreatedAt)
        put("itemsJson", e.itemsJson)
        put("itemsCount", e.itemsCount)
        put("grandTotal", e.grandTotal)
        put("deletedAt", e.deletedAt)
    }

    private fun jsonToDeletedEstimate(o: JSONObject) = DeletedEstimateRecord(
        archiveId = o.safeLong("archiveId", 0L),
        estimateId = o.safeString("estimateId").ifBlank { o.safeString("id") },
        estimateNumber = o.safeString("estimateNumber"),
        vehicleId = o.safeString("vehicleId"),
        registrationNumber = o.safeString("registrationNumber"),
        makeAndModel = o.safeString("makeAndModel"),
        variant = o.safeString("variant"),
        customerName = o.safeString("customerName"),
        customerMobile = o.safeString("customerMobile"),
        estimateDate = o.safeString("estimateDate"),
        estimateStatus = o.safeString("estimateStatus", "Draft"),
        labourCharges = o.safeDouble("labourCharges", 0.0),
        dentingCharges = o.safeDouble("dentingCharges", 0.0),
        paintingCharges = o.safeDouble("paintingCharges", 0.0),
        mechanicalCharges = o.safeDouble("mechanicalCharges", 0.0),
        otherCharges = o.safeDouble("otherCharges", 0.0),
        discount = o.safeDouble("discount", 0.0),
        internalRemarks = o.safeString("internalRemarks"),
        originalCreatedAt = o.safeLong("originalCreatedAt", System.currentTimeMillis()),
        itemsJson = o.safeString("itemsJson", "[]"),
        itemsCount = o.safeInt("itemsCount", 0),
        grandTotal = o.safeDouble("grandTotal", 0.0),
        deletedAt = o.safeLong("deletedAt", System.currentTimeMillis())
    )

    private fun vehicleDocumentToJson(d: VehicleDocument) = JSONObject().apply {
        put("id", d.id)
        put("vehicleId", d.vehicleId)
        put("registrationNumber", d.registrationNumber)
        put("category", d.category)
        put("title", d.title)
        put("documentNumber", d.documentNumber)
        put("fileUri", d.fileUri)
        put("mimeType", d.mimeType)
        put("fileName", d.fileName)
        put("isWatermarked", d.isWatermarked)
        put("notes", d.notes)
        put("uploadedAt", d.uploadedAt)
        put("updatedAt", d.updatedAt)
    }

    private fun jsonToVehicleDocument(o: JSONObject) = VehicleDocument(
        id = o.safeLong("id", 0L),
        vehicleId = o.safeString("vehicleId"),
        registrationNumber = o.safeString("registrationNumber"),
        category = o.safeString("category", "Original RC"),
        title = o.safeString("title", "Vehicle Document"),
        documentNumber = o.safeString("documentNumber"),
        fileUri = o.safeString("fileUri").ifBlank { o.safeString("uri") },
        mimeType = o.safeString("mimeType", "image/jpeg"),
        fileName = o.safeString("fileName"),
        isWatermarked = o.safeBoolean("isWatermarked", true),
        notes = o.safeString("notes"),
        uploadedAt = o.safeLong("uploadedAt", System.currentTimeMillis()),
        updatedAt = o.safeLong("updatedAt", System.currentTimeMillis())
    )

    private fun usedCarPartToJson(p: UsedCarPart) = JSONObject().apply {
        put("id", p.id)
        put("vehicleId", p.vehicleId)
        put("registrationNumber", p.registrationNumber)
        put("makeAndModel", p.makeAndModel)
        put("partName", p.partName)
        put("partCode", p.partCode)
        put("status", p.status)
        put("conditionGrade", p.conditionGrade)
        put("photoUri", p.photoUri)
        put("vendorName", p.vendorName)
        put("vendorMobile", p.vendorMobile)
        put("agreedPrice", p.agreedPrice)
        put("estimatedNewPrice", p.estimatedNewPrice)
        put("receivedDate", p.receivedDate)
        put("notes", p.notes)
        put("createdAt", p.createdAt)
        put("updatedAt", p.updatedAt)
    }

    private fun jsonToUsedCarPart(o: JSONObject) = UsedCarPart(
        id = o.safeLong("id", 0L),
        vehicleId = o.safeString("vehicleId"),
        registrationNumber = o.safeString("registrationNumber"),
        makeAndModel = o.safeString("makeAndModel"),
        partName = o.safeString("partName"),
        partCode = o.safeString("partCode"),
        status = o.safeString("status", "PENDING"),
        conditionGrade = o.safeString("conditionGrade", "Good Working"),
        photoUri = o.safeString("photoUri"),
        vendorName = o.safeString("vendorName"),
        vendorMobile = o.safeString("vendorMobile"),
        agreedPrice = o.safeDouble("agreedPrice", 0.0),
        estimatedNewPrice = o.safeDouble("estimatedNewPrice", 0.0),
        receivedDate = o.safeString("receivedDate"),
        notes = o.safeString("notes"),
        createdAt = o.safeLong("createdAt", System.currentTimeMillis()),
        updatedAt = o.safeLong("updatedAt", System.currentTimeMillis())
    )
}
