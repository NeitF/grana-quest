package com.granaquest.logic

import com.granaquest.data.AppData
import com.granaquest.data.Categories
import com.granaquest.data.Source
import com.granaquest.data.TxnType
import java.time.LocalDate
import kotlin.math.sqrt

data class Achievement(
    val id: String,
    val emoji: String,
    val title: String,
    val description: String,
    val unlocked: Boolean,
    val progress: String? = null,
)

data class Player(
    val xp: Int,
    val level: Int,
    val title: String,
    val levelStartXp: Int,
    val nextLevelXp: Int,
    val streak: Int,
    val goldMonths: Int,
    val goalMonths: Int,
    val achievements: List<Achievement>,
    val reserve: Double,
    val reserveTarget: Double,
    val shieldMonths: Double,
) {
    val levelProgress: Float
        get() = ((xp - levelStartXp).toFloat() / (nextLevelXp - levelStartXp).coerceAtLeast(1)).coerceIn(0f, 1f)
}

object Game {
    const val XP_TXN = 5
    const val XP_FIXED_PAID = 10
    const val XP_GOLD_MONTH = 150
    const val XP_GOAL_MONTH = 200
    const val XP_ACHIEVEMENT = 100

    val titles = listOf(
        "Aprendiz do Cofre", "Contador de Moedas", "Guardião do Orçamento", "Caçador de Gastos",
        "Estrategista", "Investidor em Treino", "Mestre do Cofre", "Magnata em Ascensão", "Lenda Financeira",
    )

    /** XP total necessário para chegar ao nível [level] (nível 1 = 0 XP). */
    fun xpForLevel(level: Int): Int = 50 * level * (level - 1)

    fun levelFor(xp: Int): Int {
        var l = ((1 + sqrt(1 + 4.0 * xp / 50)) / 2).toInt().coerceAtLeast(1)
        while (xpForLevel(l + 1) <= xp) l++
        while (l > 1 && xpForLevel(l) > xp) l--
        return l
    }

    fun titleFor(level: Int): String =
        if (level <= titles.size) titles[level - 1] else "${titles.last()} ★${level - titles.size}"

    fun player(d: AppData, today: LocalDate): Player {
        val current = Budget.monthOf(today)
        val startMonth = if (d.settings.startedAt > 0) Budget.monthOf(d.settings.startedAt) else current
        val months = Budget.monthsBetween(startMonth, current)
        val summaries = months.associateWith { Budget.summary(d, it) }

        var gold = 0
        var goal = 0
        var bestGoalRun = 0
        var run = 0
        for (m in months) {
            val s = summaries.getValue(m)
            val closed = m < current
            if (closed && s.income > 0 && s.allWithinLimits) gold++
            val met = s.income > 0 && s.futureGoalMet
            if (met) goal++
            if (met) { run++; if (run > bestGoalRun) bestGoalRun = run } else if (closed) run = 0
        }

        val reviewed = d.txns.count { !it.needsReview }
        val streak = Budget.streak(d, today)
        val reserve = Budget.reserveBalance(d)
        val essential = Budget.essentialMonthly(d, today)
        val shield = if (essential > 0) reserve / essential else 0.0
        val target = essential * d.settings.emergencyMonths

        val payFirst = d.txns.any {
            it.type == TxnType.EXPENSE && Categories.isFuture(Budget.kindOf(it)) && Budget.dateOf(it.date).dayOfMonth <= 5
        } || d.payments.any { p ->
            val f = d.fixed.firstOrNull { it.id == p.fixedId }
            f != null && Categories.isFuture(Categories.byId(f.categoryId).kind) && Budget.dateOf(p.paidAt).dayOfMonth <= 5
        }
        val billsOnTime = summaries.values.any { it.fixedCount > 0 && it.fixedPaid == it.fixedCount }
        val activeFixed = d.fixed.count { Budget.isActive(it, current) }

        fun a(id: String, emoji: String, title: String, desc: String, ok: Boolean, progress: String? = null) =
            Achievement(id, emoji, title, desc, ok || id in d.achievements, if (ok || id in d.achievements) null else progress)

        val achievements = listOf(
            a("primeiro_passo", "🌱", "Primeiro passo", "Cadastre sua renda mensal.", d.incomes.isNotEmpty()),
            a("mapa", "🗺️", "Mapa do tesouro", "Cadastre 3 gastos fixos.", activeFixed >= 3, "$activeFixed/3"),
            a("radar", "📡", "Radar ligado", "Capture a primeira compra automática do Nubank.",
                d.txns.any { it.source == Source.NUBANK }),
            a("organizado", "🗂️", "Organizado", "Confira 50 transações.", reviewed >= 50, "$reviewed/50"),
            a("contas_em_dia", "✅", "Contas em dia", "Pague todas as contas fixas de um mês.", billsOnTime),
            a("pague_se", "🥇", "Pagou-se primeiro", "Guarde dinheiro para o futuro até o dia 5 do mês.", payFirst),
            a("meta_batida", "🎯", "Meta batida", "Atinja a meta do pote Futuro em um mês.", goal >= 1),
            a("mes_de_ouro", "🏆", "Mês de ouro", "Feche um mês sem estourar nenhum limite.", gold >= 1),
            a("trinca", "🔥", "Trinca", "Bata a meta do Futuro 3 meses seguidos.", bestGoalRun >= 3, "$bestGoalRun/3"),
            a("streak7", "⚡", "Semana disciplinada", "7 dias seguidos dentro do limite diário.", streak >= 7, "$streak/7"),
            a("streak30", "🌋", "Mês invicto", "30 dias seguidos dentro do limite diário.", streak >= 30, "$streak/30"),
            a("escudo1", "🛡️", "Escudo de bronze", "Reserva de emergência = 1 mês de gastos essenciais.",
                shield >= 1, "%.1f/1 mês".format(shield)),
            a("escudo3", "🛡️", "Escudo de prata", "Reserva de emergência = 3 meses de gastos essenciais.",
                shield >= 3, "%.1f/3 meses".format(shield)),
            a("escudo6", "🏰", "Escudo de ouro", "Reserva de emergência = 6 meses de gastos essenciais.",
                shield >= 6, "%.1f/6 meses".format(shield)),
        )

        val xp = reviewed * XP_TXN +
            d.payments.size * XP_FIXED_PAID +
            gold * XP_GOLD_MONTH +
            goal * XP_GOAL_MONTH +
            achievements.count { it.unlocked } * XP_ACHIEVEMENT
        val level = levelFor(xp)
        return Player(
            xp = xp, level = level, title = titleFor(level),
            levelStartXp = xpForLevel(level), nextLevelXp = xpForLevel(level + 1),
            streak = streak, goldMonths = gold, goalMonths = goal, achievements = achievements,
            reserve = reserve, reserveTarget = target, shieldMonths = shield,
        )
    }
}
