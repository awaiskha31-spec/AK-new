package com.example.util

import com.example.data.entity.OemPart
import com.example.data.entity.PurchaseOrder
import com.example.data.entity.PurchaseOrderItem
import com.example.data.entity.Supplier
import com.example.data.entity.VehiclePartRequirement
import com.example.pdf.PdfGenerator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SplitPoLineDraft(
    val requirementId: Long,
    val vehicleId: String,
    val vehicleNumber: String,
    val makeAndModel: String,
    val partName: String,
    val oemNumber: String,
    val pendingQuantity: Int,
    val purchasePrice: Double,
    val priority: String,
    val currentStatus: String
) {
    val lineTotal: Double
        get() = pendingQuantity * purchasePrice
}

data class SplitPoSupplierGroup(
    val groupKey: String,
    val supplierId: Long = 0L,
    val supplierName: String,
    val supplierPhone: String = "",
    val isUnassigned: Boolean = false,
    val lines: List<SplitPoLineDraft>
) {
    val vorCount: Int get() = lines.count { it.priority.equals("VOR", ignoreCase = true) }
    val urgentCount: Int get() = lines.count { it.priority.equals("Urgent", ignoreCase = true) }
    val vehicleCount: Int get() = lines.map { it.vehicleId }.distinct().size
    val totalUnits: Int get() = lines.sumOf { it.pendingQuantity }
    val totalAmount: Double get() = lines.sumOf { it.lineTotal }
}

data class CreatedSplitPoSummary(
    val createdPos: List<PurchaseOrder>,
    val updatedRequirementsCount: Int
)

object SplitPurchaseOrderHelper {

    const val UNASSIGNED_SUPPLIER_LABEL = "Unassigned Supplier"

    private val PLACEHOLDER_OEMS = setOf(
        "", "N/A", "NA", "NONE", "MANUAL", "UPLOADED", "OEM GENUINE",
        "OEM-MANUAL", "STOCK-ITEM", "OEM-RESTORED", "STOCK-RESTORED"
    )

    fun isPendingForPo(
        req: VehiclePartRequirement,
        excludeAlreadyOrdered: Boolean
    ): Boolean {
        val unreceived = req.receivedQuantity < req.requiredQuantity
        val isPendingStatus = unreceived || req.status.equals("PENDING", ignoreCase = true) ||
            req.status.equals("ORDERED", ignoreCase = true)
        if (!isPendingStatus) return false
        return if (excludeAlreadyOrdered) {
            req.orderedQuantity == 0 && !req.status.equals("ORDERED", ignoreCase = true)
        } else {
            true
        }
    }

