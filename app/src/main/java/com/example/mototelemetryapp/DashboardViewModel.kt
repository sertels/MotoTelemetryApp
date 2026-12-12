package com.example.mototelemetryapp

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mototelemetryapp.data.AppDatabase
import com.example.mototelemetryapp.data.RestoreMode
import com.example.mototelemetryapp.data.Session
import com.example.mototelemetryapp.data.TelemetryRecord
import com.example.mototelemetryapp.data.restoreFromBackupFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import java.util.Calendar
import kotlin.math.roundToInt

enum class LeanSource { PHONE, BIKE }

class DashboardViewModel : ViewModel() {

    private val _leanSource = MutableStateFlow(LeanSource.PHONE)
    val leanSource = _leanSource.asStateFlow()

    fun toggleLeanSource() {
        _leanSource.value = if (_leanSource.value == LeanSource.PHONE) LeanSource.BIKE else LeanSource.PHONE
    }

    private val _currentData = MutableStateFlow<TelemetryRecord?>(null)
    val currentData = _currentData.asStateFlow()

    private val _isServiceBound = MutableStateFlow(false)
    val isServiceBound = _isServiceBound.asStateFlow()
    
    private val _backupStatus = MutableStateFlow<String?>(null)
    val backupStatus = _backupStatus.asStateFlow()

    // True while the service is (or is presumed to be) actively recording a ride,
    // independent of whether the UI is currently bound to it.
    private val _isTrackingActive = MutableStateFlow(false)
    val isTrackingActive = _isTrackingActive.asStateFlow()

    fun setTrackingActive(active: Boolean) {
        _isTrackingActive.value = active
    }

    // Cleared in unbindService()/onCleared(), so this never outlives the ViewModel's binding.
    @SuppressLint("StaticFieldLeak")
    private var telemetryService: TelemetryService? = null
    
    // Geçmiş veriler
    fun getLatestSessionRecords(context: Context) =
        AppDatabase.getDatabase(context).telemetryDao().getLatestSessionRecords()

    private val _fuelLevelPct = MutableStateFlow<Int?>(null)
    val fuelLevelPct = _fuelLevelPct.asStateFlow()

    // Km remaining until the next service interval (SERVICE_INTERVAL_KM), based on
    // lifetime distance across all sessions. No dedicated "last serviced at" tracking
    // exists yet, so this assumes service happens every SERVICE_INTERVAL_KM exactly.
    private val _serviceRemainingKm = MutableStateFlow<Int?>(null)
    val serviceRemainingKm = _serviceRemainingKm.asStateFlow()

    // Estimated range = tank capacity x current fuel level x fuel economy. Economy is derived
    // from real ride history (distance/fuel per completed session) when there's enough of it;
    // otherwise falls back to the manufacturer-quoted figure so the home screen doesn't have to
    // show nothing on a fresh install.
    private val _fuelRangeKm = MutableStateFlow<Int?>(null)
    val fuelRangeKm = _fuelRangeKm.asStateFlow()

    private val _todayDistanceKm = MutableStateFlow<Float?>(null)
    val todayDistanceKm = _todayDistanceKm.asStateFlow()

    private val _todayDurationLabel = MutableStateFlow<String?>(null)
    val todayDurationLabel = _todayDurationLabel.asStateFlow()

    private val _todayAvgSpeedKmh = MutableStateFlow<Int?>(null)
    val todayAvgSpeedKmh = _todayAvgSpeedKmh.asStateFlow()

    fun fetchDashboardSummary(context: Context) {
        viewModelScope.launch {
            val dao = AppDatabase.getDatabase(context).telemetryDao()
            val fuelPct = dao.getLastRecord()?.fuelLevel
            _fuelLevelPct.value = fuelPct

            val totalKm = dao.getTotalDistanceKm() ?: 0f
            val remaining = SERVICE_INTERVAL_KM - (totalKm % SERVICE_INTERVAL_KM)
            _serviceRemainingKm.value = remaining.toInt()

            val allSessions = dao.getAllSessions().first()

            val economyKmPerLiter = estimateFuelEconomyKmPerLiter(allSessions)
            _fuelRangeKm.value = fuelPct?.let { (TANK_CAPACITY_LITERS * (it / 100f) * economyKmPerLiter).roundToInt() }

            val todayStart = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val todaySessions = allSessions.filter { it.startTime >= todayStart && it.endTime != null }
            val todayDistance = todaySessions.sumOf { it.totalDistanceGpsKm.toDouble() }.toFloat()
            val todayDurationMs = todaySessions.sumOf { it.endTime!! - it.startTime }
            _todayDistanceKm.value = todayDistance
            _todayDurationLabel.value = formatDurationLabel(todayDurationMs)
            _todayAvgSpeedKmh.value = if (todayDurationMs > 0) {
                (todayDistance / (todayDurationMs / 3_600_000f)).roundToInt()
            } else 0
        }
    }

