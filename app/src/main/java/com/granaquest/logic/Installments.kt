package com.granaquest.logic

import com.granaquest.data.AppData
import com.granaquest.data.FixedMatcher
import com.granaquest.data.Source
import com.granaquest.data.Txn
import com.granaquest.data.TxnType
import com.granaquest.data.importTxns
import com.granaquest.nubank.NubankParser
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Uma compra parcelada com parcelas ainda por vir. */
data class Purchase(val name: String, val amount: Double, val left: Int, val last: String, val ids: Set<String>) {
    val total: Double get() = Accounts.round2(amount * left)
}

/**
 * Parcelas do cartão. A fatura traz "Loja - Parcela 3/12"; o app cria as que faltam como lançamentos
 * dos meses seguintes, para nenhum mês começar zerado. Quando a fatura real chega, elas não duplicam.
 */
object Installments {
    private val re = Regex("""(?i)parcela\s+(\d+)\s*/\s*(\d+)""")
    private const val PLAN = "fatura-"
    const val PLAN_NAME = "Outras parcelas do cartão"

    /** (número, total) da parcela; null se não for compra parcelada. */
    fun info(t: Txn): Pair<Int, Int>? = if (t.type != TxnType.EXPENSE) null
        else re.find(t.description)?.groupValues?.let { (it[1].toIntOrNull() ?: return null) to (it[2].toIntOrNull() ?: return null) }

    /** Diferença entre o total que você informou para a fatura e as parcelas que o app conhece. */
    fun isPlan(t: Txn) = t.id.startsWith(PLAN)
    fun planId(month: String) = PLAN + month

    /** Já estava decidido antes do mês: da 2ª parcela em diante. A 1ª é uma escolha do mês. */
    fun committed(t: Txn): Boolean = isPlan(t) || (info(t)?.first ?: 0) >= 2

    private fun monthOf(t: Txn): YearMonth = Budget.ym(Budget.monthOf(t.date))
    private fun startMonth(t: Txn): YearMonth = monthOf(t).minusMonths((info(t)?.first ?: 1) - 1L)

    fun exactName(a: String, b: String) = NubankParser.norm(FixedMatcher.stripParcela(a)) == NubankParser.norm(FixedMatcher.stripParcela(b))

    /** Nomes parecidos: a notificação e a fatura nem sempre escrevem a loja igual. */
    private fun sameName(a: String, b: String): Boolean {
        val x = FixedMatcher.tokens(a).joinToString("")
        val y = FixedMatcher.tokens(b).joinToString("")
        return exactName(a, b) || (x.isNotEmpty() && y.isNotEmpty() && (x.contains(y) || y.contains(x)))
    }

    /** [b] é da mesma compra parcelada que [a]? */
    fun samePurchase(a: Txn, b: Txn): Boolean {
        val x = info(a) ?: return false
        val y = info(b) ?: return false
        return x.second == y.second && abs(a.amount - b.amount) <= 0.05 &&
            abs(ChronoUnit.MONTHS.between(startMonth(a), startMonth(b))) <= 1 && exactName(a.description, b.description)
    }

    /** Compra cancelada: um estorno do mesmo valor e loja logo depois. */
    private fun cancelled(d: AppData, t: Txn) = d.txns.any {
        it.type == TxnType.REFUND && abs(it.amount - t.amount) <= 0.05 && abs(it.date - t.date) <= 45L * 86_400_000L &&
            sameName(it.description.removePrefix("Estorno: "), t.description)
    }

    /** Cria, de [current] em diante, as parcelas que faltam das compras em [from]. */
    fun expand(d: AppData, from: List<Txn>, current: String): List<Txn> {
        val pool = d.txns.filterTo(ArrayList()) { info(it) != null }
        val created = ArrayList<Txn>()
        // Duas compras iguais no mesmo dia são duas: cada uma precisa das suas próprias parcelas.
        val used = HashMap<Int, HashSet<String>>()
        for (t in from.sortedBy { it.date }) {
            val (i, n) = info(t) ?: continue
            if (t.fixedId != null || i >= n || n > 72 || cancelled(d, t)) continue
            val taken = used.getOrPut(i) { HashSet() }
            for (j in i + 1..n) {
                val month = monthOf(t).plusMonths((j - i).toLong())
                val there = pool.filter { it.id !in taken && info(it)!!.first == j && samePurchase(t, it) }
                    .minByOrNull { abs(ChronoUnit.MONTHS.between(month, monthOf(it))) }
                if (there != null) { taken += there.id; continue }
                if (month.toString() < current) continue
                val child = Txn(date = noon(month), amount = t.amount, source = t.source, categoryId = t.categoryId,
                    description = "${FixedMatcher.stripParcela(t.description)} - Parcela $j/$n")
                taken += child.id
                pool += child
                created += child
            }
        }
        return created
    }

    fun noon(m: YearMonth): Long = Budget.startOfDay(m.atDay(1)) + 12 * 3600_000L

    /** Parcelas (e diferença informada) de [month]. */
    fun of(d: AppData, month: String): List<Txn> =
        d.txns.filter { it.fixedId == null && Budget.monthOf(it.date) == month && (isPlan(it) || info(it) != null) }

