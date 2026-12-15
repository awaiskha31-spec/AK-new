package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.AkOrangeAccent
import com.example.ui.theme.AkPurplePrimary
import com.example.ui.theme.LocalGlassTheme
import com.example.util.RtoVehicleAutofillHelper
import org.json.JSONTokener

@Composable
fun RtoAutofillActionPanel(
    registrationNumber: String,
    hasIdentifiers: Boolean,
    isAutofilling: Boolean,
    lastAutofillSummary: String?,
    onAiAutofill: () -> Unit,
    onScanRcPhoto: () -> Unit,
    onOpenPasteDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassTheme.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AkPurplePrimary.copy(alpha = 0.08f))
            .border(1.dp, AkPurplePrimary.copy(alpha = 0.24f), RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = AkPurplePrimary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "AI RTO & VIN AUTO-FILL",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    color = AkPurplePrimary,
                    letterSpacing = 0.6.sp
                )
            }
            if (isAutofilling) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = AkOrangeAccent
                    )
                    Text("Decoding...", fontSize = 10.5.sp, color = AkOrangeAccent, fontWeight = FontWeight.Bold)
                }
            } else {
                Text(
                    text = when {
                        registrationNumber.isNotBlank() -> "Ready: $registrationNumber"
                        hasIdentifiers -> "Chassis / Engine ready"
                        else -> "Reg • Chassis • Engine • RC"
                    },
                    fontSize = 10.sp,
                    color = glass.subtleText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = onAiAutofill,
                enabled = !isAutofilling,
                colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier
                    .weight(1.15f)
                    .heightIn(min = 42.dp)
                    .testTag("rto_ai_autofill_btn")
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("AI Auto-Fill", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }

            OutlinedButton(
                onClick = onScanRcPhoto,
                enabled = !isAutofilling,
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .testTag("rto_scan_rc_photo_btn")
            ) {
                Icon(Icons.Default.DocumentScanner, contentDescription = null, modifier = Modifier.size(14.dp), tint = AkOrangeAccent)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Scan RC", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = AkOrangeAccent, maxLines = 1)
            }

            OutlinedButton(
                onClick = onOpenPasteDialog,
                enabled = !isAutofilling,
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier
                    .weight(0.95f)
                    .heightIn(min = 42.dp)
                    .testTag("rto_paste_text_btn")
            ) {
                Icon(Icons.Default.ContentPasteGo, contentDescription = null, modifier = Modifier.size(14.dp), tint = AkPurplePrimary)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Paste", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }

        if (!lastAutofillSummary.isNullOrBlank()) {
            val okColor = if (glass.isDark) Color(0xFF6EE7B7) else Color(0xFF047857)
            Text(
                text = "✓ $lastAutofillSummary",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = okColor
            )
        } else {
            Text(
                text = "Enter Reg No, Chassis/VIN, Engine No or Mfg Year & tap AI Auto-Fill — or scan RC Photo/PDF.",
                fontSize = 10.sp,
                color = glass.subtleText,
                lineHeight = 13.sp
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RtoPortalWebViewDialog(
    registrationNumber: String,
    isExtracting: Boolean,
    onDismiss: () -> Unit,
    onExtractPageText: (String, String) -> Unit,
    onSwitchToScanRc: () -> Unit = {},
    onSwitchToPasteText: () -> Unit = {}
) {
    val context = LocalContext.current
    val portals = remember { RtoVehicleAutofillHelper.officialPortals }
    var selectedPortalIndex by remember { mutableIntStateOf(0) }
    var pageProgress by remember { mutableIntStateOf(0) }
    var loadErrorMessage by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val selectedPortal = portals[selectedPortalIndex]

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close RTO Portal")
                        }
                        Column {
                            Text(
                                text = "Live RTO Auto-Fill Browser",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = selectedPortal.hint,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (registrationNumber.isNotBlank()) {
                            AssistChip(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("RegNo", registrationNumber))
                                    Toast.makeText(context, "Copied $registrationNumber", Toast.LENGTH_SHORT).show()
                                },
                                label = { Text("Copy Reg", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                                }
                            )
                        }
                        IconButton(
                            onClick = {
                                runCatching {
                                    val url = webViewRef?.url ?: selectedPortal.url
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }.onFailure {
                                    Toast.makeText(context, "No browser app found", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(Icons.Default.OpenInBrowser, contentDescription = "Open in External Browser")
                        }
                    }
                }

                // Portal Selector Chips
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(portals) { index, portal ->
                        FilterChip(
                            selected = selectedPortalIndex == index,
                            onClick = {
                                selectedPortalIndex = index
                                loadErrorMessage = null
                                webViewRef?.loadUrl(portal.url)
                            },
                            label = { Text(portal.label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold) }
                        )
                    }
                }

                if (pageProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { pageProgress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = AkOrangeAccent
                    )
                }

                // Embedded WebView with SSL/Connection Reset Fallback Card
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.loadWithOverviewMode = true
                                settings.useWideViewPort = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.userAgentString = settings.userAgentString
                                    .replace("; wv", "")
                                    .replace("wv)", ")")
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        pageProgress = newProgress
                                        if (newProgress == 100) {
                                            // Keep existing error only if main frame failed
                                        }
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val scheme = request?.url?.scheme?.lowercase()
                                        return scheme != "https" && scheme != "http"
                                    }

                                    override fun onPageStarted(
                                        view: WebView?,
                                        url: String?,
                                        favicon: android.graphics.Bitmap?
                                    ) {
                                        loadErrorMessage = null
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            val desc = error?.description?.toString().orEmpty()
                                            loadErrorMessage = if (desc.contains("CONNECTION_RESET", ignoreCase = true) ||
                                                error?.errorCode == ERROR_CONNECT ||
                                                error?.errorCode == ERROR_FAILED_SSL_HANDSHAKE
                                            ) {
                                                "${selectedPortal.label} reset the connection from this network (India NIC/RTO servers often restrict cloud/non-India IPs). Switch to CarInfo/VahanX, open in Chrome, or use Scan RC / Paste Text."
                                            } else {
                                                "Could not load ${selectedPortal.label} ($desc). Try another portal tab, open in Chrome, or use Scan RC."
                                            }
                                        }
                                    }

                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: SslErrorHandler?,
                                        error: SslError?
                                    ) {
                                        handler?.cancel()
                                        loadErrorMessage = "Secure TLS handshake was rejected by ${selectedPortal.label}. Switch to another portal tab or use Scan RC / Paste Text."
                                    }
                                }
                                loadUrl(selectedPortal.url)
                                webViewRef = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    loadErrorMessage?.let { errMsg ->
                        Surface(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(20.dp)
                                .fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 6.dp,
                            shadowElevation = 8.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WifiOff,
                                    contentDescription = null,
                                    tint = AkOrangeAccent,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = "Portal Connection Blocked / Reset",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = errMsg,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val nextIdx = (selectedPortalIndex + 1) % portals.size
                                            selectedPortalIndex = nextIdx
                                            loadErrorMessage = null
                                            webViewRef?.loadUrl(portals[nextIdx].url)
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Try ${portals[(selectedPortalIndex + 1) % portals.size].label}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(selectedPortal.url)))
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Open Chrome", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            onDismiss()
                                            onSwitchToScanRc()
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Scan RC Photo", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = AkOrangeAccent)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            onDismiss()
                                            onSwitchToPasteText()
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Paste Text", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Bar with Direct Extraction Button
                Surface(
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedIconButton(
                            onClick = {
                                if (webViewRef?.canGoBack() == true) webViewRef?.goBack()
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Web Back", modifier = Modifier.size(18.dp))
                        }

                        OutlinedIconButton(
                            onClick = {
                                loadErrorMessage = null
                                webViewRef?.reload()
                            }
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reload Page", modifier = Modifier.size(18.dp))
                        }

                        Button(
                            onClick = {
                                val wv = webViewRef ?: return@Button
                                wv.evaluateJavascript("(function(){ return document.body ? document.body.innerText : ''; })();") { rawJsResult ->
                                    val extractedText = decodeEvaluateJavascriptResult(rawJsResult)
                                    if (extractedText.isBlank()) {
                                        Toast.makeText(
                                            context,
                                            "Page still loading or empty. Search RC details first, then tap Auto-Fill.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        onExtractPageText(extractedText, selectedPortal.label)
                                    }
                                }
                            },
                            enabled = !isExtracting,
                            colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("rto_webview_extract_btn")
                        ) {
                            if (isExtracting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Extracting RTO Data...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Default.DownloadDone, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Auto-Fill From This Page", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PasteRtoTextDialog(
    initialText: String = "",
    onDismiss: () -> Unit,
    onParseAndAutofill: (String) -> Unit
) {
    val context = LocalContext.current
    var textInput by remember { mutableStateOf(initialText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.ContentPasteGo, contentDescription = null, tint = AkPurplePrimary)
                Text("Paste RTO / RC Text", fontWeight = FontWeight.Black, fontSize = 16.sp)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Copy RC details from Parivahan Vahan, mParivahan, DigiLocker, CarInfo, or WhatsApp and paste below to auto-fill.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (clip.isNotBlank()) {
                                textInput = clip
                            } else {
                                Toast.makeText(context, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Paste from Clipboard", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    label = { Text("RTO / RC Details Text") },
                    placeholder = {
                        Text(
                            "Reg No: MH27AB1234\nMaker's Name: TATA MOTORS LTD\nMaker Model: NEXON XZ+\nMfg Year: 2023\nFuel: DIESEL\nEngine No: ...\nChassis No: ..."
                        )
                    },
                    minLines = 5,
                    maxLines = 9,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rto_paste_text_field")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (textInput.isBlank()) {
                        Toast.makeText(context, "Please paste RTO or RC details first", Toast.LENGTH_SHORT).show()
                    } else {
                        onParseAndAutofill(textInput)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                modifier = Modifier.testTag("rto_paste_apply_btn")
            ) {
                Text("Auto-Fill Fields", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun decodeEvaluateJavascriptResult(raw: String?): String {
    if (raw.isNullOrBlank() || raw == "null") return ""
    return try {
        val parsed = JSONTokener(raw).nextValue()
        parsed?.toString().orEmpty()
    } catch (_: Exception) {
        raw.trim('"')
            .replace("\\n", "\n")
            .replace("\\t", " ")
            .replace("\\\"", "\"")
    }
}