    private fun estimateFuelEconomyKmPerLiter(sessions: List<Session>): Float {
        val usable = sessions.filter { it.totalFuelLiters > 0.5f && it.totalDistanceBikeKm > 1f }
        return if (usable.isNotEmpty()) {
            usable.map { it.totalDistanceBikeKm / it.totalFuelLiters }.average().toFloat()
        } else {
            MANUFACTURER_AVG_KM_PER_LITER
        }
    }

    private fun formatDurationLabel(durationMs: Long): String {
        val totalMinutes = (durationMs / 60_000L).toInt()
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
    }

    fun backupToCloud(context: Context, accessToken: String) {
        viewModelScope.launch {
            _backupStatus.value = context.getString(R.string.backup_started)
            val manager = GoogleDriveManager(context)
            val success = manager.uploadDatabase(accessToken)
            _backupStatus.value = if (success) context.getString(R.string.backup_success) else context.getString(R.string.backup_error)
            delay(2600)
            _backupStatus.value = null
        }
    }

    private val _diagnosticsUploadStatus = MutableStateFlow<String?>(null)
    val diagnosticsUploadStatus = _diagnosticsUploadStatus.asStateFlow()

    // Uploads whatever's currently in the diagnostics dir (diagnostic.log, CAN monitor captures,
    // OBD sweep exports) to a visible Drive folder - see GoogleDriveManager.uploadDiagnostics for
    // why that has to be a different scope/folder than the hidden appDataFolder ride-DB backup
    // uses above. Point of this is a remote handoff after a real-world test, so it deliberately
    // does not clear the local files afterward - they stay shareable/re-uploadable too.
    fun uploadDiagnosticsToCloud(context: Context, accessToken: String) {
        viewModelScope.launch {
            val files = DiagnosticLog.diagnosticsFiles(context)
            if (files.isEmpty()) {
                _diagnosticsUploadStatus.value = context.getString(R.string.diagnostics_upload_empty)
                delay(2600)
                _diagnosticsUploadStatus.value = null
                return@launch
            }
            _diagnosticsUploadStatus.value = context.getString(R.string.diagnostics_upload_started)
            val uploaded = GoogleDriveManager(context).uploadDiagnostics(accessToken, files)
            _diagnosticsUploadStatus.value = if (uploaded > 0) {
                context.getString(R.string.diagnostics_upload_success, uploaded)
            } else {
                context.getString(R.string.diagnostics_upload_error)
            }
            delay(2600)
            _diagnosticsUploadStatus.value = null
        }
    }

    // Null means "not loaded" - either still loading, or the fetch/sign-in failed - which is
    // distinct from a successful fetch that just found zero backups (empty list).
    private val _driveBackups = MutableStateFlow<List<DriveBackupEntry>?>(null)
    val driveBackups = _driveBackups.asStateFlow()

    private val _driveBackupsLoading = MutableStateFlow(false)
    val driveBackupsLoading = _driveBackupsLoading.asStateFlow()

    private val _restoreStatus = MutableStateFlow<String?>(null)
    val restoreStatus = _restoreStatus.asStateFlow()

    // Called the moment the restore dialog opens, before the (async) sign-in even starts, so
    // the dialog shows a loading state immediately rather than briefly flashing "no backups".
    fun setDriveBackupsLoading() {
        _driveBackupsLoading.value = true
        _driveBackups.value = null
    }

    fun fetchDriveBackups(context: Context, accessToken: String) {
        viewModelScope.launch {
            _driveBackupsLoading.value = true
            _driveBackups.value = GoogleDriveManager(context).listBackups(accessToken)
            _driveBackupsLoading.value = false
        }
    }

    fun clearDriveBackups() {
        _driveBackups.value = null
        _driveBackupsLoading.value = false
    }

    fun restoreFromDrive(context: Context, accessToken: String, fileId: String, mode: RestoreMode) {
        viewModelScope.launch {
            _restoreStatus.value = context.getString(R.string.restore_started)
            val backupFile = GoogleDriveManager(context).downloadBackup(accessToken, fileId)
            val success = backupFile != null && restoreFromBackupFile(context, backupFile, mode)
            _restoreStatus.value = if (success) context.getString(R.string.restore_success) else context.getString(R.string.restore_error)
            if (success) {
                fetchHistory(context)
                fetchDashboardSummary(context)
            }
            delay(2600)
            _restoreStatus.value = null
        }
    }

