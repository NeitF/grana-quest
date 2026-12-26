package com.granaquest.nubank

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import com.granaquest.data.Repository
import com.granaquest.data.ingestNubank
import com.granaquest.notify.ReminderNotifier

/** Escuta as notificações do app do Nubank e transforma compras/Pix em lançamentos. */
class NubankListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        connected = true
        // Pega notificações que chegaram enquanto o serviço estava parado (duplicatas são ignoradas).
        runCatching { activeNotifications?.forEach { handle(it) } }
    }

    override fun onListenerDisconnected() {
        connected = false
        // O sistema (HyperOS em especial) às vezes solta a escuta; pede para religar.
        runCatching { requestRebind(ComponentName(this, NubankListenerService::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        connected = true
        runCatching { handle(sbn) }
        // Reforço: se o HyperOS segurar o alarme diário, os lembretes saem por aqui.
        runCatching { ReminderNotifier.check(applicationContext) }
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
        /** true enquanto o Android está de fato entregando notificações para o app (vale para este processo). */
        var connected by mutableStateOf(false)
            private set

        fun isEnabled(context: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        fun rebind(context: Context) {
            if (isEnabled(context)) runCatching {
                requestRebind(ComponentName(context, NubankListenerService::class.java))
            }
        }

        /**
         * Religa a escuta se a permissão está dada mas o Android não está entregando as notificações
         * (acontece depois de atualizar o app ou quando o HyperOS mata o processo).
         * Desligar e ligar o componente força o sistema a conectar de novo.
         */
        fun forceReconnect(context: Context) {
            if (!isEnabled(context)) return
            val app = context.applicationContext
            val cn = ComponentName(app, NubankListenerService::class.java)
            runCatching {
                val pm = app.packageManager
                pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
                pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            }
            runCatching { requestRebind(cn) }
        }

        /** Ao abrir o app: espera o sistema conectar sozinho; se não conectar, força. */
        fun ensureConnected(context: Context) {
            if (!isEnabled(context) || connected) return
            rebind(context)
            val app = context.applicationContext
            Handler(Looper.getMainLooper()).postDelayed({ if (!connected) forceReconnect(app) }, 2_000)
        }
    }
}
