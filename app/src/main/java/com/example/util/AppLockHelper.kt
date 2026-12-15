package com.example.util

import android.content.Context
import android.content.SharedPreferences
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.MessageDigest
import java.security.SecureRandom
import android.util.Base64

object AppLockHelper {

    private const val KEY_LOCK_ENABLED = "app_lock_enabled"
    private const val KEY_PIN_HASH = "app_lock_pin_hash"
    private const val KEY_PIN_SALT = "app_lock_pin_salt"
    private const val KEY_BIOMETRIC_ENABLED = "app_lock_biometric_enabled"
    private const val KEY_LOCK_TIMEOUT_MS = "app_lock_timeout_ms"

    fun isLockEnabled(prefs: SharedPreferences): Boolean {
        return prefs.getBoolean(KEY_LOCK_ENABLED, false) && hasPinConfigured(prefs)
    }

    fun hasPinConfigured(prefs: SharedPreferences): Boolean {
        val hash = prefs.getString(KEY_PIN_HASH, "").orEmpty()
        val salt = prefs.getString(KEY_PIN_SALT, "").orEmpty()
        return hash.isNotBlank() && salt.isNotBlank()
    }

    fun isBiometricEnabled(prefs: SharedPreferences): Boolean {
        return prefs.getBoolean(KEY_BIOMETRIC_ENABLED, true)
    }

    fun getLockTimeoutMs(prefs: SharedPreferences): Long {
        return prefs.getLong(KEY_LOCK_TIMEOUT_MS, 0L)
    }

    fun setLockTimeoutMs(prefs: SharedPreferences, timeoutMs: Long) {
        prefs.edit().putLong(KEY_LOCK_TIMEOUT_MS, timeoutMs.coerceAtLeast(0L)).apply()
    }

    fun setBiometricEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun savePin(prefs: SharedPreferences, pin: String, enableLock: Boolean = true) {
        require(pin.length == 4 && pin.all { it.isDigit() }) { "PIN must be 4 digits" }
        val salt = generateSalt()
        val hash = hashPin(pin, salt)
        prefs.edit()
            .putString(KEY_PIN_SALT, salt)
            .putString(KEY_PIN_HASH, hash)
            .putBoolean(KEY_LOCK_ENABLED, enableLock)
            .apply()
    }

    fun setLockEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOCK_ENABLED, enabled).apply()
    }

    fun clearPinAndDisable(prefs: SharedPreferences) {
        prefs.edit()
            .putBoolean(KEY_LOCK_ENABLED, false)
            .remove(KEY_PIN_HASH)
            .remove(KEY_PIN_SALT)
            .apply()
    }

    fun verifyPin(prefs: SharedPreferences, inputPin: String): Boolean {
        val storedHash = prefs.getString(KEY_PIN_HASH, "").orEmpty()
        val salt = prefs.getString(KEY_PIN_SALT, "").orEmpty()
        if (storedHash.isBlank() || salt.isBlank() || inputPin.length != 4) return false
        return MessageDigest.isEqual(
            storedHash.toByteArray(Charsets.UTF_8),
            hashPin(inputPin, salt).toByteArray(Charsets.UTF_8)
        )
    }

    internal fun generateSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    internal fun hashPin(pin: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val combined = "$salt:akm_pin:$pin".toByteArray(Charsets.UTF_8)
        val hashed = digest.digest(combined)
        return hashed.joinToString("") { "%02x".format(it) }
    }

    fun isBiometricHardwareAvailable(context: Context): Boolean {
        return try {
            val manager = BiometricManager.from(context)
            val result = manager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            result == BiometricManager.BIOMETRIC_SUCCESS
        } catch (_: Exception) {
            false
        }
    }

    fun showBiometricPrompt(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val executor = ContextCompat.getMainExecutor(activity)
            val prompt = BiometricPrompt(
                activity,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        super.onAuthenticationSucceeded(result)
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        super.onAuthenticationError(errorCode, errString)
                        if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                            errorCode != BiometricPrompt.ERROR_USER_CANCELED
                        ) {
                            onError(errString.toString())
                        }
                    }

                    override fun onAuthenticationFailed() {
                        super.onAuthenticationFailed()
                        onError("Fingerprint / face not recognized. Try again or use Workshop PIN.")
                    }
                }
            )
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock AK Motors ERP")
                .setSubtitle("Verify Fingerprint or Face ID to access workshop records")
                .setNegativeButtonText("Use 4-Digit PIN")
                .setConfirmationRequired(false)
                .build()
            prompt.authenticate(promptInfo)
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Biometric unlock unavailable")
        }
    }
}
