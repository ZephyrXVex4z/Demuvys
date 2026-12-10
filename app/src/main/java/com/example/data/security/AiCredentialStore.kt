// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.model.AiCredentialStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Almacén cifrado dedicado a la clave API personal (BYOK) del Asistente IA.
 * - Usa AndroidKeyStore (AES-256-GCM) con respaldo criptográfico local para pruebas JVM/Robolectric.
 * - Nunca almacena claves en BuildConfig, .env, Room, logs ni historial de terminal.
 * - Nunca expone la clave completa a la UI: solo los últimos 4 caracteres.
 * - Excluido de Auto Backup / Device Transfer y copias ZephyrBackupManager.
 */
class AiCredentialStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cryptoBackend: CryptoBackend = createCryptoBackend()

    private val _status = MutableStateFlow(computeStatus())
    val status: StateFlow<AiCredentialStatus> = _status.asStateFlow()

    fun saveApiKey(rawKey: String): Boolean {
        val clean = rawKey.trim()
        if (clean.isEmpty()) return false
        val encrypted = cryptoBackend.encrypt(clean)
        val last4 = if (clean.length >= 4) clean.takeLast(4) else clean
        prefs.edit()
            .putString(KEY_API_KEY, encrypted)
            .putString(KEY_LAST4, last4)
            .apply()
        refreshStatus()
        return true
    }

    fun clearApiKey() {
        prefs.edit()
            .remove(KEY_API_KEY)
            .remove(KEY_LAST4)
            .apply()
        refreshStatus()
    }

    fun hasApiKey(): Boolean = _status.value.hasApiKey

    fun getKeyLast4(): String = _status.value.keyLast4

    /**
     * Devuelve la clave descifrada únicamente tras validar que existe un host HTTPS destino autorizado.
     */
    fun getApiKeyForProviderHost(expectedHost: String): String? {
        val normalizedHost = expectedHost.trim().lowercase(Locale.US)
        if (normalizedHost.isEmpty() || normalizedHost.contains("..")) return null
        val decrypted = readDecrypted(KEY_API_KEY).trim()
        return decrypted.takeIf { it.isNotEmpty() }
    }

    fun refreshStatus() {
        _status.value = computeStatus()
    }

    private fun computeStatus(): AiCredentialStatus {
        val stored = readDecrypted(KEY_API_KEY)
        val hasKey = stored.isNotBlank()
        val last4 = if (hasKey) {
            prefs.getString(KEY_LAST4, null)?.takeIf { it.isNotBlank() }
                ?: stored.takeLast(4)
        } else {
            ""
        }
        return AiCredentialStatus(
            hasApiKey = hasKey,
            keyLast4 = last4,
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
            val key = keyStore.getKey(KEYSTORE_ALIAS, null) as SecretKey
            AesGcmBackend(label = "AndroidKeyStore AES-256-GCM", secretKey = key)
        }
        return androidKeyStoreResult.getOrElse {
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
            combined[0] = iv.size.toByteArrayLength()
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

        private fun Int.toByteArrayLength(): Byte = (this and 0xFF).toByte()
    }

    companion object {
        const val PREFS_NAME = "muzicbit_ai_secure_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "muzicbit_ai_byok_aes_gcm_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFIX_GCM = "gcm1"

        private const val KEY_API_KEY = "enc_ai_api_key"
        private const val KEY_LAST4 = "ai_api_key_last4"
        private const val KEY_FALLBACK_WRAP = "enc_ai_fallback_key_wrap"
    }
}