    /** Compras que ainda têm parcelas depois de [current]. */
    fun open(d: AppData, current: String): List<Purchase> =
        d.txns.filter { it.fixedId == null && Budget.monthOf(it.date) > current && info(it) != null }
            .groupBy { Triple(FixedMatcher.stripParcela(it.description), info(it)!!.second, FixedMatcher.cents(it.amount)) to startMonth(it) }
            .map { (k, v) ->
                Purchase(k.first.first, v.first().amount, v.size, v.maxOf { Budget.monthOf(it.date) }, v.map { it.id }.toSet())
            }.sortedByDescending { it.total }

    /** A parcela [t] já fazia parte do total que você informou em [at]? */
    internal fun knownAt(t: Txn, at: Long): Boolean {
        val i = info(t)?.first ?: return false
        return if (i == 1) t.date <= at else startMonth(t).toString() <= Budget.monthOf(at)
    }

    internal fun planAt(t: Txn): Long = t.raw?.substringAfterLast('|')?.toLongOrNull() ?: 0L
}

/** Parcelas novas que já estavam no total informado saem da diferença, para não contar em dobro. */
private fun AppData.absorbIntoPlans(fresh: List<Txn>): AppData {
    if (txns.none(Installments::isPlan)) return this
    return copy(txns = txns.mapNotNull { p ->
        if (!Installments.isPlan(p)) return@mapNotNull p
        val at = Installments.planAt(p)
        val month = Budget.monthOf(p.date)
        val part = fresh.filter { Budget.monthOf(it.date) == month && Installments.knownAt(it, at) }.sumOf { it.amount }
        val rest = Accounts.round2(p.amount - part)
        if (rest > 0.01) p.copy(amount = rest) else null
    })
}

data class CsvResult(val data: AppData, val added: Int, val installments: Int)

/** Importa a fatura e cria as parcelas dos meses seguintes. */
fun AppData.importCsv(list: List<Txn>, current: String): CsvResult {
    val before = txns.mapTo(HashSet()) { it.id }
    val (d, added) = importTxns(list)
    val fresh = d.txns.filter { it.id !in before && Installments.info(it) != null }
    val children = Installments.expand(d, fresh, current)
    return CsvResult(d.copy(txns = d.txns + children).absorbIntoPlans(fresh + children), added, children.size)
}

/** Uma única vez: cria as próximas parcelas das compras importadas antes desta versão. */
fun AppData.expandOldInstallments(current: String): AppData {
    if (installmentsExpanded) return this
    val children = Installments.expand(this, txns.filter { Installments.info(it) != null }, current)
    return copy(installmentsExpanded = true, txns = txns + children)
}

/** Total que o Nubank mostra para as compras de [month]; a diferença para as parcelas conhecidas vira um lançamento. */
fun AppData.setBillTotal(month: String, total: Double, now: Long): AppData {
    val others = txns.filter { it.id != Installments.planId(month) }
    val old = txns.firstOrNull { it.id == Installments.planId(month) }
    val known = copy(txns = others).let { Installments.of(it, month) }.sumOf { it.amount }
    val rest = Accounts.round2(total - known)
    if (rest <= 0.01) return copy(txns = others)
    return copy(txns = others + Txn(
        id = Installments.planId(month), date = Installments.noon(Budget.ym(month)), amount = rest, description = Installments.PLAN_NAME,
        source = Source.NUBANK, categoryId = old?.categoryId ?: "compras", raw = "Total da fatura informado por você|$now",
    ))
}

fun AppData.dropInstallments(p: Purchase): AppData = copy(txns = txns.filter { it.id !in p.ids })

/** Um mês que ainda não começou: o que já está comprometido e o que sobra. */
data class MonthForecast(
    val month: String,
    val income: Double,
    val fixed: List<BucketEntry>,
    /** Parcelas e outros lançamentos já marcados para o mês. */
    val card: List<BucketEntry>,
    val reminders: Double,
    /** Quanto você costuma gastar por mês fora de fixos e parcelas. */
    val habit: Double,
    val buckets: List<BucketStatus>,
) {
    val fixedTotal: Double get() = fixed.sumOf { it.amount }
    val cardTotal: Double get() = card.sumOf { it.amount }
    val committed: Double get() = fixedTotal + cardTotal + reminders
    val left: Double get() = income - committed
    val expected: Double get() = left - habit
}

object Forecast {
    fun of(d: AppData, month: String, today: LocalDate): MonthForecast {
        val s = Budget.summary(d, month)
        val entries = s.buckets.flatMap { Budget.bucketEntries(d, month, it.bucket.id) }
        val habit = s.spendBuckets.sumOf { b -> b.bucket.kinds.firstOrNull()?.let { Wishes.habit(d, it, today) } ?: 0.0 }
        return MonthForecast(month, s.income, entries.filter { it.fixed != null }.sortedByDescending { it.amount },
            entries.filter { it.fixed == null }.sortedByDescending { it.amount }, Reminders.reserved(d, month, today), habit, s.buckets)
    }

    /** Os próximos meses: pelo menos 6, ou até a última parcela (no máximo 18). */
    fun months(d: AppData, today: LocalDate): List<MonthForecast> {
        val current = Budget.ym(Budget.monthOf(today))
        val last = d.txns.filter { it.fixedId == null && Installments.committed(it) }.maxOfOrNull { Budget.monthOf(it.date) }
        val ahead = last?.let { ChronoUnit.MONTHS.between(current, Budget.ym(it)) } ?: 0L
        return (1L..ahead.coerceIn(6, 18)).map { of(d, current.plusMonths(it).toString(), today) }
    }
}
