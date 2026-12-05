package com.example.crypto

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import org.json.JSONObject

data class QrContactCard(
    val version: Int,
    val deviceId: String,
    val displayName: String,
    val department: String,
    val ecdhPublicKeyBase64: String,
    val signingPublicKeyBase64: String,
    val signatureBase64: String
)

object QrPairingCodec {

    private const val PREFIX = "CAMPUSMESH:v1:"

    fun encode(
        deviceId: String,
        displayName: String,
        department: String,
        ecdhPublicKeyBase64: String,
        signingPublicKeyBase64: String,
        signatureBase64: String
    ): String {
        val json = JSONObject().apply {
            put("v", 1)
            put("id", deviceId)
            put("name", displayName.take(48))
            put("dept", department.take(48))
            put("ecdh", ecdhPublicKeyBase64)
            put("sign", signingPublicKeyBase64)
            put("sig", signatureBase64)
        }
        return PREFIX + json.toString()
    }

    fun decodeAndVerify(raw: String, cryptoEngine: MeshCryptoEngine): Result<QrContactCard> {
        return runCatching {
            val trimmed = raw.trim()
            require(trimmed.startsWith(PREFIX)) { "Invalid Campus Mesh QR prefix" }
            val json = JSONObject(trimmed.removePrefix(PREFIX))
            val version = json.getInt("v")
            require(version == 1) { "Unsupported QR version: $version" }

            val deviceId = json.getString("id")
            val displayName = json.getString("name").trim()
            val department = json.optString("dept", "").trim()
            val ecdhPub = json.getString("ecdh")
            val signPub = json.getString("sign")
            val sig = json.getString("sig")

            require(displayName.isNotEmpty()) { "Missing contact name" }
            require(deviceId.length == 32) { "Invalid device identifier" }

            val expectedId = cryptoEngine.deriveDeviceId(
                android.util.Base64.decode(ecdhPub, android.util.Base64.NO_WRAP),
                android.util.Base64.decode(signPub, android.util.Base64.NO_WRAP)
            )
            require(expectedId == deviceId) { "QR identity fingerprint mismatch" }

            val signedPayload = "$deviceId|$ecdhPub|$signPub".toByteArray(Charsets.UTF_8)
            require(cryptoEngine.verifyPacketMetadata(signPub, signedPayload, sig)) {
                "QR signature verification failed"
            }

            QrContactCard(
                version = version,
                deviceId = deviceId,
                displayName = displayName,
                department = department,
                ecdhPublicKeyBase64 = ecdhPub,
                signingPublicKeyBase64 = signPub,
                signatureBase64 = sig
            )
        }
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap {
        val matrix: BitMatrix = MultiFormatWriter().encode(
            content,
            BarcodeFormat.QR_CODE,
            sizePx,
            sizePx
        )
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bitmap.setPixel(x, y, if (matrix[x, y]) Color.parseColor("#06162D") else Color.WHITE)
            }
        }
        return bitmap
    }
}
