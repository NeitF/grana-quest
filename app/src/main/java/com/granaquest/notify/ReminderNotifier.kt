package com.granaquest.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.granaquest.MainActivity
import com.granaquest.R
import com.granaquest.data.Repository
import com.granaquest.logic.Reminders
import com.granaquest.ui.money
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Notificações dos lembretes: uma por etapa (abriu, 30 dias, 7 dias, amanhã, hoje, atrasado). */
object ReminderNotifier {
    private const val CHANNEL = "lembretes"

    fun allowed(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    /** Agenda a verificação diária das 9h (hora aproximada). */
    fun schedule(context: Context) {
        val app = context.applicationContext
        val pi = PendingIntent.getBroadcast(app, 1, Intent(app, ReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val nine = LocalDate.now().atTime(LocalTime.of(9, 0)).let { if (it.isAfter(LocalDateTime.now())) it else it.plusDays(1) }
        app.getSystemService(AlarmManager::class.java)?.setInexactRepeating(
            AlarmManager.RTC_WAKEUP, nine.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), AlarmManager.INTERVAL_DAY, pi)
    }

    @SuppressLint("MissingPermission") // conferido em allowed()
    fun check(context: Context) {
        if (!allowed(context) || LocalTime.now().hour !in 8..21) return
        val repo = Repository.get(context)
        val today = LocalDate.now()
        val list = Reminders.toNotify(repo.data.value, today)
        if (list.isEmpty()) return
        val nm = NotificationManagerCompat.from(context)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Lembretes", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, 2, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        list.forEach { (r, due) ->
            val text = "${due.format(DateTimeFormatter.ofPattern("dd/MM"))}: ${Reminders.whenText(due, today)}." +
                (r.amount?.let { " Reserve ${money(it)} antes de gastar com outras coisas." } ?: " Resolva isso antes de sair gastando.")
            nm.notify(r.id.hashCode(), NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_bell).setContentTitle("🔔 ${r.title}").setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build())
        }
        val stages = list.associate { (r, due) -> r.id to Reminders.stage(due, today) }
        repo.update { d -> d.copy(reminders = d.reminders.map { r -> stages[r.id]?.let { r.copy(notified = it) } ?: r }) }
    }
}

/** Alarme diário e religada do celular (que apaga os alarmes). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runCatching { if (intent.action == Intent.ACTION_BOOT_COMPLETED) ReminderNotifier.schedule(context) }
        runCatching { ReminderNotifier.check(context) }
    }
}
