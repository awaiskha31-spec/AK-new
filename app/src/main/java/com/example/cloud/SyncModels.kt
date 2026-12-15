package com.example.cloud

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.example.data.entity.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Generates collision-free positive 64-bit Long primary keys across 5+ simultaneous devices
 * so Room's Long @PrimaryKey rows map 1:1 to Firestore document IDs without cross-phone collisions.
 */
object SyncIdGenerator {
    private val seq = AtomicInteger(0)
    private const val EPOCH_OFFSET = 1_700_000_000_000L

    @Volatile
    private var deviceSalt: Long = 17L

    fun configureDeviceSalt(deviceId: String) {
        val hash = abs(deviceId.hashCode().toLong())
        deviceSalt = (hash % 1021L) + 1L
    }

    fun nextId(): Long {
        val elapsed = (System.currentTimeMillis() - EPOCH_OFFSET).coerceAtLeast(1L)
        val count = (seq.incrementAndGet() and 0xFF).toLong()
        return (elapsed shl 18) or ((deviceSalt and 0x3FFL) shl 8) or count
    }
}

enum class SyncStatusKind {
    OFFLINE_OR_IDLE,
    CONNECTING,
    SYNCING,
    LIVE_SYNCED,
    PENDING_APPROVAL,
    DEVICE_REVOKED,
    ERROR
}

data class CloudSyncStatus(
    val status: SyncStatusKind = SyncStatusKind.OFFLINE_OR_IDLE,
    val workspaceId: String = "ak_motors_main",
    val workspaceName: String = "AK MOTORS AMRAVATI",
    val connectedEmail: String = "",
    val connectedName: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val activeDevicesCount: Int = 0,
    val maxDevices: Int = 15,
    val isWorkspaceOwner: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val pendingError: String? = null
)

data class WorkspaceDeviceUi(
    val deviceId: String,
    val deviceName: String,
    val email: String,
    val ownerUid: String,
    val appVersion: String,
    val authorized: Boolean,
    val lastSeenAtMs: Long,
    val isCurrentDevice: Boolean
)

data class WorkspaceInviteUi(
    val emailKey: String,
    val email: String,
    val displayName: String,
    val role: String,
    val active: Boolean
)

/**
 * Interface wired into GarageRepository so every local write triggers instant Firestore sync
 * while keeping pure-JVM Robolectric tests dependency-free.
 */
interface CloudSyncBridge {
    fun onVehicleUpserted(vehicle: Vehicle) {}
    fun onVehicleDeleted(vehicleId: String) {}
    fun onVehiclePhotoUpserted(photo: VehiclePhoto) {}
    fun onVehiclePhotoDeleted(photoId: Long) {}
    fun onOemPartUpserted(part: OemPart) {}
    fun onOemPartsUpserted(parts: List<OemPart>) {}
    fun onOemPartDeleted(partId: Long) {}
    fun onEstimateUpserted(estimate: Estimate, items: List<EstimateItem>) {}
    fun onEstimateDeleted(estimateId: String) {}
    fun onRequirementUpserted(req: VehiclePartRequirement) {}
    fun onRequirementsUpserted(reqs: List<VehiclePartRequirement>) {}
    fun onRequirementDeleted(reqId: Long) {}
    fun onRequirementsDeleted(reqIds: List<Long>) {}
    fun onReceivingLogUpserted(log: PartReceivingLog) {}
    fun onReceivingLogsUpserted(logs: List<PartReceivingLog>) {}
    fun onSupplierUpserted(supplier: Supplier) {}
    fun onSupplierDeleted(supplierId: Long) {}
    fun onPurchaseOrderUpserted(po: PurchaseOrder, items: List<PurchaseOrderItem>) {}
    fun onPurchaseOrderDeleted(poId: String) {}
    fun onExpenseUpserted(expense: Expense) {}
    fun onExpenseDeleted(expenseId: Long) {}
    fun onPaymentUpserted(payment: CustomerPayment) {}
    fun onPaymentDeleted(paymentId: Long) {}
    fun onPartReturnUpserted(partReturn: PartReturn) {}
    fun onUploadedBatchUpserted(batch: UploadedPartsBatch, entries: List<UploadedPartEntry>) {}
    fun onUploadedBatchDeleted(batchId: Long) {}
    fun onUploadedEntryDeleted(entryId: Long) {}
    fun onInventoryUpserted(item: InventoryStockItem) {}
    fun onInventoryListUpserted(items: List<InventoryStockItem>) {}
    fun onInventoryDeleted(itemId: Long) {}
    fun onDeletedVehicleUpserted(record: DeletedVehicleRecord) {}
    fun onDeletedVehicleRemoved(archiveId: Long) {}
    fun onDeletedPartUpserted(record: DeletedPartRecord) {}
    fun onDeletedPartsUpserted(records: List<DeletedPartRecord>) {}
    fun onDeletedPartRemoved(archiveId: Long) {}
    fun onDeletedEstimateUpserted(record: DeletedEstimateRecord) {}
    fun onDeletedEstimateRemoved(archiveId: Long) {}
    fun onVehicleDocUpserted(doc: VehicleDocument) {}
    fun onVehicleDocDeleted(docId: Long) {}
    fun onUsedPartUpserted(part: UsedCarPart) {}
    fun onUsedPartDeleted(partId: Long) {}
    fun onFullRestoreCompleted() {}
    fun onTrashCleared() {}