    fun buildSupplierGroups(
        requirements: List<VehiclePartRequirement>,
        suppliers: List<Supplier> = emptyList(),
        oemParts: List<OemPart> = emptyList(),
        excludeAlreadyOrdered: Boolean = false,
        defaultSupplierOverride: String = ""
    ): List<SplitPoSupplierGroup> {
        val pendingReqs = requirements.filter { isPendingForPo(it, excludeAlreadyOrdered) }
        if (pendingReqs.isEmpty()) return emptyList()

        val sortedReqs = PdfGenerator.sortRequirementsVorFirst(pendingReqs)

        val oemByNumber = mutableMapOf<String, OemPart>()
        val oemByName = mutableMapOf<String, OemPart>()
        oemParts.forEach { part ->
            val cleanOem = part.oemPartNumber.trim().uppercase()
            if (cleanOem !in PLACEHOLDER_OEMS) {
                oemByNumber.putIfAbsent(cleanOem, part)
            }
            val cleanAlt = part.alternatePartNumber.trim().uppercase()
            if (cleanAlt !in PLACEHOLDER_OEMS) {
                oemByNumber.putIfAbsent(cleanAlt, part)
            }
            val cleanName = part.partName.trim().lowercase()
            if (cleanName.isNotEmpty()) {
                oemByName.putIfAbsent(cleanName, part)
            }
        }

        val supplierByKey = suppliers.associateBy { it.name.trim().lowercase() }

        val grouped = linkedMapOf<String, MutableList<Pair<String, SplitPoLineDraft>>>()
        val fallbackSupplier = defaultSupplierOverride.trim()

        sortedReqs.forEach { req ->
            val oemKey = req.oemNumber.trim().uppercase()
            val oemMatch = (if (oemKey !in PLACEHOLDER_OEMS) oemByNumber[oemKey] else null)
                ?: oemByName[req.partName.trim().lowercase()]

            val rawSupplier = req.preferredSupplier.trim()
                .ifBlank { oemMatch?.preferredSupplier?.trim().orEmpty() }
                .ifBlank { fallbackSupplier }
                .ifBlank { UNASSIGNED_SUPPLIER_LABEL }

            val key = rawSupplier.lowercase()
            val pendingQty = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
            val rate = when {
                req.purchasePrice > 0 -> req.purchasePrice
                oemMatch != null && oemMatch.defaultPurchasePrice > 0 -> oemMatch.defaultPurchasePrice
                req.sellingPrice > 0 -> req.sellingPrice
                else -> 0.0
            }

            val draft = SplitPoLineDraft(
                requirementId = req.id,
                vehicleId = req.vehicleId,
                vehicleNumber = req.registrationNumber,
                makeAndModel = req.makeAndModel,
                partName = req.partName,
                oemNumber = req.oemNumber,
                pendingQuantity = pendingQty,
                purchasePrice = rate,
                priority = req.priority,
                currentStatus = req.status
            )
            grouped.getOrPut(key) { mutableListOf() }.add(rawSupplier to draft)
        }

        return grouped.entries.map { (key, entries) ->
            val matchedSupplier = supplierByKey[key]
            val displayName = matchedSupplier?.name
                ?: entries.first().first
            val isUnassigned = key == UNASSIGNED_SUPPLIER_LABEL.lowercase()
            SplitPoSupplierGroup(
                groupKey = key,
                supplierId = matchedSupplier?.id ?: 0L,
                supplierName = displayName,
                supplierPhone = matchedSupplier?.let { it.whatsAppNumber.ifBlank { it.mobileNumber } }.orEmpty(),
                isUnassigned = isUnassigned,
                lines = entries.map { it.second }
            )
        }.sortedWith(
            compareBy<SplitPoSupplierGroup> { it.isUnassigned }
                .thenByDescending { it.vorCount }
                .thenByDescending { it.urgentCount }
                .thenByDescending { it.totalUnits }
                .thenBy { it.supplierName.lowercase() }
        )
    }

    fun reassignSupplierInGroups(
        groups: List<SplitPoSupplierGroup>,
        sourceGroupKey: String,
        newSupplierName: String,
        suppliers: List<Supplier> = emptyList()
    ): List<SplitPoSupplierGroup> {
        val cleanNew = newSupplierName.trim().ifBlank { UNASSIGNED_SUPPLIER_LABEL }
        val newKey = cleanNew.lowercase()
        if (sourceGroupKey == newKey) return groups

        val sourceGroup = groups.firstOrNull { it.groupKey == sourceGroupKey } ?: return groups
        val remaining = groups.filterNot { it.groupKey == sourceGroupKey }.toMutableList()
        val supplierByKey = suppliers.associateBy { it.name.trim().lowercase() }
        val matchedSupplier = supplierByKey[newKey]

        val existingTargetIdx = remaining.indexOfFirst { it.groupKey == newKey }
        if (existingTargetIdx >= 0) {
            val existing = remaining[existingTargetIdx]
            val combinedLines = (existing.lines + sourceGroup.lines)
                .sortedWith(
                    compareBy<SplitPoLineDraft> {
                        when {
                            it.priority.equals("VOR", ignoreCase = true) -> 0
                            it.priority.equals("Urgent", ignoreCase = true) -> 1
                            it.priority.equals("High", ignoreCase = true) -> 2
                            else -> 3
                        }
                    }.thenBy { it.vehicleNumber }
                )
            remaining[existingTargetIdx] = existing.copy(
                supplierId = matchedSupplier?.id ?: existing.supplierId,
                supplierName = matchedSupplier?.name ?: existing.supplierName,
                supplierPhone = matchedSupplier?.let { it.whatsAppNumber.ifBlank { it.mobileNumber } }
                    ?: existing.supplierPhone,
                isUnassigned = newKey == UNASSIGNED_SUPPLIER_LABEL.lowercase(),
                lines = combinedLines
            )
        } else {
            remaining.add(
                sourceGroup.copy(
                    groupKey = newKey,
                    supplierId = matchedSupplier?.id ?: 0L,
                    supplierName = matchedSupplier?.name ?: cleanNew,
                    supplierPhone = matchedSupplier?.let { it.whatsAppNumber.ifBlank { it.mobileNumber } }.orEmpty(),
                    isUnassigned = newKey == UNASSIGNED_SUPPLIER_LABEL.lowercase()
                )
            )
        }

        return remaining.sortedWith(
            compareBy<SplitPoSupplierGroup> { it.isUnassigned }
                .thenByDescending { it.vorCount }
                .thenByDescending { it.urgentCount }
                .thenByDescending { it.totalUnits }
                .thenBy { it.supplierName.lowercase() }
        )
    }

