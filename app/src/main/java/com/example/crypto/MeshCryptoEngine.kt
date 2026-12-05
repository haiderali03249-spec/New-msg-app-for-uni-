package com.example.crypto

import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedEnvelope(
    val ciphertextBase64: String,
    val ivBase64: String,
    val saltBase64: String,
    val signatureBase64: String
)

data class GeneratedIdentityKeys(
    val deviceId: String,
    val ecdhPublicKeyBase64: String,
    val signingPublicKeyBase64: String,
    val wrappedEcdhPrivateKeyBase64: String,
    val wrappedSigningPrivateKeyBase64: String
)

class MeshCryptoEngine(
    private val keyWrapper: KeyWrapper = AndroidKeystoreKeyWrapper()
) {
    private val random = SecureRandom()

    fun generateIdentity(): GeneratedIdentityKeys {
        val ecdhPair = generateEcP256KeyPair()
        val signPair = generateEcP256KeyPair()
        val ecdhPub = ecdhPair.public.encoded
        val signPub = signPair.public.encoded
        val deviceId = deriveDeviceId(ecdhPub, signPub)
        return GeneratedIdentityKeys(
            deviceId = deviceId,
            ecdhPublicKeyBase64 = Base64.encodeToString(ecdhPub, Base64.NO_WRAP),
            signingPublicKeyBase64 = Base64.encodeToString(signPub, Base64.NO_WRAP),
            wrappedEcdhPrivateKeyBase64 = keyWrapper.wrap(ecdhPair.private.encoded),
            wrappedSigningPrivateKeyBase64 = keyWrapper.wrap(signPair.private.encoded)
        )
    }

    fun unwrapPrivateKey(wrappedBase64: String): PrivateKey {
        val pkcs8 = keyWrapper.unwrap(wrappedBase64)
        return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
    }

    fun decodePublicKey(publicKeyBase64: String): PublicKey {
        val x509 = Base64.decode(publicKeyBase64, Base64.NO_WRAP)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(x509))
    }

    fun deriveDeviceId(ecdhPubEncoded: ByteArray, signPubEncoded: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(ecdhPubEncoded)
        digest.update(signPubEncoded)
        return digest.digest().take(16).joinToString("") { "%02x".format(it) }
    }

    fun fingerprintForKeys(ecdhPublicKeyBase64: String, signingPublicKeyBase64: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(Base64.decode(ecdhPublicKeyBase64, Base64.NO_WRAP))
        digest.update(Base64.decode(signingPublicKeyBase64, Base64.NO_WRAP))
        return digest.digest().take(12).joinToString(":") { "%02X".format(it) }
    }

    fun encryptPrivateMessage(
        senderSignPrivateKey: PrivateKey,
        senderEcdhPrivateKey: PrivateKey,
        recipientEcdhPublicKeyBase64: String,
        plaintext: ByteArray,
        aad: ByteArray
    ): EncryptedEnvelope {
        val recipientPub = decodePublicKey(recipientEcdhPublicKeyBase64)
        val sharedSecret = computeEcdhSecret(senderEcdhPrivateKey, recipientPub)
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val aesKey = hkdfSha256(sharedSecret, salt, "CampusMesh-E2EE-v1".toByteArray(), 32)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)

        val signature = signData(senderSignPrivateKey, aad + iv + salt + ciphertext)
        sharedSecret.fill(0)
        aesKey.fill(0)

        return EncryptedEnvelope(
            ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            signatureBase64 = Base64.encodeToString(signature, Base64.NO_WRAP)
        )
    }

    fun decryptPrivateMessage(
        recipientEcdhPrivateKey: PrivateKey,
        senderEcdhPublicKeyBase64: String,
        senderSignPublicKeyBase64: String,
        envelope: EncryptedEnvelope,
        aad: ByteArray
    ): ByteArray {
        val ciphertext = Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP)
        val iv = Base64.decode(envelope.ivBase64, Base64.NO_WRAP)
        val salt = Base64.decode(envelope.saltBase64, Base64.NO_WRAP)
        val signature = Base64.decode(envelope.signatureBase64, Base64.NO_WRAP)

        val senderSignPub = decodePublicKey(senderSignPublicKeyBase64)
        if (!verifySignature(senderSignPub, aad + iv + salt + ciphertext, signature)) {
            throw SecurityException("Message signature verification failed")
        }

        val senderEcdhPub = decodePublicKey(senderEcdhPublicKeyBase64)
        val sharedSecret = computeEcdhSecret(recipientEcdhPrivateKey, senderEcdhPub)
        val aesKey = hkdfSha256(sharedSecret, salt, "CampusMesh-E2EE-v1".toByteArray(), 32)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val plaintext = cipher.doFinal(ciphertext)

        sharedSecret.fill(0)
        aesKey.fill(0)
        return plaintext
    }

    fun encryptEmergencyBroadcast(
        senderSignPrivateKey: PrivateKey,
        plaintext: ByteArray,
        aad: ByteArray
    ): EncryptedEnvelope {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val channelKey = hkdfSha256(
            "CAMPUS_MESH_EMERGENCY_CHANNEL_V1".toByteArray(),
            salt,
            "CampusMesh-Broadcast-v1".toByteArray(),
            32
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(channelKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        val signature = signData(senderSignPrivateKey, aad + iv + salt + ciphertext)
        channelKey.fill(0)

        return EncryptedEnvelope(
            ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            signatureBase64 = Base64.encodeToString(signature, Base64.NO_WRAP)
        )
    }

    fun decryptEmergencyBroadcast(
        senderSignPublicKeyBase64: String,
        envelope: EncryptedEnvelope,
        aad: ByteArray
    ): ByteArray {
        val ciphertext = Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP)
        val iv = Base64.decode(envelope.ivBase64, Base64.NO_WRAP)
        val salt = Base64.decode(envelope.saltBase64, Base64.NO_WRAP)
        val signature = Base64.decode(envelope.signatureBase64, Base64.NO_WRAP)

        val senderSignPub = decodePublicKey(senderSignPublicKeyBase64)
        if (!verifySignature(senderSignPub, aad + iv + salt + ciphertext, signature)) {
            throw SecurityException("Broadcast signature verification failed")
        }

        val channelKey = hkdfSha256(
            "CAMPUS_MESH_EMERGENCY_CHANNEL_V1".toByteArray(),
            salt,
            "CampusMesh-Broadcast-v1".toByteArray(),
            32
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(channelKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val plaintext = cipher.doFinal(ciphertext)
        channelKey.fill(0)
        return plaintext
    }

    fun signPacketMetadata(senderSignPrivateKey: PrivateKey, data: ByteArray): String {
        return Base64.encodeToString(signData(senderSignPrivateKey, data), Base64.NO_WRAP)
    }

    fun verifyPacketMetadata(senderSignPublicKeyBase64: String, data: ByteArray, signatureBase64: String): Boolean {
        return runCatching {
            val pub = decodePublicKey(senderSignPublicKeyBase64)
            val sig = Base64.decode(signatureBase64, Base64.NO_WRAP)
            verifySignature(pub, data, sig)
        }.getOrDefault(false)
    }

    fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }

    fun encryptBackupBytes(password: CharArray, plainBytes: ByteArray): ByteArray {
        val magic = "CMBAK1".toByteArray(Charsets.US_ASCII)
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val key = derivePasswordKey(password, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(magic + salt)
        val ciphertext = cipher.doFinal(plainBytes)
        key.fill(0)

        return ByteBuffer.allocate(magic.size + salt.size + iv.size + ciphertext.size)
            .put(magic)
            .put(salt)
            .put(iv)
            .put(ciphertext)
            .array()
    }

    fun decryptBackupBytes(password: CharArray, encryptedBytes: ByteArray): ByteArray {
        val magic = "CMBAK1".toByteArray(Charsets.US_ASCII)
        require(encryptedBytes.size > magic.size + 16 + 12 + 16) { "Corrupted or truncated backup file" }
        val buffer = ByteBuffer.wrap(encryptedBytes)
        val fileMagic = ByteArray(magic.size)
        buffer.get(fileMagic)
        if (!fileMagic.contentEquals(magic)) {
            throw IllegalArgumentException("Unsupported backup format")
        }
        val salt = ByteArray(16)
        val iv = ByteArray(12)
        buffer.get(salt)
        buffer.get(iv)
        val ciphertext = ByteArray(buffer.remaining())
        buffer.get(ciphertext)

        val key = derivePasswordKey(password, salt)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(magic + salt)
            cipher.doFinal(ciphertext)
        } finally {
            key.fill(0)
        }
    }

    private fun derivePasswordKey(password: CharArray, salt: ByteArray): ByteArray {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password, salt, 120_000, 256)
        return factory.generateSecret(spec).encoded
    }

    private fun generateEcP256KeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), random)
        return kpg.generateKeyPair()
    }

    private fun computeEcdhSecret(privateKey: PrivateKey, publicKey: PublicKey): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(publicKey, true)
        return agreement.generateSecret()
    }

    private fun signData(privateKey: PrivateKey, data: ByteArray): ByteArray {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(data)
        return signer.sign()
    }

    private fun verifySignature(publicKey: PublicKey, data: ByteArray, signatureBytes: ByteArray): Boolean {
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(publicKey)
        verifier.update(data)
        return verifier.verify(signatureBytes)
    }

    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val hmacKey = SecretKeySpec(salt, "HmacSHA256")
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(hmacKey)
        val prk = mac.doFinal(ikm)

        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var blockIndex = 1
        while (offset < length) {
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(blockIndex.toByte())
            t = mac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, result, offset, copyLen)
            offset += copyLen
            blockIndex++
        }
        prk.fill(0)
        return result
    }
}
