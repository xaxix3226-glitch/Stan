package com.example.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

enum class PinUnlockTimeout(
    val key: String,
    val label: String,
    val durationMs: Long
) {
    SECONDS_30("30s", "30 seconds", 30_000L),
    MINUTE_1("1m", "1 minute", 60_000L),
    MINUTES_5("5m", "5 minutes", 5 * 60_000L),
    ALWAYS_ASK("always", "Always ask", 0L);

    companion object {
        fun fromKey(key: String?): PinUnlockTimeout {
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: MINUTE_1
        }
    }
}

data class PinLockState(
    val isPinEnabled: Boolean = false,
    val isUnlocked: Boolean = false,
    val unlockedUntilMs: Long = 0L,
    val useBiometrics: Boolean = false,
    val unlockTimeout: PinUnlockTimeout = PinUnlockTimeout.MINUTE_1,
    val failedAttempts: Int = 0,
    val lockoutUntilMs: Long = 0L,
    val lockoutEscalationCount: Int = 0
) {
    val requiresUnlock: Boolean
        get() = isPinEnabled && !isUnlocked

    fun isLockedOutAt(nowMs: Long): Boolean = lockoutUntilMs > nowMs

    fun remainingLockoutMs(nowMs: Long): Long = (lockoutUntilMs - nowMs).coerceAtLeast(0L)
}

sealed class PinVerifyResult {
    data object Success : PinVerifyResult()
    data object InvalidFormat : PinVerifyResult()
    data class WrongPin(val attemptsRemaining: Int) : PinVerifyResult()
    data class LockedOut(val remainingMs: Long, val lockoutDurationMs: Long) : PinVerifyResult()
}

/**
 * Manages optional 4-6 digit PIN protection for screenshot previews and the viewer.
 *
 * Security guarantees:
 * - Never stores the PIN in plaintext.
 * - Derives a salted PBKDF2 hash (120,000 iterations, random 16-byte salt).
 * - Wraps the stored salt+hash with an Android Keystore AES-256-GCM key when available.
 * - Stored in a dedicated SharedPreferences file (`stan_pin_lock.xml`) excluded from backups.
 * - Never logs the PIN or hash.
 * - Enforces 5 wrong attempts -> 30s lockout, doubling on each subsequent lockout.
 */
object PinLockManager {

    const val PREFS_NAME = "stan_pin_lock"
    const val MAX_FAILED_ATTEMPTS = 5
    const val BASE_LOCKOUT_MS = 30_000L
    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 6

    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEYSTORE_ALIAS = "stan_pin_master_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val PBKDF2_KEY_BITS = 256
    private const val SALT_BYTES = 16

    private const val KEY_PIN_ENABLED = "pin_enabled"
    private const val KEY_PIN_PAYLOAD = "pin_payload"
    private const val KEY_USE_BIOMETRICS = "use_biometrics"
    private const val KEY_UNLOCK_TIMEOUT = "unlock_timeout"
    private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
    private const val KEY_LOCKOUT_UNTIL = "lockout_until"
    private const val KEY_LOCKOUT_ESCALATION = "lockout_escalation"

    private const val ENVELOPE_KEYSTORE_GCM = "ks-gcm-v1:"
    private const val ENVELOPE_HASH_ONLY = "pbkdf2-v1:"

    private val secureRandom = SecureRandom()
    internal var clockMs: () -> Long = { System.currentTimeMillis() }

    @Volatile
    private var initialized = false

