package com.illrock.driveplayer.library

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.illrock.driveplayer.IllrockApp
import com.illrock.driveplayer.auth.AuthRequiredException
import com.illrock.driveplayer.util.toUserMessage
import kotlinx.coroutines.CancellationException
import java.io.IOException

/** Background library scan (WorkManager). Progress is published for the UI via setProgress. */
class ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as IllrockApp).container
        val repo = container.library
        val roots = container.favorites.folders.value
        return try {
            val summary = container.scanner.scan(roots) { p ->
                setProgress(
                    workDataOf(
                        KEY_PHASE to p.phase.name,
                        KEY_ROOT to p.rootName,
                        KEY_DONE to p.done,
                        KEY_TOTAL to p.total,
                    )
                )
            }
            repo.recordSuccess(summary)
            Result.success()
        } catch (e: CancellationException) {
            throw e // stopped by the system: WorkManager retries later, finished files are kept
        } catch (e: AuthRequiredException) {
            repo.recordError(e.toUserMessage())
            Result.failure()
        } catch (e: IOException) {
            if (runAttemptCount < 3) Result.retry() else { repo.recordError(e.toUserMessage()); Result.failure() }
        } catch (e: Exception) {
            repo.recordError(e.toUserMessage())
            Result.failure()
        }
    }

    companion object {
        const val KEY_PHASE = "phase"
        const val KEY_ROOT = "root"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
    }
}
