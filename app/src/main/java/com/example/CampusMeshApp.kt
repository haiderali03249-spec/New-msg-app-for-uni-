package com.example

import android.app.Application
import com.example.backup.BackupManager
import com.example.crypto.MeshCryptoEngine
import com.example.data.db.CampusMeshDatabase
import com.example.data.prefs.SettingsRepository
import com.example.media.AttachmentManager
import com.example.media.VoiceAudioManager
import com.example.mesh.BleMeshTransport
import com.example.mesh.MeshCleanupWorker
import com.example.mesh.MeshRouter
import com.example.mesh.WifiDirectTransport
import com.example.notifications.MeshNotificationHelper
import com.example.owner.OwnerUpdateManager
import java.io.File

class AppContainer(val application: Application) {
    val database: CampusMeshDatabase by lazy { CampusMeshDatabase.create(application) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(application) }
    val cryptoEngine: MeshCryptoEngine by lazy { MeshCryptoEngine() }
    val notificationHelper: MeshNotificationHelper by lazy {
        MeshNotificationHelper(application, settingsRepository)
    }
    val mediaDir: File by lazy { File(application.filesDir, "media").apply { mkdirs() } }
    val bleTransport: BleMeshTransport by lazy { BleMeshTransport(application) }
    val wifiDirectTransport: WifiDirectTransport by lazy { WifiDirectTransport(application) }
    val meshRouter: MeshRouter by lazy {
        MeshRouter(
            db = database,
            crypto = cryptoEngine,
            bleTransport = bleTransport,
            wifiDirectTransport = wifiDirectTransport,
            settingsRepo = settingsRepository,
            notificationHelper = notificationHelper,
            mediaDir = mediaDir
        )
    }
    val voiceAudioManager: VoiceAudioManager by lazy {
        VoiceAudioManager(application, File(mediaDir, "voice"))
    }
    val attachmentManager: AttachmentManager by lazy {
        AttachmentManager(application, mediaDir, cryptoEngine)
    }
    val backupManager: BackupManager by lazy {
        BackupManager(application, database, cryptoEngine)
    }
    val ownerUpdateManager: OwnerUpdateManager by lazy {
        OwnerUpdateManager(application, database.recordsDao(), cryptoEngine)
    }
}

class CampusMeshApp : Application(), androidx.work.Configuration.Provider {
    lateinit var container: AppContainer
        private set

    override val workManagerConfiguration: androidx.work.Configuration
        get() = androidx.work.Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notificationHelper.createChannels()
        runCatching {
            if (!androidx.work.WorkManager.isInitialized()) {
                androidx.work.WorkManager.initialize(this, workManagerConfiguration)
            }
            MeshCleanupWorker.schedule(this)
        }
    }
}
