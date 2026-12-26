package de.rafael.goodsail

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import kotlin.concurrent.thread

/** About once an hour, with a connection: get the newest data, then tell about new warnings and good hours at the home spot. */
class AlertJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean {
        thread { val fresh = try { Store.refresh(this) } catch (_: Exception) { false }; if (fresh) Alerts.check(this); jobFinished(p, false) }
        return true
    }
    override fun onStopJob(p: JobParameters) = false
}

object Alerts {
    private const val JOB = 1
    fun allowed(c: Context) = Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun plan(c: Context) {
        val s = c.getSystemService(JobScheduler::class.java); val wanted = Prefs.home(c) != null && (Prefs.on(c, "tell_warnings") || Prefs.on(c, "tell_good"))
        if (!wanted) return s.cancel(JOB)
        if (s.getPendingJob(JOB) == null) s.schedule(JobInfo.Builder(JOB, ComponentName(c, AlertJob::class.java)).setPeriodic(HOUR).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
    }
    /** What is new since the last look, and what to remember. Without phone parts, so it can be tested. */
    fun fresh(now: Set<String>, told: Set<String>) = (now - told) to (told intersect now) + now
    fun check(c: Context, now: Long = System.currentTimeMillis()) {
        val home = Prefs.home(c) ?: return; val l = Prefs.limits(c)
        if (!allowed(c)) return
        fun told(k: String) = Prefs.get(c, k, "").split("\n").filter { it.isNotEmpty() }.toSet()
        if (Prefs.on(c, "tell_warnings")) {
            // A renewed warning gets a new id: only the kind and its end count.
            val all = Store.warningsAt(c, home).filter { it.to > now }.associateBy { "${it.event}|${it.to}" }; val (new, keep) = fresh(all.keys, told("told_warnings"))
            for (k in new) all.getValue(k).let { show(c, "warnings", k.hashCode(), "${eventName(it.event)}: ${home.name}", "${dayText(it.from)} ${clock(it.from)} ${tr("to", "bis")} ${dayText(it.to)} ${clock(it.to)}", it.text) }
            Prefs.set(c, "told_warnings", keep.joinToString("\n"))
        }
        if (Prefs.on(c, "tell_good")) {
            // One message per day of sailing, even when the hours shift a little.
            val all = windows(Store.hours(c, home, l)).groupBy { dayKey(it.first) }; val (new, _) = fresh(all.keys, told("told_good"))
            if (new.isNotEmpty()) { val lines = new.map { d -> all.getValue(d).let { w -> "${dayText(w[0].first)}, " + w.joinToString(tr(" and ", " und ")) { "${clock(it.first)} ${tr("to", "bis")} ${clock(it.last)}" } } }; show(c, "good", 1, tr("Good to sail: ${home.name}", "Gut zum Segeln: ${home.name}"), lines[0], lines.joinToString("\n")) }
            Prefs.set(c, "told_good", (told("told_good") + all.keys).toList().takeLast(10).joinToString("\n"))
        }
    }
    private fun show(c: Context, channel: String, id: Int, title: String, line: String, long: String) {
        val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("warnings", tr("Official warnings", "Amtliche Warnungen"), NotificationManager.IMPORTANCE_HIGH)); m.createNotificationChannel(NotificationChannel("good", tr("Good sailing windows", "Gute Zeiten zum Segeln"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).putExtra("home", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        m.notify(channel, id, Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_sail).setContentTitle(title).setContentText(line).setStyle(Notification.BigTextStyle().bigText(if (channel == "good") long else "$line\n\n$long")).setContentIntent(open).setAutoCancel(true).build())
    }
}
