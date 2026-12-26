package com.granaquest.logic

import com.granaquest.data.AccountRole
import com.granaquest.data.AppData
import com.granaquest.data.BalanceItem
import com.granaquest.data.BalanceKind
import com.granaquest.data.Categories
import com.granaquest.data.FixedMatcher
import com.granaquest.data.Kind
import com.granaquest.data.Snapshot
import com.granaquest.data.TxnType
import com.granaquest.data.newId
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

enum class Trend { UP, FLAT, DOWN }

/** Comparação de um snapshot com o anterior. */
data class NetChange(val since: String, val amount: Double, val percent: Double?, val trend: Trend)

/** Um mês na linha do tempo: o patrimônio (se houver snapshot) e o controle de gastos (se o app já era usado). */
data class MonthRecord(
    val month: String,
    val snapshot: Snapshot?,
    val change: NetChange?,
    val flow: MonthSummary?,
    val closed: Boolean,
)

/** Linha do formulário. [value] null = o app não tem como saber, você precisa informar. */
data class DraftItem(
    val id: String,
    val name: String,
    val kind: BalanceKind,
    val value: Double?,
    /** Valor no snapshot anterior. */
    val previous: Double? = null,
    val hint: String? = null,
)

/** Balanço patrimonial mês a mês. */
object Balance {
    private val parcelaRe = Regex("""(?i)parcela\s+(\d+)\s*/\s*(\d+)""")

    private fun round2(v: Double) = (v * 100).roundToLong() / 100.0

    fun of(d: AppData, month: String): Snapshot? = d.snapshots.firstOrNull { it.month == month }

    fun previous(d: AppData, month: String): Snapshot? = d.snapshots.filter { it.month < month }.maxByOrNull { it.month }

    fun change(d: AppData, month: String): NetChange? {
        val cur = of(d, month) ?: return null
        val prev = previous(d, month) ?: return null
        val diff = round2(cur.net - prev.net)
        // Variação de até 0,5% (ou R$ 1) é ruído, não avanço nem recuo.
        val noise = max(1.0, abs(prev.net) * 0.005)
        val trend = when {
            diff > noise -> Trend.UP
            diff < -noise -> Trend.DOWN
            else -> Trend.FLAT
        }
        return NetChange(prev.month, diff, if (prev.net > 0) diff / prev.net * 100 else null, trend)
    }

    /** Todos os meses, do mais antigo ao atual. */
    fun history(d: AppData, today: LocalDate): List<MonthRecord> {
        val current = Budget.monthOf(today)
        val start = if (d.settings.startedAt > 0) Budget.monthOf(d.settings.startedAt) else current
        val first = minOf(d.snapshots.minOfOrNull { it.month } ?: start, start, current)
        return Budget.monthsBetween(first, current).map { m ->
            MonthRecord(m, of(d, m), change(d, m), if (m >= start) Budget.summary(d, m) else null, m < current)
        }
    }

    /** Último instante do mês, ou agora se o mês ainda não acabou. */
    fun cutoff(month: String, now: Long): Long =
        min(now, Budget.startOfDay(Budget.ym(month).plusMonths(1).atDay(1)) - 1)

    /** Quanto foi guardado (reserva ou investimento) depois de [after] e até [until]. */
    fun saved(d: AppData, kind: Kind, after: Long, until: Long): Double {
        val loose = d.txns.filter { it.fixedId == null && it.date > after && it.date <= until && Budget.kindOf(it) == kind }
            .sumOf { Budget.signed(it) }
        val fixed = d.payments.filter { p ->
            p.paidAt > after && p.paidAt <= until &&
                d.fixed.firstOrNull { it.id == p.fixedId }?.let { Categories.byId(it.categoryId).kind == kind } == true
        }.sumOf { it.amount }
        return round2(loose + fixed)
    }

    /** Parcelas de compras já feitas que só vencem depois de [month]. */
    fun futureInstallments(d: AppData, month: String): Double {
        val end = Budget.ym(month)
        return d.txns.asSequence()
            .filter { it.type == TxnType.EXPENSE && Budget.monthOf(it.date) <= month }
            .mapNotNull { t ->
                val g = parcelaRe.find(t.description)?.groupValues ?: return@mapNotNull null
                val i = g[1].toInt()
                val n = g[2].toInt()
                // Em que parcela a compra está em [month], mesmo que a fatura mais recente não tenha sido importada.
                val at = i + ChronoUnit.MONTHS.between(Budget.ym(Budget.monthOf(t.date)), end).toInt()
                Triple("${FixedMatcher.learnKey(t.description)}|$n|${t.amount.roundToLong()}", (n - at).coerceAtLeast(0), t.amount)
            }
            .groupBy { it.first }
            .values.sumOf { g -> g.minBy { it.second }.let { it.second * it.third } }
            .let(::round2)
    }

