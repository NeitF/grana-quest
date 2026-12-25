package com.granaquest.logic

import com.granaquest.data.AppData
import java.time.LocalDate
import kotlin.math.roundToInt

enum class HealthLevel(val label: String, val emoji: String, val from: Int, val to: Int) {
    INDISCIPLINADO("Indisciplinado", "🚨", 0, 40),
    INSTAVEL("Instável", "🎢", 40, 60),
    MEDIANO("Mediano", "😐", 60, 75),
    DISCIPLINADO("Disciplinado", "💪", 75, 90),
    EXEMPLAR("Exemplar", "🏆", 90, 100);

    companion object {
        fun of(score: Int) = entries.last { score >= it.from }
    }
}

enum class HealthPart(val label: String) {
    LIMITES("Respeitar os limites"),
    GUARDAR("Guardar para o futuro"),
    CONSTANCIA("Dias dentro do orçamento"),
}

/** [points] de [max] pontos. */
data class HealthScore(val part: HealthPart, val points: Int, val max: Int)

data class Health(
    val month: String,
    val score: Int,
    val parts: List<HealthScore>,
    /** Gastou mais do que ganhou: a nota não passa de [Healths.OVERSPENT_CAP]. */
    val overspent: Boolean,
    /** Mês em andamento: mede o ritmo até hoje. */
    val partial: Boolean,
    val daysOk: Int,
    val days: Int,
) {
    val level: HealthLevel get() = HealthLevel.of(score)
    /** Onde mais se perdeu ponto; null se a nota é cheia. */
    val weakest: HealthPart? get() = parts.filter { it.points < it.max }.maxByOrNull { it.max - it.points }?.part
}

/** Medidor de saúde financeira: nota de 0 a 100 para o comportamento em cada mês. */
object Healths {
    /** No mês atual, antes disso qualquer compra distorceria a nota. */
    const val MIN_DAY = 7
    const val OVERSPENT_CAP = 39
    /** Passar 30% do limite zera os pontos daquele pote. */
    private const val ZERO_AT = 0.30

    private val weights = mapOf(HealthPart.LIMITES to 45, HealthPart.GUARDAR to 35, HealthPart.CONSTANCIA to 20)

    /** null = ainda não dá para medir (sem renda, sem lançamentos, mês futuro ou começo do mês). */
    fun of(d: AppData, month: String, today: LocalDate): Health? {
        val current = Budget.monthOf(today)
        if (month > current || d.settings.startedAt <= 0) return null
        val startedOn = Budget.dateOf(d.settings.startedAt)
        if (month < Budget.monthOf(startedOn)) return null
        val partial = month == current
        if (partial && today.dayOfMonth < MIN_DAY) return null
        val s = Budget.summary(d, month)
        if (s.income <= 0 || d.txns.none { Budget.monthOf(it.date) == month }) return null

        val ym = Budget.ym(month)
        val pace = if (partial) today.dayOfMonth.toDouble() / ym.lengthOfMonth() else 1.0
        val ratios = LinkedHashMap<HealthPart, Double>()

        val weight = s.spendBuckets.sumOf { it.bucket.percent }
        if (weight > 0) {
            ratios[HealthPart.LIMITES] = s.spendBuckets.sumOf { b ->
                // Os fixos contam inteiros; só a folga para variáveis acompanha os dias do mês.
                val fixed = Budget.bucketEntries(d, month, b.bucket.id).filter { it.fixed != null }.sumOf { it.amount }
                val allowed = minOf(fixed, b.limit) + maxOf(0.0, b.limit - fixed) * pace
                val ok = when {
                    b.used <= allowed + 0.005 -> 1.0
                    allowed <= 0 -> 0.0
                    else -> (1 - (b.used / allowed - 1) / ZERO_AT).coerceIn(0.0, 1.0)
                }
                ok * b.bucket.percent
            } / weight
        }
        if (s.futureTarget > 0) {
            // Mês fechado: aporte fixo que não foi pago não conta como guardado.
            val done = if (partial) s.futureDone else s.futureBuckets.sumOf { it.spent }
            ratios[HealthPart.GUARDAR] = (done / (s.futureTarget * pace)).coerceIn(0.0, 1.0)
        }

        val first = maxOf(ym.atDay(1), startedOn)
        val last = if (partial) today else ym.atEndOfMonth()
        val spend = Budget.variableByDay(d)
        val base = Budget.dailyBase(s)
        val dates = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList()
        val daysOk = if (base <= 0) 0 else dates.count { (spend[it] ?: 0.0) <= base + 0.005 }
        ratios[HealthPart.CONSTANCIA] = daysOk.toDouble() / dates.size

        // Estratégia sem meta de guardar (ou sem pote de gasto): os outros critérios dividem os 100 pontos.
        val total = ratios.keys.sumOf { weights.getValue(it) }.toDouble()
        val raw = ratios.entries.sumOf { (k, r) -> r * weights.getValue(k) } / total * 100
        val parts = ratios.map { (k, r) ->
            val max = weights.getValue(k) / total * 100
            HealthScore(k, (r * max).roundToInt(), max.roundToInt())
        }
        val overspent = s.spendUsed > s.income + 0.005
        val score = raw.roundToInt().let { if (overspent) minOf(it, OVERSPENT_CAP) else it }
        return Health(month, score, parts, overspent, partial, daysOk, dates.size)
    }
}
