package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "local_identity")
data class LocalIdentityEntity(
    @PrimaryKey val id: Int = 1,
    val deviceId: String,
    val displayName: String,
    val department: String = "",
    val avatarUri: String? = null,
    val ecdhPublicKeyBase64: String,
    val signingPublicKeyBase64: String,
    val wrappedEcdhPrivateKeyBase64: String,
    val wrappedSigningPrivateKeyBase64: String,
    val createdAt: Long
)

@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val contactId: String,
    val displayName: String,
    val department: String = "",
    val ecdhPublicKeyBase64: String,
    val signingPublicKeyBase64: String,
    val avatarUri: String? = null,
    val isBlocked: Boolean = false,
    val isVerified: Boolean = false,
    val isEmergencyContact: Boolean = false,
    val pairingStatus: String = PairingStatus.PAIRED,
    val lastTransport: String = TransportKind.NONE,
    val lastSeenAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "conversations",
    foreignKeys = [
        ForeignKey(
            entity = ContactEntity::class,
            parentColumns = ["contactId"],
            childColumns = ["contactId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("contactId")]
)
data class ConversationEntity(
    @PrimaryKey val conversationId: String,
    val contactId: String,
    val lastMessagePreview: String = "",
    val lastMessageTime: Long = 0L,
    val unreadCount: Int = 0,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val wallpaperType: String = WallpaperType.DEFAULT,
    val wallpaperValue: String = "aurora",
    val wallpaperDimAlpha: Float = 0.25f
)

@Entity(
    tableName = "messages",
    indices = [
        Index("conversationId"),
        Index("timestamp"),
        Index("expiresAt")
    ]
)
data class MessageEntity(
    @PrimaryKey val messageId: String,
    val conversationId: String,
    val senderId: String,
    val recipientId: String,
    val type: String,
    val textContent: String = "",
    val attachmentId: String? = null,
    val replyToMessageId: String? = null,
    val replyPreview: String? = null,
    val timestamp: Long,
    val expiresAt: Long? = null,
    val status: String,
    val isIncoming: Boolean,
    val hopCount: Int = 0,
    val isEmergency: Boolean = false
)

@Entity(
    tableName = "attachments",
    indices = [Index("messageId")]
)
data class AttachmentEntity(
    @PrimaryKey val attachmentId: String,
    val messageId: String,
    val fileName: String,
    val mimeType: String,
    val byteSize: Long,
    val localPath: String,
    val sha256Hex: String,
    val durationMs: Long = 0L,
    val thumbnailPath: String? = null,
    val transferProgress: Float = 1f,
    val transferState: String = TransferState.COMPLETED
)

@Entity(
    tableName = "relay_packets",
    indices = [
        Index("recipientId"),
        Index("expiresAt"),
        Index("state")
    ]
)
data class RelayPacketEntity(
    @PrimaryKey val packetId: String,
    val packetType: String,
    val senderId: String,
    val recipientId: String,
    val isBroadcast: Boolean = false,
    val priority: Int = PacketPriority.NORMAL,
    val ttlRemaining: Int,
    val hopCount: Int,
    val createdAt: Long,
    val expiresAt: Long,
    val encryptedPayloadBase64: String,
    val ivBase64: String,
    val saltBase64: String,
    val signatureBase64: String,
    val senderEcdhPubKeyBase64: String,
    val senderSignPubKeyBase64: String,
    val seenByNodesCsv: String,
    val retryCount: Int = 0,
    val lastAttemptAt: Long = 0L,
    val nextRetryAt: Long = 0L,
    val state: String = RelayState.QUEUED,
    val ackForPacketId: String? = null
)

@Entity(tableName = "seen_packets")
data class SeenPacketEntity(
    @PrimaryKey val packetId: String,
    val seenAt: Long,
    val expiresAt: Long
)

@Entity(tableName = "delivery_receipts")
data class DeliveryReceiptEntity(
    @PrimaryKey val packetId: String,
    val recipientId: String,
    val receivedAt: Long,
    val hopCount: Int,
    val ackSignatureBase64: String
)

@Entity(tableName = "backup_records")
data class BackupRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val createdAt: Long,
    val byteSize: Long,
    val sha256Hex: String,
    val status: String
)

@Entity(tableName = "owner_update_logs")
data class OwnerUpdateLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val action: String,
    val archiveName: String,
    val sha256Hex: String,
    val status: String,
    val details: String,
    val timestamp: Long
)

object PairingStatus {
    const val PAIRED = "PAIRED"
    const val PENDING_INCOMING = "PENDING_INCOMING"
    const val PENDING_OUTGOING = "PENDING_OUTGOING"
    const val REJECTED = "REJECTED"
}

object TransportKind {
    const val NONE = "NONE"
    const val BLE = "BLE"
    const val WIFI_DIRECT = "WIFI_DIRECT"
    const val MULTI_HOP = "MULTI_HOP"
}

object WallpaperType {
    const val DEFAULT = "DEFAULT"
    const val SOLID = "SOLID"
    const val GRADIENT = "GRADIENT"
    const val IMAGE = "IMAGE"
}

object MessageType {
    const val TEXT = "TEXT"
    const val VOICE = "VOICE"
    const val IMAGE = "IMAGE"
    const val VIDEO = "VIDEO"
    const val DOCUMENT = "DOCUMENT"
    const val EMERGENCY_PRIVATE = "EMERGENCY_PRIVATE"
    const val EMERGENCY_BROADCAST = "EMERGENCY_BROADCAST"
}

object MessageStatus {
    const val QUEUED = "QUEUED"
    const val RELAYING = "RELAYING"
    const val SENT_TO_PEER = "SENT_TO_PEER"
    const val DELIVERED = "DELIVERED"
    const val EXPIRED = "EXPIRED"
    const val FAILED = "FAILED"
}

object TransferState {
    const val PENDING = "PENDING"
    const val TRANSFERRING = "TRANSFERRING"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
}

object PacketPriority {
    const val NORMAL = 1
    const val EMERGENCY = 10
}

object RelayState {
    const val QUEUED = "QUEUED"
    const val FORWARDING = "FORWARDING"
    const val DELIVERED_ACK = "DELIVERED_ACK"
    const val EXPIRED = "EXPIRED"
    const val DROPPED = "DROPPED"
}
