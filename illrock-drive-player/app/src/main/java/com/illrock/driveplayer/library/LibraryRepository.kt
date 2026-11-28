package com.illrock.driveplayer.library

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.illrock.driveplayer.data.FavoriteFolderStore
import com.illrock.driveplayer.data.db.LibraryDao
import com.illrock.driveplayer.data.db.TrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import java.util.concurrent.TimeUnit

data class ScanStatus(
    val running: Boolean = false,
    val queued: Boolean = false,
    val phase: ScanProgress.Phase? = null,
    val rootName: String? = null,
    val done: Int = 0,
    val total: Int = 0,
    val trackCount: Int = 0,
    val lastScanAt: Long = 0L,
    val lastError: String? = null,
) {
    val progressText: String
        get() = when (phase) {
            ScanProgress.Phase.LISTING -> "Mappák bejárása – ${rootName.orEmpty()}: $done mappa, $total szám"
            ScanProgress.Phase.COVERS -> "Mappaborítók – ${rootName.orEmpty()}: $done / $total"
            ScanProgress.Phase.TAGS -> "Címkék olvasása – ${rootName.orEmpty()}: $done / $total"
            null -> if (queued) "Beolvasás indul (internetre vár)…" else "Beolvasás…"
        }
}

/** Owns the library scan schedule/status and exposes library data to the UI. */
class LibraryRepository(
    context: Context,
    val dao: LibraryDao,
    private val favorites: FavoriteFolderStore,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val work = WorkManager.getInstance(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val summary = MutableStateFlow(readSummary())

    /** All library tracks by Drive file id – lets any screen show tags/covers for known files. */
    val tracksById: StateFlow<Map<String, TrackEntity>> = dao.observeAllTracks()
        .map { list -> list.associateBy { it.fileId } }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    val status: Flow<ScanStatus> = combine(
        work.getWorkInfosForUniqueWorkFlow(UNIQUE_NOW),
        dao.observeTrackCount(),
        summary,
    ) { infos, count, sum ->
        val info = infos.firstOrNull { !it.state.isFinished }
        val p = info?.progress
        ScanStatus(
            running = info?.state == WorkInfo.State.RUNNING,
            queued = info?.state == WorkInfo.State.ENQUEUED || info?.state == WorkInfo.State.BLOCKED,
            phase = p?.getString(ScanWorker.KEY_PHASE)?.let { runCatching { ScanProgress.Phase.valueOf(it) }.getOrNull() },
            rootName = p?.getString(ScanWorker.KEY_ROOT),
            done = p?.getInt(ScanWorker.KEY_DONE, 0) ?: 0,
            total = p?.getInt(ScanWorker.KEY_TOTAL, 0) ?: 0,
            trackCount = count,
            lastScanAt = sum.first,
            lastError = sum.second,
        )
    }

    init {
        // Re-scan whenever the set of library folders changes.
        favorites.folders.map { list -> list.map { it.id }.toSet() }
            .distinctUntilChanged()
            .drop(1)
            .onEach { refresh(replace = true) }
            .launchIn(scope)
        schedulePeriodic()
        // First run after installing/updating: build the library right away.
        if (prefs.getLong(KEY_LAST, 0L) == 0L && favorites.folders.value.isNotEmpty()) refresh()
    }

    fun refresh(replace: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<ScanWorker>()
            .setConstraints(networkConstraint)
            .build()
        work.enqueueUniqueWork(UNIQUE_NOW, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    fun cancel() = work.cancelUniqueWork(UNIQUE_NOW)

    private fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<ScanWorker>(1, TimeUnit.DAYS)
            .setConstraints(networkConstraint)
            .build()
        work.enqueueUniquePeriodicWork(UNIQUE_DAILY, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun recordSuccess(s: ScanSummary) {
        prefs.edit().putLong(KEY_LAST, System.currentTimeMillis()).remove(KEY_ERROR).apply()
        summary.value = readSummary()
    }

    fun recordError(message: String) {
        prefs.edit().putString(KEY_ERROR, message).apply()
        summary.value = readSummary()
    }

    private fun readSummary() = prefs.getLong(KEY_LAST, 0L) to prefs.getString(KEY_ERROR, null)

    companion object {
        // Lives in the companion so it exists before any instance init block runs.
        private val networkConstraint = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        private const val UNIQUE_NOW = "library-scan"
        private const val UNIQUE_DAILY = "library-scan-daily"
        private const val KEY_LAST = "lastScan"
        private const val KEY_ERROR = "lastError"
    }
}
