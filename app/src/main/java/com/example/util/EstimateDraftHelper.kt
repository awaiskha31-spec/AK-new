package com.example.util

import com.example.data.entity.OemPart
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

private val estimateRowKeyGen = AtomicLong(1L)

fun nextEstimateRowKey(): Long = estimateRowKeyGen.getAndIncrement()

// Single Price representation (Buy/Sell/Margin removed per user request for distribution estimates)
data class SinglePriceEstimateRow(
    val rowKey: Long = nextEstimateRowKey(),
    val id: Long = 0,
    val partName: String = "",
    val oemNumber: String = "",
    val quality: String = "",
    val quantity: Int = 1,
    val rate: String = "",
    val uploadedBatchId: Long? = null,
    val uploadedEntryId: Long? = null,
    val isVor: Boolean = false,
    val vorManuallyEdited: Boolean = false
)

data class EstimateDraftSnapshot(
    val items: List<SinglePriceEstimateRow>,
    val estimateNumber: String,
    val estimateDate: String,
    val customerName: String,
    val customerMobile: String,
    val estimateStatus: String,
    val remarks: String,
    val labourCharges: String,
    val dentingCharges: String,
    val paintingCharges: String,
    val mechanicalCharges: String,
    val otherCharges: String,
    val discount: String
)

data class EstimateMergeAddStats(
    val addedNewCount: Int,
    val mergedIntoExistingCount: Int,
    val mergedPartNames: List<String>
)

enum class EstimateIssueSeverity {
    ERROR,
    WARNING
}

enum class EstimateIssueType {
    EXACT_DUPLICATE,
    OEM_DUPLICATE,
    NAME_DUPLICATE,
    RATE_CONFLICT,
    VEHICLE_MISMATCH,
    OEM_NAME_MISMATCH,
    CATALOG_PRICE_MISMATCH,
    MISSING_NAME,
    MISSING_RATE
}

data class EstimateRowIssue(
    val type: EstimateIssueType,
    val severity: EstimateIssueSeverity,
    val badgeLabel: String,
    val detail: String,
    val matchingRowNumbers: List<Int> = emptyList(),
    val suggestedName: String? = null,
    val suggestedOem: String? = null,
    val suggestedRate: String? = null
) {
    val isDuplicateIssue: Boolean
        get() = type == EstimateIssueType.EXACT_DUPLICATE ||
            type == EstimateIssueType.OEM_DUPLICATE ||
            type == EstimateIssueType.NAME_DUPLICATE ||
            type == EstimateIssueType.RATE_CONFLICT

    val isMismatchIssue: Boolean
        get() = type == EstimateIssueType.VEHICLE_MISMATCH ||
            type == EstimateIssueType.OEM_NAME_MISMATCH ||
            type == EstimateIssueType.CATALOG_PRICE_MISMATCH ||
            type == EstimateIssueType.RATE_CONFLICT ||
            type == EstimateIssueType.MISSING_NAME
}

data class EstimateAuditResult(
    val issuesByRowKey: Map<Long, List<EstimateRowIssue>> = emptyMap(),
    val duplicateRowKeys: Set<Long> = emptySet(),
    val mismatchRowKeys: Set<Long> = emptySet(),
    val missingRateRowKeys: Set<Long> = emptySet(),
    val duplicateGroupsCount: Int = 0,
    val mismatchCount: Int = 0
) {
    val issueRowKeys: Set<Long>
        get() = issuesByRowKey.keys

    val totalIssueRowCount: Int
        get() = issuesByRowKey.size

    val hasBlockingOrCriticalMismatch: Boolean
        get() = issuesByRowKey.values.flatten().any {
            it.type == EstimateIssueType.VEHICLE_MISMATCH ||
                it.type == EstimateIssueType.OEM_NAME_MISMATCH ||
                it.type == EstimateIssueType.RATE_CONFLICT ||
                it.type == EstimateIssueType.MISSING_NAME
        }
}

object EstimateDraftHelper {
    private val GENERIC_OEM_TOKENS = setOf(
        "",
        "oem",
        "oem genuine",
        "manual",
        "uploaded",
        "n/a",
        "na",
        "-",
        "--",
        "none",
        "tbd"
    )

