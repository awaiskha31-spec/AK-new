package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.util.RtoAutofillResult
import com.example.util.RtoVehicleAutofillHelper
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

/**
 * RTO Registration Certificate & Vehicle Identifier Autofill abstraction for AK Motors Amravati.
 *
 * Uses [FirebaseAiRepository] backed by Gemini via Firebase AI Logic + App Check.
 * [PlaceholderAiRepository] remains available for isolated local unit tests.
 */
interface AiRepository {
    suspend fun extractVehicleFromRcImage(bitmap: Bitmap): RtoAutofillResult?

    suspend fun extractVehicleFromRtoText(rawText: String): RtoAutofillResult?

    suspend fun identifyVehicleByIdentifiers(
        registrationNumber: String,
        chassisNumber: String,
        engineNumber: String,
        dateOrYear: String
    ): RtoAutofillResult?
}

class FirebaseAiRepository(
    private val appContext: Context? = null
) : AiRepository {

    companion object {
        private const val TAG = "FirebaseAiRepository"
        private const val PRIMARY_MODEL_ID = "gemini-4-hydrogen"
        private const val FALLBACK_MODEL_ID = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable", "overloaded", "high demand", "resource exhausted",
            "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
        )

        fun decodeScaledBitmap(context: Context, uri: Uri, maxDim: Int = 1024): Bitmap? {
            return try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sampleSize = 1
                while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
                    sampleSize *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode RC bitmap", e)
                null
            }
        }
    }

    private fun ensureFirebaseReady() {
        val ctx = appContext ?: return
        if (!ensureFirebaseAppInitialized(ctx)) {
            throw IllegalStateException("Firebase is not configured for this app yet. Please check google-services.json.")
        }
    }

    private fun buildTextModel(modelName: String, level: ThinkingLevel): GenerativeModel {
        ensureFirebaseReady()
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )
    }

    private fun buildAutofillJsonModel(modelName: String, level: ThinkingLevel): GenerativeModel {
        ensureFirebaseReady()
        val schema = Schema.obj(
            properties = mapOf(
                "registrationNumber" to Schema.string(description = "Normalized uppercase Indian vehicle registration number without spaces"),
                "make" to Schema.string(description = "Car manufacturer brand name e.g. Tata, Maruti Suzuki, Hyundai, Mahindra, Honda, Toyota, Kia"),
                "model" to Schema.string(description = "Car model name e.g. Nexon, Swift, Creta, Scorpio-N"),
                "variant" to Schema.string(description = "Variant/trim if determinable, else empty string"),
                "manufacturingYear" to Schema.integer(description = "4-digit manufacturing year e.g. 2023, or 0 if unknown"),
                "registrationYear" to Schema.integer(description = "4-digit registration year e.g. 2023, or 0 if unknown"),
                "fuelType" to Schema.string(description = "One of: Petrol, Diesel, CNG, Petrol + CNG, Electric, Hybrid, LPG"),
                "transmission" to Schema.string(description = "One of: Manual, Automatic, AMT, CVT, DCT, iMT, EV Single-Speed"),
                "ownership" to Schema.string(description = "Ownership if known e.g. 1st Owner, else empty string"),
                "engineNumber" to Schema.string(description = "Uppercase engine number"),
                "chassisNumber" to Schema.string(description = "Uppercase chassis / VIN number"),
                "rtoOffice" to Schema.string(description = "Indian RTO office city & code e.g. Amravati RTO (MH-27)")
            ),
            optionalProperties = listOf(
                "variant", "manufacturingYear", "registrationYear",
                "transmission", "ownership", "engineNumber", "chassisNumber", "rtoOffice"
            )
        )
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )
    }

    private val model by lazy { buildTextModel(PRIMARY_MODEL_ID, ThinkingLevel.LOW) }
    private val fallbackModel by lazy { buildTextModel(FALLBACK_MODEL_ID, ThinkingLevel.MINIMAL) }
    private val autofillJsonModel by lazy { buildAutofillJsonModel(PRIMARY_MODEL_ID, ThinkingLevel.LOW) }
    private val autofillFallbackModel by lazy { buildAutofillJsonModel(FALLBACK_MODEL_ID, ThinkingLevel.MINIMAL) }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel = model,
        fallback: GenerativeModel = fallbackModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    override suspend fun extractVehicleFromRcImage(bitmap: Bitmap): RtoAutofillResult? {
        val prompt = """
            You are an Indian RTO Registration Certificate (RC / mParivahan / Vahan / DigiLocker / CarInfo) extractor.
            Read all vehicle identification fields from this RC photo or RTO webpage screenshot and return ONLY valid JSON with these exact keys (use "" or 0 if not visible):
            {
              "registrationNumber": "",
              "make": "",
              "model": "",
              "variant": "",
              "manufacturingYear": 0,
              "registrationYear": 0,
              "fuelType": "",
              "transmission": "",
              "ownership": "",
              "engineNumber": "",
              "chassisNumber": "",
              "ownerName": "",
              "rtoOffice": ""
            }
            Normalize fuelType to one of: Petrol, Diesel, CNG, Petrol + CNG, Electric, Hybrid, LPG.
            Normalize transmission if visible to one of: Manual, Automatic, AMT, CVT, DCT, iMT, EV Single-Speed.
            Normalize ownership if visible to: 1st Owner, 2nd Owner, 3rd Owner, 4th+ Owner, Commercial / Company.
        """.trimIndent()

        val raw = try {
            runWithFallback { activeModel ->
                activeModel.generateContent(
                    content {
                        image(bitmap)
                        text(prompt)
                    }
                ).text?.trim().orEmpty()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "RC vision extraction failed, falling back to OCR", e)
            return null
        }

        if (raw.isBlank()) return null
        val parsed = RtoVehicleAutofillHelper.parseAiJson(raw, sourceLabel = "RC Photo Auto-Fill")
        return parsed.takeIf { it.hasUsefulData() }
    }

    override suspend fun extractVehicleFromRtoText(rawText: String): RtoAutofillResult? {
        val deterministic = RtoVehicleAutofillHelper.parseRtoOrRcText(rawText, "Live RTO Page")
        if (deterministic.make.isNotBlank() && deterministic.model.isNotBlank() && deterministic.registrationNumber.isNotBlank()) {
            return deterministic
        }
        val prompt = """
            Extract Indian vehicle RC/RTO details from the webpage or text below and return ONLY valid JSON:
            {
              "registrationNumber": "",
              "make": "",
              "model": "",
              "variant": "",
              "manufacturingYear": 0,
              "registrationYear": 0,
              "fuelType": "",
              "transmission": "",
              "ownership": "",
              "engineNumber": "",
              "chassisNumber": "",
              "ownerName": "",
              "rtoOffice": ""
            }
            TEXT:
            ${rawText.take(4500)}
        """.trimIndent()

        val raw = try {
            runWithFallback { activeModel ->
                activeModel.generateContent(prompt).text?.trim().orEmpty()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "RTO text extraction failed, using deterministic parser", e)
            return deterministic.takeIf { it.hasUsefulData() }
        }

        val parsed = RtoVehicleAutofillHelper.parseAiJson(raw, rawFallbackText = rawText, sourceLabel = "RTO Auto-Fill")
        return parsed.takeIf { it.hasUsefulData() } ?: deterministic.takeIf { it.hasUsefulData() }
    }

    override suspend fun identifyVehicleByIdentifiers(
        registrationNumber: String,
        chassisNumber: String,
        engineNumber: String,
        dateOrYear: String
    ): RtoAutofillResult? {
        val localDecoded = RtoVehicleAutofillHelper.decodeVehicleIdentifiersLocally(
            regNo = registrationNumber,
            chassisNo = chassisNumber,
            engineNo = engineNumber,
            dateOrYear = dateOrYear
        )
        val hasInput = registrationNumber.isNotBlank() || chassisNumber.isNotBlank() || engineNumber.isNotBlank()
        if (!hasInput) return null

        val prompt = buildString {
            appendLine("You are an expert Indian RTO & Automotive VIN/Chassis/Engine Decoder for AK Motors Amravati.")
            appendLine("Using ONLY factual patterns from the provided Indian registration number, VIN/Chassis WMI & VDS codes, Engine serial prefix, and Mfg/Reg Date:")
            appendLine("- Registration Number: ${registrationNumber.trim().ifBlank { "Not provided" }}")
            appendLine("- Chassis / VIN Number: ${chassisNumber.trim().ifBlank { "Not provided" }}")
            appendLine("- Engine Number: ${engineNumber.trim().ifBlank { "Not provided" }}")
            appendLine("- Mfg / Reg Date or Year: ${dateOrYear.trim().ifBlank { "Not provided" }}")
            appendLine()
            appendLine("Rules:")
            appendLine("1. Decode WMI (first 3 VIN chars like MAT=Tata, MA3/MBH=Maruti Suzuki, MAL=Hyundai, MA1=Mahindra, MAK=Honda, MBJ=Toyota, MZ7=Kia, MEE=Renault, MEX=VW) and 10th-char/Tata/Mahindra year code accurately.")
            appendLine("2. Decode Indian OEM chassis VDS platform codes (e.g. MAT627=Tata Nexon, MAT632=Tata Punch, MA3EWDE=Wagon R, MA3FHE=Swift/Baleno, MALPC=Creta/i20) and engine codes (K12M/K15B/REVTRN/REVTRQ/KRYOTEC/G4FL/MHAWK/D4FA) when recognizable.")
            appendLine("3. Derive Indian RTO division & state from registration code (e.g. MH27 = Amravati RTO Maharashtra, MH12 = Pune RTO, MH31 = Nagpur RTO).")
            appendLine("4. Never hallucinate fake specific variants or models if chassis/engine doesn't indicate them; leave unknown strings empty and unknown years 0.")
        }

        val raw = try {
            runWithFallback(primary = autofillJsonModel, fallback = autofillFallbackModel) { activeModel ->
                val sb = StringBuilder()
                activeModel.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        sb.append(delta)
                    }
                }
                sb.toString().trim()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Identifier decode failed, returning local VIN/Engine decode", e)
            return localDecoded.takeIf { it.hasUsefulData() }
        }

        if (raw.isBlank()) return localDecoded.takeIf { it.hasUsefulData() }
        val aiParsed = RtoVehicleAutofillHelper.parseAiJson(raw, sourceLabel = "VIN / Chassis Decoder")
        return RtoAutofillResult(
            registrationNumber = aiParsed.registrationNumber.ifBlank { localDecoded.registrationNumber },
            make = aiParsed.make.ifBlank { localDecoded.make },
            model = aiParsed.model.ifBlank { localDecoded.model },
            variant = aiParsed.variant.ifBlank { localDecoded.variant },
            manufacturingYear = aiParsed.manufacturingYear ?: localDecoded.manufacturingYear,
            registrationYear = aiParsed.registrationYear ?: localDecoded.registrationYear,
            fuelType = aiParsed.fuelType.ifBlank { localDecoded.fuelType },
            transmission = aiParsed.transmission.ifBlank { localDecoded.transmission },
            ownership = aiParsed.ownership.ifBlank { localDecoded.ownership },
            engineNumber = aiParsed.engineNumber.ifBlank { localDecoded.engineNumber },
            chassisNumber = aiParsed.chassisNumber.ifBlank { localDecoded.chassisNumber },
            rtoOffice = aiParsed.rtoOffice.ifBlank { localDecoded.rtoOffice },
            sourceLabel = "RTO / VIN Auto-Fill"
        ).takeIf { it.hasUsefulData() }
    }
}

/**
 * Local fallback implementation retained for isolated unit tests when Firebase runtime is absent.
 */
class PlaceholderAiRepository : AiRepository {

    override suspend fun extractVehicleFromRcImage(bitmap: Bitmap): RtoAutofillResult? = null

    override suspend fun extractVehicleFromRtoText(rawText: String): RtoAutofillResult? =
        RtoVehicleAutofillHelper.parseRtoOrRcText(rawText, "RTO Text").takeIf { it.hasUsefulData() }

    override suspend fun identifyVehicleByIdentifiers(
        registrationNumber: String,
        chassisNumber: String,
        engineNumber: String,
        dateOrYear: String
    ): RtoAutofillResult? =
        RtoVehicleAutofillHelper.decodeVehicleIdentifiersLocally(
            regNo = registrationNumber,
            chassisNo = chassisNumber,
            engineNo = engineNumber,
            dateOrYear = dateOrYear
        ).takeIf { it.hasUsefulData() }
}
