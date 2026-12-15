package com.example.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "vehicles",
    indices = [
        Index(value = ["isArchived", "createdAt"]),
        Index(value = ["registrationNumber"])
    ]
)
data class Vehicle(
    @PrimaryKey val id: String, // e.g. AKM-V001
    val registrationNumber: String, // e.g. MH27AB1234
    val make: String, // Tata, Maruti Suzuki, Hyundai, Mahindra, etc.
    val model: String, // Nexon, Swift, Creta, etc.
    val variant: String = "",
    val manufacturingYear: Int = 2023,
    val registrationYear: Int = 2023,
    val fuelType: String = "Diesel", // Petrol, Diesel, CNG, Petrol + CNG, Electric, Hybrid, Other
    val transmission: String = "Manual", // Manual, Automatic, AMT, CVT, DCT, Other
    val ownership: String = "1st Owner", // 1st Owner, 2nd Owner, etc.
    val engineNumber: String = "",
    val chassisNumber: String = "",
    val rcAvailable: Boolean = true,
    val purchaseDate: String = "",
    val purchaseAmount: Double = 0.0,
    val sellerName: String = "",
    val sellerMobile: String = "",
    val vehicleLocation: String = "Amravati Yard",
    val vehicleCondition: String = "Accidental", // Accidental, Flood, Total Loss, Engine Damage, Body Damage, Repairable
    val arrivalDate: String = "",
    val expectedDeliveryDate: String = "",
    val repairStatus: String = "Purchased", // Purchased, Inspection Pending, Estimate Pending, Parts Pending, Repair Started, Repair Completed, Ready for Delivery, Delivered
    val notes: String = "",
    val mainPhotoUri: String = "",
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "vehicle_photos",
    indices = [Index(value = ["vehicleId"])]
)
data class VehiclePhoto(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String,
    val category: String, // Front, Rear, Left Side, Right Side, Damage Photos, Interior, Engine, RC and Documents, Before Repair, During Repair, After Repair
    val photoUri: String,
    val caption: String = "",
    val uploadedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "oem_parts",
    indices = [
        Index(value = ["partName"]),
        Index(value = ["vehicleMake"]),
        Index(value = ["oemPartNumber"])
    ]
)
data class OemPart(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleMake: String,
    val vehicleModel: String,
    val variant: String = "",
    val partName: String,
    val oemPartNumber: String,
    val alternatePartNumber: String = "",
    val category: String, // Front Bumper, Rear Bumper, Bonnet, Fender, Headlight, Tail Lamp, Radiator, Condenser, AC Parts, Engine Parts, Suspension Parts, Steering Parts, Door Parts, Mirror / ORVM, Airbag Parts, Interior Parts, Electrical Parts, Wheel and Tyre, Other
    val defaultPurchasePrice: Double = 0.0,
    val defaultSellingPrice: Double = 0.0,
    val preferredSupplier: String = "",
    val remarks: String = "",
    val imageUri: String = "",
    val stockQuantity: Int = 0,
    val rackLocation: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "estimates",
    indices = [
        Index(value = ["vehicleId"]),
        Index(value = ["createdAt"])
    ]
)
data class Estimate(
    @PrimaryKey val id: String, // e.g. AKM_EST_MH27AB1234_001
    val estimateNumber: String,
    val vehicleId: String,
    val registrationNumber: String,
    val makeAndModel: String,
    val variant: String = "",
    val customerName: String = "",
    val customerMobile: String = "",
    val estimateDate: String = "",
    val estimateStatus: String = "Draft", // Draft, Finalized, Revised
    val labourCharges: Double = 0.0,
    val dentingCharges: Double = 0.0,
    val paintingCharges: Double = 0.0,
    val mechanicalCharges: Double = 0.0,
    val otherCharges: Double = 0.0,
    val discount: Double = 0.0,
    val internalRemarks: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "estimate_items",
    indices = [
        Index(value = ["estimateId"]),
        Index(value = ["vehicleId"])
    ]
)
data class EstimateItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val estimateId: String,
    val vehicleId: String,
    val partName: String,
    val oemNumber: String,
    val quantity: Int = 1,
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double = 0.0
)

