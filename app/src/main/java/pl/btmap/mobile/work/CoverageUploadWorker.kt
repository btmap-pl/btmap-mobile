package pl.btmap.mobile.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import pl.btmap.mobile.BtmapApp
import java.util.concurrent.TimeUnit

/**
 * Sends queued coverage measurements and, when turned on, finished routes to BTMap at the interval from the settings, over Wi-Fi only
 * unless mobile data is allowed, never on low battery.
 */
class CoverageUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as BtmapApp
        val settings = app.settings.settings.value
        // Android may start the app just for this job, before it has applied the settings.
        app.core.coverage.privacyRadiusM = settings.coveragePrivacyM
        app.core.coverage.exactPlaces = settings.coverageExact == true
        val routesFailed = settings.routeUpload && app.account.isSignedIn &&
            runCatching { app.core.routes.upload(app.account, settings.routeUploadSince, settings.coveragePrivacyM) }.isFailure
        if (settings.coverageConsent != true) return if (routesFailed) Result.retry() else Result.success()
        app.core.coverage.flush()
        val sent = app.core.coverage.upload(settings.apiBaseUrl, app.account.rankingSession)
        app.core.coverageUploaded(sent)
        // Something still queued means the server was unreachable: try again with backoff.
        return if (routesFailed || (app.core.coverage.pending > 0 && sent == 0)) Result.retry() else Result.success()
    }

    companion object {
        private const val NAME = "coverage-upload"
        private const val NOW = "coverage-upload-now"

        /** Sends the queue now, e.g. on start or when the coverage map opens. */
        fun runNow(context: Context, mobileData: Boolean = true) {
            val request = androidx.work.OneTimeWorkRequestBuilder<CoverageUploadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(network(mobileData)).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOW, androidx.work.ExistingWorkPolicy.KEEP, request)
        }

        private fun network(mobileData: Boolean) = if (mobileData) NetworkType.CONNECTED else NetworkType.UNMETERED

        /** WorkManager runs periodic work at most every 15 minutes; shorter intervals come from the running app. */
        fun schedule(context: Context, enabled: Boolean, minutes: Int = 15, mobileData: Boolean = true) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<CoverageUploadWorker>(minutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(network(mobileData)).setRequiresBatteryNotLow(true).build(),
                )
                .build()
            // UPDATE: a changed interval or network choice replaces the scheduled job.
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
