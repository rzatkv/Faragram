package com.faragram.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Faragram end-to-end encryption for direct chats.
 *
 * Scheme: ECDH on NIST P-256 (available on every supported Android version,
 * unlike X25519 key agreement which needs newer platform providers),
 * HKDF-SHA256 to derive a 256-bit key, AES-256-GCM per message with a fresh
 * random 96-bit nonce. The chat id is bound as GCM additional data so a
 * ciphertext cannot be replayed into another chat.
 *
 * The private key never leaves the device. It is stored wrapped by an
 * AES-GCM master key held in Android Keystore. Only the public key is
 * published to the server, which stores and relays ciphertext only.
 *
 * Honest limits: this is a static-static ECDH design, so it has no forward
 * secrecy and no post-compromise security, and group chats are not covered
 * yet (they need sender keys). See HANDOFF.md and the faragram_e2ee_security
 * skill for the upgrade path to a double-ratchet protocol.
 */
object E2ee {
    const val ALG = "ECDH-P256-HKDF-SHA256-AES256GCM"
    private const val MASTER_ALIAS = "faragram_master"
    private const val PREFS = "faragram_e2ee"

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unb64(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(MASTER_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = javax.crypto.KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                MASTER_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun wrap(plain: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        return b64(cipher.iv) + "." + b64(cipher.doFinal(plain))
    }

    private fun unwrap(stored: String): ByteArray {
        val (iv, ct) = stored.split(".", limit = 2)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, unb64(iv)))
        return cipher.doFinal(unb64(ct))
    }

    /** Creates the device key pair on first use. Returns the public key, base64 X.509. */
    fun publicKey(ctx: Context): String {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString("public_key", null)?.let { return it }
        val gen = KeyPairGenerator.getInstance("EC")
        gen.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val pair = gen.generateKeyPair()
        val pub = b64(pair.public.encoded)
        prefs.edit()
            .putString("public_key", pub)
            .putString("private_key_wrapped", wrap(pair.private.encoded))
            .apply()
        return pub
    }

    private fun privateKey(ctx: Context): PrivateKey {
        publicKey(ctx)
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val wrapped = prefs.getString("private_key_wrapped", null)
            ?: error("E2EE private key missing")
        return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(unwrap(wrapped)))
    }

    private fun peerPublic(peerPublicKeyB64: String): PublicKey =
        KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(unb64(peerPublicKeyB64)))

    private fun hkdf(ikm: ByteArray, info: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(ByteArray(32), "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        mac.update(info)
        return mac.doFinal(byteArrayOf(1))
    }

    private fun chatKey(ctx: Context, peerPublicKeyB64: String, chatId: Int): SecretKeySpec {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey(ctx))
        agreement.doPhase(peerPublic(peerPublicKeyB64), true)
        val shared = agreement.generateSecret()
        val info = "faragram-e2ee-v1:chat:$chatId".toByteArray(Charsets.UTF_8)
        val key = hkdf(shared, info)
        MessageDigest.getInstance("SHA-256") // keep provider warm, no-op
        return SecretKeySpec(key, "AES")
    }

    /** Returns base64 ciphertext to base64 nonce. */
    fun encrypt(ctx: Context, peerPublicKeyB64: String, chatId: Int, plaintext: String): Pair<String, String> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, chatKey(ctx, peerPublicKeyB64, chatId))
        cipher.updateAAD("faragram:chat:$chatId".toByteArray(Charsets.UTF_8))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return b64(ct) to b64(cipher.iv)
    }

    fun decrypt(ctx: Context, peerPublicKeyB64: String, chatId: Int,
                ciphertextB64: String, nonceB64: String): String? = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, chatKey(ctx, peerPublicKeyB64, chatId),
            GCMParameterSpec(128, unb64(nonceB64))
        )
        cipher.updateAAD("faragram:chat:$chatId".toByteArray(Charsets.UTF_8))
        String(cipher.doFinal(unb64(ciphertextB64)), Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }
}
