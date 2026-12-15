package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
import java.io.File
import java.util.Locale

data class RtoAutofillResult(
    val registrationNumber: String = "",
    val make: String = "",
    val model: String = "",
    val variant: String = "",
    val manufacturingYear: Int? = null,
    val registrationYear: Int? = null,
    val fuelType: String = "",
    val transmission: String = "",
    val ownership: String = "",
    val engineNumber: String = "",
    val chassisNumber: String = "",
    val ownerOrSellerName: String = "",
    val rtoOffice: String = "",
    val sourceLabel: String = ""
) {
    fun hasUsefulData(): Boolean =
        registrationNumber.isNotBlank() ||
            make.isNotBlank() ||
            model.isNotBlank() ||
            variant.isNotBlank() ||
            manufacturingYear != null ||
            registrationYear != null ||
            fuelType.isNotBlank() ||
            transmission.isNotBlank() ||
            engineNumber.isNotBlank() ||
            chassisNumber.isNotBlank()

    fun summaryLine(): String {
        val filled = buildList {
            if (registrationNumber.isNotBlank()) add("Reg")
            if (make.isNotBlank()) add("Make")
            if (model.isNotBlank()) add("Model")
            if (variant.isNotBlank()) add("Variant")
            if (manufacturingYear != null) add("Mfg Year")
            if (fuelType.isNotBlank()) add("Fuel")
            if (transmission.isNotBlank()) add("Transmission")
            if (engineNumber.isNotBlank()) add("Engine No")
            if (chassisNumber.isNotBlank()) add("Chassis")
        }
        return if (filled.isEmpty()) "No vehicle fields detected"
        else "Auto-filled ${filled.size} fields (${filled.joinToString(", ")})"
    }
}

data class RtoPortalOption(
    val label: String,
    val url: String,
    val hint: String
)

object RtoVehicleAutofillHelper {

    val officialPortals = listOf(
        RtoPortalOption(
            label = "CarInfo RC",
            url = "https://www.carinfo.app/rc-details",
            hint = "Fast Indian RC Lookup • Search Reg No, then tap Auto-Fill From This Page"
        ),
        RtoPortalOption(
            label = "VahanX Info",
            url = "https://vahanx.in/",
            hint = "Public vehicle RTO search • Search Reg No, then tap Auto-Fill From This Page"
        ),
        RtoPortalOption(
            label = "Parivahan Vahan",
            url = "https://vahan.parivahan.gov.in/nrservices/faces/user/citizen/citizenlogin.xhtml",
            hint = "Official Govt RTO Portal (India IP) • Search RC, then tap Auto-Fill From Page"
        ),
        RtoPortalOption(
            label = "Know Vehicle",
            url = "https://vahan.parivahan.gov.in/vahanservice/vahan/ui/statevalidation/homepage.xhtml",
            hint = "Official Parivahan Vahan Status & Services (India IP)"
        )
    )

    private val regNumberRegex = Regex("\\b([A-Z]{2})[-\\s]?(\\d{1,2})[-\\s]?([A-Z]{0,3})[-\\s]?(\\d{4})\\b")
    private val vinRegex = Regex("\\b([A-HJ-NPR-Z0-9]{17})\\b")
    private val yearRegex = Regex("\\b(19[89]\\d|20[0-3]\\d)\\b")

    private val wmiMakeMap = mapOf(
        "MAT" to "Tata",
        "MA3" to "Maruti Suzuki",
        "MBH" to "Maruti Suzuki",
        "MAL" to "Hyundai",
        "MA1" to "Mahindra",
        "MAK" to "Honda",
        "MBJ" to "Toyota",
        "MZ7" to "Kia",
        "MEX" to "Volkswagen",
        "WVW" to "Volkswagen",
        "TMB" to "Skoda",
        "MBK" to "Skoda",
        "MZL" to "MG",
        "MEE" to "Renault",
        "MDH" to "Nissan",
        "MAJ" to "Ford",
        "MCA" to "Jeep",
        "MDT" to "Citroen",
        "WBA" to "BMW",
        "WDD" to "Mercedes-Benz",
        "WAU" to "Audi"
    )

