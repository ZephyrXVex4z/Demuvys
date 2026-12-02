package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.BuildConfig
import com.example.model.LastFmCredentialStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Almacén cifrado para credenciales y sesión de Last.fm usando AndroidKeyStore (AES-256-GCM)
 * respaldado por SharedPreferences privadas y excluidas de Auto Backup.
 *
 * Prioridad de credenciales:
 * 1. API Key / Shared Secret ingresados por el usuario en Ajustes -> Servicios -> Last.fm
 * 2. BuildConfig.LASTFM_API_KEY / BuildConfig.LASTFM_API_SECRET (inyectados desde .env vía Secrets Plugin)
 *
 * Nunca expone ni registra (Log) apiSecret o sessionKey en texto plano.
 */
class LastFmCredentialStore(
    context: Context,
    private val buildConfigApiKeyProvider: () -> String = { BuildConfig.LASTFM_API_KEY },
    private val buildConfigApiSecretProvider: () -> String = { BuildConfig.LASTFM_API_SECRET }
) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cryptoBackend: CryptoBackend = createCryptoBackend()

    private val _status = MutableStateFlow(computeStatus())
    val status: StateFlow<LastFmCredentialStatus> = _status.asStateFlow()

    data class EffectiveCredentials(
        val apiKey: String,
        val apiSecret: String,
        val fromUser: Boolean
    )

    fun getEffectiveCredentials(): EffectiveCredentials? {
        val userKey = readDecrypted(KEY_USER_API_KEY)
        val userSecret = readDecrypted(KEY_USER_API_SECRET)
        val buildKey = sanitizeEnvValue(runCatching { buildConfigApiKeyProvider() }.getOrDefault(""))
        val buildSecret = sanitizeEnvValue(runCatching { buildConfigApiSecretProvider() }.getOrDefault(""))

        val resolvedKey = userKey.ifBlank { buildKey }
        val resolvedSecret = userSecret.ifBlank { buildSecret }
        if (resolvedKey.isBlank() || resolvedSecret.isBlank()) return null

        return EffectiveCredentials(
            apiKey = resolvedKey,
            apiSecret = resolvedSecret,
            fromUser = userKey.isNotBlank() || userSecret.isNotBlank()
        )
    }

    fun getEffectiveApiKey(): String {
        val userKey = readDecrypted(KEY_USER_API_KEY)
        if (userKey.isNotBlank()) return userKey
        return sanitizeEnvValue(runCatching { buildConfigApiKeyProvider() }.getOrDefault(""))
    }

    fun saveUserCredentials(apiKey: String, apiSecret: String) {
        val cleanKey = sanitizeEnvValue(apiKey)
        val cleanSecret = sanitizeEnvValue(apiSecret)
        val editor = prefs.edit()
        if (cleanKey.isBlank()) {
            editor.remove(KEY_USER_API_KEY)
        } else {
            editor.putString(KEY_USER_API_KEY, cryptoBackend.encrypt(cleanKey))
        }
        if (cleanSecret.isBlank()) {
            editor.remove(KEY_USER_API_SECRET)
        } else {
            editor.putString(KEY_USER_API_SECRET, cryptoBackend.encrypt(cleanSecret))
        }
        editor.apply()
        refreshStatus()
    }

    fun clearUserCredentials() {
        prefs.edit()
            .remove(KEY_USER_API_KEY)
            .remove(KEY_USER_API_SECRET)
            .apply()
        refreshStatus()
    }

    /** Solo devuelve la API key pública del usuario (nunca el Shared Secret) para mostrarla o editarla. */
    fun getUserApiKeyForDisplay(): String = readDecrypted(KEY_USER_API_KEY)

    fun getPendingAuthToken(): String = readDecrypted(KEY_PENDING_TOKEN)

    fun savePendingAuthToken(token: String) {
        val clean = token.trim()
        val editor = prefs.edit()
        if (clean.isBlank()) {
            editor.remove(KEY_PENDING_TOKEN)
        } else {
            editor.putString(KEY_PENDING_TOKEN, cryptoBackend.encrypt(clean))
        }
        editor.apply()
        refreshStatus()
    }

    fun saveSession(username: String, sessionKey: String) {
        val cleanUser = username.trim()
        val cleanSession = sessionKey.trim()
        if (cleanSession.isBlank()) return
        prefs.edit()
            .putString(KEY_SESSION_KEY, cryptoBackend.encrypt(cleanSession))
            .putString(KEY_USERNAME, cryptoBackend.encrypt(cleanUser))
            .remove(KEY_PENDING_TOKEN)
            .apply()
        refreshStatus()
    }

    fun getSessionKey(): String = readDecrypted(KEY_SESSION_KEY)

    fun getConnectedUsername(): String = readDecrypted(KEY_USERNAME)

    fun clearSession() {
        prefs.edit()
            .remove(KEY_SESSION_KEY)
            .remove(KEY_USERNAME)
            .remove(KEY_PENDING_TOKEN)
            .apply()
        refreshStatus()
    }

    fun refreshStatus() {
        _status.value = computeStatus()
    }

    private fun computeStatus(): LastFmCredentialStatus {
        val userKey = readDecrypted(KEY_USER_API_KEY)
        val userSecret = readDecrypted(KEY_USER_API_SECRET)
        val buildKey = sanitizeEnvValue(runCatching { buildConfigApiKeyProvider() }.getOrDefault(""))
        val buildSecret = sanitizeEnvValue(runCatching { buildConfigApiSecretProvider() }.getOrDefault(""))
        val sessionKey = readDecrypted(KEY_SESSION_KEY)
        val username = readDecrypted(KEY_USERNAME)
        val pendingToken = readDecrypted(KEY_PENDING_TOKEN)

        val effectiveKey = userKey.ifBlank { buildKey }
        val effectiveSecret = userSecret.ifBlank { buildSecret }
        return LastFmCredentialStatus(
            hasUserApiKey = userKey.isNotBlank(),
            hasUserApiSecret = userSecret.isNotBlank(),
            hasBuildConfigApiKey = buildKey.isNotBlank(),
            hasBuildConfigApiSecret = buildSecret.isNotBlank(),
            hasEffectiveCredentials = effectiveKey.isNotBlank() && effectiveSecret.isNotBlank(),
            isConnected = sessionKey.isNotBlank(),
            connectedUsername = username,
            hasPendingToken = pendingToken.isNotBlank(),
            usingUserOverride = userKey.isNotBlank() || userSecret.isNotBlank(),
            encryptionMethod = cryptoBackend.label
        )
    }

    private fun readDecrypted(prefKey: String): String {
        val raw = prefs.getString(prefKey, null) ?: return ""
        return runCatching { cryptoBackend.decrypt(raw) }.getOrDefault("")
    }

    private interface CryptoBackend {
        val label: String
        fun encrypt(plainText: String): String
        fun decrypt(payload: String): String
    }

    private fun createCryptoBackend(): CryptoBackend {
        val androidKeyStoreResult = runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (!keyStore.containsAlias(KEYSTORE_ALIAS)) {
                val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                val spec = KeyGenParameterSpec.Builder(
                    KEYSTORE_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGen.init(spec)
                keyGen.generateKey()
            }
            val key = (keyStore.getKey(KEYSTORE_ALIAS, null) as SecretKey)
            AesGcmBackend(label = "AndroidKeyStore AES-256-GCM", secretKey = key)
        }
        return androidKeyStoreResult.getOrElse {
            // Respaldo criptográfico en entornos JVM de prueba sin AndroidKeyStore real (Robolectric).
            val fallbackBytes = ByteArray(32).apply {
                val existing = prefs.getString(KEY_FALLBACK_WRAP, null)
                if (existing != null) {
                    val decoded = Base64.decode(existing, Base64.NO_WRAP)
                    System.arraycopy(decoded, 0, this, 0, minOf(decoded.size, 32))
                } else {
                    SecureRandom().nextBytes(this)
                    prefs.edit().putString(KEY_FALLBACK_WRAP, Base64.encodeToString(this, Base64.NO_WRAP)).apply()
                }
            }
            AesGcmBackend(
                label = "Local AES-256-GCM (Test Fallback)",
                secretKey = SecretKeySpec(fallbackBytes, "AES")
            )
        }
    }

    private class AesGcmBackend(
        override val label: String,
        private val secretKey: SecretKey
    ) : CryptoBackend {
        override fun encrypt(plainText: String): String {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + encrypted.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
            return "$PREFIX_GCM:${Base64.encodeToString(combined, Base64.NO_WRAP)}"
        }

        override fun decrypt(payload: String): String {
            if (!payload.startsWith("$PREFIX_GCM:")) return ""
            val bytes = Base64.decode(payload.removePrefix("$PREFIX_GCM:"), Base64.NO_WRAP)
            if (bytes.isEmpty()) return ""
            val ivLen = bytes[0].toInt() and 0xFF
            if (ivLen <= 0 || bytes.size <= 1 + ivLen) return ""
            val iv = bytes.copyOfRange(1, 1 + ivLen)
            val cipherText = bytes.copyOfRange(1 + ivLen, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            return String(cipher.doFinal(cipherText), Charsets.UTF_8)
        }
    }

    companion object {
        const val PREFS_NAME = "muzicbit_lastfm_secure_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "muzicbit_lastfm_aes_gcm_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFIX_GCM = "gcm1"

        private const val KEY_USER_API_KEY = "enc_user_api_key"
        private const val KEY_USER_API_SECRET = "enc_user_api_secret"
        private const val KEY_SESSION_KEY = "enc_session_key"
        private const val KEY_USERNAME = "enc_username"
        private const val KEY_PENDING_TOKEN = "enc_pending_token"
        private const val KEY_FALLBACK_WRAP = "enc_fallback_key_wrap"

        fun sanitizeEnvValue(raw: String?): String {
            if (raw == null) return ""
            var value = raw.trim()
            if (value.length >= 2 &&
                ((value.startsWith("\"") && value.endsWith("\"")) ||
                    (value.startsWith("'") && value.endsWith("'")))
            ) {
                value = value.substring(1, value.length - 1).trim()
            }
            if (value == "\"\"" || value == "''") return ""
            return value
        }
    }
}
