package com.granaquest.nubank

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.granaquest.data.Repository
import com.granaquest.data.ingestNubank

/** Escuta as notificações do app do Nubank e transforma compras/Pix em lançamentos. */
class NubankListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        // Pega notificações que chegaram enquanto o serviço estava parado (duplicatas são ignoradas).
        runCatching { activeNotifications?.forEach { handle(it) } }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        runCatching { handle(sbn) }
    }

    private fun handle(sbn: StatusBarNotification) {
        if (sbn.packageName != NubankParser.PACKAGE) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val key = "${sbn.key}|${(title + text).hashCode()}"
        Repository.get(applicationContext).update { it.ingestNubank(key, title, text, sbn.postTime) }
    }

    companion object {
        fun isEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        fun rebind(context: Context) {
            if (isEnabled(context)) runCatching {
                requestRebind(ComponentName(context, NubankListenerService::class.java))
            }
        }
    }
}
