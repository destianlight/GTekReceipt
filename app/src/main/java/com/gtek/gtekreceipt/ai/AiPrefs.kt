package com.gtek.gtekreceipt.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AI settings on the phone. API keys are encrypted with a key that lives in the Android Keystore
 * (it never leaves the phone and isn't in backups or exports).
 */
class AiPrefs(context: Context) : AiSettings {
    private val sp = context.getSharedPreferences("ai", Context.MODE_PRIVATE)

    override fun key(p: Provider): String? = sp.getString("key_${p.name}", null)?.let { decrypt(it) }

    fun setKey(p: Provider, key: String?) {
        val k = key?.trim().orEmpty()
        sp.edit().apply {
            if (k.isEmpty()) remove("key_${p.name}") else putString("key_${p.name}", encrypt(k))
            remove("picked_${p.name}")
        }.apply()
    }

    fun hasKey(p: Provider) = sp.contains("key_${p.name}")

    override fun userModel(p: Provider): String? = sp.getString("model_${p.name}", null)?.ifBlank { null }

    fun setUserModel(p: Provider, model: String?) {
        sp.edit().putString("model_${p.name}", model?.trim().orEmpty()).remove("picked_${p.name}").apply()
    }

    override fun pickedModel(p: Provider): String? = sp.getString("picked_${p.name}", null)

    override fun setPickedModel(p: Provider, model: String?) {
        sp.edit().apply { if (model == null) remove("picked_${p.name}") else putString("picked_${p.name}", model) }.apply()
    }

    /** The model the app will use (for showing in Settings). */
    fun effectiveModel(p: Provider): String? = userModel(p) ?: pickedModel(p) ?: p.defaultModel

    override fun countUse(p: Provider) {
        val k = usageKey(p)
        sp.edit().putInt(k, sp.getInt(k, 0) + 1).apply()
    }

    override fun logTexts(): Boolean = sp.getBoolean("log_texts", false)

    fun setLogTexts(on: Boolean) = sp.edit().putBoolean("log_texts", on).apply()

    /** Requests this month. */
    fun usage(p: Provider): Int = sp.getInt(usageKey(p), 0)

    private fun usageKey(p: Provider) = "use_${p.name}_" + LocalDate.now().toString().take(7)

    // ---------- encryption (AES-GCM, key in Android Keystore) ----------

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, secretKey())
        val data = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String? = try {
        val (iv, data) = stored.split(':', limit = 2)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        String(c.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val ALIAS = "gtek_ai_keys"
    }
}