    private val _sessions = MutableStateFlow<List<Session>>(emptyList())
    val sessions = _sessions.asStateFlow()

    private var historyCollectJob: Job? = null

    fun fetchHistory(context: Context) {
        // Room's getAllSessions() Flow never completes, so each call would otherwise stack one
        // more permanent collector on top of the last (initial load + again after every restore).
        historyCollectJob?.cancel()
        historyCollectJob = viewModelScope.launch {
            val db = AppDatabase.getDatabase(context)
            db.telemetryDao().getAllSessions().collect {
                _sessions.value = it
                // isTrackingActive mirrors the service only while bound, and freezes at its last
                // value otherwise - correct while a ride keeps recording unbound (see
                // resetServiceState() above), but wrong if the ride actually ended (grace-period
                // timeout) while nobody was bound to catch it. That leaves the service free to
                // stopSelf() once nothing holds it, so a later resync has nothing left to rebind
                // to either. Confirmed on a real device, 2026-08-09: a ride ended by the grace
                // timer while the rider was on Home kept showing "TAKİP AKTİF" through an app
                // resume, since the service was already gone by the time anything tried to
                // rebind. The DB is ground truth regardless of whether the service is still
                // alive, so only ever correct in the false direction here - the newest session's
                // endTime is only non-null once finalizeSession() genuinely ran, so this can never
                // stomp a real in-progress ride to false.
                if (it.firstOrNull()?.endTime != null) {
                    _isTrackingActive.value = false
                }
            }
        }
    }

    fun renameSession(context: Context, session: Session, newName: String) {
        viewModelScope.launch {
            try {
                val db = AppDatabase.getDatabase(context)
                db.telemetryDao().updateSession(session.copy(name = newName))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLog.e("DashboardViewModel", "Rename session failed: ${e.message}", e)
            }
        }
    }

    fun deleteSession(context: Context, session: Session) {
        viewModelScope.launch {
            try {
                val db = AppDatabase.getDatabase(context)
                db.telemetryDao().deleteSession(session)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLog.e("DashboardViewModel", "Delete session failed: ${e.message}", e)
            }
        }
    }

    fun getRecordsForSession(context: Context, sessionId: Long) =
        AppDatabase.getDatabase(context).telemetryDao().getRecordsForSession(sessionId)

    fun getSpeedsForSession(context: Context, sessionId: Long) =
        AppDatabase.getDatabase(context).telemetryDao().getSpeedsForSession(sessionId)

    fun getMaxRpmForSession(context: Context, sessionId: Long) =
        AppDatabase.getDatabase(context).telemetryDao().getMaxRpmForSession(sessionId)

    private val _obdConnected = MutableStateFlow(false)
    val obdConnected = _obdConnected.asStateFlow()

    private val _obdSweepRunning = MutableStateFlow(false)
    val obdSweepRunning = _obdSweepRunning.asStateFlow()

    private val _obdSweepResults = MutableStateFlow<List<ObdSweepEntry>>(emptyList())
    val obdSweepResults = _obdSweepResults.asStateFlow()

    private val _obdSweepProgress = MutableStateFlow(0 to 0)
    val obdSweepProgress = _obdSweepProgress.asStateFlow()

    // The coroutine actually running the sweep, so a user-initiated cancel can stop it mid-run
    // instead of just dismissing the dialog while it keeps probing the bike in the background.
    private var obdSweepJob: Job? = null

    // One-shot error message for a failed connect attempt (e.g. tapped a device and nothing
    // visibly happened) - mirrors the backupStatus pattern below.
    private val _obdConnectError = MutableStateFlow<String?>(null)
    val obdConnectError = _obdConnectError.asStateFlow()

    private val _obdMilOn = MutableStateFlow(false)
    val obdMilOn = _obdMilOn.asStateFlow()

    private val _obdDtcCodes = MutableStateFlow<List<String>>(emptyList())
    val obdDtcCodes = _obdDtcCodes.asStateFlow()

    private val _obdRawData = MutableStateFlow<Map<String, Int>>(emptyMap())
    val obdRawData = _obdRawData.asStateFlow()

    private val _obdPidStatus = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val obdPidStatus = _obdPidStatus.asStateFlow()

    private val _canMonitorRunning = MutableStateFlow(false)
    val canMonitorRunning = _canMonitorRunning.asStateFlow()

