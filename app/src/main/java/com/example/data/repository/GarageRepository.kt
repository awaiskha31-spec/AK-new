package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.room.withTransaction
import com.example.cloud.CloudSyncBridge
import com.example.cloud.SyncIdGenerator
import com.example.data.dao.GarageDao
import com.example.data.database.AppDatabase
import com.example.data.entity.*
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class GarageRepository(
    private val db: AppDatabase,
    private val dao: GarageDao
) {
    @Volatile
    private var syncBridge: CloudSyncBridge = CloudSyncBridge.NoOp

    fun attachSyncBridge(bridge: CloudSyncBridge) {
        syncBridge = bridge
    }

    private fun Long.orSyncId(): Long = if (this > 0L) this else SyncIdGenerator.nextId()

    // --- Vehicles ---
    val allActiveVehicles: Flow<List<Vehicle>> = dao.getAllActiveVehicles()
    val archivedVehicles: Flow<List<Vehicle>> = dao.getArchivedVehicles()

    suspend fun refreshDatabase() {
        db.invalidationTracker.refreshVersionsSync()
        dao.getAllUsedVehicleIds()
    }

    fun getVehicleById(id: String): Flow<Vehicle?> = dao.getVehicleById(id)
    suspend fun getVehicleByIdImmediate(id: String): Vehicle? = dao.getVehicleByIdImmediate(id)
    suspend fun getVehicleByRegNo(regNo: String): Vehicle? = dao.getVehicleByRegNo(regNo)

    suspend fun insertVehicle(vehicle: Vehicle) {
        dao.insertVehicle(vehicle)
        syncBridge.onVehicleUpserted(vehicle)
    }

    suspend fun updateVehicle(vehicle: Vehicle) {
        dao.updateVehicle(vehicle)
        syncBridge.onVehicleUpserted(vehicle)
    }

    suspend fun saveNewVehicleSafe(vehicle: Vehicle): Vehicle {
        val saved = db.withTransaction {
            val usedIds = dao.getAllUsedVehicleIds().map { it.uppercase() }.toSet()
            var candidateId = vehicle.id.trim().ifBlank { "AKM-V001" }
            if (candidateId.uppercase() in usedIds) {
                val maxNum = usedIds.mapNotNull { id ->
                    Regex("AKM-V(\\d+)", RegexOption.IGNORE_CASE).find(id)?.groupValues?.getOrNull(1)?.toIntOrNull()
                }.maxOrNull() ?: 0
                var nextNum = maxNum + 1
                while ("AKM-V${nextNum.toString().padStart(3, '0')}".uppercase() in usedIds) {
                    nextNum++
                }
                candidateId = "AKM-V${nextNum.toString().padStart(3, '0')}"
            }
            val safeVehicle = vehicle.copy(id = candidateId)
            dao.insertVehicle(safeVehicle)
            safeVehicle
        }
        syncBridge.onVehicleUpserted(saved)
        return saved
    }

    suspend fun deleteVehicle(vehicle: Vehicle) {
        val now = System.currentTimeMillis()
        val archivedVehicle = DeletedVehicleRecord(
            archiveId = SyncIdGenerator.nextId(),
            vehicleId = vehicle.id,
            registrationNumber = vehicle.registrationNumber,
            make = vehicle.make,
            model = vehicle.model,
            variant = vehicle.variant,
            manufacturingYear = vehicle.manufacturingYear,
            registrationYear = vehicle.registrationYear,
            fuelType = vehicle.fuelType,
            transmission = vehicle.transmission,
            ownership = vehicle.ownership,
            engineNumber = vehicle.engineNumber,
            chassisNumber = vehicle.chassisNumber,
            rcAvailable = vehicle.rcAvailable,
            purchaseDate = vehicle.purchaseDate,
            purchaseAmount = vehicle.purchaseAmount,
            sellerName = vehicle.sellerName,
            sellerMobile = vehicle.sellerMobile,
            vehicleLocation = vehicle.vehicleLocation,
            vehicleCondition = vehicle.vehicleCondition,
            arrivalDate = vehicle.arrivalDate,
            expectedDeliveryDate = vehicle.expectedDeliveryDate,
            repairStatus = vehicle.repairStatus,
            notes = vehicle.notes,
            mainPhotoUri = vehicle.mainPhotoUri,
            deletedAt = now
        )
        var archivedParts: List<DeletedPartRecord> = emptyList()
        val archivedEstimates = mutableListOf<DeletedEstimateRecord>()
        db.withTransaction {
            dao.insertDeletedVehicle(archivedVehicle)
            val linkedReqs = dao.getRequirementsForVehicleImmediate(vehicle.id)
            if (linkedReqs.isNotEmpty()) {
                archivedParts = linkedReqs.map { req ->
                    DeletedPartRecord(
                        archiveId = SyncIdGenerator.nextId(),
                        sourceType = "REQUIREMENT",
                        companyMake = vehicle.make,
                        vehicleModel = vehicle.model,
                        vehicleId = req.vehicleId,
                        registrationNumber = req.registrationNumber,
                        estimateNumber = req.estimateNumber,
                        partName = req.partName,
                        oemPartNumber = req.oemNumber,
                        quantity = req.requiredQuantity,
                        purchasePrice = req.purchasePrice,
                        sellingPrice = req.sellingPrice,
                        supplier = req.preferredSupplier,
                        notes = req.notes,
                        deletedAt = now
                    )
                }
                dao.insertAllDeletedParts(archivedParts)
            }
            val linkedEstimates = dao.getEstimatesForVehicleImmediate(vehicle.id)
            for (est in linkedEstimates) {
                val estItems = dao.getItemsForEstimateImmediate(est.id)
                val delEst = buildDeletedEstimateRecord(est, estItems, now).copy(archiveId = SyncIdGenerator.nextId())
                archivedEstimates += delEst
                dao.insertDeletedEstimate(delEst)
            }
            dao.deleteUploadedEntriesForVehicle(vehicle.id)
            dao.deleteUploadedBatchesForVehicle(vehicle.id)
            dao.deleteEstimateItemsForVehicle(vehicle.id)
            dao.deleteEstimatesForVehicle(vehicle.id)
            dao.deleteReceivingLogsForVehicle(vehicle.id)
            dao.deletePoItemsForVehicle(vehicle.id)
            dao.deletePartReturnsForVehicle(vehicle.id)
            dao.deletePhotosForVehicle(vehicle.id)
            dao.deleteDocumentsForVehicle(vehicle.id)
            dao.deleteUsedPartsForVehicle(vehicle.id)
            dao.deleteRequirementsForVehicle(vehicle.id)
            dao.deleteExpensesForVehicle(vehicle.id)
            dao.deletePaymentsForVehicle(vehicle.id)
            dao.deleteVehicle(vehicle)
        }
        syncBridge.onDeletedVehicleUpserted(archivedVehicle)
        if (archivedParts.isNotEmpty()) syncBridge.onDeletedPartsUpserted(archivedParts)
        archivedEstimates.forEach { syncBridge.onDeletedEstimateUpserted(it) }
        syncBridge.onVehicleDeleted(vehicle.id)
    }

    // --- Vehicle Photos ---
    fun getPhotosForVehicle(vehicleId: String): Flow<List<VehiclePhoto>> = dao.getPhotosForVehicle(vehicleId)
    suspend fun insertPhoto(photo: VehiclePhoto): Long {
        val withId = photo.copy(id = photo.id.orSyncId())
        val rowId = dao.insertVehiclePhoto(withId)
        val saved = withId.copy(id = rowId)
        syncBridge.onVehiclePhotoUpserted(saved)
        return rowId
    }
    suspend fun deletePhoto(photo: VehiclePhoto) {
        dao.deleteVehiclePhoto(photo)
        syncBridge.onVehiclePhotoDeleted(photo.id)
    }

    // --- Vehicle KYC & Compliance Documents Vault ---
    fun getDocumentsForVehicle(vehicleId: String): Flow<List<VehicleDocument>> = dao.getDocumentsForVehicle(vehicleId)
    suspend fun getDocumentsForVehicleImmediate(vehicleId: String): List<VehicleDocument> = dao.getDocumentsForVehicleImmediate(vehicleId)
    suspend fun insertVehicleDocument(doc: VehicleDocument): Long {
        val withId = doc.copy(id = doc.id.orSyncId())
        val rowId = dao.insertVehicleDocument(withId)
        syncBridge.onVehicleDocUpserted(withId.copy(id = rowId))
        return rowId
    }
    suspend fun updateVehicleDocument(doc: VehicleDocument) {
        val updated = doc.copy(updatedAt = System.currentTimeMillis())
        dao.updateVehicleDocument(updated)
        syncBridge.onVehicleDocUpserted(updated)
    }
    suspend fun deleteVehicleDocument(doc: VehicleDocument) {
        dao.deleteVehicleDocument(doc)
        syncBridge.onVehicleDocDeleted(doc.id)
    }

    // --- Used Car Parts Tracker (Completely Separate from Parts Control / Pending Parts) ---
    val allUsedCarParts: Flow<List<UsedCarPart>> = dao.getAllUsedCarParts()
    fun getUsedPartsForVehicle(vehicleId: String): Flow<List<UsedCarPart>> = dao.getUsedPartsForVehicle(vehicleId)
    suspend fun getUsedPartsForVehicleImmediate(vehicleId: String): List<UsedCarPart> = dao.getUsedPartsForVehicleImmediate(vehicleId)
    suspend fun insertUsedCarPart(part: UsedCarPart): Long {
        val withId = part.copy(id = part.id.orSyncId())
        val rowId = dao.insertUsedCarPart(withId)
        syncBridge.onUsedPartUpserted(withId.copy(id = rowId))
        return rowId
    }
    suspend fun updateUsedCarPart(part: UsedCarPart) {
        val updated = part.copy(updatedAt = System.currentTimeMillis())
        dao.updateUsedCarPart(updated)
        syncBridge.onUsedPartUpserted(updated)
    }
    suspend fun deleteUsedCarPart(part: UsedCarPart) {
        val archived = DeletedPartRecord(
            archiveId = SyncIdGenerator.nextId(),
            sourceType = "USED_PART",
            vehicleId = part.vehicleId,
            registrationNumber = part.registrationNumber,
            vehicleModel = part.makeAndModel,
            partName = part.partName,
            oemPartNumber = part.partCode,
            category = part.conditionGrade,
            quantity = 1,
            purchasePrice = part.agreedPrice,
            sellingPrice = part.estimatedNewPrice,
            supplier = part.vendorName,
            photoUri = part.photoUri,
            notes = part.notes,
            deletedAt = System.currentTimeMillis()
        )
        db.withTransaction {
            dao.insertDeletedPart(archived)
            dao.deleteUsedCarPart(part)
        }
        syncBridge.onDeletedPartUpserted(archived)
        syncBridge.onUsedPartDeleted(part.id)
    }

    // --- OEM Parts Catalogue ---
    data class OemImportSummary(val addedCount: Int, val updatedCount: Int)

    val allOemParts: Flow<List<OemPart>> = dao.getAllOemParts()
    fun getOemPartsByMake(make: String): Flow<List<OemPart>> = dao.getOemPartsByMake(make)
    suspend fun insertOemPart(part: OemPart): Long {
        val withId = part.copy(id = part.id.orSyncId())
        val rowId = dao.insertOemPart(withId)
        syncBridge.onOemPartUpserted(withId.copy(id = rowId))
        return rowId
    }
    suspend fun updateOemPart(part: OemPart) {
        dao.updateOemPart(part)
        syncBridge.onOemPartUpserted(part)
    }
    suspend fun updateOemPartStock(partId: Long, newStock: Int) {
        dao.updateOemPartStock(partId, newStock.coerceAtLeast(0), System.currentTimeMillis())
        dao.getOemPartById(partId)?.let { syncBridge.onOemPartUpserted(it) }
    }
    suspend fun deleteOemPart(part: OemPart) {
        val archived = DeletedPartRecord(
            archiveId = SyncIdGenerator.nextId(),
            sourceType = "OEM",
            companyMake = part.vehicleMake,
            vehicleModel = part.vehicleModel,
            partName = part.partName,
            oemPartNumber = part.oemPartNumber,
            category = part.category,
            quantity = part.stockQuantity.coerceAtLeast(1),
            purchasePrice = part.defaultPurchasePrice,
            sellingPrice = part.defaultSellingPrice,
            location = part.rackLocation,
            supplier = part.preferredSupplier,
            photoUri = part.imageUri,
            notes = part.remarks,
            deletedAt = System.currentTimeMillis()
        )
        db.withTransaction {
            dao.insertDeletedPart(archived)
            dao.deleteOemPart(part)
        }
        syncBridge.onDeletedPartUpserted(archived)
        syncBridge.onOemPartDeleted(part.id)
    }

    suspend fun upsertOemPartsBulk(incomingParts: List<OemPart>): OemImportSummary {
        if (incomingParts.isEmpty()) return OemImportSummary(0, 0)
        val syncedParts = mutableListOf<OemPart>()
        val summary = db.withTransaction {
            val existing = dao.getAllOemPartsImmediate()
            val byOemNo = mutableMapOf<String, OemPart>()
            val byNameAndVehicle = mutableMapOf<String, OemPart>()
            existing.forEach { part ->
                val cleanOem = part.oemPartNumber.trim().uppercase()
                if (cleanOem.isNotEmpty() && cleanOem != "UPLOADED" && cleanOem != "MANUAL" && cleanOem != "OEM GENUINE") {
                    byOemNo[cleanOem] = part
                }
                val nameKey = "${part.partName.trim().lowercase()}|${part.vehicleMake.trim().lowercase()}|${part.vehicleModel.trim().lowercase()}"
                byNameAndVehicle[nameKey] = part
            }

            var added = 0
            var updated = 0
            val toInsert = mutableListOf<OemPart>()
            val toUpdate = mutableListOf<OemPart>()
            val now = System.currentTimeMillis()

            for (raw in incomingParts) {
                val cleanName = raw.partName.trim()
                if (cleanName.isBlank()) continue
                val cleanOem = raw.oemPartNumber.trim()
                val oemKey = cleanOem.uppercase()
                val nameKey = "${cleanName.lowercase()}|${raw.vehicleMake.trim().lowercase()}|${raw.vehicleModel.trim().lowercase()}"

                val match = (if (oemKey.isNotEmpty() && oemKey != "UPLOADED" && oemKey != "MANUAL" && oemKey != "OEM GENUINE") {
                    byOemNo[oemKey]
                } else null) ?: byNameAndVehicle[nameKey]

                if (match != null) {
                    val updatedPart = match.copy(
                        partName = cleanName,
                        oemPartNumber = if (oemKey.isNotEmpty() && oemKey != "UPLOADED") cleanOem else match.oemPartNumber,
                        vehicleMake = raw.vehicleMake.ifBlank { match.vehicleMake },
                        vehicleModel = raw.vehicleModel.ifBlank { match.vehicleModel },
                        category = if (raw.category.isNotBlank() && raw.category != "Other") raw.category else match.category,
                        defaultPurchasePrice = if (raw.defaultPurchasePrice > 0) raw.defaultPurchasePrice else match.defaultPurchasePrice,
                        defaultSellingPrice = if (raw.defaultSellingPrice > 0) raw.defaultSellingPrice else match.defaultSellingPrice,
                        preferredSupplier = raw.preferredSupplier.ifBlank { match.preferredSupplier },
                        imageUri = raw.imageUri.ifBlank { match.imageUri },
                        updatedAt = now
                    )
                    toUpdate.add(updatedPart)
                    byNameAndVehicle[nameKey] = updatedPart
                    if (oemKey.isNotEmpty() && oemKey != "UPLOADED") {
                        byOemNo[oemKey] = updatedPart
                    }
                    updated++
                } else {
                    val newPart = raw.copy(
                        id = SyncIdGenerator.nextId(),
                        partName = cleanName,
                        oemPartNumber = cleanOem.ifEmpty { "OEM-MANUAL" },
                        updatedAt = now
                    )
                    toInsert.add(newPart)
                    byNameAndVehicle[nameKey] = newPart
                    if (oemKey.isNotEmpty() && oemKey != "UPLOADED") {
                        byOemNo[oemKey] = newPart
                    }
                    added++
                }
            }

            if (toUpdate.isNotEmpty()) {
                dao.updateOemParts(toUpdate)
                syncedParts.addAll(toUpdate)
            }
            if (toInsert.isNotEmpty()) {
                dao.insertAllOemParts(toInsert)
                syncedParts.addAll(toInsert)
            }
            OemImportSummary(addedCount = added, updatedCount = updated)
        }
        if (syncedParts.isNotEmpty()) syncBridge.onOemPartsUpserted(syncedParts)
        return summary
    }

    // --- Estimates ---
    val allEstimates: Flow<List<Estimate>> = dao.getAllEstimates()
    fun getEstimatesForVehicle(vehicleId: String): Flow<List<Estimate>> = dao.getEstimatesForVehicle(vehicleId)
    fun getEstimateById(id: String): Flow<Estimate?> = dao.getEstimateById(id)
    suspend fun getEstimateByIdImmediate(id: String): Estimate? = dao.getEstimateByIdImmediate(id)
    fun getItemsForEstimate(estimateId: String): Flow<List<EstimateItem>> = dao.getItemsForEstimate(estimateId)
    suspend fun getItemsForEstimateImmediate(estimateId: String): List<EstimateItem> = dao.getItemsForEstimateImmediate(estimateId)
    fun getEstimateItemsForVehicle(vehicleId: String): Flow<List<EstimateItem>> = dao.getEstimateItemsForVehicle(vehicleId)
    suspend fun getExpensesForVehicleImmediate(vehicleId: String): List<Expense> = dao.getExpensesForVehicleImmediate(vehicleId)

    suspend fun saveEstimateWithItems(
        estimate: Estimate,
        items: List<EstimateItem>,
        syncRequirements: Boolean = true,
        vorPartKeys: Set<String> = emptySet(),
        clearedVorPartKeys: Set<String> = emptySet()
    ) {
        val normalizedItems = items.map { item -> item.copy(id = item.id.orSyncId()) }
        var removedPendingIds: List<Long> = emptyList()
        val reqsToUpsert = mutableListOf<VehiclePartRequirement>()

        db.withTransaction {
            dao.insertEstimate(estimate)
            dao.deleteItemsForEstimate(estimate.id)
            if (normalizedItems.isNotEmpty()) {
                dao.insertEstimateItems(normalizedItems)
            }

            if (syncRequirements) {
                val existingForEst = dao.getRequirementsForEstimateImmediate(estimate.estimateNumber)
                val remainingExistingVorKeys = com.example.pdf.PdfGenerator.buildVorPartKeys(
                    existingForEst.filter {
                        !com.example.pdf.PdfGenerator.isItemVor(it.partName, it.oemNumber, clearedVorPartKeys)
                    }
                )
                val effectiveVorKeys = vorPartKeys + remainingExistingVorKeys

                removedPendingIds = existingForEst
                    .filter { it.status == "PENDING" && it.orderedQuantity == 0 && it.receivedQuantity == 0 }
                    .map { it.id }

                // Remove stale untouched PENDING requirements for this estimate so updates never duplicate rows
                dao.deletePendingRequirementsForEstimate(estimate.estimateNumber)
                val existingActive = dao.getRequirementsForEstimateImmediate(estimate.estimateNumber)
                val activeKeys = existingActive.map {
                    "${it.partName.trim().lowercase()}|${it.oemNumber.trim().lowercase()}"
                }.toSet()

                val reqsToUpdate = mutableListOf<VehiclePartRequirement>()
                existingActive.forEach { req ->
                    val shouldBeVor = com.example.pdf.PdfGenerator.isItemVor(req.partName, req.oemNumber, effectiveVorKeys)
                    val wasCleared = com.example.pdf.PdfGenerator.isItemVor(req.partName, req.oemNumber, clearedVorPartKeys)
                    if (shouldBeVor && !req.priority.equals("VOR", ignoreCase = true)) {
                        reqsToUpdate.add(req.copy(priority = "VOR"))
                    } else if (wasCleared && req.priority.equals("VOR", ignoreCase = true)) {
                        reqsToUpdate.add(req.copy(priority = "Normal"))
                    }
                }
                if (reqsToUpdate.isNotEmpty()) {
                    dao.updateRequirements(reqsToUpdate)
                    reqsToUpsert.addAll(reqsToUpdate)
                }

                val newReqs = normalizedItems.mapNotNull { item ->
                    val key = "${item.partName.trim().lowercase()}|${item.oemNumber.trim().lowercase()}"
                    if (key in activeKeys) {
                        null
                    } else {
                        val isVor = com.example.pdf.PdfGenerator.isItemVor(item.partName, item.oemNumber, effectiveVorKeys)
                        VehiclePartRequirement(
                            id = SyncIdGenerator.nextId(),
                            vehicleId = estimate.vehicleId,
                            registrationNumber = estimate.registrationNumber,
                            makeAndModel = estimate.makeAndModel,
                            estimateNumber = estimate.estimateNumber,
                            partName = item.partName,
                            oemNumber = item.oemNumber,
                            requiredQuantity = item.quantity,
                            orderedQuantity = 0,
                            receivedQuantity = 0,
                            installedQuantity = 0,
                            returnedQuantity = 0,
                            purchasePrice = item.purchasePrice,
                            sellingPrice = item.sellingPrice,
                            priority = if (isVor) "VOR" else "Normal",
                            status = "PENDING",
                            requirementDate = estimate.estimateDate.ifEmpty { "Today" }
                        )
                    }
                }
                if (newReqs.isNotEmpty()) {
                    dao.insertRequirements(newReqs)
                    reqsToUpsert.addAll(newReqs)
                }
            }
        }
        syncBridge.onEstimateUpserted(estimate, normalizedItems)
        if (removedPendingIds.isNotEmpty()) syncBridge.onRequirementsDeleted(removedPendingIds)
        if (reqsToUpsert.isNotEmpty()) syncBridge.onRequirementsUpserted(reqsToUpsert)
    }

    suspend fun deleteEstimate(estimate: Estimate) {
        var archived: DeletedEstimateRecord? = null
        db.withTransaction {
            val items = dao.getItemsForEstimateImmediate(estimate.id)
            val rec = buildDeletedEstimateRecord(estimate, items).copy(archiveId = SyncIdGenerator.nextId())
            archived = rec
            dao.insertDeletedEstimate(rec)
            dao.deleteUploadedEntriesByEstimateId(estimate.id)
            dao.deleteUploadedBatchesByEstimateId(estimate.id)
            dao.deleteItemsForEstimate(estimate.id)
            dao.deleteEstimate(estimate)
        }
        archived?.let { syncBridge.onDeletedEstimateUpserted(it) }
        syncBridge.onEstimateDeleted(estimate.id)
    }

    // --- Uploaded PDF / Excel Parts Batches & Entries ---
    val allUploadedBatches: Flow<List<UploadedPartsBatch>> = dao.getAllUploadedBatches()
    val allUploadedEntries: Flow<List<UploadedPartEntry>> = dao.getAllUploadedEntries()
    fun getUploadedBatchesForEstimate(estimateId: String): Flow<List<UploadedPartsBatch>> =
        dao.getUploadedBatchesForEstimate(estimateId)
    fun getUploadedEntriesForEstimate(estimateId: String): Flow<List<UploadedPartEntry>> =
        dao.getUploadedEntriesForEstimate(estimateId)

    suspend fun saveUploadedPartsBatch(
        estimateId: String,
        vehicleId: String,
        fileName: String,
        fileFormat: String,
        parsedEntries: List<UploadedPartEntry>
    ): Pair<UploadedPartsBatch, List<UploadedPartEntry>> {
        val result = db.withTransaction {
            val batch = UploadedPartsBatch(
                id = SyncIdGenerator.nextId(),
                estimateId = estimateId,
                vehicleId = vehicleId,
                fileName = fileName,
                fileFormat = fileFormat,
                itemCount = parsedEntries.size
            )
            val batchId = dao.insertUploadedBatch(batch)
            val entriesToInsert = parsedEntries.map {
                it.copy(id = SyncIdGenerator.nextId(), batchId = batchId, estimateId = estimateId)
            }
            val insertedIds = dao.insertUploadedEntries(entriesToInsert)
            val savedEntries = entriesToInsert.mapIndexed { index, entry ->
                entry.copy(id = insertedIds.getOrElse(index) { entry.id })
            }
            Pair(batch.copy(id = batchId), savedEntries)
        }
        syncBridge.onUploadedBatchUpserted(result.first, result.second)
        return result
    }

    suspend fun deleteUploadedBatch(batchId: Long) {
        db.withTransaction {
            dao.deleteUploadedEntriesByBatchId(batchId)
            dao.deleteUploadedBatchById(batchId)
        }
        syncBridge.onUploadedBatchDeleted(batchId)
    }

    suspend fun deleteUploadedEntry(entryId: Long) {
        var batchDeleted = false
        var deletedBatchId = 0L
        db.withTransaction {
            val entry = dao.getUploadedEntryById(entryId) ?: return@withTransaction
            dao.deleteUploadedEntryById(entryId)
            val remaining = dao.countUploadedEntriesInBatch(entry.batchId)
            if (remaining <= 0) {
                dao.deleteUploadedBatchById(entry.batchId)
                batchDeleted = true
                deletedBatchId = entry.batchId
            } else {
                dao.updateUploadedBatchCount(entry.batchId, remaining)
            }
        }
        syncBridge.onUploadedEntryDeleted(entryId)
        if (batchDeleted && deletedBatchId > 0L) {
            syncBridge.onUploadedBatchDeleted(deletedBatchId)
        }
    }

    // --- Requirements & Parts Control ---
    val allRequirements: Flow<List<VehiclePartRequirement>> = dao.getAllRequirements()
    fun getRequirementsForVehicle(vehicleId: String): Flow<List<VehiclePartRequirement>> = dao.getRequirementsForVehicle(vehicleId)
    suspend fun getRequirementsForVehicleImmediate(vehicleId: String): List<VehiclePartRequirement> = dao.getRequirementsForVehicleImmediate(vehicleId)

    suspend fun insertRequirement(req: VehiclePartRequirement): Long {
        val withId = req.copy(id = req.id.orSyncId())
        val rowId = dao.insertRequirement(withId)
        syncBridge.onRequirementUpserted(withId.copy(id = rowId))
        return rowId
    }
    suspend fun updateRequirement(req: VehiclePartRequirement): PartInstallOutcome? {
        var savedReq: VehiclePartRequirement? = null
        val modifiedInv = mutableListOf<InventoryStockItem>()
        val modifiedOem = mutableListOf<OemPart>()
        val outcome = db.withTransaction {
            val previous = dao.getRequirementById(req.id)
            if (req.status == "INSTALLED" && (previous == null || previous.status != "INSTALLED")) {
                val targetInstalled = maxOf(req.installedQuantity, req.requiredQuantity)
                val delta = (targetInstalled - (previous?.installedQuantity ?: 0)).coerceAtLeast(1)
                val normalized = req.copy(
                    installedQuantity = targetInstalled,
                    receivedQuantity = maxOf(req.receivedQuantity, targetInstalled),
                    status = "INSTALLED"
                )
                dao.updateRequirement(normalized)
                savedReq = normalized
                deductInventoryForInstalledPart(normalized, delta, modifiedInv, modifiedOem)
            } else {
                dao.updateRequirement(req)
                savedReq = req
                null
            }
        }
        savedReq?.let { syncBridge.onRequirementUpserted(it) }
        if (modifiedInv.isNotEmpty()) syncBridge.onInventoryListUpserted(modifiedInv)
        if (modifiedOem.isNotEmpty()) syncBridge.onOemPartsUpserted(modifiedOem)
        return outcome
    }

    data class PartInstallOutcome(
        val partName: String,
        val installedAdded: Int,
        val deductedQty: Int,
        val matchedStockName: String? = null,
        val remainingStockQty: Int? = null,
        val isLowStockAlert: Boolean = false
    )

    data class BulkPartsUpdateOutcome(
        val updatedCount: Int,
        val targetStatus: String,
        val totalDeductedFromStock: Int = 0,
        val lowStockWarnings: List<String> = emptyList()
    )

    private fun isPlaceholderOem(raw: String): Boolean {
        val clean = raw.trim().uppercase()
        return clean.isBlank() || clean in setOf(
            "N/A", "NA", "NONE", "MANUAL", "UPLOADED", "OEM GENUINE",
            "OEM-MANUAL", "STOCK-ITEM", "OEM-RESTORED", "STOCK-RESTORED"
        )
    }

    private suspend fun deductInventoryForInstalledPart(
        req: VehiclePartRequirement,
        installDelta: Int,
        modifiedInvOut: MutableList<InventoryStockItem>? = null,
        modifiedOemOut: MutableList<OemPart>? = null
    ): PartInstallOutcome {
        if (installDelta <= 0) {
            return PartInstallOutcome(req.partName, 0, 0)
        }

        val allInv = dao.getAllPhysicalInventoryImmediate()
        val reqOem = req.oemNumber.trim().uppercase()
        val reqName = req.partName.trim()

        val matchedInv: InventoryStockItem? =
            (if (!isPlaceholderOem(reqOem)) {
                allInv.firstOrNull { it.oemPartNumber.trim().equals(reqOem, ignoreCase = true) }
            } else null)
                ?: allInv
                    .filter { it.partName.trim().equals(reqName, ignoreCase = true) }
                    .sortedByDescending { item ->
                        val makeMatch = item.companyMake.isNotBlank() &&
                            req.makeAndModel.contains(item.companyMake, ignoreCase = true)
                        val modelMatch = item.vehicleModel.isNotBlank() &&
                            req.makeAndModel.contains(item.vehicleModel, ignoreCase = true)
                        (if (makeMatch) 2 else 0) + (if (modelMatch) 2 else 0) + (if (item.stockQuantity > 0) 1 else 0)
                    }
                    .firstOrNull()

        var deducted = 0
        var remainingQty: Int? = null
        var lowAlert = false
        var matchedName: String? = null

        if (matchedInv != null) {
            matchedName = "${matchedInv.companyMake} ${matchedInv.vehicleModel} - ${matchedInv.partName}".trim()
            if (matchedInv.stockQuantity > 0) {
                deducted = installDelta.coerceAtMost(matchedInv.stockQuantity)
                val newQty = (matchedInv.stockQuantity - deducted).coerceAtLeast(0)
                val nowInv = System.currentTimeMillis()
                dao.updateInventoryStockQty(matchedInv.id, newQty, nowInv)
                modifiedInvOut?.add(matchedInv.copy(stockQuantity = newQty, updatedAt = nowInv))
                remainingQty = newQty
                lowAlert = newQty <= matchedInv.minStockAlert
            } else {
                remainingQty = 0
                lowAlert = true
            }
        }

        // Also sync OEM Master stockQuantity if present
        val allOem = dao.getAllOemPartsImmediate()
        val matchedOem = (if (!isPlaceholderOem(reqOem)) {
            allOem.firstOrNull { it.oemPartNumber.trim().equals(reqOem, ignoreCase = true) }
        } else null) ?: allOem.firstOrNull { it.partName.trim().equals(reqName, ignoreCase = true) }
        if (matchedOem != null && matchedOem.stockQuantity > 0) {
            val newOemQty = (matchedOem.stockQuantity - installDelta).coerceAtLeast(0)
            val nowOem = System.currentTimeMillis()
            dao.updateOemPartStock(matchedOem.id, newOemQty, nowOem)
            modifiedOemOut?.add(matchedOem.copy(stockQuantity = newOemQty, updatedAt = nowOem))
        }

        return PartInstallOutcome(
            partName = req.partName,
            installedAdded = installDelta,
            deductedQty = deducted,
            matchedStockName = matchedName,
            remainingStockQty = remainingQty,
            isLowStockAlert = lowAlert
        )
    }

    // --- Status Change (Requirement 16 + Feature #8 Auto-Deduct Stock) ---
    suspend fun markPartInstalled(requirementId: Long, installQuantity: Int): PartInstallOutcome? {
        var savedReq: VehiclePartRequirement? = null
        val modifiedInv = mutableListOf<InventoryStockItem>()
        val modifiedOem = mutableListOf<OemPart>()
        val outcome = db.withTransaction {
            val req = dao.getRequirementById(requirementId) ?: return@withTransaction null
            val maxInstallable = maxOf(req.receivedQuantity, req.requiredQuantity)
            val updatedInstalled = (req.installedQuantity + installQuantity).coerceAtMost(maxInstallable)
            val delta = (updatedInstalled - req.installedQuantity).coerceAtLeast(0)
            val updatedReceived = maxOf(req.receivedQuantity, updatedInstalled)
            val newStatus = if (updatedInstalled >= req.requiredQuantity) "INSTALLED" else "RECEIVED"
            val updatedReq = req.copy(
                receivedQuantity = updatedReceived,
                installedQuantity = updatedInstalled,
                status = newStatus
            )
            dao.updateRequirement(updatedReq)
            savedReq = updatedReq
            deductInventoryForInstalledPart(updatedReq, delta, modifiedInv, modifiedOem)
        }
        savedReq?.let { syncBridge.onRequirementUpserted(it) }
        if (modifiedInv.isNotEmpty()) syncBridge.onInventoryListUpserted(modifiedInv)
        if (modifiedOem.isNotEmpty()) syncBridge.onOemPartsUpserted(modifiedOem)
        return outcome
    }

    suspend fun markPartOrdered(requirementId: Long, orderedQuantity: Int, supplier: String) {
        val req = dao.getRequirementById(requirementId) ?: return
        val updated = req.copy(
            orderedQuantity = orderedQuantity,
            preferredSupplier = supplier.ifEmpty { req.preferredSupplier },
            status = if (req.receivedQuantity >= req.requiredQuantity) "RECEIVED" else "ORDERED"
        )
        dao.updateRequirement(updated)
        syncBridge.onRequirementUpserted(updated)
    }

    suspend fun bulkUpdateRequirementsStatus(
        requirementIds: List<Long>,
        targetStatus: String,
        supplier: String = ""
    ): BulkPartsUpdateOutcome {
        val uniqueIds = requirementIds.distinct()
        if (uniqueIds.isEmpty()) return BulkPartsUpdateOutcome(0, targetStatus)
        val today = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.US).format(java.util.Date())
        val normalizedTarget = targetStatus.uppercase()
        val reqsToUpdate = mutableListOf<VehiclePartRequirement>()
        val logsToInsert = mutableListOf<PartReceivingLog>()
        val modifiedInv = mutableListOf<InventoryStockItem>()
        val modifiedOem = mutableListOf<OemPart>()

        val outcome = db.withTransaction {
            val reqs = uniqueIds.chunked(500).flatMap { dao.getRequirementsByIds(it) }
            if (reqs.isEmpty()) return@withTransaction BulkPartsUpdateOutcome(0, normalizedTarget)

            var totalDeducted = 0
            val lowWarnings = mutableListOf<String>()

            // Preload inventory & OEM stock once when installing so N items never trigger 2N full-table queries
            val invList = if (normalizedTarget == "INSTALLED") dao.getAllPhysicalInventoryImmediate().toMutableList() else mutableListOf()
            val oemList = if (normalizedTarget == "INSTALLED") dao.getAllOemPartsImmediate().toMutableList() else mutableListOf()
            val modifiedInvIds = mutableSetOf<Long>()
            val modifiedOemIds = mutableSetOf<Long>()
            val now = System.currentTimeMillis()

            for (req in reqs) {
                when (normalizedTarget) {
                    "PENDING" -> {
                        reqsToUpdate.add(
                            req.copy(
                                orderedQuantity = 0,
                                receivedQuantity = 0,
                                installedQuantity = 0,
                                status = "PENDING"
                            )
                        )
                    }
                    "ORDERED" -> {
                        val updatedOrd = maxOf(req.orderedQuantity, req.requiredQuantity)
                        reqsToUpdate.add(
                            req.copy(
                                orderedQuantity = updatedOrd,
                                preferredSupplier = supplier.ifBlank { req.preferredSupplier },
                                status = if (req.receivedQuantity >= req.requiredQuantity) "RECEIVED" else "ORDERED"
                            )
                        )
                    }
                    "RECEIVED" -> {
                        val newRecTarget = maxOf(req.receivedQuantity, req.requiredQuantity)
                        val newlyReceived = (newRecTarget - req.receivedQuantity).coerceAtLeast(0)
                        reqsToUpdate.add(
                            req.copy(
                                orderedQuantity = maxOf(req.orderedQuantity, req.requiredQuantity),
                                receivedQuantity = newRecTarget,
                                status = if (req.installedQuantity >= req.requiredQuantity) "INSTALLED" else "RECEIVED"
                            )
                        )
                        if (newlyReceived > 0) {
                            logsToInsert.add(
                                PartReceivingLog(
                                    id = SyncIdGenerator.nextId(),
                                    requirementId = req.id,
                                    vehicleId = req.vehicleId,
                                    registrationNumber = req.registrationNumber,
                                    partName = req.partName,
                                    oemNumber = req.oemNumber,
                                    supplier = supplier.ifBlank { req.preferredSupplier.ifBlank { "Workshop Store" } },
                                    actualReceivedDate = today,
                                    receivedQuantity = newlyReceived,
                                    purchasePrice = req.purchasePrice,
                                    partCondition = "Good",
                                    remarks = "Bulk status update"
                                )
                            )
                        }
                    }
                    "INSTALLED" -> {
                        val targetInstalled = maxOf(req.installedQuantity, req.requiredQuantity)
                        val installDelta = (targetInstalled - req.installedQuantity).coerceAtLeast(0)
                        val updatedReq = req.copy(
                            orderedQuantity = maxOf(req.orderedQuantity, req.requiredQuantity),
                            receivedQuantity = maxOf(req.receivedQuantity, targetInstalled),
                            installedQuantity = targetInstalled,
                            status = "INSTALLED"
                        )
                        reqsToUpdate.add(updatedReq)

                        if (installDelta > 0) {
                            val reqOem = updatedReq.oemNumber.trim().uppercase()
                            val reqName = updatedReq.partName.trim()
                            val invIdx = (if (!isPlaceholderOem(reqOem)) {
                                invList.indexOfFirst { it.oemPartNumber.trim().equals(reqOem, ignoreCase = true) }
                            } else -1).let { idx ->
                                if (idx >= 0) idx else invList
                                    .withIndex()
                                    .filter { it.value.partName.trim().equals(reqName, ignoreCase = true) }
                                    .sortedByDescending { (_, item) ->
                                        val makeMatch = item.companyMake.isNotBlank() && updatedReq.makeAndModel.contains(item.companyMake, ignoreCase = true)
                                        val modelMatch = item.vehicleModel.isNotBlank() && updatedReq.makeAndModel.contains(item.vehicleModel, ignoreCase = true)
                                        (if (makeMatch) 2 else 0) + (if (modelMatch) 2 else 0) + (if (item.stockQuantity > 0) 1 else 0)
                                    }
                                    .firstOrNull()?.index ?: -1
                            }

                            if (invIdx >= 0) {
                                val matchedInv = invList[invIdx]
                                val matchedName = "${matchedInv.companyMake} ${matchedInv.vehicleModel} - ${matchedInv.partName}".trim()
                                if (matchedInv.stockQuantity > 0) {
                                    val deducted = installDelta.coerceAtMost(matchedInv.stockQuantity)
                                    val newQty = (matchedInv.stockQuantity - deducted).coerceAtLeast(0)
                                    invList[invIdx] = matchedInv.copy(stockQuantity = newQty, updatedAt = now)
                                    modifiedInvIds.add(matchedInv.id)
                                    totalDeducted += deducted
                                    if (newQty <= matchedInv.minStockAlert) {
                                        lowWarnings.add("$matchedName (Qty: $newQty)")
                                    }
                                } else {
                                    lowWarnings.add("$matchedName (Qty: 0)")
                                }
                            }

                            val oemIdx = (if (!isPlaceholderOem(reqOem)) {
                                oemList.indexOfFirst { it.oemPartNumber.trim().equals(reqOem, ignoreCase = true) }
                            } else -1).let { idx ->
                                if (idx >= 0) idx else oemList.indexOfFirst { it.partName.trim().equals(reqName, ignoreCase = true) }
                            }
                            if (oemIdx >= 0 && oemList[oemIdx].stockQuantity > 0) {
                                val matchedOem = oemList[oemIdx]
                                oemList[oemIdx] = matchedOem.copy(
                                    stockQuantity = (matchedOem.stockQuantity - installDelta).coerceAtLeast(0),
                                    updatedAt = now
                                )
                                modifiedOemIds.add(matchedOem.id)
                            }
                        }
                    }
                }
            }

            if (reqsToUpdate.isNotEmpty()) dao.updateRequirements(reqsToUpdate)
            if (logsToInsert.isNotEmpty()) dao.insertAllReceivingLogs(logsToInsert)
            if (modifiedInvIds.isNotEmpty()) {
                val modInvList = invList.filter { it.id in modifiedInvIds }
                dao.updateInventoryItems(modInvList)
                modifiedInv.addAll(modInvList)
            }
            if (modifiedOemIds.isNotEmpty()) {
                val modOemList = oemList.filter { it.id in modifiedOemIds }
                dao.updateOemParts(modOemList)
                modifiedOem.addAll(modOemList)
            }

            BulkPartsUpdateOutcome(
                updatedCount = reqsToUpdate.size,
                targetStatus = normalizedTarget,
                totalDeductedFromStock = totalDeducted,
                lowStockWarnings = lowWarnings.distinct()
            )
        }
        if (reqsToUpdate.isNotEmpty()) syncBridge.onRequirementsUpserted(reqsToUpdate)
        if (logsToInsert.isNotEmpty()) syncBridge.onReceivingLogsUpserted(logsToInsert)
        if (modifiedInv.isNotEmpty()) syncBridge.onInventoryListUpserted(modifiedInv)
        if (modifiedOem.isNotEmpty()) syncBridge.onOemPartsUpserted(modifiedOem)
        return outcome
    }

    suspend fun adjustPartStageQuantity(
        requirementId: Long,
        stageField: String,
        delta: Int
    ): PartInstallOutcome? {
        if (delta == 0) return null
        val today = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.US).format(java.util.Date())
        var savedReq: VehiclePartRequirement? = null
        var savedLog: PartReceivingLog? = null
        val modifiedInv = mutableListOf<InventoryStockItem>()
        val modifiedOem = mutableListOf<OemPart>()
        val outcome = db.withTransaction {
            val req = dao.getRequirementById(requirementId) ?: return@withTransaction null
            val updated = computeAdjustedRequirement(req, stageField, delta)
            if (updated == req) {
                return@withTransaction PartInstallOutcome(req.partName, 0, 0)
            }
            dao.updateRequirement(updated)
            savedReq = updated

            val receivedAdded = (updated.receivedQuantity - req.receivedQuantity).coerceAtLeast(0)
            if (receivedAdded > 0) {
                val log = PartReceivingLog(
                    id = SyncIdGenerator.nextId(),
                    requirementId = req.id,
                    vehicleId = req.vehicleId,
                    registrationNumber = req.registrationNumber,
                    partName = req.partName,
                    oemNumber = req.oemNumber,
                    supplier = req.preferredSupplier.ifBlank { "Workshop Store" },
                    actualReceivedDate = today,
                    receivedQuantity = receivedAdded,
                    purchasePrice = req.purchasePrice,
                    partCondition = "Good",
                    remarks = "Quick qty stepper"
                )
                val rowId = dao.insertReceivingLog(log)
                savedLog = log.copy(id = rowId)
            }

            val installDelta = (updated.installedQuantity - req.installedQuantity).coerceAtLeast(0)
            if (installDelta > 0) {
                deductInventoryForInstalledPart(updated, installDelta, modifiedInv, modifiedOem)
            } else {
                PartInstallOutcome(req.partName, 0, 0)
            }
        }
        savedReq?.let { syncBridge.onRequirementUpserted(it) }
        savedLog?.let { syncBridge.onReceivingLogUpserted(it) }
        if (modifiedInv.isNotEmpty()) syncBridge.onInventoryListUpserted(modifiedInv)
        if (modifiedOem.isNotEmpty()) syncBridge.onOemPartsUpserted(modifiedOem)
        return outcome
    }

    suspend fun updateRequirementsSupplier(requirementIds: List<Long>, supplier: String) {
        val uniqueIds = requirementIds.distinct()
        if (uniqueIds.isEmpty()) return
        val clean = supplier.trim()
        val updatedReqs = db.withTransaction {
            uniqueIds.chunked(500).forEach { chunk ->
                dao.updateRequirementsSupplierBatch(chunk, clean)
            }
            uniqueIds.chunked(500).flatMap { dao.getRequirementsByIds(it) }
        }
        if (updatedReqs.isNotEmpty()) syncBridge.onRequirementsUpserted(updatedReqs)
    }

    suspend fun deleteRequirement(req: VehiclePartRequirement) {
        val archived = DeletedPartRecord(
            archiveId = SyncIdGenerator.nextId(),
            sourceType = "REQUIREMENT",
            vehicleId = req.vehicleId,
            registrationNumber = req.registrationNumber,
            vehicleModel = req.makeAndModel,
            estimateNumber = req.estimateNumber,
            partName = req.partName,
            oemPartNumber = req.oemNumber,
            quantity = req.requiredQuantity,
            purchasePrice = req.purchasePrice,
            sellingPrice = req.sellingPrice,
            supplier = req.preferredSupplier,
            notes = req.notes,
            deletedAt = System.currentTimeMillis()
        )
        db.withTransaction {
            dao.insertDeletedPart(archived)
            dao.deleteRequirement(req)
        }
        syncBridge.onDeletedPartUpserted(archived)
        syncBridge.onRequirementDeleted(req.id)
    }

    suspend fun bulkDeleteRequirements(requirementIds: List<Long>): Int {
        val uniqueIds = requirementIds.distinct()
        if (uniqueIds.isEmpty()) return 0
        var archivedParts: List<DeletedPartRecord> = emptyList()
        var deletedIds: List<Long> = emptyList()
        val count = db.withTransaction {
            val existing = uniqueIds.chunked(500).flatMap { dao.getRequirementsByIds(it) }
            if (existing.isEmpty()) return@withTransaction 0
            val now = System.currentTimeMillis()
            archivedParts = existing.map { req ->
                DeletedPartRecord(
                    archiveId = SyncIdGenerator.nextId(),
                    sourceType = "REQUIREMENT",
                    vehicleId = req.vehicleId,
                    registrationNumber = req.registrationNumber,
                    vehicleModel = req.makeAndModel,
                    estimateNumber = req.estimateNumber,
                    partName = req.partName,
                    oemPartNumber = req.oemNumber,
                    quantity = req.requiredQuantity,
                    purchasePrice = req.purchasePrice,
                    sellingPrice = req.sellingPrice,
                    supplier = req.preferredSupplier,
                    notes = req.notes,
                    deletedAt = now
                )
            }
            dao.insertAllDeletedParts(archivedParts)
            deletedIds = existing.map { it.id }
            deletedIds.chunked(500).forEach { chunk ->
                dao.deleteRequirementsByIds(chunk)
            }
            existing.size
        }
        if (archivedParts.isNotEmpty()) syncBridge.onDeletedPartsUpserted(archivedParts)
        if (deletedIds.isNotEmpty()) syncBridge.onRequirementsDeleted(deletedIds)
        return count
    }

    suspend fun getVehicleReportSummary(vehicleId: String): Triple<Int, Double, Int> {
        val estCount = dao.getEstimatesCountForVehicle(vehicleId)
        val totalExp = dao.getTotalExpensesForVehicle(vehicleId)
        val pendingCount = dao.getPendingPartsCountForVehicle(vehicleId)
        return Triple(estCount, totalExp, pendingCount)
    }

    // --- Advanced Parts Receiving (Requirement 15) ---
    suspend fun receivePart(
        requirementId: Long,
        vehicleId: String,
        registrationNumber: String,
        partName: String,
        oemNumber: String,
        supplier: String,
        invoiceNumber: String,
        invoiceDate: String,
        actualReceivedDate: String,
        newReceivingQuantity: Int,
        purchasePrice: Double,
        partCondition: String,
        receivedBy: String,
        remarks: String,
        photoUri: String = ""
    ) {
        var savedReq: VehiclePartRequirement? = null
        var savedLog: PartReceivingLog? = null
        db.withTransaction {
            val req = dao.getRequirementById(requirementId)
            if (req != null) {
                val updatedReceivedQty = req.receivedQuantity + newReceivingQuantity
                val newStatus = when {
                    req.installedQuantity >= req.requiredQuantity -> "INSTALLED"
                    updatedReceivedQty >= req.requiredQuantity -> "RECEIVED"
                    req.orderedQuantity > 0 -> "ORDERED"
                    else -> "PENDING"
                }
                val updated = req.copy(
                    receivedQuantity = updatedReceivedQty,
                    status = newStatus
                )
                dao.updateRequirement(updated)
                savedReq = updated
            }

            val log = PartReceivingLog(
                id = SyncIdGenerator.nextId(),
                requirementId = requirementId,
                vehicleId = vehicleId,
                registrationNumber = registrationNumber,
                partName = partName,
                oemNumber = oemNumber,
                supplier = supplier,
                invoiceNumber = invoiceNumber,
                invoiceDate = invoiceDate,
                actualReceivedDate = actualReceivedDate,
                receivedQuantity = newReceivingQuantity,
                purchasePrice = purchasePrice,
                partCondition = partCondition,
                receivedBy = receivedBy,
                remarks = remarks,
                photoUri = photoUri
            )
            val rowId = dao.insertReceivingLog(log)
            savedLog = log.copy(id = rowId)
        }
        savedReq?.let { syncBridge.onRequirementUpserted(it) }
        savedLog?.let { syncBridge.onReceivingLogUpserted(it) }
    }

    suspend fun receiveRequirementsBatch(
        requirementIds: List<Long>,
        invoiceNumber: String = "",
        supplierOverride: String = "",
        remarks: String = "Barcode Scan Receive"
    ): Int {
        val uniqueIds = requirementIds.distinct()
        if (uniqueIds.isEmpty()) return 0
        val today = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.US).format(java.util.Date())
        val reqsToUpdate = mutableListOf<VehiclePartRequirement>()
        val logsToInsert = mutableListOf<PartReceivingLog>()

        val count = db.withTransaction {
            val reqs = uniqueIds.chunked(500).flatMap { dao.getRequirementsByIds(it) }
            reqs.forEach { req ->
                val pendingQty = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(0)
                if (pendingQty > 0 || req.status == "PENDING" || req.status == "ORDERED") {
                    val addQty = pendingQty.coerceAtLeast(1)
                    val updatedRec = maxOf(req.receivedQuantity + addQty, req.requiredQuantity)
                    val newStatus = if (req.installedQuantity >= req.requiredQuantity) "INSTALLED" else "RECEIVED"
                    val effectiveSupplier = supplierOverride.trim().ifBlank { req.preferredSupplier.ifBlank { "Workshop Store" } }
                    reqsToUpdate.add(
                        req.copy(
                            orderedQuantity = maxOf(req.orderedQuantity, req.requiredQuantity),
                            receivedQuantity = updatedRec,
                            preferredSupplier = effectiveSupplier,
                            status = newStatus
                        )
                    )
                    logsToInsert.add(
                        PartReceivingLog(
                            id = SyncIdGenerator.nextId(),
                            requirementId = req.id,
                            vehicleId = req.vehicleId,
                            registrationNumber = req.registrationNumber,
                            partName = req.partName,
                            oemNumber = req.oemNumber,
                            supplier = effectiveSupplier,
                            invoiceNumber = invoiceNumber.trim(),
                            invoiceDate = today,
                            actualReceivedDate = today,
                            receivedQuantity = addQty,
                            purchasePrice = req.purchasePrice,
                            partCondition = "Good",
                            receivedBy = "AK Motors Staff",
                            remarks = remarks
                        )
                    )
                }
            }

            if (reqsToUpdate.isNotEmpty()) dao.updateRequirements(reqsToUpdate)
            if (logsToInsert.isNotEmpty()) dao.insertAllReceivingLogs(logsToInsert)
            reqsToUpdate.size
        }
        if (reqsToUpdate.isNotEmpty()) syncBridge.onRequirementsUpserted(reqsToUpdate)
        if (logsToInsert.isNotEmpty()) syncBridge.onReceivingLogsUpserted(logsToInsert)
        return count
    }

    suspend fun recordPartReturn(partReturn: PartReturn) {
        val withId = partReturn.copy(id = partReturn.id.orSyncId())
        var savedRet: PartReturn? = null
        var savedReq: VehiclePartRequirement? = null
        db.withTransaction {
            val rowId = dao.insertPartReturn(withId)
            savedRet = withId.copy(id = rowId)
            val req = dao.getRequirementById(partReturn.requirementId)
            if (req != null) {
                val updatedReturned = req.returnedQuantity + partReturn.returnQuantity
                val updatedReceived = (req.receivedQuantity - partReturn.returnQuantity).coerceAtLeast(0)
                val updated = req.copy(
                    returnedQuantity = updatedReturned,
                    receivedQuantity = updatedReceived,
                    status = if (updatedReceived <= 0) "PENDING" else "RECEIVED"
                )
                dao.updateRequirement(updated)
                savedReq = updated
            }
        }
        savedRet?.let { syncBridge.onPartReturnUpserted(it) }
        savedReq?.let { syncBridge.onRequirementUpserted(it) }
    }

    // --- Receiving Logs ---
    val allReceivingLogs: Flow<List<PartReceivingLog>> = dao.getAllReceivingLogs()
    fun getReceivingLogsForVehicle(vehicleId: String): Flow<List<PartReceivingLog>> = dao.getReceivingLogsForVehicle(vehicleId)

    // --- Suppliers ---
    val allSuppliers: Flow<List<Supplier>> = dao.getAllSuppliers()
    suspend fun insertSupplier(supplier: Supplier): Long {
        val withId = supplier.copy(id = supplier.id.orSyncId())
        val rowId = dao.insertSupplier(withId)
        syncBridge.onSupplierUpserted(withId.copy(id = rowId))
        return rowId
    }
    suspend fun updateSupplier(supplier: Supplier) {
        dao.updateSupplier(supplier)
        syncBridge.onSupplierUpserted(supplier)
    }
    suspend fun deleteSupplier(supplier: Supplier) {
        dao.deleteSupplier(supplier)
        syncBridge.onSupplierDeleted(supplier.id)
    }

    // --- Purchase Orders ---
    val allPurchaseOrders: Flow<List<PurchaseOrder>> = dao.getAllPurchaseOrders()
    fun getItemsForPo(poId: String): Flow<List<PurchaseOrderItem>> = dao.getItemsForPo(poId)
    suspend fun getItemsForPoImmediate(poId: String): List<PurchaseOrderItem> = dao.getItemsForPoImmediate(poId)

    suspend fun createPurchaseOrder(po: PurchaseOrder, items: List<PurchaseOrderItem>) {
        val normalizedItems = items.map { it.copy(id = it.id.orSyncId()) }
        db.withTransaction {
            dao.insertPurchaseOrder(po)
            if (normalizedItems.isNotEmpty()) {
                dao.insertPoItems(normalizedItems)
            }
        }
        syncBridge.onPurchaseOrderUpserted(po, normalizedItems)
    }

    suspend fun createSplitPurchaseOrders(
        groups: List<com.example.util.SplitPoSupplierGroup>,
        expectedDeliveryDate: String = "",
        customNotes: String = "",
        markRequirementsOrdered: Boolean = true
    ): com.example.util.CreatedSplitPoSummary {
        if (groups.isEmpty()) {
            return com.example.util.CreatedSplitPoSummary(emptyList(), 0)
        }
        val orderDate = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.US).format(java.util.Date())
        var syncedBatches: List<Pair<PurchaseOrder, List<PurchaseOrderItem>>> = emptyList()
        var syncedUpdatedReqs: List<VehiclePartRequirement> = emptyList()

        val summary = db.withTransaction {
            val existingPos = dao.getAllPurchaseOrdersImmediate()
            val (rawBatches, reqSupplierMap) = com.example.util.SplitPurchaseOrderHelper.materializeSplitPurchaseOrders(
                selectedGroups = groups,
                existingPos = existingPos,
                orderDate = orderDate,
                expectedDeliveryDate = expectedDeliveryDate,
                customNotes = customNotes
            )
            if (rawBatches.isEmpty()) {
                return@withTransaction com.example.util.CreatedSplitPoSummary(emptyList(), 0)
            }
            val batches = rawBatches.map { (po, items) ->
                po to items.map { it.copy(id = it.id.orSyncId()) }
            }
            syncedBatches = batches
            val pos = batches.map { it.first }
            val items = batches.flatMap { it.second }
            dao.insertPurchaseOrders(pos)
            if (items.isNotEmpty()) {
                items.chunked(500).forEach { chunk -> dao.insertPoItems(chunk) }
            }

            var updatedReqCount = 0
            if (markRequirementsOrdered) {
                val allIds = groups.flatMap { grp -> grp.lines.map { it.requirementId } }.distinct()
                if (allIds.isNotEmpty()) {
                    val reqs = allIds.chunked(500).flatMap { dao.getRequirementsByIds(it) }
                    val updatedReqs = reqs.map { req ->
                        val assignedSupplier = reqSupplierMap[req.id].orEmpty()
                        val updatedOrderedQty = maxOf(req.orderedQuantity, req.requiredQuantity)
                        val newStatus = if (req.receivedQuantity >= req.requiredQuantity) "RECEIVED" else "ORDERED"
                        req.copy(
                            orderedQuantity = updatedOrderedQty,
                            preferredSupplier = assignedSupplier.ifBlank { req.preferredSupplier },
                            status = newStatus
                        )
                    }
                    if (updatedReqs.isNotEmpty()) {
                        updatedReqs.chunked(500).forEach { chunk -> dao.updateRequirements(chunk) }
                        syncedUpdatedReqs = updatedReqs
                        updatedReqCount = updatedReqs.size
                    }
                }
            }
            com.example.util.CreatedSplitPoSummary(
                createdPos = pos,
                updatedRequirementsCount = updatedReqCount
            )
        }
        syncedBatches.forEach { (po, items) -> syncBridge.onPurchaseOrderUpserted(po, items) }
        if (syncedUpdatedReqs.isNotEmpty()) syncBridge.onRequirementsUpserted(syncedUpdatedReqs)
        return summary
    }

    suspend fun updatePurchaseOrder(po: PurchaseOrder) {
        dao.updatePurchaseOrder(po)
        val items = dao.getItemsForPoImmediate(po.id)
        syncBridge.onPurchaseOrderUpserted(po, items)
    }

    suspend fun deletePurchaseOrder(po: PurchaseOrder) {
        db.withTransaction {
            dao.deletePoItemsByPoId(po.id)
            dao.deletePurchaseOrder(po)
        }
        syncBridge.onPurchaseOrderDeleted(po.id)
    }

    // --- Expenses ---
    val allExpenses: Flow<List<Expense>> = dao.getAllExpenses()
    fun getExpensesForVehicle(vehicleId: String): Flow<List<Expense>> = dao.getExpensesForVehicle(vehicleId)
    suspend fun insertExpense(expense: Expense): Long {
        val withId = expense.copy(id = expense.id.orSyncId())
        val rowId = dao.insertExpense(withId)
        syncBridge.onExpenseUpserted(withId.copy(id = rowId))
        return rowId
    }
    suspend fun updateExpense(expense: Expense) {
        dao.updateExpense(expense)
        syncBridge.onExpenseUpserted(expense)
    }
    suspend fun deleteExpense(expense: Expense) {
        dao.deleteExpense(expense)
        syncBridge.onExpenseDeleted(expense.id)
    }

    // --- Customer Payments ---
    val allCustomerPayments: Flow<List<CustomerPayment>> = dao.getAllCustomerPayments()
    fun getPaymentsForVehicle(vehicleId: String): Flow<List<CustomerPayment>> = dao.getPaymentsForVehicle(vehicleId)
    suspend fun insertCustomerPayment(payment: CustomerPayment): Long {
        val withId = payment.copy(id = payment.id.orSyncId())
        val rowId = dao.insertCustomerPayment(withId)
        syncBridge.onPaymentUpserted(withId.copy(id = rowId))
        return rowId
    }
    suspend fun deleteCustomerPayment(payment: CustomerPayment) {
        dao.deleteCustomerPayment(payment)
        syncBridge.onPaymentDeleted(payment.id)
    }

    // --- Part Returns ---
    val allPartReturns: Flow<List<PartReturn>> = dao.getAllPartReturns()

    // --- Central Physical Inventory (In-Store Company-Wise Stock) ---
    data class StockImportSummary(val addedCount: Int, val updatedCount: Int)

    val allPhysicalInventory: Flow<List<InventoryStockItem>> = dao.getAllPhysicalInventory()
    suspend fun insertInventoryItem(item: InventoryStockItem): Long {
        val withId = item.copy(id = item.id.orSyncId())
        val rowId = dao.insertInventoryItem(withId)
        syncBridge.onInventoryUpserted(withId.copy(id = rowId))
        return rowId
    }
    suspend fun updateInventoryItem(item: InventoryStockItem) {
        dao.updateInventoryItem(item)
        syncBridge.onInventoryUpserted(item)
    }
    suspend fun updateInventoryStockQty(itemId: Long, newQty: Int) {
        dao.updateInventoryStockQty(itemId, newQty.coerceAtLeast(0), System.currentTimeMillis())
        dao.getInventoryItemById(itemId)?.let { syncBridge.onInventoryUpserted(it) }
    }

    suspend fun deleteInventoryItem(item: InventoryStockItem) {
        val archived = DeletedPartRecord(
            archiveId = SyncIdGenerator.nextId(),
            sourceType = "INVENTORY",
            companyMake = item.companyMake,
            vehicleModel = item.vehicleModel,
            partName = item.partName,
            oemPartNumber = item.oemPartNumber,
            quantity = item.stockQuantity,
            purchasePrice = item.price,
            sellingPrice = item.price,
            location = item.location,
            photoUri = item.photoUri,
            notes = item.notes,
            deletedAt = System.currentTimeMillis()
        )
        db.withTransaction {
            dao.insertDeletedPart(archived)
            dao.deleteInventoryItem(item)
        }
        syncBridge.onDeletedPartUpserted(archived)
        syncBridge.onInventoryDeleted(item.id)
    }

    suspend fun upsertInventoryStockBulk(incoming: List<InventoryStockItem>): StockImportSummary {
        if (incoming.isEmpty()) return StockImportSummary(0, 0)
        val syncedItems = mutableListOf<InventoryStockItem>()
        val summary = db.withTransaction {
            val existing = dao.getAllPhysicalInventoryImmediate()
            val byOem = mutableMapOf<String, InventoryStockItem>()
            val byKey = mutableMapOf<String, InventoryStockItem>()
            existing.forEach { item ->
                val oemKey = item.oemPartNumber.trim().uppercase()
                if (oemKey.isNotEmpty() && oemKey != "UPLOADED" && oemKey != "MANUAL" && oemKey != "OEM-MANUAL") {
                    byOem[oemKey] = item
                }
                val k = "${item.companyMake.trim().lowercase()}|${item.vehicleModel.trim().lowercase()}|${item.partName.trim().lowercase()}"
                byKey[k] = item
            }

            var added = 0
            var updated = 0
            val toInsert = mutableListOf<InventoryStockItem>()
            val toUpdate = mutableListOf<InventoryStockItem>()
            val now = System.currentTimeMillis()

            for (raw in incoming) {
                val cleanName = raw.partName.trim()
                if (cleanName.isBlank()) continue
                val cleanOem = raw.oemPartNumber.trim()
                val oemKey = cleanOem.uppercase()
                val nameKey = "${raw.companyMake.trim().lowercase()}|${raw.vehicleModel.trim().lowercase()}|${cleanName.lowercase()}"

                val match = (if (oemKey.isNotEmpty() && oemKey != "UPLOADED" && oemKey != "MANUAL") {
                    byOem[oemKey]
                } else null) ?: byKey[nameKey]

                if (match != null) {
                    val updatedItem = match.copy(
                        companyMake = raw.companyMake.ifBlank { match.companyMake },
                        vehicleModel = raw.vehicleModel.ifBlank { match.vehicleModel },
                        partName = cleanName,
                        oemPartNumber = if (oemKey.isNotEmpty() && oemKey != "UPLOADED") cleanOem else match.oemPartNumber,
                        price = if (raw.price > 0) raw.price else match.price,
                        stockQuantity = if (raw.stockQuantity >= 0) raw.stockQuantity else match.stockQuantity,
                        location = raw.location.ifBlank { match.location },
                        photoUri = raw.photoUri.ifBlank { match.photoUri },
                        notes = raw.notes.ifBlank { match.notes },
                        updatedAt = now
                    )
                    toUpdate.add(updatedItem)
                    byKey[nameKey] = updatedItem
                    if (oemKey.isNotEmpty() && oemKey != "UPLOADED") byOem[oemKey] = updatedItem
                    updated++
                } else {
                    val newItem = raw.copy(
                        id = SyncIdGenerator.nextId(),
                        partName = cleanName,
                        oemPartNumber = cleanOem.ifEmpty { "STOCK-ITEM" },
                        updatedAt = now
                    )
                    toInsert.add(newItem)
                    byKey[nameKey] = newItem
                    if (oemKey.isNotEmpty() && oemKey != "UPLOADED") byOem[oemKey] = newItem
                    added++
                }
            }

            if (toUpdate.isNotEmpty()) {
                dao.updateInventoryItems(toUpdate)
                syncedItems.addAll(toUpdate)
            }
            if (toInsert.isNotEmpty()) {
                dao.insertAllInventoryItems(toInsert)
                syncedItems.addAll(toInsert)
            }
            StockImportSummary(addedCount = added, updatedCount = updated)
        }
        if (syncedItems.isNotEmpty()) syncBridge.onInventoryListUpserted(syncedItems)
        return summary
    }

    // --- Recently Deleted Vehicles, Parts & Estimates ---
    val allDeletedVehicles: Flow<List<DeletedVehicleRecord>> = dao.getAllDeletedVehicles()
    val allDeletedParts: Flow<List<DeletedPartRecord>> = dao.getAllDeletedParts()
    val allDeletedEstimates: Flow<List<DeletedEstimateRecord>> = dao.getAllDeletedEstimates()

    suspend fun restoreDeletedVehicle(record: DeletedVehicleRecord) {
        val restored = Vehicle(
            id = record.vehicleId,
            registrationNumber = record.registrationNumber,
            make = record.make,
            model = record.model,
            variant = record.variant,
            manufacturingYear = record.manufacturingYear,
            registrationYear = record.registrationYear,
            fuelType = record.fuelType,
            transmission = record.transmission,
            ownership = record.ownership,
            engineNumber = record.engineNumber,
            chassisNumber = record.chassisNumber,
            rcAvailable = record.rcAvailable,
            purchaseDate = record.purchaseDate,
            purchaseAmount = record.purchaseAmount,
            sellerName = record.sellerName,
            sellerMobile = record.sellerMobile,
            vehicleLocation = record.vehicleLocation,
            vehicleCondition = record.vehicleCondition,
            arrivalDate = record.arrivalDate,
            expectedDeliveryDate = record.expectedDeliveryDate,
            repairStatus = record.repairStatus,
            notes = record.notes,
            mainPhotoUri = record.mainPhotoUri,
            isArchived = false,
            updatedAt = System.currentTimeMillis()
        )
        db.withTransaction {
            dao.insertVehicle(restored)
            dao.deleteDeletedVehicleRecord(record)
        }
        syncBridge.onVehicleUpserted(restored)
        syncBridge.onDeletedVehicleRemoved(record.archiveId)
    }

    suspend fun permanentlyDeleteVehicleRecord(record: DeletedVehicleRecord) {
        dao.deleteDeletedVehicleRecord(record)
        syncBridge.onDeletedVehicleRemoved(record.archiveId)
    }

    suspend fun restoreDeletedPart(record: DeletedPartRecord) {
        var restoredOem: OemPart? = null
        var restoredInv: InventoryStockItem? = null
        var restoredUsed: UsedCarPart? = null
        var restoredReq: VehiclePartRequirement? = null
        db.withTransaction {
            when (record.sourceType.uppercase()) {
                "OEM" -> {
                    val p = OemPart(
                        id = SyncIdGenerator.nextId(),
                        vehicleMake = record.companyMake.ifBlank { "Universal" },
                        vehicleModel = record.vehicleModel.ifBlank { "All Models" },
                        partName = record.partName,
                        oemPartNumber = record.oemPartNumber.ifBlank { "OEM-RESTORED" },
                        category = record.category.ifBlank { "Other" },
                        defaultPurchasePrice = record.purchasePrice,
                        defaultSellingPrice = record.sellingPrice,
                        preferredSupplier = record.supplier,
                        remarks = record.notes,
                        imageUri = record.photoUri,
                        stockQuantity = record.quantity,
                        rackLocation = record.location,
                        updatedAt = System.currentTimeMillis()
                    )
                    val rowId = dao.insertOemPart(p)
                    restoredOem = p.copy(id = rowId)
                }
                "INVENTORY" -> {
                    val inv = InventoryStockItem(
                        id = SyncIdGenerator.nextId(),
                        companyMake = record.companyMake.ifBlank { "Universal" },
                        vehicleModel = record.vehicleModel.ifBlank { "General" },
                        partName = record.partName,
                        oemPartNumber = record.oemPartNumber.ifBlank { "STOCK-RESTORED" },
                        price = if (record.sellingPrice > 0) record.sellingPrice else record.purchasePrice,
                        stockQuantity = record.quantity.coerceAtLeast(0),
                        location = record.location,
                        photoUri = record.photoUri,
                        notes = record.notes,
                        updatedAt = System.currentTimeMillis()
                    )
                    val rowId = dao.insertInventoryItem(inv)
                    restoredInv = inv.copy(id = rowId)
                }
                "USED_PART" -> {
                    val used = UsedCarPart(
                        id = SyncIdGenerator.nextId(),
                        vehicleId = record.vehicleId,
                        registrationNumber = record.registrationNumber,
                        makeAndModel = record.vehicleModel,
                        partName = record.partName,
                        partCode = record.oemPartNumber,
                        status = "PENDING",
                        conditionGrade = record.category.ifBlank { "Good Working" },
                        photoUri = record.photoUri,
                        vendorName = record.supplier,
                        agreedPrice = record.purchasePrice,
                        estimatedNewPrice = record.sellingPrice,
                        notes = record.notes,
                        updatedAt = System.currentTimeMillis()
                    )
                    val rowId = dao.insertUsedCarPart(used)
                    restoredUsed = used.copy(id = rowId)
                }
                else -> {
                    val req = VehiclePartRequirement(
                        id = SyncIdGenerator.nextId(),
                        vehicleId = record.vehicleId,
                        registrationNumber = record.registrationNumber.ifBlank { "MH27" },
                        makeAndModel = record.vehicleModel.ifBlank { "${record.companyMake} Vehicle".trim() },
                        estimateNumber = record.estimateNumber,
                        partName = record.partName,
                        oemNumber = record.oemPartNumber,
                        requiredQuantity = record.quantity.coerceAtLeast(1),
                        purchasePrice = record.purchasePrice,
                        sellingPrice = record.sellingPrice,
                        preferredSupplier = record.supplier,
                        status = "PENDING",
                        notes = record.notes
                    )
                    val rowId = dao.insertRequirement(req)
                    restoredReq = req.copy(id = rowId)
                }
            }
            dao.deleteDeletedPartRecord(record)
        }
        restoredOem?.let { syncBridge.onOemPartUpserted(it) }
        restoredInv?.let { syncBridge.onInventoryUpserted(it) }
        restoredUsed?.let { syncBridge.onUsedPartUpserted(it) }
        restoredReq?.let { syncBridge.onRequirementUpserted(it) }
        syncBridge.onDeletedPartRemoved(record.archiveId)
    }

    suspend fun permanentlyDeletePartRecord(record: DeletedPartRecord) {
        dao.deleteDeletedPartRecord(record)
        syncBridge.onDeletedPartRemoved(record.archiveId)
    }

    suspend fun restoreDeletedEstimate(record: DeletedEstimateRecord) {
        var restoredEstimate: Estimate? = null
        var restoredItems: List<EstimateItem> = emptyList()
        db.withTransaction {
            val existingById = dao.getEstimateByIdImmediate(record.estimateId)
            val restoredId = if (existingById == null && record.estimateId.isNotBlank()) {
                record.estimateId
            } else {
                "EST-RES-${System.currentTimeMillis()}"
            }
            val estimate = Estimate(
                id = restoredId,
                estimateNumber = record.estimateNumber,
                vehicleId = record.vehicleId,
                registrationNumber = record.registrationNumber,
                makeAndModel = record.makeAndModel,
                variant = record.variant,
                customerName = record.customerName,
                customerMobile = record.customerMobile,
                estimateDate = record.estimateDate,
                estimateStatus = record.estimateStatus,
                labourCharges = record.labourCharges,
                dentingCharges = record.dentingCharges,
                paintingCharges = record.paintingCharges,
                mechanicalCharges = record.mechanicalCharges,
                otherCharges = record.otherCharges,
                discount = record.discount,
                internalRemarks = record.internalRemarks,
                createdAt = record.originalCreatedAt
            )
            dao.insertEstimate(estimate)
            val items = deserializeEstimateItemsJson(
                json = record.itemsJson,
                targetEstimateId = restoredId,
                targetVehicleId = record.vehicleId
            ).map { it.copy(id = SyncIdGenerator.nextId()) }
            if (items.isNotEmpty()) {
                dao.insertEstimateItems(items)
            }
            dao.deleteDeletedEstimateRecord(record)
            restoredEstimate = estimate
            restoredItems = items
        }
        restoredEstimate?.let { syncBridge.onEstimateUpserted(it, restoredItems) }
        syncBridge.onDeletedEstimateRemoved(record.archiveId)
    }

    suspend fun permanentlyDeleteEstimateRecord(record: DeletedEstimateRecord) {
        dao.deleteDeletedEstimateRecord(record)
        syncBridge.onDeletedEstimateRemoved(record.archiveId)
    }

    suspend fun clearAllRecentlyDeleted() {
        db.withTransaction {
            dao.clearDeletedVehicles()
            dao.clearDeletedParts()
            dao.clearDeletedEstimates()
        }
        syncBridge.onTrashCleared()
    }

    // --- Delivery Gate Pass Immediate Lookups & Full JSON Backup / Restore ---
    suspend fun getEstimatesForVehicleImmediate(vehicleId: String): List<Estimate> =
        dao.getEstimatesForVehicleImmediate(vehicleId)

    suspend fun getPaymentsForVehicleImmediate(vehicleId: String): List<CustomerPayment> =
        dao.getPaymentsForVehicleImmediate(vehicleId)

    suspend fun getDatabaseCounts(): com.example.util.BackupDatabaseCounts =
        com.example.util.BackupHelper.getDatabaseCounts(dao)

    suspend fun exportBackupJson(
        appVersion: String = "7.0",
        prefs: SharedPreferences? = null
    ): Pair<String, com.example.util.BackupPreview> =
        com.example.util.BackupHelper.exportToJson(dao, appVersion, prefs)

    suspend fun restoreBackupJson(
        jsonString: String,
        prefs: SharedPreferences? = null
    ): com.example.util.BackupPreview {
        val preview = com.example.util.BackupHelper.restoreFromJson(db, dao, jsonString, prefs)
        syncBridge.onFullRestoreCompleted()
        return preview
    }

    suspend fun exportFullBackupArchiveToFile(
        context: Context,
        targetFile: File,
        appVersion: String = "7.0",
        prefs: SharedPreferences? = null
    ): com.example.util.BackupPreview =
        com.example.util.BackupHelper.exportFullArchiveToFile(context, dao, targetFile, appVersion, prefs)

    suspend fun exportFullBackupArchiveToUri(
        context: Context,
        uri: Uri,
        appVersion: String = "7.0",
        prefs: SharedPreferences? = null
    ): com.example.util.BackupPreview {
        val out = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Unable to open destination backup file")
        return out.use { stream ->
            com.example.util.BackupHelper.exportFullArchiveToStream(context, dao, stream, appVersion, prefs)
        }
    }

    suspend fun restoreFullBackupFromUri(
        context: Context,
        uri: Uri,
        prefs: SharedPreferences? = null
    ): com.example.util.BackupPreview {
        val preview = com.example.util.BackupHelper.restoreFromUri(context, db, dao, uri, prefs)
        syncBridge.onFullRestoreCompleted()
        return preview
    }

    suspend fun restoreFullBackupFromFile(
        context: Context,
        file: File,
        prefs: SharedPreferences? = null
    ): com.example.util.BackupPreview {
        val preview = com.example.util.BackupHelper.restoreFromFile(context, db, dao, file, prefs)
        syncBridge.onFullRestoreCompleted()
        return preview
    }

    companion object {
        fun computeAdjustedRequirement(
            req: VehiclePartRequirement,
            stageField: String,
            delta: Int
        ): VehiclePartRequirement {
            if (delta == 0) return req
            val reqQty = req.requiredQuantity.coerceAtLeast(1)
            return when (stageField.uppercase()) {
                "ORDERED" -> {
                    val maxOrd = maxOf(reqQty, req.orderedQuantity)
                    val newOrd = (req.orderedQuantity + delta).coerceIn(req.receivedQuantity, maxOrd)
                    val newStatus = when {
                        req.installedQuantity >= reqQty -> "INSTALLED"
                        req.receivedQuantity >= reqQty -> "RECEIVED"
                        newOrd > 0 -> "ORDERED"
                        else -> "PENDING"
                    }
                    req.copy(orderedQuantity = newOrd, status = newStatus)
                }
                "RECEIVED" -> {
                    val maxRec = maxOf(reqQty, req.receivedQuantity)
                    val newRec = (req.receivedQuantity + delta).coerceIn(req.installedQuantity, maxRec)
                    val newOrd = maxOf(req.orderedQuantity, newRec)
                    val newStatus = when {
                        req.installedQuantity >= reqQty -> "INSTALLED"
                        newRec >= reqQty -> "RECEIVED"
                        newOrd > 0 -> "ORDERED"
                        else -> "PENDING"
                    }
                    req.copy(
                        orderedQuantity = newOrd,
                        receivedQuantity = newRec,
                        status = newStatus
                    )
                }
                "INSTALLED" -> {
                    val maxInst = maxOf(reqQty, req.receivedQuantity)
                    val newInst = (req.installedQuantity + delta).coerceIn(0, maxInst)
                    val newRec = maxOf(req.receivedQuantity, newInst)
                    val newOrd = maxOf(req.orderedQuantity, newRec)
                    val newStatus = when {
                        newInst >= reqQty -> "INSTALLED"
                        newRec >= reqQty -> "RECEIVED"
                        newOrd > 0 -> "ORDERED"
                        else -> "PENDING"
                    }
                    req.copy(
                        orderedQuantity = newOrd,
                        receivedQuantity = newRec,
                        installedQuantity = newInst,
                        status = newStatus
                    )
                }
                else -> req
            }
        }

        fun buildDeletedEstimateRecord(
            estimate: Estimate,
            items: List<EstimateItem>,
            deletedAt: Long = System.currentTimeMillis()
        ): DeletedEstimateRecord {
            val partsSubtotal = items.sumOf {
                val effectiveRate = if (it.sellingPrice > 0.0) it.sellingPrice else it.purchasePrice
                it.quantity * effectiveRate
            }
            val grandTotal = (
                partsSubtotal +
                    estimate.labourCharges +
                    estimate.dentingCharges +
                    estimate.paintingCharges +
                    estimate.mechanicalCharges +
                    estimate.otherCharges -
                    estimate.discount
                ).coerceAtLeast(0.0)
            return DeletedEstimateRecord(
                estimateId = estimate.id,
                estimateNumber = estimate.estimateNumber,
                vehicleId = estimate.vehicleId,
                registrationNumber = estimate.registrationNumber,
                makeAndModel = estimate.makeAndModel,
                variant = estimate.variant,
                customerName = estimate.customerName,
                customerMobile = estimate.customerMobile,
                estimateDate = estimate.estimateDate,
                estimateStatus = estimate.estimateStatus,
                labourCharges = estimate.labourCharges,
                dentingCharges = estimate.dentingCharges,
                paintingCharges = estimate.paintingCharges,
                mechanicalCharges = estimate.mechanicalCharges,
                otherCharges = estimate.otherCharges,
                discount = estimate.discount,
                internalRemarks = estimate.internalRemarks,
                originalCreatedAt = estimate.createdAt,
                itemsJson = serializeEstimateItemsJson(items),
                itemsCount = items.size,
                grandTotal = grandTotal,
                deletedAt = deletedAt
            )
        }

        fun serializeEstimateItemsJson(items: List<EstimateItem>): String {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("partName", item.partName)
                        put("oemNumber", item.oemNumber)
                        put("quantity", item.quantity)
                        put("purchasePrice", item.purchasePrice)
                        put("sellingPrice", item.sellingPrice)
                    }
                )
            }
            return arr.toString()
        }

        fun deserializeEstimateItemsJson(
            json: String,
            targetEstimateId: String,
            targetVehicleId: String
        ): List<EstimateItem> {
            if (json.isBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val qty = o.optInt("quantity", 1).coerceAtLeast(1)
                        val selling = o.optDouble("sellingPrice", 0.0)
                        add(
                            EstimateItem(
                                id = 0,
                                estimateId = targetEstimateId,
                                vehicleId = targetVehicleId,
                                partName = o.optString("partName", ""),
                                oemNumber = o.optString("oemNumber", ""),
                                quantity = qty,
                                purchasePrice = o.optDouble("purchasePrice", 0.0),
                                sellingPrice = selling
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
