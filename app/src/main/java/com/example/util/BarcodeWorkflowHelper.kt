package com.example.util

import com.example.data.entity.InventoryStockItem
import com.example.data.entity.OemPart
import com.example.data.entity.VehiclePartRequirement
import com.example.pdf.PdfGenerator

enum class BarcodeScanMode {
    STOCK,
    RECEIVE
}

data class BarcodeScanResolution(
    val scannedCode: String,
    val normalizedKey: String,
    val matchedStockItems: List<InventoryStockItem>,
    val pendingRequirements: List<VehiclePartRequirement>,
    val completedRequirements: List<VehiclePartRequirement>,
    val matchedOemParts: List<OemPart>
) {
    val hasAnyMatch: Boolean
        get() = matchedStockItems.isNotEmpty() ||
            pendingRequirements.isNotEmpty() ||
            completedRequirements.isNotEmpty() ||
            matchedOemParts.isNotEmpty()
}

object BarcodeWorkflowHelper {

    private val PLACEHOLDER_OEMS = setOf(
        "", "NA", "NONE", "MANUAL", "UPLOADED", "OEMGENUINE",
        "OEMMANUAL", "STOCKITEM", "OEMRESTORED", "STOCKRESTORED"
    )

    fun normalizeCodeKey(raw: String): String {
        return raw.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
    }

    private fun codeMatches(candidateRaw: String, targetCodeRaw: String, targetKey: String): Boolean {
        val candTrim = candidateRaw.trim()
        if (candTrim.isBlank()) return false
        val candKey = normalizeCodeKey(candTrim)
        if (candKey.isEmpty() || candKey in PLACEHOLDER_OEMS) return false
        if (candKey == targetKey) return true
        if (candTrim.equals(targetCodeRaw.trim(), ignoreCase = true)) return true
        if (targetKey.length >= 4 && candKey.contains(targetKey)) return true
        if (candKey.length >= 4 && targetKey.contains(candKey)) return true
        return false
    }

    fun resolveScannedCode(
        code: String,
        inventory: List<InventoryStockItem>,
        requirements: List<VehiclePartRequirement>,
        oemParts: List<OemPart>
    ): BarcodeScanResolution {
        val cleanCode = BarcodeScannerHelper.normalizeScannedOemCode(code)
        val key = normalizeCodeKey(cleanCode)
        if (cleanCode.isBlank() || key.isEmpty()) {
            return BarcodeScanResolution(
                scannedCode = cleanCode,
                normalizedKey = key,
                matchedStockItems = emptyList(),
                pendingRequirements = emptyList(),
                completedRequirements = emptyList(),
                matchedOemParts = emptyList()
            )
        }

        val stockMatches = inventory.filter { item ->
            codeMatches(item.oemPartNumber, cleanCode, key) ||
                item.partName.equals(cleanCode, ignoreCase = true)
        }

        val matchingReqs = requirements.filter { req ->
            codeMatches(req.oemNumber, cleanCode, key) ||
                req.partName.equals(cleanCode, ignoreCase = true)
        }

        val pendingReqs = PdfGenerator.sortRequirementsVorFirst(
            matchingReqs.filter { req ->
                req.receivedQuantity < req.requiredQuantity ||
                    req.status.equals("PENDING", ignoreCase = true) ||
                    req.status.equals("ORDERED", ignoreCase = true)
            }
        )
        val completedReqs = matchingReqs.filter { req -> req !in pendingReqs }

        val oemMatches = oemParts.filter { part ->
            codeMatches(part.oemPartNumber, cleanCode, key) ||
                codeMatches(part.alternatePartNumber, cleanCode, key) ||
                part.partName.equals(cleanCode, ignoreCase = true)
        }

        return BarcodeScanResolution(
            scannedCode = cleanCode,
            normalizedKey = key,
            matchedStockItems = stockMatches,
            pendingRequirements = pendingReqs,
            completedRequirements = completedReqs,
            matchedOemParts = oemMatches
        )
    }

    fun buildPrefilledStockItem(
        scannedCode: String,
        resolution: BarcodeScanResolution,
        defaultCompany: String = "Tata",
        defaultModel: String = ""
    ): InventoryStockItem {
        val oem = resolution.matchedOemParts.firstOrNull()
        val req = resolution.pendingRequirements.firstOrNull()
            ?: resolution.completedRequirements.firstOrNull()
        val inferredRate = when {
            oem != null && oem.defaultSellingPrice > 0 -> oem.defaultSellingPrice
            oem != null && oem.defaultPurchasePrice > 0 -> oem.defaultPurchasePrice
            req != null && req.sellingPrice > 0 -> req.sellingPrice
            req != null && req.purchasePrice > 0 -> req.purchasePrice
            else -> 0.0
        }
        return InventoryStockItem(
            companyMake = oem?.vehicleMake?.ifBlank { defaultCompany } ?: defaultCompany,
            vehicleModel = oem?.vehicleModel?.ifBlank { defaultModel } ?: req?.makeAndModel ?: defaultModel,
            partName = oem?.partName?.ifBlank { req?.partName.orEmpty() } ?: req?.partName.orEmpty(),
            oemPartNumber = scannedCode.trim(),
            price = inferredRate,
            stockQuantity = 1,
            minStockAlert = 2,
            location = oem?.rackLocation?.ifBlank { "Rack A1" } ?: "Rack A1"
        )
    }
}