    private val _canMonitorFrames = MutableStateFlow<List<String>>(emptyList())
    val canMonitorFrames = _canMonitorFrames.asStateFlow()

    // Fixed for the service's lifetime rather than a flow - the source is chosen once in
    // onCreate() and never swapped, so this only needs re-reading on (re)bind.
    private val _obdSimulated = MutableStateFlow(false)
    val obdSimulated = _obdSimulated.asStateFlow()

    // Max lean this ride, live - not just the value saved to the session at the end.
    private val _maxLeanLeft = MutableStateFlow(0f)
    val maxLeanLeft = _maxLeanLeft.asStateFlow()

    private val _maxLeanRight = MutableStateFlow(0f)
    val maxLeanRight = _maxLeanRight.asStateFlow()

    // Which source (phone or bike) actually produced the current Max L/Max R, so the UI can
    // color-code it the same way live OBD readouts already are.
    private val _maxLeanLeftSource = MutableStateFlow(LeanSource.BIKE)
    val maxLeanLeftSource = _maxLeanLeftSource.asStateFlow()

    private val _maxLeanRightSource = MutableStateFlow(LeanSource.BIKE)
    val maxLeanRightSource = _maxLeanRightSource.asStateFlow()

    // Max G this ride, live - same reasoning as maxLeanLeft/Right above.
    private val _maxGForceLat = MutableStateFlow(0f)
    val maxGForceLat = _maxGForceLat.asStateFlow()

    private val _maxGForceLon = MutableStateFlow(0f)
    val maxGForceLon = _maxGForceLon.asStateFlow()

    // Every collector mirroring a service StateFlow into this ViewModel, managed as one set -
    // the 17 per-flow Job fields this replaces had already let the two cancel/reset paths
    // (onServiceDisconnected and unbindService) drift into resetting different subsets.
    private val serviceMirrorJobs = mutableListOf<Job>()

    private fun <T> mirror(source: StateFlow<T>?, target: MutableStateFlow<T>) {
        source ?: return
        serviceMirrorJobs += viewModelScope.launch { source.collect { target.value = it } }
    }

    private fun cancelServiceMirrors() {
        serviceMirrorJobs.forEach { it.cancel() }
        serviceMirrorJobs.clear()
    }

