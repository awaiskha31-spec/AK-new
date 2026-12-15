package com.example.cloud

import android.content.Context
import com.example.data.entity.*
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue

object FirestoreMappers {

    private fun DocumentSnapshot.str(key: String, default: String = ""): String =
        getString(key) ?: default

    private fun DocumentSnapshot.lng(key: String, default: Long = 0L): Long =
        (get(key) as? Number)?.toLong() ?: default

    private fun DocumentSnapshot.intVal(key: String, default: Int = 0): Int =
        (get(key) as? Number)?.toInt() ?: default

    private fun DocumentSnapshot.dbl(key: String, default: Double = 0.0): Double =
        (get(key) as? Number)?.toDouble() ?: default

    private fun DocumentSnapshot.flt(key: String, default: Float = 0f): Float =
        (get(key) as? Number)?.toFloat() ?: default

    private fun DocumentSnapshot.bool(key: String, default: Boolean = false): Boolean =
        getBoolean(key) ?: default

    private fun resolveMediaUri(context: Context, key: String, existingLocalUri: String, remoteUri: String, b64: String): String {
        if (existingLocalUri.isNotBlank() &&
            existingLocalUri == remoteUri &&
            isAccessibleLocalUri(context, existingLocalUri)
        ) {
            return existingLocalUri
        }
        if (b64.isNotBlank()) {
            SyncMediaCache.decodeToSyncedFile(context, key, b64)?.let { return it }
        }
        if (existingLocalUri.isNotBlank() && isAccessibleLocalUri(context, existingLocalUri)) {
            return existingLocalUri
        }
        return remoteUri
    }

    private fun isAccessibleLocalUri(context: Context, uriStr: String): Boolean {
        return runCatching {
            when {
                uriStr.startsWith("file://") -> {
                    val p = android.net.Uri.parse(uriStr).path ?: return false
                    java.io.File(p).exists()
                }
                uriStr.startsWith("/") -> java.io.File(uriStr).exists()
                uriStr.startsWith("content://") -> true
                else -> false
            }
        }.getOrDefault(false)
    }

    private fun withMeta(
        map: MutableMap<String, Any>,
        deviceId: String,
        uid: String,
        isCreate: Boolean
    ): Map<String, Any> {
        map["updatedByDeviceId"] = deviceId.take(100)
        map["updatedByUid"] = uid.take(128)
        if (isCreate) {
            map["createdAt"] = FieldValue.serverTimestamp()
        }
        map["updatedAt"] = FieldValue.serverTimestamp()
        return map
    }

    // --- 1. Vehicle ---
    fun vehicleToMap(context: Context, v: Vehicle, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "registrationNumber" to v.registrationNumber.ifBlank { "MH27-NEW" }.take(40),
            "make" to v.make.ifBlank { "Unknown" }.take(80),
            "model" to v.model.ifBlank { "Vehicle" }.take(100),
            "variant" to v.variant.take(100),
            "manufacturingYear" to v.manufacturingYear.coerceIn(1950, 2100),
            "registrationYear" to v.registrationYear.coerceIn(1950, 2100),
            "fuelType" to v.fuelType.take(40),
            "transmission" to v.transmission.take(40),
            "ownership" to v.ownership.take(40),
            "engineNumber" to v.engineNumber.take(60),
            "chassisNumber" to v.chassisNumber.take(60),
            "rcAvailable" to v.rcAvailable,
            "purchaseDate" to v.purchaseDate.take(60),
            "purchaseAmount" to v.purchaseAmount.coerceIn(0.0, 1_000_000_000.0),
            "sellerName" to v.sellerName.take(120),
            "sellerMobile" to v.sellerMobile.take(40),
            "vehicleLocation" to v.vehicleLocation.take(140),
            "vehicleCondition" to v.vehicleCondition.take(60),
            "arrivalDate" to v.arrivalDate.take(60),
            "expectedDeliveryDate" to v.expectedDeliveryDate.take(60),
            "repairStatus" to v.repairStatus.take(60),
            "notes" to v.notes.take(4000),
            "mainPhotoUri" to v.mainPhotoUri.take(500),
            "archived" to v.isArchived,
            "clientCreatedAt" to v.createdAt.coerceAtLeast(0L),
            "clientUpdatedAt" to v.updatedAt.coerceAtLeast(0L)
        )
        SyncMediaCache.encodeCompactThumbnail(context, v.mainPhotoUri)?.let {
            m["photoThumbnailB64"] = it
        }
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToVehicle(context: Context, doc: DocumentSnapshot, existing: Vehicle?): Vehicle {
        val b64 = doc.str("photoThumbnailB64")
        val remoteUri = doc.str("mainPhotoUri")
        val resolvedUri = resolveMediaUri(context, "veh_${doc.id}", existing?.mainPhotoUri.orEmpty(), remoteUri, b64)
        return Vehicle(
            id = doc.id,
            registrationNumber = doc.str("registrationNumber"),
            make = doc.str("make"),
            model = doc.str("model"),
            variant = doc.str("variant"),
            manufacturingYear = doc.intVal("manufacturingYear", 2023),
            registrationYear = doc.intVal("registrationYear", 2023),
            fuelType = doc.str("fuelType", "Diesel"),
            transmission = doc.str("transmission", "Manual"),
            ownership = doc.str("ownership", "1st Owner"),
            engineNumber = doc.str("engineNumber"),
            chassisNumber = doc.str("chassisNumber"),
            rcAvailable = doc.bool("rcAvailable", true),
            purchaseDate = doc.str("purchaseDate"),
            purchaseAmount = doc.dbl("purchaseAmount"),
            sellerName = doc.str("sellerName"),
            sellerMobile = doc.str("sellerMobile"),
            vehicleLocation = doc.str("vehicleLocation", "Amravati Yard"),
            vehicleCondition = doc.str("vehicleCondition", "Accidental"),
            arrivalDate = doc.str("arrivalDate"),
            expectedDeliveryDate = doc.str("expectedDeliveryDate"),
            repairStatus = doc.str("repairStatus", "Purchased"),
            notes = doc.str("notes"),
            mainPhotoUri = resolvedUri,
            isArchived = doc.bool("archived", false),
            createdAt = doc.lng("clientCreatedAt", System.currentTimeMillis()),
            updatedAt = doc.lng("clientUpdatedAt", System.currentTimeMillis())
        )
    }