    private val _stateFlow = MutableStateFlow(PinLockState())
    val stateFlow: StateFlow<PinLockState> = _stateFlow.asStateFlow()

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    @Synchronized
    fun ensureInitialized(context: Context) {
        if (initialized) return
        val p = prefs(context)
        val enabled = p.getBoolean(KEY_PIN_ENABLED, false) && !p.getString(KEY_PIN_PAYLOAD, null).isNullOrBlank()
        _stateFlow.value = PinLockState(
            isPinEnabled = enabled,
            isUnlocked = false,
            unlockedUntilMs = 0L,
            useBiometrics = p.getBoolean(KEY_USE_BIOMETRICS, false),
            unlockTimeout = PinUnlockTimeout.fromKey(p.getString(KEY_UNLOCK_TIMEOUT, PinUnlockTimeout.MINUTE_1.key)),
            failedAttempts = p.getInt(KEY_FAILED_ATTEMPTS, 0),
            lockoutUntilMs = p.getLong(KEY_LOCKOUT_UNTIL, 0L),
            lockoutEscalationCount = p.getInt(KEY_LOCKOUT_ESCALATION, 0)
        )
        initialized = true
    }

    fun isPinEnabled(context: Context): Boolean {
        ensureInitialized(context)
        return _stateFlow.value.isPinEnabled
    }