    private val UNIVERSAL_TOKENS = setOf(
        "",
        "universal",
        "all",
        "all makes",
        "all models",
        "general",
        "generic",
        "any"
    )

    private val KNOWN_CAR_MAKES = listOf(
        "maruti suzuki", "maruti", "tata", "hyundai", "mahindra", "honda", "toyota",
        "kia", "mg", "skoda", "volkswagen", "vw", "renault", "nissan", "ford",
        "chevrolet", "fiat", "jeep", "citroen", "bmw", "mercedes", "audi"
    )

    private val FILLER_PART_TOKENS = setOf(
        "assembly", "assy", "kit", "set", "unit", "with", "and", "for", "of",
        "car", "vehicle", "part", "spare", "genuine", "oem", "oes", "aftermarket",
        "new", "complete", "comp", "front", "rear", "lh", "rh", "left", "right"
    )

    private val SIDE_TOKENS = setOf("lh", "rh", "left", "right", "front", "rear", "frt", "rr")

    private val MULTI_SPACE_REGEX = Regex("""\s+""")
    private val PUNCT_NORMALIZE_REGEX = Regex("""[-_/.,()]+""")
    private val PAREN_QUALITY_REGEX = Regex("""^(.*?)\s*\(([^()]{2,28})\)\s*$""")

    fun extractQualityAndCleanName(rawName: String): Pair<String, String> {
        val trimmed = rawName.trim()
        val match = PAREN_QUALITY_REGEX.find(trimmed)
        if (match != null) {
            val base = match.groupValues[1].trim()
            val paren = match.groupValues[2].trim()
            val knownQuality = paren.contains("OEM", ignoreCase = true) ||
                paren.equals("OES", ignoreCase = true) ||
                paren.contains("Aftermarket", ignoreCase = true) ||
                paren.contains("Used", ignoreCase = true) ||
                paren.contains("Genuine", ignoreCase = true) ||
                paren.contains("Caparo", ignoreCase = true) ||
                paren.contains("Depo", ignoreCase = true)
            if (knownQuality && base.isNotBlank()) {
                return base to paren
            }
        }
        return trimmed to ""
    }

    fun normalizeEstimatePartName(rawName: String): String {
        val (cleanName, _) = extractQualityAndCleanName(rawName)
        return cleanName
            .trim()
            .lowercase(Locale.US)
            .replace(MULTI_SPACE_REGEX, " ")
    }

