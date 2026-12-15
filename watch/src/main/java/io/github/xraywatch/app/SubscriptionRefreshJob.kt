package io.github.xraywatch.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class SubscriptionRefreshJob : JobService() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + Job())
    private var refresh: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        refresh = scope.launch {
            val retry = try {
                withContext(Dispatchers.IO) {
                    val file = ProfileFile(filesDir)
                    val before = file.read()
                    val url = before.subscription ?: return@withContext false
                    val nodes = SubscriptionClient().download(url)
                    ensureActive()
                    file.update { it.refreshIfUnchanged(before, nodes) }
                    false
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w("XrayWatchRust", "Refresh: ${error.javaClass.simpleName}")
                error is SubscriptionDownloadFailure
            }
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        refresh?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID = 101

        internal fun schedule(context: Context, enabled: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!enabled) {
                scheduler.cancel(JOB_ID)
            } else if (scheduler.getPendingJob(JOB_ID) == null) {
                val job = JobInfo.Builder(JOB_ID, ComponentName(context, SubscriptionRefreshJob::class.java))
                    .setRequiresCharging(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(TimeUnit.HOURS.toMillis(12))
                    .setPersisted(true)
                    .build()
                if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) {
                    Log.w("XrayWatchRust", "Could not schedule charging refresh")
                }
            }
        }
    }
}