@Entity(
    tableName = "vehicle_part_requirements",
    indices = [
        Index(value = ["vehicleId"]),
        Index(value = ["status"]),
        Index(value = ["estimateNumber"])
    ]
)
data class VehiclePartRequirement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String,
    val registrationNumber: String,
    val makeAndModel: String,
    val estimateNumber: String = "",
    val partName: String,
    val oemNumber: String,
    val requiredQuantity: Int = 1,
    val orderedQuantity: Int = 0,
    val receivedQuantity: Int = 0,
    val installedQuantity: Int = 0,
    val returnedQuantity: Int = 0,
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double = 0.0,
    val preferredSupplier: String = "",
    val priority: String = "Normal", // VOR, Urgent, High, Normal
    val status: String = "PENDING", // PENDING, ORDERED, RECEIVED, INSTALLED, RETURNED
    val requirementDate: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "part_receiving_logs",
    indices = [
        Index(value = ["vehicleId"]),
        Index(value = ["requirementId"])
    ]
)
data class PartReceivingLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val requirementId: Long,
    val vehicleId: String,
    val registrationNumber: String,
    val partName: String,
    val oemNumber: String,
    val supplier: String,
    val invoiceNumber: String = "",
    val invoiceDate: String = "",
    val actualReceivedDate: String = "",
    val receivedQuantity: Int = 1,
    val purchasePrice: Double = 0.0,
    val partCondition: String = "Good", // Good, Damaged, Wrong Part
    val receivedBy: String = "AK MOTORS AMRAVATI",
    val remarks: String = "",
    val photoUri: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "suppliers")
data class Supplier(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val contactPerson: String = "",
    val mobileNumber: String,
    val whatsAppNumber: String = "",
    val address: String = "Amravati",
    val gstNumber: String = "",
    val email: String = "",
    val partsSupplied: String = "OEM Body & Mechanical",
    val rating: Float = 5.0f
)

@Entity(tableName = "purchase_orders")
data class PurchaseOrder(
    @PrimaryKey val id: String, // AKM/PO/2026/001
    val poNumber: String,
    val supplierId: Long = 0,
    val supplierName: String,
    val orderDate: String,
    val expectedDeliveryDate: String = "",
    val totalAmount: Double = 0.0,
    val status: String = "Placed", // Placed, Partial, Received, Cancelled
    val invoiceNumber: String = "",
    val paymentStatus: String = "Unpaid", // Unpaid, Partial, Paid
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "purchase_order_items",
    indices = [
        Index(value = ["poId"]),
        Index(value = ["vehicleId"])
    ]
)
data class PurchaseOrderItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val poId: String,
    val vehicleId: String,
    val vehicleNumber: String,
    val makeAndModel: String,
    val partName: String,
    val oemNumber: String,
    val quantity: Int = 1,
    val receivedQuantity: Int = 0,
    val purchasePrice: Double = 0.0
)

@Entity(
    tableName = "expenses",
    indices = [Index(value = ["vehicleId"])]
)
data class Expense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String? = null,
    val vehicleRegistration: String? = null,
    val title: String,
    val category: String, // Towing, RTO/Documents, Paint & Materials, Outside Labour, Garage Rent/Bills, Consumables, Other
    val amount: Double = 0.0,
    val date: String,
    val paymentMode: String = "Cash", // Cash, UPI, Bank Transfer
    val remarks: String = "",
    val receiptPhotoUri: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "customer_payments",
    indices = [Index(value = ["vehicleId"])]
)
data class CustomerPayment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String,
    val vehicleRegistration: String,
    val amount: Double = 0.0,
    val date: String,
    val paymentMode: String = "UPI",
    val receiptNumber: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "part_returns",
    indices = [
        Index(value = ["vehicleId"]),
        Index(value = ["requirementId"])
    ]
)
data class PartReturn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val requirementId: Long,
    val vehicleId: String,
    val partName: String,
    val oemNumber: String,
    val supplier: String,
    val returnQuantity: Int = 1,
    val returnDate: String,
    val reason: String = "Damaged Part", // Wrong Part Received, Damaged Part, Extra Part, Other
    val refundAmount: Double = 0.0,
    val replacementDetails: String = "",
    val remarks: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "uploaded_parts_batches",
    indices = [
        Index(value = ["estimateId"]),
        Index(value = ["vehicleId"])
    ]
)
data class UploadedPartsBatch(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val estimateId: String,
    val vehicleId: String,
    val fileName: String,
    val fileFormat: String, // "PDF" or "EXCEL"
    val itemCount: Int = 0,
    val uploadedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "uploaded_parts_entries",
    indices = [
        Index(value = ["batchId"]),
        Index(value = ["estimateId"])
    ]
)
data class UploadedPartEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchId: Long,
    val estimateId: String,
    val partName: String,
    val oemNumber: String = "",
    val quantity: Int = 1,
    val rate: Double = 0.0
)