    private val vinYearCodeMap = mapOf(
        'A' to 2010, 'B' to 2011, 'C' to 2012, 'D' to 2013, 'E' to 2014,
        'F' to 2015, 'G' to 2016, 'H' to 2017, 'J' to 2018, 'K' to 2019,
        'L' to 2020, 'M' to 2021, 'N' to 2022, 'P' to 2023, 'R' to 2024,
        'S' to 2025, 'T' to 2026, 'V' to 2027, 'W' to 2028, 'X' to 2029,
        'Y' to 2030,
        '5' to 2005, '6' to 2006, '7' to 2007, '8' to 2008, '9' to 2009
    )

    private val knownModelsByMake = linkedMapOf(
        "Tata" to listOf("Nexon", "Punch", "Altroz", "Tiago", "Tigor", "Harrier", "Safari", "Curvv", "Hexa", "Zest", "Indica", "Indigo", "Sumo"),
        "Maruti Suzuki" to listOf("Grand Vitara", "Urban Cruiser", "Wagon R", "Alto K10", "Alto 800", "Swift", "Baleno", "Dzire", "Ertiga", "Brezza", "Vitara Brezza", "Fronx", "Celerio", "Ignis", "Ciaz", "XL6", "Eeco", "S-Cross", "Alto", "S-Presso"),
        "Hyundai" to listOf("Grand i10 Nios", "Grand i10", "Creta", "i20", "i10", "Venue", "Verna", "Exter", "Aura", "Alcazar", "Tucson", "Santro", "Xcent"),
        "Mahindra" to listOf("Scorpio-N", "Scorpio Classic", "Scorpio", "XUV 3XO", "XUV300", "XUV500", "XUV700", "Bolero Neo", "Bolero", "Thar Roxx", "Thar", "Marazzo", "KUV100", "TUV300"),
        "Honda" to listOf("City", "Amaze", "Elevate", "Jazz", "WR-V", "Civic", "Brio", "CR-V"),
        "Toyota" to listOf("Innova Crysta", "Innova Hycross", "Innova", "Fortuner", "Glanza", "Urban Cruiser Hyryder", "Hyryder", "Taisor", "Etios", "Corolla"),
        "Kia" to listOf("Seltos", "Sonet", "Carens", "Syros", "Carnival", "EV6"),
        "Volkswagen" to listOf("Taigun", "Virtus", "Polo", "Vento", "Tiguan", "Ameo"),
        "Skoda" to listOf("Kushaq", "Slavia", "Kylaq", "Rapid", "Octavia", "Superb", "Kodiaq"),
        "MG" to listOf("Hector", "Astor", "Gloster", "ZS EV", "Comet EV", "Windsor EV"),
        "Renault" to listOf("Kwid", "Triber", "Kiger", "Duster", "Lodgy"),
        "Nissan" to listOf("Magnite", "Kicks", "Terrano", "Sunny", "Micra"),
        "Ford" to listOf("EcoSport", "Endeavour", "Figo", "Aspire", "Freestyle"),
        "Jeep" to listOf("Compass", "Meridian", "Wrangler"),
        "Citroen" to listOf("C3 Aircross", "C5 Aircross", "Basalt", "C3"),
        "BMW" to listOf("3 Series", "5 Series", "X1", "X3", "X5"),
        "Mercedes-Benz" to listOf("C-Class", "E-Class", "GLA", "GLC", "GLE"),
        "Audi" to listOf("A4", "A6", "Q3", "Q5", "Q7")
    )

