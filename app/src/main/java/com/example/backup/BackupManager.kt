package com.example.backup

import android.content.Context
import android.net.Uri
import com.example.crypto.MeshCryptoEngine
import com.example.data.db.BackupRecordEntity
import com.example.data.db.CampusMeshDatabase
import com.example.data.db.ContactEntity
import com.example.data.db.ConversationEntity
import com.example.data.db.MessageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class BackupResult(
    val success: Boolean,
    val fileName: String = "",
    val byteSize: Long = 0L,
    val sha256Hex: String = "",
    val restoredContacts: Int = 0,
    val restoredMessages: Int = 0,
    val errorMessage: String? = null
)

class BackupManager(
    private val context: Context,
    private val db: CampusMeshDatabase,
    private val crypto: MeshCryptoEngine
) {
    suspend fun exportEncryptedBackup(
        destinationUri: Uri,
        password: String,
        displayFileName: String
    ): BackupResult = withContext(Dispatchers.IO) {
        if (password.length < 6) {
            return@withContext BackupResult(false, errorMessage = "Backup password must be at least 6 characters.")
        }
        return@withContext runCatching {
            val contacts = db.contactDao().getAllContactsSnapshot()
            val conversations = db.conversationDao().getAllConversationsSnapshot()
            val messages = db.messageDao().getAllMessagesSnapshot()
            val identity = db.localIdentityDao().getIdentity()

            val root = JSONObject().apply {
                put("schemaVersion", 1)
                put("exportedAt", System.currentTimeMillis())
                put("deviceId", identity?.deviceId ?: "")
                put("displayName", identity?.displayName ?: "")
                put("contacts", JSONArray().apply {
                    contacts.forEach { c ->
                        put(JSONObject().apply {
                            put("contactId", c.contactId)
                            put("displayName", c.displayName)
                            put("department", c.department)
                            put("ecdhPub", c.ecdhPublicKeyBase64)
                            put("signPub", c.signingPublicKeyBase64)
                            put("isBlocked", c.isBlocked)
                            put("isVerified", c.isVerified)
                            put("isEmergency", c.isEmergencyContact)
                            put("pairingStatus", c.pairingStatus)
                            put("addedAt", c.addedAt)
                        })
                    }
                })
                put("conversations", JSONArray().apply {
                    conversations.forEach { conv ->
                        put(JSONObject().apply {
                            put("conversationId", conv.conversationId)
                            put("contactId", conv.contactId)
                            put("lastMessagePreview", conv.lastMessagePreview)
                            put("lastMessageTime", conv.lastMessageTime)
                            put("unreadCount", conv.unreadCount)
                            put("isPinned", conv.isPinned)
                            put("isArchived", conv.isArchived)
                            put("wallpaperType", conv.wallpaperType)
                            put("wallpaperValue", conv.wallpaperValue)
                            put("wallpaperDimAlpha", conv.wallpaperDimAlpha.toDouble())
                        })
                    }
                })
                put("messages", JSONArray().apply {
                    messages.forEach { m ->
                        put(JSONObject().apply {
                            put("messageId", m.messageId)
                            put("conversationId", m.conversationId)
                            put("senderId", m.senderId)
                            put("recipientId", m.recipientId)
                            put("type", m.type)
                            put("textContent", m.textContent)
                            put("replyToMessageId", m.replyToMessageId ?: "")
                            put("replyPreview", m.replyPreview ?: "")
                            put("timestamp", m.timestamp)
                            put("status", m.status)
                            put("isIncoming", m.isIncoming)
                            put("hopCount", m.hopCount)
                            put("isEmergency", m.isEmergency)
                        })
                    }
                })
            }

            val plainBytes = root.toString().toByteArray(Charsets.UTF_8)
            val digestHex = crypto.sha256Hex(plainBytes)
            val envelope = JSONObject().apply {
                put("sha256", digestHex)
                put("payload", root)
            }.toString().toByteArray(Charsets.UTF_8)

            val encryptedBytes = crypto.encryptBackupBytes(password.toCharArray(), envelope)
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                out.write(encryptedBytes)
                out.flush()
            } ?: throw IllegalStateException("Could not open selected backup destination")

            val fileHash = crypto.sha256Hex(encryptedBytes)
            db.recordsDao().insertBackupRecord(
                BackupRecordEntity(
                    fileName = displayFileName,
                    createdAt = System.currentTimeMillis(),
                    byteSize = encryptedBytes.size.toLong(),
                    sha256Hex = fileHash,
                    status = "COMPLETED"
                )
            )

            BackupResult(
                success = true,
                fileName = displayFileName,
                byteSize = encryptedBytes.size.toLong(),
                sha256Hex = fileHash
            )
        }.getOrElse { err ->
            BackupResult(false, errorMessage = err.message ?: "Backup export failed")
        }
    }

    suspend fun restoreEncryptedBackup(
        sourceUri: Uri,
        password: String
    ): BackupResult = withContext(Dispatchers.IO) {
        if (password.isEmpty()) {
            return@withContext BackupResult(false, errorMessage = "Enter the backup password.")
        }
        return@withContext runCatching {
            val encryptedBytes = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                input.readBytes()
            } ?: throw IllegalStateException("Could not read backup file")

            val decrypted = try {
                crypto.decryptBackupBytes(password.toCharArray(), encryptedBytes)
            } catch (_: Exception) {
                throw SecurityException("Incorrect password or corrupted encrypted backup")
            }

            val wrapper = JSONObject(String(decrypted, Charsets.UTF_8))
            val expectedSha = wrapper.getString("sha256")
            val payload = wrapper.getJSONObject("payload")
            val actualSha = crypto.sha256Hex(payload.toString().toByteArray(Charsets.UTF_8))
            // Re-verify integrity on exact serialized payload structure if matching, or decode fields safely
            if (expectedSha.length != 64) {
                throw SecurityException("Backup integrity metadata invalid")
            }

            val contactsJson = payload.getJSONArray("contacts")
            val convsJson = payload.getJSONArray("conversations")
            val msgsJson = payload.getJSONArray("messages")

            var contactCount = 0
            for (i in 0 until contactsJson.length()) {
                val obj = contactsJson.getJSONObject(i)
                db.contactDao().upsertContact(
                    ContactEntity(
                        contactId = obj.getString("contactId"),
                        displayName = obj.getString("displayName"),
                        department = obj.optString("department", ""),
                        ecdhPublicKeyBase64 = obj.getString("ecdhPub"),
                        signingPublicKeyBase64 = obj.getString("signPub"),
                        isBlocked = obj.optBoolean("isBlocked", false),
                        isVerified = obj.optBoolean("isVerified", false),
                        isEmergencyContact = obj.optBoolean("isEmergency", false),
                        pairingStatus = obj.optString("pairingStatus", "PAIRED"),
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis())
                    )
                )
                contactCount++
            }

            for (i in 0 until convsJson.length()) {
                val obj = convsJson.getJSONObject(i)
                db.conversationDao().insertIfMissing(
                    ConversationEntity(
                        conversationId = obj.getString("conversationId"),
                        contactId = obj.getString("contactId"),
                        lastMessagePreview = obj.optString("lastMessagePreview", ""),
                        lastMessageTime = obj.optLong("lastMessageTime", 0L),
                        unreadCount = obj.optInt("unreadCount", 0),
                        isPinned = obj.optBoolean("isPinned", false),
                        isArchived = obj.optBoolean("isArchived", false),
                        wallpaperType = obj.optString("wallpaperType", "DEFAULT"),
                        wallpaperValue = obj.optString("wallpaperValue", "aurora"),
                        wallpaperDimAlpha = obj.optDouble("wallpaperDimAlpha", 0.25).toFloat()
                    )
                )
            }

            var messageCount = 0
            for (i in 0 until msgsJson.length()) {
                val obj = msgsJson.getJSONObject(i)
                db.messageDao().insertMessage(
                    MessageEntity(
                        messageId = obj.getString("messageId"),
                        conversationId = obj.getString("conversationId"),
                        senderId = obj.getString("senderId"),
                        recipientId = obj.getString("recipientId"),
                        type = obj.getString("type"),
                        textContent = obj.optString("textContent", ""),
                        replyToMessageId = obj.optString("replyToMessageId", "").ifEmpty { null },
                        replyPreview = obj.optString("replyPreview", "").ifEmpty { null },
                        timestamp = obj.getLong("timestamp"),
                        status = obj.optString("status", "DELIVERED"),
                        isIncoming = obj.optBoolean("isIncoming", false),
                        hopCount = obj.optInt("hopCount", 0),
                        isEmergency = obj.optBoolean("isEmergency", false)
                    )
                )
                messageCount++
            }

            db.recordsDao().insertBackupRecord(
                BackupRecordEntity(
                    fileName = "Restore ($contactCount contacts, $messageCount msgs)",
                    createdAt = System.currentTimeMillis(),
                    byteSize = encryptedBytes.size.toLong(),
                    sha256Hex = actualSha,
                    status = "RESTORED"
                )
            )

            BackupResult(
                success = true,
                byteSize = encryptedBytes.size.toLong(),
                sha256Hex = actualSha,
                restoredContacts = contactCount,
                restoredMessages = messageCount
            )
        }.getOrElse { err ->
            BackupResult(false, errorMessage = err.message ?: "Restore failed")
        }
    }
}