    // --- 2. VehiclePhoto ---
    fun vehiclePhotoToMap(context: Context, p: VehiclePhoto, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "vehicleId" to p.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "category" to p.category.ifBlank { "Damage Photos" }.take(80),
            "photoUri" to p.photoUri.take(500),
            "caption" to p.caption.take(300),
            "uploadedAt" to p.uploadedAt.coerceAtLeast(0L)
        )
        SyncMediaCache.encodeCompactThumbnail(context, p.photoUri)?.let {
            m["photoThumbnailB64"] = it
        }
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToVehiclePhoto(context: Context, doc: DocumentSnapshot): VehiclePhoto? {
        val id = doc.id.toLongOrNull() ?: return null
        val b64 = doc.str("photoThumbnailB64")
        val resolved = resolveMediaUri(context, "vphoto_$id", "", doc.str("photoUri"), b64)
        return VehiclePhoto(
            id = id,
            vehicleId = doc.str("vehicleId"),
            category = doc.str("category", "Damage Photos"),
            photoUri = resolved,
            caption = doc.str("caption"),
            uploadedAt = doc.lng("uploadedAt", System.currentTimeMillis())
        )
    }

    // --- 3. OemPart ---
    fun oemPartToMap(context: Context, o: OemPart, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "vehicleMake" to o.vehicleMake.take(100),
            "vehicleModel" to o.vehicleModel.take(100),
            "variant" to o.variant.take(100),
            "partName" to o.partName.ifBlank { "Spare Part" }.take(200),
            "oemPartNumber" to o.oemPartNumber.take(100),
            "alternatePartNumber" to o.alternatePartNumber.take(100),
            "category" to o.category.take(100),
            "defaultPurchasePrice" to o.defaultPurchasePrice.coerceIn(0.0, 100_000_000.0),
            "defaultSellingPrice" to o.defaultSellingPrice.coerceIn(0.0, 100_000_000.0),
            "preferredSupplier" to o.preferredSupplier.take(120),
            "remarks" to o.remarks.take(1000),
            "imageUri" to o.imageUri.take(500),
            "stockQuantity" to o.stockQuantity.coerceIn(0, 1_000_000),
            "rackLocation" to o.rackLocation.take(100),
            "clientUpdatedAt" to o.updatedAt.coerceAtLeast(0L)
        )
        SyncMediaCache.encodeCompactThumbnail(context, o.imageUri)?.let {
            m["photoThumbnailB64"] = it
        }
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToOemPart(context: Context, doc: DocumentSnapshot): OemPart? {
        val id = doc.id.toLongOrNull() ?: return null
        val b64 = doc.str("photoThumbnailB64")
        val resolved = resolveMediaUri(context, "oem_$id", "", doc.str("imageUri"), b64)
        return OemPart(
            id = id,
            vehicleMake = doc.str("vehicleMake"),
            vehicleModel = doc.str("vehicleModel"),
            variant = doc.str("variant"),
            partName = doc.str("partName"),
            oemPartNumber = doc.str("oemPartNumber"),
            alternatePartNumber = doc.str("alternatePartNumber"),
            category = doc.str("category", "Other"),
            defaultPurchasePrice = doc.dbl("defaultPurchasePrice"),
            defaultSellingPrice = doc.dbl("defaultSellingPrice"),
            preferredSupplier = doc.str("preferredSupplier"),
            remarks = doc.str("remarks"),
            imageUri = resolved,
            stockQuantity = doc.intVal("stockQuantity"),
            rackLocation = doc.str("rackLocation"),
            updatedAt = doc.lng("clientUpdatedAt", System.currentTimeMillis())
        )
    }

