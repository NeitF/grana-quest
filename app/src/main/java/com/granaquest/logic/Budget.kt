package com.granaquest.logic

import com.granaquest.data.AccountRole
import com.granaquest.data.AppData
import com.granaquest.data.Bucket
import com.granaquest.data.Categories
import com.granaquest.data.FixedExpense
import com.granaquest.data.Kind
import com.granaquest.data.Source
import com.granaquest.data.Strategies
import com.granaquest.data.Strategy
import com.granaquest.data.Txn
import com.granaquest.data.TxnType
import com.granaquest.nubank.NubankParser
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.max

/**
 * [used] é o previsto para o mês: o que já saiu + os fixos que ainda vão ser debitados ([pending]).
 * [spent] é só o que já saiu.
 */
data class BucketStatus(
    val bucket: Bucket,
    val limit: Double,
    val used: Double,
    val pending: Double = 0.0,
    val pendingNames: List<String> = emptyList(),
) {
    val spent: Double get() = used - pending
    val remaining: Double get() = limit - used
    val ratio: Double get() = if (limit <= 0.0) (if (used > 0) 1.0 else 0.0) else used / limit
    val over: Boolean get() = !bucket.isFuture && used > limit + 0.005
    val goalMet: Boolean get() = bucket.isFuture && limit > 0 && used >= limit - 0.005
}

data class MonthSummary(
    val month: String,
    val strategy: Strategy,
    val income: Double,
    val buckets: List<BucketStatus>,
    val pendingReview: Int,
    val fixedTotal: Double,
    val fixedPaid: Int,
    val fixedCount: Int,
    /** Parte dos fixos que cai em potes de gasto (não de futuro). */
    val fixedSpend: Double,
    /** Parcelas de compras de meses anteriores (potes de gasto). */
    val installments: Double = 0.0,
) {
    val spendBuckets: List<BucketStatus> get() = buckets.filter { !it.bucket.isFuture }
    val futureBuckets: List<BucketStatus> get() = buckets.filter { it.bucket.isFuture }
    val spendLimit: Double get() = spendBuckets.sumOf { it.limit }
    val spendUsed: Double get() = spendBuckets.sumOf { it.used }
    val futureTarget: Double get() = futureBuckets.sumOf { it.limit }
    val futureDone: Double get() = futureBuckets.sumOf { it.used }
    val allWithinLimits: Boolean get() = spendBuckets.none { it.over }
    val futureGoalMet: Boolean get() = futureBuckets.isNotEmpty() && futureBuckets.all { it.goalMet }

    /** Fixos que ainda vão ser debitados neste mês. */
    val pendingFixed: Double get() = buckets.sumOf { it.pending }
    /** Quanto da renda sobra no fim do mês, contando gastos, dinheiro guardado e fixos a pagar. */
    val leftover: Double get() = income - buckets.sumOf { it.used }
}

/** Uma linha do detalhe de um pote: um lançamento do mês ou um gasto fixo. */
data class BucketEntry(
    val label: String,
    val categoryId: String,
    /** Quanto pesa no pote (estorno e resgate são negativos). */
    val amount: Double,
    val date: Long?,
    val txn: Txn? = null,
    val fixed: FixedExpense? = null,
    /** Para fixos: já foi pago neste mês? */
    val paid: Boolean = true,
)

object Budget {
    var zone: ZoneId = ZoneId.systemDefault()