    fun isValidPinFormat(pin: String): Boolean {
        return pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it in '0'..'9' }
    }

    fun requiresUnlock(context: Context): Boolean {
        ensureInitialized(context)
        checkUnlockExpiry()
        return _stateFlow.value.requiresUnlock
    }

    /**
     * Checks whether an active unlock session has expired based on the configured timeout.
     * Returns true if currently unlocked (or PIN is disabled), false if locked.
     */
    fun checkUnlockExpiry(nowMs: Long = clockMs()): Boolean {
        val current = _stateFlow.value
        if (!current.isPinEnabled) return true
        if (!current.isUnlocked) return false
        if (current.unlockTimeout == PinUnlockTimeout.ALWAYS_ASK) {
            return true
        }
        if (nowMs >= current.unlockedUntilMs) {
            _stateFlow.value = current.copy(isUnlocked = false, unlockedUntilMs = 0L)
            return false
        }
        return true
    }

    /**
     * Marks a one-shot action completed when timeout is set to "Always ask", re-locking immediately.
     */
    fun consumeSingleActionIfAlwaysAsk() {
        val current = _stateFlow.value
        if (current.isPinEnabled && current.isUnlocked && current.unlockTimeout == PinUnlockTimeout.ALWAYS_ASK) {
            _stateFlow.value = current.copy(isUnlocked = false, unlockedUntilMs = 0L)
        }
    }

    fun setPin(context: Context, newPin: String): Boolean {
        if (!isValidPinFormat(newPin)) return false
        ensureInitialized(context)
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val hash = hashPin(newPin, salt)
        val payload = encodeSaltAndHash(salt, hash)
        val wrapped = encryptWithKeystoreIfAvailable(payload)

        prefs(context).edit()
            .putBoolean(KEY_PIN_ENABLED, true)
            .putString(KEY_PIN_PAYLOAD, wrapped)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .putInt(KEY_LOCKOUT_ESCALATION, 0)
            .apply()

        val now = clockMs()
        val timeout = _stateFlow.value.unlockTimeout
        val stayUnlocked = timeout != PinUnlockTimeout.ALWAYS_ASK
        _stateFlow.value = _stateFlow.value.copy(
            isPinEnabled = true,
            isUnlocked = stayUnlocked,
            unlockedUntilMs = if (stayUnlocked) now + timeout.durationMs else 0L,
            failedAttempts = 0,
            lockoutUntilMs = 0L,
            lockoutEscalationCount = 0
        )
        return true
    }

    fun verifyPin(context: Context, candidatePin: String, unlockOnSuccess: Boolean = true): PinVerifyResult {
        ensureInitialized(context)
        val now = clockMs()
        val current = _stateFlow.value
        if (!current.isPinEnabled) {
            return PinVerifyResult.Success
        }
        if (current.lockoutUntilMs > now) {
            val remaining = current.lockoutUntilMs - now
            val activeDuration = lockoutDurationForEscalation((current.lockoutEscalationCount - 1).coerceAtLeast(0))
            return PinVerifyResult.LockedOut(remainingMs = remaining, lockoutDurationMs = activeDuration)
        }
        if (!isValidPinFormat(candidatePin)) {
            return PinVerifyResult.InvalidFormat
        }

        val storedWrapped = prefs(context).getString(KEY_PIN_PAYLOAD, null) ?: return PinVerifyResult.WrongPin(0)
        val decoded = decryptIfKeystoreWrapped(storedWrapped)?.let { decodeSaltAndHash(it) }
            ?: return PinVerifyResult.WrongPin(0)

        val (salt, expectedHash) = decoded
        val actualHash = hashPin(candidatePin, salt)
        val matched = MessageDigest.isEqual(expectedHash, actualHash)

        if (matched) {
            prefs(context).edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL, 0L)
                .putInt(KEY_LOCKOUT_ESCALATION, 0)
                .apply()

            val timeout = current.unlockTimeout
            val nextUnlocked = if (unlockOnSuccess) true else current.isUnlocked
            val nextUntil = if (unlockOnSuccess && timeout != PinUnlockTimeout.ALWAYS_ASK) {
                now + timeout.durationMs
            } else if (unlockOnSuccess) {
                Long.MAX_VALUE
            } else {
                current.unlockedUntilMs
            }
            _stateFlow.value = current.copy(
                isUnlocked = nextUnlocked,
                unlockedUntilMs = nextUntil,
                failedAttempts = 0,
                lockoutUntilMs = 0L,
                lockoutEscalationCount = 0
            )
            return PinVerifyResult.Success
        }

        val newAttempts = current.failedAttempts + 1
        return if (newAttempts >= MAX_FAILED_ATTEMPTS) {
            val durationMs = lockoutDurationForEscalation(current.lockoutEscalationCount)
            val lockoutUntil = now + durationMs
            val nextEscalation = current.lockoutEscalationCount + 1
            prefs(context).edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL, lockoutUntil)
                .putInt(KEY_LOCKOUT_ESCALATION, nextEscalation)
                .apply()
            _stateFlow.value = current.copy(
                failedAttempts = 0,
                lockoutUntilMs = lockoutUntil,
                lockoutEscalationCount = nextEscalation
            )
            PinVerifyResult.LockedOut(remainingMs = durationMs, lockoutDurationMs = durationMs)
        } else {
            prefs(context).edit()
                .putInt(KEY_FAILED_ATTEMPTS, newAttempts)
                .apply()
            _stateFlow.value = current.copy(failedAttempts = newAttempts)
            PinVerifyResult.WrongPin(attemptsRemaining = MAX_FAILED_ATTEMPTS - newAttempts)
        }
    }

    fun markUnlockedByBiometric(context: Context) {
        ensureInitialized(context)
        val current = _stateFlow.value
        if (!current.isPinEnabled) return
        val now = clockMs()
        val timeout = current.unlockTimeout
        prefs(context).edit()
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .putInt(KEY_LOCKOUT_ESCALATION, 0)
            .apply()
        _stateFlow.value = current.copy(
            isUnlocked = true,
            unlockedUntilMs = if (timeout == PinUnlockTimeout.ALWAYS_ASK) Long.MAX_VALUE else now + timeout.durationMs,
            failedAttempts = 0,
            lockoutUntilMs = 0L,
            lockoutEscalationCount = 0
        )
    }

    fun disablePin(context: Context, currentPin: String): PinVerifyResult {
        val result = verifyPin(context, currentPin, unlockOnSuccess = false)
        if (result is PinVerifyResult.Success) {
            clearPinInternal(context)
        }
        return result
    }

    /**
     * Resets the PIN ONLY after device ownership was verified via BiometricPrompt DEVICE_CREDENTIAL.
     */
    fun resetPinAfterDeviceCredentialAuth(context: Context) {
        clearPinInternal(context)
    }

    private fun clearPinInternal(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_PIN_ENABLED, false)
            .remove(KEY_PIN_PAYLOAD)
            .putBoolean(KEY_USE_BIOMETRICS, false)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .putInt(KEY_LOCKOUT_ESCALATION, 0)
            .apply()
        _stateFlow.value = PinLockState(
            isPinEnabled = false,
            isUnlocked = false,
            unlockedUntilMs = 0L,
            useBiometrics = false,
            unlockTimeout = _stateFlow.value.unlockTimeout
        )
    }

    fun setUseBiometrics(context: Context, enabled: Boolean) {
        ensureInitialized(context)
        prefs(context).edit().putBoolean(KEY_USE_BIOMETRICS, enabled).apply()
        _stateFlow.value = _stateFlow.value.copy(useBiometrics = enabled)
    }

    fun setUnlockTimeout(context: Context, timeout: PinUnlockTimeout) {
        ensureInitialized(context)
        prefs(context).edit().putString(KEY_UNLOCK_TIMEOUT, timeout.key).apply()
        val current = _stateFlow.value
        val nextUntil = if (current.isUnlocked) {
            if (timeout == PinUnlockTimeout.ALWAYS_ASK) Long.MAX_VALUE else clockMs() + timeout.durationMs
        } else {
            0L
        }
        _stateFlow.value = current.copy(unlockTimeout = timeout, unlockedUntilMs = nextUntil)
    }

    fun lock(reason: String = "manual") {
        val current = _stateFlow.value
        if (current.isUnlocked || current.unlockedUntilMs != 0L) {
            _stateFlow.value = current.copy(isUnlocked = false, unlockedUntilMs = 0L)
        }
    }

    fun onAppBackgrounded() = lock("background")

    fun onScreenOff() = lock("screen_off")

    fun lockoutDurationForEscalation(escalationCount: Int): Long {
        val safeExp = escalationCount.coerceIn(0, 10)
        return BASE_LOCKOUT_MS * (1L shl safeExp)
    }

    internal fun resetForTests(context: Context) {
        prefs(context).edit().clear().apply()
        initialized = false
        clockMs = { System.currentTimeMillis() }
        _stateFlow.value = PinLockState()
    }

    private fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        return try {
            val factory = try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            } catch (_: Exception) {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            }
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    private fun encodeSaltAndHash(salt: ByteArray, hash: ByteArray): String {
        val s = Base64.encodeToString(salt, Base64.NO_WRAP)
        val h = Base64.encodeToString(hash, Base64.NO_WRAP)
        return "$s:$h"
    }

    private fun decodeSaltAndHash(encoded: String): Pair<ByteArray, ByteArray>? {
        val parts = encoded.split(":")
        if (parts.size != 2) return null
        return try {
            val salt = Base64.decode(parts[0], Base64.NO_WRAP)
            val hash = Base64.decode(parts[1], Base64.NO_WRAP)
            salt to hash
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreateKeystoreKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        } catch (_: Throwable) {
            null
        }
    }

    private fun encryptWithKeystoreIfAvailable(payload: String): String {
        val key = getOrCreateKeystoreKey()
        if (key != null) {
            try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val iv = cipher.iv
                val encrypted = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
                val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
                val ctB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
                return "$ENVELOPE_KEYSTORE_GCM$ivB64:$ctB64"
            } catch (_: Throwable) {
            }
        }
        return "$ENVELOPE_HASH_ONLY$payload"
    }

    private fun decryptIfKeystoreWrapped(stored: String): String? {
        return when {
            stored.startsWith(ENVELOPE_KEYSTORE_GCM) -> {
                val body = stored.removePrefix(ENVELOPE_KEYSTORE_GCM)
                val parts = body.split(":")
                if (parts.size != 2) return null
                val key = getOrCreateKeystoreKey() ?: return null
                try {
                    val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                    val ct = Base64.decode(parts[1], Base64.NO_WRAP)
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    String(cipher.doFinal(ct), Charsets.UTF_8)
                } catch (_: Throwable) {
                    null
                }
            }
            stored.startsWith(ENVELOPE_HASH_ONLY) -> stored.removePrefix(ENVELOPE_HASH_ONLY)
            else -> null
        }
    }
}
