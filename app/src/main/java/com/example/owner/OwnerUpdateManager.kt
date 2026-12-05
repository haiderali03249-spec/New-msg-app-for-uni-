package com.example.owner

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.crypto.MeshCryptoEngine
import com.example.data.db.OwnerUpdateLogEntity
import com.example.data.db.RecordsDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class ZipValidationReport(
    val isValid: Boolean,
    val fileName: String,
    val byteSize: Long,
    val entryCount: Int,
    val sha256Hex: String,
    val hasGradleStructure: Boolean,
    val errorMessage: String? = null
)

data class OwnerAuthState(
    val isAuthenticated: Boolean = false,
    val sessionToken: String? = null,
    val failedAttempts: Int = 0,
    val lockedUntilMs: Long = 0L,
    val lastError: String? = null
)

/**
 * Private Owner Update Center Manager.
 * Security rules:
 * - Zero hardcoded owner passwords in APK.
 * - Zero plaintext password storage.
 * - Enforces HTTPS-only private backend URL, client rate-limiting, audit logs,
 *   Zip-Slip & Zip-Bomb archive validation, and signed APK metadata inspection.
 */
class OwnerUpdateManager(
    private val context: Context,
    private val recordsDao: RecordsDao,
    private val crypto: MeshCryptoEngine
) {
    companion object {
        private const val MAX_ZIP_BYTES = 50L * 1024 * 1024
        private const val MAX_UNCOMPRESSED_BYTES = 150L * 1024 * 1024
        private const val MAX_ZIP_ENTRIES = 5000
        private const val MAX_FAILED_ATTEMPTS = 5
        private const val LOCKOUT_DURATION_MS = 60_000L
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _authState = MutableStateFlow(OwnerAuthState())
    val authState: StateFlow<OwnerAuthState> = _authState.asStateFlow()

    private val _uploadProgress = MutableStateFlow(0f)
    val uploadProgress: StateFlow<Float> = _uploadProgress.asStateFlow()

    fun getAppSigningSha256(): String {
        return runCatching {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
            }
            val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.signatures?.firstOrNull()?.toByteArray()
            } ?: return "Unavailable"

            MessageDigest.getInstance("SHA-256").digest(certBytes)
                .joinToString(":") { "%02X".format(it) }
        }.getOrElse { "Unavailable" }
    }

    suspend fun authenticateOwner(backendUrl: String, password: String): Result<String> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val cur = _authState.value
            if (cur.lockedUntilMs > now) {
                val remaining = ((cur.lockedUntilMs - now) / 1000).coerceAtLeast(1)
                return@withContext Result.failure(
                    SecurityException("Authentication rate-limited. Wait ${remaining}s before retrying.")
                )
            }

            if (!backendUrl.startsWith("https://", ignoreCase = true)) {
                recordLog("AUTH", "-", "-", "REJECTED", "Non-HTTPS URL blocked")
                return@withContext Result.failure(
                    IllegalArgumentException("Owner backend must use HTTPS.")
                )
            }
            if (password.length < 8) {
                recordFailure("Password too short")
                return@withContext Result.failure(
                    IllegalArgumentException("Owner password must be at least 8 characters.")
                )
            }

            // Derive PBKDF2-SHA256 verifier digest before transmission over HTTPS (never log password)
            val passwordVerifier = deriveVerifierHex(password.toCharArray(), backendUrl.toByteArray())
            val bodyJson = JSONObject().apply {
                put("ownerVerifier", passwordVerifier)
                put("packageId", context.packageName)
                put("signingSha256", getAppSigningSha256())
            }.toString()

            val request = Request.Builder()
                .url("${backendUrl.trimEnd('/')}/owner/auth")
                .post(RequestBody.create("application/json".toMediaType(), bodyJson))
                .build()

            val response = runCatching { client.newCall(request).execute() }.getOrElse { err ->
                recordLog("AUTH", "-", "-", "BACKEND_UNREACHABLE", err.message ?: "Network unavailable")
                return@withContext Result.failure(
                    IllegalStateException(
                        "Private owner backend unreachable (${err.message}). Deploy your private HTTPS owner service to authenticate."
                    )
                )
            }

            response.use { resp ->
                if (!resp.isSuccessful) {
                    recordFailure("HTTP ${resp.code}")
                    recordLog("AUTH", "-", "-", "FAILED", "HTTP ${resp.code}")
                    return@withContext Result.failure(
                        SecurityException("Owner authentication rejected (HTTP ${resp.code})")
                    )
                }
                val token = JSONObject(resp.body?.string() ?: "{}").optString("sessionToken", "")
                if (token.isBlank()) {
                    recordFailure("Missing session token")
                    return@withContext Result.failure(SecurityException("Invalid server auth response"))
                }
                _authState.value = OwnerAuthState(isAuthenticated = true, sessionToken = token)
                recordLog("AUTH", "-", "-", "SUCCESS", "Authenticated via HTTPS")
                Result.success(token)
            }
        }

    fun lockSession() {
        _authState.value = OwnerAuthState(isAuthenticated = false)
    }

    suspend fun validateZipArchive(uri: Uri, fileName: String): ZipValidationReport =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalArgumentException("Cannot read selected ZIP file")
                if (bytes.size > MAX_ZIP_BYTES) {
                    throw IllegalArgumentException("ZIP archive exceeds 50 MB size limit")
                }
                val sha256 = crypto.sha256Hex(bytes)

                var entries = 0
                var totalUncompressed = 0L
                var hasGradle = false
                var hasManifest = false

                ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        entries++
                        if (entries > MAX_ZIP_ENTRIES) {
                            throw SecurityException("Zip bomb protection: too many entries")
                        }
                        val name = entry.name
                        // Zip-Slip path traversal protection
                        if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) {
                            throw SecurityException("Malicious archive rejected (path traversal entry: $name)")
                        }
                        if (name.endsWith("build.gradle.kts") || name.endsWith("settings.gradle.kts")) {
                            hasGradle = true
                        }
                        if (name.endsWith("AndroidManifest.xml")) {
                            hasManifest = true
                        }

                        val buffer = ByteArray(8192)
                        var read = zis.read(buffer)
                        while (read > 0) {
                            totalUncompressed += read
                            if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                                throw SecurityException("Zip bomb protection: uncompressed payload exceeds 150 MB")
                            }
                            read = zis.read(buffer)
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }

                if (entries == 0) {
                    throw IllegalArgumentException("Empty or invalid ZIP archive")
                }

                val report = ZipValidationReport(
                    isValid = true,
                    fileName = fileName,
                    byteSize = bytes.size.toLong(),
                    entryCount = entries,
                    sha256Hex = sha256,
                    hasGradleStructure = hasGradle && hasManifest
                )
                recordLog(
                    "VALIDATE_ZIP",
                    fileName,
                    sha256,
                    "VALID",
                    "$entries entries, gradle=${report.hasGradleStructure}"
                )
                report
            }.getOrElse { err ->
                recordLog("VALIDATE_ZIP", fileName, "-", "REJECTED", err.message ?: "Invalid ZIP")
                ZipValidationReport(
                    isValid = false,
                    fileName = fileName,
                    byteSize = 0L,
                    entryCount = 0,
                    sha256Hex = "",
                    hasGradleStructure = false,
                    errorMessage = err.message ?: "Invalid ZIP archive"
                )
            }
        }

    suspend fun uploadValidatedZip(
        backendUrl: String,
        uri: Uri,
        report: ZipValidationReport
    ): Result<String> = withContext(Dispatchers.IO) {
        val token = _authState.value.sessionToken
            ?: return@withContext Result.failure(SecurityException("Owner authentication required"))
        if (!report.isValid) {
            return@withContext Result.failure(IllegalArgumentException("Cannot upload invalid ZIP"))
        }
        if (!backendUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext Result.failure(IllegalArgumentException("HTTPS backend required"))
        }

        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return@withContext Result.failure(IllegalStateException("Could not open ZIP"))

        _uploadProgress.value = 0f
        val progressBody = object : RequestBody() {
            override fun contentType() = "application/zip".toMediaType()
            override fun contentLength() = bytes.size.toLong()
            override fun writeTo(sink: BufferedSink) {
                var offset = 0
                val chunk = 16384
                while (offset < bytes.size) {
                    val count = minOf(chunk, bytes.size - offset)
                    sink.write(bytes, offset, count)
                    offset += count
                    _uploadProgress.value = offset.toFloat() / bytes.size.toFloat()
                }
            }
        }

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("sha256", report.sha256Hex)
            .addFormDataPart("archive", report.fileName, progressBody)
            .build()

        val request = Request.Builder()
            .url("${backendUrl.trimEnd('/')}/owner/source-upload")
            .header("Authorization", "Bearer $token")
            .post(multipart)
            .build()

        runCatching {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    recordLog("UPLOAD_ZIP", report.fileName, report.sha256Hex, "FAILED", "HTTP ${resp.code}")
                    throw IllegalStateException("Upload rejected by server (HTTP ${resp.code})")
                }
                recordLog("UPLOAD_ZIP", report.fileName, report.sha256Hex, "UPLOADED", "Source package uploaded")
                "Source ZIP uploaded (${report.sha256Hex.take(12)}). Build a signed APK from this source and distribute via Android installation."
            }
        }.onFailure { err ->
            recordLog("UPLOAD_ZIP", report.fileName, report.sha256Hex, "ERROR", err.message ?: "Upload failed")
        }
    }

    suspend fun downloadProtectedSourceZip(
        backendUrl: String,
        destinationUri: Uri
    ): Result<String> = withContext(Dispatchers.IO) {
        val token = _authState.value.sessionToken
            ?: return@withContext Result.failure(SecurityException("Owner authentication required"))
        if (!backendUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext Result.failure(IllegalArgumentException("HTTPS backend required"))
        }

        val request = Request.Builder()
            .url("${backendUrl.trimEnd('/')}/owner/source-download")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        runCatching {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Download failed (HTTP ${resp.code})")
                }
                val bytes = resp.body?.bytes() ?: throw IllegalStateException("Empty download body")
                val sha = crypto.sha256Hex(bytes)
                context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: throw IllegalStateException("Cannot write destination file")
                recordLog("DOWNLOAD_ZIP", "campus-mesh-source.zip", sha, "DOWNLOADED", "${bytes.size} bytes")
                "Downloaded source archive (${bytes.size} bytes, SHA-256 ${sha.take(12)})"
            }
        }.onFailure { err ->
            recordLog("DOWNLOAD_ZIP", "-", "-", "ERROR", err.message ?: "Download failed")
        }
    }

    private fun deriveVerifierHex(password: CharArray, salt: ByteArray): String {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password, salt, 100_000, 256)
        val encoded = factory.generateSecret(spec).encoded
        return encoded.joinToString("") { "%02x".format(it) }
    }

    private fun recordFailure(reason: String) {
        val prev = _authState.value
        val fails = prev.failedAttempts + 1
        val lockedUntil = if (fails >= MAX_FAILED_ATTEMPTS) {
            System.currentTimeMillis() + LOCKOUT_DURATION_MS
        } else 0L
        _authState.value = prev.copy(
            failedAttempts = fails,
            lockedUntilMs = lockedUntil,
            lastError = reason
        )
    }

    private suspend fun recordLog(
        action: String,
        archiveName: String,
        sha256Hex: String,
        status: String,
        details: String
    ) {
        recordsDao.insertOwnerLog(
            OwnerUpdateLogEntity(
                action = action,
                archiveName = archiveName,
                sha256Hex = sha256Hex,
                status = status,
                details = details,
                timestamp = System.currentTimeMillis()
            )
        )
    }
}