    fun nextPoNumbers(
        existingPos: List<PurchaseOrder>,
        count: Int,
        yearStr: String = SimpleDateFormat("yyyy", Locale.US).format(Date())
    ): List<String> {
        if (count <= 0) return emptyList()
        val prefix = "AKM/PO/$yearStr/"
        val existingIds = existingPos.map { it.id.uppercase() }.toMutableSet()
        val existingNumbers = existingPos.map { it.poNumber.uppercase() }.toMutableSet()
        var maxSeq = existingPos.mapNotNull { po ->
            val candidate = po.poNumber.trim()
            if (candidate.startsWith(prefix, ignoreCase = true)) {
                candidate.substring(prefix.length).toIntOrNull()
            } else {
                Regex("(\\d+)$").find(candidate)?.groupValues?.getOrNull(1)?.toIntOrNull()
            }
        }.maxOrNull() ?: 0

        val generated = mutableListOf<String>()
        while (generated.size < count) {
            maxSeq++
            val code = "$prefix${String.format(Locale.US, "%03d", maxSeq)}"
            if (code.uppercase() !in existingIds && code.uppercase() !in existingNumbers) {
                generated.add(code)
                existingIds.add(code.uppercase())
                existingNumbers.add(code.uppercase())
            }
        }
        return generated
    }

    fun materializeSplitPurchaseOrders(
        selectedGroups: List<SplitPoSupplierGroup>,
        existingPos: List<PurchaseOrder>,
        orderDate: String = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date()),
        expectedDeliveryDate: String = "",
        customNotes: String = ""
    ): Pair<List<Pair<PurchaseOrder, List<PurchaseOrderItem>>>, Map<Long, String>> {
        if (selectedGroups.isEmpty()) return emptyList<Pair<PurchaseOrder, List<PurchaseOrderItem>>>() to emptyMap()

        val poNumbers = nextPoNumbers(existingPos, selectedGroups.size)
        val reqSupplierMap = mutableMapOf<Long, String>()
        val now = System.currentTimeMillis()

        val batches = selectedGroups.mapIndexed { idx, grp ->
            val poNumber = poNumbers[idx]
            val supplierDisplay = grp.supplierName.ifBlank { UNASSIGNED_SUPPLIER_LABEL }
            val vorSummary = if (grp.vorCount > 0) "${grp.vorCount} VOR • " else ""
            val autoNote = "${vorSummary}${grp.vehicleCount} Car(s) • ${grp.lines.size} Parts (${grp.totalUnits} qty)"
            val fullNote = listOf(autoNote, customNotes.trim())
                .filter { it.isNotBlank() }
                .joinToString(" | ")

            val po = PurchaseOrder(
                id = poNumber,
                poNumber = poNumber,
                supplierId = grp.supplierId,
                supplierName = supplierDisplay,
                orderDate = orderDate,
                expectedDeliveryDate = expectedDeliveryDate.trim(),
                totalAmount = grp.totalAmount,
                status = "Placed",
                paymentStatus = "Unpaid",
                notes = fullNote,
                createdAt = now + idx
            )

            val items = grp.lines.map { line ->
                if (!grp.isUnassigned) {
                    reqSupplierMap[line.requirementId] = supplierDisplay
                }
                val partLabel = if (line.priority.equals("VOR", ignoreCase = true)) {
                    "[VOR] ${line.partName}"
                } else {
                    line.partName
                }
                PurchaseOrderItem(
                    poId = poNumber,
                    vehicleId = line.vehicleId,
                    vehicleNumber = line.vehicleNumber,
                    makeAndModel = line.makeAndModel,
                    partName = partLabel,
                    oemNumber = line.oemNumber,
                    quantity = line.pendingQuantity,
                    receivedQuantity = 0,
                    purchasePrice = line.purchasePrice
                )
            }
            po to items
        }

        return batches to reqSupplierMap
    }
}
