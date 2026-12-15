package com.example

import com.example.data.entity.Estimate
import com.example.data.entity.EstimateItem
import com.example.data.entity.InventoryStockItem
import com.example.data.entity.OemPart
import com.example.data.entity.PurchaseOrder
import com.example.data.entity.PurchaseOrderItem
import com.example.data.entity.Vehicle
import com.example.data.entity.VehiclePartRequirement
import com.example.ai.FirebaseAiRepository
import com.example.ai.PlaceholderAiRepository
import com.example.data.entity.VehicleDocument
import com.example.data.repository.GarageRepository
import com.example.pdf.PdfGenerator
import com.example.ui.components.RtoLookupHelper
import com.example.ui.screens.sanitizeDecimalInput
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.ThemeColorHelper
import com.example.util.BackupHelper
import com.example.util.KycDocumentSideCodec
import com.example.util.KycDocumentSides
import com.example.util.OcrLineBox
import com.example.util.PartsDocumentHelper
import com.example.util.RtoVehicleAutofillHelper
import com.example.util.WhatsAppHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream

class ExampleUnitTest {
    @Test
    fun testRtoLookupHelper() {
        val amravati = RtoLookupHelper.lookup("MH 27 AB 1234")
        assertEquals("Maharashtra", amravati.state)
        assertEquals("Amravati RTO (MH-27)", amravati.rtoDivision)
        assertTrue(amravati.isRecognized)

        val yavatmal = RtoLookupHelper.lookup("MH-29-CD-5678")
        assertEquals("Maharashtra", yavatmal.state)
        assertEquals("Yavatmal RTO (MH-29)", yavatmal.rtoDivision)

        val akola = RtoLookupHelper.lookup("MH30EF1234")
        assertEquals("Maharashtra", akola.state)
        assertEquals("Akola RTO (MH-30)", akola.rtoDivision)
    }

    @Test
    fun testCurrencyFormatting() {
        val formatted = PdfGenerator.formatInr(450000.0)
        assertTrue(formatted.contains("4,50,000") || formatted.contains("450,000"))
        assertTrue(formatted.startsWith("₹"))
    }

    @Test
    fun testEstimateCalculations() {
        val qty = 2
        val buyPrice = 3800.0
        val sellPrice = 4900.0

        val totalBuy = qty * buyPrice
        val totalSell = qty * sellPrice
        val grossMargin = totalSell - totalBuy

        assertEquals(7600.0, totalBuy, 0.01)
        assertEquals(9800.0, totalSell, 0.01)
        assertEquals(2200.0, grossMargin, 0.01)
    }