    fun normalizeComparablePartName(rawName: String): String {
        val (cleanName, _) = extractQualityAndCleanName(rawName)
        return cleanName
            .lowercase(Locale.US)
            .replace(PUNCT_NORMALIZE_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    fun normalizeOemCompact(oem: String): String {
        if (isGenericOemNumber(oem)) return ""
        return oem.trim()
            .uppercase(Locale.US)
            .replace(Regex("""[\s\-_/]+"""), "")
    }

    fun isGenericOemNumber(oem: String): Boolean {
        val normalized = oem.trim().lowercase(Locale.US).replace(MULTI_SPACE_REGEX, " ")
        return normalized in GENERIC_OEM_TOKENS
    }

    fun rowsMatchForMerge(
        aName: String,
        aOem: String,
        bName: String,
        bOem: String
    ): Boolean {
        val normA = normalizeComparablePartName(aName)
        val normB = normalizeComparablePartName(bName)
        if (normA.isBlank() || normB.isBlank()) return false

        val oemA = aOem.trim().lowercase(Locale.US)
        val oemB = bOem.trim().lowercase(Locale.US)
        val compactA = normalizeOemCompact(aOem)
        val compactB = normalizeOemCompact(bOem)
        val genericA = isGenericOemNumber(oemA)
        val genericB = isGenericOemNumber(oemB)

        if (!genericA && !genericB && compactA.isNotEmpty() && compactA == compactB) {
            return true
        }
        return normA == normB && (compactA == compactB || genericA || genericB)
    }

    fun mergeTwoRows(
        existing: SinglePriceEstimateRow,
        incoming: SinglePriceEstimateRow
    ): SinglePriceEstimateRow {
        val mergedQty = existing.quantity.coerceAtLeast(1) + incoming.quantity.coerceAtLeast(1)
        val existingRateVal = existing.rate.toDoubleOrNull() ?: 0.0
        val incomingRateVal = incoming.rate.toDoubleOrNull() ?: 0.0
        val chosenRate = when {
            existingRateVal > 0.0 -> existing.rate
            incomingRateVal > 0.0 -> incoming.rate
            else -> existing.rate.ifBlank { incoming.rate }
        }
        val chosenOem = when {
            !isGenericOemNumber(existing.oemNumber) -> existing.oemNumber.trim()
            !isGenericOemNumber(incoming.oemNumber) -> incoming.oemNumber.trim()
            else -> existing.oemNumber.ifBlank { incoming.oemNumber }.trim()
        }
        val (cleanExName, exParenQuality) = extractQualityAndCleanName(existing.partName)
        val (cleanInName, inParenQuality) = extractQualityAndCleanName(incoming.partName)
        val chosenName = if (cleanExName.length >= cleanInName.length) cleanExName else cleanInName
        val chosenQuality = existing.quality.ifBlank {
            exParenQuality.ifBlank {
                incoming.quality.ifBlank { inParenQuality }
            }
        }
        return existing.copy(
            id = if (existing.id != 0L) existing.id else incoming.id,
            partName = chosenName,
            oemNumber = chosenOem,
            quality = chosenQuality,
            quantity = mergedQty,
            rate = chosenRate,
            uploadedBatchId = existing.uploadedBatchId ?: incoming.uploadedBatchId,
            uploadedEntryId = existing.uploadedEntryId ?: incoming.uploadedEntryId,
            isVor = existing.isVor || incoming.isVor,
            vorManuallyEdited = existing.vorManuallyEdited || incoming.vorManuallyEdited
        )
    }

    fun addOrMergeRows(
        current: List<SinglePriceEstimateRow>,
        incoming: List<SinglePriceEstimateRow>
    ): Pair<List<SinglePriceEstimateRow>, EstimateMergeAddStats> {
        val mutable = current.toMutableList()
        var addedNewCount = 0
        var mergedCount = 0
        val mergedNames = mutableListOf<String>()

        incoming.forEach { inc ->
            val matchIndex = mutable.indexOfFirst { ex ->
                rowsMatchForMerge(ex.partName, ex.oemNumber, inc.partName, inc.oemNumber)
            }
            if (matchIndex >= 0) {
                val merged = mergeTwoRows(mutable[matchIndex], inc)
                mutable[matchIndex] = merged
                mergedCount++
                mergedNames.add(merged.partName)
            } else {
                mutable.add(inc)
                addedNewCount++
            }
        }

        return mutable to EstimateMergeAddStats(
            addedNewCount = addedNewCount,
            mergedIntoExistingCount = mergedCount,
            mergedPartNames = mergedNames.distinct()
        )
    }

    fun mergeExistingDuplicates(
        current: List<SinglePriceEstimateRow>
    ): Pair<List<SinglePriceEstimateRow>, Int> {
        val (merged, _) = addOrMergeRows(emptyList(), current)
        val collapsedCount = (current.size - merged.size).coerceAtLeast(0)
        return merged to collapsedCount
    }

    fun countMergeableDuplicateRows(current: List<SinglePriceEstimateRow>): Int {
        return mergeExistingDuplicates(current).second
    }

    fun isCatalogPartMatchingVehicle(
        part: OemPart,
        vehicleMake: String,
        vehicleModel: String
    ): Boolean {
        val vMake = normalizeComparablePartName(vehicleMake)
        val vModel = normalizeComparablePartName(vehicleModel)
        if (vMake.isBlank() && vModel.isBlank()) return true

        val pMake = normalizeComparablePartName(part.vehicleMake)
        val pModel = normalizeComparablePartName(part.vehicleModel)
        val makeUniversal = pMake in UNIVERSAL_TOKENS
        val modelUniversal = pModel in UNIVERSAL_TOKENS
        if (makeUniversal && modelUniversal) return true

        val makeMatches = makeUniversal || vMake.isBlank() ||
            pMake == vMake || pMake.contains(vMake) || vMake.contains(pMake)
        if (!makeMatches) return false

        if (modelUniversal || vModel.isBlank()) return true
        if (pModel == vModel || pModel.contains(vModel) || vModel.contains(pModel)) return true
        val vTokens = vModel.split(" ").filter { it.length >= 2 }
        val pTokens = pModel.split(" ").filter { it.length >= 2 }
        return vTokens.isNotEmpty() && pTokens.isNotEmpty() && vTokens.any { it in pTokens }
    }

    private fun partNamesHaveCoreOverlap(a: String, b: String): Boolean {
        val normA = normalizeComparablePartName(a)
        val normB = normalizeComparablePartName(b)
        if (normA.isBlank() || normB.isBlank()) return true
        if (normA == normB || normA.contains(normB) || normB.contains(normA)) return true

        val sideA = normA.split(" ").filter { it in SIDE_TOKENS }.toSet()
        val sideB = normB.split(" ").filter { it in SIDE_TOKENS }.toSet()
        val hasLhRhConflict = (("lh" in sideA || "left" in sideA) && ("rh" in sideB || "right" in sideB)) ||
            (("rh" in sideA || "right" in sideA) && ("lh" in sideB || "left" in sideB))
        if (hasLhRhConflict) return false

        val coreA = normA.split(" ").filter { it.length >= 3 && it !in FILLER_PART_TOKENS }.toSet()
        val coreB = normB.split(" ").filter { it.length >= 3 && it !in FILLER_PART_TOKENS }.toSet()
        if (coreA.isEmpty() || coreB.isEmpty()) return normA == normB
        return coreA.any { tA -> coreB.any { tB -> tA == tB || tA.startsWith(tB) || tB.startsWith(tA) } }
    }

    private fun formatShortRate(rate: Double): String {
        val clean = if (rate % 1.0 == 0.0) rate.toLong().toString() else String.format(Locale.US, "%.2f", rate)
        return "₹$clean"
    }

    private fun formatRawRateInput(rate: Double): String {
        return if (rate % 1.0 == 0.0) rate.toLong().toString() else String.format(Locale.US, "%.2f", rate)
    }

    private fun detectEmbeddedBrandMismatch(
        partName: String,
        vehicleMake: String
    ): String? {
        val normName = normalizeComparablePartName(partName)
        val normVehicleMake = normalizeComparablePartName(vehicleMake)
        if (normName.isBlank() || normVehicleMake.isBlank()) return null

        val nameWords = normName.split(" ").filter { it.isNotBlank() }
        for (brand in KNOWN_CAR_MAKES) {
            val brandMatchesText = if (' ' in brand) {
                normName.contains(brand)
            } else {
                brand in nameWords
            }
            if (!brandMatchesText) continue
            val isSameMake = normVehicleMake == brand ||
                normVehicleMake.contains(brand) ||
                brand.contains(normVehicleMake)
            if (!isSameMake) {
                return brand.split(" ").joinToString(" ") { w ->
                    w.replaceFirstChar { it.uppercaseChar() }
                }
            }
        }
        return null
    }

    fun auditEstimateRows(
        rows: List<SinglePriceEstimateRow>,
        vehicleMake: String = "",
        vehicleModel: String = "",
        oemParts: List<OemPart> = emptyList()
    ): EstimateAuditResult {
        if (rows.isEmpty()) return EstimateAuditResult()

        val issuesByRowKey = linkedMapOf<Long, MutableList<EstimateRowIssue>>()
        val duplicateRowKeys = mutableSetOf<Long>()
        val mismatchRowKeys = mutableSetOf<Long>()
        val missingRateRowKeys = mutableSetOf<Long>()

        fun addIssue(rowKey: Long, issue: EstimateRowIssue) {
            val list = issuesByRowKey.getOrPut(rowKey) { mutableListOf() }
            if (list.none { it.type == issue.type && it.badgeLabel == issue.badgeLabel && it.detail == issue.detail }) {
                list.add(issue)
            }
            if (issue.isDuplicateIssue) duplicateRowKeys.add(rowKey)
            if (issue.isMismatchIssue) mismatchRowKeys.add(rowKey)
            if (issue.type == EstimateIssueType.MISSING_RATE) missingRateRowKeys.add(rowKey)
        }

        // Index OEM catalog for O(1) lookups
        val catalogByOem = mutableMapOf<String, MutableList<OemPart>>()
        val catalogByName = mutableMapOf<String, MutableList<OemPart>>()
        oemParts.forEach { part ->
            val compactOem = normalizeOemCompact(part.oemPartNumber)
            if (compactOem.isNotEmpty()) {
                catalogByOem.getOrPut(compactOem) { mutableListOf() }.add(part)
            }
            val compactAlt = normalizeOemCompact(part.alternatePartNumber)
            if (compactAlt.isNotEmpty()) {
                catalogByOem.getOrPut(compactAlt) { mutableListOf() }.add(part)
            }
            val compName = normalizeComparablePartName(part.partName)
            if (compName.isNotEmpty()) {
                catalogByName.getOrPut(compName) { mutableListOf() }.add(part)
            }
        }

        // 1. Pairwise Duplicate & Cross-Row Conflict Detection (handles OEM matches, punctuation variants, rate & name conflicts)
        val countedDuplicateGroups = mutableSetOf<Set<Int>>()
        rows.forEachIndexed { idx, row ->
            val compactOem = normalizeOemCompact(row.oemNumber)
            val compName = normalizeComparablePartName(row.partName)
            if (compName.isBlank() && compactOem.isEmpty()) return@forEachIndexed

            val matchedIndices = mutableListOf<Int>()
            val sameOemIndices = mutableListOf<Int>()
            val sameNameIndices = mutableListOf<Int>()
            val conflictingOemIndices = mutableListOf<Int>()
            val conflictingNameSameOemIndices = mutableListOf<Int>()

            rows.forEachIndexed { otherIdx, other ->
                if (otherIdx == idx) return@forEachIndexed
                val otherOem = normalizeOemCompact(other.oemNumber)
                val otherName = normalizeComparablePartName(other.partName)

                val oemEqual = compactOem.isNotEmpty() && otherOem.isNotEmpty() && compactOem == otherOem
                val nameEqual = compName.isNotEmpty() && otherName.isNotEmpty() && compName == otherName

                if (oemEqual && nameEqual) {
                    matchedIndices.add(otherIdx)
                } else if (oemEqual) {
                    sameOemIndices.add(otherIdx)
                    matchedIndices.add(otherIdx)
                    if (!partNamesHaveCoreOverlap(row.partName, other.partName)) {
                        conflictingNameSameOemIndices.add(otherIdx)
                    }
                } else if (nameEqual) {
                    sameNameIndices.add(otherIdx)
                    matchedIndices.add(otherIdx)
                    if (compactOem.isNotEmpty() && otherOem.isNotEmpty() && compactOem != otherOem) {
                        conflictingOemIndices.add(otherIdx)
                    }
                }
            }

            if (matchedIndices.isNotEmpty()) {
                val groupSet = (matchedIndices + idx).toSet()
                countedDuplicateGroups.add(groupSet)
                val rowNums = matchedIndices.map { it + 1 }.sorted()
                val rowNumsLabel = rowNums.joinToString(", ") { "#$it" }

                val (dupType, badge) = when {
                    sameOemIndices.isNotEmpty() && matchedIndices.size == sameOemIndices.size ->
                        EstimateIssueType.OEM_DUPLICATE to "DUPLICATE OEM"
                    sameNameIndices.isNotEmpty() && matchedIndices.size == sameNameIndices.size ->
                        EstimateIssueType.NAME_DUPLICATE to "DUPLICATE PART"
                    else ->
                        EstimateIssueType.EXACT_DUPLICATE to "DUPLICATE"
                }

                addIssue(
                    row.rowKey,
                    EstimateRowIssue(
                        type = dupType,
                        severity = EstimateIssueSeverity.WARNING,
                        badgeLabel = "$badge ($rowNumsLabel)",
                        detail = "Duplicate of row $rowNumsLabel. Tap Merge to combine quantities.",
                        matchingRowNumbers = rowNums
                    )
                )

                val myRate = row.rate.toDoubleOrNull() ?: 0.0
                val conflictingRates = matchedIndices
                    .mapNotNull { mIdx ->
                        val r = rows[mIdx].rate.toDoubleOrNull() ?: 0.0
                        if (r > 0.0 && myRate > 0.0 && abs(r - myRate) > 1.0) (mIdx + 1) to r else null
                    }
                if (conflictingRates.isNotEmpty()) {
                    val sample = conflictingRates.first()
                    addIssue(
                        row.rowKey,
                        EstimateRowIssue(
                            type = EstimateIssueType.RATE_CONFLICT,
                            severity = EstimateIssueSeverity.ERROR,
                            badgeLabel = "RATE DIFF",
                            detail = "Rate ${formatShortRate(myRate)} differs from duplicate row #${sample.first} (${formatShortRate(sample.second)}).",
                            matchingRowNumbers = conflictingRates.map { it.first }
                        )
                    )
                }

                if (conflictingOemIndices.isNotEmpty()) {
                    val conflictNums = conflictingOemIndices.map { it + 1 }
                    val firstOther = rows[conflictingOemIndices.first()]
                    addIssue(
                        row.rowKey,
                        EstimateRowIssue(
                            type = EstimateIssueType.OEM_NAME_MISMATCH,
                            severity = EstimateIssueSeverity.ERROR,
                            badgeLabel = "OEM MISMATCH",
                            detail = "Same part name '${row.partName}' has different OEM vs row #${conflictNums.first()} (${firstOther.oemNumber}).",
                            matchingRowNumbers = conflictNums
                        )
                    )
                }

                if (conflictingNameSameOemIndices.isNotEmpty()) {
                    val conflictNums = conflictingNameSameOemIndices.map { it + 1 }
                    val firstOther = rows[conflictingNameSameOemIndices.first()]
                    addIssue(
                        row.rowKey,
                        EstimateRowIssue(
                            type = EstimateIssueType.OEM_NAME_MISMATCH,
                            severity = EstimateIssueSeverity.ERROR,
                            badgeLabel = "OEM NAME CONFLICT",
                            detail = "OEM ${row.oemNumber} is also used for '${firstOther.partName}' in row #${conflictNums.first()}.",
                            matchingRowNumbers = conflictNums
                        )
                    )
                }
            }
        }

        // 2. Per-Row Integrity + Vehicle/OEM/Catalog Mismatch Checks
        val vehicleLabel = listOf(vehicleMake.trim(), vehicleModel.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "selected vehicle" }

        rows.forEach { row ->
            val cleanName = row.partName.trim()
            val rateVal = row.rate.toDoubleOrNull() ?: 0.0

            if (cleanName.isBlank()) {
                addIssue(
                    row.rowKey,
                    EstimateRowIssue(
                        type = EstimateIssueType.MISSING_NAME,
                        severity = EstimateIssueSeverity.ERROR,
                        badgeLabel = "NAME MISSING",
                        detail = "Part name is blank on this line item."
                    )
                )
            }
            if (rateVal <= 0.0) {
                addIssue(
                    row.rowKey,
                    EstimateRowIssue(
                        type = EstimateIssueType.MISSING_RATE,
                        severity = EstimateIssueSeverity.WARNING,
                        badgeLabel = "₹0 RATE",
                        detail = "Unit rate is missing or ₹0."
                    )
                )
            }

            // Explicit brand embedded in typed Part Name vs selected vehicle make
            val embeddedBrand = detectEmbeddedBrandMismatch(cleanName, vehicleMake)
            if (embeddedBrand != null) {
                addIssue(
                    row.rowKey,
                    EstimateRowIssue(
                        type = EstimateIssueType.VEHICLE_MISMATCH,
                        severity = EstimateIssueSeverity.ERROR,
                        badgeLabel = "CAR MISMATCH",
                        detail = "Part mentions '$embeddedBrand', but estimate vehicle is $vehicleLabel."
                    )
                )
            }

            val compactOem = normalizeOemCompact(row.oemNumber)
            val oemMatches = if (compactOem.isNotEmpty()) catalogByOem[compactOem].orEmpty() else emptyList()
            val nameMatches = if (cleanName.isNotBlank()) {
                catalogByName[normalizeComparablePartName(cleanName)].orEmpty()
            } else emptyList()

            val bestCatalogMatch: OemPart? = when {
                oemMatches.isNotEmpty() -> {
                    val matchingCarOem = oemMatches.firstOrNull { isCatalogPartMatchingVehicle(it, vehicleMake, vehicleModel) }
                    if (matchingCarOem == null && vehicleMake.isNotBlank()) {
                        val foreign = oemMatches.first()
                        val foreignCar = "${foreign.vehicleMake} ${foreign.vehicleModel}".trim()
                        addIssue(
                            row.rowKey,
                            EstimateRowIssue(
                                type = EstimateIssueType.VEHICLE_MISMATCH,
                                severity = EstimateIssueSeverity.ERROR,
                                badgeLabel = "CAR MISMATCH",
                                detail = "OEM ${foreign.oemPartNumber} belongs to $foreignCar, not $vehicleLabel."
                            )
                        )
                    }
                    val targetOemPart = matchingCarOem ?: oemMatches.first()
                    if (cleanName.isNotBlank() && !partNamesHaveCoreOverlap(cleanName, targetOemPart.partName)) {
                        addIssue(
                            row.rowKey,
                            EstimateRowIssue(
                                type = EstimateIssueType.OEM_NAME_MISMATCH,
                                severity = EstimateIssueSeverity.ERROR,
                                badgeLabel = "OEM MISMATCH",
                                detail = "OEM ${targetOemPart.oemPartNumber} maps to '${targetOemPart.partName}' in catalogue.",
                                suggestedName = targetOemPart.partName
                            )
                        )
                    }
                    targetOemPart
                }
                nameMatches.isNotEmpty() -> {
                    val matchingCarName = nameMatches.firstOrNull { isCatalogPartMatchingVehicle(it, vehicleMake, vehicleModel) }
                    if (matchingCarName == null && vehicleMake.isNotBlank() && embeddedBrand == null) {
                        val foreign = nameMatches.first()
                        val foreignCar = "${foreign.vehicleMake} ${foreign.vehicleModel}".trim()
                        addIssue(
                            row.rowKey,
                            EstimateRowIssue(
                                type = EstimateIssueType.VEHICLE_MISMATCH,
                                severity = EstimateIssueSeverity.WARNING,
                                badgeLabel = "CAR MISMATCH",
                                detail = "Catalogue only has '${foreign.partName}' for $foreignCar (verify fitment for $vehicleLabel)."
                            )
                        )
                    }
                    val targetNamePart = matchingCarName ?: nameMatches.first()
                    if (compactOem.isNotEmpty() && !isGenericOemNumber(targetNamePart.oemPartNumber)) {
                        val catOemCompact = normalizeOemCompact(targetNamePart.oemPartNumber)
                        val catAltCompact = normalizeOemCompact(targetNamePart.alternatePartNumber)
                        if (catOemCompact.isNotEmpty() && compactOem != catOemCompact && compactOem != catAltCompact) {
                            addIssue(
                                row.rowKey,
                                EstimateRowIssue(
                                    type = EstimateIssueType.OEM_NAME_MISMATCH,
                                    severity = EstimateIssueSeverity.WARNING,
                                    badgeLabel = "OEM MISMATCH",
                                    detail = "Entered OEM ${row.oemNumber.trim()} differs from catalogue OEM ${targetNamePart.oemPartNumber}.",
                                    suggestedOem = targetNamePart.oemPartNumber
                                )
                            )
                        }
                    }
                    targetNamePart
                }
                else -> null
            }

            // Catalog Rate Variance check (when catalog part matches same vehicle or exact OEM)
            if (bestCatalogMatch != null && rateVal > 0.0 && isCatalogPartMatchingVehicle(bestCatalogMatch, vehicleMake, vehicleModel)) {
                val catalogRate = if (bestCatalogMatch.defaultSellingPrice > 0.0) {
                    bestCatalogMatch.defaultSellingPrice
                } else {
                    bestCatalogMatch.defaultPurchasePrice
                }
                if (catalogRate > 0.0) {
                    val diff = abs(rateVal - catalogRate)
                    if (diff / catalogRate >= 0.35 && diff >= 100.0) {
                        addIssue(
                            row.rowKey,
                            EstimateRowIssue(
                                type = EstimateIssueType.CATALOG_PRICE_MISMATCH,
                                severity = EstimateIssueSeverity.WARNING,
                                badgeLabel = "RATE DIFF",
                                detail = "Entered ${formatShortRate(rateVal)} vs Catalogue ${formatShortRate(catalogRate)} (${bestCatalogMatch.partName}).",
                                suggestedRate = formatRawRateInput(catalogRate)
                            )
                        )
                    }
                }
            }
        }

        val mismatchCount = mismatchRowKeys.size
        return EstimateAuditResult(
            issuesByRowKey = issuesByRowKey,
            duplicateRowKeys = duplicateRowKeys,
            mismatchRowKeys = mismatchRowKeys,
            missingRateRowKeys = missingRateRowKeys,
            duplicateGroupsCount = countedDuplicateGroups.size,
            mismatchCount = mismatchCount
        )
    }

    /**
     * Live pre-add check for Manual Add Part & OEM Picker modals so mechanics see
     * duplicate or car/OEM mismatch alerts before tapping Add.
     */
    fun previewDraftPartIssues(
        partName: String,
        oemNumber: String,
        rateStr: String,
        existingRows: List<SinglePriceEstimateRow>,
        vehicleMake: String = "",
        vehicleModel: String = "",
        oemParts: List<OemPart> = emptyList()
    ): List<EstimateRowIssue> {
        val trimmedName = partName.trim()
        val trimmedOem = oemNumber.trim()
        if (trimmedName.isBlank() && isGenericOemNumber(trimmedOem)) return emptyList()

        val draftRow = SinglePriceEstimateRow(
            rowKey = -1L,
            partName = trimmedName,
            oemNumber = trimmedOem,
            quantity = 1,
            rate = rateStr.trim().ifBlank { "1" }
        )
        val combined = existingRows + draftRow
        val audit = auditEstimateRows(
            rows = combined,
            vehicleMake = vehicleMake,
            vehicleModel = vehicleModel,
            oemParts = oemParts
        )
        return audit.issuesByRowKey[draftRow.rowKey].orEmpty()
            .filterNot { it.type == EstimateIssueType.MISSING_RATE || it.type == EstimateIssueType.MISSING_NAME }
    }

    fun pushUndoSnapshot(
        undoStack: MutableList<EstimateDraftSnapshot>,
        redoStack: MutableList<EstimateDraftSnapshot>,
        snapshot: EstimateDraftSnapshot,
        maxHistory: Int = 35
    ) {
        if (undoStack.lastOrNull() == snapshot) return
        undoStack.add(snapshot)
        while (undoStack.size > maxHistory) {
            undoStack.removeAt(0)
        }
        redoStack.clear()
    }

    fun undoSnapshot(
        current: EstimateDraftSnapshot,
        undoStack: MutableList<EstimateDraftSnapshot>,
        redoStack: MutableList<EstimateDraftSnapshot>
    ): EstimateDraftSnapshot? {
        if (undoStack.isEmpty()) return null
        val previous = undoStack.removeAt(undoStack.lastIndex)
        redoStack.add(current)
        return previous
    }

    fun redoSnapshot(
        current: EstimateDraftSnapshot,
        undoStack: MutableList<EstimateDraftSnapshot>,
        redoStack: MutableList<EstimateDraftSnapshot>
    ): EstimateDraftSnapshot? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeAt(redoStack.lastIndex)
        undoStack.add(current)
        return next
    }
}

