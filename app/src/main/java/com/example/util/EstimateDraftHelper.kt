package com.example.util

import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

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

    private val MULTI_SPACE_REGEX = Regex("""\s+""")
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
        val normA = normalizeEstimatePartName(aName)
        val normB = normalizeEstimatePartName(bName)
        if (normA.isBlank() || normB.isBlank()) return false

        val oemA = aOem.trim().lowercase(Locale.US)
        val oemB = bOem.trim().lowercase(Locale.US)
        val genericA = isGenericOemNumber(oemA)
        val genericB = isGenericOemNumber(oemB)

        if (!genericA && !genericB && oemA == oemB) {
            return true
        }
        return normA == normB && (oemA == oemB || genericA || genericB)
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