    /**
     * Formulário do snapshot de [month]. Parte do snapshot já salvo no mês ou do anterior,
     * soma o que foi guardado desde então e deixa em branco o que só você sabe.
     */
    fun draft(d: AppData, month: String, now: Long): List<DraftItem> {
        val until = cutoff(month, now)
        val existing = of(d, month)
        val prev = previous(d, month)
        val parcels = futureInstallments(d, month)
        val base = existing ?: prev
        // Saldos da aba Contas só valem para o mês atual: não sabemos quanto havia no fim de um mês passado.
        val cash = if (month == Budget.monthOf(now) && d.accounts.any { it.role != AccountRole.SEGURA })
            max(0.0, Accounts.available(d)) else null
        val cashHint = cash?.let { "Soma da aba Contas, sem a zona segura, que entra na Reserva." }

        // Com zona segura, a reserva de hoje é conhecida; a de um mês passado, não.
        val safe = d.accounts.any { it.role == AccountRole.SEGURA }
        val shield = if (safe && month == Budget.monthOf(now)) round2(Budget.reserveBalance(d)) else null
        val shieldHint = "Zona segura da aba Contas mais as caixinhas do Nubank."

        if (base == null) {
            val reserve = round2(d.settings.reserveInitial + saved(d, Kind.RESERVA, Long.MIN_VALUE, until))
            val invested = saved(d, Kind.INVESTIMENTO, Long.MIN_VALUE, until)
            val calc = "Calculado pelo app. Corrija se o valor real for outro."
            return listOf(
                DraftItem(newId(), "Dinheiro em conta", BalanceKind.CONTA, cash, hint = cashHint),
                DraftItem(newId(), "Reserva de emergência", BalanceKind.RESERVA, if (safe) shield else max(0.0, reserve),
                    hint = if (safe) shieldHint else calc),
                DraftItem(newId(), "Investimentos", BalanceKind.INVESTIMENTO, max(0.0, invested), hint = calc),
                DraftItem(newId(), "Fatura do cartão em aberto", BalanceKind.CARTAO, null),
                DraftItem(newId(), "Parcelas futuras do cartão", BalanceKind.PARCELAS, parcels, hint = calc),
            )
        }

        val added = mapOf(
            BalanceKind.RESERVA to saved(d, Kind.RESERVA, base.takenAt, until),
            BalanceKind.INVESTIMENTO to saved(d, Kind.INVESTIMENTO, base.takenAt, until),
        )
        val pending = added.filterValues { it != 0.0 }.toMutableMap()
        val out = base.items.map { item ->
            val before = prev?.items?.firstOrNull { it.id == item.id }?.value
            val plus = pending.remove(item.kind)
            when {
                existing == null && shield != null && item.kind == BalanceKind.RESERVA && base.items.count { it.kind == BalanceKind.RESERVA } == 1 ->
                    DraftItem(item.id, item.name, item.kind, shield, before, shieldHint)
                plus != null -> DraftItem(item.id, item.name, item.kind, round2(max(0.0, item.value + plus)), before,
                    "Já conta o que você guardou e resgatou desde o último snapshot. Ajuste com o rendimento.")
                existing != null -> DraftItem(item.id, item.name, item.kind, item.value, before)
                item.kind == BalanceKind.CONTA && cash != null && base.items.count { it.kind == BalanceKind.CONTA } == 1 ->
                    DraftItem(item.id, item.name, item.kind, cash, before, cashHint)
                item.kind == BalanceKind.CONTA || item.kind == BalanceKind.CARTAO ->
                    DraftItem(item.id, item.name, item.kind, null, before)
                item.kind == BalanceKind.PARCELAS ->
                    DraftItem(item.id, item.name, item.kind, if (parcels > 0 || item.value == 0.0) parcels else null, before,
                        "Calculado pelas compras parceladas que o app conhece.")
                else -> DraftItem(item.id, item.name, item.kind, item.value, before)
            }
        }.toMutableList()
        pending.filterValues { it > 0 }.forEach { (kind, v) ->
            out += DraftItem(newId(), kind.label, kind, v, hint = "Você guardou isto desde o último snapshot.")
        }
        if (existing == null && parcels > 0 && out.none { it.kind == BalanceKind.PARCELAS }) {
            out += DraftItem(newId(), BalanceKind.PARCELAS.label, BalanceKind.PARCELAS, parcels,
                hint = "Calculado pelas compras parceladas que o app conhece.")
        }
        return out
    }

    /** Mês que está pedindo snapshot: o anterior no começo do mês, o atual na última semana. */
    fun due(d: AppData, today: LocalDate): String? {
        val current = Budget.monthOf(today)
        val last = Budget.ym(current).minusMonths(1).toString()
        val started = if (d.settings.startedAt > 0) Budget.monthOf(d.settings.startedAt) else current
        return when {
            today.dayOfMonth <= 10 && last >= started && of(d, last) == null -> last
            today.dayOfMonth > today.lengthOfMonth() - 7 && of(d, current) == null -> current
            else -> null
        }
    }
}

fun AppData.saveSnapshot(month: String, items: List<BalanceItem>, now: Long): AppData {
    val s = Snapshot(month, Balance.cutoff(month, now), items)
    return copy(snapshots = (snapshots.filter { it.month != month } + s).sortedBy { it.month })
}

fun AppData.deleteSnapshot(month: String): AppData = copy(snapshots = snapshots.filter { it.month != month })

/** Congela a renda dos meses que já terminaram, uma única vez por mês. */
fun AppData.closeMonths(current: String): AppData {
    if (!settings.onboardingDone || incomes.isEmpty() || settings.startedAt <= 0) return this
    val live = incomes.sumOf { it.amount }
    val missing = Budget.monthsBetween(Budget.monthOf(settings.startedAt), current).filter { it < current && it !in closedIncome }
    return if (missing.isEmpty()) this else copy(closedIncome = closedIncome + missing.associateWith { live })
}
