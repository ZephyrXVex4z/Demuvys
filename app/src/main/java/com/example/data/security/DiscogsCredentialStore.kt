package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.model.DiscogsCredentialStatus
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
 * Almacén cifrado para el token personal de Discogs del usuario usando AndroidKeyStore (AES-256-GCM)
 * respaldado por SharedPreferences privadas y excluidas de Auto Backup.
 *
 * Nunca registra ni expone el token en texto plano en UI, logs o copias de seguridad.
 */
class DiscogsCredentialStore(
    context: Context
) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cryptoBackend: CryptoBackend = createCryptoBackend()

    private val _status = MutableStateFlow(computeStatus())
    val status: StateFlow<DiscogsCredentialStatus> = _status.asStateFlow()

    fun saveToken(rawToken: String) {
        val clean = LastFmCredentialStore.sanitizeEnvValue(rawToken)
        val editor = prefs.edit()
        if (clean.isBlank()) {
            editor.remove(KEY_USER_DISCOGS_TOKEN)
        } else {
            editor.putString(KEY_USER_DISCOGS_TOKEN, cryptoBackend.encrypt(clean))
        }
        editor.apply()
        refreshStatus()
    }

    fun clearToken() {
        prefs.edit()
            .remove(KEY_USER_DISCOGS_TOKEN)
            .apply()
        refreshStatus()
    }

    fun getToken(): String = readDecrypted(KEY_USER_DISCOGS_TOKEN)

    fun hasToken(): Boolean = getToken().isNotBlank()

    fun refreshStatus() {
        _status.value = computeStatus()
    }

    private fun computeStatus(): DiscogsCredentialStatus {
        return DiscogsCredentialStatus(
            hasToken = readDecrypted(KEY_USER_DISCOGS_TOKEN).isNotBlank(),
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
        const val PREFS_NAME = "muzicbit_discogs_secure_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "muzicbit_discogs_aes_gcm_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFIX_GCM = "gcm1"

        private const val KEY_USER_DISCOGS_TOKEN = "enc_user_discogs_token"
        private const val KEY_FALLBACK_WRAP = "enc_discogs_fallback_wrap"
    }
}