@Entity(
    tableName = "physical_inventory",
    indices = [
        Index(value = ["companyMake"]),
        Index(value = ["vehicleModel"]),
        Index(value = ["oemPartNumber"])
    ]
)
data class InventoryStockItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val companyMake: String,       // e.g. Tata, Maruti Suzuki, Hyundai, Mahindra
    val vehicleModel: String,      // e.g. Punch, Nexon, Swift, Creta
    val partName: String,          // e.g. Front Bumper Assembly
    val oemPartNumber: String,     // e.g. 544588510101
    val price: Double = 0.0,
    val stockQuantity: Int = 0,
    val minStockAlert: Int = 2,
    val location: String = "",     // e.g. Rack A-2 / Shelf 3
    val photoUri: String = "",
    val notes: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "deleted_vehicles",
    indices = [Index(value = ["deletedAt"])]
)
data class DeletedVehicleRecord(
    @PrimaryKey(autoGenerate = true) val archiveId: Long = 0,
    val vehicleId: String,
    val registrationNumber: String,
    val make: String,
    val model: String,
    val variant: String = "",
    val manufacturingYear: Int = 2023,
    val registrationYear: Int = 2023,
    val fuelType: String = "Diesel",
    val transmission: String = "Manual",
    val ownership: String = "1st Owner",
    val engineNumber: String = "",
    val chassisNumber: String = "",
    val rcAvailable: Boolean = true,
    val purchaseDate: String = "",
    val purchaseAmount: Double = 0.0,
    val sellerName: String = "",
    val sellerMobile: String = "",
    val vehicleLocation: String = "Amravati Yard",
    val vehicleCondition: String = "Accidental",
    val arrivalDate: String = "",
    val expectedDeliveryDate: String = "",
    val repairStatus: String = "Purchased",
    val notes: String = "",
    val mainPhotoUri: String = "",
    val deletedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "deleted_parts",
    indices = [Index(value = ["deletedAt"]), Index(value = ["sourceType"])]
)
data class DeletedPartRecord(
    @PrimaryKey(autoGenerate = true) val archiveId: Long = 0,
    val sourceType: String, // "OEM", "INVENTORY", "REQUIREMENT", "USED_PART"
    val companyMake: String = "",
    val vehicleModel: String = "",
    val vehicleId: String = "",
    val registrationNumber: String = "",
    val estimateNumber: String = "",
    val partName: String,
    val oemPartNumber: String = "",
    val category: String = "Other",
    val quantity: Int = 1,
    val purchasePrice: Double = 0.0,
    val sellingPrice: Double = 0.0,
    val location: String = "",
    val supplier: String = "",
    val photoUri: String = "",
    val notes: String = "",
    val deletedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "deleted_estimates",
    indices = [Index(value = ["deletedAt"])]
)
data class DeletedEstimateRecord(
    @PrimaryKey(autoGenerate = true) val archiveId: Long = 0,
    val estimateId: String,
    val estimateNumber: String,
    val vehicleId: String,
    val registrationNumber: String,
    val makeAndModel: String,
    val variant: String = "",
    val customerName: String = "",
    val customerMobile: String = "",
    val estimateDate: String = "",
    val estimateStatus: String = "Draft",
    val labourCharges: Double = 0.0,
    val dentingCharges: Double = 0.0,
    val paintingCharges: Double = 0.0,
    val mechanicalCharges: Double = 0.0,
    val otherCharges: Double = 0.0,
    val discount: Double = 0.0,
    val internalRemarks: String = "",
    val originalCreatedAt: Long = System.currentTimeMillis(),
    val itemsJson: String = "[]",
    val itemsCount: Int = 0,
    val grandTotal: Double = 0.0,
    val deletedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "vehicle_documents",
    indices = [
        Index(value = ["vehicleId"]),
        Index(value = ["category"])
    ]
)
data class VehicleDocument(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String,
    val registrationNumber: String = "",
    val category: String, // Original RC, Aadhaar Card, PAN Card, Insurance Policy, Other KYC
    val title: String,
    val documentNumber: String = "",
    val fileUri: String,
    val mimeType: String = "image/jpeg", // application/pdf or image/jpeg
    val fileName: String = "",
    val isWatermarked: Boolean = true,
    val notes: String = "",
    val uploadedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "used_car_parts",
    indices = [
        Index(value = ["vehicleId"]),
        Index(value = ["status"])
    ]
)
data class UsedCarPart(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleId: String,
    val registrationNumber: String = "",
    val makeAndModel: String = "",
    val partName: String,
    val partCode: String = "",
    val status: String = "PENDING", // PENDING, ORDERED, RECEIVED, INSTALLED
    val conditionGrade: String = "Good Working", // Good Working, Tested OK, Minor Repair Needed, Paint Required
    val photoUri: String = "",
    val vendorName: String = "",
    val vendorMobile: String = "",
    val agreedPrice: Double = 0.0,
    val estimatedNewPrice: Double = 0.0,
    val receivedDate: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

