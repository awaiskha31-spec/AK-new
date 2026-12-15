package com.example.ui.components

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.ui.theme.AkOrangeAccent
import com.example.util.BarcodeScannerHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun BarcodeScanIconButton(
    onCodeScanned: (String) -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = AkOrangeAccent,
    contentDescription: String = "Scan Part Box Barcode or QR"
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val imageFallbackSourcePicker = rememberImageSourcePicker(
        title = "Scan Part Box Barcode / QR"
    ) { uri ->
        scope.launch {
            val scanned = withContext(Dispatchers.IO) {
                try {
                    BarcodeScannerHelper.scanBarcodeFromImageUri(context, uri)
                } catch (_: Exception) {
                    null
                }
            }
            if (!scanned.isNullOrBlank()) {
                onCodeScanned(scanned)
                Toast.makeText(context, "Scanned: $scanned", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "No readable barcode/QR found in selected image", Toast.LENGTH_SHORT).show()
            }
        }
    }

    IconButton(
        onClick = {
            BarcodeScannerHelper.scanPartBarcodeLive(
                context = context,
                onScanned = { code ->
                    onCodeScanned(code)
                    Toast.makeText(context, "Scanned: $code", Toast.LENGTH_SHORT).show()
                },
                onUnavailableOrFailed = {
                    Toast.makeText(context, "Click or pick a photo of the part box barcode/QR", Toast.LENGTH_SHORT).show()
                    imageFallbackSourcePicker.launchChooser()
                }
            )
        },
        modifier = modifier
    ) {
        Icon(
            imageVector = Icons.Default.QrCodeScanner,
            contentDescription = contentDescription,
            tint = tint
        )
    }
}
