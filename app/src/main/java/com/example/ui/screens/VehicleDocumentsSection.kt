package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.entity.Vehicle
import com.example.data.entity.VehicleDocument
import com.example.ui.components.GlassCard
import com.example.ui.components.rememberImageSourcePicker
import com.example.ui.theme.AkOrangeAccent
import com.example.ui.theme.AkPurplePastel
import com.example.ui.theme.AkPurplePrimary
import com.example.ui.theme.LocalGlassTheme
import com.example.util.KycDocumentSideCodec
import com.example.util.KycDocumentSides
import com.example.util.PartsDocumentHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val VEHICLE_DOC_CATEGORIES = listOf(
    "Original RC",
    "Aadhaar Card",
    "PAN Card",
    "Insurance Policy",
    "Other KYC"
)

fun LazyListScope.vehicleDocumentsTabItems(
    vehicle: Vehicle,
    documents: List<VehicleDocument>,
    selectedCategoryFilter: String,
    onCategoryFilterChange: (String) -> Unit,
    context: Context,
    onOpenAddModal: (initialCategory: String?) -> Unit,
    onEditDocument: (VehicleDocument) -> Unit,
    onDeleteDocument: (VehicleDocument) -> Unit,
    onPreviewDocument: (VehicleDocument) -> Unit,
    onShareSinglePdf: (VehicleDocument) -> Unit,
    onShareAllPdf: () -> Unit
) {
    val filteredDocs = if (selectedCategoryFilter == "All") {
        documents
    } else {
        documents.filter { it.category.equals(selectedCategoryFilter, ignoreCase = true) }
    }

    item(key = "docs_vault_header") {
        val glass = LocalGlassTheme.current
        val countBadgeBg = if (glass.isDark) Color(0xFF064E3B).copy(alpha = 0.65f) else Color(0xFFD1FAE5)
        val countBadgeFg = if (glass.isDark) Color(0xFF6EE7B7) else Color(0xFF065F46)
        GlassCard(modifier = Modifier.fillMaxWidth(), elevation = 3.dp) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "VEHICLE KYC & DOCUMENT VAULT",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = AkPurplePrimary
                        )
                        Text(
                            text = "Front & Back Photo/PDF Upload • Single-Page Centered PDF with AK Motors Logo",
                            fontSize = 10.5.sp,
                            color = glass.subtleText
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(countBadgeBg)
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "${documents.size} Docs",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = countBadgeFg
                        )
                    }
                }

                // Quick KYC Upload Shortcuts
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(VEHICLE_DOC_CATEGORIES) { cat ->
                        val hasCat = documents.any { it.category.equals(cat, ignoreCase = true) }
                        AssistChip(
                            onClick = { onOpenAddModal(cat) },
                            label = {
                                Text(
                                    text = if (hasCat) "$cat ✓" else "+ $cat",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = if (hasCat) countBadgeBg else glass.pillActiveBg,
                                labelColor = if (hasCat) countBadgeFg else AkPurplePrimary
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onOpenAddModal(null) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("add_vehicle_document_btn"),
                        colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(vertical = 10.dp)
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Upload Front / Back", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    if (documents.isNotEmpty()) {
                        Button(
                            onClick = onShareAllPdf,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("share_all_docs_pdf_btn"),
                            colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share All PDF", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Filter Pills
                val filters = listOf("All") + VEHICLE_DOC_CATEGORIES
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filters) { cat ->
                        FilterChip(
                            selected = selectedCategoryFilter == cat,
                            onClick = { onCategoryFilterChange(cat) },
                            label = { Text(cat, fontSize = 11.sp) }
                        )
                    }
                }
            }
        }
    }

    if (filteredDocs.isEmpty()) {
        item(key = "docs_empty_state") {
            val glass = LocalGlassTheme.current
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = AkPurplePrimary.copy(alpha = 0.65f),
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = if (documents.isEmpty()) "No KYC documents uploaded yet" else "No documents in $selectedCategoryFilter",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Upload Front & Back sides of Original RC, Aadhaar Card, PAN Card, or Insurance Policy as Photo or PDF. Generates clean 1-page centered PDFs with AK Motors logo & vehicle number.",
                        fontSize = 11.5.sp,
                        color = glass.subtleText
                    )
                }
            }
        }
    } else {
        items(filteredDocs, key = { "veh_doc_${it.id}" }) { doc ->
            VehicleDocumentCard(
                doc = doc,
                vehicleReg = vehicle.registrationNumber,
                context = context,
                onPreview = { onPreviewDocument(doc) },
                onSharePdf = { onShareSinglePdf(doc) },
                onEdit = { onEditDocument(doc) },
                onDelete = { onDeleteDocument(doc) }
            )
        }
    }
}

