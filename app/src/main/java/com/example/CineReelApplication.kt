package com.example

import android.app.Application
import com.example.data.local.StudioDatabase
import com.example.data.local.StudioPreferences
import com.example.data.repository.StudioRepository
import com.example.engine.AudioMonitorEngine
import com.example.engine.CameraEngine
import com.example.engine.HorizonSensorEngine
import com.example.engine.LutColorEngine
import com.example.engine.MediaProbe
import com.example.sync.DriveAuthManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class CineReelApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: StudioDatabase
        private set
    lateinit var preferences: StudioPreferences
        private set
    lateinit var repository: StudioRepository
        private set
    lateinit var cameraEngine: CameraEngine
        private set
    lateinit var audioMonitorEngine: AudioMonitorEngine
        private set
    lateinit var lutColorEngine: LutColorEngine
        private set
    lateinit var horizonSensorEngine: HorizonSensorEngine
        private set
    lateinit var driveAuthManager: DriveAuthManager
        private set

    val mediaProbe by lazy { MediaProbe(this) }

    override fun onCreate() {
        super.onCreate()
        database = StudioDatabase.getInstance(this)
        preferences = StudioPreferences(this)
        repository = StudioRepository(this, database, preferences)
        cameraEngine = CameraEngine(this)
        audioMonitorEngine = AudioMonitorEngine(this)
        lutColorEngine = LutColorEngine(this)
        horizonSensorEngine = HorizonSensorEngine(this)
        driveAuthManager = DriveAuthManager(this)

        applicationScope.launch {
            repository.ensureSeeded()
        }
    }
}
