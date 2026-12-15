package nl.theeuwesit.stapje

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import nl.theeuwesit.stapje.data.Repository
import nl.theeuwesit.stapje.model.Settings
import nl.theeuwesit.stapje.model.TimeOfDay
import nl.theeuwesit.stapje.reminder.ReminderController
import nl.theeuwesit.stapje.reminder.ReminderLogic
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nl.theeuwesit.stapje.sync.Cloud
import nl.theeuwesit.stapje.sync.CloudSync
import java.time.ZonedDateTime

class AndroidReminders(
    private val context: Context,
    private val launchPermissionRequest: () -> Unit,
) : ReminderController {

    private val meta = context.getSharedPreferences("stapje_meta", Context.MODE_PRIVATE)
    private var granted by mutableStateOf(isGranted())

    override val permissionGranted: Boolean get() = granted
    override val canRequestPermission: Boolean = true
    override val permissionNote: String? = null
    override val runsOnlyWhileOpen: Boolean = false

    override fun requestPermission() {
        if (Build.VERSION.SDK_INT >= 33 && !meta.getBoolean(KEY_ASKED, false)) {
            meta.edit().putBoolean(KEY_ASKED, true).apply()
            launchPermissionRequest()
        } else {
            // Eerder geweigerd (of Android < 13): open de meldingsinstellingen van de app.
            val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    /** Vraag bij de eerste start één keer om toestemming (Android 13+). */
    fun requestOnFirstStart() {
        if (Build.VERSION.SDK_INT >= 33 && !granted && !meta.getBoolean(KEY_ASKED, false)) requestPermission()
    }

    override fun apply(settings: Settings) = ReminderScheduler.schedule(context, settings)

    override fun showNow(title: String, body: String) = Unit

    override fun refresh() {
        granted = isGranted()
    }

    override fun onTodayCompleted() {
        NotificationManagerCompat.from(context).cancel(Notifications.ID)
    }

    private fun isGranted() = NotificationManagerCompat.from(context).areNotificationsEnabled()

    private companion object {
        const val KEY_ASKED = "notification_permission_asked"
    }
}

object ReminderScheduler {
    private const val RC_DAILY = 1
    private const val RC_SNOOZE = 2
    const val SNOOZE_MINUTES = 60

    /**
     * Plant de eerstvolgende herinnering (van welk dagdeel dan ook). De receiver plant daarna de
     * volgende, zodat er steeds één alarm klaarstaat.
     */
    fun schedule(context: Context, settings: Settings) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(pendingIntent(context, ReminderReceiver.ACTION_DAILY, RC_DAILY, null))
        val next = ReminderLogic.nextReminder(androidNow(), settings) ?: return

        val now = ZonedDateTime.now()
        var at = now.withHour(next.reminder.hour).withMinute(next.reminder.minute).withSecond(0).withNano(0)
        if (next.tomorrow) at = at.plusDays(1)
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            at.toInstant().toEpochMilli(),
            pendingIntent(context, ReminderReceiver.ACTION_DAILY, RC_DAILY, next.time),
        )
    }

    fun snooze(context: Context, time: TimeOfDay) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + SNOOZE_MINUTES * 60_000L,
            pendingIntent(context, ReminderReceiver.ACTION_SNOOZED, RC_SNOOZE, time),
        )
    }

    private fun pendingIntent(context: Context, action: String, requestCode: Int, time: TimeOfDay?): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, ReminderReceiver::class.java).setAction(action).apply {
                if (time != null) putExtra(ReminderReceiver.EXTRA_TIME_OF_DAY, time.name)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Alarmen van vóór de herinneringen per dagdeel hebben geen dagdeel: dat was de middag.
        val time = intent.getStringExtra(EXTRA_TIME_OF_DAY)
            ?.let { name -> TimeOfDay.entries.firstOrNull { it.name == name } }
            ?: TimeOfDay.MIDDAG

        if (intent.action == ACTION_SNOOZE) {
            NotificationManagerCompat.from(context).cancel(Notifications.ID)
            ReminderScheduler.snooze(context, time)
            return
        }
        if (intent.action != ACTION_DAILY && intent.action != ACTION_SNOOZED) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = Repository(SharedPrefsStore(context))
                // Eerst synchroniseren: misschien is dit dagdeel al op de website ingevuld.
                syncQuietly(repo)
                val settings = repo.loadSettings()
                val today = androidToday()
                val entries = repo.loadEntries()
                if (ReminderLogic.needsReminder(today, time, settings, entries)) {
                    Notifications.showReminder(context, time, todayStarted = today.toString() in entries)
                }
                if (intent.action == ACTION_DAILY) ReminderScheduler.schedule(context, settings)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun syncQuietly(repo: Repository) {
        val client = Cloud.client ?: return
        try {
            withTimeoutOrNull(8_000) {
                val status = client.auth.sessionStatus.first {
                    it is SessionStatus.Authenticated || it is SessionStatus.NotAuthenticated
                }
                if (status is SessionStatus.Authenticated) CloudSync.sync(client, repo)
            }
        } catch (_: Exception) {
            // Geen netwerk: dan beslissen we op basis van de lokale gegevens.
        }
    }

    companion object {
        const val ACTION_DAILY = "nl.theeuwesit.stapje.REMINDER_DAILY"
        const val ACTION_SNOOZE = "nl.theeuwesit.stapje.REMINDER_SNOOZE"
        const val ACTION_SNOOZED = "nl.theeuwesit.stapje.REMINDER_SNOOZED"
        const val EXTRA_TIME_OF_DAY = "time_of_day"
    }
}

/** Plant de herinnering opnieuw na een herstart of app-update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReminderScheduler.schedule(context, Repository(SharedPrefsStore(context)).loadSettings())
    }
}

object Notifications {
    const val ID = 1001
    private const val CHANNEL_ID = "dagelijkse_herinnering"

    private fun ensureChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Herinneringen",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = "Herinnering als je een dagdeel van een werkdag nog niet hebt ingevuld" }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission")
    fun showReminder(context: Context, time: TimeOfDay, todayStarted: Boolean) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        ensureChannel(context)

        val openToday = PendingIntent.getActivity(
            context,
            10,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_TODAY, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val snooze = PendingIntent.getBroadcast(
            context,
            11,
            Intent(context, ReminderReceiver::class.java)
                .setAction(ReminderReceiver.ACTION_SNOOZE)
                .putExtra(ReminderReceiver.EXTRA_TIME_OF_DAY, time.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val body = ReminderLogic.body(time, todayStarted)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ReminderLogic.title(time))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openToday)
            .setAutoCancel(true)
            .addAction(0, "Nu invullen", openToday)
            .addAction(0, "Over 1 uur", snooze)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        manager.notify(ID, notification)
    }
}
