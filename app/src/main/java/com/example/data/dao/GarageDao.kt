package com.example.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface GarageDao {

    // --- Vehicles ---
    @Query("SELECT * FROM vehicles WHERE isArchived = 0 ORDER BY createdAt DESC")
    fun getAllActiveVehicles(): Flow<List<Vehicle>>

    @Query("SELECT * FROM vehicles WHERE isArchived = 1 ORDER BY createdAt DESC")
    fun getArchivedVehicles(): Flow<List<Vehicle>>

    @Query("SELECT * FROM vehicles WHERE id = :id LIMIT 1")
    fun getVehicleById(id: String): Flow<Vehicle?>

    @Query("SELECT * FROM vehicles WHERE id = :id LIMIT 1")
    suspend fun getVehicleByIdImmediate(id: String): Vehicle?

    @Query("SELECT * FROM vehicles WHERE LOWER(registrationNumber) = LOWER(:regNo) LIMIT 1")
    suspend fun getVehicleByRegNo(regNo: String): Vehicle?

    @Query("SELECT id FROM vehicles UNION SELECT vehicleId FROM deleted_vehicles")
    suspend fun getAllUsedVehicleIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVehicle(vehicle: Vehicle)

    @Update
    suspend fun updateVehicle(vehicle: Vehicle)

    @Delete
    suspend fun deleteVehicle(vehicle: Vehicle)

    @Query("DELETE FROM vehicle_photos WHERE vehicleId = :vehicleId")
    suspend fun deletePhotosForVehicle(vehicleId: String)

    @Query("DELETE FROM vehicle_part_requirements WHERE vehicleId = :vehicleId")
    suspend fun deleteRequirementsForVehicle(vehicleId: String)

    @Query("DELETE FROM expenses WHERE vehicleId = :vehicleId")
    suspend fun deleteExpensesForVehicle(vehicleId: String)

    @Query("DELETE FROM customer_payments WHERE vehicleId = :vehicleId")
    suspend fun deletePaymentsForVehicle(vehicleId: String)

    @Query("DELETE FROM estimates WHERE vehicleId = :vehicleId")
    suspend fun deleteEstimatesForVehicle(vehicleId: String)

    @Query("DELETE FROM estimate_items WHERE vehicleId = :vehicleId")
    suspend fun deleteEstimateItemsForVehicle(vehicleId: String)

    @Query("DELETE FROM part_receiving_logs WHERE vehicleId = :vehicleId")
    suspend fun deleteReceivingLogsForVehicle(vehicleId: String)

    @Query("DELETE FROM purchase_order_items WHERE vehicleId = :vehicleId")
    suspend fun deletePoItemsForVehicle(vehicleId: String)

    @Query("DELETE FROM part_returns WHERE vehicleId = :vehicleId")
    suspend fun deletePartReturnsForVehicle(vehicleId: String)

    @Query("DELETE FROM uploaded_parts_entries WHERE estimateId IN (SELECT id FROM estimates WHERE vehicleId = :vehicleId)")
    suspend fun deleteUploadedEntriesForVehicle(vehicleId: String)

    @Query("DELETE FROM uploaded_parts_batches WHERE vehicleId = :vehicleId")
    suspend fun deleteUploadedBatchesForVehicle(vehicleId: String)

    // --- Vehicle Photos ---
    @Query("SELECT * FROM vehicle_photos WHERE vehicleId = :vehicleId ORDER BY uploadedAt DESC")
    fun getPhotosForVehicle(vehicleId: String): Flow<List<VehiclePhoto>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVehiclePhoto(photo: VehiclePhoto): Long

    @Delete
    suspend fun deleteVehiclePhoto(photo: VehiclePhoto)

    // --- OEM Parts Master ---
    @Query("SELECT * FROM oem_parts ORDER BY partName ASC")
    fun getAllOemParts(): Flow<List<OemPart>>

    @Query("SELECT * FROM oem_parts ORDER BY partName ASC")
    suspend fun getAllOemPartsImmediate(): List<OemPart>

    @Query("SELECT * FROM oem_parts WHERE LOWER(vehicleMake) = LOWER(:make) OR LOWER(:make) = '' ORDER BY partName ASC")
    fun getOemPartsByMake(make: String): Flow<List<OemPart>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOemPart(part: OemPart): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllOemParts(parts: List<OemPart>)

    @Update
    suspend fun updateOemPart(part: OemPart)

    @Update
    suspend fun updateOemParts(parts: List<OemPart>)

    @Query("UPDATE oem_parts SET stockQuantity = :stockQty, updatedAt = :updatedAt WHERE id = :partId")
    suspend fun updateOemPartStock(partId: Long, stockQty: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("SELECT * FROM oem_parts WHERE id = :partId LIMIT 1")
    suspend fun getOemPartById(partId: Long): OemPart?

    @Delete
    suspend fun deleteOemPart(part: OemPart)

    // --- Estimates ---
    @Query("SELECT * FROM estimates ORDER BY createdAt DESC")
    fun getAllEstimates(): Flow<List<Estimate>>

    @Query("SELECT * FROM estimates WHERE vehicleId = :vehicleId ORDER BY createdAt DESC")
    fun getEstimatesForVehicle(vehicleId: String): Flow<List<Estimate>>

    @Query("SELECT * FROM estimates WHERE vehicleId = :vehicleId ORDER BY createdAt DESC")
    suspend fun getEstimatesForVehicleImmediate(vehicleId: String): List<Estimate>

    @Query("SELECT * FROM estimates WHERE id = :id LIMIT 1")
    fun getEstimateById(id: String): Flow<Estimate?>

    @Query("SELECT * FROM estimates WHERE id = :id LIMIT 1")
    suspend fun getEstimateByIdImmediate(id: String): Estimate?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEstimate(estimate: Estimate)

    @Update
    suspend fun updateEstimate(estimate: Estimate)

    @Delete
    suspend fun deleteEstimate(estimate: Estimate)

    // --- Estimate Items ---
    @Query("SELECT * FROM estimate_items WHERE estimateId = :estimateId ORDER BY id ASC")
    fun getItemsForEstimate(estimateId: String): Flow<List<EstimateItem>>

    @Query("SELECT * FROM estimate_items WHERE estimateId = :estimateId ORDER BY id ASC")
    suspend fun getItemsForEstimateImmediate(estimateId: String): List<EstimateItem>

    @Query("SELECT * FROM estimate_items WHERE vehicleId = :vehicleId ORDER BY id ASC")
    fun getEstimateItemsForVehicle(vehicleId: String): Flow<List<EstimateItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEstimateItems(items: List<EstimateItem>)

    @Query("DELETE FROM estimate_items WHERE estimateId = :estimateId")
    suspend fun deleteItemsForEstimate(estimateId: String)

    @Query("DELETE FROM estimate_items WHERE id = :id")
    suspend fun deleteEstimateItemById(id: Long)

    // --- Vehicle Part Requirements ---
    @Query("SELECT * FROM vehicle_part_requirements ORDER BY createdAt DESC")
    fun getAllRequirements(): Flow<List<VehiclePartRequirement>>

    @Query("SELECT * FROM vehicle_part_requirements WHERE vehicleId = :vehicleId ORDER BY createdAt DESC")
    fun getRequirementsForVehicle(vehicleId: String): Flow<List<VehiclePartRequirement>>

    @Query("SELECT * FROM vehicle_part_requirements WHERE id = :id LIMIT 1")
    suspend fun getRequirementById(id: Long): VehiclePartRequirement?

    @Query("SELECT * FROM vehicle_part_requirements WHERE estimateNumber = :estimateNumber")
    suspend fun getRequirementsForEstimateImmediate(estimateNumber: String): List<VehiclePartRequirement>

    @Query("DELETE FROM vehicle_part_requirements WHERE estimateNumber = :estimateNumber AND status = 'PENDING' AND orderedQuantity = 0 AND receivedQuantity = 0")
    suspend fun deletePendingRequirementsForEstimate(estimateNumber: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRequirement(req: VehiclePartRequirement): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRequirements(reqs: List<VehiclePartRequirement>)

    @Query("SELECT * FROM vehicle_part_requirements WHERE id IN (:ids)")
    suspend fun getRequirementsByIds(ids: List<Long>): List<VehiclePartRequirement>

    @Update
    suspend fun updateRequirement(req: VehiclePartRequirement)

    @Update
    suspend fun updateRequirements(reqs: List<VehiclePartRequirement>)

    @Query("UPDATE vehicle_part_requirements SET preferredSupplier = :supplier WHERE id IN (:ids)")
    suspend fun updateRequirementsSupplierBatch(ids: List<Long>, supplier: String)

    @Delete
    suspend fun deleteRequirement(req: VehiclePartRequirement)

    @Query("DELETE FROM vehicle_part_requirements WHERE id IN (:ids)")
    suspend fun deleteRequirementsByIds(ids: List<Long>)

    // --- Report Aggregates ---
    @Query("SELECT COUNT(*) FROM estimates WHERE vehicleId = :vehicleId")
    suspend fun getEstimatesCountForVehicle(vehicleId: String): Int

    @Query("SELECT COALESCE(SUM(amount), 0.0) FROM expenses WHERE vehicleId = :vehicleId")
    suspend fun getTotalExpensesForVehicle(vehicleId: String): Double

    @Query("SELECT COALESCE(SUM(CASE WHEN requiredQuantity > receivedQuantity THEN requiredQuantity - receivedQuantity ELSE 0 END), 0) FROM vehicle_part_requirements WHERE vehicleId = :vehicleId")
    suspend fun getPendingPartsCountForVehicle(vehicleId: String): Int

    // --- Receiving Logs ---
    @Query("SELECT * FROM part_receiving_logs ORDER BY createdAt DESC")
    fun getAllReceivingLogs(): Flow<List<PartReceivingLog>>

    @Query("SELECT * FROM part_receiving_logs WHERE vehicleId = :vehicleId ORDER BY createdAt DESC")
    fun getReceivingLogsForVehicle(vehicleId: String): Flow<List<PartReceivingLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReceivingLog(log: PartReceivingLog): Long

    @Query("DELETE FROM part_receiving_logs WHERE id = :id")
    suspend fun deleteReceivingLogById(id: Long)

    // --- Suppliers ---
    @Query("SELECT * FROM suppliers ORDER BY name ASC")
    fun getAllSuppliers(): Flow<List<Supplier>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSupplier(supplier: Supplier): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllSuppliers(suppliers: List<Supplier>)

    @Update
    suspend fun updateSupplier(supplier: Supplier)

    @Delete
    suspend fun deleteSupplier(supplier: Supplier)

    // --- Purchase Orders ---
    @Query("SELECT * FROM purchase_orders ORDER BY createdAt DESC")
    fun getAllPurchaseOrders(): Flow<List<PurchaseOrder>>

    @Query("SELECT * FROM purchase_order_items WHERE poId = :poId ORDER BY id ASC")
    fun getItemsForPo(poId: String): Flow<List<PurchaseOrderItem>>

    @Query("SELECT * FROM purchase_order_items WHERE poId = :poId ORDER BY id ASC")
    suspend fun getItemsForPoImmediate(poId: String): List<PurchaseOrderItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPurchaseOrder(po: PurchaseOrder)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPurchaseOrders(orders: List<PurchaseOrder>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoItems(items: List<PurchaseOrderItem>)

    @Update
    suspend fun updatePurchaseOrder(po: PurchaseOrder)

    @Delete
    suspend fun deletePurchaseOrder(po: PurchaseOrder)

    @Query("DELETE FROM purchase_order_items WHERE poId = :poId")
    suspend fun deletePoItemsByPoId(poId: String)

    @Query("DELETE FROM purchase_order_items WHERE id = :id")
    suspend fun deletePoItemById(id: Long)

    // --- Expenses ---
    @Query("SELECT * FROM expenses ORDER BY createdAt DESC")
    fun getAllExpenses(): Flow<List<Expense>>

    @Query("SELECT * FROM expenses WHERE vehicleId = :vehicleId ORDER BY createdAt DESC")
    fun getExpensesForVehicle(vehicleId: String): Flow<List<Expense>>

    @Query("SELECT * FROM expenses WHERE vehicleId = :vehicleId ORDER BY createdAt DESC")
    suspend fun getExpensesForVehicleImmediate(vehicleId: String): List<Expense>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpense(expense: Expense): Long

    @Update
    suspend fun updateExpense(expense: Expense)

    @Delete
    suspend fun deleteExpense(expense: Expense)

    // --- Customer Payments ---
    @Query("SELECT * FROM customer_payments ORDER BY createdAt DESC")
    fun getAllCustomerPayments(): Flow<List<CustomerPayment>>

    @Query("SELECT * FROM customer_payments WHERE vehicleId = :vehicleId ORDER BY createdAt DESC")
    fun getPaymentsForVehicle(vehicleId: String): Flow<List<CustomerPayment>>

    @Query("SELECT * FROM customer_payments WHERE vehicleId = :vehicleId ORDER BY createdAt DESC")
    suspend fun getPaymentsForVehicleImmediate(vehicleId: String): List<CustomerPayment>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomerPayment(payment: CustomerPayment): Long

    @Delete
    suspend fun deleteCustomerPayment(payment: CustomerPayment)

    // --- Part Returns ---
    @Query("SELECT * FROM part_returns ORDER BY createdAt DESC")
    fun getAllPartReturns(): Flow<List<PartReturn>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPartReturn(ret: PartReturn): Long

    @Query("DELETE FROM part_returns WHERE id = :id")
    suspend fun deletePartReturnById(id: Long)

    // --- Uploaded PDF / Excel Parts Batches & Entries ---
    @Query("SELECT * FROM uploaded_parts_batches ORDER BY uploadedAt DESC")
    fun getAllUploadedBatches(): Flow<List<UploadedPartsBatch>>

    @Query("SELECT * FROM uploaded_parts_batches WHERE estimateId = :estimateId ORDER BY uploadedAt DESC")
    fun getUploadedBatchesForEstimate(estimateId: String): Flow<List<UploadedPartsBatch>>

    @Query("SELECT * FROM uploaded_parts_entries ORDER BY id ASC")
    fun getAllUploadedEntries(): Flow<List<UploadedPartEntry>>

    @Query("SELECT * FROM uploaded_parts_entries WHERE estimateId = :estimateId ORDER BY id ASC")
    fun getUploadedEntriesForEstimate(estimateId: String): Flow<List<UploadedPartEntry>>

    @Query("SELECT * FROM uploaded_parts_entries WHERE id = :entryId LIMIT 1")
    suspend fun getUploadedEntryById(entryId: Long): UploadedPartEntry?

    @Query("SELECT COUNT(*) FROM uploaded_parts_entries WHERE batchId = :batchId")
    suspend fun countUploadedEntriesInBatch(batchId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUploadedBatch(batch: UploadedPartsBatch): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUploadedEntries(entries: List<UploadedPartEntry>): List<Long>

    @Query("UPDATE uploaded_parts_batches SET itemCount = :itemCount WHERE id = :batchId")
    suspend fun updateUploadedBatchCount(batchId: Long, itemCount: Int)

    @Query("DELETE FROM uploaded_parts_entries WHERE batchId = :batchId")
    suspend fun deleteUploadedEntriesByBatchId(batchId: Long)

    @Query("DELETE FROM uploaded_parts_batches WHERE id = :batchId")
    suspend fun deleteUploadedBatchById(batchId: Long)

    @Query("DELETE FROM uploaded_parts_entries WHERE id = :entryId")
    suspend fun deleteUploadedEntryById(entryId: Long)

    @Query("DELETE FROM uploaded_parts_entries WHERE estimateId = :estimateId")
    suspend fun deleteUploadedEntriesByEstimateId(estimateId: String)

    @Query("DELETE FROM uploaded_parts_batches WHERE estimateId = :estimateId")
    suspend fun deleteUploadedBatchesByEstimateId(estimateId: String)

    // --- Immediate Requirements Lookup for Vehicle PDFs ---
    @Query("SELECT * FROM vehicle_part_requirements WHERE vehicleId = :vehicleId ORDER BY createdAt DESC")
    suspend fun getRequirementsForVehicleImmediate(vehicleId: String): List<VehiclePartRequirement>

    // --- Central Physical Inventory (Company-Wise In-Store Stock) ---
    @Query("SELECT * FROM physical_inventory ORDER BY companyMake ASC, vehicleModel ASC, partName ASC")
    fun getAllPhysicalInventory(): Flow<List<InventoryStockItem>>

    @Query("SELECT * FROM physical_inventory ORDER BY companyMake ASC, vehicleModel ASC, partName ASC")
    suspend fun getAllPhysicalInventoryImmediate(): List<InventoryStockItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInventoryItem(item: InventoryStockItem): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllInventoryItems(items: List<InventoryStockItem>)

    @Update
    suspend fun updateInventoryItem(item: InventoryStockItem)

    @Update
    suspend fun updateInventoryItems(items: List<InventoryStockItem>)

    @Query("UPDATE physical_inventory SET stockQuantity = :stockQty, updatedAt = :updatedAt WHERE id = :itemId")
    suspend fun updateInventoryStockQty(itemId: Long, stockQty: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("SELECT * FROM physical_inventory WHERE id = :itemId LIMIT 1")
    suspend fun getInventoryItemById(itemId: Long): InventoryStockItem?

    @Delete
    suspend fun deleteInventoryItem(item: InventoryStockItem)

    // --- Recently Deleted Vehicles (Recycle Bin) ---
    @Query("SELECT * FROM deleted_vehicles ORDER BY deletedAt DESC")
    fun getAllDeletedVehicles(): Flow<List<DeletedVehicleRecord>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedVehicle(record: DeletedVehicleRecord): Long

    @Delete
    suspend fun deleteDeletedVehicleRecord(record: DeletedVehicleRecord)

    @Query("DELETE FROM deleted_vehicles")
    suspend fun clearDeletedVehicles()

    // --- Recently Deleted Parts (Recycle Bin) ---
    @Query("SELECT * FROM deleted_parts ORDER BY deletedAt DESC")
    fun getAllDeletedParts(): Flow<List<DeletedPartRecord>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedPart(record: DeletedPartRecord): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllDeletedParts(records: List<DeletedPartRecord>)

    @Delete
    suspend fun deleteDeletedPartRecord(record: DeletedPartRecord)

    @Query("DELETE FROM deleted_parts")
    suspend fun clearDeletedParts()

    // --- Recently Deleted Estimates (Recycle Bin) ---
    @Query("SELECT * FROM deleted_estimates ORDER BY deletedAt DESC")
    fun getAllDeletedEstimates(): Flow<List<DeletedEstimateRecord>>

    @Query("SELECT * FROM deleted_estimates ORDER BY deletedAt DESC")
    suspend fun getAllDeletedEstimatesImmediate(): List<DeletedEstimateRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeletedEstimate(record: DeletedEstimateRecord): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllDeletedEstimates(records: List<DeletedEstimateRecord>)

    @Delete
    suspend fun deleteDeletedEstimateRecord(record: DeletedEstimateRecord)

    @Query("DELETE FROM deleted_estimates")
    suspend fun clearDeletedEstimates()

    // --- Full Backup & Restore Immediate / Bulk Operations ---
    @Query("SELECT * FROM vehicles ORDER BY createdAt DESC")
    suspend fun getAllVehiclesImmediate(): List<Vehicle>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllVehicles(vehicles: List<Vehicle>)

    @Query("DELETE FROM vehicles")
    suspend fun clearVehicles()

    @Query("SELECT * FROM vehicle_photos ORDER BY uploadedAt DESC")
    suspend fun getAllVehiclePhotosImmediate(): List<VehiclePhoto>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllVehiclePhotos(photos: List<VehiclePhoto>)

    @Query("DELETE FROM vehicle_photos")
    suspend fun clearVehiclePhotos()

    @Query("DELETE FROM oem_parts")
    suspend fun clearOemParts()

    @Query("SELECT * FROM estimates ORDER BY createdAt DESC")
    suspend fun getAllEstimatesImmediate(): List<Estimate>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllEstimates(estimates: List<Estimate>)

    @Query("DELETE FROM estimates")
    suspend fun clearEstimates()

    @Query("SELECT * FROM estimate_items ORDER BY id ASC")
    suspend fun getAllEstimateItemsImmediate(): List<EstimateItem>

    @Query("DELETE FROM estimate_items")
    suspend fun clearEstimateItems()

    @Query("SELECT * FROM vehicle_part_requirements ORDER BY createdAt DESC")
    suspend fun getAllRequirementsImmediate(): List<VehiclePartRequirement>

    @Query("DELETE FROM vehicle_part_requirements")
    suspend fun clearRequirements()

    @Query("SELECT * FROM part_receiving_logs ORDER BY createdAt DESC")
    suspend fun getAllReceivingLogsImmediate(): List<PartReceivingLog>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllReceivingLogs(logs: List<PartReceivingLog>)

    @Query("DELETE FROM part_receiving_logs")
    suspend fun clearReceivingLogs()

    @Query("SELECT * FROM suppliers ORDER BY name ASC")
    suspend fun getAllSuppliersImmediate(): List<Supplier>

    @Query("DELETE FROM suppliers")
    suspend fun clearSuppliers()

    @Query("SELECT * FROM purchase_orders ORDER BY createdAt DESC")
    suspend fun getAllPurchaseOrdersImmediate(): List<PurchaseOrder>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllPurchaseOrders(orders: List<PurchaseOrder>)

    @Query("DELETE FROM purchase_orders")
    suspend fun clearPurchaseOrders()

    @Query("SELECT * FROM purchase_order_items ORDER BY id ASC")
    suspend fun getAllPoItemsImmediate(): List<PurchaseOrderItem>

    @Query("DELETE FROM purchase_order_items")
    suspend fun clearPoItems()

    @Query("SELECT * FROM expenses ORDER BY createdAt DESC")
    suspend fun getAllExpensesImmediate(): List<Expense>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllExpenses(expenses: List<Expense>)

    @Query("DELETE FROM expenses")
    suspend fun clearExpenses()

    @Query("SELECT * FROM customer_payments ORDER BY createdAt DESC")
    suspend fun getAllCustomerPaymentsImmediate(): List<CustomerPayment>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllCustomerPayments(payments: List<CustomerPayment>)

    @Query("DELETE FROM customer_payments")
    suspend fun clearCustomerPayments()

    @Query("SELECT * FROM part_returns ORDER BY createdAt DESC")
    suspend fun getAllPartReturnsImmediate(): List<PartReturn>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllPartReturns(returns: List<PartReturn>)

    @Query("DELETE FROM part_returns")
    suspend fun clearPartReturns()

    @Query("SELECT * FROM uploaded_parts_batches ORDER BY uploadedAt DESC")
    suspend fun getAllUploadedBatchesImmediate(): List<UploadedPartsBatch>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllUploadedBatches(batches: List<UploadedPartsBatch>)

    @Query("DELETE FROM uploaded_parts_batches")
    suspend fun clearUploadedBatches()

    @Query("SELECT * FROM uploaded_parts_entries ORDER BY id ASC")
    suspend fun getAllUploadedEntriesImmediate(): List<UploadedPartEntry>

    @Query("DELETE FROM uploaded_parts_entries")
    suspend fun clearUploadedEntries()

    @Query("DELETE FROM physical_inventory")
    suspend fun clearPhysicalInventory()

    @Query("SELECT * FROM deleted_vehicles ORDER BY deletedAt DESC")
    suspend fun getAllDeletedVehiclesImmediate(): List<DeletedVehicleRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllDeletedVehicles(records: List<DeletedVehicleRecord>)

    @Query("SELECT * FROM deleted_parts ORDER BY deletedAt DESC")
    suspend fun getAllDeletedPartsImmediate(): List<DeletedPartRecord>

    // --- Vehicle Documents Vault (RC, Aadhaar, PAN, Insurance) ---
    @Query("SELECT * FROM vehicle_documents WHERE vehicleId = :vehicleId ORDER BY uploadedAt DESC")
    fun getDocumentsForVehicle(vehicleId: String): Flow<List<VehicleDocument>>

    @Query("SELECT * FROM vehicle_documents WHERE vehicleId = :vehicleId ORDER BY uploadedAt DESC")
    suspend fun getDocumentsForVehicleImmediate(vehicleId: String): List<VehicleDocument>

    @Query("SELECT * FROM vehicle_documents ORDER BY uploadedAt DESC")
    suspend fun getAllVehicleDocumentsImmediate(): List<VehicleDocument>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVehicleDocument(doc: VehicleDocument): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllVehicleDocuments(docs: List<VehicleDocument>)

    @Update
    suspend fun updateVehicleDocument(doc: VehicleDocument)

    @Delete
    suspend fun deleteVehicleDocument(doc: VehicleDocument)

    @Query("DELETE FROM vehicle_documents WHERE vehicleId = :vehicleId")
    suspend fun deleteDocumentsForVehicle(vehicleId: String)

    @Query("DELETE FROM vehicle_documents")
    suspend fun clearVehicleDocuments()

    // --- Used Car Parts Tracker (Separate from Parts Control / Pending Parts) ---
    @Query("SELECT * FROM used_car_parts WHERE vehicleId = :vehicleId ORDER BY updatedAt DESC")
    fun getUsedPartsForVehicle(vehicleId: String): Flow<List<UsedCarPart>>

    @Query("SELECT * FROM used_car_parts WHERE vehicleId = :vehicleId ORDER BY updatedAt DESC")
    suspend fun getUsedPartsForVehicleImmediate(vehicleId: String): List<UsedCarPart>

    @Query("SELECT * FROM used_car_parts ORDER BY updatedAt DESC")
    fun getAllUsedCarParts(): Flow<List<UsedCarPart>>

    @Query("SELECT * FROM used_car_parts ORDER BY updatedAt DESC")
    suspend fun getAllUsedCarPartsImmediate(): List<UsedCarPart>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUsedCarPart(part: UsedCarPart): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllUsedCarParts(parts: List<UsedCarPart>)

    @Update
    suspend fun updateUsedCarPart(part: UsedCarPart)

    @Delete
    suspend fun deleteUsedCarPart(part: UsedCarPart)

    @Query("DELETE FROM used_car_parts WHERE vehicleId = :vehicleId")
    suspend fun deleteUsedPartsForVehicle(vehicleId: String)

    @Query("DELETE FROM used_car_parts")
    suspend fun clearUsedCarParts()
}