    // Shared by onServiceDisconnected and unbindService so the two can't diverge. Everything
    // below mirrors state the service keeps living on its own regardless of whether any UI is
    // bound to it - the OBD Bluetooth link, an in-flight sweep/CAN capture, max lean/G, ride
    // tracking - so none of it is reset here; it would just flash to false/empty on the Home
    // screen (unbind on the way there) and jump back the moment the next screen rebinds. Real-
    // world case, 2026-08-09: tapping the Home icon unbinds, and obdConnected resetting here made
    // Home show "OBD Bağlı Değil" seconds after Panel/Bike Info had shown it connected fine.
    private fun resetServiceState() {
        telemetryService = null
        _obdSimulated.value = false
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as TelemetryService.LocalBinder
            val boundService = binder.getService()
            telemetryService = boundService
            _isServiceBound.value = true
            _obdSimulated.value = boundService.obdSimulated

            cancelServiceMirrors()
            // Binding (e.g. just opening Panel or Bike Info) isn't the same as a ride actually
            // being recorded - observe the service's real tracking state instead of assuming
            // true, otherwise Backup/Restore's "don't run mid-ride" guard gets stuck disabled.
            // Collected (not read once) since onStartCommand's flag flip and this bind callback
            // are dispatched independently with no ordering guarantee between them.
            mirror(boundService.isTrackingActive, _isTrackingActive)
            mirror(boundService.obdConnected, _obdConnected)
            mirror(boundService.obdSweepRunning, _obdSweepRunning)
            mirror(boundService.obdSweepResults, _obdSweepResults)
            mirror(boundService.obdSweepProgress, _obdSweepProgress)
            mirror(boundService.obdMilOn, _obdMilOn)
            mirror(boundService.obdDtcCodes, _obdDtcCodes)
            mirror(boundService.obdRawData, _obdRawData)
            mirror(boundService.obdPidStatus, _obdPidStatus)
            mirror(boundService.canMonitorRunning, _canMonitorRunning)
            mirror(boundService.canMonitorFrames, _canMonitorFrames)
            mirror(boundService.maxLeanLeft, _maxLeanLeft)
            mirror(boundService.maxLeanRight, _maxLeanRight)
            mirror(boundService.maxLeanLeftSource, _maxLeanLeftSource)
            mirror(boundService.maxLeanRightSource, _maxLeanRightSource)
            mirror(boundService.maxGForceLat, _maxGForceLat)
            mirror(boundService.maxGForceLon, _maxGForceLon)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            _isServiceBound.value = false
            cancelServiceMirrors()
            resetServiceState()
        }
    }

    fun connectObd(context: Context, address: String) {
        viewModelScope.launch {
            // Tapping Connect from Home (before Panel/Bike Info ever bound the service) used to
            // fail every single time - telemetryService was still null there, so this silently
            // short-circuited to false via the elvis below. Bind (same autoCreate=true path
            // Start Tracking/Panel already use) and wait for onServiceConnected first.
            if (telemetryService == null) {
                bindService(context)
                withTimeoutOrNull(5000) { isServiceBound.first { it } }
            }
            val connected = telemetryService?.connectObd(address) ?: false
            if (!connected) {
                _obdConnectError.value = context.getString(R.string.obd_connect_failed)
                delay(3000)
                _obdConnectError.value = null
            }
        }
    }

    // Same reasoning as runCanMonitor below: save to disk the moment the sweep finishes, not
    // only if the rider remembers to tap Share on the results dialog afterward.
    fun runObdSweep(context: Context) {
        obdSweepJob = viewModelScope.launch {
            telemetryService?.runObdSweep()
            ObdSweepExport.save(context, telemetryService?.obdSweepResults?.value.orEmpty(), "manufacturer_did")
        }
    }

    fun runStandardPidSweep(context: Context) {
        obdSweepJob = viewModelScope.launch {
            telemetryService?.runStandardPidSweep()
            ObdSweepExport.save(context, telemetryService?.obdSweepResults?.value.orEmpty(), "standard_pid")
        }
    }

    // EXPLICITLY RISKY - see BluetoothOBDManager.trySecuritySessionProbe. Manual, one-off only.
    fun runSecuritySessionProbe(context: Context) {
        obdSweepJob = viewModelScope.launch {
            telemetryService?.runSecuritySessionProbe()
            ObdSweepExport.save(context, telemetryService?.obdSweepResults?.value.orEmpty(), "extended_session_probe")
        }
    }

    private var canMonitorJob: Job? = null

    // Saves the capture to disk itself rather than leaving that to the Share button - a real
    // capture (8s-per-gear test, 2026-08-08) was lost when the rider tapped Close instead of
    // Share right after it finished, since saveCanFrames used to only ever run as a side effect
    // of sharing. Now the file exists (and is upload-able via "Upload Diagnostics to Drive")
    // the moment the run completes, whether or not the rider ever opens the share sheet.
    fun runCanMonitor(context: Context, durationSeconds: Int) {
        canMonitorJob?.cancel()
        canMonitorJob = viewModelScope.launch {
            val frames = telemetryService?.runCanMonitor(durationSeconds) ?: emptyList()
            ObdSweepExport.saveCanFrames(context, frames)
        }
    }

    fun cancelObdSweep() {
        obdSweepJob?.cancel()
        obdSweepJob = null
    }

    fun disconnectObd() {
        telemetryService?.disconnectObd()
    }

    fun clearObdDtcs() {
        viewModelScope.launch {
            telemetryService?.clearObdDtcs()
        }
    }

    // autoCreate = false only attaches to an already-running (started) service instead of
    // silently spinning up an inert one that never had onStartCommand (and its sensor loop) run.
    fun bindService(context: Context, autoCreate: Boolean = true) {
        val intent = Intent(context, TelemetryService::class.java)
        val flags = if (autoCreate) Context.BIND_AUTO_CREATE else 0
        context.bindService(intent, connection, flags)
    }

    fun unbindService(context: Context) {
        if (_isServiceBound.value) {
            context.unbindService(connection)
            _isServiceBound.value = false
        }
        cancelServiceMirrors()
        resetServiceState()
    }

    // Servis bağlıyken akışı expose et
    fun getTelemetryFlow() = telemetryService?.currentTelemetry

    fun calibrateLeanAngle() {
        telemetryService?.calibrateLeanAngle()
    }

    override fun onCleared() {
        super.onCleared()
        telemetryService = null
    }

    companion object {
        const val SERVICE_INTERVAL_KM = 6000f

        // Manufacturer spec: 17L tank, ~19 km/L rated economy (~320-350km rated range) - used
        // as the fallback economy figure until enough real ride history exists to derive one.
        private const val TANK_CAPACITY_LITERS = 17f
        private const val MANUFACTURER_AVG_KM_PER_LITER = 19f
    }
}