    suspend fun recognizeTextFromUri(context: Context, uri: Uri): String {
        val image = InputImage.fromFilePath(context, uri)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val result = recognizer.process(image).await()
            result.text
        } finally {
            recognizer.close()
        }
    }

    suspend fun extractBitmapAndTextFromRcUri(context: Context, uri: Uri): Pair<Bitmap?, String> {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val uriStr = uri.toString()
        val isPdf = mime.contains("pdf", ignoreCase = true) || uriStr.endsWith(".pdf", ignoreCase = true)

        val bitmap: Bitmap? = if (isPdf) {
            runCatching {
                val pfd: ParcelFileDescriptor? = when (uri.scheme) {
                    "content" -> context.contentResolver.openFileDescriptor(uri, "r")
                    "file" -> uri.path?.let { File(it) }?.takeIf { it.exists() }?.let {
                        ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY)
                    }
                    else -> null
                }
                pfd?.use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        if (renderer.pageCount > 0) {
                            renderer.openPage(0).use { page ->
                                val targetW = (page.width * 2).coerceIn(900, 1600)
                                val ratio = page.height.toFloat() / page.width.coerceAtLeast(1)
                                val targetH = (targetW * ratio).toInt().coerceIn(550, 2200)
                                Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888).also { bmp ->
                                    val c = Canvas(bmp)
                                    c.drawColor(Color.WHITE)
                                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                        } else null
                    }
                }
            }.getOrNull()
        } else {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sampleSize = 1
                val maxDim = 1280
                while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
                    sampleSize *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }.getOrNull()
        }

        val ocrText = runCatching {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val input = if (bitmap != null) {
                    InputImage.fromBitmap(bitmap, 0)
                } else {
                    InputImage.fromFilePath(context, uri)
                }
                recognizer.process(input).await().text
            } finally {
                recognizer.close()
            }
        }.getOrDefault("")

        return bitmap to ocrText
    }

    fun inferMakeAndFuelFromEngine(engineRaw: String): Pair<String, String> {
        val eng = engineRaw.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "")
        if (eng.length < 3) return "" to ""
        return when {
            eng.startsWith("K10") || eng.startsWith("K12") || eng.startsWith("K15") ||
                eng.startsWith("G12") || eng.startsWith("G13") || eng.startsWith("F8D") ||
                eng.startsWith("Z12") -> "Maruti Suzuki" to "Petrol"
            eng.startsWith("D13A") || eng.startsWith("E15A") -> "Maruti Suzuki" to "Diesel"
            eng.startsWith("REVTRN") || eng.startsWith("REVOTRON") -> "Tata" to "Petrol"
            eng.startsWith("REVTRQ") || eng.startsWith("REVOTORQ") ||
                eng.startsWith("KRYOTEC") || eng.startsWith("VARICOR") ||
                eng.startsWith("15CRA") || eng.startsWith("20KY") -> "Tata" to "Diesel"
            eng.startsWith("G3LA") || eng.startsWith("G4LA") || eng.startsWith("G4LC") ||
                eng.startsWith("G4FG") || eng.startsWith("G4FL") || eng.startsWith("G4NA") ||
                eng.startsWith("G4FD") -> "Hyundai" to "Petrol"
            eng.startsWith("D4FA") || eng.startsWith("D4FB") || eng.startsWith("D4FD") -> "Hyundai" to "Diesel"
            eng.startsWith("MHAWK") || eng.startsWith("M2DICR") -> "Mahindra" to "Diesel"
            eng.startsWith("MSTALLION") -> "Mahindra" to "Petrol"
            eng.startsWith("L12B") || eng.startsWith("L15") || eng.startsWith("R18") -> "Honda" to "Petrol"
            eng.startsWith("N15A") -> "Honda" to "Diesel"
            eng.startsWith("1GD") || eng.startsWith("2GD") || eng.startsWith("1KD") || eng.startsWith("2KD") -> "Toyota" to "Diesel"
            eng.startsWith("2NR") || eng.startsWith("1TR") -> "Toyota" to "Petrol"
            eng.startsWith("B4D") || eng.startsWith("H4K") || eng.startsWith("HRA0") || eng.startsWith("BR10") -> "Renault" to "Petrol"
            else -> "" to ""
        }
    }

    fun decodeVehicleIdentifiersLocally(
        regNo: String,
        chassisNo: String,
        engineNo: String,
        dateOrYear: String
    ): RtoAutofillResult {
        val cleanReg = regNo.trim().uppercase(Locale.US).replace(Regex("[\\s-]"), "")
        val normalizedReg = regNumberRegex.find(cleanReg)?.let { m ->
            "${m.groupValues[1]}${m.groupValues[2]}${m.groupValues[3]}${m.groupValues[4]}"
        } ?: cleanReg
        val cleanChassis = chassisNo.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "")
        val cleanEngine = engineNo.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9-]"), "")

        val (vinMake, vinYear) = decodeVinOrChassis(cleanChassis)
        val (engMake, engFuel) = inferMakeAndFuelFromEngine(cleanEngine)
        val parsedDateYear = yearRegex.find(dateOrYear)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val finalMake = vinMake.ifBlank { engMake }
        val finalMfgYear = parsedDateYear ?: vinYear
        val rtoHint = if (normalizedReg.length >= 4) {
            "${normalizedReg.take(2)}-${normalizedReg.substring(2, 4)}"
        } else ""

        return RtoAutofillResult(
            registrationNumber = normalizedReg,
            make = finalMake,
            manufacturingYear = finalMfgYear,
            registrationYear = finalMfgYear,
            fuelType = engFuel,
            engineNumber = cleanEngine,
            chassisNumber = cleanChassis,
            rtoOffice = rtoHint,
            sourceLabel = "Local VIN & Engine Decoder"
        )
    }

    fun decodeVinOrChassis(vinRaw: String): Pair<String, Int?> {
        val vin = vinRaw.trim().uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "")
        if (vin.length < 3) return "" to null
        val wmi = vin.take(3)
        val make = wmiMakeMap[wmi] ?: ""
        val year = if (vin.length >= 17) vinYearCodeMap[vin[9]] else null
        return make to year
    }

    fun normalizeMakeName(raw: String): String {
        val upper = raw.trim().uppercase(Locale.US)
        if (upper.isBlank()) return ""
        return when {
            upper.contains("TATA") -> "Tata"
            upper.contains("MARUTI") || upper.contains("SUZUKI") -> "Maruti Suzuki"
            upper.contains("HYUNDAI") -> "Hyundai"
            upper.contains("MAHINDRA") -> "Mahindra"
            upper.contains("HONDA") -> "Honda"
            upper.contains("TOYOTA") -> "Toyota"
            upper.contains("KIA") -> "Kia"
            upper.contains("VOLKSWAGEN") || upper.contains("VW ") -> "Volkswagen"
            upper.contains("SKODA") -> "Skoda"
            upper.contains("MG MOTOR") || upper == "MG" || upper.contains("MORRIS GARAGES") -> "MG"
            upper.contains("RENAULT") -> "Renault"
            upper.contains("NISSAN") -> "Nissan"
            upper.contains("FORD") -> "Ford"
            upper.contains("JEEP") || upper.contains("FCA") -> "Jeep"
            upper.contains("CITROEN") -> "Citroen"
            upper.contains("BMW") -> "BMW"
            upper.contains("MERCEDES") -> "Mercedes-Benz"
            upper.contains("AUDI") -> "Audi"
            else -> raw.trim()
                .replace(Regex("(?i)\\b(PVT|PRIVATE|LTD|LIMITED|INDIA|MOTORS|MOTOR|CARS|AUTO|CORP)\\b\\.?"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .lowercase(Locale.US)
                .split(" ")
                .filter { it.isNotBlank() }
                .joinToString(" ") { part ->
                    part.replaceFirstChar { it.titlecase(Locale.US) }
                }
        }
    }

    fun normalizeFuelType(raw: String): String {
        val upper = raw.trim().uppercase(Locale.US)
        if (upper.isBlank()) return ""
        return when {
            upper.contains("PETROL") && upper.contains("CNG") -> "Petrol + CNG"
            upper.contains("CNG") -> "CNG"
            upper.contains("LPG") -> "LPG"
            upper.contains("DIESEL") -> "Diesel"
            upper.contains("ELECTRIC") || upper == "EV" || upper == "BOV" -> "Electric"
            upper.contains("HYBRID") -> "Hybrid"
            upper.contains("PETROL") || upper.contains("GASOLINE") -> "Petrol"
            else -> ""
        }
    }

    fun normalizeTransmission(raw: String): String {
        val upper = raw.trim().uppercase(Locale.US)
        if (upper.isBlank()) return ""
        return when {
            Regex("\\bAMT\\b").containsMatchIn(upper) -> "AMT"
            Regex("\\bCVT\\b|\\bIVT\\b").containsMatchIn(upper) -> "CVT"
            Regex("\\bDCT\\b|\\bDSG\\b|\\bDCA\\b").containsMatchIn(upper) -> "DCT"
            Regex("\\bIMT\\b").containsMatchIn(upper) -> "iMT"
            upper.contains("AUTOMATIC") || Regex("\\bAT\\b|\\bTC\\b").containsMatchIn(upper) -> "Automatic"
            upper.contains("MANUAL") || Regex("\\bMT\\b").containsMatchIn(upper) -> "Manual"
            upper.contains("SINGLE") || upper.contains("EV") -> "EV Single-Speed"
            else -> ""
        }
    }

    fun normalizeOwnership(raw: String): String {
        val upper = raw.trim().uppercase(Locale.US)
        if (upper.isBlank()) return ""
        return when {
            upper.contains("1ST") || upper.contains("FIRST") || Regex("\\b1\\b").containsMatchIn(upper) -> "1st Owner"
            upper.contains("2ND") || upper.contains("SECOND") || Regex("\\b2\\b").containsMatchIn(upper) -> "2nd Owner"
            upper.contains("3RD") || upper.contains("THIRD") || Regex("\\b3\\b").containsMatchIn(upper) -> "3rd Owner"
            upper.contains("4") || upper.contains("FOURTH") -> "4th+ Owner"
            upper.contains("COMPANY") || upper.contains("COMMERCIAL") -> "Commercial / Company"
            else -> ""
        }
    }

    private fun extractKeyValues(rawText: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }

        val knownLabels = listOf(
            "Registration No", "Registration Number", "Regn No", "Reg No", "Vehicle No", "Vehicle Number",
            "Maker's Name", "Makers Name", "Maker Name", "Manufacturer", "Make", "Brand",
            "Maker Model", "Maker's Model", "Model Name", "Model", "Vehicle Model",
            "Variant", "Trim",
            "Manufacturing Year", "Mfg. Year", "Mfg Year", "Mfg. Date", "Mfg Date", "Month/Year of Mfg", "Year of Manufacture", "Manufacture Date",
            "Registration Date", "Regn Date", "Reg Date", "Registration Year", "Reg Year",
            "Fuel Type", "Fuel Used", "Fuel",
            "Transmission", "Gearbox",
            "Ownership", "Owner Serial No", "Owner Sr No", "Owner No",
            "Engine Number", "Engine No", "Eng No", "Engine/Motor No",
            "Chassis Number", "Chassis No", "VIN", "Frame No",
            "Owner Name", "Registered Owner", "Owner's Name",
            "Registering Authority", "RTO Office", "RTO"
        )

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val colonIdx = line.indexOf(':')
            if (colonIdx in 1..42) {
                val k = line.substring(0, colonIdx).trim().lowercase(Locale.US)
                val v = line.substring(colonIdx + 1).trim()
                if (v.isNotBlank()) {
                    map.putIfAbsent(k, v)
                    i++
                    continue
                } else if (i + 1 < lines.size) {
                    val nextLine = lines[i + 1]
                    if (!nextLine.endsWith(":")) {
                        map.putIfAbsent(k, nextLine)
                        i += 2
                        continue
                    }
                }
            }

            // Label on line i, value on line i+1 (common on Parivahan Vahan HTML tables!)
            val matchedLabel = knownLabels.firstOrNull { lbl ->
                line.equals(lbl, ignoreCase = true) ||
                    line.equals("$lbl :", ignoreCase = true) ||
                    line.equals("$lbl:", ignoreCase = true)
            }
            if (matchedLabel != null && i + 1 < lines.size) {
                val nextLine = lines[i + 1]
                val nextIsAlsoLabel = knownLabels.any { it.equals(nextLine.removeSuffix(":").trim(), ignoreCase = true) }
                if (!nextIsAlsoLabel) {
                    map.putIfAbsent(matchedLabel.lowercase(Locale.US), nextLine)
                    i += 2
                    continue
                }
            }
            i++
        }
        return map
    }

    private fun lookupAny(map: Map<String, String>, vararg keys: String): String {
        for (key in keys) {
            val exact = map[key]
            if (!exact.isNullOrBlank()) return exact
        }
        for (key in keys) {
            val found = map.entries.firstOrNull { (k, v) -> k.contains(key) && v.isNotBlank() }?.value
            if (!found.isNullOrBlank()) return found
        }
        return ""
    }

    private fun inferModelAndVariant(rawCombined: String, currentMake: String): Triple<String, String, String> {
        var resolvedMake = currentMake
        val cleaned = rawCombined
            .replace(Regex("(?i)\\b(BS6|BS-VI|BSIV|BS-IV|BS4|BS3|PH2|PHASE 2|AIRBAG|ABS|EBD|6 AIRBAGS)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isBlank()) return Triple(resolvedMake, "", "")

        if (resolvedMake.isBlank()) {
            resolvedMake = knownModelsByMake.keys.firstOrNull { brand ->
                cleaned.contains(brand, ignoreCase = true) ||
                    (brand == "Maruti Suzuki" && cleaned.contains("MARUTI", ignoreCase = true))
            } ?: ""
        }

        val candidates = if (resolvedMake.isNotBlank()) {
            knownModelsByMake[resolvedMake].orEmpty()
        } else {
            knownModelsByMake.values.flatten()
        }

        val matchedModel = candidates
            .sortedByDescending { it.length }
            .firstOrNull { cand ->
                Regex("(?i)\\b${Regex.escape(cand)}\\b").containsMatchIn(cleaned)
            }

        if (matchedModel != null) {
            if (resolvedMake.isBlank()) {
                resolvedMake = knownModelsByMake.entries.firstOrNull { (_, models) ->
                    matchedModel in models
                }?.key ?: ""
            }
            var remainder = cleaned
                .replace(Regex("(?i)\\b${Regex.escape(resolvedMake)}\\b"), " ")
                .replace(Regex("(?i)\\b${Regex.escape(matchedModel)}\\b"), " ")
                .replace(Regex("(?i)\\b(PETROL|DIESEL|CNG|ELECTRIC|HYBRID)\\b"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            remainder = remainder.removePrefix("-").removePrefix("/").trim()
            return Triple(resolvedMake, matchedModel, remainder.take(24))
        }

        val withoutBrand = if (resolvedMake.isNotBlank()) {
            cleaned.replace(Regex("(?i)\\b${Regex.escape(resolvedMake)}\\b"), "").trim()
        } else cleaned
        val tokens = withoutBrand.split(" ").filter { it.isNotBlank() }
        val fallbackModel = tokens.firstOrNull().orEmpty()
        val fallbackVariant = tokens.drop(1).joinToString(" ").take(24)
        return Triple(resolvedMake, fallbackModel, fallbackVariant)
    }

    fun parseRtoOrRcText(rawText: String, sourceLabel: String = "RTO / RC Text"): RtoAutofillResult {
        if (rawText.isBlank()) return RtoAutofillResult(sourceLabel = sourceLabel)
        val kv = extractKeyValues(rawText)

        // 1. Registration Number
        val regCandidate = lookupAny(kv, "registration no", "registration number", "regn no", "reg no", "vehicle no")
        val regNormalized = regNumberRegex.find(regCandidate.uppercase(Locale.US))?.let { m ->
            "${m.groupValues[1]}${m.groupValues[2]}${m.groupValues[3]}${m.groupValues[4]}"
        } ?: regNumberRegex.find(rawText.uppercase(Locale.US))?.let { m ->
            "${m.groupValues[1]}${m.groupValues[2]}${m.groupValues[3]}${m.groupValues[4]}"
        } ?: ""

        // 2. Chassis & Engine
        val rawChassis = lookupAny(kv, "chassis number", "chassis no", "vin", "frame no")
            .uppercase(Locale.US)
            .replace(Regex("[^A-Z0-9]"), "")
            .ifBlank {
                vinRegex.find(rawText.uppercase(Locale.US))?.groupValues?.getOrNull(1).orEmpty()
            }
        val rawEngine = lookupAny(kv, "engine number", "engine no", "eng no", "engine/motor no")
            .uppercase(Locale.US)
            .replace(Regex("[^A-Z0-9-]"), "")

        val (vinMake, vinYear) = decodeVinOrChassis(rawChassis)

        // 3. Make, Model, Variant
        val rawMake = lookupAny(kv, "maker's name", "makers name", "maker name", "manufacturer", "make", "brand")
        var make = normalizeMakeName(rawMake).ifBlank { vinMake }

        val rawModelField = lookupAny(kv, "maker model", "maker's model", "model name", "vehicle model", "model")
        val explicitVariant = lookupAny(kv, "variant", "trim")

        val (inferredMake, parsedModel, inferredVariant) = inferModelAndVariant(rawModelField, make)
        if (make.isBlank()) make = inferredMake
        val variant = explicitVariant.ifBlank { inferredVariant }

        // 4. Years
        val rawMfg = lookupAny(kv, "manufacturing year", "mfg. year", "mfg year", "mfg. date", "mfg date", "month/year of mfg", "year of manufacture", "manufacture date")
        val mfgYear = yearRegex.find(rawMfg)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: vinYear

        val rawRegDate = lookupAny(kv, "registration year", "reg year", "registration date", "regn date", "reg date")
        val regYear = yearRegex.find(rawRegDate)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: mfgYear

        // 5. Fuel & Transmission
        val rawFuel = lookupAny(kv, "fuel type", "fuel used", "fuel")
        val fuel = normalizeFuelType(rawFuel).ifBlank {
            normalizeFuelType(rawModelField).ifBlank { normalizeFuelType(rawText) }
        }

        val rawTransmission = lookupAny(kv, "transmission", "gearbox")
        val transmission = normalizeTransmission(rawTransmission).ifBlank {
            normalizeTransmission("$rawModelField $variant")
        }

        // 6. Ownership, Owner Name & RTO Office
        val rawOwnership = lookupAny(kv, "ownership", "owner serial no", "owner sr no", "owner no")
        val ownership = normalizeOwnership(rawOwnership)
        val ownerName = lookupAny(kv, "owner name", "registered owner", "owner's name")
        val rtoOffice = lookupAny(kv, "registering authority", "rto office", "rto")

        return RtoAutofillResult(
            registrationNumber = regNormalized,
            make = make,
            model = parsedModel,
            variant = variant,
            manufacturingYear = mfgYear,
            registrationYear = regYear,
            fuelType = fuel,
            transmission = transmission,
            ownership = ownership,
            engineNumber = rawEngine,
            chassisNumber = rawChassis,
            ownerOrSellerName = ownerName,
            rtoOffice = rtoOffice,
            sourceLabel = sourceLabel
        )
    }

    private fun extractJsonString(jsonBody: String, key: String): String {
        val pattern = Regex(""""${Regex.escape(key)}"\s*:\s*(?:"((?:[^"\\]|\\.)*)"|(-?\d+)|null)""")
        val match = pattern.find(jsonBody) ?: return ""
        val strVal = match.groupValues.getOrNull(1).orEmpty()
        if (strVal.isNotEmpty()) {
            return strVal
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .replace("\\n", " ")
                .trim()
        }
        return match.groupValues.getOrNull(2).orEmpty().trim()
    }

    private fun extractJsonInt(jsonBody: String, key: String): Int {
        val pattern = Regex(""""${Regex.escape(key)}"\s*:\s*(?:"(\d+)"|(\d+))""")
        val match = pattern.find(jsonBody) ?: return 0
        return (match.groupValues.getOrNull(1).orEmpty().ifEmpty { match.groupValues.getOrNull(2).orEmpty() })
            .toIntOrNull() ?: 0
    }

    fun parseAiJson(jsonText: String, rawFallbackText: String = "", sourceLabel: String = "Gemini RC AI"): RtoAutofillResult {
        val cleanedJson = jsonText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleanedJson.indexOf('{')
        val end = cleanedJson.lastIndexOf('}')
        val fallback = if (rawFallbackText.isNotBlank()) parseRtoOrRcText(rawFallbackText, sourceLabel) else RtoAutofillResult(sourceLabel = sourceLabel)
        if (start < 0 || end <= start) return fallback

        val body = cleanedJson.substring(start, end + 1)
        val reg = extractJsonString(body, "registrationNumber").uppercase(Locale.US).replace(Regex("[\\s-]"), "")
        val chassis = extractJsonString(body, "chassisNumber").uppercase(Locale.US).replace(Regex("[^A-Z0-9]"), "")
        val (vinMake, vinYear) = decodeVinOrChassis(chassis)

        val rawMake = extractJsonString(body, "make")
        val normalizedMake = normalizeMakeName(rawMake).ifBlank { fallback.make }.ifBlank { vinMake }
        val rawModel = extractJsonString(body, "model").trim()
        val rawVariant = extractJsonString(body, "variant").trim()
        val (_, splitModel, splitVariant) = inferModelAndVariant(rawModel, normalizedMake)

        val finalModel = if (rawVariant.isNotBlank()) {
            rawModel.ifBlank { fallback.model }
        } else {
            splitModel.ifBlank { rawModel }.ifBlank { fallback.model }
        }
        val finalVariant = rawVariant.ifBlank { splitVariant }.ifBlank { fallback.variant }

        val mfgYear = extractJsonInt(body, "manufacturingYear").takeIf { it in 1980..2035 }
            ?: fallback.manufacturingYear
            ?: vinYear
        val regYear = extractJsonInt(body, "registrationYear").takeIf { it in 1980..2035 }
            ?: fallback.registrationYear
            ?: mfgYear

        val fuel = normalizeFuelType(extractJsonString(body, "fuelType")).ifBlank { fallback.fuelType }
        val trans = normalizeTransmission(extractJsonString(body, "transmission")).ifBlank { fallback.transmission }
        val own = normalizeOwnership(extractJsonString(body, "ownership")).ifBlank { fallback.ownership }
        val engine = extractJsonString(body, "engineNumber").uppercase(Locale.US).replace(Regex("[^A-Z0-9-]"), "").ifBlank { fallback.engineNumber }
        val owner = extractJsonString(body, "ownerName").trim().ifBlank { fallback.ownerOrSellerName }
        val rto = extractJsonString(body, "rtoOffice").trim().ifBlank { fallback.rtoOffice }

        return RtoAutofillResult(
            registrationNumber = reg.ifBlank { fallback.registrationNumber },
            make = normalizedMake,
            model = finalModel,
            variant = finalVariant,
            manufacturingYear = mfgYear,
            registrationYear = regYear,
            fuelType = fuel,
            transmission = trans,
            ownership = own,
            engineNumber = engine,
            chassisNumber = chassis.ifBlank { fallback.chassisNumber },
            ownerOrSellerName = owner,
            rtoOffice = rto,
            sourceLabel = sourceLabel
        )
    }
}
