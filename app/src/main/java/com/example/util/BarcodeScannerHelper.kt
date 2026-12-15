package com.example.util

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object BarcodeScannerHelper {

    fun scanPartBarcodeLive(
        context: Context,
        onScanned: (String) -> Unit,
        onUnavailableOrFailed: (String) -> Unit
    ) {
        try {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                    Barcode.FORMAT_ALL_FORMATS
                )
                .enableAutoZoom()
                .build()
            val scanner = GmsBarcodeScanning.getClient(context, options)
            scanner.startScan()
                .addOnSuccessListener { barcode ->
                    val raw = barcode.rawValue?.trim().orEmpty()
                    if (raw.isNotEmpty()) {
                        onScanned(normalizeScannedOemCode(raw))
                    } else {
                        onUnavailableOrFailed("No barcode value detected.")
                    }
                }
                .addOnCanceledListener {
                    // User closed scanner normally
                }
                .addOnFailureListener { e ->
                    onUnavailableOrFailed(e.localizedMessage ?: "Live barcode scanner unavailable on this device.")
                }
        } catch (e: Exception) {
            onUnavailableOrFailed(e.localizedMessage ?: "Live barcode scanner unavailable on this device.")
        }
    }

    suspend fun scanBarcodeFromImageUri(context: Context, uri: Uri): String? {
        val inputImage = InputImage.fromFilePath(context, uri)
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .build()
        val client = BarcodeScanning.getClient(options)
        return suspendCancellableCoroutine { cont ->
            client.process(inputImage)
                .addOnSuccessListener { barcodes ->
                    client.close()
                    val value = barcodes.firstNotNullOfOrNull { it.rawValue?.trim()?.takeIf(String::isNotEmpty) }
                    if (cont.isActive) cont.resume(value?.let(::normalizeScannedOemCode))
                }
                .addOnFailureListener { e ->
                    client.close()
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }
    }

    internal fun normalizeScannedOemCode(raw: String): String {
        val cleaned = raw.trim()
        val firstLine = if (cleaned.contains("\n")) {
            cleaned.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        } else {
            cleaned
        }
        if (firstLine.isEmpty()) return ""
        val firstSegment = firstLine.substringBefore("|").trim()
        val lower = firstSegment.lowercase()
        return when {
            lower.startsWith("part:") -> firstSegment.substringAfter(":").trim()
            lower.startsWith("oem:") -> firstSegment.substringAfter(":").trim()
            else -> firstSegment
        }
    }
}