    @Test
    fun testExcelXlsxExportAndImportRoundtrip() {
        val tempFile = File.createTempFile("akm_test_est", ".xlsx")
        try {
            val estimate = Estimate(
                id = "AKM_EST_MH27AB1234_001",
                estimateNumber = "AKM_EST_MH27AB1234_001",
                vehicleId = "AKM-V001",
                registrationNumber = "MH27AB1234",
                makeAndModel = "Tata Nexon",
                customerName = "Rameshwar Patil",
                estimateDate = "15 Nov 2026"
            )
            val items = listOf(
                EstimateItem(
                    estimateId = estimate.id,
                    vehicleId = estimate.vehicleId,
                    partName = "Front Bumper Assembly",
                    oemNumber = "5424541001",
                    quantity = 2,
                    purchasePrice = 4900.0,
                    sellingPrice = 4900.0
                ),
                EstimateItem(
                    estimateId = estimate.id,
                    vehicleId = estimate.vehicleId,
                    partName = "Headlight Assembly LH",
                    oemNumber = "5424544015",
                    quantity = 1,
                    purchasePrice = 8100.0,
                    sellingPrice = 8100.0
                )
            )

            PartsDocumentHelper.writeEstimateWorkbook(tempFile, estimate, items)
            assertTrue(tempFile.exists() && tempFile.length() > 500)

            val grid = FileInputStream(tempFile).use { PartsDocumentHelper.parseXlsxGrid(it) }
            val parsed = PartsDocumentHelper.parseRowsFromGrid(grid)

            assertEquals(2, parsed.size)
            assertEquals("Front Bumper Assembly", parsed[0].partName)
            assertEquals("5424541001", parsed[0].oemNumber)
            assertEquals(2, parsed[0].quantity)
            assertEquals(4900.0, parsed[0].rate, 0.01)

            assertEquals("Headlight Assembly LH", parsed[1].partName)
            assertEquals("5424544015", parsed[1].oemNumber)
            assertEquals(1, parsed[1].quantity)
            assertEquals(8100.0, parsed[1].rate, 0.01)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun testCsvAndPdfTextParsing() {
        val csv = """
            Sr No,Part Name,Part Number,Quantity,Rate
            1,AC Condenser with Receiver,97606-M1000,1,6500
            2,"Engine Hood, Steel",5424531002,1,7200
            ,Total,,,13700
        """.trimIndent()

        val csvGrid = PartsDocumentHelper.parseDelimitedText(csv)
        val csvParsed = PartsDocumentHelper.parseRowsFromGrid(csvGrid)
        assertEquals(2, csvParsed.size)
        assertEquals("AC Condenser with Receiver", csvParsed[0].partName)
        assertEquals("97606-M1000", csvParsed[0].oemNumber)
        assertEquals(6500.0, csvParsed[0].rate, 0.01)
        assertEquals("Engine Hood, Steel", csvParsed[1].partName)

        val pdfText = """
            AK MOTORS AMRAVATI
            Spare Part Description   OEM Part No.   Qty   Rate   Total (₹)
            1 Front Fender Panel LH 5424531050 1 3,450.00 3,450.00
            2 ORVM Mirror Assembly 87610-M1000 2 2,100.00 4,200.00
            Parts Total: ₹7,650.00
            Terms & Conditions:
        """.trimIndent()

        val pdfParsed = PartsDocumentHelper.parseLinesFromPdfText(pdfText)
        assertEquals(2, pdfParsed.size)
        assertEquals("Front Fender Panel LH", pdfParsed[0].partName)
        assertEquals("5424531050", pdfParsed[0].oemNumber)
        assertEquals(1, pdfParsed[0].quantity)
        assertEquals(3450.0, pdfParsed[0].rate, 0.01)

        assertEquals("ORVM Mirror Assembly", pdfParsed[1].partName)
        assertEquals("87610-M1000", pdfParsed[1].oemNumber)
        assertEquals(2, pdfParsed[1].quantity)
        assertEquals(2100.0, pdfParsed[1].rate, 0.01)
    }

    @Test
    fun testReconstructRowsFromBoundingBoxes() {
        val boxes = listOf(
            OcrLineBox("Front Bumper Assembly", left = 40, top = 100, bottom = 124),
            OcrLineBox("5424541001", left = 260, top = 102, bottom = 123),
            OcrLineBox("2", left = 400, top = 101, bottom = 122),
            OcrLineBox("4900", left = 470, top = 102, bottom = 124),
            OcrLineBox("Cooling Radiator", left = 42, top = 148, bottom = 172),
            OcrLineBox("5424501020", left = 262, top = 149, bottom = 170),
            OcrLineBox("1", left = 400, top = 150, bottom = 171),
            OcrLineBox("5900", left = 472, top = 149, bottom = 171)
        )
        val reconstructed = PartsDocumentHelper.reconstructRowsFromBoundingBoxes(boxes)
        val parsed = PartsDocumentHelper.parseLinesFromPdfText(reconstructed)
        assertEquals(2, parsed.size)
        assertEquals("Front Bumper Assembly", parsed[0].partName)
        assertEquals("5424541001", parsed[0].oemNumber)
        assertEquals(2, parsed[0].quantity)
        assertEquals(4900.0, parsed[0].rate, 0.01)

        assertEquals("Cooling Radiator", parsed[1].partName)
        assertEquals("5424501020", parsed[1].oemNumber)
        assertEquals(1, parsed[1].quantity)
        assertEquals(5900.0, parsed[1].rate, 0.01)
    }

    @Test
    fun testInferOemMakeAndCategory() {
        val (make1, cat1) = PartsDocumentHelper.inferOemMakeAndCategory("Tata Nexon Front Bumper Assembly")
        assertEquals("Tata", make1)
        assertEquals("Front Bumper", cat1)

        val (make2, cat2) = PartsDocumentHelper.inferOemMakeAndCategory("Hyundai Creta LED Headlamp LH")
        assertEquals("Hyundai", make2)
        assertEquals("Headlight", cat2)

        val (make3, cat3) = PartsDocumentHelper.inferOemMakeAndCategory("Ertiga Rear Bumper Cover", fallbackMake = "Universal")
        assertEquals("Maruti Suzuki", make3)
        assertEquals("Rear Bumper", cat3)
    }

    @Test
    fun testOemCatalogueExcelExportAndParseRoundtrip() {
        val tempFile = File.createTempFile("akm_oem_master", ".xlsx")
        try {
            val parts = listOf(
                OemPart(
                    vehicleMake = "Tata",
                    vehicleModel = "Nexon",
                    partName = "Front Bumper Cover",
                    oemPartNumber = "5424541001",
                    category = "Front Bumper",
                    defaultPurchasePrice = 3800.0,
                    defaultSellingPrice = 4900.0,
                    stockQuantity = 4,
                    rackLocation = "R1-A2"
                )
            )
            PartsDocumentHelper.writeOemCatalogueWorkbook(tempFile, parts)
            assertTrue(tempFile.exists() && tempFile.length() > 500)

            val grid = FileInputStream(tempFile).use { PartsDocumentHelper.parseXlsxGrid(it) }
            val parsed = PartsDocumentHelper.parseRowsFromGrid(grid)
            assertEquals(1, parsed.size)
            assertEquals("Front Bumper Cover", parsed[0].partName)
            assertEquals("5424541001", parsed[0].oemNumber)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun testAmountToIndianWords() {
        assertEquals(
            "One Lakh Twenty Five Thousand Four Hundred Fifty Rupees Only",
            PdfGenerator.convertAmountToIndianWords(125450.0)
        )
        assertEquals("Zero Rupees Only", PdfGenerator.convertAmountToIndianWords(0.0))
    }

    @Test
    fun testPhysicalInventoryExcelExportAndParseRoundtrip() {
        val tempFile = File.createTempFile("akm_stock_test", ".xlsx")
        try {
            val stock = listOf(
                InventoryStockItem(
                    companyMake = "Tata",
                    vehicleModel = "Punch",
                    partName = "Front Bumper Assembly",
                    oemPartNumber = "544588510101",
                    price = 4650.0,
                    stockQuantity = 5,
                    location = "Rack A1"
                ),
                InventoryStockItem(
                    companyMake = "Maruti Suzuki",
                    vehicleModel = "Swift",
                    partName = "Headlight Assembly LH",
                    oemPartNumber = "35320M55R00",
                    price = 5200.0,
                    stockQuantity = 3,
                    location = "Rack B2"
                )
            )
            PartsDocumentHelper.writePhysicalInventoryWorkbook(tempFile, stock)
            assertTrue(tempFile.exists() && tempFile.length() > 500)

            val grid = FileInputStream(tempFile).use { PartsDocumentHelper.parseXlsxGrid(it) }
            val parsed = PartsDocumentHelper.parseRowsFromGrid(grid)
            assertEquals(2, parsed.size)
            assertEquals("Tata", parsed[0].make)
            assertEquals("Punch", parsed[0].model)
            assertEquals("Front Bumper Assembly", parsed[0].partName)
            assertEquals("544588510101", parsed[0].oemNumber)
            assertEquals(5, parsed[0].quantity)
            assertEquals(4650.0, parsed[0].rate, 0.01)
            assertEquals("Rack A1", parsed[0].location)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun testWhatsAppHelperFormattingAndPhoneNormalization() {
        assertEquals("919823411223", WhatsAppHelper.normalizeWhatsAppDigits("98234 11223"))
        assertEquals("919823411223", WhatsAppHelper.normalizeWhatsAppDigits("09823411223"))
        assertEquals("919823411223", WhatsAppHelper.normalizeWhatsAppDigits("+91-9823411223"))
        assertEquals("", WhatsAppHelper.normalizeWhatsAppDigits("12345"))

        val est = Estimate(
            id = "AKM_EST_MH27AB1234_001",
            estimateNumber = "AKM_EST_MH27AB1234_001",
            vehicleId = "AKM-V001",
            registrationNumber = "MH27AB1234",
            makeAndModel = "Tata Nexon",
            customerName = "Rameshwar Patil",
            estimateDate = "20 Nov 2026",
            labourCharges = 5000.0
        )
        val estMsg = WhatsAppHelper.buildCustomerEstimateMessage(
            est,
            listOf(EstimateItem(estimateId = est.id, vehicleId = est.vehicleId, partName = "Front Bumper", oemNumber = "5424541001", quantity = 1, sellingPrice = 4500.0))
        )
        assertTrue(estMsg.contains("AKM_EST_MH27AB1234_001"))
        assertTrue(estMsg.contains("MH27AB1234"))
        assertTrue(estMsg.contains("Front Bumper"))
        assertTrue(estMsg.contains("9,500"))

        val readyMsg = WhatsAppHelper.buildVehicleDeliveryStatusMessage(
            vehicle = Vehicle(id = "V1", registrationNumber = "MH10EV7729", make = "Tata", model = "Punch", sellerName = "Awais", repairStatus = "Ready for Delivery"),
            isReadyForDelivery = true,
            pendingPartsCount = 0,
            receivedPartsCount = 4,
            pendingBalance = 12000.0
        )
        assertTrue(readyMsg.contains("READY FOR DELIVERY"))
        assertTrue(readyMsg.contains("MH10EV7729"))
        assertTrue(readyMsg.contains("12,000"))

        val supMsg = WhatsAppHelper.buildSupplierPendingPartsMessage(
            supplierName = "Amravati Auto Spares",
            requirements = listOf(
                VehiclePartRequirement(vehicleId = "V1", registrationNumber = "MH10EV7729", makeAndModel = "Tata Punch", partName = "Latch Assy", oemNumber = "544281110101", requiredQuantity = 2, receivedQuantity = 0, priority = "Urgent")
            )
        )
        assertTrue(supMsg.contains("Amravati Auto Spares"))
        assertTrue(supMsg.contains("MH10EV7729"))
        assertTrue(supMsg.contains("544281110101"))
        assertTrue(supMsg.contains("URGENT"))

        val poMsg = WhatsAppHelper.buildPurchaseOrderMessage(
            po = PurchaseOrder(id = "PO-01", poNumber = "AKM/PO/2026/001", supplierName = "Vidarbha Motors", orderDate = "20 Nov 2026", totalAmount = 15000.0),
            items = listOf(PurchaseOrderItem(poId = "PO-01", vehicleId = "V1", vehicleNumber = "MH27AB1234", makeAndModel = "Tata Nexon", partName = "Radiator", oemNumber = "5424501020", quantity = 1, purchasePrice = 15000.0))
        )
        assertTrue(poMsg.contains("AKM/PO/2026/001"))
        assertTrue(poMsg.contains("Vidarbha Motors"))
        assertTrue(poMsg.contains("Radiator"))
    }

    @Test
    fun testExcelImportWithQualityAndNumericOemNoUploadedFallback() {
        val csvWithBom = "\uFEFF" + """
            Sr No,Parts Name,Parts Number,Parts Quality,Qty,Parts Rate
            1,Front Bumper Assembly,5424541001.0,OEM Genuine,2,4950
            2,Fog Lamp LH,,Caparo Aftermarket,1,1250
            3,Headlight RH,35120M55R00,OEM Genuine,1,6800
        """.trimIndent()

        val grid = PartsDocumentHelper.parseDelimitedText(csvWithBom)
        val parsed = PartsDocumentHelper.parseRowsFromGrid(grid)

        assertEquals(3, parsed.size)
        assertEquals("Front Bumper Assembly", parsed[0].partName)
        assertEquals("5424541001", parsed[0].oemNumber)
        assertEquals("OEM Genuine", parsed[0].quality)
        assertEquals(2, parsed[0].quantity)
        assertEquals(4950.0, parsed[0].rate, 0.01)

        // Blank Parts Number must stay blank, NEVER "UPLOADED"
        assertEquals("Fog Lamp LH", parsed[1].partName)
        assertEquals("", parsed[1].oemNumber)
        assertEquals("Caparo Aftermarket", parsed[1].quality)
        assertEquals(1, parsed[1].quantity)
        assertEquals(1250.0, parsed[1].rate, 0.01)
        assertFalse(parsed.any { it.oemNumber.equals("UPLOADED", ignoreCase = true) || it.partName.equals("UPLOADED", ignoreCase = true) })

        assertEquals("35120M55R00", parsed[2].oemNumber)
        assertEquals(6800.0, parsed[2].rate, 0.01)
    }

    @Test
    fun testMultiDeviceSyncIdGeneratorFiveDevices() {
        val ids = mutableSetOf<Long>()
        val phones = listOf("phone_1", "phone_2", "phone_3", "phone_4", "phone_5")
        phones.forEach { phoneId ->
            com.example.cloud.SyncIdGenerator.configureDeviceSalt(phoneId)
            repeat(25) {
                val next = com.example.cloud.SyncIdGenerator.nextId()
                assertTrue(next > 0L)
                assertTrue("Duplicate ID generated across devices: $next", ids.add(next))
            }
        }
        assertEquals(125, ids.size)
    }

    @Test
    fun testFiveExecutiveThemesExist() {
        assertEquals(5, AppThemeMode.entries.size)
        assertTrue(AppThemeMode.entries.contains(AppThemeMode.EMERALD_EXECUTIVE))
        assertTrue(AppThemeMode.entries.contains(AppThemeMode.MIDNIGHT_CARBON))
    }

    @Test
    fun testRtoVehicleAutofillParivahanTextAndVinDecoding() {
        val vahanText = """
            Registration No
            MH27CR4512
            Maker's Name
            TATA MOTORS PASSENGER VEHICLES LTD
            Maker Model
            NEXON XZ+ DIESEL
            Fuel Type: DIESEL
            Mfg. Date: 04/2023
            Registration Date: 18-May-2023
            Owner Serial No: 1
            Owner Name: AMOL DESHMUKH
            Engine No: REVTRQ882190
            Chassis No: MAT627145PNK12345
            Registering Authority: AMRAVATI, Maharashtra
        """.trimIndent()

        val parsed = RtoVehicleAutofillHelper.parseRtoOrRcText(vahanText, "Parivahan Vahan")
        assertEquals("MH27CR4512", parsed.registrationNumber)
        assertEquals("Tata", parsed.make)
        assertEquals("Nexon", parsed.model)
        assertEquals("XZ+", parsed.variant)
        assertEquals(2023, parsed.manufacturingYear)
        assertEquals(2023, parsed.registrationYear)
        assertEquals("Diesel", parsed.fuelType)
        assertEquals("1st Owner", parsed.ownership)
        assertEquals("REVTRQ882190", parsed.engineNumber)
        assertEquals("MAT627145PNK12345", parsed.chassisNumber)
        assertEquals("AMOL DESHMUKH", parsed.ownerOrSellerName)

        // Direct 17-char VIN decoding check (MA3 = Maruti Suzuki, R = 2024)
        val (vinMake, vinYear) = RtoVehicleAutofillHelper.decodeVinOrChassis("MA3EWDE1SR0123456")
        assertEquals("Maruti Suzuki", vinMake)
        assertEquals(2024, vinYear)
    }

    @Test
    fun testRtoVehicleAutofillAiJsonParsing() {
        val json = """
            ```json
            {
              "registrationNumber": "MH 31 FA 9001",
              "make": "HYUNDAI MOTOR INDIA LTD",
              "model": "CRETA 1.5 SX(O) IVT",
              "variant": "",
              "manufacturingYear": 2024,
              "registrationYear": 2024,
              "fuelType": "PETROL",
              "transmission": "CVT",
              "ownership": "1",
              "engineNumber": "G4FL123456",
              "chassisNumber": "MALPC812LRM654321",
              "ownerName": "ROHIT PATIL",
              "rtoOffice": "NAGPUR RTO"
            }
            ```
        """.trimIndent()

        val parsed = RtoVehicleAutofillHelper.parseAiJson(json)
        assertEquals("MH31FA9001", parsed.registrationNumber)
        assertEquals("Hyundai", parsed.make)
        assertEquals("Creta", parsed.model)
        assertTrue(parsed.variant.contains("SX(O)"))
        assertEquals(2024, parsed.manufacturingYear)
        assertEquals("Petrol", parsed.fuelType)
        assertEquals("CVT", parsed.transmission)
        assertEquals("1st Owner", parsed.ownership)
    }

    @Test
    fun testThemeColorHelperAndSystemThemeResolution() {
        assertEquals(0xFF2563EBL, ThemeColorHelper.parseHexColorArgb("#2563eb"))
        assertEquals(0xFFDC2626L, ThemeColorHelper.parseHexColorArgb("dc2626"))
        assertEquals(null, ThemeColorHelper.parseHexColorArgb("#1234"))
        assertEquals("#2563EB", ThemeColorHelper.formatHexColor(0xFF2563EBL))

        // White background -> dark readable text; dark background -> white readable text
        assertEquals(0xFF0F172AL, ThemeColorHelper.readableOnColor(0xFFFFFFFFL))
        assertEquals(0xFFFFFFFFL, ThemeColorHelper.readableOnColor(0xFF1E1B4BL))
        assertTrue(ThemeColorHelper.isDarkColor(0xFF090D16L))
        assertFalse(ThemeColorHelper.isDarkColor(0xFFF8FAACL))

        // Dark mode with very dark custom color gets brightened for legibility
        val lifted = ThemeColorHelper.adjustForSurfaceContrast(0xFF111111L, isDarkSurface = true)
        assertTrue(ThemeColorHelper.relativeLuminance(lifted) > ThemeColorHelper.relativeLuminance(0xFF111111L))

        // Follow system dark/light toggle overrides theme cleanly
        assertEquals(
            AppThemeMode.DARK_GLASS,
            ThemeColorHelper.resolveEffectiveThemeMode(AppThemeMode.LIGHT_GLASS, followSystemDarkMode = true, systemInDarkTheme = true)
        )
        assertEquals(
            AppThemeMode.LIGHT_GLASS,
            ThemeColorHelper.resolveEffectiveThemeMode(AppThemeMode.MIDNIGHT_CARBON, followSystemDarkMode = true, systemInDarkTheme = false)
        )
        assertEquals(
            AppThemeMode.EMERALD_EXECUTIVE,
            ThemeColorHelper.resolveEffectiveThemeMode(AppThemeMode.EMERALD_EXECUTIVE, followSystemDarkMode = false, systemInDarkTheme = true)
        )
    }

    @Test
    fun testEstimateDecimalSanitizer() {
        assertEquals("5", sanitizeDecimalInput("0", "05"))
        assertEquals("0.5", sanitizeDecimalInput("0", "0.5"))
        assertEquals("1250.75", sanitizeDecimalInput("1250.", "1250.7.5"))
        assertEquals("4900", sanitizeDecimalInput("", "₹4,900abc"))
    }

    @Test
    fun testKycDocumentSideCodecFrontBackAndLegacyCompatibility() {
        val mixedSides = KycDocumentSides(
            frontUri = "/data/user/0/akm/files/rc_front.jpg",
            frontMime = "image/jpeg",
            frontName = "rc_front.jpg",
            backUri = "/data/user/0/akm/files/rc_back.pdf",
            backMime = "application/pdf",
            backName = "rc_back.pdf"
        )
        val (encodedUri, summaryMime, summaryName) = KycDocumentSideCodec.encode(mixedSides)
        assertTrue(encodedUri.startsWith("AKM_KYC_V2::"))
        assertEquals("multipart/mixed", summaryMime)
        assertEquals("rc_front.jpg + rc_back.pdf", summaryName)

        val decoded = KycDocumentSideCodec.decode(
            VehicleDocument(
                vehicleId = "V1",
                category = "Original RC",
                title = "RC Book",
                fileUri = encodedUri,
                mimeType = summaryMime,
                fileName = summaryName
            )
        )
        assertTrue(decoded.hasFront)
        assertTrue(decoded.hasBack)
        assertEquals("Front + Back", decoded.sideSummaryLabel)
        assertFalse(KycDocumentSideCodec.isFrontPdf(decoded))
        assertTrue(KycDocumentSideCodec.isBackPdf(decoded))
        assertEquals("/data/user/0/akm/files/rc_front.jpg", decoded.frontUri)
        assertEquals("/data/user/0/akm/files/rc_back.pdf", decoded.backUri)

        // Back-only edge case
        val (backOnlyEncoded, _, _) = KycDocumentSideCodec.encode(
            KycDocumentSides(backUri = "/tmp/aadhaar_back.png", backMime = "image/png", backName = "aadhaar_back.png")
        )
        val backOnlyDecoded = KycDocumentSideCodec.decode(backOnlyEncoded)
        assertFalse(backOnlyDecoded.hasFront)
        assertTrue(backOnlyDecoded.hasBack)
        assertEquals("Back Side", backOnlyDecoded.sideSummaryLabel)
        assertEquals("/tmp/aadhaar_back.png", backOnlyDecoded.primaryUri)

        // Legacy plain URI backwards compatibility
        val legacyDecoded = KycDocumentSideCodec.decode(
            fileUri = "/data/user/0/akm/files/old_pan.pdf",
            mimeType = "application/pdf",
            fileName = "old_pan.pdf"
        )
        assertTrue(legacyDecoded.hasFront)
        assertFalse(legacyDecoded.hasBack)
        assertEquals("Front Side", legacyDecoded.sideSummaryLabel)
        assertTrue(KycDocumentSideCodec.isFrontPdf(legacyDecoded))
    }

    @Test
    fun testDecodeVehicleIdentifiersLocallyAndPlaceholderAi() = runBlocking {
        // Tata Diesel via Chassis + Engine + Mfg Date + MH27 Reg
        val decoded = RtoVehicleAutofillHelper.decodeVehicleIdentifiersLocally(
            regNo = "mh 27 ab 1234",
            chassisNo = "MAT627145PNK12345",
            engineNo = "REVTRQ99123",
            dateOrYear = "04/2023"
        )
        assertEquals("MH27AB1234", decoded.registrationNumber)
        assertEquals("Tata", decoded.make)
        assertEquals("Diesel", decoded.fuelType)
        assertEquals(2023, decoded.manufacturingYear)
        assertTrue(decoded.rtoOffice.contains("MH-27"))

        // Short WMI + Maruti Petrol engine prefix
        val shortDecoded = RtoVehicleAutofillHelper.decodeVehicleIdentifiersLocally(
            regNo = "MH30XY9999",
            chassisNo = "MA3",
            engineNo = "K12M887766",
            dateOrYear = "2022"
        )
        assertEquals("Maruti Suzuki", shortDecoded.make)
        assertEquals("Petrol", shortDecoded.fuelType)
        assertEquals(2022, shortDecoded.manufacturingYear)

        // PlaceholderAiRepository deterministic identifier identification
        val placeholderAi = PlaceholderAiRepository()
        val aiRes = placeholderAi.identifyVehicleByIdentifiers(
            registrationNumber = "MH29CD5678",
            chassisNumber = "MA1TA2MK2N1234567",
            engineNumber = "MHAWK554433",
            dateOrYear = "2022"
        )
        assertEquals("MH29CD5678", aiRes?.registrationNumber)
        assertEquals("Mahindra", aiRes?.make)
        assertEquals("Diesel", aiRes?.fuelType)
        assertEquals(2022, aiRes?.manufacturingYear)
    }

    @Test
    fun testPartStageQuantityAdjustmentStepper() {
        val baseReq = VehiclePartRequirement(
            id = 42L,
            vehicleId = "AKM-V001",
            registrationNumber = "MH27CR4512",
            makeAndModel = "Tata Nexon",
            estimateNumber = "EST-001",
            partName = "Headlamp Assembly LH",
            oemNumber = "TATA-HL-01",
            requiredQuantity = 2,
            orderedQuantity = 0,
            receivedQuantity = 0,
            installedQuantity = 0,
            status = "PENDING"
        )

        // Increment Received by +1 (partial 1/2) -> status becomes ORDERED (ordered synced to 1)
        val recPartial = GarageRepository.computeAdjustedRequirement(baseReq, "RECEIVED", +1)
        assertEquals(1, recPartial.receivedQuantity)
        assertEquals(1, recPartial.orderedQuantity)
        assertEquals("ORDERED", recPartial.status)

        // Increment Received again -> 2/2 -> status becomes RECEIVED
        val recFull = GarageRepository.computeAdjustedRequirement(recPartial, "RECEIVED", +1)
        assertEquals(2, recFull.receivedQuantity)
        assertEquals("RECEIVED", recFull.status)

        // Increment Installed +1 -> 1/2 installed -> remains RECEIVED until 2/2
        val instPartial = GarageRepository.computeAdjustedRequirement(recFull, "INSTALLED", +1)
        assertEquals(1, instPartial.installedQuantity)
        assertEquals("RECEIVED", instPartial.status)

        // Trying to decrement Received below Installed (1) stays clamped at 1
        val clampedRec = GarageRepository.computeAdjustedRequirement(instPartial, "RECEIVED", -1)
        assertEquals(1, clampedRec.receivedQuantity)

        // Increment Installed +1 -> 2/2 installed -> status INSTALLED
        val instFull = GarageRepository.computeAdjustedRequirement(instPartial, "INSTALLED", +1)
        assertEquals(2, instFull.installedQuantity)
        assertEquals("INSTALLED", instFull.status)

        // Decrement Installed -1 -> drops back to 1/2 and RECEIVED
        val instBack = GarageRepository.computeAdjustedRequirement(instFull, "INSTALLED", -1)
        assertEquals(1, instBack.installedQuantity)
        assertEquals("RECEIVED", instBack.status)
    }

    @Test
    fun testBackupHelperRewriteDocumentMediaUris() {
        val mixedSides = KycDocumentSides(
            frontUri = "/data/user/0/app/files/vehicle_docs/rc_front.jpg",
            frontMime = "image/jpeg",
            frontName = "rc_front.jpg",
            backUri = "/data/user/0/app/files/vehicle_docs/rc_back.pdf",
            backMime = "application/pdf",
            backName = "rc_back.pdf"
        )
        val (encoded, mime, name) = KycDocumentSideCodec.encode(mixedSides)
        val kycDoc = VehicleDocument(
            id = 7L,
            vehicleId = "AKM-V001",
            registrationNumber = "MH27CR4512",
            category = "Original RC",
            title = "RC Front & Back",
            fileUri = encoded,
            mimeType = mime,
            fileName = name
        )

        // Pack transform -> rewrites both URIs to media_asset tokens while preserving Front+Back PDF/Image types
        val packedDoc = BackupHelper.rewriteDocumentMediaUris(kycDoc) { uri, isPdf ->
            if (isPdf) "media_asset/vehicle_docs/akm_0002.pdf"
            else "media_asset/vehicle_docs/akm_0001.jpg"
        }
        val packedSides = KycDocumentSideCodec.decode(packedDoc)
        assertEquals("media_asset/vehicle_docs/akm_0001.jpg", packedSides.frontUri)
        assertEquals("media_asset/vehicle_docs/akm_0002.pdf", packedSides.backUri)
        assertTrue(KycDocumentSideCodec.isBackPdf(packedSides))
        assertFalse(KycDocumentSideCodec.isFrontPdf(packedSides))

        // Restore transform -> resolves tokens to restored device filesDir
        val restoredDoc = BackupHelper.rewriteDocumentMediaUris(packedDoc) { token, _ ->
            "/data/user/0/newphone/files/" + token.removePrefix(BackupHelper.MEDIA_TOKEN_PREFIX)
        }
        val restoredSides = KycDocumentSideCodec.decode(restoredDoc)
        assertEquals("/data/user/0/newphone/files/vehicle_docs/akm_0001.jpg", restoredSides.frontUri)
        assertEquals("/data/user/0/newphone/files/vehicle_docs/akm_0002.pdf", restoredSides.backUri)
        assertEquals("Front + Back", restoredSides.sideSummaryLabel)

        // Legacy plain URI doc
        val legacyDoc = VehicleDocument(
            id = 8L,
            vehicleId = "AKM-V001",
            registrationNumber = "MH27CR4512",
            category = "Insurance Policy",
            title = "Policy Copy",
            fileUri = "/data/user/0/app/files/vehicle_docs/policy.pdf",
            mimeType = "application/pdf",
            fileName = "policy.pdf"
        )
        val packedLegacy = BackupHelper.rewriteDocumentMediaUris(legacyDoc) { _, isPdf ->
            assertTrue(isPdf)
            "media_asset/vehicle_docs/akm_0003.pdf"
        }
        assertEquals("media_asset/vehicle_docs/akm_0003.pdf", packedLegacy.fileUri)
    }

    @Test
    fun testWhatsAppSupplierMessageMarksVorPriority() {
        val vorPart = VehiclePartRequirement(
            id = 1L,
            vehicleId = "AKM-V001",
            registrationNumber = "MH27AB1234",
            makeAndModel = "Tata Nexon",
            partName = "Front Radiator Core Support",
            oemNumber = "5424501020",
            requiredQuantity = 1,
            receivedQuantity = 0,
            priority = "VOR",
            status = "PENDING"
        )
        val normalPart = VehiclePartRequirement(
            id = 2L,
            vehicleId = "AKM-V001",
            registrationNumber = "MH27AB1234",
            makeAndModel = "Tata Nexon",
            partName = "Wiper Blade LH",
            oemNumber = "5424824001",
            requiredQuantity = 1,
            receivedQuantity = 0,
            priority = "Normal",
            status = "PENDING"
        )

        val message = WhatsAppHelper.buildSupplierPendingPartsMessage("Amravati Auto Spares", listOf(vorPart, normalPart))
        assertTrue(message.contains("*VOR (URGENT)*"))
        assertTrue(message.contains("Front Radiator Core Support"))
        assertTrue(message.contains("Wiper Blade LH"))
    }
}
