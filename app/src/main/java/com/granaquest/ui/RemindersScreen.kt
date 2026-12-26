package com.granaquest.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.granaquest.ResumeTick
import com.granaquest.data.AppData
import com.granaquest.data.Reminder
import com.granaquest.data.Repository
import com.granaquest.logic.Budget
import com.granaquest.logic.Reminders
import com.granaquest.logic.deleteReminder
import com.granaquest.logic.reminderDone
import com.granaquest.logic.reminderUndone
import com.granaquest.logic.saveReminder
import com.granaquest.notify.ReminderNotifier
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val fullDate = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** Cartão do Início e de Desejos: o que precisa ser resolvido antes de gastar. */
@Composable
fun RemindersCard(data: AppData, today: LocalDate, onClick: () -> Unit) {
    val open = Reminders.open(data, today)
    val urgent = open.any { (_, due) -> !due.isAfter(today.plusDays(7)) }
    SectionCard(
        Modifier.clickable { onClick() },
        container = if (urgent) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        if (open.isEmpty()) {
            Title("🔔 Lembretes")
            val next = data.reminders.mapNotNull { r -> Reminders.next(r, today)?.let { r to it } }.minByOrNull { it.second }
            Muted(next?.let { (r, due) -> "Próximo: ${r.title}, ${due.format(fullDate)}." } ?: "IPVA, IPTU, Imposto de Renda… cadastre para não ser pego de surpresa.")
        } else {
            Title("🔔 Antes de sair gastando")
            open.take(3).forEach { (r, due) ->
                Gap(4)
                Text(r.title, fontWeight = FontWeight.SemiBold)
                Muted("${due.format(fullDate)} · ${Reminders.whenText(due, today)}" + (r.amount?.let { " · ${money(it)}" } ?: ""))
            }
            if (open.size > 3) Muted("e mais ${open.size - 3}")
            val v = Reminders.reserved(data, Budget.monthOf(today), today)
            if (v > 0) {
                Gap(4)
                Text("Separe ${money(v)} neste mês", color = Gold, fontWeight = FontWeight.SemiBold)
            }
        }
        Gap(4)
        Muted("Toque para ver os lembretes ›")
    }
}

@Composable
fun RemindersScreen(data: AppData, repo: Repository, today: LocalDate, backLabel: String, onBack: () -> Unit) {
    var editing by remember { mutableStateOf<Reminder?>(null) }
    editing?.let { r ->
        ReminderEditor(r, isNew = data.reminders.none { it.id == r.id }, today, onCancel = { editing = null },
            onSave = { n -> repo.update { it.saveReminder(n) }; editing = null },
            onDelete = { repo.update { it.deleteReminder(r.id) }; editing = null })
        return
    }
    BackHandler { onBack() }
    fun blank(title: String, date: LocalDate, lead: Int) =
        Reminder(title = title, date = date.toString(), yearly = true, leadDays = lead, createdAt = System.currentTimeMillis())

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(backLabel) }
            Spacer(Modifier.weight(1f))
            Text("🔔 Lembretes", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        NotificationCard()

        val (alive, finished) = data.reminders.partition { Reminders.next(it, today) != null }
        if (data.reminders.isEmpty()) Muted("Nenhum lembrete ainda.")
        alive.sortedBy { Reminders.next(it, today) }.forEach { r ->
            val due = Reminders.next(r, today)!!
            val open = Reminders.isOpen(r, today)
            SectionCard(Modifier.clickable { editing = r }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Title(r.title, Modifier.weight(1f))
                    if (due.isBefore(today)) Pill("ATRASADO", Bad) else if (open) Pill("ATENÇÃO", Warn)
                }
                Text("${due.format(fullDate)} · ${Reminders.whenText(due, today)}" + if (r.yearly) " · todo ano" else "")
                r.amount?.let { v ->
                    val share = Reminders.share(r, Budget.monthOf(today), today)
                    Muted("Valor: ${money(v)}" + if (share > 0 && share < v) " · separe ${money(share)} neste mês" else "")
                }
                if (r.note.isNotBlank()) Muted(r.note)
                Gap(6)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (open) Button(onClick = { repo.update { it.reminderDone(r.id, today) } }) { Text("✓ Resolvido") }
                    val done = r.doneUntil?.let(LocalDate::parse)
                    if (done != null && done.isAfter(today.minusDays(60))) {
                        TextButton(onClick = { repo.update { it.reminderUndone(r.id) } }) { Text("Desfazer ${done.format(fullDate)}") }
                    }
                }
            }
        }
        Button(onClick = { editing = blank("", today.plusMonths(1), 30).copy(yearly = false) }) { Text("+ Novo lembrete") }

        SectionCard {
            Title("Sugestões")
            Muted("As datas mudam conforme o estado, a cidade e a placa. Ajuste antes de salvar.")
            FlowRowCompat {
                listOf(
                    "IPVA" to blank("IPVA", Reminders.upcoming(1, 10, today), 60),
                    "IPTU" to blank("IPTU", Reminders.upcoming(2, 10, today), 60),
                    "Seguro anual" to blank("Renovar seguro", Reminders.upcoming(6, 10, today), 30),
                    "Matrícula e material" to blank("Matrícula e material", Reminders.upcoming(1, 15, today), 60),
                    "Imposto de Renda" to Reminders.incomeTax(today, System.currentTimeMillis()),
                ).filter { (_, r) -> data.reminders.none { it.title == r.title } }
                    .forEach { (label, r) -> FilterChip(selected = false, onClick = { editing = r }, label = { Text(label) }) }
            }
        }
        if (finished.isNotEmpty()) SectionCard {
            Title("Concluídos")
            finished.forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Muted("${r.title} · ${LocalDate.parse(r.date).format(fullDate)}", Modifier.weight(1f))
                    TextButton(onClick = { repo.update { it.deleteReminder(r.id) } }) { Text("Apagar") }
                }
            }
        }
        Gap(8)
    }
}

