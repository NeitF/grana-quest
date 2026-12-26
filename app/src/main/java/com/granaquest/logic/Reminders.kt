package com.granaquest.logic

import com.granaquest.data.AppData
import com.granaquest.data.Reminder
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Obrigações com data (IR, IPVA, IPTU…): avisam antes e separam o dinheiro antes dos gastos. */
object Reminders {
    /** Depois do prazo, o lembrete continua como atrasado por este tempo. */
    private const val OVERDUE_DAYS = 30L

    /** Próxima data ainda não resolvida; null = lembrete único já feito ou vencido há muito tempo. */
    fun next(r: Reminder, today: LocalDate): LocalDate? {
        val first = LocalDate.parse(r.date)
        val done = r.doneUntil?.let(LocalDate::parse)
        val dates = if (r.yearly) (0L..60L).asSequence().map { first.plusYears(it) } else sequenceOf(first)
        return dates.firstOrNull { (done == null || it.isAfter(done)) && !it.isBefore(today.minusDays(OVERDUE_DAYS)) }
    }

    fun isOpen(r: Reminder, today: LocalDate): Boolean =
        next(r, today)?.let { !today.isBefore(it.minusDays(r.leadDays.toLong())) } == true

    /** Lembretes que já pedem atenção, do mais urgente ao mais distante. */
    fun open(d: AppData, today: LocalDate): List<Pair<Reminder, LocalDate>> =
        d.reminders.filter { isOpen(it, today) }.map { it to next(it, today)!! }.sortedBy { it.second }

    /** Quanto separar em [month]: o valor dividido pelos meses entre o início do aviso e o prazo. */
    fun share(r: Reminder, month: String, today: LocalDate): Double {
        val v = r.amount ?: return 0.0
        val due = next(r, today) ?: return 0.0
        val end = Budget.monthOf(due)
        val start = minOf(end, maxOf(Budget.monthOf(due.minusDays(r.leadDays.toLong())), Budget.monthOf(r.createdAt)))
        return if (month in start..end) Accounts.round2(v / Budget.monthsBetween(start, end).size) else 0.0
    }

    fun reserved(d: AppData, month: String, today: LocalDate): Double = d.reminders.sumOf { share(it, month, today) }

    /** Etapa do aviso; cada uma gera uma única notificação. */
    fun stage(due: LocalDate, today: LocalDate): String {
        val left = ChronoUnit.DAYS.between(today, due)
        val s = when {
            left < 0 -> "atrasado"
            left == 0L -> "hoje"
            left == 1L -> "amanha"
            left <= 7 -> "semana"
            left <= 30 -> "mes"
            else -> "aberto"
        }
        return "$due|$s"
    }

    fun toNotify(d: AppData, today: LocalDate): List<Pair<Reminder, LocalDate>> =
        open(d, today).filter { (r, due) -> r.notified != stage(due, today) }

    fun whenText(due: LocalDate, today: LocalDate): String {
        val left = ChronoUnit.DAYS.between(today, due)
        return when {
            left < -1 -> "atrasado há ${-left} dias"
            left == -1L -> "venceu ontem"
            left == 0L -> "é hoje"
            left == 1L -> "é amanhã"
            else -> "faltam $left dias"
        }
    }

    /** Data do ano em curso, ou do próximo se já passou. */
    fun upcoming(month: Int, day: Int, today: LocalDate): LocalDate =
        LocalDate.of(today.year, month, day).let { if (it.isBefore(today)) it.plusYears(1) else it }

    fun incomeTax(today: LocalDate, now: Long) = Reminder(
        title = "Declaração do Imposto de Renda", date = upcoming(5, 28, today).toString(), yearly = true, leadDays = 147, createdAt = now,
        note = "Data estimada: a Receita divulga o prazo em março (em 2026 foi de 23/03 a 29/05). Confirme no site da Receita e ajuste aqui. " +
            "Junte os informes de rendimentos e coloque um valor se espera pagar imposto.",
    )
}

fun AppData.saveReminder(r: Reminder): AppData =
    copy(reminders = if (reminders.any { it.id == r.id }) reminders.map { if (it.id == r.id) r else it } else reminders + r)

fun AppData.deleteReminder(id: String): AppData = copy(reminders = reminders.filter { it.id != id })

fun AppData.reminderDone(id: String, today: LocalDate): AppData =
    copy(reminders = reminders.map { r -> if (r.id == id) r.copy(doneUntil = Reminders.next(r, today)?.toString() ?: r.doneUntil) else r })

fun AppData.reminderUndone(id: String): AppData = copy(reminders = reminders.map { if (it.id == id) it.copy(doneUntil = null) else it })

/** Cria o lembrete do Imposto de Renda uma única vez; se você apagar, ele não volta. */
fun AppData.seedReminders(today: LocalDate, now: Long): AppData =
    if (remindersSeeded || !settings.onboardingDone) this
    else copy(remindersSeeded = true, reminders = reminders + Reminders.incomeTax(today, now))
