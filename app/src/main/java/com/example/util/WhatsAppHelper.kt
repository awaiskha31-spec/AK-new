package com.example.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.example.data.entity.Estimate
import com.example.data.entity.EstimateItem
import com.example.data.entity.PurchaseOrder
import com.example.data.entity.PurchaseOrderItem
import com.example.data.entity.Vehicle
import com.example.data.entity.VehiclePartRequirement
import com.example.pdf.PdfGenerator

object WhatsAppHelper {

    /**
     * Normalizes Indian & international phone numbers for https://wa.me/<digits>.
     * Returns empty string if input has fewer than 8 digits.
     */
    fun normalizeWhatsAppDigits(rawPhone: String): String {
        val digits = rawPhone.filter(Char::isDigit)
        if (digits.length < 8) return ""
        return when {
            digits.length == 10 -> "91$digits"
            digits.length == 11 && digits.startsWith("0") -> "91${digits.drop(1)}"
            digits.startsWith("91") && digits.length >= 12 -> digits
            else -> digits
        }
    }

    /**
     * Opens WhatsApp with pre-filled text (and direct chat if phone number is valid),
     * falling back gracefully to chooser / share sheet if WhatsApp is not installed.
     */
    fun openWhatsAppMessage(
        context: Context,
        phoneNumber: String?,
        message: String
    ) {
        val normalized = normalizeWhatsAppDigits(phoneNumber.orEmpty())
        if (normalized.isNotEmpty()) {
            val waUri = Uri.parse("https://wa.me/$normalized?text=${Uri.encode(message)}")
            val viewIntent = Intent(Intent.ACTION_VIEW, waUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(viewIntent)
                return
            } catch (_: ActivityNotFoundException) {
                // Fall back to standard text share below
            }
        }

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
            setPackage("com.whatsapp")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(sendIntent)
        } catch (_: ActivityNotFoundException) {
            val fallback = Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                },
                "Share via WhatsApp / Messaging"
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(fallback)
            } catch (_: Exception) {
                Toast.makeText(context, "No messaging app found on device", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun buildCustomerEstimateMessage(
        estimate: Estimate,
        items: List<EstimateItem>,
        vorPartKeys: Set<String> = emptySet()
    ): String {
        val partsTotal = items.sumOf {
            val unitRate = if (it.sellingPrice > 0) it.sellingPrice else it.purchasePrice
            unitRate * it.quantity
        }
        val workshopCharges = estimate.labourCharges +
            estimate.dentingCharges +
            estimate.paintingCharges +
            estimate.mechanicalCharges +
            estimate.otherCharges
        val grandTotal = (partsTotal + workshopCharges - estimate.discount).coerceAtLeast(0.0)

        return buildString {
            appendLine("*AK MOTORS AMRAVATI*")
            appendLine("_Accident Repair & OEM Spare Parts ERP_")
            appendLine("─────────────────────")
            appendLine("*REPAIR ESTIMATE SUMMARY*")
            appendLine("Estimate No: *${estimate.estimateNumber}*")
            appendLine("Date: ${estimate.estimateDate}")
            appendLine("Vehicle: *${estimate.registrationNumber}* (${estimate.makeAndModel})")
            if (estimate.customerName.isNotBlank()) {
                appendLine("Customer: ${estimate.customerName}")
            }
            appendLine()
            if (items.isNotEmpty()) {
                appendLine("*Spare Parts (${items.size} items):*")
                items.take(15).forEachIndexed { idx, item ->
                    val rate = if (item.sellingPrice > 0) item.sellingPrice else item.purchasePrice
                    val vorTag = if (PdfGenerator.isItemVor(item.partName, item.oemNumber, vorPartKeys)) " *[VOR]*" else ""
                    appendLine("${idx + 1}. ${item.partName}$vorTag (x${item.quantity}) - ${PdfGenerator.formatInr(rate * item.quantity)}")
                }
                if (items.size > 15) {
                    appendLine("...and ${items.size - 15} more parts")
                }
                appendLine()
            }
            appendLine("Parts Total: ${PdfGenerator.formatInr(partsTotal)}")
            appendLine("Labour & Workshop: ${PdfGenerator.formatInr(workshopCharges)}")
            if (estimate.discount > 0) {
                appendLine("Discount: -${PdfGenerator.formatInr(estimate.discount)}")
            }
            appendLine("*GRAND TOTAL: ${PdfGenerator.formatInr(grandTotal)}*")
            appendLine("─────────────────────")
            appendLine("Navsari Ring Road, Amravati")
            append("Contact: 8788552484")
        }
    }

    fun buildVehicleBillMessage(
        vehicle: Vehicle,
        totals: PdfGenerator.VehicleBillTotals,
        estimateNumbers: List<String>,
        expensesCount: Int,
        usedPartsCount: Int
    ): String {
        return buildString {
            appendLine("*AK MOTORS AMRAVATI*")
            appendLine("_Accident Repair & OEM Spare Parts_")
            appendLine("─────────────────────")
            appendLine("*FINAL VEHICLE BILL SUMMARY*")
            appendLine("Vehicle: *${vehicle.registrationNumber}* (${vehicle.make} ${vehicle.model})")
            if (vehicle.sellerName.isNotBlank()) {
                appendLine("Customer: ${vehicle.sellerName}")
            }
            if (estimateNumbers.isNotEmpty()) {
                appendLine("Estimate Ref: ${estimateNumbers.joinToString(", ")}")
            }
            appendLine()
            appendLine("1. Estimate Amount: *${PdfGenerator.formatInr(totals.estimateAmount)}*")
            appendLine("2. Direct Expenses ($expensesCount): *${PdfGenerator.formatInr(totals.expensesAmount)}*")
            appendLine("3. Used Car Parts ($usedPartsCount): *${PdfGenerator.formatInr(totals.usedPartsAmount)}*")
            appendLine("─────────────────────")
            appendLine("*TOTAL VEHICLE BILL: ${PdfGenerator.formatInr(totals.grandBillTotal)}*")
            if (totals.paymentsReceived > 0) {
                appendLine("Payments Received: -${PdfGenerator.formatInr(totals.paymentsReceived)}")
                appendLine("*Net Balance Due: ${PdfGenerator.formatInr(totals.balanceDue)}*")
            }
            appendLine("─────────────────────")
            appendLine("Navsari Ring Road, Amravati")
            append("Contact: 8788552484")
        }
    }

    fun buildVehicleDeliveryStatusMessage(
        vehicle: Vehicle,
        isReadyForDelivery: Boolean,
        pendingPartsCount: Int,
        receivedPartsCount: Int,
        pendingBalance: Double = 0.0
    ): String {
        val customer = vehicle.sellerName.ifBlank { "Sir/Madam" }
        return buildString {
            appendLine("*AK MOTORS AMRAVATI*")
            appendLine("─────────────────────")
            if (isReadyForDelivery || vehicle.repairStatus.equals("Ready for Delivery", ignoreCase = true) || vehicle.repairStatus.equals("Repair Completed", ignoreCase = true)) {
                appendLine("*GOOD NEWS! VEHICLE READY FOR DELIVERY*")
                appendLine("Dear $customer,")
                appendLine("Your vehicle *${vehicle.registrationNumber}* (${vehicle.make} ${vehicle.model}) repair & quality inspection is now *COMPLETED* and ready for pickup.")
                if (pendingBalance > 0) {
                    appendLine("Pending Balance: *${PdfGenerator.formatInr(pendingBalance)}*")
                }
                appendLine()
                appendLine("Please visit *AK Motors, Navsari Ring Road, Amravati* between 10:00 AM - 7:30 PM.")
            } else {
                appendLine("*VEHICLE REPAIR STATUS UPDATE*")
                appendLine("Dear $customer,")
                appendLine("Vehicle: *${vehicle.registrationNumber}* (${vehicle.make} ${vehicle.model})")
                appendLine("Current Stage: *${vehicle.repairStatus}*")
                appendLine("Parts Status: $receivedPartsCount received, $pendingPartsCount pending")
                if (vehicle.expectedDeliveryDate.isNotBlank()) {
                    appendLine("Expected Delivery: ${vehicle.expectedDeliveryDate}")
                }
            }
            appendLine("─────────────────────")
            append("Helpline: 8788552484")
        }
    }

    fun buildSupplierPendingPartsMessage(
        supplierName: String?,
        requirements: List<VehiclePartRequirement>
    ): String {
        val pendingOnly = requirements.filter { it.receivedQuantity < it.requiredQuantity }
        val targetList = pendingOnly.ifEmpty { requirements }
        return buildString {
            appendLine("*AK MOTORS AMRAVATI – SPARE PARTS ORDER*")
            if (!supplierName.isNullOrBlank()) {
                appendLine("To: *$supplierName*")
            }
            appendLine("─────────────────────")
            if (targetList.isEmpty()) {
                appendLine("Please share availability & best rate for upcoming OEM spare parts.")
            } else {
                val grouped = targetList.groupBy { "${it.registrationNumber} (${it.makeAndModel})" }
                grouped.forEach { (vehLabel, parts) ->
                    appendLine("*Vehicle: $vehLabel*")
                    parts.forEachIndexed { idx, req ->
                        val pendQty = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
                        val oemTag = if (req.oemNumber.isNotBlank()) " [OEM: ${req.oemNumber}]" else ""
                        val prioTag = when {
                            req.priority.equals("VOR", ignoreCase = true) -> " *VOR (URGENT)*"
                            req.priority.equals("Urgent", ignoreCase = true) -> " *URGENT*"
                            else -> ""
                        }
                        appendLine("${idx + 1}. ${req.partName}$oemTag – Qty: *$pendQty*$prioTag")
                    }
                    appendLine()
                }
            }
            appendLine("─────────────────────")
            appendLine("Please confirm availability & dispatch time.")
            append("AK Motors, Navsari Ring Road, Amravati • 8788552484")
        }
    }

    fun buildMultiVehiclePendingPartsMessage(
        groups: List<PdfGenerator.MultiVehiclePendingGroup>,
        includeRates: Boolean = true,
        groupByVehicle: Boolean = true,
        supplierFilter: String = "",
        reportNotes: String = ""
    ): String {
        val totalItems = groups.sumOf { it.requirements.size }
        val totalUnits = groups.sumOf { it.pendingUnits }
        val totalVor = groups.sumOf { it.vorCount }
        val grandValue = groups.sumOf { it.totalEstimatedValue }

        return buildString {
            appendLine("*AK MOTORS AMRAVATI – PENDING PARTS ORDER*")
            if (supplierFilter.isNotBlank()) {
                appendLine("Supplier: *${supplierFilter.trim()}*")
            }
            appendLine("Cars: *${groups.size}* | Parts: *$totalItems* ($totalUnits qty)${if (totalVor > 0) " | *VOR: $totalVor*" else ""}")
            appendLine("─────────────────────")
            if (groupByVehicle) {
                groups.forEach { grp ->
                    appendLine("*${grp.registrationNumber}* (${grp.makeAndModel})")
                    grp.requirements.forEachIndexed { idx, req ->
                        val pendQty = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
                        val vorTag = when {
                            req.priority.equals("VOR", ignoreCase = true) -> "*[VOR]* "
                            req.priority.equals("Urgent", ignoreCase = true) -> "*[URGENT]* "
                            else -> ""
                        }
                        val oemTag = if (req.oemNumber.isNotBlank()) " [${req.oemNumber}]" else ""
                        val rate = if (req.sellingPrice > 0) req.sellingPrice else req.purchasePrice
                        val rateStr = if (includeRates && rate > 0) " (${PdfGenerator.formatInr(rate)})" else ""
                        appendLine("${idx + 1}. $vorTag${req.partName}$oemTag – Qty: *$pendQty*$rateStr")
                    }
                    appendLine()
                }
            } else {
                appendLine("*PRIORITY ORDER (VOR FIRST)*")
                val allSorted = PdfGenerator.sortRequirementsVorFirst(groups.flatMap { it.requirements })
                allSorted.forEachIndexed { idx, req ->
                    val pendQty = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
                    val vorTag = when {
                        req.priority.equals("VOR", ignoreCase = true) -> "*[VOR]* "
                        req.priority.equals("Urgent", ignoreCase = true) -> "*[URGENT]* "
                        else -> ""
                    }
                    val oemTag = if (req.oemNumber.isNotBlank()) " [${req.oemNumber}]" else ""
                    val rate = if (req.sellingPrice > 0) req.sellingPrice else req.purchasePrice
                    val rateStr = if (includeRates && rate > 0) " (${PdfGenerator.formatInr(rate)})" else ""
                    appendLine("${idx + 1}. $vorTag${req.partName}$oemTag (${req.registrationNumber}) – Qty: *$pendQty*$rateStr")
                }
                appendLine()
            }
            if (includeRates && grandValue > 0) {
                appendLine("*Est. Procurement Value: ${PdfGenerator.formatInr(grandValue)}*")
            }
            if (reportNotes.isNotBlank()) {
                appendLine("Note: ${reportNotes.trim()}")
            }
            appendLine("─────────────────────")
            append("Please confirm stock & dispatch • AK Motors Amravati • 8788552484")
        }
    }

    fun buildPurchaseOrderMessage(
        po: PurchaseOrder,
        items: List<PurchaseOrderItem>
    ): String {
        return buildString {
            appendLine("*AK MOTORS AMRAVATI – PURCHASE ORDER*")
            appendLine("PO No: *${po.poNumber}* | Date: ${po.orderDate}")
            appendLine("Supplier: *${po.supplierName}*")
            appendLine("─────────────────────")
            if (items.isNotEmpty()) {
                items.forEachIndexed { idx, item ->
                    appendLine("${idx + 1}. ${item.partName} [${item.oemNumber}] (${item.vehicleNumber}) x${item.quantity} – ${PdfGenerator.formatInr(item.purchasePrice * item.quantity)}")
                }
                appendLine()
            }
            appendLine("*Total Order Value: ${PdfGenerator.formatInr(po.totalAmount)}*")
            if (po.notes.isNotBlank()) {
                appendLine("Note: ${po.notes}")
            }
            appendLine("─────────────────────")
            append("AK Motors Amravati • 8788552484")
        }
    }
}
