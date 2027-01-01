package app.zaki

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller.SessionParams
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.content.edit
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

fun scheduleUpdates(context: Context) {
    if (BuildConfig.UPDATE_URL.isNotEmpty()) context.getSystemService(JobScheduler::class.java).schedule(
        JobInfo.Builder(1, ComponentName(context, UpdateJob::class.java))
            .setPeriodic(6 * 3600_000L).setPersisted(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setRequiresDeviceIdle(true).build())
}

class UpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "zaki-update") {
            try {
                update()
            } catch (e: Exception) {
                Log.w("zaki", "Update failed (${e.javaClass.simpleName})")
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    private fun update() {
        val version = open("version").use { it.reader().readText().trim().toInt() }
        if (version <= BuildConfig.VERSION_CODE || !packageManager.canRequestPackageInstalls()) return
        val tries = if (settings.getInt("update", 0) == version) settings.getInt("tries", 0) else 0
        if (tries == 3) return
        val installer = packageManager.packageInstaller
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL)
        params.setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
        installer.openSession(installer.createSession(params)).use { session ->
            session.openWrite("zaki", 0, -1).use { out ->
                download("app-${Build.SUPPORTED_ABIS[0]}-release.apk", out)
                session.fsync(out)
            }
            if (getSystemService(PowerManager::class.java).isInteractive) return session.abandon()
            settings.edit(commit = true) {
                putInt("update", version)
                putInt("tries", tries + 1)
            }
            session.commit(PendingIntent.getBroadcast(this, 0, Intent(this, BootReceiver::class.java),
                PendingIntent.FLAG_MUTABLE).intentSender)
        }
    }

    private fun download(file: String, out: OutputStream) {
        val buffer = ByteArray(1 shl 16)
        var bytesDownloaded = 0L
        var interruptions = 0
        while (true) try {
            open(file, bytesDownloaded).use {
                while (true) {
                    val n = it.read(buffer)
                    if (n < 0) return
                    out.write(buffer, 0, n)
                    bytesDownloaded += n
                }
            }
        } catch (e: IOException) {
            if (++interruptions > 20) throw e
            Thread.sleep(15_000)
        }
    }

    private fun open(file: String, from: Long = 0) =
        (URL("${BuildConfig.UPDATE_URL}/$file").openConnection() as HttpURLConnection).run {
            connectTimeout = 10_000
            readTimeout = 20_000
            if (from > 0) setRequestProperty("Range", "bytes=$from-")
            if (responseCode != if (from > 0) 206 else 200) throw IOException("$file: HTTP $responseCode")
            inputStream
        }
}