    object NoOp : CloudSyncBridge
}

/**
 * Compresses local images into compact JPEG thumbnails (<= 150 KB raw / ~200 KB base64)
 * so photos and KYC previews sync seamlessly via Firestore across all 5 phones,
 * staying safely inside Firestore's 1 MiB document limit and 220,000 char security rule cap.
 */
object SyncMediaCache {
    private const val MAX_DIM_PX = 520
    private const val MAX_BASE64_CHARS = 210_000

    fun encodeCompactThumbnail(context: Context, uriOrPath: String): String? {
        val trimmed = uriOrPath.trim()
        if (trimmed.isBlank()) return null
        return runCatching {
            val bytes = readBytesForImage(context, trimmed) ?: return null
            if (bytes.isEmpty()) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while ((bounds.outWidth / sample) > MAX_DIM_PX * 2 || (bounds.outHeight / sample) > MAX_DIM_PX * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null

            val maxSide = maxOf(decoded.width, decoded.height)
            val scaled = if (maxSide > MAX_DIM_PX) {
                val ratio = MAX_DIM_PX.toFloat() / maxSide.toFloat()
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                decoded
            }
            if (scaled !== decoded) decoded.recycle()

            var quality = 72
            var encoded = ""
            while (quality >= 25) {
                val baos = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                if (b64.length <= MAX_BASE64_CHARS) {
                    encoded = b64
                    break
                }
                quality -= 15
            }
            scaled.recycle()
            encoded.ifBlank { null }
        }.getOrNull()
    }

    fun decodeToSyncedFile(context: Context, key: String, base64: String): String? {
        if (base64.isBlank()) return null
        return runCatching {
            val safeKey = key.replace(Regex("[^A-Za-z0-9_.-]"), "_")
            val dir = File(context.filesDir, "synced_media")
            if (!dir.exists()) dir.mkdirs()
            val fingerprint = "${abs(base64.hashCode())}_${base64.length}"
            val outFile = File(dir, "${safeKey}_$fingerprint.jpg")
            if (outFile.exists() && outFile.length() > 0L) {
                return Uri.fromFile(outFile).toString()
            }
            val raw = Base64.decode(base64, Base64.DEFAULT)
            if (raw.isEmpty()) return null
            FileOutputStream(outFile).use { fos ->
                fos.write(raw)
                fos.flush()
            }
            Uri.fromFile(outFile).toString()
        }.getOrNull()
    }

    private fun readBytesForImage(context: Context, uriOrPath: String): ByteArray? {
        if (uriOrPath.endsWith(".pdf", ignoreCase = true)) return null
        return when {
            uriOrPath.startsWith("content://") -> {
                val uri = Uri.parse(uriOrPath)
                val mime = context.contentResolver.getType(uri)
                if (mime != null && !mime.startsWith("image/")) return null
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
            uriOrPath.startsWith("file://") -> {
                val path = Uri.parse(uriOrPath).path ?: return null
                val f = File(path)
                if (f.exists() && f.isFile) f.readBytes() else null
            }
            else -> {
                val f = File(uriOrPath)
                if (f.exists() && f.isFile) f.readBytes() else null
            }
        }
    }
}
