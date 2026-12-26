package com.granaquest.logic

import com.granaquest.data.AppData
import com.granaquest.data.Categories
import com.granaquest.data.FixedMatcher
import com.granaquest.data.Kind
import com.granaquest.data.TxnType
import com.granaquest.data.Wish
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToLong

enum class Fit { CASH, INSTALLMENTS, LATER, NO }

data class WishCheck(
    val fit: Fit,
    val bucketName: String,
    /** Quanto o pote ainda aceita neste mês (negativo = já passou). */
    val freeNow: Double,
    /** Mês da compra: o atual ou, em [Fit.LATER], o primeiro em que cabe. */
    val month: String,
    val installments: Int,
    val perMonth: Double,
    /** O que sobra no pote depois da compra, no mês mais apertado. */
    val left: Double,
    /** Quanto você costuma gastar por mês neste pote, sem fixos nem parcelas. */
    val habit: Double,
) {
    /** Cabe na conta, mas só gastando menos que o costume. */
    val tight: Boolean get() = (fit == Fit.INSTALLMENTS || fit == Fit.LATER) && habit > left + 0.005
}

/** Diz se um desejo cabe no pote da sua categoria: à vista, parcelado, mais para frente ou não. */
object Wishes {
    const val MAX_INSTALLMENTS = 24
    private const val LOOK_AHEAD = 3
    private val parcelaRe = Regex("""(?i)parcela\s+(\d+)\s*/\s*(\d+)""")

    /** Parcelas já assumidas que caem em [month] (depois de [current]), dos tipos [kinds]. */
    fun installmentsDue(d: AppData, current: String, month: String, kinds: Set<Kind>): Double {
        val now = Budget.ym(current)
        val ahead = ChronoUnit.MONTHS.between(now, Budget.ym(month)).toInt()
        return d.txns.asSequence()
            .filter { it.type == TxnType.EXPENSE && it.fixedId == null && Budget.monthOf(it.date) <= current && Budget.kindOf(it) in kinds }
            .mapNotNull { t ->
                val g = parcelaRe.find(t.description)?.groupValues ?: return@mapNotNull null
                val at = g[1].toInt() + ChronoUnit.MONTHS.between(Budget.ym(Budget.monthOf(t.date)), now).toInt()
                Triple("${FixedMatcher.learnKey(t.description)}|${g[2]}|${t.amount.roundToLong()}", g[2].toInt() - at, t.amount)
            }
            .groupBy { it.first }.values.map { g -> g.minBy { it.second } }
            .filter { it.second >= ahead }.sumOf { it.third }
    }

    private fun isParcel(description: String) = parcelaRe.containsMatchIn(description)

    /**
     * Espaço livre em [month] para algo do tipo [kind]. No mês atual, o que resta do limite.
     * Nos próximos, o limite menos fixos e parcelas já assumidas. O total dos potes também precisa
     * comportar, depois de separar o dinheiro dos lembretes.
     */
    fun room(d: AppData, kind: Kind, month: String, today: LocalDate): Double {
        val current = Budget.monthOf(today)
        val s = Budget.summary(d, month)
        val free = s.spendBuckets.associate { b ->
            b.bucket.id to if (month <= current) b.remaining else {
                val fixed = Budget.bucketEntries(d, month, b.bucket.id).filter { it.fixed != null }.sumOf { it.amount }
                b.limit - fixed - installmentsDue(d, current, month, b.bucket.kinds)
            }
        }
        val own = s.spendBuckets.firstOrNull { kind in it.bucket.kinds }?.let { free.getValue(it.bucket.id) } ?: return 0.0
        return Accounts.round2(minOf(own, free.values.sum() - Reminders.reserved(d, month, today)))
    }

    /** Média dos gastos variáveis do pote nos últimos meses fechados; sem histórico, o que já saiu neste mês. */
    fun habit(d: AppData, kind: Kind, today: LocalDate): Double {
        val current = Budget.monthOf(today)
        val start = if (d.settings.startedAt > 0) Budget.monthOf(d.settings.startedAt) else current
        fun variable(m: String): Double {
            val b = Budget.summary(d, m).spendBuckets.firstOrNull { kind in it.bucket.kinds } ?: return 0.0
            return Budget.bucketEntries(d, m, b.bucket.id).filter { it.txn != null && !isParcel(it.label) }.sumOf { it.amount }
        }
        val past = (1L..3L).map { Budget.ym(current).minusMonths(it).toString() }.filter { it >= start }
        return Accounts.round2(max(0.0, if (past.isEmpty()) variable(current) else past.sumOf(::variable) / past.size))
    }

    fun check(d: AppData, w: Wish, today: LocalDate): WishCheck {
        val kind = Categories.byId(w.categoryId).kind
        val current = Budget.monthOf(today)
        val bucket = Budget.summary(d, current).spendBuckets.firstOrNull { kind in it.bucket.kinds }?.bucket?.name ?: "Gastos"
        val most = w.maxInstallments.coerceIn(1, MAX_INSTALLMENTS)
        val months = (0L until most + LOOK_AHEAD).map { Budget.ym(current).plusMonths(it).toString() }
        val rooms = HashMap<Int, Double>()
        fun free(i: Int) = rooms.getOrPut(i) { room(d, kind, months[i], today) }
        val habit = habit(d, kind, today)
        fun per(n: Int) = w.price / n
        fun fits(start: Int, n: Int) = (start until start + n).all { free(it) >= per(n) - 0.005 }
        fun result(fit: Fit, start: Int, n: Int): WishCheck {
            // O mês atual já tem os gastos do dia a dia dentro; o aperto é o dos próximos.
            val span = (start until start + n).filter { it > 0 }.ifEmpty { listOf(start) }
            return WishCheck(fit, bucket, free(0), months[start], n, per(n), Accounts.round2(span.minOf { free(it) } - per(n)), habit)
        }

        if (fits(0, 1)) return result(Fit.CASH, 0, 1)
        (2..most).firstOrNull { fits(0, it) }?.let { return result(Fit.INSTALLMENTS, 0, it) }
        for (start in 1..LOOK_AHEAD) (1..most).firstOrNull { fits(start, it) }?.let { return result(Fit.LATER, start, it) }
        return result(Fit.NO, 0, most)
    }
}

fun AppData.saveWish(w: Wish): AppData =
    copy(wishes = if (wishes.any { it.id == w.id }) wishes.map { if (it.id == w.id) w else it } else wishes + w)

fun AppData.deleteWish(id: String): AppData = copy(wishes = wishes.filter { it.id != id })
