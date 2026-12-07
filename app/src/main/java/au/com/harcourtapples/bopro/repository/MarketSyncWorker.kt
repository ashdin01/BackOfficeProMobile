package au.com.harcourtapples.bopro.repository

import android.content.Context
import androidx.work.*
import au.com.harcourtapples.bopro.BoproApplication
import java.util.concurrent.TimeUnit

/** Sends queued market invoices in the background, including with the app closed. */
class MarketSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = (applicationContext as BoproApplication).marketRepo
        if (repo.sync()) WorkManager.getInstance(applicationContext).cancelUniqueWork(PERIODIC)
        return Result.success()
    }

    companion object {
        private const val NOW = "market-sync-now"
        private const val PERIODIC = "market-sync-periodic"

        private val onNetwork = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        /** Try as soon as there is a network, then every 15 minutes until everything is sent. */
        fun schedule(context: Context) {
            val work = WorkManager.getInstance(context)
            work.enqueueUniqueWork(
                NOW, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<MarketSyncWorker>().setConstraints(onNetwork).build()
            )
            work.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<MarketSyncWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(onNetwork).build()
            )
        }
    }
}
