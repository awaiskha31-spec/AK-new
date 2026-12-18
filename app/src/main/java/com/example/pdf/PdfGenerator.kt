package com.example.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.content.FileProvider
import com.example.data.entity.CustomerPayment
import com.example.data.entity.Estimate
import com.example.data.entity.EstimateItem
import com.example.data.entity.Expense
import com.example.data.entity.InventoryStockItem
import com.example.data.entity.OemPart
import com.example.data.entity.PurchaseOrder
import com.example.data.entity.PurchaseOrderItem
import com.example.data.entity.UsedCarPart
import com.example.data.entity.Vehicle
import com.example.data.entity.VehicleDocument
import com.example.data.entity.VehiclePartRequirement
import com.example.util.KycDocumentSideCodec
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

object PdfGenerator {

    private const val PAGE_WIDTH = 595 // A4 standard width in pt
    private const val PAGE_HEIGHT = 842 // A4 standard height in pt

    /**
     * Render internally at 2x virtual precision (1190 x 1684) scaled by 0.5f onto A4 (595 x 842)
     * so Skia's PDF text layout computes glyph kerning, spacing, and StaticLayout line breaks at ~18-20pt
     * instead of rounding sub-pixel advances at 8-9pt.
     */
    private const val PDF_RENDER_SCALE = 2f
    private fun pt(value: Float): Float = value * PDF_RENDER_SCALE
    private fun ptInt(value: Int): Int = (value * PDF_RENDER_SCALE).toInt()

    private const val MARGIN_LEFT = 30f
    private const val MARGIN_RIGHT = 565f // 595 - 30
    private const val CONTENT_WIDTH = MARGIN_RIGHT - MARGIN_LEFT

    // Executive Dealership / Insurance Palette
    private const val COLOR_NAVY_DARK = 0xFF1E1B4B.toInt()
    private const val COLOR_INDIGO = 0xFF312E81.toInt()
    private const val COLOR_ORANGE = 0xFFF97316.toInt()
    private const val COLOR_AMBER = 0xFFF59E0B.toInt()
    private const val COLOR_SLATE_900 = 0xFF0F172A.toInt()
    private const val COLOR_SLATE_700 = 0xFF334155.toInt()
    private const val COLOR_SLATE_500 = 0xFF64748B.toInt()
    private const val COLOR_ZEBRA = 0xFFF8FAFC.toInt()
    private const val COLOR_CARD_BG = 0xFFF8FAFC.toInt()
    private const val COLOR_BORDER = 0xFFCBD5E1.toInt()
    private const val COLOR_HIGHLIGHT_BG = 0xFFEEF2FF.toInt()
    private const val COLOR_HIGHLIGHT_BORDER = 0xFFA5B4FC.toInt()
    private const val COLOR_GREEN = 0xFF047857.toInt()
    private const val COLOR_RED = 0xFFDC2626.toInt()

    fun formatInr(amount: Double): String {
        val negative = amount < 0
        val absVal = kotlin.math.abs(amount)
        val formatted = String.format(Locale.US, "%.2f", absVal)
        val parts = formatted.split(".")
        val intPart = parts[0]
        val decPart = parts[1]

        val grouped = if (intPart.length <= 3) {
            intPart
        } else {
            val lastThree = intPart.takeLast(3)
            val rest = intPart.dropLast(3)
            val sb = StringBuilder()
            var count = 0
            for (i in rest.length - 1 downTo 0) {
                sb.append(rest[i])
                count++
                if (count % 2 == 0 && i > 0) sb.append(',')
            }
            sb.reverse().append(',').append(lastThree).toString()
        }
        return (if (negative) "-₹" else "₹") + grouped + "." + decPart
    }

    internal fun convertAmountToIndianWords(amount: Double): String {
        val rounded = amount.roundToLong().coerceAtLeast(0L)
        if (rounded == 0L) return "Zero Rupees Only"

        val units = arrayOf(
            "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
            "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
            "Seventeen", "Eighteen", "Nineteen"
        )
        val tens = arrayOf(
            "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"
        )

        fun twoDigits(n: Int): String = when {
            n == 0 -> ""
            n < 20 -> units[n]
            else -> tens[n / 10] + if (n % 10 != 0) " ${units[n % 10]}" else ""
        }

        fun threeDigits(n: Int): String = when {
            n == 0 -> ""
            n < 100 -> twoDigits(n)
            else -> "${units[n / 100]} Hundred" + if (n % 100 != 0) " ${twoDigits(n % 100)}" else ""
        }

        val sb = StringBuilder()
        var n = rounded
        val crore = (n / 10_000_000L).toInt()
        n %= 10_000_000L
        val lakh = (n / 100_000L).toInt()
        n %= 100_000L
        val thousand = (n / 1_000L).toInt()
        val remainder = (n % 1_000L).toInt()

        if (crore > 0) sb.append(threeDigits(crore)).append(" Crore ")
        if (lakh > 0) sb.append(twoDigits(lakh)).append(" Lakh ")
        if (thousand > 0) sb.append(twoDigits(thousand)).append(" Thousand ")
        if (remainder > 0) sb.append(threeDigits(remainder))

        return sb.toString().trim() + " Rupees Only"
    }

    private val TYPEFACE_SANS_REGULAR: Typeface by lazy { Typeface.create("sans-serif", Typeface.NORMAL) }
    private val TYPEFACE_SANS_MEDIUM: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val TYPEFACE_SANS_BOLD: Typeface by lazy { Typeface.create("sans-serif", Typeface.BOLD) }

    private fun startScaledPage(pdfDoc: PdfDocument, pageNum: Int): Pair<PdfDocument.Page, Canvas> {
        val page = pdfDoc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
        val canvas = page.canvas.apply {
            scale(1f / PDF_RENDER_SCALE, 1f / PDF_RENDER_SCALE)
        }
        return page to canvas
    }

    private fun rectPt(left: Float, top: Float, right: Float, bottom: Float): RectF =
        RectF(pt(left), pt(top), pt(right), pt(bottom))

    private fun configurePdfPaint(paint: Paint) {
        paint.isAntiAlias = true
        paint.isSubpixelText = true
        paint.isLinearText = true
    }

    private fun cleanBodyTextPaint(
        sizePt: Float = 9.2f,
        col: Int = COLOR_SLATE_700,
        spacing: Float = 0.03f
    ): TextPaint = TextPaint().apply {
        configurePdfPaint(this)
        color = col
        textSize = pt(sizePt)
        typeface = TYPEFACE_SANS_REGULAR
        letterSpacing = spacing
    }

    private fun cleanMediumTextPaint(
        sizePt: Float = 9.2f,
        col: Int = COLOR_SLATE_900,
        spacing: Float = 0.035f
    ): TextPaint = TextPaint().apply {
        configurePdfPaint(this)
        color = col
        textSize = pt(sizePt)
        typeface = TYPEFACE_SANS_MEDIUM
        letterSpacing = spacing
    }

    private fun cleanBoldTextPaint(
        sizePt: Float = 9.4f,
        col: Int = COLOR_SLATE_900,
        spacing: Float = 0.045f
    ): TextPaint = TextPaint().apply {
        configurePdfPaint(this)
        color = col
        textSize = pt(sizePt)
        typeface = TYPEFACE_SANS_BOLD
        letterSpacing = spacing
    }

    private fun cleanRightPaint(
        sizePt: Float = 9.0f,
        col: Int = COLOR_SLATE_700,
        bold: Boolean = false,
        medium: Boolean = false
    ): Paint = Paint().apply {
        configurePdfPaint(this)
        color = col
        textSize = pt(sizePt)
        typeface = when {
            bold -> TYPEFACE_SANS_BOLD
            medium -> TYPEFACE_SANS_MEDIUM
            else -> TYPEFACE_SANS_REGULAR
        }
        letterSpacing = when {
            bold -> 0.04f
            medium -> 0.03f
            else -> 0.025f
        }
        textAlign = Paint.Align.RIGHT
    }

    private fun cleanLabelPaint(
        sizePt: Float = 7.8f,
        col: Int = COLOR_SLATE_500
    ): Paint = Paint().apply {
        configurePdfPaint(this)
        color = col
        textSize = pt(sizePt)
        typeface = TYPEFACE_SANS_MEDIUM
        letterSpacing = 0.06f
    }

    private fun cleanHeaderPaint(
        sizePt: Float = 8.2f,
        align: Paint.Align = Paint.Align.LEFT
    ): Paint = Paint().apply {
        configurePdfPaint(this)
        color = Color.WHITE
        textSize = pt(sizePt)
        typeface = TYPEFACE_SANS_MEDIUM
        letterSpacing = 0.055f
        textAlign = align
    }

