package io.stillkey

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties.*
import app.keemobile.kotpass.database.Credentials
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/** Wrap the 32-byte KDBX password component, never the typed master password. */
class Fingerprint(private val activity: Activity, private val dir: File) {
    private val alias = "stillkey-" + dir.name
    private val file = File(dir, "biometric.bin")
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    val paired get() = file.isFile
    private val signal = CancellationSignal()
    fun cancel() = signal.cancel()
    fun revoke() {
        store.deleteEntry(alias)
        ensure(!paired || file.delete(), "Unable to remove the pairing file.")
    }

    fun prompt(enroll: Vault?, failed: (String) -> Unit, done: (Credentials?) -> Unit) {
        try {
            ensure(activity.getSystemService(BiometricManager::class.java).canAuthenticate(BIOMETRIC_STRONG)
                == BiometricManager.BIOMETRIC_SUCCESS, "Set up a strong biometric in Android settings first.")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val blob = if (enroll == null) file.readBytes() else null
            if (blob != null) {
                require(blob.size == 60)
                cipher.init(Cipher.DECRYPT_MODE, store.getKey(alias, null), GCMParameterSpec(128, blob, 0, 12))
            } else {
                val spec = KeyGenParameterSpec.Builder(alias, PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
                    .setBlockModes(BLOCK_MODE_GCM).setEncryptionPaddings(ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)
                    .setInvalidatedByBiometricEnrollment(true).build()
                val generator = KeyGenerator.getInstance(KEY_ALGORITHM_AES, "AndroidKeyStore")
                generator.init(spec)
                cipher.init(Cipher.ENCRYPT_MODE, generator.generateKey())
            }
            val prompt = BiometricPrompt.Builder(activity)
                .setTitle(if (paired) "Unlock Stillkey" else "Enable fingerprint unlock")
                .setAllowedAuthenticators(BIOMETRIC_STRONG)
                .setNegativeButton("Cancel", activity.mainExecutor) { _, _ -> failed("") }.build()
            prompt.authenticate(BiometricPrompt.CryptoObject(cipher), signal, activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationError(code: Int, message: CharSequence) {
                        if (!signal.isCanceled) failed(message.toString())
                    }
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (signal.isCanceled) return
                        try {
                            val authorized = result.cryptoObject!!.cipher!!
                            authorized.updateAAD(alias.toByteArray())
                            if (blob == null) {
                                val creds = enroll!!.db.credentials
                                val key = (creds.passphrase ?: creds.key!!).getBinary()
                                try { atomic(file, authorized.iv + authorized.doFinal(key)) }
                                finally { key.fill(0) }
                                done(null)
                            } else {
                                val key = authorized.doFinal(blob, 12, blob.size - 12)
                                // Kotpass masks and retains its input array in place.
                                try { done(Credentials.from(keyData = key.copyOf())) } finally { key.fill(0) }
                            }
                        } catch (_: Exception) { failed("Use your master password and pair again.") }
                    }
                })
        } catch (e: Problem) { failed(e.message!!) }
        catch (_: Exception) { failed("Fingerprint unavailable. Use your master password and pair again.") }
    }
}