    // --- 4. Estimate ---
    fun estimateToMap(e: Estimate, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "estimateNumber" to e.estimateNumber.ifBlank { e.id.ifBlank { "EST" } }.take(100),
            "vehicleId" to e.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "registrationNumber" to e.registrationNumber.ifBlank { "MH27" }.take(40),
            "makeAndModel" to e.makeAndModel.take(140),
            "variant" to e.variant.take(100),
            "customerName" to e.customerName.take(120),
            "customerMobile" to e.customerMobile.take(40),
            "estimateDate" to e.estimateDate.take(60),
            "estimateStatus" to e.estimateStatus.ifBlank { "Draft" }.take(40),
            "labourCharges" to e.labourCharges.coerceIn(0.0, 100_000_000.0),
            "dentingCharges" to e.dentingCharges.coerceIn(0.0, 100_000_000.0),
            "paintingCharges" to e.paintingCharges.coerceIn(0.0, 100_000_000.0),
            "mechanicalCharges" to e.mechanicalCharges.coerceIn(0.0, 100_000_000.0),
            "otherCharges" to e.otherCharges.coerceIn(0.0, 100_000_000.0),
            "discount" to e.discount.coerceIn(0.0, 100_000_000.0),
            "internalRemarks" to e.internalRemarks.take(4000),
            "clientCreatedAt" to e.createdAt.coerceAtLeast(0L)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToEstimate(doc: DocumentSnapshot): Estimate = Estimate(
        id = doc.id,
        estimateNumber = doc.str("estimateNumber"),
        vehicleId = doc.str("vehicleId"),
        registrationNumber = doc.str("registrationNumber"),
        makeAndModel = doc.str("makeAndModel"),
        variant = doc.str("variant"),
        customerName = doc.str("customerName"),
        customerMobile = doc.str("customerMobile"),
        estimateDate = doc.str("estimateDate"),
        estimateStatus = doc.str("estimateStatus", "Draft"),
        labourCharges = doc.dbl("labourCharges"),
        dentingCharges = doc.dbl("dentingCharges"),
        paintingCharges = doc.dbl("paintingCharges"),
        mechanicalCharges = doc.dbl("mechanicalCharges"),
        otherCharges = doc.dbl("otherCharges"),
        discount = doc.dbl("discount"),
        internalRemarks = doc.str("internalRemarks"),
        createdAt = doc.lng("clientCreatedAt", System.currentTimeMillis())
    )

    // --- 5. EstimateItem ---
    fun estimateItemToMap(item: EstimateItem, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "estimateId" to item.estimateId.ifBlank { "EST" }.take(120),
            "vehicleId" to item.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "partName" to item.partName.ifBlank { "Part" }.take(200),
            "oemNumber" to item.oemNumber.take(100),
            "quantity" to item.quantity.coerceIn(1, 100_000),
            "purchasePrice" to item.purchasePrice.coerceIn(0.0, 100_000_000.0),
            "sellingPrice" to item.sellingPrice.coerceIn(0.0, 100_000_000.0)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToEstimateItem(doc: DocumentSnapshot): EstimateItem? {
        val id = doc.id.toLongOrNull() ?: return null
        return EstimateItem(
            id = id,
            estimateId = doc.str("estimateId"),
            vehicleId = doc.str("vehicleId"),
            partName = doc.str("partName"),
            oemNumber = doc.str("oemNumber"),
            quantity = doc.intVal("quantity", 1),
            purchasePrice = doc.dbl("purchasePrice"),
            sellingPrice = doc.dbl("sellingPrice")
        )
    }

    // --- 6. VehiclePartRequirement ---
    fun requirementToMap(r: VehiclePartRequirement, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "vehicleId" to r.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "registrationNumber" to r.registrationNumber.ifBlank { "MH27" }.take(40),
            "makeAndModel" to r.makeAndModel.take(140),
            "estimateNumber" to r.estimateNumber.take(100),
            "partName" to r.partName.ifBlank { "Spare Part" }.take(200),
            "oemNumber" to r.oemNumber.take(100),
            "requiredQuantity" to r.requiredQuantity.coerceIn(1, 100_000),
            "orderedQuantity" to r.orderedQuantity.coerceIn(0, 100_000),
            "receivedQuantity" to r.receivedQuantity.coerceIn(0, 100_000),
            "installedQuantity" to r.installedQuantity.coerceIn(0, 100_000),
            "returnedQuantity" to r.returnedQuantity.coerceIn(0, 100_000),
            "purchasePrice" to r.purchasePrice.coerceIn(0.0, 100_000_000.0),
            "sellingPrice" to r.sellingPrice.coerceIn(0.0, 100_000_000.0),
            "preferredSupplier" to r.preferredSupplier.take(120),
            "priority" to r.priority.ifBlank { "Normal" }.take(40),
            "status" to r.status.ifBlank { "PENDING" }.take(40),
            "requirementDate" to r.requirementDate.take(60),
            "notes" to r.notes.take(2000),
            "clientCreatedAt" to r.createdAt.coerceAtLeast(0L)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToRequirement(doc: DocumentSnapshot): VehiclePartRequirement? {
        val id = doc.id.toLongOrNull() ?: return null
        return VehiclePartRequirement(
            id = id,
            vehicleId = doc.str("vehicleId"),
            registrationNumber = doc.str("registrationNumber"),
            makeAndModel = doc.str("makeAndModel"),
            estimateNumber = doc.str("estimateNumber"),
            partName = doc.str("partName"),
            oemNumber = doc.str("oemNumber"),
            requiredQuantity = doc.intVal("requiredQuantity", 1),
            orderedQuantity = doc.intVal("orderedQuantity"),
            receivedQuantity = doc.intVal("receivedQuantity"),
            installedQuantity = doc.intVal("installedQuantity"),
            returnedQuantity = doc.intVal("returnedQuantity"),
            purchasePrice = doc.dbl("purchasePrice"),
            sellingPrice = doc.dbl("sellingPrice"),
            preferredSupplier = doc.str("preferredSupplier"),
            priority = doc.str("priority", "Normal"),
            status = doc.str("status", "PENDING"),
            requirementDate = doc.str("requirementDate"),
            notes = doc.str("notes"),
            createdAt = doc.lng("clientCreatedAt", System.currentTimeMillis())
        )
    }

    // --- 7. PartReceivingLog ---
    fun receivingLogToMap(context: Context, l: PartReceivingLog, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "requirementId" to l.requirementId.coerceAtLeast(0L),
            "vehicleId" to l.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "registrationNumber" to l.registrationNumber.take(40),
            "partName" to l.partName.ifBlank { "Part" }.take(200),
            "oemNumber" to l.oemNumber.take(100),
            "supplier" to l.supplier.take(120),
            "invoiceNumber" to l.invoiceNumber.take(100),
            "invoiceDate" to l.invoiceDate.take(60),
            "actualReceivedDate" to l.actualReceivedDate.take(60),
            "receivedQuantity" to l.receivedQuantity.coerceIn(1, 100_000),
            "purchasePrice" to l.purchasePrice.coerceIn(0.0, 100_000_000.0),
            "partCondition" to l.partCondition.take(60),
            "receivedBy" to l.receivedBy.take(120),
            "remarks" to l.remarks.take(1000),
            "photoUri" to l.photoUri.take(500),
            "clientCreatedAt" to l.createdAt.coerceAtLeast(0L)
        )
        SyncMediaCache.encodeCompactThumbnail(context, l.photoUri)?.let {
            m["photoThumbnailB64"] = it
        }
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToReceivingLog(context: Context, doc: DocumentSnapshot): PartReceivingLog? {
        val id = doc.id.toLongOrNull() ?: return null
        val b64 = doc.str("photoThumbnailB64")
        val resolved = resolveMediaUri(context, "rlog_$id", "", doc.str("photoUri"), b64)
        return PartReceivingLog(
            id = id,
            requirementId = doc.lng("requirementId"),
            vehicleId = doc.str("vehicleId"),
            registrationNumber = doc.str("registrationNumber"),
            partName = doc.str("partName"),
            oemNumber = doc.str("oemNumber"),
            supplier = doc.str("supplier"),
            invoiceNumber = doc.str("invoiceNumber"),
            invoiceDate = doc.str("invoiceDate"),
            actualReceivedDate = doc.str("actualReceivedDate"),
            receivedQuantity = doc.intVal("receivedQuantity", 1),
            purchasePrice = doc.dbl("purchasePrice"),
            partCondition = doc.str("partCondition", "Good"),
            receivedBy = doc.str("receivedBy", "AK MOTORS AMRAVATI"),
            remarks = doc.str("remarks"),
            photoUri = resolved,
            createdAt = doc.lng("clientCreatedAt", System.currentTimeMillis())
        )
    }

    // --- 8. Supplier ---
    fun supplierToMap(s: Supplier, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "name" to s.name.ifBlank { "Supplier" }.take(140),
            "contactPerson" to s.contactPerson.take(120),
            "mobileNumber" to s.mobileNumber.take(40),
            "whatsAppNumber" to s.whatsAppNumber.take(40),
            "address" to s.address.take(300),
            "gstNumber" to s.gstNumber.take(40),
            "email" to s.email.take(160),
            "partsSupplied" to s.partsSupplied.take(300),
            "rating" to s.rating.coerceIn(0f, 5f)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToSupplier(doc: DocumentSnapshot): Supplier? {
        val id = doc.id.toLongOrNull() ?: return null
        return Supplier(
            id = id,
            name = doc.str("name"),
            contactPerson = doc.str("contactPerson"),
            mobileNumber = doc.str("mobileNumber"),
            whatsAppNumber = doc.str("whatsAppNumber"),
            address = doc.str("address", "Amravati"),
            gstNumber = doc.str("gstNumber"),
            email = doc.str("email"),
            partsSupplied = doc.str("partsSupplied", "OEM Body & Mechanical"),
            rating = doc.flt("rating", 5.0f)
        )
    }

    // --- 9. PurchaseOrder ---
    fun purchaseOrderToMap(po: PurchaseOrder, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "poNumber" to po.poNumber.ifBlank { po.id }.take(100),
            "supplierId" to po.supplierId.coerceAtLeast(0L),
            "supplierName" to po.supplierName.ifBlank { "Supplier" }.take(140),
            "orderDate" to po.orderDate.ifBlank { "Today" }.take(60),
            "expectedDeliveryDate" to po.expectedDeliveryDate.take(60),
            "totalAmount" to po.totalAmount.coerceIn(0.0, 1_000_000_000.0),
            "status" to po.status.ifBlank { "Placed" }.take(40),
            "invoiceNumber" to po.invoiceNumber.take(100),
            "paymentStatus" to po.paymentStatus.take(40),
            "notes" to po.notes.take(2000),
            "clientCreatedAt" to po.createdAt.coerceAtLeast(0L)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToPurchaseOrder(doc: DocumentSnapshot): PurchaseOrder = PurchaseOrder(
        id = doc.id,
        poNumber = doc.str("poNumber"),
        supplierId = doc.lng("supplierId"),
        supplierName = doc.str("supplierName"),
        orderDate = doc.str("orderDate"),
        expectedDeliveryDate = doc.str("expectedDeliveryDate"),
        totalAmount = doc.dbl("totalAmount"),
        status = doc.str("status", "Placed"),
        invoiceNumber = doc.str("invoiceNumber"),
        paymentStatus = doc.str("paymentStatus", "Unpaid"),
        notes = doc.str("notes"),
        createdAt = doc.lng("clientCreatedAt", System.currentTimeMillis())
    )

    // --- 10. PurchaseOrderItem ---
    fun poItemToMap(item: PurchaseOrderItem, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "poId" to item.poId.ifBlank { "PO" }.take(120),
            "vehicleId" to item.vehicleId.take(100),
            "vehicleNumber" to item.vehicleNumber.take(40),
            "makeAndModel" to item.makeAndModel.take(140),
            "partName" to item.partName.ifBlank { "Part" }.take(200),
            "oemNumber" to item.oemNumber.take(100),
            "quantity" to item.quantity.coerceIn(1, 100_000),
            "receivedQuantity" to item.receivedQuantity.coerceIn(0, 100_000),
            "purchasePrice" to item.purchasePrice.coerceIn(0.0, 100_000_000.0)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToPoItem(doc: DocumentSnapshot): PurchaseOrderItem? {
        val id = doc.id.toLongOrNull() ?: return null
        return PurchaseOrderItem(
            id = id,
            poId = doc.str("poId"),
            vehicleId = doc.str("vehicleId"),
            vehicleNumber = doc.str("vehicleNumber"),
            makeAndModel = doc.str("makeAndModel"),
            partName = doc.str("partName"),
            oemNumber = doc.str("oemNumber"),
            quantity = doc.intVal("quantity", 1),
            receivedQuantity = doc.intVal("receivedQuantity"),
            purchasePrice = doc.dbl("purchasePrice")
        )
    }

    // --- 11. Expense ---
    fun expenseToMap(context: Context, e: Expense, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "title" to e.title.ifBlank { "Expense" }.take(200),
            "category" to e.category.ifBlank { "Other" }.take(80),
            "amount" to e.amount.coerceIn(0.0, 1_000_000_000.0),
            "date" to e.date.ifBlank { "Today" }.take(60),
            "paymentMode" to e.paymentMode.take(40),
            "remarks" to e.remarks.take(1500),
            "receiptPhotoUri" to e.receiptPhotoUri.take(500),
            "clientCreatedAt" to e.createdAt.coerceAtLeast(0L)
        )
        e.vehicleId?.takeIf { it.isNotBlank() }?.let { m["vehicleId"] = it.take(100) }
        e.vehicleRegistration?.takeIf { it.isNotBlank() }?.let { m["vehicleRegistration"] = it.take(40) }
        SyncMediaCache.encodeCompactThumbnail(context, e.receiptPhotoUri)?.let {
            m["photoThumbnailB64"] = it
        }
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToExpense(context: Context, doc: DocumentSnapshot): Expense? {
        val id = doc.id.toLongOrNull() ?: return null
        val b64 = doc.str("photoThumbnailB64")
        val resolved = resolveMediaUri(context, "exp_$id", "", doc.str("receiptPhotoUri"), b64)
        return Expense(
            id = id,
            vehicleId = doc.getString("vehicleId")?.takeIf { it.isNotBlank() },
            vehicleRegistration = doc.getString("vehicleRegistration")?.takeIf { it.isNotBlank() },
            title = doc.str("title"),
            category = doc.str("category", "Other"),
            amount = doc.dbl("amount"),
            date = doc.str("date"),
            paymentMode = doc.str("paymentMode", "Cash"),
            remarks = doc.str("remarks"),
            receiptPhotoUri = resolved,
            createdAt = doc.lng("clientCreatedAt", System.currentTimeMillis())
        )
    }

    // --- 12. CustomerPayment ---
    fun paymentToMap(p: CustomerPayment, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "vehicleId" to p.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "vehicleRegistration" to p.vehicleRegistration.take(40),
            "amount" to p.amount.coerceIn(0.0, 1_000_000_000.0),
            "date" to p.date.ifBlank { "Today" }.take(60),
            "paymentMode" to p.paymentMode.take(40),
            "receiptNumber" to p.receiptNumber.take(100),
            "notes" to p.notes.take(1500),
            "clientCreatedAt" to p.createdAt.coerceAtLeast(0L)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToPayment(doc: DocumentSnapshot): CustomerPayment? {
        val id = doc.id.toLongOrNull() ?: return null
        return CustomerPayment(
            id = id,
            vehicleId = doc.str("vehicleId"),
            vehicleRegistration = doc.str("vehicleRegistration"),
            amount = doc.dbl("amount"),
            date = doc.str("date"),
            paymentMode = doc.str("paymentMode", "UPI"),
            receiptNumber = doc.str("receiptNumber"),
            notes = doc.str("notes"),
            createdAt = doc.lng("clientCreatedAt", System.currentTimeMillis())
        )
    }

    // --- 13. PartReturn ---
    fun partReturnToMap(r: PartReturn, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "requirementId" to r.requirementId.coerceAtLeast(0L),
            "vehicleId" to r.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "partName" to r.partName.ifBlank { "Part" }.take(200),
            "oemNumber" to r.oemNumber.take(100),
            "supplier" to r.supplier.take(120),
            "returnQuantity" to r.returnQuantity.coerceIn(1, 100_000),
            "returnDate" to r.returnDate.ifBlank { "Today" }.take(60),
            "reason" to r.reason.take(120),
            "refundAmount" to r.refundAmount.coerceIn(0.0, 100_000_000.0),
            "replacementDetails" to r.replacementDetails.take(500),
            "remarks" to r.remarks.take(1000),
            "clientCreatedAt" to r.createdAt.coerceAtLeast(0L)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToPartReturn(doc: DocumentSnapshot): PartReturn? {
        val id = doc.id.toLongOrNull() ?: return null
        return PartReturn(
            id = id,
            requirementId = doc.lng("requirementId"),
            vehicleId = doc.str("vehicleId"),
            partName = doc.str("partName"),
            oemNumber = doc.str("oemNumber"),
            supplier = doc.str("supplier"),
            returnQuantity = doc.intVal("returnQuantity", 1),
            returnDate = doc.str("returnDate"),
            reason = doc.str("reason", "Damaged Part"),
            refundAmount = doc.dbl("refundAmount"),
            replacementDetails = doc.str("replacementDetails"),
            remarks = doc.str("remarks"),
            createdAt = doc.lng("clientCreatedAt", System.currentTimeMillis())
        )
    }

    // --- 14. UploadedPartsBatch ---
    fun uploadedBatchToMap(b: UploadedPartsBatch, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "estimateId" to b.estimateId.ifBlank { "EST" }.take(120),
            "vehicleId" to b.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "fileName" to b.fileName.ifBlank { "upload" }.take(200),
            "fileFormat" to b.fileFormat.ifBlank { "PDF" }.take(40),
            "itemCount" to b.itemCount.coerceIn(0, 100_000),
            "uploadedAt" to b.uploadedAt.coerceAtLeast(0L)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToUploadedBatch(doc: DocumentSnapshot): UploadedPartsBatch? {
        val id = doc.id.toLongOrNull() ?: return null
        return UploadedPartsBatch(
            id = id,
            estimateId = doc.str("estimateId"),
            vehicleId = doc.str("vehicleId"),
            fileName = doc.str("fileName"),
            fileFormat = doc.str("fileFormat", "PDF"),
            itemCount = doc.intVal("itemCount"),
            uploadedAt = doc.lng("uploadedAt", System.currentTimeMillis())
        )
    }

    // --- 15. UploadedPartEntry ---
    fun uploadedEntryToMap(e: UploadedPartEntry, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "batchId" to e.batchId.coerceAtLeast(0L),
            "estimateId" to e.estimateId.ifBlank { "EST" }.take(120),
            "partName" to e.partName.ifBlank { "Part" }.take(200),
            "oemNumber" to e.oemNumber.take(100),
            "quantity" to e.quantity.coerceIn(1, 100_000),
            "rate" to e.rate.coerceIn(0.0, 100_000_000.0)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToUploadedEntry(doc: DocumentSnapshot): UploadedPartEntry? {
        val id = doc.id.toLongOrNull() ?: return null
        return UploadedPartEntry(
            id = id,
            batchId = doc.lng("batchId"),
            estimateId = doc.str("estimateId"),
            partName = doc.str("partName"),
            oemNumber = doc.str("oemNumber"),
            quantity = doc.intVal("quantity", 1),
            rate = doc.dbl("rate")
        )
    }

    // --- 16. InventoryStockItem ---
    fun inventoryToMap(context: Context, item: InventoryStockItem, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "companyMake" to item.companyMake.take(100),
            "vehicleModel" to item.vehicleModel.take(100),
            "partName" to item.partName.ifBlank { "Stock Item" }.take(200),
            "oemPartNumber" to item.oemPartNumber.take(100),
            "price" to item.price.coerceIn(0.0, 100_000_000.0),
            "stockQuantity" to item.stockQuantity.coerceIn(0, 1_000_000),
            "minStockAlert" to item.minStockAlert.coerceIn(0, 100_000),
            "location" to item.location.take(120),
            "photoUri" to item.photoUri.take(500),
            "notes" to item.notes.take(1000),
            "clientUpdatedAt" to item.updatedAt.coerceAtLeast(0L)
        )
        SyncMediaCache.encodeCompactThumbnail(context, item.photoUri)?.let {
            m["photoThumbnailB64"] = it
        }
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToInventory(context: Context, doc: DocumentSnapshot): InventoryStockItem? {
        val id = doc.id.toLongOrNull() ?: return null
        val b64 = doc.str("photoThumbnailB64")
        val resolved = resolveMediaUri(context, "inv_$id", "", doc.str("photoUri"), b64)
        return InventoryStockItem(
            id = id,
            companyMake = doc.str("companyMake"),
            vehicleModel = doc.str("vehicleModel"),
            partName = doc.str("partName"),
            oemPartNumber = doc.str("oemPartNumber"),
            price = doc.dbl("price"),
            stockQuantity = doc.intVal("stockQuantity"),
            minStockAlert = doc.intVal("minStockAlert", 2),
            location = doc.str("location"),
            photoUri = resolved,
            notes = doc.str("notes"),
            updatedAt = doc.lng("clientUpdatedAt", System.currentTimeMillis())
        )
    }

    // --- 17. DeletedVehicleRecord ---
    fun deletedVehicleToMap(context: Context, r: DeletedVehicleRecord, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "vehicleId" to r.vehicleId.ifBlank { "DEL-${r.archiveId}" }.take(100),
            "registrationNumber" to r.registrationNumber.ifBlank { "MH27" }.take(40),
            "make" to r.make.take(80),
            "model" to r.model.take(100),
            "variant" to r.variant.take(100),
            "manufacturingYear" to r.manufacturingYear.coerceIn(1950, 2100),
            "registrationYear" to r.registrationYear.coerceIn(1950, 2100),
            "fuelType" to r.fuelType.take(40),
            "transmission" to r.transmission.take(40),
            "ownership" to r.ownership.take(40),
            "engineNumber" to r.engineNumber.take(60),
            "chassisNumber" to r.chassisNumber.take(60),
            "rcAvailable" to r.rcAvailable,
            "purchaseDate" to r.purchaseDate.take(60),
            "purchaseAmount" to r.purchaseAmount.coerceIn(0.0, 1_000_000_000.0),
            "sellerName" to r.sellerName.take(120),
            "sellerMobile" to r.sellerMobile.take(40),
            "vehicleLocation" to r.vehicleLocation.take(140),
            "vehicleCondition" to r.vehicleCondition.take(60),
            "arrivalDate" to r.arrivalDate.take(60),
            "expectedDeliveryDate" to r.expectedDeliveryDate.take(60),
            "repairStatus" to r.repairStatus.take(60),
            "notes" to r.notes.take(4000),
            "mainPhotoUri" to r.mainPhotoUri.take(500),
            "deletedAt" to r.deletedAt.coerceAtLeast(0L)
        )
        SyncMediaCache.encodeCompactThumbnail(context, r.mainPhotoUri)?.let {
            m["photoThumbnailB64"] = it
        }
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToDeletedVehicle(context: Context, doc: DocumentSnapshot): DeletedVehicleRecord? {
        val id = doc.id.toLongOrNull() ?: return null
        val b64 = doc.str("photoThumbnailB64")
        val resolved = resolveMediaUri(context, "delv_$id", "", doc.str("mainPhotoUri"), b64)
        return DeletedVehicleRecord(
            archiveId = id,
            vehicleId = doc.str("vehicleId"),
            registrationNumber = doc.str("registrationNumber"),
            make = doc.str("make"),
            model = doc.str("model"),
            variant = doc.str("variant"),
            manufacturingYear = doc.intVal("manufacturingYear", 2023),
            registrationYear = doc.intVal("registrationYear", 2023),
            fuelType = doc.str("fuelType", "Diesel"),
            transmission = doc.str("transmission", "Manual"),
            ownership = doc.str("ownership", "1st Owner"),
            engineNumber = doc.str("engineNumber"),
            chassisNumber = doc.str("chassisNumber"),
            rcAvailable = doc.bool("rcAvailable", true),
            purchaseDate = doc.str("purchaseDate"),
            purchaseAmount = doc.dbl("purchaseAmount"),
            sellerName = doc.str("sellerName"),
            sellerMobile = doc.str("sellerMobile"),
            vehicleLocation = doc.str("vehicleLocation", "Amravati Yard"),
            vehicleCondition = doc.str("vehicleCondition", "Accidental"),
            arrivalDate = doc.str("arrivalDate"),
            expectedDeliveryDate = doc.str("expectedDeliveryDate"),
            repairStatus = doc.str("repairStatus", "Purchased"),
            notes = doc.str("notes"),
            mainPhotoUri = resolved,
            deletedAt = doc.lng("deletedAt", System.currentTimeMillis())
        )
    }

    // --- 18. DeletedPartRecord ---
    fun deletedPartToMap(context: Context, r: DeletedPartRecord, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "sourceType" to r.sourceType.ifBlank { "REQUIREMENT" }.take(40),
            "companyMake" to r.companyMake.take(100),
            "vehicleModel" to r.vehicleModel.take(100),
            "vehicleId" to r.vehicleId.take(100),
            "registrationNumber" to r.registrationNumber.take(40),
            "estimateNumber" to r.estimateNumber.take(100),
            "partName" to r.partName.ifBlank { "Part" }.take(200),
            "oemPartNumber" to r.oemPartNumber.take(100),
            "category" to r.category.take(80),
            "quantity" to r.quantity.coerceIn(0, 100_000),
            "purchasePrice" to r.purchasePrice.coerceIn(0.0, 100_000_000.0),
            "sellingPrice" to r.sellingPrice.coerceIn(0.0, 100_000_000.0),
            "location" to r.location.take(120),
            "supplier" to r.supplier.take(120),
            "photoUri" to r.photoUri.take(500),
            "notes" to r.notes.take(2000),
            "deletedAt" to r.deletedAt.coerceAtLeast(0L)
        )
        SyncMediaCache.encodeCompactThumbnail(context, r.photoUri)?.let {
            m["photoThumbnailB64"] = it
        }
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToDeletedPart(context: Context, doc: DocumentSnapshot): DeletedPartRecord? {
        val id = doc.id.toLongOrNull() ?: return null
        val b64 = doc.str("photoThumbnailB64")
        val resolved = resolveMediaUri(context, "delp_$id", "", doc.str("photoUri"), b64)
        return DeletedPartRecord(
            archiveId = id,
            sourceType = doc.str("sourceType", "REQUIREMENT"),
            companyMake = doc.str("companyMake"),
            vehicleModel = doc.str("vehicleModel"),
            vehicleId = doc.str("vehicleId"),
            registrationNumber = doc.str("registrationNumber"),
            estimateNumber = doc.str("estimateNumber"),
            partName = doc.str("partName"),
            oemPartNumber = doc.str("oemPartNumber"),
            category = doc.str("category", "Other"),
            quantity = doc.intVal("quantity", 1),
            purchasePrice = doc.dbl("purchasePrice"),
            sellingPrice = doc.dbl("sellingPrice"),
            location = doc.str("location"),
            supplier = doc.str("supplier"),
            photoUri = resolved,
            notes = doc.str("notes"),
            deletedAt = doc.lng("deletedAt", System.currentTimeMillis())
        )
    }

    // --- 19. DeletedEstimateRecord ---
    fun deletedEstimateToMap(r: DeletedEstimateRecord, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "estimateId" to r.estimateId.ifBlank { "EST-${r.archiveId}" }.take(120),
            "estimateNumber" to r.estimateNumber.ifBlank { "EST" }.take(100),
            "vehicleId" to r.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "registrationNumber" to r.registrationNumber.take(40),
            "makeAndModel" to r.makeAndModel.take(140),
            "variant" to r.variant.take(100),
            "customerName" to r.customerName.take(120),
            "customerMobile" to r.customerMobile.take(40),
            "estimateDate" to r.estimateDate.take(60),
            "estimateStatus" to r.estimateStatus.take(40),
            "labourCharges" to r.labourCharges.coerceIn(0.0, 100_000_000.0),
            "dentingCharges" to r.dentingCharges.coerceIn(0.0, 100_000_000.0),
            "paintingCharges" to r.paintingCharges.coerceIn(0.0, 100_000_000.0),
            "mechanicalCharges" to r.mechanicalCharges.coerceIn(0.0, 100_000_000.0),
            "otherCharges" to r.otherCharges.coerceIn(0.0, 100_000_000.0),
            "discount" to r.discount.coerceIn(0.0, 100_000_000.0),
            "internalRemarks" to r.internalRemarks.take(4000),
            "originalCreatedAt" to r.originalCreatedAt.coerceAtLeast(0L),
            "itemsJson" to r.itemsJson.take(150_000),
            "itemsCount" to r.itemsCount.coerceIn(0, 10_000),
            "grandTotal" to r.grandTotal.coerceIn(0.0, 1_000_000_000.0),
            "deletedAt" to r.deletedAt.coerceAtLeast(0L)
        )
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToDeletedEstimate(doc: DocumentSnapshot): DeletedEstimateRecord? {
        val id = doc.id.toLongOrNull() ?: return null
        return DeletedEstimateRecord(
            archiveId = id,
            estimateId = doc.str("estimateId"),
            estimateNumber = doc.str("estimateNumber"),
            vehicleId = doc.str("vehicleId"),
            registrationNumber = doc.str("registrationNumber"),
            makeAndModel = doc.str("makeAndModel"),
            variant = doc.str("variant"),
            customerName = doc.str("customerName"),
            customerMobile = doc.str("customerMobile"),
            estimateDate = doc.str("estimateDate"),
            estimateStatus = doc.str("estimateStatus", "Draft"),
            labourCharges = doc.dbl("labourCharges"),
            dentingCharges = doc.dbl("dentingCharges"),
            paintingCharges = doc.dbl("paintingCharges"),
            mechanicalCharges = doc.dbl("mechanicalCharges"),
            otherCharges = doc.dbl("otherCharges"),
            discount = doc.dbl("discount"),
            internalRemarks = doc.str("internalRemarks"),
            originalCreatedAt = doc.lng("originalCreatedAt", System.currentTimeMillis()),
            itemsJson = doc.str("itemsJson", "[]"),
            itemsCount = doc.intVal("itemsCount"),
            grandTotal = doc.dbl("grandTotal"),
            deletedAt = doc.lng("deletedAt", System.currentTimeMillis())
        )
    }

    // --- 20. VehicleDocument ---
    fun vehicleDocumentToMap(context: Context, d: VehicleDocument, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "vehicleId" to d.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "registrationNumber" to d.registrationNumber.take(40),
            "category" to d.category.ifBlank { "Other KYC" }.take(80),
            "title" to d.title.ifBlank { "Document" }.take(160),
            "documentNumber" to d.documentNumber.take(80),
            "fileUri" to d.fileUri.take(500),
            "mimeType" to d.mimeType.take(100),
            "fileName" to d.fileName.take(200),
            "watermarked" to d.isWatermarked,
            "notes" to d.notes.take(1000),
            "uploadedAt" to d.uploadedAt.coerceAtLeast(0L),
            "clientUpdatedAt" to d.updatedAt.coerceAtLeast(0L)
        )
        SyncMediaCache.encodeCompactThumbnail(context, d.fileUri)?.let {
            m["fileThumbnailB64"] = it
        }
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToVehicleDocument(context: Context, doc: DocumentSnapshot): VehicleDocument? {
        val id = doc.id.toLongOrNull() ?: return null
        val b64 = doc.str("fileThumbnailB64")
        val resolved = resolveMediaUri(context, "vdoc_$id", "", doc.str("fileUri"), b64)
        return VehicleDocument(
            id = id,
            vehicleId = doc.str("vehicleId"),
            registrationNumber = doc.str("registrationNumber"),
            category = doc.str("category", "Other KYC"),
            title = doc.str("title"),
            documentNumber = doc.str("documentNumber"),
            fileUri = resolved,
            mimeType = doc.str("mimeType", "image/jpeg"),
            fileName = doc.str("fileName"),
            isWatermarked = doc.bool("watermarked", true),
            notes = doc.str("notes"),
            uploadedAt = doc.lng("uploadedAt", System.currentTimeMillis()),
            updatedAt = doc.lng("clientUpdatedAt", System.currentTimeMillis())
        )
    }

    // --- 21. UsedCarPart ---
    fun usedCarPartToMap(context: Context, u: UsedCarPart, deviceId: String, uid: String, isCreate: Boolean): Map<String, Any> {
        val m = mutableMapOf<String, Any>(
            "vehicleId" to u.vehicleId.ifBlank { "WORKSHOP" }.take(100),
            "registrationNumber" to u.registrationNumber.take(40),
            "makeAndModel" to u.makeAndModel.take(140),
            "partName" to u.partName.ifBlank { "Used Part" }.take(200),
            "partCode" to u.partCode.take(100),
            "status" to u.status.ifBlank { "PENDING" }.take(40),
            "conditionGrade" to u.conditionGrade.take(80),
            "photoUri" to u.photoUri.take(500),
            "vendorName" to u.vendorName.take(120),
            "vendorMobile" to u.vendorMobile.take(40),
            "agreedPrice" to u.agreedPrice.coerceIn(0.0, 100_000_000.0),
            "estimatedNewPrice" to u.estimatedNewPrice.coerceIn(0.0, 100_000_000.0),
            "receivedDate" to u.receivedDate.take(60),
            "notes" to u.notes.take(2000),
            "clientCreatedAt" to u.createdAt.coerceAtLeast(0L),
            "clientUpdatedAt" to u.updatedAt.coerceAtLeast(0L)
        )
        SyncMediaCache.encodeCompactThumbnail(context, u.photoUri)?.let {
            m["photoThumbnailB64"] = it
        }
        return withMeta(m, deviceId, uid, isCreate)
    }

    fun docToUsedCarPart(context: Context, doc: DocumentSnapshot): UsedCarPart? {
        val id = doc.id.toLongOrNull() ?: return null
        val b64 = doc.str("photoThumbnailB64")
        val resolved = resolveMediaUri(context, "used_$id", "", doc.str("photoUri"), b64)
        return UsedCarPart(
            id = id,
            vehicleId = doc.str("vehicleId"),
            registrationNumber = doc.str("registrationNumber"),
            makeAndModel = doc.str("makeAndModel"),
            partName = doc.str("partName"),
            partCode = doc.str("partCode"),
            status = doc.str("status", "PENDING"),
            conditionGrade = doc.str("conditionGrade", "Good Working"),
            photoUri = resolved,
            vendorName = doc.str("vendorName"),
            vendorMobile = doc.str("vendorMobile"),
            agreedPrice = doc.dbl("agreedPrice"),
            estimatedNewPrice = doc.dbl("estimatedNewPrice"),
            receivedDate = doc.str("receivedDate"),
            notes = doc.str("notes"),
            createdAt = doc.lng("clientCreatedAt", System.currentTimeMillis()),
            updatedAt = doc.lng("clientUpdatedAt", System.currentTimeMillis())
        )
    }
}