    fun dateOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    fun monthOf(ms: Long): String = YearMonth.from(dateOf(ms)).toString()
    fun monthOf(d: LocalDate): String = YearMonth.from(d).toString()
    fun ym(m: String): YearMonth = YearMonth.parse(m)
    fun startOfDay(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()

    fun isActive(f: FixedExpense, m: String) = f.startMonth <= m && (f.endMonth == null || m <= f.endMonth)

    fun kindOf(t: Txn): Kind = Categories.byId(t.categoryId).kind

    /** Quanto o lançamento pesa nos potes: gasto soma, estorno e resgate descontam, entrada não entra. */
    fun signed(t: Txn): Double = when (t.type) {
        TxnType.EXPENSE -> t.amount
        TxnType.REFUND -> -t.amount
        TxnType.INCOME -> 0.0
    }

    fun income(d: AppData, m: String): Double =
        (d.closedIncome[m] ?: d.incomes.sumOf { it.amount }) +
            d.txns.filter { it.type == TxnType.INCOME && !it.needsReview && monthOf(it.date) == m }.sumOf { it.amount }

    fun summary(d: AppData, m: String): MonthSummary {
        val strat = Strategies.resolve(d.settings)
        val inc = income(d, m)
        val used = DoubleArray(strat.buckets.size)
        val pending = DoubleArray(strat.buckets.size)
        val pendingNames = List(strat.buckets.size) { ArrayList<String>() }
        fun add(kind: Kind, v: Double): Int {
            val i = strat.buckets.indexOfFirst { kind in it.kinds }
            if (i >= 0) used[i] += v
            return i
        }
        val monthTx = d.txns.filter { monthOf(it.date) == m }
        monthTx.filter { it.fixedId == null }.forEach { add(kindOf(it), signed(it)) }

        val active = d.fixed.filter { isActive(it, m) }
        var fixedTotal = 0.0
        var fixedSpend = 0.0
        var paid = 0
        for (f in active) {
            val p = d.payments.firstOrNull { it.fixedId == f.id && it.month == m }
            val v = p?.amount ?: f.amount
            fixedTotal += v
            if (p != null) paid++
            val kind = Categories.byId(f.categoryId).kind
            if (!Categories.isFuture(kind)) fixedSpend += v
            val i = add(kind, v)
            if (p == null && i >= 0) {
                pending[i] += v
                pendingNames[i] += f.name
            }
        }
        val buckets = strat.buckets.mapIndexed { i, b ->
            BucketStatus(b, inc * b.percent / 100.0, used[i], pending[i], pendingNames[i])
        }
        return MonthSummary(m, strat, inc, buckets, monthTx.count { it.needsReview }, fixedTotal, paid, active.size, fixedSpend,
            monthTx.filter { it.fixedId == null && Installments.committed(it) && !Categories.isFuture(kindOf(it)) }.sumOf { it.amount })
    }

    /** Tudo o que entrou no pote [bucketId] no mês: a soma de [BucketEntry.amount] é o "usado" do pote. */
    fun bucketEntries(d: AppData, m: String, bucketId: String): List<BucketEntry> {
        val b = Strategies.resolve(d.settings).buckets.firstOrNull { it.id == bucketId } ?: return emptyList()
        val txns = d.txns.filter { monthOf(it.date) == m && it.fixedId == null && signed(it) != 0.0 && kindOf(it) in b.kinds }
            .map { BucketEntry(it.description, it.categoryId, signed(it), it.date, txn = it) }
        val fixed = d.fixed.filter { isActive(it, m) && Categories.byId(it.categoryId).kind in b.kinds }.map { f ->
            val p = d.payments.firstOrNull { it.fixedId == f.id && it.month == m }
            BucketEntry(f.name, f.categoryId, p?.amount ?: f.amount, p?.paidAt, fixed = f, paid = p != null)
        }
        return fixed + txns
    }

    /** Quanto ainda dá para gastar por dia até o fim do mês (contando hoje). */
    fun dailyAllowance(s: MonthSummary, today: LocalDate, reserved: Double = 0.0): Double {
        val daysLeft = today.lengthOfMonth() - today.dayOfMonth + 1
        return max(0.0, s.spendLimit - s.spendUsed - reserved) / daysLeft
    }

    /** Orçamento diário "de base" para gastos variáveis num mês. */
    fun dailyBase(s: MonthSummary): Double =
        (s.spendLimit - s.fixedSpend - s.installments) / ym(s.month).lengthOfMonth()

    internal fun variableByDay(d: AppData): Map<LocalDate, Double> =
        d.txns.asSequence()
            .filter { it.type != TxnType.INCOME && it.fixedId == null && !Installments.committed(it) && !Categories.isFuture(kindOf(it)) }
            .groupBy { dateOf(it.date) }
            .mapValues { (_, v) -> v.sumOf { signed(it) } }

    /** Dias seguidos (até hoje) em que os gastos variáveis ficaram dentro do orçamento diário. */
    fun streak(d: AppData, today: LocalDate): Int {
        if (d.settings.startedAt == 0L) return 0
        val start = dateOf(d.settings.startedAt)
        val spend = variableByDay(d)
        val bases = HashMap<String, Double>()
        var day = today
        var count = 0
        while (!day.isBefore(start) && count < 400) {
            val m = monthOf(day)
            val base = bases.getOrPut(m) { dailyBase(summary(d, m)) }
            if (base <= 0) break
            if ((spend[day] ?: 0.0) <= base + 0.005) count++ else break
            day = day.minusDays(1)
        }
        return count
    }

    private val caixinhaRe = Regex("caixinha|rdb|aplicac|aplicou|guardou|guardad|investiu|resgat")

    /** Guardado ou resgatado numa caixinha do Nubank (e não em outro banco). */
    private fun isCaixinha(t: Txn): Boolean =
        t.source != Source.MANUAL && caixinhaRe.containsMatchIn(NubankParser.norm("${t.description} ${t.raw.orEmpty()}"))

    /**
     * Reserva de emergência. Com contas "zona segura" cadastradas, elas são a reserva, mais as caixinhas do Nubank;
     * o que foi guardado fora das caixinhas só soma depois do último saldo informado, porque antes já está nele.
     * Sem zona segura, vale o saldo inicial de Ajustes + o que foi guardado.
     */
    fun reserveBalance(d: AppData): Double {
        val safe = d.accounts.filter { it.role == AccountRole.SEGURA }
        val since = safe.maxOfOrNull { it.baseAt }
        fun counts(date: Long, t: Txn?) = since == null || date > since || (t != null && isCaixinha(t))
        // Resgates entram negativos.
        val fromTxns = d.txns.filter { it.fixedId == null && kindOf(it) == Kind.RESERVA && counts(it.date, it) }.sumOf { signed(it) }
        val fromFixed = d.payments.filter { p ->
            val f = d.fixed.firstOrNull { it.id == p.fixedId } ?: return@filter false
            Categories.byId(f.categoryId).kind == Kind.RESERVA &&
                counts(p.paidAt, p.txnId?.let { id -> d.txns.firstOrNull { it.id == id } })
        }.sumOf { it.amount }
        val start = if (since == null) d.settings.reserveInitial else safe.sumOf { Accounts.balance(d, it) }
        return max(0.0, start + fromTxns + fromFixed)
    }

    /** Custo essencial mensal estimado: fixos essenciais + média dos variáveis essenciais recentes. */
    fun essentialMonthly(d: AppData, today: LocalDate): Double {
        val cur = YearMonth.from(today)
        val fixedEss = d.fixed.filter { isActive(it, cur.toString()) && Categories.byId(it.categoryId).kind == Kind.ESSENCIAL }
            .sumOf { it.amount }
        val startMonth = if (d.settings.startedAt > 0) YearMonth.from(dateOf(d.settings.startedAt)) else cur
        fun varEss(m: YearMonth) = d.txns.filter {
            it.type == TxnType.EXPENSE && it.fixedId == null && kindOf(it) == Kind.ESSENCIAL && monthOf(it.date) == m.toString()
        }.sumOf { it.amount }
        val past = (1..3).map { cur.minusMonths(it.toLong()) }.filter { !it.isBefore(startMonth) }
        val variable = if (past.isNotEmpty()) past.sumOf { varEss(it) } / past.size else varEss(cur)
        val total = fixedEss + variable
        return if (total > 0) total else income(d, cur.toString()) * 0.5
    }

    fun monthsBetween(from: String, to: String): List<String> {
        val out = ArrayList<String>()
        var m = ym(from)
        val end = ym(to)
        while (!m.isAfter(end) && out.size < 240) {
            out += m.toString()
            m = m.plusMonths(1)
        }
        return out
    }
}