@Composable
private fun DocThumbnailTile(
    uri: String,
    mime: String,
    name: String,
    sideLabel: String,
    context: Context,
    onClick: () -> Unit
) {
    val glass = LocalGlassTheme.current
    val isPdf = KycDocumentSideCodec.isPdfAttachment(uri, mime, name)
    val thumbBg = if (isPdf) {
        if (glass.isDark) Color(0xFF450A0A) else Color(0xFFFEE2E2)
    } else {
        if (glass.isDark) Color(0xFF1E1B4B) else AkPurplePastel
    }
    Box(
        modifier = Modifier
            .size(58.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(thumbBg)
            .border(0.8.dp, glass.cardBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (!isPdf && uri.isNotBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(uri)
                    .size(220)
                    .crossfade(true)
                    .build(),
                contentDescription = "$sideLabel preview",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = if (isPdf) Icons.Default.PictureAsPdf else Icons.Default.Description,
                    contentDescription = null,
                    tint = if (isPdf) Color(0xFFEF4444) else AkPurplePrimary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = if (isPdf) "PDF" else "DOC",
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Black,
                    color = if (isPdf) Color(0xFFEF4444) else AkPurplePrimary
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0xB80F172A))
                .padding(vertical = 1.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = sideLabel,
                fontSize = 7.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
    }
}

@Composable
private fun VehicleDocumentCard(
    doc: VehicleDocument,
    vehicleReg: String,
    context: Context,
    onPreview: () -> Unit,
    onSharePdf: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val glass = LocalGlassTheme.current
    val sides = remember(doc.fileUri, doc.mimeType, doc.fileName) { KycDocumentSideCodec.decode(doc) }
    val uploadedText = remember(doc.uploadedAt) {
        SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date(doc.uploadedAt))
    }
    val sideBadgeBg = if (glass.isDark) Color(0xFF064E3B).copy(alpha = 0.6f) else Color(0xFFD1FAE5)
    val sideBadgeFg = if (glass.isDark) Color(0xFF6EE7B7) else Color(0xFF065F46)
    val deleteBg = if (glass.isDark) Color(0xFF450A0A) else Color(0xFFFEE2E2)

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vehicle_doc_card_${doc.id}"),
        elevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (sides.hasFront) {
                        DocThumbnailTile(
                            uri = sides.frontUri,
                            mime = sides.frontMime,
                            name = sides.frontName,
                            sideLabel = "FRONT",
                            context = context,
                            onClick = onPreview
                        )
                    }
                    if (sides.hasBack) {
                        DocThumbnailTile(
                            uri = sides.backUri,
                            mime = sides.backMime,
                            name = sides.backName,
                            sideLabel = "BACK",
                            context = context,
                            onClick = onPreview
                        )
                    }
                    if (!sides.hasAny) {
                        DocThumbnailTile(
                            uri = "",
                            mime = doc.mimeType,
                            name = doc.fileName,
                            sideLabel = "EMPTY",
                            context = context,
                            onClick = onPreview
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(AkPurplePrimary.copy(alpha = 0.14f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = doc.category,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = AkPurplePrimary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(sideBadgeBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = sides.sideSummaryLabel,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = sideBadgeFg
                            )
                        }
                    }

                    Text(
                        text = doc.title.ifBlank { doc.category },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (doc.documentNumber.isNotBlank()) {
                        Text(
                            text = "Ref No: ${doc.documentNumber}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AkOrangeAccent
                        )
                    }

                    Text(
                        text = "$vehicleReg • $uploadedText",
                        fontSize = 10.sp,
                        color = glass.subtleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (doc.notes.isNotBlank()) {
                        Text(
                            text = doc.notes,
                            fontSize = 10.5.sp,
                            color = glass.subtleText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = glass.cardBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onPreview,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Preview", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = onSharePdf,
                    modifier = Modifier.weight(1.25f),
                    colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Share PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(glass.pillActiveBg)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit Document", tint = AkPurplePrimary, modifier = Modifier.size(17.dp))
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(deleteBg)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete Document", tint = Color(0xFFEF4444), modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
private fun SideUploadSlotCard(
    sideTitle: String,
    uri: String,
    mime: String,
    name: String,
    isBusy: Boolean,
    photoTestTag: String,
    pdfTestTag: String,
    context: Context,
    onPickPhoto: () -> Unit,
    onPickPdf: () -> Unit,
    onClear: () -> Unit
) {
    val glass = LocalGlassTheme.current
    val isPdf = KycDocumentSideCodec.isPdfAttachment(uri, mime, name)
    val attachedBg = if (glass.isDark) Color(0xFF064E3B).copy(alpha = 0.45f) else Color(0xFFECFDF5)
    val attachedFg = if (glass.isDark) Color(0xFF6EE7B7) else Color(0xFF065F46)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (uri.isNotBlank()) Color(0xFF10B981) else glass.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = sideTitle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AkPurplePrimary
                )
                if (uri.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(attachedBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (isPdf) "PDF Ready ✓" else "Photo Ready ✓",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = attachedFg
                            )
                        }
                        IconButton(
                            onClick = onClear,
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Remove $sideTitle",
                                modifier = Modifier.size(15.dp),
                                tint = Color(0xFFEF4444)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onPickPhoto,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(photoTestTag),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 8.dp)
                ) {
                    Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Pick Photo", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onPickPdf,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag(pdfTestTag),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 8.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color(0xFFEF4444))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Pick PDF", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (uri.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(attachedBg)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!isPdf) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(uri).size(180).build(),
                            contentDescription = sideTitle,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(6.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = name.ifBlank { if (isPdf) "Attached PDF" else "Attached Photo" },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = attachedFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Centered automatically on PDF export",
                            fontSize = 9.5.sp,
                            color = attachedFg.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditVehicleDocumentModal(
    vehicleId: String,
    existingDoc: VehicleDocument?,
    initialCategory: String?,
    context: Context,
    onDismiss: () -> Unit,
    onSave: (VehicleDocument) -> Unit
) {
    val scope = rememberCoroutineScope()
    val decodedExisting = remember(existingDoc?.id, existingDoc?.fileUri) {
        existingDoc?.let { KycDocumentSideCodec.decode(it) } ?: KycDocumentSides()
    }
    var category by remember {
        mutableStateOf(existingDoc?.category ?: initialCategory ?: VEHICLE_DOC_CATEGORIES.first())
    }
    var categoryExpanded by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf(existingDoc?.title ?: (initialCategory ?: "")) }
    var documentNumber by remember { mutableStateOf(existingDoc?.documentNumber ?: "") }
    var notes by remember { mutableStateOf(existingDoc?.notes ?: "") }

    var frontUri by remember { mutableStateOf(decodedExisting.frontUri) }
    var frontMime by remember { mutableStateOf(decodedExisting.frontMime) }
    var frontName by remember { mutableStateOf(decodedExisting.frontName) }

    var backUri by remember { mutableStateOf(decodedExisting.backUri) }
    var backMime by remember { mutableStateOf(decodedExisting.backMime) }
    var backName by remember { mutableStateOf(decodedExisting.backName) }

    var isCopyingFile by remember { mutableStateOf(false) }

    val frontPhotoSourcePicker = rememberImageSourcePicker(
        title = "Upload Front Side Photo"
    ) { picked ->
        isCopyingFile = true
        scope.launch {
            val copied = withContext(Dispatchers.IO) {
                PartsDocumentHelper.copyUriToInternalDocument(context, picked, "vehicle_docs", "kyc_front_img")
            }
            isCopyingFile = false
            if (copied != null) {
                frontUri = copied.first
                frontMime = copied.second
                frontName = copied.third
                if (title.isBlank()) title = category
                Toast.makeText(context, "Front photo attached", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not attach Front photo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val frontPdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { picked ->
            isCopyingFile = true
            scope.launch {
                val copied = withContext(Dispatchers.IO) {
                    PartsDocumentHelper.copyUriToInternalDocument(context, picked, "vehicle_docs", "kyc_front_pdf")
                }
                isCopyingFile = false
                if (copied != null) {
                    frontUri = copied.first
                    frontMime = copied.second
                    frontName = copied.third
                    if (title.isBlank()) title = category
                    Toast.makeText(context, "Front PDF attached", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Could not attach Front PDF", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val backPhotoSourcePicker = rememberImageSourcePicker(
        title = "Upload Back Side Photo"
    ) { picked ->
        isCopyingFile = true
        scope.launch {
            val copied = withContext(Dispatchers.IO) {
                PartsDocumentHelper.copyUriToInternalDocument(context, picked, "vehicle_docs", "kyc_back_img")
            }
            isCopyingFile = false
            if (copied != null) {
                backUri = copied.first
                backMime = copied.second
                backName = copied.third
                if (title.isBlank()) title = category
                Toast.makeText(context, "Back photo attached", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not attach Back photo", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val backPdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { picked ->
            isCopyingFile = true
            scope.launch {
                val copied = withContext(Dispatchers.IO) {
                    PartsDocumentHelper.copyUriToInternalDocument(context, picked, "vehicle_docs", "kyc_back_pdf")
                }
                isCopyingFile = false
                if (copied != null) {
                    backUri = copied.first
                    backMime = copied.second
                    backName = copied.third
                    if (title.isBlank()) title = category
                    Toast.makeText(context, "Back PDF attached", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Could not attach Back PDF", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (existingDoc != null) "Edit KYC Document" else "Upload KYC Document",
                        fontWeight = FontWeight.Black,
                        fontSize = 15.sp,
                        color = AkPurplePrimary
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = it }
                ) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Document Type") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable),
                        shape = RoundedCornerShape(10.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        VEHICLE_DOC_CATEGORIES.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    if (title.isBlank() || title == category) title = cat
                                    category = cat
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Document Title (Optional)") },
                    placeholder = { Text("e.g. Original RC / Owner Aadhaar") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    singleLine = true
                )

                OutlinedTextField(
                    value = documentNumber,
                    onValueChange = { documentNumber = it },
                    label = { Text("RC / Aadhaar / PAN / Policy No (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    singleLine = true
                )

                Text(
                    text = "Front & Back Upload (Both copies print centered on 1 page)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )

                if (isCopyingFile) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = AkPurplePrimary)
                }

                SideUploadSlotCard(
                    sideTitle = "FRONT SIDE",
                    uri = frontUri,
                    mime = frontMime,
                    name = frontName,
                    isBusy = isCopyingFile,
                    photoTestTag = "doc_modal_pick_photo_btn",
                    pdfTestTag = "doc_modal_pick_pdf_btn",
                    context = context,
                    onPickPhoto = {
                        frontPhotoSourcePicker.launchChooser()
                    },
                    onPickPdf = {
                        frontPdfPicker.launch(arrayOf("application/pdf"))
                    },
                    onClear = {
                        frontUri = ""
                        frontMime = ""
                        frontName = ""
                    }
                )

                SideUploadSlotCard(
                    sideTitle = "BACK SIDE (Optional)",
                    uri = backUri,
                    mime = backMime,
                    name = backName,
                    isBusy = isCopyingFile,
                    photoTestTag = "doc_modal_pick_back_photo_btn",
                    pdfTestTag = "doc_modal_pick_back_pdf_btn",
                    context = context,
                    onPickPhoto = {
                        backPhotoSourcePicker.launchChooser()
                    },
                    onPickPdf = {
                        backPdfPicker.launch(arrayOf("application/pdf"))
                    },
                    onClear = {
                        backUri = ""
                        backMime = ""
                        backName = ""
                    }
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    maxLines = 2
                )

                Button(
                    onClick = {
                        val sides = KycDocumentSides(
                            frontUri = frontUri,
                            frontMime = frontMime,
                            frontName = frontName,
                            backUri = backUri,
                            backMime = backMime,
                            backName = backName
                        )
                        if (!sides.hasAny) {
                            Toast.makeText(context, "Please upload Front or Back side photo/PDF first", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val (encodedUri, summaryMime, summaryName) = KycDocumentSideCodec.encode(sides)
                        val finalDoc = VehicleDocument(
                            id = existingDoc?.id ?: 0L,
                            vehicleId = vehicleId,
                            category = category,
                            title = title.trim().ifBlank { category },
                            documentNumber = documentNumber.trim(),
                            fileUri = encodedUri,
                            mimeType = summaryMime,
                            fileName = summaryName,
                            isWatermarked = false,
                            notes = notes.trim(),
                            uploadedAt = existingDoc?.uploadedAt ?: System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                        onSave(finalDoc)
                    },
                    enabled = !isCopyingFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("doc_modal_save_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = AkPurplePrimary),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (existingDoc != null) "Update Document" else "Save Document", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun AkMotorsCrestBadge(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(34.dp)) {
        val w = size.width
        val h = size.height
        val crest = Path().apply {
            moveTo(w * 0.50f, h * 0.04f)
            lineTo(w * 0.92f, h * 0.24f)
            lineTo(w * 0.84f, h * 0.72f)
            lineTo(w * 0.50f, h * 0.96f)
            lineTo(w * 0.16f, h * 0.72f)
            lineTo(w * 0.08f, h * 0.24f)
            close()
        }
        drawPath(path = crest, color = Color(0xFFF97316))
        drawPath(path = crest, color = Color.White, style = Stroke(width = 2.4f))

        val inner = Path().apply {
            moveTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.80f, h * 0.30f)
            lineTo(w * 0.74f, h * 0.67f)
            lineTo(w * 0.50f, h * 0.85f)
            lineTo(w * 0.26f, h * 0.67f)
            lineTo(w * 0.20f, h * 0.30f)
            close()
        }
        drawPath(path = inner, color = Color(0xFF1E1B4B))
    }
}

@Composable
private fun SidePreviewBox(
    label: String,
    uri: String,
    mime: String,
    name: String,
    context: Context
) {
    val isPdf = KycDocumentSideCodec.isPdfAttachment(uri, mime, name)
    var pdfFirstPage by remember(uri, isPdf) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(uri, isPdf) {
        if (isPdf && uri.isNotBlank()) {
            pdfFirstPage = withContext(Dispatchers.IO) {
                runCatching {
                    val parsed = Uri.parse(uri)
                    val pfd = when (parsed.scheme) {
                        "content" -> context.contentResolver.openFileDescriptor(parsed, "r")
                        "file" -> parsed.path?.let { File(it) }?.takeIf { it.exists() }?.let {
                            ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY)
                        }
                        else -> File(uri).takeIf { it.exists() }?.let {
                            ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY)
                        }
                    }
                    pfd?.use { desc ->
                        PdfRenderer(desc).use { renderer ->
                            if (renderer.pageCount > 0) {
                                renderer.openPage(0).use { page ->
                                    val targetW = (page.width * 2).coerceIn(500, 1200)
                                    val ratio = page.height.toFloat() / page.width.coerceAtLeast(1)
                                    val targetH = (targetW * ratio).toInt().coerceIn(320, 1600)
                                    Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).also { bmp ->
                                        val c = AndroidCanvas(bmp)
                                        c.drawColor(AndroidColor.WHITE)
                                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    }
                                }
                            } else null
                        }
                    }
                }.getOrNull()
            }
        } else {
            pdfFirstPage = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(10.dp))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFFEEF2FF))
                .padding(horizontal = 10.dp, vertical = 2.dp)
        ) {
            Text(
                text = label,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Black,
                color = Color(0xFF312E81),
                letterSpacing = 0.7.sp
            )
        }

        if (!isPdf && uri.isNotBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(uri).crossfade(true).build(),
                contentDescription = label,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Fit
            )
        } else if (pdfFirstPage != null) {
            Image(
                bitmap = pdfFirstPage!!.asImageBitmap(),
                contentDescription = label,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Fit
            )
        } else {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(36.dp))
                Text(name.ifBlank { "PDF Document" }, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
            }
        }
    }
}

@Composable
fun WatermarkedDocumentPreviewDialog(
    doc: VehicleDocument,
    vehicleReg: String,
    context: Context,
    onDismiss: () -> Unit,
    onShareAsPdf: () -> Unit
) {
    val sides = remember(doc.fileUri, doc.mimeType, doc.fileName) { KycDocumentSideCodec.decode(doc) }

    Dialog(onDismissRequest = onDismiss) {
        GlassCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(
                modifier = Modifier
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Clean Header: ONLY AK Motors Crest Logo + "AK MOTORS" + Vehicle Number
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF1E1B4B)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                AkMotorsCrestBadge()
                                Text(
                                    text = "AK",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    color = Color.White
                                )
                            }
                            Text(
                                text = "AK MOTORS",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Black,
                                color = Color.White,
                                letterSpacing = 0.8.sp
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFF312E81),
                                border = androidx.compose.foundation.BorderStroke(1.dp, AkOrangeAccent)
                            ) {
                                Text(
                                    text = vehicleReg.ifBlank { "VEHICLE" },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    color = Color.White
                                )
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Close Preview", tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                // Centered 1-Page Sheet Preview (Front & Back)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFF8FAFC))
                        .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = doc.category.uppercase(Locale.US),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Black,
                        color = Color(0xFF64748B),
                        letterSpacing = 0.9.sp
                    )

                    if (sides.hasFront) {
                        SidePreviewBox(
                            label = "FRONT SIDE",
                            uri = sides.frontUri,
                            mime = sides.frontMime,
                            name = sides.frontName,
                            context = context
                        )
                    }

                    if (sides.hasBack) {
                        SidePreviewBox(
                            label = "BACK SIDE",
                            uri = sides.backUri,
                            mime = sides.backMime,
                            name = sides.backName,
                            context = context
                        )
                    }

                    if (!sides.hasAny) {
                        Text(
                            text = "No Front/Back document attached",
                            fontSize = 12.sp,
                            color = Color(0xFF64748B),
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }

                Button(
                    onClick = onShareAsPdf,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AkOrangeAccent),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export & Share 1-Page PDF", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