@Composable
private fun NotificationCard() {
    val context = LocalContext.current
    val tick = ResumeTick.value
    var asked by remember { mutableStateOf(0) }
    val allowed = remember(tick, asked) { ReminderNotifier.allowed(context) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        asked++
        // Negado de vez: o Android não pergunta de novo, só pelos ajustes.
        if (!ok) context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
    if (allowed) return
    SectionCard(container = MaterialTheme.colorScheme.primaryContainer) {
        Title("Receber aviso no celular")
        Muted("Sem a permissão, os lembretes só aparecem dentro do app.")
        Gap(6)
        Button(onClick = {
            if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { Text("Ativar notificações") }
    }
}

@Composable
private fun ReminderEditor(
    initial: Reminder, isNew: Boolean, today: LocalDate, onCancel: () -> Unit, onSave: (Reminder) -> Unit, onDelete: () -> Unit,
) {
    BackHandler { onCancel() }
    val context = LocalContext.current
    val start = remember { Reminders.next(initial, today) ?: LocalDate.parse(initial.date) }
    var title by remember { mutableStateOf(initial.title) }
    var date by remember { mutableStateOf(start) }
    var amount by remember { mutableStateOf(initial.amount?.let(::moneyInput).orEmpty()) }
    var yearly by remember { mutableStateOf(initial.yearly) }
    var lead by remember { mutableStateOf(initial.leadDays) }
    var note by remember { mutableStateOf(initial.note) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(if (isNew) "🔔 Novo lembrete" else "🔔 Editar lembrete", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        OutlinedTextField(title, { title = it }, label = { Text("O que é") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedButton(onClick = { pickDate(context, date) { date = it } }) { Text("📅 Prazo: ${date.format(fullDate)}") }
        MoneyField(amount, { amount = it }, "Valor (se souber)")
        Muted("Com valor, o app separa um pouco por mês e desconta do que você pode gastar.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Repetir todo ano", Modifier.weight(1f))
            Switch(checked = yearly, onCheckedChange = { yearly = it })
        }
        Text("Começar a avisar", fontWeight = FontWeight.Bold)
        FlowRowCompat {
            (listOf(7, 15, 30, 60, 90, 150) + initial.leadDays).distinct().sorted().forEach { n ->
                FilterChip(selected = lead == n, onClick = { lead = n }, label = { Text("$n dias antes") })
            }
        }
        OutlinedTextField(note, { note = it }, label = { Text("Observação") }, modifier = Modifier.fillMaxWidth())
        val v = parseMoney(amount)
        Button(enabled = title.isNotBlank() && (amount.isBlank() || v != null), modifier = Modifier.fillMaxWidth(), onClick = {
            val moved = date != start
            onSave(initial.copy(title = title.trim(), amount = v?.takeIf { it > 0 }, yearly = yearly, leadDays = lead, note = note.trim(),
                date = if (moved) date.toString() else initial.date, doneUntil = if (moved) null else initial.doneUntil,
                notified = if (moved) null else initial.notified))
        }) { Text("Salvar lembrete") }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancelar") }
        if (!isNew) TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) { Text("Excluir lembrete", color = Bad) }
    }
}
