package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.crypto.EncryptedEnvelope
import com.example.crypto.KeyWrapper
import com.example.crypto.MeshCryptoEngine
import com.example.crypto.QrPairingCodec
import com.example.data.db.CampusMeshDatabase
import com.example.data.db.ContactEntity
import com.example.data.db.ConversationEntity
import com.example.data.db.MessageEntity
import com.example.data.db.MessageStatus
import com.example.data.db.MessageType
import com.example.data.db.PacketPriority
import com.example.data.db.RelayPacketEntity
import com.example.data.db.RelayState
import com.example.data.db.WallpaperType
import com.example.mesh.MeshPacket
import com.example.mesh.MeshPacketType
import com.example.owner.OwnerUpdateManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private class InMemoryTestKeyWrapper : KeyWrapper {
    override fun wrap(plainBytes: ByteArray): String =
        Base64.getEncoder().encodeToString(plainBytes)

    override fun unwrap(wrappedBase64: String): ByteArray =
        Base64.getDecoder().decode(wrappedBase64)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: CampusMeshDatabase
    private lateinit var crypto: MeshCryptoEngine

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CampusMeshDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        crypto = MeshCryptoEngine(InMemoryTestKeyWrapper())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `app name matches Campus Mesh`() {
        val appName = context.getString(R.string.app_name)
        assertEquals("Campus Mesh", appName)
    }

    @Test
    fun `e2ee encryption prevents intermediate relay from decrypting and detects tampering`() {
        val alice = crypto.generateIdentity()
        val bob = crypto.generateIdentity()
        val relayMallory = crypto.generateIdentity()

        val aliceEcdhPriv = crypto.unwrapPrivateKey(alice.wrappedEcdhPrivateKeyBase64)
        val aliceSignPriv = crypto.unwrapPrivateKey(alice.wrappedSigningPrivateKeyBase64)
        val bobEcdhPriv = crypto.unwrapPrivateKey(bob.wrappedEcdhPrivateKeyBase64)
        val malloryEcdhPriv = crypto.unwrapPrivateKey(relayMallory.wrappedEcdhPrivateKeyBase64)

        val aad = "pkt-1|DATA_MESSAGE|${alice.deviceId}|${bob.deviceId}|false|1000|2000".toByteArray()
        val secretMsg = "Meet at Main Library 2nd floor".toByteArray()

        val envelope = crypto.encryptPrivateMessage(
            senderSignPrivateKey = aliceSignPriv,
            senderEcdhPrivateKey = aliceEcdhPriv,
            recipientEcdhPublicKeyBase64 = bob.ecdhPublicKeyBase64,
            plaintext = secretMsg,
            aad = aad
        )

        // Recipient Bob decrypts cleanly
        val decrypted = crypto.decryptPrivateMessage(
            recipientEcdhPrivateKey = bobEcdhPriv,
            senderEcdhPublicKeyBase64 = alice.ecdhPublicKeyBase64,
            senderSignPublicKeyBase64 = alice.signingPublicKeyBase64,
            envelope = envelope,
            aad = aad
        )
        assertArrayEquals(secretMsg, decrypted)

        // Intermediate relay Mallory CANNOT decrypt
        var malloryFailed = false
        try {
            crypto.decryptPrivateMessage(
                recipientEcdhPrivateKey = malloryEcdhPriv,
                senderEcdhPublicKeyBase64 = alice.ecdhPublicKeyBase64,
                senderSignPublicKeyBase64 = alice.signingPublicKeyBase64,
                envelope = envelope,
                aad = aad
            )
        } catch (_: Exception) {
            malloryFailed = true
        }
        assertTrue("Intermediate relay must not decrypt private messages", malloryFailed)

        // Tampered AAD fails verification
        var tamperFailed = false
        try {
            crypto.decryptPrivateMessage(
                recipientEcdhPrivateKey = bobEcdhPriv,
                senderEcdhPublicKeyBase64 = alice.ecdhPublicKeyBase64,
                senderSignPublicKeyBase64 = alice.signingPublicKeyBase64,
                envelope = EncryptedEnvelope(
                    envelope.ciphertextBase64,
                    envelope.ivBase64,
                    envelope.saltBase64,
                    envelope.signatureBase64
                ),
                aad = "tampered".toByteArray()
            )
        } catch (_: SecurityException) {
            tamperFailed = true
        }
        assertTrue("Tampered packet must fail signature verification", tamperFailed)
    }

    @Test
    fun `qr pairing codec verifies signature and hides private keys`() {
        val alice = crypto.generateIdentity()
        val signPriv = crypto.unwrapPrivateKey(alice.wrappedSigningPrivateKeyBase64)
        val signedData = "${alice.deviceId}|${alice.ecdhPublicKeyBase64}|${alice.signingPublicKeyBase64}".toByteArray()
        val sig = crypto.signPacketMetadata(signPriv, signedData)

        val qrString = QrPairingCodec.encode(
            deviceId = alice.deviceId,
            displayName = "Ayesha Khan",
            department = "CS Dept",
            ecdhPublicKeyBase64 = alice.ecdhPublicKeyBase64,
            signingPublicKeyBase64 = alice.signingPublicKeyBase64,
            signatureBase64 = sig
        )

        assertFalse("QR must never contain private key", qrString.contains(alice.wrappedEcdhPrivateKeyBase64))
        val parsed = QrPairingCodec.decodeAndVerify(qrString, crypto)
        assertTrue(parsed.isSuccess)
        assertEquals("Ayesha Khan", parsed.getOrThrow().displayName)
        assertEquals(alice.deviceId, parsed.getOrThrow().deviceId)

        // Tampering with device ID breaks fingerprint/signature
        val tampered = qrString.replace(alice.deviceId, "0".repeat(32))
        assertTrue(QrPairingCodec.decodeAndVerify(tampered, crypto).isFailure)
    }

    @Test
    fun `encrypted backup roundtrip and wrong password rejection`() {
        val plain = "{\"contacts\":[],\"messages\":[\"Hello Campus\"]}".toByteArray()
        val encrypted = crypto.encryptBackupBytes("StrongCampus#2026".toCharArray(), plain)
        val restored = crypto.decryptBackupBytes("StrongCampus#2026".toCharArray(), encrypted)
        assertArrayEquals(plain, restored)

        var wrongPwFailed = false
        try {
            crypto.decryptBackupBytes("WrongPassword".toCharArray(), encrypted)
        } catch (_: Exception) {
            wrongPwFailed = true
        }
        assertTrue(wrongPwFailed)
    }

    @Test
    fun `mesh packet codec preserves ttl hops and seen nodes`() {
        val pkt = MeshPacket(
            packetId = "pkt-99",
            packetType = MeshPacketType.DATA_MESSAGE,
            senderId = "nodeA",
            recipientId = "nodeD",
            isBroadcast = false,
            priority = PacketPriority.NORMAL,
            ttlRemaining = 5,
            hopCount = 2,
            timestamp = 1000L,
            expiresAt = 9999L,
            encryptedPayloadBase64 = "ZW5j",
            ivBase64 = "aXY=",
            saltBase64 = "c2FsdA==",
            signatureBase64 = "c2ln",
            senderEcdhPubKeyBase64 = "ZWNkaA==",
            senderSignPubKeyBase64 = "c2lnbg==",
            seenByNodes = listOf("nodeA", "nodeB", "nodeC")
        )
        val decoded = MeshPacket.fromJsonBytes(pkt.toJsonBytes()).getOrThrow()
        assertEquals(5, decoded.ttlRemaining)
        assertEquals(2, decoded.hopCount)
        assertEquals(listOf("nodeA", "nodeB", "nodeC"), decoded.seenByNodes)
    }

    @Test
    fun `database separates relay packets from private conversations and maintains per-chat wallpapers`() = runTest {
        val contact1 = ContactEntity("c1", "Bilal", "EE", "e1", "s1")
        val contact2 = ContactEntity("c2", "Sara", "CS", "e2", "s2")
        db.contactDao().upsertContact(contact1)
        db.contactDao().upsertContact(contact2)

        db.conversationDao().insertIfMissing(ConversationEntity("c1", "c1"))
        db.conversationDao().insertIfMissing(ConversationEntity("c2", "c2"))

        // Change wallpaper for c1 only
        db.conversationDao().updateWallpaper("c1", WallpaperType.SOLID, "#1A1438", 0.4f)
        val conv1 = db.conversationDao().getConversation("c1")!!
        val conv2 = db.conversationDao().getConversation("c2")!!
        assertEquals(WallpaperType.SOLID, conv1.wallpaperType)
        assertEquals("#1A1438", conv1.wallpaperValue)
        assertNotEquals(conv1.wallpaperType, conv2.wallpaperType)

        // Store temporary relay packet for another user; verify private messages remain empty
        db.relayDao().insertRelayPacket(
            RelayPacketEntity(
                packetId = "relay-1",
                packetType = MeshPacketType.DATA_MESSAGE,
                senderId = "stranger1",
                recipientId = "stranger2",
                ttlRemaining = 4,
                hopCount = 1,
                createdAt = 100L,
                expiresAt = 200L,
                encryptedPayloadBase64 = "abc",
                ivBase64 = "iv",
                saltBase64 = "salt",
                signatureBase64 = "sig",
                senderEcdhPubKeyBase64 = "e",
                senderSignPubKeyBase64 = "s",
                seenByNodesCsv = "stranger1",
                state = RelayState.FORWARDING
            )
        )
        assertEquals(1, db.relayDao().observePendingRelayCount().first())
        assertTrue(db.conversationDao().observeActiveConversations().first().all { it.conversation.lastMessageTime == 0L })

        // Expired relay packet purge
        val purged = db.relayDao().purgeExpiredAndCompleted(now = 500L)
        assertEquals(1, purged)
        assertEquals(0, db.relayDao().observePendingRelayCount().first())

        // Insert real private message
        db.messageDao().insertMessage(
            MessageEntity(
                messageId = "m1",
                conversationId = "c1",
                senderId = "local",
                recipientId = "c1",
                type = MessageType.TEXT,
                textContent = "Assalam-o-Alaikum",
                timestamp = 1000L,
                status = MessageStatus.QUEUED,
                isIncoming = false
            )
        )
        assertEquals(1, db.messageDao().observeMessages("c1").first().size)
    }

    @Test
    fun `owner zip validator accepts valid project zip and rejects zip slip traversal`() = runTest {
        val ownerMgr = OwnerUpdateManager(context, db.recordsDao(), crypto)

        val validFile = File(context.cacheDir, "valid_src.zip")
        ZipOutputStream(validFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("settings.gradle.kts"))
            zos.write("rootProject.name = \"Campus Mesh\"".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("app/src/main/AndroidManifest.xml"))
            zos.write("<manifest/>".toByteArray())
            zos.closeEntry()
        }
        val validReport = ownerMgr.validateZipArchive(Uri.fromFile(validFile), "valid_src.zip")
        assertTrue(validReport.isValid)
        assertTrue(validReport.hasGradleStructure)

        val evilFile = File(context.cacheDir, "evil_slip.zip")
        ZipOutputStream(evilFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("../../etc/passwd"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        val evilReport = ownerMgr.validateZipArchive(Uri.fromFile(evilFile), "evil_slip.zip")
        assertFalse(evilReport.isValid)
        assertTrue(evilReport.errorMessage?.contains("path traversal", ignoreCase = true) == true)
    }
}
