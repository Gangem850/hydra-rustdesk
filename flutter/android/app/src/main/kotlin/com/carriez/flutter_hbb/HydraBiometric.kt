package com.carriez.flutter_hbb

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class HydraBiometric(private val context: Context) {
    companion object {
        private const val PREFS = "hydra_android"
        private const val KEY_ALIAS = "hydra_session_aes"
        private const val PREF_IV = "session_iv"
        private const val PREF_BLOB = "session_blob"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    fun status(): Map<String, Any?> {
        val manager = BiometricManager.from(context)
        val authenticators = authenticators()
        val can = manager.canAuthenticate(authenticators)
        return mapOf(
            "available" to (can == BiometricManager.BIOMETRIC_SUCCESS),
            "enrolled" to enrolled(),
            "can_authenticate" to can,
        )
    }

    fun enrolled(): Boolean {
        return !prefs.getString(PREF_BLOB, null).isNullOrBlank() &&
            !prefs.getString(PREF_IV, null).isNullOrBlank()
    }

    fun enroll(activity: FragmentActivity, sessionToken: String): Map<String, Any?> {
        val token = sessionToken.trim()
        require(token.isNotEmpty()) { "session token is empty" }
        val unlocked = prompt(activity, "Enroll Hydra unlock", "Confirm fingerprint or device PIN to save this Hub session")
        if (!unlocked) {
            return mapOf("ok" to false, "error" to "biometric enrollment cancelled")
        }
        encryptAndStore(token)
        return mapOf("ok" to true, "enrolled" to true)
    }

    fun unlock(activity: FragmentActivity): Map<String, Any?> {
        if (!enrolled()) {
            return mapOf("ok" to false, "error" to "not enrolled")
        }
        val unlocked = prompt(activity, "Unlock Hydra", "Use fingerprint, face, or device PIN")
        if (!unlocked) {
            return mapOf("ok" to false, "error" to "biometric unlock cancelled")
        }
        return try {
            val token = decryptStored()
            mapOf("ok" to true, "token" to token)
        } catch (e: Exception) {
            clear()
            mapOf("ok" to false, "error" to (e.message ?: "unlock failed"))
        }
    }

    fun clear() {
        prefs.edit().remove(PREF_IV).remove(PREF_BLOB).apply()
    }

    private fun authenticators(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
    }

    private fun prompt(activity: FragmentActivity, title: String, subtitle: String): Boolean {
        val latch = CountDownLatch(1)
        var success = false
        activity.runOnUiThread {
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        success = true
                        latch.countDown()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        success = false
                        latch.countDown()
                    }
                }
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(authenticators())
                .build()
            prompt.authenticate(info)
        }
        return try {
            latch.await(120, TimeUnit.SECONDS) && success
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    private fun encryptAndStore(token: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(PREF_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(PREF_BLOB, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    private fun decryptStored(): String {
        val iv = Base64.decode(prefs.getString(PREF_IV, ""), Base64.NO_WRAP)
        val blob = Base64.decode(prefs.getString(PREF_BLOB, ""), Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(blob), Charsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