    private fun fillPaint(col: Int): Paint = Paint().apply {
        color = col
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private fun strokePaint(col: Int, widthPt: Float = 0.8f): Paint = Paint().apply {
        color = col
        style = Paint.Style.STROKE
        strokeWidth = pt(widthPt)
        isAntiAlias = true
    }

    private fun buildStaticLayout(text: String, paint: TextPaint, widthPt: Int): StaticLayout {
        val safeWidth = ptInt(widthPt).coerceAtLeast(32)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(pt(3.6f), 1.24f)
            .setIncludePad(false)
            .build()
    }

    private fun layoutHeightPt(layout: StaticLayout): Float = layout.height / PDF_RENDER_SCALE

    private val GENERIC_OEM_VALUES = setOf("", "oem", "oem genuine", "n/a", "uploaded", "-")

    private fun stripQualitySuffix(rawName: String): String {
        val trimmed = rawName.trim()
        val match = Regex("""^(.*)\s*\((OEM Genuine|OES|Aftermarket|Used / Tested|Used)\)\s*$""", RegexOption.IGNORE_CASE).find(trimmed)
        return match?.groupValues?.get(1)?.trim() ?: trimmed
    }

    fun buildVorPartKeys(requirements: List<VehiclePartRequirement>): Set<String> {
        val keys = HashSet<String>()
        requirements.forEach { req ->
            if (req.priority.equals("VOR", ignoreCase = true)) {
                val rawNorm = req.partName.trim().lowercase()
                val cleanNorm = stripQualitySuffix(req.partName).lowercase()
                val oemNorm = req.oemNumber.trim().lowercase()
                if (rawNorm.isNotEmpty()) keys.add("name:$rawNorm")
                if (cleanNorm.isNotEmpty()) keys.add("name:$cleanNorm")
                if (oemNorm !in GENERIC_OEM_VALUES) {
                    keys.add("pair:$rawNorm|$oemNorm")
                    keys.add("pair:$cleanNorm|$oemNorm")
                }
            }
        }
        return keys
    }

    fun buildVorPartKeysFromItems(items: List<Pair<String, String>>): Set<String> {
        val keys = HashSet<String>()
        items.forEach { (partName, oemNumber) ->
            val rawNorm = partName.trim().lowercase()
            val cleanNorm = stripQualitySuffix(partName).lowercase()
            val oemNorm = oemNumber.trim().lowercase()
            if (rawNorm.isNotEmpty()) keys.add("name:$rawNorm")
            if (cleanNorm.isNotEmpty()) keys.add("name:$cleanNorm")
            if (oemNorm !in GENERIC_OEM_VALUES) {
                keys.add("pair:$rawNorm|$oemNorm")
                keys.add("pair:$cleanNorm|$oemNorm")
            }
        }
        return keys
    }

    fun isItemVor(partName: String, oemNumber: String, vorPartKeys: Set<String>): Boolean {
        if (vorPartKeys.isEmpty()) return false
        val rawNorm = partName.trim().lowercase()
        val cleanNorm = stripQualitySuffix(partName).lowercase()
        val oemNorm = oemNumber.trim().lowercase()
        if (oemNorm !in GENERIC_OEM_VALUES) {
            if ("pair:$rawNorm|$oemNorm" in vorPartKeys || "pair:$cleanNorm|$oemNorm" in vorPartKeys) {
                return true
            }
        }
        return "name:$rawNorm" in vorPartKeys || "name:$cleanNorm" in vorPartKeys
    }

    private fun buildVorDescLayout(
        descText: String,
        isVor: Boolean,
        normalPaint: TextPaint,
        boldPaint: TextPaint,
        widthPt: Int
    ): StaticLayout {
        if (!isVor) return buildStaticLayout(descText, normalPaint, widthPt)
        val labeledText = "$descText  [VOR]"
        val spannable = SpannableStringBuilder(labeledText).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, labeledText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(
                ForegroundColorSpan(0xFF991B1B.toInt()),
                descText.length + 2,
                labeledText.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        val safeWidth = ptInt(widthPt).coerceAtLeast(32)
        return StaticLayout.Builder.obtain(spannable, 0, spannable.length, boldPaint, safeWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(pt(3.6f), 1.24f)
            .setIncludePad(false)
            .build()
    }

    data class VehicleBillEstimateBundle(
        val estimate: Estimate,
        val items: List<EstimateItem>
    ) {
        val partsSubtotal: Double
            get() = items.sumOf {
                val rate = if (it.sellingPrice > 0) it.sellingPrice else it.purchasePrice
                it.quantity * rate
            }
        val workshopCharges: Double
            get() = estimate.labourCharges + estimate.dentingCharges +
                estimate.paintingCharges + estimate.mechanicalCharges + estimate.otherCharges
        val estimateTotal: Double
            get() = (partsSubtotal + workshopCharges - estimate.discount).coerceAtLeast(0.0)
    }

    data class VehicleBillTotals(
        val estimateAmount: Double,
        val expensesAmount: Double,
        val usedPartsAmount: Double,
        val grandBillTotal: Double,
        val paymentsReceived: Double,
        val balanceDue: Double
    )

    fun computeVehicleBillTotals(
        estimateBundles: List<VehicleBillEstimateBundle>,
        expenses: List<Expense>,
        usedParts: List<UsedCarPart>,
        payments: List<CustomerPayment>
    ): VehicleBillTotals {
        val estAmt = estimateBundles.sumOf { it.estimateTotal }
        val expAmt = expenses.sumOf { it.amount }
        val usedAmt = usedParts.sumOf { it.agreedPrice }
        val grand = (estAmt + expAmt + usedAmt).coerceAtLeast(0.0)
        val paid = payments.sumOf { it.amount }.coerceAtLeast(0.0)
        val due = (grand - paid).coerceAtLeast(0.0)
        return VehicleBillTotals(
            estimateAmount = estAmt,
            expensesAmount = expAmt,
            usedPartsAmount = usedAmt,
            grandBillTotal = grand,
            paymentsReceived = paid,
            balanceDue = due
        )
    }

    // --- Customer / Distribution Estimate PDF (Executive A4 Theme, Single Price Mode) ---
    fun generateCustomerEstimatePdf(
        context: Context,
        estimate: Estimate,
        items: List<EstimateItem>,
        vorPartKeys: Set<String> = emptySet()
    ): File {
        val pdfDoc = PdfDocument()
        var pageNum = 1
        var (page, canvas) = startScaledPage(pdfDoc, pageNum)

        drawExecutiveHeader(
            canvas = canvas,
            docTitle = "REPAIR ESTIMATE",
            docSubBadge = estimate.estimateNumber
        )

        val bodyPaint = cleanBodyTextPaint(9.1f, COLOR_SLATE_700)
        val mediumPaint = cleanMediumTextPaint(9.1f, COLOR_SLATE_900)
        val boldDescPaint = cleanBoldTextPaint(9.1f, COLOR_SLATE_900)
        val rightPaint = cleanRightPaint(9.0f, COLOR_SLATE_700)
        val rightMediumPaint = cleanRightPaint(9.1f, COLOR_SLATE_900, medium = true)
        val rightRedPaint = cleanRightPaint(9.1f, COLOR_RED, bold = true)
        val labelPaint = cleanLabelPaint(7.6f, COLOR_SLATE_500)
        val thPaint = fillPaint(COLOR_NAVY_DARK)
        val thTextLeft = cleanHeaderPaint(8.1f, Paint.Align.LEFT)
        val thTextRight = cleanHeaderPaint(8.1f, Paint.Align.RIGHT)
        val zebraPaint = fillPaint(COLOR_ZEBRA)
        val gridLinePaint = strokePaint(COLOR_BORDER, 0.6f)

        // Column X Coordinates for 535pt usable width (30..565) with spacious gaps
        val colSr = 36f
        val colDesc = 56f
        val descWidth = 184
        val colOem = 250f
        val oemWidth = 96
        val colQtyRight = 386f
        val colRateRight = 468f
        val colAmountRight = 558f

        fun drawCustomerTableHeader(targetCanvas: Canvas, topY: Float): Float {
            val rect = rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 27f)
            targetCanvas.drawRoundRect(rect, pt(4f), pt(4f), thPaint)
            val baseline = pt(topY + 17f)
            targetCanvas.drawText("#", pt(colSr), baseline, thTextLeft)
            targetCanvas.drawText("SPARE PART DESCRIPTION", pt(colDesc), baseline, thTextLeft)
            targetCanvas.drawText("OEM PART NO.", pt(colOem), baseline, thTextLeft)
            targetCanvas.drawText("QTY", pt(colQtyRight), baseline, thTextRight)
            targetCanvas.drawText("RATE (₹)", pt(colRateRight), baseline, thTextRight)
            targetCanvas.drawText("AMOUNT (₹)", pt(colAmountRight), baseline, thTextRight)
            return topY + 30f
        }

        fun startNextCustomerPage(titleSuffix: String = "REPAIR ESTIMATE (CONT.)"): Float {
            drawPageFooter(canvas, pageNum)
            pdfDoc.finishPage(page)
            pageNum++
            val next = startScaledPage(pdfDoc, pageNum)
            page = next.first
            canvas = next.second
            drawExecutiveHeader(canvas, titleSuffix, estimate.estimateNumber)
            return 128f
        }

        // Structured 2-Column Customer & Vehicle Meta Card
        var y = 126f
        val cardTop = y
        val cardHeight = 82f
        val metaRect = rectPt(MARGIN_LEFT, cardTop, MARGIN_RIGHT, cardTop + cardHeight)
        canvas.drawRoundRect(metaRect, pt(6f), pt(6f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(metaRect, pt(6f), pt(6f), strokePaint(COLOR_BORDER, 0.9f))

        val midX = MARGIN_LEFT + CONTENT_WIDTH * 0.50f
        canvas.drawLine(pt(midX), pt(cardTop + 10f), pt(midX), pt(cardTop + cardHeight - 10f), gridLinePaint)

        // Left Column: Recipient / Customer Info
        canvas.drawText("ESTIMATE TO / RECIPIENT", pt(MARGIN_LEFT + 12f), pt(cardTop + 17f), labelPaint)
        canvas.drawText(
            estimate.customerName.ifBlank { "Walk-In / Insurance Customer" }.take(32),
            pt(MARGIN_LEFT + 12f),
            pt(cardTop + 34f),
            cleanBoldTextPaint(10.0f, COLOR_SLATE_900)
        )
        canvas.drawText("Mobile: ${estimate.customerMobile.ifBlank { "N/A" }}", pt(MARGIN_LEFT + 12f), pt(cardTop + 51f), bodyPaint)
        canvas.drawText("Date: ${estimate.estimateDate}   •   Status: ${estimate.estimateStatus}", pt(MARGIN_LEFT + 12f), pt(cardTop + 67f), bodyPaint)

        // Right Column: Vehicle Details
        canvas.drawText("VEHICLE & CLAIM DETAILS", pt(midX + 12f), pt(cardTop + 17f), labelPaint)
        canvas.drawText(
            estimate.registrationNumber.ifBlank { "N/A" },
            pt(midX + 12f),
            pt(cardTop + 34f),
            cleanBoldTextPaint(10.8f, COLOR_INDIGO)
        )
        val modelLine = "${estimate.makeAndModel} ${estimate.variant}".trim().take(34)
        canvas.drawText("Model: $modelLine", pt(midX + 12f), pt(cardTop + 51f), bodyPaint)
        canvas.drawText("Estimate Ref: ${estimate.estimateNumber}", pt(midX + 12f), pt(cardTop + 67f), bodyPaint)

        y = drawCustomerTableHeader(canvas, cardTop + cardHeight + 14f)

        var partsTotal = 0.0
        val maxRowBottomY = PAGE_HEIGHT - 64f

        items.forEachIndexed { index, item ->
            val descText = item.partName.ifBlank { "Spare Part" }
            val isVor = isItemVor(item.partName, item.oemNumber, vorPartKeys)
            val descLayout = buildVorDescLayout(descText, isVor, mediumPaint, boldDescPaint, descWidth)
            val oemText = item.oemNumber.ifBlank { "OEM Genuine" }
            val oemLayout = buildStaticLayout(oemText, bodyPaint, oemWidth)
            val contentHeightPt = maxOf(layoutHeightPt(descLayout), layoutHeightPt(oemLayout))
            val rowHeight = maxOf(28f, contentHeightPt + 16f)

            if (y + rowHeight > maxRowBottomY) {
                val contTop = startNextCustomerPage()
                y = drawCustomerTableHeader(canvas, contTop)
            }

            val effectiveRate = if (item.sellingPrice > 0) item.sellingPrice else item.purchasePrice
            val rowAmount = item.quantity * effectiveRate
            partsTotal += rowAmount

            if (index % 2 == 1) {
                canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowHeight), zebraPaint)
            }

            val textTop = y + 8f
            val firstLineY = pt(textTop + 10.5f)

            canvas.drawText("${index + 1}", pt(colSr), firstLineY, bodyPaint)

            canvas.save()
            canvas.translate(pt(colDesc), pt(textTop))
            descLayout.draw(canvas)
            canvas.restore()

            canvas.save()
            canvas.translate(pt(colOem), pt(textTop))
            oemLayout.draw(canvas)
            canvas.restore()

            canvas.drawText("${item.quantity}", pt(colQtyRight), firstLineY, rightPaint)
            canvas.drawText(formatInr(effectiveRate), pt(colRateRight), firstLineY, rightPaint)
            canvas.drawText(formatInr(rowAmount), pt(colAmountRight), firstLineY, rightMediumPaint)

            canvas.drawLine(pt(MARGIN_LEFT), pt(y + rowHeight), pt(MARGIN_RIGHT), pt(y + rowHeight), gridLinePaint)
            y += rowHeight
        }

        // Totals + Amount in Words + Signature Block
        val chargesLines = listOfNotNull(
            "Spare Parts Subtotal" to partsTotal,
            if (estimate.labourCharges > 0) "Labour Charges" to estimate.labourCharges else null,
            if (estimate.dentingCharges > 0) "Denting & Sheet Metal" to estimate.dentingCharges else null,
            if (estimate.paintingCharges > 0) "Painting & Primer Work" to estimate.paintingCharges else null,
            if (estimate.mechanicalCharges > 0) "Mechanical & Electrical" to estimate.mechanicalCharges else null,
            if (estimate.otherCharges > 0) "Consumables / Other" to estimate.otherCharges else null,
            if (estimate.discount > 0) "Special Discount (-)" to -estimate.discount else null
        )

        val summaryBlockHeight = chargesLines.size * 19f + 50f
        val footerAreaNeeded = maxOf(summaryBlockHeight, 128f) + 98f

        if (y + footerAreaNeeded > PAGE_HEIGHT - 36f) {
            y = startNextCustomerPage("ESTIMATE SUMMARY")
        } else {
            y += 16f
        }

        val grandTotal = (
            partsTotal + estimate.labourCharges + estimate.dentingCharges +
                estimate.paintingCharges + estimate.mechanicalCharges + estimate.otherCharges -
                estimate.discount
            ).coerceAtLeast(0.0)

        val summaryTop = y
        // Left Side: Amount in Words + Remarks
        val leftBoxWidth = 260f
        val wordsBox = rectPt(MARGIN_LEFT, summaryTop, MARGIN_LEFT + leftBoxWidth, summaryTop + 56f)
        canvas.drawRoundRect(wordsBox, pt(5f), pt(5f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(wordsBox, pt(5f), pt(5f), strokePaint(COLOR_BORDER, 0.8f))
        canvas.drawText("AMOUNT IN WORDS (INR)", pt(MARGIN_LEFT + 10f), pt(summaryTop + 15f), labelPaint)
        val wordsLayout = buildStaticLayout(convertAmountToIndianWords(grandTotal), mediumPaint, (leftBoxWidth - 20f).toInt())
        canvas.save()
        canvas.translate(pt(MARGIN_LEFT + 10f), pt(summaryTop + 22f))
        wordsLayout.draw(canvas)
        canvas.restore()

        var leftCursorY = summaryTop + 66f
        if (estimate.internalRemarks.isNotBlank()) {
            canvas.drawText("ESTIMATE NOTES", pt(MARGIN_LEFT), pt(leftCursorY), labelPaint)
            leftCursorY += 6f
            val notesLayout = buildStaticLayout(estimate.internalRemarks, bodyPaint, leftBoxWidth.toInt())
            canvas.save()
            canvas.translate(pt(MARGIN_LEFT), pt(leftCursorY))
            notesLayout.draw(canvas)
            canvas.restore()
            leftCursorY += layoutHeightPt(notesLayout) + 12f
        }

        // Right Side: Financial Summary Box
        val sumLeft = MARGIN_LEFT + leftBoxWidth + 14f
        val sumCardRect = rectPt(sumLeft, summaryTop, MARGIN_RIGHT, summaryTop + summaryBlockHeight)
        canvas.drawRoundRect(sumCardRect, pt(6f), pt(6f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(sumCardRect, pt(6f), pt(6f), strokePaint(COLOR_BORDER, 0.8f))

        var sumY = summaryTop + 20f
        chargesLines.forEachIndexed { idx, (label, value) ->
            val labelTextPaint = if (idx == 0) mediumPaint else bodyPaint
            val valueTextPaint = when {
                value < 0 -> rightRedPaint
                idx == 0 -> rightMediumPaint
                else -> rightPaint
            }
            canvas.drawText(label, pt(sumLeft + 12f), pt(sumY), labelTextPaint)
            canvas.drawText(formatInr(value), pt(MARGIN_RIGHT - 12f), pt(sumY), valueTextPaint)
            sumY += 19f
        }

        // Grand Estimate Highlight Band inside Summary Card
        val gtRect = rectPt(sumLeft + 6f, sumY - 4f, MARGIN_RIGHT - 6f, sumY + 26f)
        canvas.drawRoundRect(gtRect, pt(5f), pt(5f), fillPaint(COLOR_NAVY_DARK))
        val gtLabelPaint = cleanHeaderPaint(9.8f, Paint.Align.LEFT)
        val gtAmtPaint = cleanRightPaint(11.2f, COLOR_AMBER, bold = true)
        canvas.drawText("GRAND ESTIMATE", pt(sumLeft + 14f), pt(sumY + 15f), gtLabelPaint)
        canvas.drawText(formatInr(grandTotal), pt(MARGIN_RIGHT - 14f), pt(sumY + 15f), gtAmtPaint)

        // Terms & Framed Dual Signatory Boxes near Bottom
        val termsTop = maxOf(maxOf(leftCursorY, summaryTop + summaryBlockHeight) + 16f, PAGE_HEIGHT - 134f)
        val termPaint = cleanBodyTextPaint(8.1f, COLOR_SLATE_500, spacing = 0.025f)
        canvas.drawText("TERMS & CONDITIONS", pt(MARGIN_LEFT), pt(termsTop), labelPaint)
        canvas.drawText("1. Estimate valid for 15 days from issue date. Prices are net estimates.", pt(MARGIN_LEFT), pt(termsTop + 14f), termPaint)
        canvas.drawText("2. OEM spare parts are procured upon customer / surveyor approval.", pt(MARGIN_LEFT), pt(termsTop + 27f), termPaint)
        canvas.drawText("3. Additional damages found during dismantling will be supplemented separately.", pt(MARGIN_LEFT), pt(termsTop + 40f), termPaint)

        val sigBoxTop = termsTop + 50f
        val sigBoxHeight = 46f
        val sigWidth = 212f
        val custSigBox = rectPt(MARGIN_LEFT, sigBoxTop, MARGIN_LEFT + sigWidth, sigBoxTop + sigBoxHeight)
        val authSigBox = rectPt(MARGIN_RIGHT - sigWidth, sigBoxTop, MARGIN_RIGHT, sigBoxTop + sigBoxHeight)

        val sigStroke = strokePaint(COLOR_BORDER, 0.8f)
        canvas.drawRoundRect(custSigBox, pt(4f), pt(4f), sigStroke)
        canvas.drawRoundRect(authSigBox, pt(4f), pt(4f), sigStroke)

        canvas.drawText("Customer / Surveyor Acceptance", pt(MARGIN_LEFT + 10f), pt(sigBoxTop + sigBoxHeight - 9f), termPaint)
        canvas.drawText("For AK MOTORS AMRAVATI (Auth. Sign)", pt(MARGIN_RIGHT - sigWidth + 10f), pt(sigBoxTop + sigBoxHeight - 9f), cleanMediumTextPaint(8.2f, COLOR_SLATE_900))

        drawPageFooter(canvas, pageNum)
        pdfDoc.finishPage(page)

        val safeReg = estimate.registrationNumber.replace(Regex("[^A-Za-z0-9_-]"), "")
        val suffix = estimate.estimateNumber.takeLast(4).replace(Regex("[^A-Za-z0-9_-]"), "")
        val fileName = "AKM_EST_${safeReg}_${suffix}.pdf"
        val file = File(context.cacheDir, fileName)
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    // --- Internal Estimate PDF (Includes Purchase Price, Margins & Gross Profit, Multi-page) ---
    fun generateInternalEstimatePdf(
        context: Context,
        estimate: Estimate,
        items: List<EstimateItem>,
        vorPartKeys: Set<String> = emptySet()
    ): File {
        val pdfDoc = PdfDocument()
        var pageNum = 1
        var (page, canvas) = startScaledPage(pdfDoc, pageNum)

        drawExecutiveHeader(canvas, "INTERNAL PROFIT AUDIT", estimate.estimateNumber)

        val textPaint = cleanBodyTextPaint(8.6f, COLOR_SLATE_700)
        val mediumPaint = cleanMediumTextPaint(8.6f, COLOR_SLATE_900)
        val boldPaint = cleanBoldTextPaint(9.0f, COLOR_SLATE_900)
        val boldDescPaint = cleanBoldTextPaint(8.6f, COLOR_SLATE_900)
        val rightPaint = cleanRightPaint(8.6f, COLOR_SLATE_700)
        val rightMediumPaint = cleanRightPaint(8.6f, COLOR_SLATE_900, medium = true)
        val rightGreenPaint = cleanRightPaint(8.6f, COLOR_GREEN, bold = true)
        val rightRedPaint = cleanRightPaint(8.6f, COLOR_RED, bold = true)
        val thPaint = fillPaint(COLOR_NAVY_DARK)
        val thTextLeft = cleanHeaderPaint(7.8f, Paint.Align.LEFT)
        val thTextRight = cleanHeaderPaint(7.8f, Paint.Align.RIGHT)
        val zebraPaint = fillPaint(COLOR_ZEBRA)
        val linePaint = strokePaint(COLOR_BORDER, 0.6f)

        fun drawInternalTableHeader(targetCanvas: Canvas, topY: Float): Float {
            val headerRect = rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 26f)
            targetCanvas.drawRoundRect(headerRect, pt(4f), pt(4f), thPaint)
            val baseY = pt(topY + 16.5f)
            targetCanvas.drawText("#", pt(35f), baseY, thTextLeft)
            targetCanvas.drawText("PART DESCRIPTION", pt(52f), baseY, thTextLeft)
            targetCanvas.drawText("OEM NO", pt(202f), baseY, thTextLeft)
            targetCanvas.drawText("QTY", pt(304f), baseY, thTextRight)
            targetCanvas.drawText("BUY ₹", pt(364f), baseY, thTextRight)
            targetCanvas.drawText("SELL ₹", pt(426f), baseY, thTextRight)
            targetCanvas.drawText("BUY TOT", pt(492f), baseY, thTextRight)
            targetCanvas.drawText("PROFIT ₹", pt(559f), baseY, thTextRight)
            return topY + 29f
        }

        var y = 124f
        val confBanner = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 22f)
        canvas.drawRoundRect(confBanner, pt(4f), pt(4f), fillPaint(0xFFFEE2E2.toInt()))
        canvas.drawText(
            "CONFIDENTIAL MANAGEMENT AUDIT — INTERNAL USE ONLY",
            pt(MARGIN_LEFT + 10f),
            pt(y + 14.5f),
            cleanBoldTextPaint(8.6f, COLOR_RED, spacing = 0.045f)
        )
        y += 28f

        canvas.drawText(
            "Estimate: ${estimate.estimateNumber}   |   Reg: ${estimate.registrationNumber}   |   Model: ${estimate.makeAndModel}",
            pt(MARGIN_LEFT),
            pt(y + 10f),
            mediumPaint
        )
        y += 22f

        y = drawInternalTableHeader(canvas, y)
        var totalPurchase = 0.0
        var totalSelling = 0.0

        items.forEachIndexed { i, it ->
            val isVor = isItemVor(it.partName, it.oemNumber, vorPartKeys)
            val descLayout = buildVorDescLayout(it.partName.ifBlank { "Spare Part" }, isVor, mediumPaint, boldDescPaint, 142)
            val oemLayout = buildStaticLayout(it.oemNumber.ifBlank { "OEM" }, textPaint, 76)
            val rowHeight = maxOf(26f, maxOf(layoutHeightPt(descLayout), layoutHeightPt(oemLayout)) + 15f)

            if (y + rowHeight > PAGE_HEIGHT - 60f) {
                drawPageFooter(canvas, pageNum)
                pdfDoc.finishPage(page)
                pageNum++
                val next = startScaledPage(pdfDoc, pageNum)
                page = next.first
                canvas = next.second
                drawExecutiveHeader(canvas, "INTERNAL AUDIT (CONT.)", estimate.estimateNumber)
                y = drawInternalTableHeader(canvas, 126f)
            }

            val pTot = it.quantity * it.purchasePrice
            val sTot = it.quantity * it.sellingPrice
            val profit = sTot - pTot
            totalPurchase += pTot
            totalSelling += sTot

            if (i % 2 == 1) {
                canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowHeight), zebraPaint)
            }

            val topOffset = y + 7.5f
            val baseLine = pt(topOffset + 10f)
            canvas.drawText("${i + 1}", pt(35f), baseLine, textPaint)

            canvas.save()
            canvas.translate(pt(52f), pt(topOffset))
            descLayout.draw(canvas)
            canvas.restore()

            canvas.save()
            canvas.translate(pt(202f), pt(topOffset))
            oemLayout.draw(canvas)
            canvas.restore()

            canvas.drawText("${it.quantity}", pt(304f), baseLine, rightPaint)
            canvas.drawText(formatInr(it.purchasePrice), pt(364f), baseLine, rightPaint)
            canvas.drawText(formatInr(it.sellingPrice), pt(426f), baseLine, rightPaint)
            canvas.drawText(formatInr(pTot), pt(492f), baseLine, rightPaint)
            canvas.drawText(formatInr(profit), pt(559f), baseLine, if (profit >= 0) rightGreenPaint else rightRedPaint)
            canvas.drawLine(pt(MARGIN_LEFT), pt(y + rowHeight), pt(MARGIN_RIGHT), pt(y + rowHeight), linePaint)

            y += rowHeight
        }

        if (y > PAGE_HEIGHT - 175f) {
            drawPageFooter(canvas, pageNum)
            pdfDoc.finishPage(page)
            pageNum++
            val next = startScaledPage(pdfDoc, pageNum)
            page = next.first
            canvas = next.second
            drawExecutiveHeader(canvas, "INTERNAL PROFIT SUMMARY", estimate.estimateNumber)
            y = 128f
        } else {
            y += 16f
        }

        val grossPartsProfit = totalSelling - totalPurchase
        val labourTotal = estimate.labourCharges + estimate.dentingCharges +
            estimate.paintingCharges + estimate.mechanicalCharges + estimate.otherCharges
        val netGarageProfit = grossPartsProfit + labourTotal - estimate.discount

        val auditRect = rectPt(264f, y, MARGIN_RIGHT, y + 122f)
        canvas.drawRoundRect(auditRect, pt(6f), pt(6f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(auditRect, pt(6f), pt(6f), strokePaint(COLOR_BORDER, 0.8f))

        canvas.drawText("Total Parts Purchase Cost:", pt(278f), pt(y + 22f), textPaint)
        canvas.drawText(formatInr(totalPurchase), pt(552f), pt(y + 22f), rightMediumPaint)

        canvas.drawText("Total Parts Selling Price:", pt(278f), pt(y + 40f), textPaint)
        canvas.drawText(formatInr(totalSelling), pt(552f), pt(y + 40f), rightMediumPaint)

        canvas.drawText("Gross Parts Profit Margin:", pt(278f), pt(y + 58f), boldPaint)
        canvas.drawText(formatInr(grossPartsProfit), pt(552f), pt(y + 58f), rightGreenPaint)

        canvas.drawText("Labour & Bodywork Total:", pt(278f), pt(y + 76f), textPaint)
        canvas.drawText(formatInr(labourTotal), pt(552f), pt(y + 76f), rightPaint)

        val netRect = rectPt(270f, y + 86f, MARGIN_RIGHT - 6f, y + 116f)
        canvas.drawRoundRect(netRect, pt(5f), pt(5f), fillPaint(COLOR_NAVY_DARK))
        canvas.drawText("TOTAL ESTIMATED PROFIT", pt(280f), pt(y + 105f), cleanHeaderPaint(9.6f, Paint.Align.LEFT))
        canvas.drawText(formatInr(netGarageProfit), pt(550f), pt(y + 105f), cleanRightPaint(11.0f, COLOR_AMBER, bold = true))

        drawPageFooter(canvas, pageNum)
        pdfDoc.finishPage(page)

        val safeReg = estimate.registrationNumber.replace(Regex("[^A-Za-z0-9_-]"), "")
        val suffix = estimate.estimateNumber.takeLast(4).replace(Regex("[^A-Za-z0-9_-]"), "")
        val fileName = "AKM_INTERNAL_EST_${safeReg}_${suffix}.pdf"
        val file = File(context.cacheDir, fileName)
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    // --- Purchase Order PDF (Multi-page Pagination & Executive Theme) ---
    fun generatePurchaseOrderPdf(
        context: Context,
        po: PurchaseOrder,
        items: List<PurchaseOrderItem>
    ): File {
        val pdfDoc = PdfDocument()
        var pageNum = 1
        var (page, canvas) = startScaledPage(pdfDoc, pageNum)

        drawExecutiveHeader(canvas, "PURCHASE ORDER", po.poNumber)

        val textPaint = cleanBodyTextPaint(9.0f, COLOR_SLATE_700)
        val mediumPaint = cleanMediumTextPaint(9.0f, COLOR_SLATE_900)
        val rightPaint = cleanRightPaint(9.0f, COLOR_SLATE_700)
        val rightMediumPaint = cleanRightPaint(9.0f, COLOR_SLATE_900, medium = true)
        val linePaint = strokePaint(COLOR_BORDER, 0.6f)
        val zebraPaint = fillPaint(COLOR_ZEBRA)

        fun drawPoHeader(target: Canvas, topY: Float): Float {
            val thRect = rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 27f)
            target.drawRoundRect(thRect, pt(4f), pt(4f), fillPaint(COLOR_NAVY_DARK))
            val thLeft = cleanHeaderPaint(8.1f, Paint.Align.LEFT)
            val thRight = cleanHeaderPaint(8.1f, Paint.Align.RIGHT)
            val base = pt(topY + 17f)
            target.drawText("#", pt(36f), base, thLeft)
            target.drawText("VEHICLE REG & MODEL", pt(54f), base, thLeft)
            target.drawText("SPARE PART DESCRIPTION", pt(196f), base, thLeft)
            target.drawText("OEM PART NO.", pt(370f), base, thLeft)
            target.drawText("QTY", pt(488f), base, thRight)
            target.drawText("RATE (₹)", pt(558f), base, thRight)
            return topY + 30f
        }

        var y = 126f
        val boxRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 68f)
        canvas.drawRoundRect(boxRect, pt(6f), pt(6f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(boxRect, pt(6f), pt(6f), strokePaint(COLOR_BORDER, 0.8f))

        canvas.drawText("PO Number: ${po.poNumber}", pt(MARGIN_LEFT + 12f), pt(y + 21f), mediumPaint)
        canvas.drawText("Order Date: ${po.orderDate}", pt(MARGIN_LEFT + 12f), pt(y + 39f), textPaint)
        canvas.drawText("Expected Delivery: ${po.expectedDeliveryDate.ifEmpty { "Immediate" }}", pt(MARGIN_LEFT + 12f), pt(y + 57f), textPaint)

        canvas.drawText("Supplier: ${po.supplierName}", pt(320f), pt(y + 21f), mediumPaint)
        canvas.drawText("Payment Status: ${po.paymentStatus}", pt(320f), pt(y + 39f), textPaint)

        y = drawPoHeader(canvas, y + 80f)
        var total = 0.0

        items.forEachIndexed { i, it ->
            val vehLayout = buildStaticLayout("${it.vehicleNumber} (${it.makeAndModel})", textPaint, 132)
            val partLayout = buildStaticLayout(it.partName.ifBlank { "Spare Part" }, mediumPaint, 164)
            val oemLayout = buildStaticLayout(it.oemNumber.ifBlank { "OEM" }, textPaint, 88)
            val rowHeight = maxOf(
                28f,
                maxOf(layoutHeightPt(partLayout), layoutHeightPt(vehLayout), layoutHeightPt(oemLayout)) + 16f
            )

            if (y + rowHeight > PAGE_HEIGHT - 65f) {
                drawPageFooter(canvas, pageNum)
                pdfDoc.finishPage(page)
                pageNum++
                val next = startScaledPage(pdfDoc, pageNum)
                page = next.first
                canvas = next.second
                drawExecutiveHeader(canvas, "PURCHASE ORDER (CONT.)", po.poNumber)
                y = drawPoHeader(canvas, 126f)
            }

            if (i % 2 == 1) {
                canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowHeight), zebraPaint)
            }

            total += it.quantity * it.purchasePrice
            val top = y + 8f
            val base = pt(top + 10.5f)
            canvas.drawText("${i + 1}", pt(36f), base, textPaint)

            canvas.save()
            canvas.translate(pt(54f), pt(top))
            vehLayout.draw(canvas)
            canvas.restore()

            canvas.save()
            canvas.translate(pt(196f), pt(top))
            partLayout.draw(canvas)
            canvas.restore()

            canvas.save()
            canvas.translate(pt(370f), pt(top))
            oemLayout.draw(canvas)
            canvas.restore()

            canvas.drawText("${it.quantity}", pt(488f), base, rightPaint)
            canvas.drawText(formatInr(it.purchasePrice), pt(558f), base, rightMediumPaint)
            canvas.drawLine(pt(MARGIN_LEFT), pt(y + rowHeight), pt(MARGIN_RIGHT), pt(y + rowHeight), linePaint)
            y += rowHeight
        }

        if (y + 60f > PAGE_HEIGHT - 45f) {
            drawPageFooter(canvas, pageNum)
            pdfDoc.finishPage(page)
            pageNum++
            val next = startScaledPage(pdfDoc, pageNum)
            page = next.first
            canvas = next.second
            drawExecutiveHeader(canvas, "PURCHASE ORDER SUMMARY", po.poNumber)
            y = 130f
        } else {
            y += 16f
        }

        val totalBar = rectPt(316f, y, MARGIN_RIGHT, y + 32f)
        canvas.drawRoundRect(totalBar, pt(5f), pt(5f), fillPaint(COLOR_NAVY_DARK))
        canvas.drawText("TOTAL PO AMOUNT", pt(328f), pt(y + 20f), cleanHeaderPaint(9.8f, Paint.Align.LEFT))
        canvas.drawText(formatInr(total), pt(MARGIN_RIGHT - 12f), pt(y + 20f), cleanRightPaint(11.2f, COLOR_AMBER, bold = true))

        drawPageFooter(canvas, pageNum)
        pdfDoc.finishPage(page)

        val fileName = "${po.poNumber.replace("/", "_")}.pdf"
        val file = File(context.cacheDir, fileName)
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    // --- Vehicle Comprehensive Dossier PDF ---
    fun generateVehicleReportPdf(
        context: Context,
        vehicle: Vehicle,
        estimatesCount: Int,
        totalExpenses: Double,
        pendingParts: Int
    ): File {
        val pdfDoc = PdfDocument()
        val (page, canvas) = startScaledPage(pdfDoc, 1)

        drawExecutiveHeader(canvas, "VEHICLE DOSSIER", vehicle.registrationNumber)

        val textPaint = cleanBodyTextPaint(9.8f, COLOR_SLATE_700)
        val mediumPaint = cleanMediumTextPaint(10.0f, COLOR_SLATE_900)
        val labelPaint = cleanLabelPaint(8.0f, COLOR_SLATE_500)

        var y = 128f
        val boxRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 152f)
        canvas.drawRoundRect(boxRect, pt(8f), pt(8f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(boxRect, pt(8f), pt(8f), strokePaint(COLOR_BORDER, 0.9f))

        canvas.drawText("VEHICLE IDENTIFICATION & SPECS", pt(MARGIN_LEFT + 14f), pt(y + 20f), labelPaint)
        canvas.drawText(
            "Registration: ${vehicle.registrationNumber}",
            pt(MARGIN_LEFT + 14f),
            pt(y + 41f),
            cleanBoldTextPaint(13.0f, COLOR_INDIGO)
        )
        canvas.drawText("Vehicle ID: ${vehicle.id}", pt(MARGIN_LEFT + 14f), pt(y + 62f), mediumPaint)
        val makeModelLine = listOf(vehicle.make, vehicle.model, vehicle.variant)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        canvas.drawText("Make & Model: $makeModelLine", pt(MARGIN_LEFT + 14f), pt(y + 82f), textPaint)
        canvas.drawText("Fuel / Trans: ${vehicle.fuelType} | ${vehicle.transmission}", pt(MARGIN_LEFT + 14f), pt(y + 102f), textPaint)
        canvas.drawText("Condition: ${vehicle.vehicleCondition} | Status: ${vehicle.repairStatus}", pt(MARGIN_LEFT + 14f), pt(y + 122f), mediumPaint)

        canvas.drawText("PURCHASE & LOGISTICS", pt(316f), pt(y + 20f), labelPaint)
        canvas.drawText("Purchase Date: ${vehicle.purchaseDate}", pt(316f), pt(y + 41f), textPaint)
        canvas.drawText("Purchase Cost: ${formatInr(vehicle.purchaseAmount)}", pt(316f), pt(y + 62f), mediumPaint)
        canvas.drawText("Seller: ${vehicle.sellerName}", pt(316f), pt(y + 82f), textPaint)
        canvas.drawText("Expected Delivery: ${vehicle.expectedDeliveryDate.ifBlank { "TBD" }}", pt(316f), pt(y + 102f), textPaint)
        canvas.drawText("Location: ${vehicle.vehicleLocation}", pt(316f), pt(y + 122f), textPaint)

        y += 172f
        canvas.drawText("FINANCIAL & REPAIR SUMMARY", pt(MARGIN_LEFT), pt(y), mediumPaint)
        y += 12f

        val summaryRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 86f)
        canvas.drawRoundRect(summaryRect, pt(6f), pt(6f), fillPaint(COLOR_HIGHLIGHT_BG))
        canvas.drawRoundRect(summaryRect, pt(6f), pt(6f), strokePaint(COLOR_HIGHLIGHT_BORDER, 0.8f))

        canvas.drawText("Total Vehicle Investment: ${formatInr(vehicle.purchaseAmount + totalExpenses)}", pt(MARGIN_LEFT + 14f), pt(y + 30f), mediumPaint)
        canvas.drawText("Direct Incurred Expenses: ${formatInr(totalExpenses)}", pt(MARGIN_LEFT + 14f), pt(y + 56f), textPaint)
        canvas.drawText("Total Estimates Generated: $estimatesCount", pt(316f), pt(y + 30f), textPaint)
        canvas.drawText("Pending Spare Parts Count: $pendingParts", pt(316f), pt(y + 56f), mediumPaint)

        if (vehicle.notes.isNotBlank()) {
            y += 108f
            canvas.drawText("INSPECTION & DAMAGE NOTES", pt(MARGIN_LEFT), pt(y), labelPaint)
            y += 8f
            val notesLayout = buildStaticLayout(vehicle.notes, textPaint, CONTENT_WIDTH.toInt())
            canvas.save()
            canvas.translate(pt(MARGIN_LEFT), pt(y))
            notesLayout.draw(canvas)
            canvas.restore()
        }

        drawPageFooter(canvas, 1)
        pdfDoc.finishPage(page)

        val safeReg = vehicle.registrationNumber.replace(Regex("[^A-Za-z0-9_-]"), "")
        val fileName = "AKM_REPORT_${safeReg}.pdf"
        val file = File(context.cacheDir, fileName)
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    enum class PartsPdfMode(val badgeTitle: String, val fileTag: String, val accentColor: Int) {
        PENDING("PENDING PARTS LIST", "PENDING_PARTS", 0xFFDC2626.toInt()),
        RECEIVED("RECEIVED PARTS LIST", "RECEIVED_PARTS", 0xFF047857.toInt()),
        ALL("PARTS CHECKLIST", "ALL_PARTS", 0xFF312E81.toInt())
    }

    fun sortRequirementsVorFirst(list: List<VehiclePartRequirement>): List<VehiclePartRequirement> {
        return list.sortedWith(
            compareByDescending<VehiclePartRequirement> { it.priority.equals("VOR", ignoreCase = true) }
                .thenByDescending { it.priority.equals("Urgent", ignoreCase = true) }
        )
    }

    // --- Separate Vehicle-Wise Pending Parts PDF / Received Parts PDF ---
    fun generatePartsStatusPdf(
        context: Context,
        registrationNumber: String,
        makeAndModel: String,
        mode: PartsPdfMode,
        requirements: List<VehiclePartRequirement>,
        estimateNumber: String = "",
        customerName: String = ""
    ): File {
        val filteredRows = sortRequirementsVorFirst(
            when (mode) {
                PartsPdfMode.PENDING -> requirements.filter { it.receivedQuantity < it.requiredQuantity || it.status == "PENDING" || it.status == "ORDERED" }
                PartsPdfMode.RECEIVED -> requirements.filter { it.receivedQuantity > 0 || it.status == "RECEIVED" || it.status == "INSTALLED" }
                PartsPdfMode.ALL -> requirements
            }
        )

        val pdfDoc = PdfDocument()
        var pageNum = 1
        var (page, canvas) = startScaledPage(pdfDoc, pageNum)

        val badgeSub = estimateNumber.ifBlank { registrationNumber.ifBlank { "ALL VEHICLES" } }
        drawExecutiveHeader(canvas, mode.badgeTitle, badgeSub)

        val bodyPaint = cleanBodyTextPaint(8.8f, COLOR_SLATE_700)
        val mediumPaint = cleanMediumTextPaint(8.8f, COLOR_SLATE_900)
        val boldPartPaint = cleanBoldTextPaint(8.8f, COLOR_SLATE_900)
        val rightPaint = cleanRightPaint(8.8f, COLOR_SLATE_700)
        val rightMediumPaint = cleanRightPaint(8.8f, COLOR_SLATE_900, medium = true)
        val labelPaint = cleanLabelPaint(7.6f, COLOR_SLATE_500)
        val thPaint = fillPaint(mode.accentColor)
        val thTextLeft = cleanHeaderPaint(7.9f, Paint.Align.LEFT)
        val thTextRight = cleanHeaderPaint(7.9f, Paint.Align.RIGHT)
        val zebraPaint = fillPaint(COLOR_ZEBRA)
        val gridLinePaint = strokePaint(COLOR_BORDER, 0.6f)

        // Spacious non-overlapping column X coordinates across 535pt (30..565)
        val colSr = 35f
        val colPart = 52f
        val partWidth = 166
        val colOem = 226f
        val oemWidth = 86
        val colStatus = 322f
        val colQtyRight = 418f
        val colRateRight = 486f
        val colAmtRight = 559f

        val qtyHeader = when (mode) {
            PartsPdfMode.PENDING -> "PEND"
            PartsPdfMode.RECEIVED -> "REC"
            PartsPdfMode.ALL -> "REQ/REC"
        }

        fun drawPartsTableHeader(targetCanvas: Canvas, topY: Float): Float {
            val rect = rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 27f)
            targetCanvas.drawRoundRect(rect, pt(4f), pt(4f), thPaint)
            val base = pt(topY + 17f)
            targetCanvas.drawText("#", pt(colSr), base, thTextLeft)
            targetCanvas.drawText("SPARE PART DESCRIPTION", pt(colPart), base, thTextLeft)
            targetCanvas.drawText("OEM PART NO.", pt(colOem), base, thTextLeft)
            targetCanvas.drawText("STATUS", pt(colStatus), base, thTextLeft)
            targetCanvas.drawText(qtyHeader, pt(colQtyRight), base, thTextRight)
            targetCanvas.drawText("RATE (₹)", pt(colRateRight), base, thTextRight)
            targetCanvas.drawText("AMOUNT (₹)", pt(colAmtRight), base, thTextRight)
            return topY + 30f
        }

        var y = 124f
        val metaRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 76f)
        canvas.drawRoundRect(metaRect, pt(6f), pt(6f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(metaRect, pt(6f), pt(6f), strokePaint(COLOR_BORDER, 0.9f))
        val midX = MARGIN_LEFT + CONTENT_WIDTH * 0.52f
        canvas.drawLine(pt(midX), pt(y + 10f), pt(midX), pt(y + 66f), gridLinePaint)

        canvas.drawText("VEHICLE & REPORT TARGET", pt(MARGIN_LEFT + 12f), pt(y + 17f), labelPaint)
        canvas.drawText(
            registrationNumber.ifBlank { "ALL WORKSHOP VEHICLES" },
            pt(MARGIN_LEFT + 12f),
            pt(y + 34f),
            cleanBoldTextPaint(10.5f, mode.accentColor)
        )
        canvas.drawText("Model: ${makeAndModel.ifBlank { "Multi-Vehicle" }.take(34)}", pt(MARGIN_LEFT + 12f), pt(y + 50f), bodyPaint)
        if (customerName.isNotBlank()) {
            canvas.drawText("Customer: ${customerName.take(32)}", pt(MARGIN_LEFT + 12f), pt(y + 65f), bodyPaint)
        }

        val totalUnitsInReport = filteredRows.sumOf { req ->
            when (mode) {
                PartsPdfMode.PENDING -> (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
                PartsPdfMode.RECEIVED -> req.receivedQuantity.coerceAtLeast(1)
                PartsPdfMode.ALL -> req.requiredQuantity
            }
        }
        val dateStr = java.text.SimpleDateFormat("dd MMM yyyy", Locale.US).format(java.util.Date())
        canvas.drawText("REPORT SUMMARY", pt(midX + 12f), pt(y + 17f), labelPaint)
        canvas.drawText("Category: ${mode.badgeTitle}", pt(midX + 12f), pt(y + 34f), mediumPaint)
        canvas.drawText("Items: ${filteredRows.size}  •  Total Units: $totalUnitsInReport", pt(midX + 12f), pt(y + 50f), bodyPaint)
        canvas.drawText("Generated: $dateStr", pt(midX + 12f), pt(y + 65f), bodyPaint)

        y = drawPartsTableHeader(canvas, y + 86f)

        var grandAmount = 0.0
        if (filteredRows.isEmpty()) {
            val emptyBox = rectPt(MARGIN_LEFT, y + 8f, MARGIN_RIGHT, y + 54f)
            canvas.drawRoundRect(emptyBox, pt(6f), pt(6f), fillPaint(COLOR_CARD_BG))
            canvas.drawRoundRect(emptyBox, pt(6f), pt(6f), strokePaint(COLOR_BORDER, 0.8f))
            canvas.drawText(
                when (mode) {
                    PartsPdfMode.PENDING -> "No pending spare parts remaining for this vehicle."
                    PartsPdfMode.RECEIVED -> "No spare parts marked received yet for this vehicle."
                    PartsPdfMode.ALL -> "No parts checklist records found."
                },
                pt(MARGIN_LEFT + 16f),
                pt(y + 35f),
                mediumPaint
            )
            y += 66f
        } else {
            filteredRows.forEachIndexed { idx, req ->
                val partTitle = if (registrationNumber.equals("ALL VEHICLES", ignoreCase = true) || registrationNumber.isBlank()) {
                    "${req.partName} (${req.registrationNumber})"
                } else {
                    req.partName
                }
                val isVor = req.priority.equals("VOR", ignoreCase = true)
                val descLayout = buildVorDescLayout(partTitle.ifBlank { "Spare Part" }, isVor, mediumPaint, boldPartPaint, partWidth)
                val oemLayout = buildStaticLayout(req.oemNumber.ifBlank { "OEM" }, bodyPaint, oemWidth)
                val rowHeight = maxOf(28f, maxOf(layoutHeightPt(descLayout), layoutHeightPt(oemLayout)) + 16f)

                if (y + rowHeight > PAGE_HEIGHT - 64f) {
                    drawPageFooter(canvas, pageNum)
                    pdfDoc.finishPage(page)
                    pageNum++
                    val next = startScaledPage(pdfDoc, pageNum)
                    page = next.first
                    canvas = next.second
                    drawExecutiveHeader(canvas, "${mode.badgeTitle} (CONT.)", badgeSub)
                    y = drawPartsTableHeader(canvas, 126f)
                }

                val effQty = when (mode) {
                    PartsPdfMode.PENDING -> (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
                    PartsPdfMode.RECEIVED -> req.receivedQuantity.coerceAtLeast(1)
                    PartsPdfMode.ALL -> req.requiredQuantity
                }
                val qtyText = when (mode) {
                    PartsPdfMode.PENDING -> "$effQty"
                    PartsPdfMode.RECEIVED -> "$effQty"
                    PartsPdfMode.ALL -> "${req.requiredQuantity}/${req.receivedQuantity}"
                }
                val rate = if (req.sellingPrice > 0) req.sellingPrice else req.purchasePrice
                val amt = effQty * rate
                grandAmount += amt

                if (idx % 2 == 1) {
                    canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowHeight), zebraPaint)
                }

                val topY = y + 8f
                val firstLine = pt(topY + 10.5f)
                canvas.drawText("${idx + 1}", pt(colSr), firstLine, bodyPaint)

                canvas.save()
                canvas.translate(pt(colPart), pt(topY))
                descLayout.draw(canvas)
                canvas.restore()

                canvas.save()
                canvas.translate(pt(colOem), pt(topY))
                oemLayout.draw(canvas)
                canvas.restore()

                val statusPaint = cleanMediumTextPaint(
                    sizePt = 7.8f,
                    col = when (req.status.uppercase()) {
                        "PENDING" -> COLOR_RED
                        "ORDERED" -> 0xFFB45309.toInt()
                        "RECEIVED" -> 0xFF1D4ED8.toInt()
                        "INSTALLED" -> COLOR_GREEN
                        else -> COLOR_SLATE_700
                    },
                    spacing = 0.045f
                )
                canvas.drawText(req.status.uppercase().take(10), pt(colStatus), firstLine, statusPaint)
                canvas.drawText(qtyText, pt(colQtyRight), firstLine, rightMediumPaint)
                canvas.drawText(formatInr(rate), pt(colRateRight), firstLine, rightPaint)
                canvas.drawText(formatInr(amt), pt(colAmtRight), firstLine, rightMediumPaint)

                canvas.drawLine(pt(MARGIN_LEFT), pt(y + rowHeight), pt(MARGIN_RIGHT), pt(y + rowHeight), gridLinePaint)
                y += rowHeight
            }
        }

        // Totals & Signatory Box
        if (y + 132f > PAGE_HEIGHT - 36f) {
            drawPageFooter(canvas, pageNum)
            pdfDoc.finishPage(page)
            pageNum++
            val next = startScaledPage(pdfDoc, pageNum)
            page = next.first
            canvas = next.second
            drawExecutiveHeader(canvas, "${mode.badgeTitle} SUMMARY", badgeSub)
            y = 128f
        } else {
            y += 16f
        }

        val totalBar = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 46f)
        canvas.drawRoundRect(totalBar, pt(6f), pt(6f), fillPaint(COLOR_NAVY_DARK))
        canvas.drawText(
            "${mode.badgeTitle} VALUE (${filteredRows.size} ITEMS / $totalUnitsInReport UNITS)",
            pt(MARGIN_LEFT + 14f),
            pt(y + 20f),
            cleanHeaderPaint(9.1f, Paint.Align.LEFT)
        )
        canvas.drawText(
            convertAmountToIndianWords(grandAmount).take(62),
            pt(MARGIN_LEFT + 14f),
            pt(y + 36f),
            cleanBodyTextPaint(7.9f, 0xFFCBD5E1.toInt(), spacing = 0.025f)
        )
        canvas.drawText(
            formatInr(grandAmount),
            pt(MARGIN_RIGHT - 14f),
            pt(y + 28f),
            cleanRightPaint(12.2f, COLOR_AMBER, bold = true)
        )

        val sigTop = maxOf(y + 62f, PAGE_HEIGHT - 88f)
        val sigStroke = strokePaint(COLOR_BORDER, 0.8f)
        canvas.drawRoundRect(rectPt(MARGIN_LEFT, sigTop, MARGIN_LEFT + 212f, sigTop + 44f), pt(4f), pt(4f), sigStroke)
        canvas.drawRoundRect(rectPt(MARGIN_RIGHT - 212f, sigTop, MARGIN_RIGHT, sigTop + 44f), pt(4f), pt(4f), sigStroke)
        canvas.drawText("Parts Store / Supplier Verification", pt(MARGIN_LEFT + 10f), pt(sigTop + 35f), labelPaint)
        canvas.drawText("For AK MOTORS AMRAVATI (Auth. Sign)", pt(MARGIN_RIGHT - 202f), pt(sigTop + 35f), cleanMediumTextPaint(8.2f, COLOR_SLATE_900))

        drawPageFooter(canvas, pageNum)
        pdfDoc.finishPage(page)

        val safeReg = registrationNumber.ifBlank { "ALL" }.replace(Regex("[^A-Za-z0-9_-]"), "")
        val fileName = "AKM_${mode.fileTag}_${safeReg}.pdf"
        val file = File(context.cacheDir, fileName)
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    data class MultiVehiclePendingGroup(
        val vehicle: Vehicle?,
        val vehicleId: String,
        val registrationNumber: String,
        val makeAndModel: String,
        val requirements: List<VehiclePartRequirement>
    ) {
        val vorCount: Int get() = requirements.count { it.priority.equals("VOR", ignoreCase = true) }
        val urgentCount: Int get() = requirements.count { it.priority.equals("Urgent", ignoreCase = true) }
        val pendingUnits: Int get() = requirements.sumOf { (it.requiredQuantity - it.receivedQuantity).coerceAtLeast(1) }
        val totalEstimatedValue: Double
            get() = requirements.sumOf { req ->
                val qty = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
                val rate = if (req.sellingPrice > 0) req.sellingPrice else req.purchasePrice
                qty * rate
            }
    }

    fun buildMultiVehiclePendingGroups(
        vehicles: List<Vehicle>,
        allRequirements: List<VehiclePartRequirement>,
        selectedVehicleIds: Set<String>,
        excludeAlreadyOrdered: Boolean = false,
        supplierFilter: String = ""
    ): List<MultiVehiclePendingGroup> {
        if (selectedVehicleIds.isEmpty()) return emptyList()
        val vehicleMap = vehicles.associateBy { it.id }
        val normalizedSupplier = supplierFilter.trim()
        val pendingFiltered = allRequirements.filter { req ->
            if (req.vehicleId !in selectedVehicleIds) return@filter false
            val isUnreceived = req.receivedQuantity < req.requiredQuantity
            if (!isUnreceived && req.status != "PENDING" && req.status != "ORDERED") return@filter false
            if (excludeAlreadyOrdered && (req.orderedQuantity > 0 || req.status.equals("ORDERED", ignoreCase = true))) {
                return@filter false
            }
            if (normalizedSupplier.isNotBlank()) {
                if (normalizedSupplier.equals("Unassigned", ignoreCase = true)) {
                    req.preferredSupplier.isBlank()
                } else {
                    req.preferredSupplier.trim().equals(normalizedSupplier, ignoreCase = true)
                }
            } else {
                true
            }
        }
        return pendingFiltered
            .groupBy { it.vehicleId }
            .map { (vId, reqs) ->
                val v = vehicleMap[vId]
                val sortedParts = sortRequirementsVorFirst(reqs)
                val first = sortedParts.first()
                MultiVehiclePendingGroup(
                    vehicle = v,
                    vehicleId = vId,
                    registrationNumber = v?.registrationNumber ?: first.registrationNumber,
                    makeAndModel = v?.let { "${it.make} ${it.model} ${it.variant}".trim() } ?: first.makeAndModel,
                    requirements = sortedParts
                )
            }
            .sortedWith(
                compareByDescending<MultiVehiclePendingGroup> { it.vorCount }
                    .thenByDescending { it.urgentCount }
                    .thenByDescending { it.pendingUnits }
                    .thenBy { it.registrationNumber }
            )
    }

    // --- Executive Multi-Vehicle Selected Pending Parts Procurement / Quote PDF ---
    fun generateMultiVehiclePendingPartsPdf(
        context: Context,
        groups: List<MultiVehiclePendingGroup>,
        groupByVehicle: Boolean = true,
        includeRates: Boolean = true,
        excludeAlreadyOrdered: Boolean = false,
        reportNotes: String = "",
        supplierFilter: String = ""
    ): File {
        val pdfDoc = PdfDocument()
        var pageNum = 1
        var (page, canvas) = startScaledPage(pdfDoc, pageNum)

        val headerTitle = if (includeRates) "MULTI-CAR PENDING PARTS" else "SUPPLIER QUOTE REQUEST"
        val headerBadge = if (supplierFilter.isNotBlank()) {
            "${groups.size} CARS • ${supplierFilter.trim().take(12).uppercase()}"
        } else {
            "${groups.size} VEHICLES"
        }
        drawExecutiveHeader(canvas, headerTitle, headerBadge)

        val bodyPaint = cleanBodyTextPaint(8.6f, COLOR_SLATE_700)
        val mediumPaint = cleanMediumTextPaint(8.6f, COLOR_SLATE_900)
        val boldPartPaint = cleanBoldTextPaint(8.7f, COLOR_SLATE_900)
        val rightPaint = cleanRightPaint(8.6f, COLOR_SLATE_700)
        val rightMediumPaint = cleanRightPaint(8.6f, COLOR_SLATE_900, medium = true)
        val labelPaint = cleanLabelPaint(7.4f, COLOR_SLATE_500)
        val thPaint = fillPaint(COLOR_NAVY_DARK)
        val thLeft = cleanHeaderPaint(7.7f, Paint.Align.LEFT)
        val thRight = cleanHeaderPaint(7.7f, Paint.Align.RIGHT)
        val zebraPaint = fillPaint(COLOR_ZEBRA)
        val vorRowPaint = fillPaint(0xFFFEF2F2.toInt())
        val vorAccentPaint = fillPaint(0xFF991B1B.toInt())
        val gridLinePaint = strokePaint(COLOR_BORDER, 0.6f)

        val allPartsSorted = sortRequirementsVorFirst(groups.flatMap { it.requirements })
        val totalItems = allPartsSorted.size
        val totalUnits = allPartsSorted.sumOf { (it.requiredQuantity - it.receivedQuantity).coerceAtLeast(1) }
        val totalVor = allPartsSorted.count { it.priority.equals("VOR", ignoreCase = true) }
        val grandValue = groups.sumOf { it.totalEstimatedValue }

        // 4 KPI Cards across MARGIN_LEFT..MARGIN_RIGHT (535pt)
        var y = 122f
        val gap = 8f
        val cardW = (CONTENT_WIDTH - gap * 3f) / 4f
        val kpis = listOf(
            Triple("SELECTED CARS", "${groups.size} Vehicles", COLOR_INDIGO),
            Triple("PENDING PARTS", "$totalItems Items ($totalUnits qty)", COLOR_RED),
            Triple("VOR PRIORITY", "$totalVor Urgent", 0xFF991B1B.toInt()),
            if (includeRates) Triple("EST. PROCUREMENT", formatInr(grandValue), COLOR_GREEN)
            else Triple("ORDER MODE", if (excludeAlreadyOrdered) "Unordered Only" else "All Pending", 0xFFB45309.toInt())
        )
        kpis.forEachIndexed { idx, (lbl, valStr, accent) ->
            val left = MARGIN_LEFT + idx * (cardW + gap)
            val rect = rectPt(left, y, left + cardW, y + 48f)
            canvas.drawRoundRect(rect, pt(5f), pt(5f), fillPaint(COLOR_CARD_BG))
            canvas.drawRoundRect(rect, pt(5f), pt(5f), strokePaint(COLOR_BORDER, 0.8f))
            canvas.drawRect(pt(left), pt(y + 6f), pt(left + 3.5f), pt(y + 42f), fillPaint(accent))
            canvas.drawText(lbl, pt(left + 10f), pt(y + 17f), labelPaint)
            canvas.drawText(valStr.take(18), pt(left + 10f), pt(y + 36f), cleanBoldTextPaint(10.0f, accent))
        }
        y += 56f

        val dateStr = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date())
        val filterDesc = buildString {
            append(if (groupByVehicle) "Grouped by Vehicle (VOR First)" else "Combined VOR-First Priority List")
            append("  •  ")
            append(if (excludeAlreadyOrdered) "Unordered Items Only" else "All Unreceived Items")
            if (supplierFilter.isNotBlank()) {
                append("  •  Supplier: ${supplierFilter.trim()}")
            }
        }
        canvas.drawText(filterDesc, pt(MARGIN_LEFT), pt(y + 10f), cleanBodyTextPaint(8.0f, COLOR_SLATE_500))
        canvas.drawText("Generated: $dateStr", pt(MARGIN_RIGHT), pt(y + 10f), cleanRightPaint(7.9f, COLOR_SLATE_500))
        y += 18f

        if (reportNotes.isNotBlank()) {
            val noteLayout = buildStaticLayout("Note: ${reportNotes.trim()}", mediumPaint, (CONTENT_WIDTH - 24f).toInt())
            val noteH = maxOf(22f, layoutHeightPt(noteLayout) + 12f)
            val noteRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + noteH)
            canvas.drawRoundRect(noteRect, pt(4f), pt(4f), fillPaint(COLOR_HIGHLIGHT_BG))
            canvas.drawRoundRect(noteRect, pt(4f), pt(4f), strokePaint(COLOR_HIGHLIGHT_BORDER, 0.8f))
            canvas.save()
            canvas.translate(pt(MARGIN_LEFT + 10f), pt(y + 6f))
            noteLayout.draw(canvas)
            canvas.restore()
            y += noteH + 6f
        } else {
            y += 4f
        }

        val colSr = 35f
        val colPart = 52f
        val partWidth = if (includeRates) 174 else 198
        val colOem = if (includeRates) 234f else 258f
        val oemWidth = if (includeRates) 114 else 126
        val colStatus = if (includeRates) 356f else 392f
        val colQtyRight = if (includeRates) 436f else 486f
        val colRateRight = 496f
        val colAmtRight = 559f

        fun drawMultiTableHeader(target: Canvas, topY: Float): Float {
            target.drawRoundRect(rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 25f), pt(4f), pt(4f), thPaint)
            val base = pt(topY + 16f)
            target.drawText("#", pt(colSr), base, thLeft)
            target.drawText(if (groupByVehicle) "SPARE PART DESCRIPTION" else "VEHICLE & SPARE PART", pt(colPart), base, thLeft)
            target.drawText("OEM NO. / SUPPLIER", pt(colOem), base, thLeft)
            target.drawText("STATUS", pt(colStatus), base, thLeft)
            target.drawText("PEND", pt(colQtyRight), base, thRight)
            if (includeRates) {
                target.drawText("RATE (₹)", pt(colRateRight), base, thRight)
                target.drawText("AMT (₹)", pt(colAmtRight), base, thRight)
            } else {
                target.drawText("QUOTE (₹)", pt(colAmtRight), base, thRight)
            }
            return topY + 28f
        }

        fun ensureSpace(neededPt: Float, drawTableHeaderOnNewPage: Boolean = true) {
            if (y + neededPt > PAGE_HEIGHT - 56f) {
                drawPageFooter(canvas, pageNum)
                pdfDoc.finishPage(page)
                pageNum++
                val next = startScaledPage(pdfDoc, pageNum)
                page = next.first
                canvas = next.second
                drawExecutiveHeader(canvas, "$headerTitle (CONT.)", headerBadge)
                y = 124f
                if (drawTableHeaderOnNewPage) {
                    y = drawMultiTableHeader(canvas, y)
                }
            }
        }

        fun drawRequirementRow(rowNum: Int, req: VehiclePartRequirement, showVehiclePrefix: Boolean) {
            val rawDesc = if (showVehiclePrefix) {
                "${req.registrationNumber} — ${req.partName}"
            } else {
                req.partName
            }
            val isVor = req.priority.equals("VOR", ignoreCase = true)
            val descLayout = buildVorDescLayout(rawDesc.ifBlank { "Spare Part" }, isVor, mediumPaint, boldPartPaint, partWidth)
            val oemAndSup = buildString {
                append(req.oemNumber.ifBlank { "OEM" })
                if (req.preferredSupplier.isNotBlank()) {
                    append("\n${req.preferredSupplier}")
                }
            }
            val oemLayout = buildStaticLayout(oemAndSup, bodyPaint, oemWidth)
            val rowHeight = maxOf(28f, maxOf(layoutHeightPt(descLayout), layoutHeightPt(oemLayout)) + 15f)

            ensureSpace(rowHeight, drawTableHeaderOnNewPage = true)

            if (isVor) {
                canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowHeight), vorRowPaint)
                canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_LEFT + 3.2f), pt(y + rowHeight), vorAccentPaint)
            } else if (rowNum % 2 == 0) {
                canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowHeight), zebraPaint)
            }

            val topY = y + 7.5f
            val firstLine = pt(topY + 10.5f)
            canvas.drawText("$rowNum", pt(colSr), firstLine, bodyPaint)

            canvas.save()
            canvas.translate(pt(colPart), pt(topY))
            descLayout.draw(canvas)
            canvas.restore()

            canvas.save()
            canvas.translate(pt(colOem), pt(topY))
            oemLayout.draw(canvas)
            canvas.restore()

            val statusCol = when (req.status.uppercase()) {
                "PENDING" -> COLOR_RED
                "ORDERED" -> 0xFFB45309.toInt()
                else -> COLOR_SLATE_700
            }
            canvas.drawText(
                req.status.uppercase().take(9),
                pt(colStatus),
                firstLine,
                cleanMediumTextPaint(7.6f, statusCol, spacing = 0.04f)
            )
            val effQty = (req.requiredQuantity - req.receivedQuantity).coerceAtLeast(1)
            canvas.drawText("$effQty", pt(colQtyRight), firstLine, rightMediumPaint)

            if (includeRates) {
                val rate = if (req.sellingPrice > 0) req.sellingPrice else req.purchasePrice
                val amt = effQty * rate
                canvas.drawText(formatInr(rate), pt(colRateRight), firstLine, rightPaint)
                canvas.drawText(formatInr(amt), pt(colAmtRight), firstLine, rightMediumPaint)
            } else {
                canvas.drawText("________", pt(colAmtRight), firstLine, rightPaint)
            }

            canvas.drawLine(pt(MARGIN_LEFT), pt(y + rowHeight), pt(MARGIN_RIGHT), pt(y + rowHeight), gridLinePaint)
            y += rowHeight
        }

        if (groups.isEmpty() || totalItems == 0) {
            val emptyBox = rectPt(MARGIN_LEFT, y + 8f, MARGIN_RIGHT, y + 54f)
            canvas.drawRoundRect(emptyBox, pt(6f), pt(6f), fillPaint(COLOR_CARD_BG))
            canvas.drawRoundRect(emptyBox, pt(6f), pt(6f), strokePaint(COLOR_BORDER, 0.8f))
            canvas.drawText("No pending parts found for the selected vehicles and filters.", pt(MARGIN_LEFT + 14f), pt(y + 34f), mediumPaint)
            y += 66f
        } else if (groupByVehicle) {
            groups.forEach { grp ->
                ensureSpace(84f, drawTableHeaderOnNewPage = false)
                val bannerRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 26f)
                canvas.drawRoundRect(bannerRect, pt(4f), pt(4f), fillPaint(COLOR_HIGHLIGHT_BG))
                canvas.drawRoundRect(bannerRect, pt(4f), pt(4f), strokePaint(COLOR_HIGHLIGHT_BORDER, 0.8f))
                canvas.drawText(
                    "${grp.registrationNumber}  •  ${grp.makeAndModel}".take(34),
                    pt(MARGIN_LEFT + 10f),
                    pt(y + 16.5f),
                    cleanBoldTextPaint(9.4f, COLOR_INDIGO)
                )
                val rightTag = buildString {
                    if (grp.vorCount > 0) append("${grp.vorCount} VOR  •  ")
                    append("${grp.requirements.size} Parts (${grp.pendingUnits} qty)")
                    if (includeRates) append("  •  ${formatInr(grp.totalEstimatedValue)}")
                }
                canvas.drawText(
                    rightTag,
                    pt(MARGIN_RIGHT - 10f),
                    pt(y + 16.5f),
                    cleanRightPaint(8.4f, if (grp.vorCount > 0) 0xFF991B1B.toInt() else COLOR_INDIGO, bold = true)
                )
                y += 30f
                y = drawMultiTableHeader(canvas, y)
                grp.requirements.forEachIndexed { idx, req ->
                    drawRequirementRow(idx + 1, req, showVehiclePrefix = false)
                }
                y += 12f
            }
        } else {
            val carsStripText = "VEHICLES INCLUDED: " + groups.joinToString("  •  ") { grp ->
                "${grp.registrationNumber} (${grp.requirements.size}p${if (grp.vorCount > 0) ", ${grp.vorCount} VOR" else ""})"
            }
            val carsLayout = buildStaticLayout(carsStripText, cleanMediumTextPaint(8.0f, COLOR_INDIGO), (CONTENT_WIDTH - 20f).toInt())
            val carsH = maxOf(22f, layoutHeightPt(carsLayout) + 12f)
            ensureSpace(carsH + 40f, drawTableHeaderOnNewPage = false)
            val carsRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + carsH)
            canvas.drawRoundRect(carsRect, pt(4f), pt(4f), fillPaint(COLOR_CARD_BG))
            canvas.drawRoundRect(carsRect, pt(4f), pt(4f), strokePaint(COLOR_BORDER, 0.8f))
            canvas.save()
            canvas.translate(pt(MARGIN_LEFT + 10f), pt(y + 6f))
            carsLayout.draw(canvas)
            canvas.restore()
            y += carsH + 6f

            y = drawMultiTableHeader(canvas, y)
            allPartsSorted.forEachIndexed { idx, req ->
                drawRequirementRow(idx + 1, req, showVehiclePrefix = true)
            }
        }

        // Summary Bar & Signatories
        ensureSpace(124f, drawTableHeaderOnNewPage = false)
        y += 8f
        val totalBar = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 46f)
        canvas.drawRoundRect(totalBar, pt(6f), pt(6f), fillPaint(COLOR_NAVY_DARK))
        canvas.drawText(
            "TOTAL: ${groups.size} VEHICLES  •  $totalItems PARTS ($totalUnits UNITS)  •  $totalVor VOR",
            pt(MARGIN_LEFT + 14f),
            pt(y + 20f),
            cleanHeaderPaint(8.9f, Paint.Align.LEFT)
        )
        canvas.drawText(
            if (includeRates) convertAmountToIndianWords(grandValue).take(62) else "Supplier Rate & Availability Confirmation Copy",
            pt(MARGIN_LEFT + 14f),
            pt(y + 36f),
            cleanBodyTextPaint(7.9f, 0xFFCBD5E1.toInt(), spacing = 0.025f)
        )
        canvas.drawText(
            if (includeRates) formatInr(grandValue) else "QUOTE REQ",
            pt(MARGIN_RIGHT - 14f),
            pt(y + 28f),
            cleanRightPaint(12.0f, COLOR_AMBER, bold = true)
        )

        val sigTop = maxOf(y + 60f, PAGE_HEIGHT - 86f)
        val sigStroke = strokePaint(COLOR_BORDER, 0.8f)
        canvas.drawRoundRect(rectPt(MARGIN_LEFT, sigTop, MARGIN_LEFT + 212f, sigTop + 44f), pt(4f), pt(4f), sigStroke)
        canvas.drawRoundRect(rectPt(MARGIN_RIGHT - 212f, sigTop, MARGIN_RIGHT, sigTop + 44f), pt(4f), pt(4f), sigStroke)
        canvas.drawText("Parts Manager / Supplier Sign", pt(MARGIN_LEFT + 10f), pt(sigTop + 35f), labelPaint)
        canvas.drawText("For AK MOTORS AMRAVATI (Auth. Sign)", pt(MARGIN_RIGHT - 202f), pt(sigTop + 35f), cleanMediumTextPaint(8.2f, COLOR_SLATE_900))

        drawPageFooter(canvas, pageNum)
        pdfDoc.finishPage(page)

        val file = File(context.cacheDir, "AKM_MULTI_CAR_PENDING_${groups.size}.pdf")
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    // --- Central Physical Inventory (In-Store Stock) Company-Wise PDF ---
    fun generatePhysicalInventoryPdf(
        context: Context,
        items: List<InventoryStockItem>,
        companyFilter: String = "All Companies"
    ): File {
        val pdfDoc = PdfDocument()
        var pageNum = 1
        var (page, canvas) = startScaledPage(pdfDoc, pageNum)

        drawExecutiveHeader(canvas, "IN-STORE STOCK", companyFilter.uppercase())

        val bodyPaint = cleanBodyTextPaint(8.6f, COLOR_SLATE_700)
        val mediumPaint = cleanMediumTextPaint(8.6f, COLOR_SLATE_900)
        val rightPaint = cleanRightPaint(8.6f, COLOR_SLATE_700)
        val rightMediumPaint = cleanRightPaint(8.6f, COLOR_SLATE_900, medium = true)
        val thPaint = fillPaint(COLOR_NAVY_DARK)
        val thLeft = cleanHeaderPaint(7.9f, Paint.Align.LEFT)
        val thRight = cleanHeaderPaint(7.9f, Paint.Align.RIGHT)
        val zebraPaint = fillPaint(COLOR_ZEBRA)
        val gridPaint = strokePaint(COLOR_BORDER, 0.6f)

        fun drawStockHeader(target: Canvas, topY: Float): Float {
            target.drawRoundRect(rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 26f), pt(4f), pt(4f), thPaint)
            val b = pt(topY + 16.5f)
            target.drawText("#", pt(35f), b, thLeft)
            target.drawText("COMPANY / MODEL", pt(52f), b, thLeft)
            target.drawText("PART NAME & OEM NO.", pt(156f), b, thLeft)
            target.drawText("LOCATION", pt(342f), b, thLeft)
            target.drawText("STOCK", pt(442f), b, thRight)
            target.drawText("RATE (₹)", pt(498f), b, thRight)
            target.drawText("VALUE (₹)", pt(559f), b, thRight)
            return topY + 29f
        }

        val totalUnits = items.sumOf { it.stockQuantity }
        val totalVal = items.sumOf { it.stockQuantity * it.price }
        var y = 124f
        val kpiRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 38f)
        canvas.drawRoundRect(kpiRect, pt(6f), pt(6f), fillPaint(COLOR_HIGHLIGHT_BG))
        canvas.drawRoundRect(kpiRect, pt(6f), pt(6f), strokePaint(COLOR_HIGHLIGHT_BORDER, 0.8f))
        canvas.drawText("Filter: $companyFilter  •  SKUs: ${items.size}  •  Total Units: $totalUnits", pt(MARGIN_LEFT + 12f), pt(y + 23f), mediumPaint)
        canvas.drawText("Stock Value: ${formatInr(totalVal)}", pt(MARGIN_RIGHT - 12f), pt(y + 23f), cleanRightPaint(10.0f, COLOR_INDIGO, bold = true))

        y = drawStockHeader(canvas, y + 48f)

        items.forEachIndexed { idx, item ->
            val carLayout = buildStaticLayout("${item.companyMake}\n${item.vehicleModel}".trim(), mediumPaint, 96)
            val partLayout = buildStaticLayout("${item.partName}\nOEM: ${item.oemPartNumber}", bodyPaint, 176)
            val locLayout = buildStaticLayout(item.location.ifBlank { "-" }, bodyPaint, 62)
            val rowH = maxOf(
                32f,
                maxOf(layoutHeightPt(carLayout), layoutHeightPt(partLayout), layoutHeightPt(locLayout)) + 16f
            )

            if (y + rowH > PAGE_HEIGHT - 60f) {
                drawPageFooter(canvas, pageNum)
                pdfDoc.finishPage(page)
                pageNum++
                val next = startScaledPage(pdfDoc, pageNum)
                page = next.first
                canvas = next.second
                drawExecutiveHeader(canvas, "IN-STORE STOCK (CONT.)", companyFilter.uppercase())
                y = drawStockHeader(canvas, 126f)
            }

            if (idx % 2 == 1) canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowH), zebraPaint)
            val topY = y + 7f
            val base = pt(topY + 10f)
            canvas.drawText("${idx + 1}", pt(35f), base, bodyPaint)
            canvas.save(); canvas.translate(pt(52f), pt(topY)); carLayout.draw(canvas); canvas.restore()
            canvas.save(); canvas.translate(pt(156f), pt(topY)); partLayout.draw(canvas); canvas.restore()
            canvas.save(); canvas.translate(pt(342f), pt(topY)); locLayout.draw(canvas); canvas.restore()
            canvas.drawText("${item.stockQuantity}", pt(442f), base, rightMediumPaint)
            canvas.drawText(formatInr(item.price), pt(498f), base, rightPaint)
            canvas.drawText(formatInr(item.price * item.stockQuantity), pt(559f), base, rightMediumPaint)
            canvas.drawLine(pt(MARGIN_LEFT), pt(y + rowH), pt(MARGIN_RIGHT), pt(y + rowH), gridPaint)
            y += rowH
        }

        drawPageFooter(canvas, pageNum)
        pdfDoc.finishPage(page)

        val safeComp = companyFilter.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(context.cacheDir, "AKM_STOCK_${safeComp}.pdf")
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    // --- OEM Master Catalogue PDF ---
    fun generateOemCataloguePdf(
        context: Context,
        parts: List<OemPart>,
        filterLabel: String = "All Makes"
    ): File {
        val stockProxy = parts.map { p ->
            InventoryStockItem(
                companyMake = p.vehicleMake,
                vehicleModel = p.vehicleModel,
                partName = p.partName,
                oemPartNumber = p.oemPartNumber,
                price = if (p.defaultSellingPrice > 0) p.defaultSellingPrice else p.defaultPurchasePrice,
                stockQuantity = p.stockQuantity,
                location = p.rackLocation.ifBlank { p.category },
                notes = p.preferredSupplier
            )
        }
        return generatePhysicalInventoryPdf(context, stockProxy, "OEM $filterLabel")
    }

    // --- Delivery Gate Pass & Final Clearance Certificate PDF ---
    fun generateDeliveryGatePassPdf(
        context: Context,
        vehicle: Vehicle,
        requirements: List<VehiclePartRequirement>,
        estimates: List<Estimate>,
        payments: List<CustomerPayment>,
        totalExpenses: Double,
        gatePassNotes: String = "",
        handoverChecklist: List<Pair<String, Boolean>> = emptyList()
    ): File {
        val pdfDoc = PdfDocument()
        val (page, canvas) = startScaledPage(pdfDoc, 1)

        val passNumber = "AKM-GP-${vehicle.registrationNumber.replace(" ", "").take(10)}-${System.currentTimeMillis().toString().takeLast(4)}"
        drawExecutiveHeader(canvas, "DELIVERY GATE PASS", passNumber)

        val bodyPaint = cleanBodyTextPaint(9.2f, COLOR_SLATE_700)
        val mediumPaint = cleanMediumTextPaint(9.2f, COLOR_SLATE_900)
        val labelPaint = cleanLabelPaint(7.6f, COLOR_SLATE_500)
        val rightMediumPaint = cleanRightPaint(9.4f, COLOR_SLATE_900, medium = true)
        val rightGreenPaint = cleanRightPaint(9.4f, COLOR_GREEN, bold = true)
        val cardFill = fillPaint(COLOR_CARD_BG)
        val cardStroke = strokePaint(COLOR_BORDER, 0.9f)
        val gridLine = strokePaint(COLOR_BORDER, 0.6f)

        val issueDate = java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(java.util.Date())
        var y = 126f

        // Gate Pass Top Banner
        val clearanceBanner = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 32f)
        val pendingCount = requirements.count { it.receivedQuantity < it.requiredQuantity }
        val bannerColor = if (pendingCount == 0) 0xFFD1FAE5.toInt() else 0xFFFEF3C7.toInt()
        val bannerTextColor = if (pendingCount == 0) COLOR_GREEN else 0xFFB45309.toInt()
        canvas.drawRoundRect(clearanceBanner, pt(5f), pt(5f), fillPaint(bannerColor))
        canvas.drawText(
            if (pendingCount == 0) {
                "WORKSHOP CLEARANCE: READY FOR CUSTOMER DELIVERY • ALL PARTS ACCOUNTED"
            } else {
                "DELIVERY GATE PASS • NOTE: $pendingCount PART LINE(S) STILL MARKED PENDING"
            },
            pt(MARGIN_LEFT + 12f),
            pt(y + 20f),
            cleanMediumTextPaint(8.6f, bannerTextColor, spacing = 0.04f)
        )
        y += 42f

        // Vehicle & Customer Info Box
        val infoRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 96f)
        canvas.drawRoundRect(infoRect, pt(6f), pt(6f), cardFill)
        canvas.drawRoundRect(infoRect, pt(6f), pt(6f), cardStroke)
        val midX = MARGIN_LEFT + CONTENT_WIDTH * 0.50f
        canvas.drawLine(pt(midX), pt(y + 10f), pt(midX), pt(y + 86f), gridLine)

        canvas.drawText("VEHICLE DETAILS", pt(MARGIN_LEFT + 12f), pt(y + 17f), labelPaint)
        canvas.drawText(
            vehicle.registrationNumber.ifBlank { "N/A" },
            pt(MARGIN_LEFT + 12f),
            pt(y + 36f),
            cleanBoldTextPaint(12.2f, COLOR_INDIGO)
        )
        canvas.drawText("${vehicle.make} ${vehicle.model} ${vehicle.variant}".trim(), pt(MARGIN_LEFT + 12f), pt(y + 53f), mediumPaint)
        canvas.drawText("Chassis: ${vehicle.chassisNumber.ifBlank { "Verified" }}", pt(MARGIN_LEFT + 12f), pt(y + 69f), bodyPaint)
        canvas.drawText("Engine: ${vehicle.engineNumber.ifBlank { "Verified" }}", pt(MARGIN_LEFT + 12f), pt(y + 84f), bodyPaint)

        canvas.drawText("DELIVERY & OWNER DETAILS", pt(midX + 12f), pt(y + 17f), labelPaint)
        canvas.drawText(vehicle.sellerName.ifBlank { "Workshop Customer" }.take(30), pt(midX + 12f), pt(y + 36f), mediumPaint)
        canvas.drawText("Mobile: ${vehicle.sellerMobile.ifBlank { "N/A" }}", pt(midX + 12f), pt(y + 53f), bodyPaint)
        canvas.drawText("Gate Pass Date: $issueDate", pt(midX + 12f), pt(y + 69f), bodyPaint)
        canvas.drawText("Status: ${vehicle.repairStatus}", pt(midX + 12f), pt(y + 84f), cleanMediumTextPaint(9.0f, COLOR_ORANGE))
        y += 108f

        // Repair & Parts Summary Card
        val installedUnits = requirements.sumOf { it.installedQuantity }
        val receivedUnits = requirements.sumOf { it.receivedQuantity }
        val requiredUnits = requirements.sumOf { it.requiredQuantity }
        val partsRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 64f)
        canvas.drawRoundRect(partsRect, pt(6f), pt(6f), fillPaint(COLOR_HIGHLIGHT_BG))
        canvas.drawRoundRect(partsRect, pt(6f), pt(6f), strokePaint(COLOR_HIGHLIGHT_BORDER, 0.8f))
        canvas.drawText("SPARE PARTS & REPAIR WORK COMPLETION", pt(MARGIN_LEFT + 12f), pt(y + 18f), labelPaint)
        canvas.drawText(
            "Required Units: $requiredUnits   •   Received: $receivedUnits   •   Installed on Vehicle: $installedUnits",
            pt(MARGIN_LEFT + 12f),
            pt(y + 37f),
            mediumPaint
        )
        canvas.drawText(
            "Total Estimates: ${estimates.size}   •   Direct Expenses Logged: ${formatInr(totalExpenses)}",
            pt(MARGIN_LEFT + 12f),
            pt(y + 54f),
            bodyPaint
        )
        y += 78f

        // Billing & Payment Clearance Box
        val latestEst = estimates.firstOrNull()
        val workshopCharges = latestEst?.let {
            it.labourCharges + it.dentingCharges + it.paintingCharges +
                it.mechanicalCharges + it.otherCharges - it.discount
        } ?: 0.0
        val partsSellTotal = requirements.sumOf {
            val unit = if (it.sellingPrice > 0) it.sellingPrice else it.purchasePrice
            unit * it.requiredQuantity
        }
        val billTotal = if (latestEst != null) (partsSellTotal + workshopCharges).coerceAtLeast(0.0) else partsSellTotal
        val paidTotal = payments.sumOf { it.amount }
        val balanceDue = (billTotal - paidTotal).coerceAtLeast(0.0)

        val billingRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 114f)
        canvas.drawRoundRect(billingRect, pt(6f), pt(6f), cardFill)
        canvas.drawRoundRect(billingRect, pt(6f), pt(6f), cardStroke)
        canvas.drawText("PAYMENT & ACCOUNT CLEARANCE", pt(MARGIN_LEFT + 12f), pt(y + 18f), labelPaint)

        canvas.drawText("Total Estimate / Repair Bill Value:", pt(MARGIN_LEFT + 12f), pt(y + 39f), bodyPaint)
        canvas.drawText(formatInr(billTotal), pt(MARGIN_RIGHT - 12f), pt(y + 39f), rightMediumPaint)

        canvas.drawText("Total Customer Payments Received (${payments.size} receipts):", pt(MARGIN_LEFT + 12f), pt(y + 58f), bodyPaint)
        canvas.drawText(formatInr(paidTotal), pt(MARGIN_RIGHT - 12f), pt(y + 58f), rightGreenPaint)

        val balBar = rectPt(MARGIN_LEFT + 8f, y + 72f, MARGIN_RIGHT - 8f, y + 104f)
        canvas.drawRoundRect(balBar, pt(5f), pt(5f), fillPaint(COLOR_NAVY_DARK))
        canvas.drawText(
            if (balanceDue <= 0.0) "PAYMENT STATUS: SETTLED IN FULL" else "NET BALANCE DUE ON DELIVERY",
            pt(MARGIN_LEFT + 18f),
            pt(y + 92f),
            cleanHeaderPaint(9.4f, Paint.Align.LEFT)
        )
        canvas.drawText(
            formatInr(balanceDue),
            pt(MARGIN_RIGHT - 18f),
            pt(y + 92f),
            cleanRightPaint(11.4f, if (balanceDue <= 0.0) 0xFF6EE7B7.toInt() else COLOR_AMBER, bold = true)
        )
        y += 126f

        // Handover Checklist
        val effectiveChecklist = if (handoverChecklist.isNotEmpty()) handoverChecklist else listOf(
            "RC Book / Insurance Copy Handed Over" to vehicle.rcAvailable,
            "Original Car Keys & Remote Verified" to true,
            "Spare Tyre, Jack & Tool Kit Checked" to true,
            "Old Replaced Parts Shown / Returned" to true,
            "Final Road Test & Washing Completed" to true
        )

        val checkBoxHeight = 34f + (effectiveChecklist.size * 21f)
        val checkRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + checkBoxHeight)
        canvas.drawRoundRect(checkRect, pt(6f), pt(6f), cardFill)
        canvas.drawRoundRect(checkRect, pt(6f), pt(6f), cardStroke)
        canvas.drawText("DELIVERY HANDOVER VERIFICATION CHECKLIST", pt(MARGIN_LEFT + 12f), pt(y + 18f), labelPaint)
        var cy = y + 38f
        effectiveChecklist.forEach { (itemLabel, checked) ->
            val mark = if (checked) "[✓]" else "[ ]"
            val p = if (checked) cleanMediumTextPaint(9.0f, COLOR_GREEN) else bodyPaint
            canvas.drawText(mark, pt(MARGIN_LEFT + 14f), pt(cy), p)
            canvas.drawText(itemLabel, pt(MARGIN_LEFT + 46f), pt(cy), bodyPaint)
            cy += 21f
        }
        y += checkBoxHeight + 14f

        if (gatePassNotes.isNotBlank()) {
            canvas.drawText("DELIVERY REMARKS", pt(MARGIN_LEFT), pt(y), labelPaint)
            y += 6f
            val layout = buildStaticLayout(gatePassNotes, bodyPaint, CONTENT_WIDTH.toInt())
            canvas.save()
            canvas.translate(pt(MARGIN_LEFT), pt(y))
            layout.draw(canvas)
            canvas.restore()
            y += layoutHeightPt(layout) + 14f
        }

        // Security Guard / Customer / Authorised Signatory Boxes
        val sigTop = maxOf(y + 14f, PAGE_HEIGHT - 102f)
        val sigH = 52f
        val boxW = 166f
        val box1 = rectPt(MARGIN_LEFT, sigTop, MARGIN_LEFT + boxW, sigTop + sigH)
        val box2 = rectPt(MARGIN_LEFT + boxW + 18f, sigTop, MARGIN_LEFT + boxW * 2 + 18f, sigTop + sigH)
        val box3 = rectPt(MARGIN_RIGHT - boxW, sigTop, MARGIN_RIGHT, sigTop + sigH)
        canvas.drawRoundRect(box1, pt(4f), pt(4f), cardStroke)
        canvas.drawRoundRect(box2, pt(4f), pt(4f), cardStroke)
        canvas.drawRoundRect(box3, pt(4f), pt(4f), cardStroke)
        canvas.drawText("Customer Received Vehicle", pt(MARGIN_LEFT + 8f), pt(sigTop + sigH - 9f), labelPaint)
        canvas.drawText("Security Gate Check", pt(MARGIN_LEFT + boxW + 26f), pt(sigTop + sigH - 9f), labelPaint)
        canvas.drawText("For AK MOTORS AMRAVATI", pt(MARGIN_RIGHT - boxW + 8f), pt(sigTop + sigH - 9f), cleanMediumTextPaint(7.9f, COLOR_SLATE_900))

        drawPageFooter(canvas, 1)
        pdfDoc.finishPage(page)

        val safeReg = vehicle.registrationNumber.ifBlank { "VEHICLE" }.replace(Regex("[^A-Za-z0-9_-]"), "")
        val file = File(context.cacheDir, "AKM_GATE_PASS_${safeReg}.pdf")
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    /**
     * Minimal executive KYC header containing ONLY the bespoke AK Motors vector emblem/logo
     * and the vehicle registration number (no workshop address, phone, or extra details).
     */
    private fun drawKycLogoOnlyHeader(canvas: Canvas, vehicleReg: String) {
        val headerTop = 20f
        val headerBottom = 72f
        val headerRect = rectPt(MARGIN_LEFT, headerTop, MARGIN_RIGHT, headerBottom)
        canvas.drawRoundRect(headerRect, pt(8f), pt(8f), fillPaint(COLOR_NAVY_DARK))
        // Subtle orange accent bottom edge
        val accentLine = rectPt(MARGIN_LEFT + 10f, headerBottom - 2.5f, MARGIN_RIGHT - 10f, headerBottom)
        canvas.drawRoundRect(accentLine, pt(2f), pt(2f), fillPaint(COLOR_ORANGE))

        // Bespoke AK Motors Vector Crest Logo (left)
        val cx = MARGIN_LEFT + 28f
        val cy = (headerTop + headerBottom) / 2f - 1f
        val crestPath = Path().apply {
            moveTo(pt(cx), pt(cy - 17f))
            lineTo(pt(cx + 15f), pt(cy - 10f))
            lineTo(pt(cx + 13f), pt(cy + 7f))
            lineTo(pt(cx), pt(cy + 17f))
            lineTo(pt(cx - 13f), pt(cy + 7f))
            lineTo(pt(cx - 15f), pt(cy - 10f))
            close()
        }
        canvas.drawPath(crestPath, fillPaint(COLOR_ORANGE))
        canvas.drawPath(crestPath, strokePaint(Color.WHITE, 1.3f))

        // Inner dark core diamond inside crest
        val innerShield = Path().apply {
            moveTo(pt(cx), pt(cy - 12.5f))
            lineTo(pt(cx + 11f), pt(cy - 7f))
            lineTo(pt(cx + 9.5f), pt(cy + 5f))
            lineTo(pt(cx), pt(cy + 12.5f))
            lineTo(pt(cx - 9.5f), pt(cy + 5f))
            lineTo(pt(cx - 11f), pt(cy - 7f))
            close()
        }
        canvas.drawPath(innerShield, fillPaint(COLOR_NAVY_DARK))

        // Crisp "AK" Monogram inside logo crest
        canvas.drawText(
            "AK",
            pt(cx),
            pt(cy + 4.2f),
            Paint().apply {
                configurePdfPaint(this)
                color = Color.WHITE
                textSize = pt(10.5f)
                typeface = TYPEFACE_SANS_BOLD
                letterSpacing = 0.04f
                textAlign = Paint.Align.CENTER
            }
        )

        // Wordmark "AK MOTORS" ONLY (no workshop address/phone/tagline)
        canvas.drawText(
            "AK MOTORS",
            pt(MARGIN_LEFT + 52f),
            pt(cy + 5.2f),
            Paint().apply {
                configurePdfPaint(this)
                color = Color.WHITE
                textSize = pt(15.5f)
                typeface = TYPEFACE_SANS_BOLD
                letterSpacing = 0.09f
                textAlign = Paint.Align.LEFT
            }
        )

        // Vehicle Number Pill on Right
        val cleanReg = vehicleReg.trim().ifBlank { "VEHICLE" }
        val regTextPaint = Paint().apply {
            configurePdfPaint(this)
            color = Color.WHITE
            textSize = pt(12.2f)
            typeface = TYPEFACE_SANS_BOLD
            letterSpacing = 0.08f
            textAlign = Paint.Align.CENTER
        }
        val measuredTextPt = (regTextPaint.measureText(cleanReg) / PDF_RENDER_SCALE).coerceAtLeast(78f)
        val pillWidth = (measuredTextPt + 26f).coerceIn(104f, 188f)
        val pillRight = MARGIN_RIGHT - 14f
        val pillLeft = pillRight - pillWidth
        val pillRect = rectPt(pillLeft, cy - 13f, pillRight, cy + 13f)
        canvas.drawRoundRect(pillRect, pt(6f), pt(6f), fillPaint(COLOR_INDIGO))
        canvas.drawRoundRect(pillRect, pt(6f), pt(6f), strokePaint(COLOR_ORANGE, 1.1f))
        canvas.drawText(
            cleanReg,
            pt((pillLeft + pillRight) / 2f),
            pt(cy + 4.3f),
            regTextPaint
        )
    }

    // --- Vehicle KYC Documents PDF (No Watermark, Logo + Vehicle No Header Only, Front+Back Centered on 1 Page) ---
    fun generateWatermarkedDocumentsPdf(
        context: Context,
        vehicle: Vehicle,
        documents: List<VehicleDocument>
    ): File {
        val pdfDoc = PdfDocument()
        var pageNum = 0
        val effectiveDocs = if (documents.isNotEmpty()) documents else listOf(
            VehicleDocument(
                vehicleId = vehicle.id,
                category = "Vehicle Document",
                title = "No Documents Uploaded",
                documentNumber = vehicle.registrationNumber,
                fileUri = "",
                mimeType = "application/pdf",
                fileName = "empty_vault.pdf"
            )
        )

        fun loadScaledDocBitmap(uriOrPath: String): Bitmap? {
            if (uriOrPath.isBlank()) return null
            return runCatching {
                val parsed = Uri.parse(uriOrPath)
                val decodeBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                when (parsed.scheme) {
                    "content" -> context.contentResolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, decodeBounds) }
                    "file" -> BitmapFactory.decodeFile(parsed.path.orEmpty(), decodeBounds)
                    else -> BitmapFactory.decodeFile(uriOrPath, decodeBounds)
                }
                var sample = 1
                val maxDim = 1600
                while (decodeBounds.outWidth / sample > maxDim || decodeBounds.outHeight / sample > maxDim) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                when (parsed.scheme) {
                    "content" -> context.contentResolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    "file" -> BitmapFactory.decodeFile(parsed.path.orEmpty(), opts)
                    else -> BitmapFactory.decodeFile(uriOrPath, opts)
                }
            }.getOrNull()
        }

        fun renderPdfPagesToBitmaps(uriOrPath: String, maxPages: Int = 1): List<Bitmap> {
            if (uriOrPath.isBlank()) return emptyList()
            return runCatching {
                val parsed = Uri.parse(uriOrPath)
                val pfd: ParcelFileDescriptor? = when (parsed.scheme) {
                    "content" -> context.contentResolver.openFileDescriptor(parsed, "r")
                    "file" -> parsed.path?.let { File(it) }?.takeIf { it.exists() }?.let {
                        ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY)
                    }
                    else -> File(uriOrPath).takeIf { it.exists() }?.let {
                        ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY)
                    }
                }
                pfd?.use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        val count = renderer.pageCount.coerceAtMost(maxPages)
                        val bitmaps = mutableListOf<Bitmap>()
                        for (idx in 0 until count) {
                            renderer.openPage(idx).use { pdfPage ->
                                val targetW = (pdfPage.width * 2).coerceIn(700, 1500)
                                val ratio = pdfPage.height.toFloat() / pdfPage.width.coerceAtLeast(1)
                                val targetH = (targetW * ratio).toInt().coerceIn(420, 2000)
                                val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                                val c = Canvas(bmp)
                                c.drawColor(Color.WHITE)
                                pdfPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                bitmaps.add(bmp)
                            }
                        }
                        bitmaps
                    }
                } ?: emptyList()
            }.getOrDefault(emptyList())
        }

        fun resolveSideBitmap(uri: String, mime: String, name: String): Bitmap? {
            if (uri.isBlank()) return null
            val isPdf = KycDocumentSideCodec.isPdfAttachment(uri, mime, name)
            return if (isPdf) {
                renderPdfPagesToBitmaps(uri, maxPages = 1).firstOrNull()
            } else {
                loadScaledDocBitmap(uri)
            }
        }

        fun drawCenteredCopyCard(
            canvas: Canvas,
            bitmap: Bitmap,
            sideTag: String,
            centerX: Float,
            centerY: Float,
            maxBoxW: Float,
            maxBoxH: Float
        ) {
            val pad = 10f
            val labelSpace = 18f
            val availW = (maxBoxW - pad * 2f).coerceAtLeast(80f)
            val availH = (maxBoxH - pad * 2f - labelSpace).coerceAtLeast(80f)
            val scale = minOf(availW / bitmap.width.toFloat(), availH / bitmap.height.toFloat())
            val drawW = bitmap.width * scale
            val drawH = bitmap.height * scale

            val cardW = (drawW + pad * 2f).coerceAtLeast(180f)
            val cardH = drawH + pad * 2f + labelSpace
            val cardLeft = centerX - cardW / 2f
            val cardTop = centerY - cardH / 2f
            val cardRight = centerX + cardW / 2f
            val cardBottom = centerY + cardH / 2f

            val cardRect = rectPt(cardLeft, cardTop, cardRight, cardBottom)
            canvas.drawRoundRect(cardRect, pt(8f), pt(8f), fillPaint(Color.WHITE))
            canvas.drawRoundRect(cardRect, pt(8f), pt(8f), strokePaint(COLOR_BORDER, 1.0f))

            // Subtle side pill ("FRONT SIDE" / "BACK SIDE")
            val tagW = 74f
            val tagRect = rectPt(centerX - tagW / 2f, cardTop + 6f, centerX + tagW / 2f, cardTop + 20f)
            canvas.drawRoundRect(tagRect, pt(4f), pt(4f), fillPaint(COLOR_HIGHLIGHT_BG))
            canvas.drawText(
                sideTag,
                pt(centerX),
                pt(cardTop + 15.5f),
                Paint().apply {
                    configurePdfPaint(this)
                    color = COLOR_INDIGO
                    textSize = pt(7.2f)
                    typeface = TYPEFACE_SANS_BOLD
                    letterSpacing = 0.06f
                    textAlign = Paint.Align.CENTER
                }
            )

            val imgLeft = centerX - drawW / 2f
            val imgTop = cardTop + labelSpace + pad
            val srcRect = Rect(0, 0, bitmap.width, bitmap.height)
            val dstRect = rectPt(imgLeft, imgTop, imgLeft + drawW, imgTop + drawH)
            canvas.drawBitmap(bitmap, srcRect, dstRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }

        effectiveDocs.forEach { doc ->
            pageNum++
            val (page, canvas) = startScaledPage(pdfDoc, pageNum)
            drawKycLogoOnlyHeader(canvas, vehicle.registrationNumber)

            val sides = KycDocumentSideCodec.decode(doc)
            val frontBmp = if (sides.hasFront) resolveSideBitmap(sides.frontUri, sides.frontMime, sides.frontName) else null
            val backBmp = if (sides.hasBack) resolveSideBitmap(sides.backUri, sides.backMime, sides.backName) else null

            val bodyTop = 90f
            val bodyBottom = PAGE_HEIGHT - 28f
            val bodyCenterX = PAGE_WIDTH / 2f
            val bodyCenterY = (bodyTop + bodyBottom) / 2f
            val bodyHeight = bodyBottom - bodyTop
            val maxCardW = CONTENT_WIDTH - 36f

            // Subtle centered document category label right above the centered frames
            val catTitle = doc.category.ifBlank { doc.title }.uppercase(Locale.US)
            canvas.drawText(
                catTitle,
                pt(bodyCenterX),
                pt(bodyTop + 6f),
                Paint().apply {
                    configurePdfPaint(this)
                    color = COLOR_SLATE_500
                    textSize = pt(8.4f)
                    typeface = TYPEFACE_SANS_BOLD
                    letterSpacing = 0.09f
                    textAlign = Paint.Align.CENTER
                }
            )

            val cardsTop = bodyTop + 16f
            val cardsHeight = bodyBottom - cardsTop

            when {
                frontBmp != null && backBmp != null -> {
                    // Both Front & Back centered cleanly on 1 single page
                    val gap = 18f
                    val perSlotH = (cardsHeight - gap) / 2f
                    val frontCenterY = cardsTop + perSlotH / 2f
                    val backCenterY = cardsTop + perSlotH + gap + perSlotH / 2f
                    drawCenteredCopyCard(canvas, frontBmp, "FRONT SIDE", bodyCenterX, frontCenterY, maxCardW, perSlotH)
                    drawCenteredCopyCard(canvas, backBmp, "BACK SIDE", bodyCenterX, backCenterY, maxCardW, perSlotH)
                }
                frontBmp != null -> {
                    drawCenteredCopyCard(canvas, frontBmp, "FRONT SIDE", bodyCenterX, cardsTop + cardsHeight / 2f, maxCardW, (cardsHeight - 24f).coerceAtMost(580f))
                }
                backBmp != null -> {
                    drawCenteredCopyCard(canvas, backBmp, "BACK SIDE", bodyCenterX, cardsTop + cardsHeight / 2f, maxCardW, (cardsHeight - 24f).coerceAtMost(580f))
                }
                else -> {
                    val emptyRect = rectPt(bodyCenterX - 200f, bodyCenterY - 46f, bodyCenterX + 200f, bodyCenterY + 46f)
                    canvas.drawRoundRect(emptyRect, pt(8f), pt(8f), fillPaint(COLOR_CARD_BG))
                    canvas.drawRoundRect(emptyRect, pt(8f), pt(8f), strokePaint(COLOR_BORDER, 1.0f))
                    canvas.drawText(
                        doc.title.ifBlank { doc.category },
                        pt(bodyCenterX),
                        pt(bodyCenterY - 4f),
                        Paint().apply {
                            configurePdfPaint(this)
                            color = COLOR_INDIGO
                            textSize = pt(12f)
                            typeface = TYPEFACE_SANS_BOLD
                            textAlign = Paint.Align.CENTER
                        }
                    )
                    canvas.drawText(
                        vehicle.registrationNumber.ifBlank { "No document image attached" },
                        pt(bodyCenterX),
                        pt(bodyCenterY + 16f),
                        Paint().apply {
                            configurePdfPaint(this)
                            color = COLOR_SLATE_500
                            textSize = pt(9.2f)
                            typeface = TYPEFACE_SANS_REGULAR
                            textAlign = Paint.Align.CENTER
                        }
                    )
                }
            }

            frontBmp?.recycle()
            backBmp?.recycle()
            pdfDoc.finishPage(page)
        }

        val safeReg = vehicle.registrationNumber.ifBlank { "VEHICLE" }.replace(Regex("[^A-Za-z0-9_-]"), "")
        val suffix = if (effectiveDocs.size == 1) {
            "_${effectiveDocs.first().category.replace(Regex("[^A-Za-z0-9_-]"), "").take(14)}"
        } else {
            "_ALL_DOCS"
        }
        val file = File(context.cacheDir, "AKM_DOCS_${safeReg}${suffix}.pdf")
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    // --- Independent Used / Salvage Car Parts Tracker PDF ---
    fun generateUsedCarPartsPdf(
        context: Context,
        vehicle: Vehicle,
        parts: List<UsedCarPart>
    ): File {
        val pdfDoc = PdfDocument()
        var pageNum = 1
        var (page, canvas) = startScaledPage(pdfDoc, pageNum)

        drawExecutiveHeader(canvas, "USED CAR PARTS LOG", vehicle.registrationNumber)

        val bodyPaint = cleanBodyTextPaint(8.6f, COLOR_SLATE_700)
        val mediumPaint = cleanMediumTextPaint(8.8f, COLOR_SLATE_900)
        val rightMediumPaint = cleanRightPaint(8.8f, COLOR_SLATE_900, medium = true)
        val rightGreenPaint = cleanRightPaint(8.8f, COLOR_GREEN, bold = true)
        val labelPaint = cleanLabelPaint(7.6f, COLOR_SLATE_500)
        val zebraPaint = fillPaint(COLOR_ZEBRA)
        val linePaint = strokePaint(COLOR_BORDER, 0.6f)

        fun drawUsedTableHeader(target: Canvas, topY: Float): Float {
            val rect = rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 26f)
            target.drawRoundRect(rect, pt(4f), pt(4f), fillPaint(COLOR_NAVY_DARK))
            val thL = cleanHeaderPaint(7.8f, Paint.Align.LEFT)
            val thR = cleanHeaderPaint(7.8f, Paint.Align.RIGHT)
            val base = pt(topY + 16.5f)
            target.drawText("#", pt(35f), base, thL)
            target.drawText("USED PART & CODE", pt(54f), base, thL)
            target.drawText("CONDITION", pt(220f), base, thL)
            target.drawText("VENDOR", pt(312f), base, thL)
            target.drawText("STATUS", pt(414f), base, thL)
            target.drawText("AGREED ₹", pt(502f), base, thR)
            target.drawText("SAVED ₹", pt(559f), base, thR)
            return topY + 29f
        }

        var y = 124f
        val totalSpend = parts.sumOf { it.agreedPrice }
        val totalOemEst = parts.sumOf { if (it.estimatedNewPrice > it.agreedPrice) it.estimatedNewPrice else it.agreedPrice }
        val totalSavings = (totalOemEst - totalSpend).coerceAtLeast(0.0)

        val metaRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 64f)
        canvas.drawRoundRect(metaRect, pt(6f), pt(6f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(metaRect, pt(6f), pt(6f), strokePaint(COLOR_BORDER, 0.9f))
        canvas.drawText("VEHICLE & USED PARTS SUMMARY (SEPARATE FROM OEM CONTROL)", pt(MARGIN_LEFT + 12f), pt(y + 17f), labelPaint)
        canvas.drawText(
            "${vehicle.registrationNumber} • ${vehicle.make} ${vehicle.model} ${vehicle.variant}".trim(),
            pt(MARGIN_LEFT + 12f),
            pt(y + 35f),
            cleanBoldTextPaint(10.2f, COLOR_INDIGO)
        )
        canvas.drawText(
            "Pending: ${parts.count { it.status == "PENDING" }}   •   Ordered: ${parts.count { it.status == "ORDERED" }}   •   Received: ${parts.count { it.status == "RECEIVED" }}   •   Installed: ${parts.count { it.status == "INSTALLED" }}",
            pt(MARGIN_LEFT + 12f),
            pt(y + 52f),
            bodyPaint
        )
        canvas.drawText("Used Spend: ${formatInr(totalSpend)}", pt(MARGIN_RIGHT - 12f), pt(y + 35f), rightMediumPaint)
        canvas.drawText("Est. Savings: ${formatInr(totalSavings)}", pt(MARGIN_RIGHT - 12f), pt(y + 52f), rightGreenPaint)

        y = drawUsedTableHeader(canvas, y + 76f)

        parts.forEachIndexed { i, p ->
            val partText = if (p.partCode.isNotBlank()) "${p.partName} (${p.partCode})" else p.partName
            val partLayout = buildStaticLayout(partText.ifBlank { "Used Part" }, mediumPaint, 158)
            val condLayout = buildStaticLayout(p.conditionGrade, bodyPaint, 84)
            val vendorText = listOf(p.vendorName, p.vendorMobile).filter { it.isNotBlank() }.joinToString("\n").ifBlank { "Local Salvage" }
            val vendorLayout = buildStaticLayout(vendorText, bodyPaint, 94)
            val rowH = maxOf(
                28f,
                maxOf(layoutHeightPt(partLayout), layoutHeightPt(condLayout), layoutHeightPt(vendorLayout)) + 15f
            )

            if (y + rowH > PAGE_HEIGHT - 60f) {
                drawPageFooter(canvas, pageNum)
                pdfDoc.finishPage(page)
                pageNum++
                val next = startScaledPage(pdfDoc, pageNum)
                page = next.first
                canvas = next.second
                drawExecutiveHeader(canvas, "USED PARTS (CONT.)", vehicle.registrationNumber)
                y = drawUsedTableHeader(canvas, 126f)
            }

            if (i % 2 == 1) {
                canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowH), zebraPaint)
            }

            val top = y + 7.5f
            val base = pt(top + 10f)
            canvas.drawText("${i + 1}", pt(35f), base, bodyPaint)
            canvas.save(); canvas.translate(pt(54f), pt(top)); partLayout.draw(canvas); canvas.restore()
            canvas.save(); canvas.translate(pt(220f), pt(top)); condLayout.draw(canvas); canvas.restore()
            canvas.save(); canvas.translate(pt(312f), pt(top)); vendorLayout.draw(canvas); canvas.restore()

            val statusCol = when (p.status) {
                "INSTALLED" -> COLOR_GREEN
                "RECEIVED" -> 0xFF2563EB.toInt()
                "ORDERED" -> 0xFFD97706.toInt()
                else -> COLOR_RED
            }
            canvas.drawText(p.status, pt(414f), base, cleanBoldTextPaint(8.1f, statusCol))
            canvas.drawText(formatInr(p.agreedPrice), pt(502f), base, rightMediumPaint)
            val saved = (p.estimatedNewPrice - p.agreedPrice).coerceAtLeast(0.0)
            canvas.drawText(formatInr(saved), pt(559f), base, rightGreenPaint)

            canvas.drawLine(pt(MARGIN_LEFT), pt(y + rowH), pt(MARGIN_RIGHT), pt(y + rowH), linePaint)
            y += rowH
        }

        drawPageFooter(canvas, pageNum)
        pdfDoc.finishPage(page)

        val safeReg = vehicle.registrationNumber.ifBlank { "VEHICLE" }.replace(Regex("[^A-Za-z0-9_-]"), "")
        val file = File(context.cacheDir, "AKM_USED_PARTS_${safeReg}.pdf")
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    // --- Consolidated Vehicle Bill Copy PDF (Estimate Amount + Expenses + Used Parts = Grand Bill Total) ---
    fun generateVehicleBillPdf(
        context: Context,
        vehicle: Vehicle,
        estimateBundles: List<VehicleBillEstimateBundle>,
        expenses: List<Expense>,
        usedParts: List<UsedCarPart>,
        payments: List<CustomerPayment> = emptyList(),
        vorPartKeys: Set<String> = emptySet(),
        billNotes: String = ""
    ): File {
        val totals = computeVehicleBillTotals(estimateBundles, expenses, usedParts, payments)
        val pdfDoc = PdfDocument()
        var pageNum = 1
        var (page, canvas) = startScaledPage(pdfDoc, pageNum)

        val billRef = "AKM-BILL-${vehicle.registrationNumber.replace(" ", "").take(10)}-${System.currentTimeMillis().toString().takeLast(4)}"
        val billDate = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date())
        drawExecutiveHeader(canvas, "VEHICLE BILL COPY", billRef)

        val bodyPaint = cleanBodyTextPaint(8.8f, COLOR_SLATE_700)
        val mediumPaint = cleanMediumTextPaint(8.8f, COLOR_SLATE_900)
        val boldPaint = cleanBoldTextPaint(8.8f, COLOR_SLATE_900)
        val rightPaint = cleanRightPaint(8.8f, COLOR_SLATE_700)
        val rightMediumPaint = cleanRightPaint(8.8f, COLOR_SLATE_900, medium = true)
        val rightGreenPaint = cleanRightPaint(9.0f, COLOR_GREEN, bold = true)
        val rightRedPaint = cleanRightPaint(9.0f, COLOR_RED, bold = true)
        val labelPaint = cleanLabelPaint(7.6f, COLOR_SLATE_500)
        val thPaint = fillPaint(COLOR_NAVY_DARK)
        val thLeft = cleanHeaderPaint(7.9f, Paint.Align.LEFT)
        val thRight = cleanHeaderPaint(7.9f, Paint.Align.RIGHT)
        val zebraPaint = fillPaint(COLOR_ZEBRA)
        val gridLinePaint = strokePaint(COLOR_BORDER, 0.6f)

        fun nextPage(subtitle: String = "VEHICLE BILL COPY (CONT.)"): Float {
            drawPageFooter(canvas, pageNum)
            pdfDoc.finishPage(page)
            pageNum++
            val next = startScaledPage(pdfDoc, pageNum)
            page = next.first
            canvas = next.second
            drawExecutiveHeader(canvas, subtitle, billRef)
            return 126f
        }

        fun ensureSpace(neededPt: Float, currentY: Float, onNewPageHeader: ((Canvas, Float) -> Float)? = null): Float {
            if (currentY + neededPt <= PAGE_HEIGHT - 56f) return currentY
            val freshY = nextPage()
            return if (onNewPageHeader != null) onNewPageHeader(canvas, freshY) else freshY
        }

        // 1. Customer & Vehicle Meta Box
        var y = 124f
        val metaRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 84f)
        canvas.drawRoundRect(metaRect, pt(6f), pt(6f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(metaRect, pt(6f), pt(6f), strokePaint(COLOR_BORDER, 0.9f))
        val midX = MARGIN_LEFT + CONTENT_WIDTH * 0.50f
        canvas.drawLine(pt(midX), pt(y + 10f), pt(midX), pt(y + 74f), gridLinePaint)

        val primaryEst = estimateBundles.firstOrNull()?.estimate
        val billCustomer = primaryEst?.customerName?.ifBlank { null } ?: vehicle.sellerName.ifBlank { "Workshop Customer" }
        val billMobile = primaryEst?.customerMobile?.ifBlank { null } ?: vehicle.sellerMobile.ifBlank { "N/A" }

        canvas.drawText("BILL TO / CUSTOMER DETAILS", pt(MARGIN_LEFT + 12f), pt(y + 17f), labelPaint)
        canvas.drawText(billCustomer.take(32), pt(MARGIN_LEFT + 12f), pt(y + 34f), cleanBoldTextPaint(10.0f, COLOR_SLATE_900))
        canvas.drawText("Mobile: $billMobile", pt(MARGIN_LEFT + 12f), pt(y + 51f), bodyPaint)
        canvas.drawText("Bill Date: $billDate   •   Ref: $billRef", pt(MARGIN_LEFT + 12f), pt(y + 68f), bodyPaint)

        canvas.drawText("VEHICLE IDENTIFICATION", pt(midX + 12f), pt(y + 17f), labelPaint)
        canvas.drawText(vehicle.registrationNumber.ifBlank { "N/A" }, pt(midX + 12f), pt(y + 34f), cleanBoldTextPaint(10.8f, COLOR_INDIGO))
        canvas.drawText("${vehicle.make} ${vehicle.model} ${vehicle.variant}".trim().take(36), pt(midX + 12f), pt(y + 51f), bodyPaint)
        val estRefs = if (estimateBundles.isNotEmpty()) {
            estimateBundles.joinToString(", ") { it.estimate.estimateNumber }.take(34)
        } else "Direct Billing (No Estimate)"
        canvas.drawText("Est Ref: $estRefs", pt(midX + 12f), pt(y + 68f), bodyPaint)
        y += 96f

        // 2. 3-Part Consolidated KPI Strip
        val boxGap = 8f
        val boxW = (CONTENT_WIDTH - boxGap * 3f) / 4f
        val cards = listOf(
            Triple("1. ESTIMATE", formatInr(totals.estimateAmount), COLOR_INDIGO),
            Triple("2. EXPENSES", formatInr(totals.expensesAmount), COLOR_RED),
            Triple("3. USED PARTS", formatInr(totals.usedPartsAmount), COLOR_ORANGE),
            Triple("TOTAL BILL", formatInr(totals.grandBillTotal), COLOR_AMBER)
        )
        cards.forEachIndexed { idx, (label, amountTxt, accent) ->
            val bxLeft = MARGIN_LEFT + idx * (boxW + boxGap)
            val bxRect = rectPt(bxLeft, y, bxLeft + boxW, y + 46f)
            val isGrand = idx == 3
            canvas.drawRoundRect(bxRect, pt(6f), pt(6f), fillPaint(if (isGrand) COLOR_NAVY_DARK else COLOR_CARD_BG))
            canvas.drawRoundRect(bxRect, pt(6f), pt(6f), strokePaint(if (isGrand) COLOR_NAVY_DARK else COLOR_BORDER, 0.8f))
            canvas.drawText(
                label,
                pt(bxLeft + 10f),
                pt(y + 16f),
                cleanLabelPaint(7.2f, if (isGrand) 0xFFCBD5E1.toInt() else COLOR_SLATE_500)
            )
            canvas.drawText(
                amountTxt,
                pt(bxLeft + 10f),
                pt(y + 35f),
                cleanBoldTextPaint(10.0f, accent)
            )
        }
        y += 60f

        fun drawSectionBanner(title: String, subtotalTxt: String, topY: Float): Float {
            val rect = rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 24f)
            canvas.drawRoundRect(rect, pt(4f), pt(4f), fillPaint(COLOR_HIGHLIGHT_BG))
            canvas.drawRoundRect(rect, pt(4f), pt(4f), strokePaint(COLOR_HIGHLIGHT_BORDER, 0.7f))
            canvas.drawText(title, pt(MARGIN_LEFT + 10f), pt(topY + 15.5f), cleanBoldTextPaint(8.8f, COLOR_INDIGO))
            canvas.drawText(subtotalTxt, pt(MARGIN_RIGHT - 10f), pt(topY + 15.5f), cleanRightPaint(9.2f, COLOR_INDIGO, bold = true))
            return topY + 28f
        }

        // === SECTION 1: ESTIMATE AMOUNT ===
        y = ensureSpace(84f, y)
        y = drawSectionBanner(
            "SECTION 1 • ESTIMATE AMOUNT (${estimateBundles.size} ESTIMATE(S))",
            formatInr(totals.estimateAmount),
            y
        )

        if (estimateBundles.isEmpty()) {
            val emptyRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 26f)
            canvas.drawRoundRect(emptyRect, pt(4f), pt(4f), fillPaint(COLOR_CARD_BG))
            canvas.drawText("No estimate included in this bill — ₹0.00", pt(MARGIN_LEFT + 12f), pt(y + 16.5f), bodyPaint)
            y += 36f
        } else {
            fun drawEstPartsHeader(target: Canvas, topY: Float): Float {
                target.drawRoundRect(rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 24f), pt(4f), pt(4f), thPaint)
                val b = pt(topY + 15.5f)
                target.drawText("#", pt(36f), b, thLeft)
                target.drawText("ESTIMATE SPARE PART", pt(54f), b, thLeft)
                target.drawText("OEM PART NO.", pt(252f), b, thLeft)
                target.drawText("QTY", pt(386f), b, thRight)
                target.drawText("RATE (₹)", pt(468f), b, thRight)
                target.drawText("AMOUNT (₹)", pt(558f), b, thRight)
                return topY + 26f
            }

            estimateBundles.forEach { bundle ->
                val est = bundle.estimate
                if (estimateBundles.size > 1) {
                    y = ensureSpace(32f, y)
                    canvas.drawText(
                        "Estimate: ${est.estimateNumber} (${est.estimateDate} • ${est.estimateStatus})",
                        pt(MARGIN_LEFT + 4f),
                        pt(y + 12f),
                        cleanBoldTextPaint(8.6f, COLOR_SLATE_900)
                    )
                    y += 18f
                }

                if (bundle.items.isNotEmpty()) {
                    y = ensureSpace(56f, y)
                    y = drawEstPartsHeader(canvas, y)
                    bundle.items.forEachIndexed { idx, item ->
                        val isVor = isItemVor(item.partName, item.oemNumber, vorPartKeys)
                        val descLayout = buildVorDescLayout(item.partName.ifBlank { "Spare Part" }, isVor, mediumPaint, boldPaint, 186)
                        val oemLayout = buildStaticLayout(item.oemNumber.ifBlank { "OEM Genuine" }, bodyPaint, 94)
                        val rowH = maxOf(25f, maxOf(layoutHeightPt(descLayout), layoutHeightPt(oemLayout)) + 14f)
                        y = ensureSpace(rowH, y) { c, freshY -> drawEstPartsHeader(c, freshY) }

                        val effRate = if (item.sellingPrice > 0) item.sellingPrice else item.purchasePrice
                        val rowAmt = item.quantity * effRate
                        if (idx % 2 == 1) canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowH), zebraPaint)
                        val top = y + 7f
                        val base = pt(top + 10f)
                        canvas.drawText("${idx + 1}", pt(36f), base, bodyPaint)
                        canvas.save(); canvas.translate(pt(54f), pt(top)); descLayout.draw(canvas); canvas.restore()
                        canvas.save(); canvas.translate(pt(252f), pt(top)); oemLayout.draw(canvas); canvas.restore()
                        canvas.drawText("${item.quantity}", pt(386f), base, rightPaint)
                        canvas.drawText(formatInr(effRate), pt(468f), base, rightPaint)
                        canvas.drawText(formatInr(rowAmt), pt(558f), base, rightMediumPaint)
                        canvas.drawLine(pt(MARGIN_LEFT), pt(y + rowH), pt(MARGIN_RIGHT), pt(y + rowH), gridLinePaint)
                        y += rowH
                    }
                }

                // Workshop charges rows for this estimate
                val chargeRows = listOfNotNull(
                    if (est.labourCharges > 0) "Labour Charges" to est.labourCharges else null,
                    if (est.dentingCharges > 0) "Denting & Sheet Metal" to est.dentingCharges else null,
                    if (est.paintingCharges > 0) "Painting & Primer Work" to est.paintingCharges else null,
                    if (est.mechanicalCharges > 0) "Mechanical & Electrical" to est.mechanicalCharges else null,
                    if (est.otherCharges > 0) "Consumables / Other" to est.otherCharges else null,
                    if (est.discount > 0) "Discount (-)" to -est.discount else null
                )
                if (chargeRows.isNotEmpty()) {
                    val chargesH = 22f + chargeRows.size * 16f
                    y = ensureSpace(chargesH + 8f, y)
                    val chRect = rectPt(MARGIN_LEFT, y + 4f, MARGIN_RIGHT, y + 4f + chargesH)
                    canvas.drawRoundRect(chRect, pt(4f), pt(4f), fillPaint(COLOR_CARD_BG))
                    canvas.drawRoundRect(chRect, pt(4f), pt(4f), strokePaint(COLOR_BORDER, 0.6f))
                    var cy = y + 18f
                    chargeRows.forEach { (lbl, amt) ->
                        canvas.drawText(lbl, pt(MARGIN_LEFT + 12f), pt(cy), bodyPaint)
                        canvas.drawText(formatInr(amt), pt(MARGIN_RIGHT - 12f), pt(cy), if (amt < 0) rightRedPaint else rightMediumPaint)
                        cy += 16f
                    }
                    y += chargesH + 10f
                } else {
                    y += 8f
                }
            }
        }

        // === SECTION 2: EXPENSES ===
        y = ensureSpace(74f, y)
        y = drawSectionBanner(
            "SECTION 2 • WORKSHOP & DIRECT EXPENSES (${expenses.size} ITEM(S))",
            formatInr(totals.expensesAmount),
            y
        )

        if (expenses.isEmpty()) {
            val emptyRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 26f)
            canvas.drawRoundRect(emptyRect, pt(4f), pt(4f), fillPaint(COLOR_CARD_BG))
            canvas.drawText("No direct expenses recorded for this vehicle — ₹0.00", pt(MARGIN_LEFT + 12f), pt(y + 16.5f), bodyPaint)
            y += 36f
        } else {
            fun drawExpHeader(target: Canvas, topY: Float): Float {
                target.drawRoundRect(rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 24f), pt(4f), pt(4f), thPaint)
                val b = pt(topY + 15.5f)
                target.drawText("#", pt(36f), b, thLeft)
                target.drawText("EXPENSE DESCRIPTION", pt(54f), b, thLeft)
                target.drawText("CATEGORY", pt(276f), b, thLeft)
                target.drawText("DATE / MODE", pt(384f), b, thLeft)
                target.drawText("AMOUNT (₹)", pt(558f), b, thRight)
                return topY + 26f
            }

            y = ensureSpace(52f, y)
            y = drawExpHeader(canvas, y)
            expenses.forEachIndexed { idx, exp ->
                val titleLayout = buildStaticLayout(exp.title.ifBlank { "Expense" }, mediumPaint, 212)
                val catLayout = buildStaticLayout(exp.category.ifBlank { "General" }, bodyPaint, 98)
                val dateLayout = buildStaticLayout("${exp.date} (${exp.paymentMode})", bodyPaint, 102)
                val rowH = maxOf(25f, maxOf(layoutHeightPt(titleLayout), layoutHeightPt(catLayout), layoutHeightPt(dateLayout)) + 14f)
                y = ensureSpace(rowH, y) { c, freshY -> drawExpHeader(c, freshY) }

                if (idx % 2 == 1) canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowH), zebraPaint)
                val top = y + 7f
                val base = pt(top + 10f)
                canvas.drawText("${idx + 1}", pt(36f), base, bodyPaint)
                canvas.save(); canvas.translate(pt(54f), pt(top)); titleLayout.draw(canvas); canvas.restore()
                canvas.save(); canvas.translate(pt(276f), pt(top)); catLayout.draw(canvas); canvas.restore()
                canvas.save(); canvas.translate(pt(384f), pt(top)); dateLayout.draw(canvas); canvas.restore()
                canvas.drawText(formatInr(exp.amount), pt(558f), base, rightMediumPaint)
                canvas.drawLine(pt(MARGIN_LEFT), pt(y + rowH), pt(MARGIN_RIGHT), pt(y + rowH), gridLinePaint)
                y += rowH
            }
            y += 12f
        }

        // === SECTION 3: USED CAR PARTS ===
        y = ensureSpace(74f, y)
        y = drawSectionBanner(
            "SECTION 3 • USED CAR PARTS (${usedParts.size} PART(S))",
            formatInr(totals.usedPartsAmount),
            y
        )

        if (usedParts.isEmpty()) {
            val emptyRect = rectPt(MARGIN_LEFT, y, MARGIN_RIGHT, y + 26f)
            canvas.drawRoundRect(emptyRect, pt(4f), pt(4f), fillPaint(COLOR_CARD_BG))
            canvas.drawText("No used car parts recorded for this vehicle — ₹0.00", pt(MARGIN_LEFT + 12f), pt(y + 16.5f), bodyPaint)
            y += 36f
        } else {
            fun drawUsedBillHeader(target: Canvas, topY: Float): Float {
                target.drawRoundRect(rectPt(MARGIN_LEFT, topY, MARGIN_RIGHT, topY + 24f), pt(4f), pt(4f), thPaint)
                val b = pt(topY + 15.5f)
                target.drawText("#", pt(36f), b, thLeft)
                target.drawText("USED PART & CODE", pt(54f), b, thLeft)
                target.drawText("CONDITION", pt(246f), b, thLeft)
                target.drawText("VENDOR / STATUS", pt(346f), b, thLeft)
                target.drawText("PRICE (₹)", pt(558f), b, thRight)
                return topY + 26f
            }

            y = ensureSpace(52f, y)
            y = drawUsedBillHeader(canvas, y)
            usedParts.forEachIndexed { idx, part ->
                val pTitle = if (part.partCode.isNotBlank()) "${part.partName} (${part.partCode})" else part.partName
                val pLayout = buildStaticLayout(pTitle.ifBlank { "Used Part" }, mediumPaint, 182)
                val cLayout = buildStaticLayout(part.conditionGrade.ifBlank { "Good" }, bodyPaint, 92)
                val vStr = listOf(part.vendorName.ifBlank { "Salvage" }, part.status).joinToString(" • ")
                val vLayout = buildStaticLayout(vStr, bodyPaint, 128)
                val rowH = maxOf(25f, maxOf(layoutHeightPt(pLayout), layoutHeightPt(cLayout), layoutHeightPt(vLayout)) + 14f)
                y = ensureSpace(rowH, y) { c, freshY -> drawUsedBillHeader(c, freshY) }

                if (idx % 2 == 1) canvas.drawRect(pt(MARGIN_LEFT), pt(y), pt(MARGIN_RIGHT), pt(y + rowH), zebraPaint)
                val top = y + 7f
                val base = pt(top + 10f)
                canvas.drawText("${idx + 1}", pt(36f), base, bodyPaint)
                canvas.save(); canvas.translate(pt(54f), pt(top)); pLayout.draw(canvas); canvas.restore()
                canvas.save(); canvas.translate(pt(246f), pt(top)); cLayout.draw(canvas); canvas.restore()
                canvas.save(); canvas.translate(pt(346f), pt(top)); vLayout.draw(canvas); canvas.restore()
                canvas.drawText(formatInr(part.agreedPrice), pt(558f), base, rightMediumPaint)
                canvas.drawLine(pt(MARGIN_LEFT), pt(y + rowH), pt(MARGIN_RIGHT), pt(y + rowH), gridLinePaint)
                y += rowH
            }
            y += 14f
        }

        // === FINAL CONSOLIDATED BILL TOTAL + WORDS + SIGNATURE ===
        val paymentRows = if (payments.isNotEmpty()) 2 else 0
        val rightBoxH = (3 + paymentRows) * 19f + 54f
        val footerAreaH = maxOf(rightBoxH, 118f) + 74f
        if (y + footerAreaH > PAGE_HEIGHT - 36f) {
            y = nextPage("VEHICLE BILL SUMMARY")
        } else {
            y += 10f
        }

        val summaryTop = y
        val leftW = 256f
        val wordsBox = rectPt(MARGIN_LEFT, summaryTop, MARGIN_LEFT + leftW, summaryTop + 60f)
        canvas.drawRoundRect(wordsBox, pt(5f), pt(5f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(wordsBox, pt(5f), pt(5f), strokePaint(COLOR_BORDER, 0.8f))
        canvas.drawText("BILL AMOUNT IN WORDS (INR)", pt(MARGIN_LEFT + 10f), pt(summaryTop + 15f), labelPaint)
        val wordsLayout = buildStaticLayout(convertAmountToIndianWords(totals.grandBillTotal), mediumPaint, (leftW - 20f).toInt())
        canvas.save()
        canvas.translate(pt(MARGIN_LEFT + 10f), pt(summaryTop + 23f))
        wordsLayout.draw(canvas)
        canvas.restore()

        var leftCursorY = summaryTop + 70f
        if (billNotes.isNotBlank()) {
            canvas.drawText("BILLING NOTES", pt(MARGIN_LEFT), pt(leftCursorY), labelPaint)
            leftCursorY += 6f
            val notesLayout = buildStaticLayout(billNotes, bodyPaint, leftW.toInt())
            canvas.save(); canvas.translate(pt(MARGIN_LEFT), pt(leftCursorY)); notesLayout.draw(canvas); canvas.restore()
            leftCursorY += layoutHeightPt(notesLayout) + 10f
        }

        val sumLeft = MARGIN_LEFT + leftW + 14f
        val sumRect = rectPt(sumLeft, summaryTop, MARGIN_RIGHT, summaryTop + rightBoxH)
        canvas.drawRoundRect(sumRect, pt(6f), pt(6f), fillPaint(COLOR_CARD_BG))
        canvas.drawRoundRect(sumRect, pt(6f), pt(6f), strokePaint(COLOR_BORDER, 0.9f))

        var sy = summaryTop + 20f
        canvas.drawText("1. Estimate Amount:", pt(sumLeft + 12f), pt(sy), bodyPaint)
        canvas.drawText(formatInr(totals.estimateAmount), pt(MARGIN_RIGHT - 12f), pt(sy), rightMediumPaint)
        sy += 19f
        canvas.drawText("2. Direct Expenses:", pt(sumLeft + 12f), pt(sy), bodyPaint)
        canvas.drawText(formatInr(totals.expensesAmount), pt(MARGIN_RIGHT - 12f), pt(sy), rightMediumPaint)
        sy += 19f
        canvas.drawText("3. Used Car Parts:", pt(sumLeft + 12f), pt(sy), bodyPaint)
        canvas.drawText(formatInr(totals.usedPartsAmount), pt(MARGIN_RIGHT - 12f), pt(sy), rightMediumPaint)
        sy += 19f

        val gtBar = rectPt(sumLeft + 6f, sy - 4f, MARGIN_RIGHT - 6f, sy + 26f)
        canvas.drawRoundRect(gtBar, pt(5f), pt(5f), fillPaint(COLOR_NAVY_DARK))
        canvas.drawText("TOTAL VEHICLE BILL", pt(sumLeft + 14f), pt(sy + 15f), cleanHeaderPaint(9.4f, Paint.Align.LEFT))
        canvas.drawText(formatInr(totals.grandBillTotal), pt(MARGIN_RIGHT - 14f), pt(sy + 15f), cleanRightPaint(11.0f, COLOR_AMBER, bold = true))
        sy += 40f

        if (payments.isNotEmpty()) {
            canvas.drawText("Payments Received (${payments.size}):", pt(sumLeft + 12f), pt(sy), bodyPaint)
            canvas.drawText("- ${formatInr(totals.paymentsReceived)}", pt(MARGIN_RIGHT - 12f), pt(sy), rightGreenPaint)
            sy += 19f
            canvas.drawText("Net Balance Due:", pt(sumLeft + 12f), pt(sy), boldPaint)
            canvas.drawText(formatInr(totals.balanceDue), pt(MARGIN_RIGHT - 12f), pt(sy), cleanRightPaint(9.6f, if (totals.balanceDue > 0) COLOR_RED else COLOR_GREEN, bold = true))
        }

        val sigBoxTop = maxOf(maxOf(leftCursorY, summaryTop + rightBoxH) + 18f, PAGE_HEIGHT - 96f)
        val sigBoxH = 48f
        val sigW = 212f
        val sigStroke = strokePaint(COLOR_BORDER, 0.8f)
        canvas.drawRoundRect(rectPt(MARGIN_LEFT, sigBoxTop, MARGIN_LEFT + sigW, sigBoxTop + sigBoxH), pt(4f), pt(4f), sigStroke)
        canvas.drawRoundRect(rectPt(MARGIN_RIGHT - sigW, sigBoxTop, MARGIN_RIGHT, sigBoxTop + sigBoxH), pt(4f), pt(4f), sigStroke)
        canvas.drawText("Customer / Owner Acceptance", pt(MARGIN_LEFT + 10f), pt(sigBoxTop + sigBoxH - 9f), labelPaint)
        canvas.drawText("For AK MOTORS AMRAVATI (Auth. Sign)", pt(MARGIN_RIGHT - sigW + 10f), pt(sigBoxTop + sigBoxH - 9f), cleanMediumTextPaint(8.2f, COLOR_SLATE_900))

        drawPageFooter(canvas, pageNum)
        pdfDoc.finishPage(page)

        val safeReg = vehicle.registrationNumber.ifBlank { "VEHICLE" }.replace(Regex("[^A-Za-z0-9_-]"), "")
        val file = File(context.cacheDir, "AKM_VEHICLE_BILL_${safeReg}.pdf")
        FileOutputStream(file).use { out -> pdfDoc.writeTo(out) }
        pdfDoc.close()
        return file
    }

    private fun drawExecutiveHeader(canvas: Canvas, docTitle: String, docSubBadge: String = "") {
        canvas.drawRect(rectPt(0f, 0f, PAGE_WIDTH.toFloat(), 108f), fillPaint(COLOR_NAVY_DARK))

        // Automotive Orange & Amber Accent Stripes
        canvas.drawRect(rectPt(0f, 108f, PAGE_WIDTH.toFloat(), 112f), fillPaint(COLOR_ORANGE))
        canvas.drawRect(rectPt(0f, 112f, PAGE_WIDTH.toFloat(), 114.5f), fillPaint(COLOR_AMBER))

        // AK Motors Shield Logo Vector on Canvas
        val shieldBg = fillPaint(COLOR_ORANGE)
        val shieldBorder = strokePaint(COLOR_AMBER, 2.2f)
        val shieldInner = fillPaint(COLOR_INDIGO)

        val logoLeft = pt(28f)
        val logoTop = pt(16f)
        val logoRight = pt(84f)
        val logoBottom = pt(86f)
        val shieldCenterX = (logoLeft + logoRight) / 2f
        val shieldPath = Path().apply {
            moveTo(shieldCenterX, logoTop)
            lineTo(logoRight, logoTop + pt(13f))
            quadTo(logoRight, logoTop + pt(44f), shieldCenterX, logoBottom)
            quadTo(logoLeft, logoTop + pt(44f), logoLeft, logoTop + pt(13f))
            close()
        }
        canvas.drawPath(shieldPath, shieldBg)
        canvas.drawPath(shieldPath, shieldBorder)

        val innerPath = Path().apply {
            moveTo(shieldCenterX, logoTop + pt(4f))
            lineTo(logoRight - pt(3.5f), logoTop + pt(15f))
            quadTo(logoRight - pt(3.5f), logoTop + pt(42f), shieldCenterX, logoBottom - pt(4.5f))
            quadTo(logoLeft + pt(3.5f), logoTop + pt(42f), logoLeft + pt(3.5f), logoTop + pt(15f))
            close()
        }
        canvas.drawPath(innerPath, shieldInner)

        canvas.drawText("AK", shieldCenterX, logoTop + pt(39f), Paint().apply {
            configurePdfPaint(this)
            color = Color.WHITE
            textSize = pt(19.5f)
            typeface = TYPEFACE_SANS_BOLD
            letterSpacing = 0.04f
            textAlign = Paint.Align.CENTER
        })
        canvas.drawText("MOTORS", shieldCenterX, logoTop + pt(50.5f), Paint().apply {
            configurePdfPaint(this)
            color = COLOR_AMBER
            textSize = pt(7.0f)
            typeface = TYPEFACE_SANS_MEDIUM
            letterSpacing = 0.07f
            textAlign = Paint.Align.CENTER
        })
        canvas.drawText("★", shieldCenterX, logoTop + pt(61f), Paint().apply {
            configurePdfPaint(this)
            color = COLOR_AMBER
            textSize = pt(8.5f)
            textAlign = Paint.Align.CENTER
        })

        // Company Header Details — cleanly clear of the right badge
        val titlePaint = Paint().apply {
            configurePdfPaint(this)
            color = Color.WHITE
            textSize = pt(17.5f)
            typeface = TYPEFACE_SANS_BOLD
            letterSpacing = 0.045f
        }
        val subPaint = Paint().apply {
            configurePdfPaint(this)
            color = COLOR_AMBER
            textSize = pt(7.9f)
            typeface = TYPEFACE_SANS_MEDIUM
            letterSpacing = 0.04f
        }
        val addrPaint = Paint().apply {
            configurePdfPaint(this)
            color = 0xFFE2E8F0.toInt()
            textSize = pt(8.1f)
            typeface = TYPEFACE_SANS_REGULAR
            letterSpacing = 0.025f
        }

        canvas.drawText("AK MOTORS AMRAVATI", pt(96f), pt(35f), titlePaint)
        canvas.drawText("ACCIDENT REPAIR • ESTIMATES • OEM SPARE PARTS", pt(96f), pt(51f), subPaint)
        canvas.drawText("Helpline / WhatsApp: +91 8788552484  •  Amravati, Maharashtra", pt(96f), pt(67f), addrPaint)
        canvas.drawText("Navsari Ring Road, In Front of Mannat Palace, Amravati - 444601", pt(96f), pt(82f), addrPaint)

        // Right-aligned Document Type Badge
        val docBadgeRect = rectPt(PAGE_WIDTH - 196f, 20f, PAGE_WIDTH - 28f, 46f)
        canvas.drawRoundRect(docBadgeRect, pt(5f), pt(5f), fillPaint(COLOR_ORANGE))
        canvas.drawText(docTitle, pt(PAGE_WIDTH - 112f), pt(36.5f), Paint().apply {
            configurePdfPaint(this)
            color = Color.WHITE
            textSize = pt(8.6f)
            typeface = TYPEFACE_SANS_BOLD
            letterSpacing = 0.055f
            textAlign = Paint.Align.CENTER
        })

        if (docSubBadge.isNotBlank()) {
            canvas.drawText(docSubBadge.take(24), pt(PAGE_WIDTH - 28f), pt(61f), Paint().apply {
                configurePdfPaint(this)
                color = Color.WHITE
                textSize = pt(8.0f)
                typeface = TYPEFACE_SANS_MEDIUM
                letterSpacing = 0.04f
                textAlign = Paint.Align.RIGHT
            })
        }
    }

    private fun drawPageFooter(canvas: Canvas, pageNumber: Int) {
        val linePaint = strokePaint(COLOR_BORDER, 0.6f)
        canvas.drawLine(pt(MARGIN_LEFT), pt(PAGE_HEIGHT - 30f), pt(MARGIN_RIGHT), pt(PAGE_HEIGHT - 30f), linePaint)
        val footerPaint = Paint().apply {
            configurePdfPaint(this)
            color = COLOR_SLATE_500
            textSize = pt(7.9f)
            typeface = TYPEFACE_SANS_REGULAR
            letterSpacing = 0.025f
        }
        canvas.drawText(
            "AK MOTORS AMRAVATI • Navsari Ring Road • Ph: +91 8788552484",
            pt(MARGIN_LEFT),
            pt(PAGE_HEIGHT - 16f),
            footerPaint
        )
        canvas.drawText(
            "Page $pageNumber",
            pt(MARGIN_RIGHT),
            pt(PAGE_HEIGHT - 16f),
            Paint(footerPaint).apply { textAlign = Paint.Align.RIGHT }
        )
    }

    // --- PDF Sharing / Downloading / Printing Helpers ---
    fun sharePdf(context: Context, pdfFile: File) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Share via WhatsApp or Email"))
        }.onFailure {
            android.widget.Toast.makeText(context, "No app found to share PDF", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun viewPdf(context: Context, pdfFile: File) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            sharePdf(context, pdfFile)
        }
    }

    fun downloadPdfToPublicFolder(context: Context, pdfFile: File): File? {
        com.example.util.PartsDocumentHelper.downloadFileToPublicFolder(context, pdfFile, "application/pdf")
        return pdfFile
    }
}
