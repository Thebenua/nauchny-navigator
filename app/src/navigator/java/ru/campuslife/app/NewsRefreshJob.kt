package ru.campuslife.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.util.concurrent.Executors

private const val NEWS_REFRESH_JOB = 82419

internal fun scheduleNewsRefresh(context: Context) {
    val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
    if (scheduler.getPendingJob(NEWS_REFRESH_JOB) != null) return
    val job = JobInfo.Builder(NEWS_REFRESH_JOB, ComponentName(context, NewsRefreshJob::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setPeriodic(6 * 60 * 60 * 1000L)
        .build()
    runCatching { scheduler.schedule(job) }
        .onFailure { android.util.Log.w("NewsRefresh", "Не удалось запланировать фоновое обновление", it) }
}

class NewsRefreshJob : JobService() {
    private val worker = Executors.newSingleThreadExecutor()

    override fun onStartJob(params: JobParameters): Boolean {
        worker.execute {
            try { NewsRepository.refresh(applicationContext) }
            catch (error: Exception) { android.util.Log.w("NewsRefresh", "Фоновое обновление не удалось", error) }
            finally { jobFinished(params, false) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }
}
