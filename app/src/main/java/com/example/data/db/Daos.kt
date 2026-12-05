package com.example.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class ConversationWithContact(
    @Embedded val conversation: ConversationEntity,
    @Relation(
        parentColumn = "contactId",
        entityColumn = "contactId"
    )
    val contact: ContactEntity
)

data class MessageWithAttachment(
    @Embedded val message: MessageEntity,
    @Relation(
        parentColumn = "attachmentId",
        entityColumn = "attachmentId"
    )
    val attachment: AttachmentEntity?
)

@Dao
interface LocalIdentityDao {
    @Query("SELECT * FROM local_identity WHERE id = 1")
    fun observeIdentity(): Flow<LocalIdentityEntity?>

    @Query("SELECT * FROM local_identity WHERE id = 1")
    suspend fun getIdentity(): LocalIdentityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIdentity(identity: LocalIdentityEntity)
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY isBlocked ASC, displayName ASC")
    fun observeAllContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE isBlocked = 0 AND pairingStatus = 'PAIRED' ORDER BY displayName ASC")
    fun observePairedContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE pairingStatus = 'PENDING_INCOMING' ORDER BY addedAt DESC")
    fun observePendingRequests(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE isEmergencyContact = 1 AND isBlocked = 0")
    fun observeEmergencyContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE isBlocked = 1 ORDER BY displayName ASC")
    fun observeBlockedContacts(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE contactId = :contactId")
    suspend fun getContact(contactId: String): ContactEntity?

    @Query("SELECT * FROM contacts WHERE contactId = :contactId")
    fun observeContact(contactId: String): Flow<ContactEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContact(contact: ContactEntity)

    @Query("UPDATE contacts SET isBlocked = :blocked WHERE contactId = :contactId")
    suspend fun setBlocked(contactId: String, blocked: Boolean)

    @Query("UPDATE contacts SET isEmergencyContact = :isEmergency WHERE contactId = :contactId")
    suspend fun setEmergencyContact(contactId: String, isEmergency: Boolean)

    @Query("UPDATE contacts SET pairingStatus = :status, isVerified = :verified WHERE contactId = :contactId")
    suspend fun updatePairingStatus(contactId: String, status: String, verified: Boolean)

    @Query("UPDATE contacts SET lastSeenAt = :seenAt, lastTransport = :transport WHERE contactId = :contactId")
    suspend fun updatePresence(contactId: String, seenAt: Long, transport: String)

    @Query("DELETE FROM contacts WHERE contactId = :contactId")
    suspend fun deleteContact(contactId: String)

    @Query("SELECT * FROM contacts")
    suspend fun getAllContactsSnapshot(): List<ContactEntity>
}

@Dao
interface ConversationDao {
    @Transaction
    @Query("SELECT * FROM conversations WHERE isArchived = 0 ORDER BY isPinned DESC, lastMessageTime DESC")
    fun observeActiveConversations(): Flow<List<ConversationWithContact>>

    @Transaction
    @Query("SELECT * FROM conversations WHERE isArchived = 1 ORDER BY lastMessageTime DESC")
    fun observeArchivedConversations(): Flow<List<ConversationWithContact>>

    @Query("SELECT COALESCE(SUM(unreadCount), 0) FROM conversations WHERE isArchived = 0")
    fun observeTotalUnreadCount(): Flow<Int>

    @Query("SELECT * FROM conversations WHERE conversationId = :conversationId")
    fun observeConversation(conversationId: String): Flow<ConversationEntity?>

    @Query("SELECT * FROM conversations WHERE conversationId = :conversationId")
    suspend fun getConversation(conversationId: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(conversation: ConversationEntity)

    @Update
    suspend fun updateConversation(conversation: ConversationEntity)

    @Query("UPDATE conversations SET lastMessagePreview = :preview, lastMessageTime = :time, unreadCount = unreadCount + :unreadDelta WHERE conversationId = :conversationId")
    suspend fun updateSummary(conversationId: String, preview: String, time: Long, unreadDelta: Int)

    @Query("UPDATE conversations SET unreadCount = 0 WHERE conversationId = :conversationId")
    suspend fun markRead(conversationId: String)

    @Query("UPDATE conversations SET isPinned = :pinned WHERE conversationId = :conversationId")
    suspend fun setPinned(conversationId: String, pinned: Boolean)

    @Query("UPDATE conversations SET isArchived = :archived WHERE conversationId = :conversationId")
    suspend fun setArchived(conversationId: String, archived: Boolean)

    @Query("UPDATE conversations SET wallpaperType = :type, wallpaperValue = :value, wallpaperDimAlpha = :dimAlpha WHERE conversationId = :conversationId")
    suspend fun updateWallpaper(conversationId: String, type: String, value: String, dimAlpha: Float)

    @Query("DELETE FROM conversations WHERE conversationId = :conversationId")
    suspend fun deleteConversation(conversationId: String)

    @Query("SELECT * FROM conversations")
    suspend fun getAllConversationsSnapshot(): List<ConversationEntity>
}

@Dao
interface MessageDao {
    @Transaction
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageWithAttachment>>

    @Query("SELECT * FROM messages WHERE isEmergency = 1 ORDER BY timestamp DESC")
    fun observeEmergencyMessages(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE messageId = :messageId")
    suspend fun getMessage(messageId: String): MessageEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(message: MessageEntity)

    @Query("UPDATE messages SET status = :status, hopCount = :hopCount WHERE messageId = :messageId")
    suspend fun updateMessageStatus(messageId: String, status: String, hopCount: Int)

    @Query("DELETE FROM messages WHERE messageId IN (:messageIds)")
    suspend fun deleteMessages(messageIds: List<String>)

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteConversationMessages(conversationId: String)

    @Query("UPDATE messages SET status = 'EXPIRED' WHERE expiresAt IS NOT NULL AND expiresAt < :now AND status IN ('QUEUED', 'RELAYING', 'SENT_TO_PEER')")
    suspend fun markExpiredMessages(now: Long)

    @Query("SELECT * FROM messages")
    suspend fun getAllMessagesSnapshot(): List<MessageEntity>
}

@Dao
interface AttachmentDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttachment(attachment: AttachmentEntity)

    @Query("SELECT * FROM attachments WHERE attachmentId = :attachmentId")
    suspend fun getAttachment(attachmentId: String): AttachmentEntity?

    @Query("UPDATE attachments SET transferProgress = :progress, transferState = :state WHERE attachmentId = :attachmentId")
    suspend fun updateTransferProgress(attachmentId: String, progress: Float, state: String)

    @Query("SELECT * FROM attachments")
    fun observeAllAttachments(): Flow<List<AttachmentEntity>>

    @Query("SELECT COALESCE(SUM(byteSize), 0) FROM attachments WHERE mimeType LIKE 'audio/%'")
    fun observeVoiceBytes(): Flow<Long>

    @Query("SELECT COALESCE(SUM(byteSize), 0) FROM attachments WHERE mimeType NOT LIKE 'audio/%'")
    fun observeReceivedFileBytes(): Flow<Long>

    @Query("SELECT * FROM attachments")
    suspend fun getAllAttachmentsSnapshot(): List<AttachmentEntity>
}

@Dao
interface RelayDao {
    @Query("SELECT * FROM relay_packets WHERE state IN ('QUEUED', 'FORWARDING') AND expiresAt > :now ORDER BY priority DESC, createdAt ASC")
    suspend fun getPendingPackets(now: Long): List<RelayPacketEntity>

    @Query("SELECT * FROM relay_packets ORDER BY createdAt DESC")
    fun observeAllRelayPackets(): Flow<List<RelayPacketEntity>>

    @Query("SELECT COUNT(*) FROM relay_packets WHERE state IN ('QUEUED', 'FORWARDING')")
    fun observePendingRelayCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(LENGTH(encryptedPayloadBase64)), 0) FROM relay_packets")
    fun observeRelayStorageBytes(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRelayPacket(packet: RelayPacketEntity)

    @Query("UPDATE relay_packets SET state = :state, retryCount = :retryCount, lastAttemptAt = :lastAttemptAt, nextRetryAt = :nextRetryAt WHERE packetId = :packetId")
    suspend fun updateRelayAttempt(packetId: String, state: String, retryCount: Int, lastAttemptAt: Long, nextRetryAt: Long)

    @Query("UPDATE relay_packets SET state = 'DELIVERED_ACK' WHERE packetId = :packetId")
    suspend fun markPacketDelivered(packetId: String)

    @Query("DELETE FROM relay_packets WHERE expiresAt < :now OR state IN ('EXPIRED', 'DELIVERED_ACK', 'DROPPED')")
    suspend fun purgeExpiredAndCompleted(now: Long): Int

    @Query("DELETE FROM relay_packets")
    suspend fun clearAllTemporaryRelayPackets(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM seen_packets WHERE packetId = :packetId)")
    suspend fun hasSeenPacket(packetId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markPacketSeen(seenPacket: SeenPacketEntity)

    @Query("DELETE FROM seen_packets WHERE expiresAt < :now")
    suspend fun purgeExpiredSeenPackets(now: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDeliveryReceipt(receipt: DeliveryReceiptEntity)
}

@Dao
interface RecordsDao {
    @Query("SELECT * FROM backup_records ORDER BY createdAt DESC")
    fun observeBackups(): Flow<List<BackupRecordEntity>>

    @Insert
    suspend fun insertBackupRecord(record: BackupRecordEntity)

    @Query("SELECT * FROM owner_update_logs ORDER BY timestamp DESC")
    fun observeOwnerLogs(): Flow<List<OwnerUpdateLogEntity>>

    @Insert
    suspend fun insertOwnerLog(log: OwnerUpdateLogEntity)
}
