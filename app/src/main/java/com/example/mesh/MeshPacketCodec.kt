package com.example.mesh

import org.json.JSONArray
import org.json.JSONObject

object MeshPacketType {
    const val DATA_MESSAGE = "DATA_MESSAGE"
    const val EMERGENCY_BROADCAST = "EMERGENCY_BROADCAST"
    const val DELIVERY_ACK = "DELIVERY_ACK"
    const val PAIR_REQUEST = "PAIR_REQUEST"
    const val PAIR_ACCEPT = "PAIR_ACCEPT"
    const val PAIR_REJECT = "PAIR_REJECT"
    const val HELLO_IDENTITY = "HELLO_IDENTITY"
}

data class MeshPacket(
    val packetId: String,
    val packetType: String,
    val senderId: String,
    val recipientId: String,
    val isBroadcast: Boolean,
    val priority: Int,
    val ttlRemaining: Int,
    val hopCount: Int,
    val timestamp: Long,
    val expiresAt: Long,
    val encryptedPayloadBase64: String,
    val ivBase64: String,
    val saltBase64: String,
    val signatureBase64: String,
    val senderEcdhPubKeyBase64: String,
    val senderSignPubKeyBase64: String,
    val seenByNodes: List<String>,
    val ackForPacketId: String? = null
) {
    fun aadBytes(): ByteArray {
        return "$packetId|$packetType|$senderId|$recipientId|$isBroadcast|$timestamp|$expiresAt"
            .toByteArray(Charsets.UTF_8)
    }

    fun toJsonBytes(): ByteArray {
        val json = JSONObject().apply {
            put("id", packetId)
            put("type", packetType)
            put("src", senderId)
            put("dst", recipientId)
            put("bcast", isBroadcast)
            put("prio", priority)
            put("ttl", ttlRemaining)
            put("hops", hopCount)
            put("ts", timestamp)
            put("exp", expiresAt)
            put("enc", encryptedPayloadBase64)
            put("iv", ivBase64)
            put("salt", saltBase64)
            put("sig", signatureBase64)
            put("ecdh", senderEcdhPubKeyBase64)
            put("sign", senderSignPubKeyBase64)
            put("seen", JSONArray(seenByNodes))
            if (ackForPacketId != null) put("ackFor", ackForPacketId)
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    companion object {
        fun fromJsonBytes(bytes: ByteArray): Result<MeshPacket> = runCatching {
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            val seenArr = json.optJSONArray("seen") ?: JSONArray()
            val seen = buildList {
                for (i in 0 until seenArr.length()) {
                    add(seenArr.getString(i))
                }
            }
            MeshPacket(
                packetId = json.getString("id"),
                packetType = json.getString("type"),
                senderId = json.getString("src"),
                recipientId = json.getString("dst"),
                isBroadcast = json.optBoolean("bcast", false),
                priority = json.optInt("prio", 1),
                ttlRemaining = json.getInt("ttl"),
                hopCount = json.getInt("hops"),
                timestamp = json.getLong("ts"),
                expiresAt = json.getLong("exp"),
                encryptedPayloadBase64 = json.optString("enc", ""),
                ivBase64 = json.optString("iv", ""),
                saltBase64 = json.optString("salt", ""),
                signatureBase64 = json.optString("sig", ""),
                senderEcdhPubKeyBase64 = json.optString("ecdh", ""),
                senderSignPubKeyBase64 = json.optString("sign", ""),
                seenByNodes = seen,
                ackForPacketId = json.optString("ackFor", "").ifEmpty { null }
            )
        }
    }
}
