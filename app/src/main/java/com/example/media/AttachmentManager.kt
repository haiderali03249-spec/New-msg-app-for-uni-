package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.crypto.MeshCryptoEngine
import com.example.data.db.AttachmentEntity
import com.example.data.db.TransferState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

sealed class AttachmentValidationResult {
    data class Valid(val attachment: AttachmentEntity) : AttachmentValidationResult()
    data class Invalid(val reason: String) : AttachmentValidationResult()
}

class AttachmentManager(
    private val context: Context,
    private val mediaDir: File,
    private val crypto: MeshCryptoEngine
) {
    companion object {
        const val MAX_IMAGE_BYTES = 4 * 1024 * 1024L       // 4 MB after compression
        const val MAX_VIDEO_DURATION_MS = 5_500L           // 5 seconds default (+0.5s tolerance)
        const val MAX_VIDEO_BYTES = 8 * 1024 * 1024L       // 8 MB
        const val MAX_DOCUMENT_BYTES = 6 * 1024 * 1024L    // 6 MB
        val ALLOWED_DOC_MIMES = setOf(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/msword",
            "text/plain"
        )
    }

    init {
        mediaDir.mkdirs()
    }

    suspend fun prepareImageAttachment(uri: Uri): AttachmentValidationResult = withContext(Dispatchers.IO) {
        runCatching {
            val origBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext AttachmentValidationResult.Invalid("Could not read selected image.")
            val decoded = BitmapFactory.decodeByteArray(origBytes, 0, origBytes.size)
                ?: return@withContext AttachmentValidationResult.Invalid("Unsupported or corrupted image file.")

            // Scale down if very large to keep offline mesh transfers reliable without altering the source file
            val maxDim = 1280
            val scaled = if (decoded.width > maxDim || decoded.height > maxDim) {
                val ratio = minOf(maxDim.toFloat() / decoded.width, maxDim.toFloat() / decoded.height)
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                decoded
            }

            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            val compressedBytes = out.toByteArray()
            if (compressedBytes.size > MAX_IMAGE_BYTES) {
                return@withContext AttachmentValidationResult.Invalid("Compressed image exceeds 4 MB limit.")
            }

            val id = UUID.randomUUID().toString()
            val fileName = (queryFileName(uri) ?: "photo_${System.currentTimeMillis()}.jpg")
                .substringBeforeLast(".") + ".jpg"
            val dest = File(mediaDir, "${id}_$fileName")
            dest.writeBytes(compressedBytes)

            AttachmentValidationResult.Valid(
                AttachmentEntity(
                    attachmentId = id,
                    messageId = "",
                    fileName = fileName,
                    mimeType = "image/jpeg",
                    byteSize = compressedBytes.size.toLong(),
                    localPath = dest.absolutePath,
                    sha256Hex = crypto.sha256Hex(compressedBytes),
                    transferProgress = 1f,
                    transferState = TransferState.PENDING
                )
            )
        }.getOrElse {
            AttachmentValidationResult.Invalid(it.message ?: "Failed to prepare photo")
        }
    }

    suspend fun prepareShortVideoAttachment(uri: Uri): AttachmentValidationResult = withContext(Dispatchers.IO) {
        runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val durationMs = durationStr?.toLongOrNull() ?: 0L
            retriever.release()

            if (durationMs > MAX_VIDEO_DURATION_MS) {
                return@withContext AttachmentValidationResult.Invalid(
                    "Short video must be 5 seconds or less (selected: ${durationMs / 1000}s)."
                )
            }

            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext AttachmentValidationResult.Invalid("Could not read selected video.")
            if (bytes.size > MAX_VIDEO_BYTES) {
                return@withContext AttachmentValidationResult.Invalid("Video exceeds 8 MB offline mesh transfer limit.")
            }

            val id = UUID.randomUUID().toString()
            val fileName = queryFileName(uri) ?: "clip_${System.currentTimeMillis()}.mp4"
            val dest = File(mediaDir, "${id}_$fileName")
            dest.writeBytes(bytes)

            AttachmentValidationResult.Valid(
                AttachmentEntity(
                    attachmentId = id,
                    messageId = "",
                    fileName = fileName,
                    mimeType = context.contentResolver.getType(uri) ?: "video/mp4",
                    byteSize = bytes.size.toLong(),
                    localPath = dest.absolutePath,
                    sha256Hex = crypto.sha256Hex(bytes),
                    durationMs = durationMs,
                    transferProgress = 1f,
                    transferState = TransferState.PENDING
                )
            )
        }.getOrElse {
            AttachmentValidationResult.Invalid(it.message ?: "Failed to validate video")
        }
    }

    suspend fun prepareDocumentAttachment(uri: Uri): AttachmentValidationResult = withContext(Dispatchers.IO) {
        runCatching {
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val fileName = queryFileName(uri) ?: "document_${System.currentTimeMillis()}"
            val ext = fileName.substringAfterLast(".", "").lowercase()
            val allowedByExt = ext in setOf("pdf", "docx", "doc", "txt")
            if (mime !in ALLOWED_DOC_MIMES && !allowedByExt) {
                return@withContext AttachmentValidationResult.Invalid(
                    "Unsupported document format. Only PDF, DOCX, DOC, and TXT are permitted."
                )
            }

            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext AttachmentValidationResult.Invalid("Could not read document.")
            if (bytes.isEmpty()) {
                return@withContext AttachmentValidationResult.Invalid("Selected document is empty.")
            }
            if (bytes.size > MAX_DOCUMENT_BYTES) {
                return@withContext AttachmentValidationResult.Invalid("Document exceeds 6 MB offline limit.")
            }

            val id = UUID.randomUUID().toString()
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dest = File(mediaDir, "${id}_$safeName")
            dest.writeBytes(bytes)

            AttachmentValidationResult.Valid(
                AttachmentEntity(
                    attachmentId = id,
                    messageId = "",
                    fileName = safeName,
                    mimeType = mime,
                    byteSize = bytes.size.toLong(),
                    localPath = dest.absolutePath,
                    sha256Hex = crypto.sha256Hex(bytes),
                    transferProgress = 1f,
                    transferState = TransferState.PENDING
                )
            )
        }.getOrElse {
            AttachmentValidationResult.Invalid(it.message ?: "Failed to prepare document")
        }
    }

    suspend fun copyWallpaperToInternal(uri: Uri, conversationId: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
            val dest = File(mediaDir, "wallpaper_${conversationId}_${System.currentTimeMillis()}.jpg")
            dest.outputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            dest.absolutePath
        }.getOrNull()
    }

    private fun queryFileName(uri: Uri): String? {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(idx)
            }
        }
        return null
    }
}
