package com.daemon.ghostnet.bridge

import android.app.job.JobParameters
import android.app.job.JobService
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Deferred database cleanup only; this job never starts a scan or connects a radio. */
class GhostNetCleanupJob : JobService() {
    private var work: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        work = EngineHolder.get(this).scope.launch {
            try { EngineHolder.get(this@GhostNetCleanupJob).mesh.cleanup() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { jobFinished(params, true); return@launch }
            jobFinished(params, false)
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }
}
