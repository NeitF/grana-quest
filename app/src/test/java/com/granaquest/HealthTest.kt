package com.granaquest

import com.granaquest.data.AppData
import com.granaquest.data.FixedExpense
import com.granaquest.data.IncomeSource
import com.granaquest.data.Settings
import com.granaquest.data.Txn
import com.granaquest.logic.Budget
import com.granaquest.logic.HealthLevel
import com.granaquest.logic.HealthPart
import com.granaquest.logic.Healths
import com.granaquest.ui.healthLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Renda 5000 na estratégia 50/20/30: essenciais 2500, estilo 1000, futuro 1500. */
class HealthTest {
    private lateinit var base: AppData
    private val later = LocalDate.of(2026, 12, 20)
    private fun at(m: Int, d: Int) = Budget.startOfDay(LocalDate.of(2026, m, d)) + 12 * 3600_000L
    private fun tx(m: Int, d: Int, v: Double, cat: String) = Txn(date = at(m, d), amount = v, description = "x", categoryId = cat)

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        base = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(10, 1), strategyId = "turbo"),
            incomes = listOf(IncomeSource(name = "Salário", amount = 5000.0)),
        )
    }

    private fun nov(vararg t: Txn) = Healths.of(base.copy(txns = t.toList()), "2026-11", later)!!

    @Test fun levelBoundaries() {
        assertEquals(
            listOf("Indisciplinado", "Indisciplinado", "Instável", "Instável", "Mediano", "Mediano", "Disciplinado", "Disciplinado", "Exemplar", "Exemplar"),
            listOf(0, 39, 40, 59, 60, 74, 75, 89, 90, 100).map { HealthLevel.of(it).label },
        )
    }

    @Test fun goodMonthIsExemplary() {
        val h = nov(tx(11, 3, 1500.0, "reserva"), tx(11, 5, 100.0, "mercado"))
        assertEquals(100, h.score)
        assertEquals(HealthLevel.EXEMPLAR, h.level)
        assertNull(h.weakest)
        assertEquals(30, h.days)
        assertFalse(h.partial)
    }

    @Test fun withinLimitsButSavingNothingIsAverage() {
        val h = nov(tx(11, 5, 100.0, "mercado"))
        assertEquals(65, h.score)
        assertEquals(HealthLevel.MEDIANO, h.level)
        assertEquals(HealthPart.GUARDAR, h.weakest)
    }

    @Test fun blowingTheLimitsAndNotSavingIsUndisciplined() {
        // Os dois potes 30% ou mais acima do limite, nada guardado.
        val h = nov(tx(11, 5, 3300.0, "mercado"), tx(11, 6, 1400.0, "lazer"))
        assertEquals(HealthLevel.INDISCIPLINADO, h.level)
        assertFalse(h.overspent)
        assertEquals(28, h.daysOk)
    }

    @Test fun spendingMoreThanIncomeCapsTheScore() {
        val h = nov(tx(11, 3, 1500.0, "reserva"), tx(11, 5, 5200.0, "mercado"))
        assertTrue(h.overspent)
        assertEquals(Healths.OVERSPENT_CAP, h.score)
        assertEquals(HealthLevel.INDISCIPLINADO, h.level)
    }

    @Test fun unpaidSavingDoesNotCountAfterTheMonthCloses() {
        val d = base.copy(
            fixed = listOf(FixedExpense(name = "Aporte", amount = 1500.0, categoryId = "investimento", startMonth = "2026-10")),
            txns = listOf(tx(11, 5, 50.0, "mercado"), tx(12, 5, 50.0, "mercado")),
        )
        fun saving(m: String) = Healths.of(d, m, later)!!.parts.first { it.part == HealthPart.GUARDAR }.points
        assertEquals(0, saving("2026-11"))
        assertEquals(35, saving("2026-12"))
    }

    @Test fun currentMonthIsMeasuredByPace() {
        // Dia 10 de 31: 2000 de essenciais cabe no mês, mas está muito acima do ritmo.
        val fast = base.copy(txns = listOf(tx(12, 5, 2000.0, "mercado")))
        val day10 = Healths.of(fast, "2026-12", LocalDate.of(2026, 12, 10))!!
        val day31 = Healths.of(fast, "2026-12", LocalDate.of(2026, 12, 31))!!
        assertTrue(day10.partial)
        assertTrue(day10.score < day31.score)
        assertEquals(45, day31.parts.first { it.part == HealthPart.LIMITES }.points)
        // Aluguel fixo não é "gastar rápido demais".
        val rent = base.copy(
            fixed = listOf(FixedExpense(name = "Aluguel", amount = 2000.0, categoryId = "moradia", startMonth = "2026-10")),
            txns = listOf(tx(12, 5, 50.0, "mercado")),
        )
        assertEquals(45, Healths.of(rent, "2026-12", LocalDate.of(2026, 12, 10))!!.parts.first { it.part == HealthPart.LIMITES }.points)
    }

    @Test fun criteriaAreExplainedWithTheNumbers() {
        val closed = nov(tx(11, 3, 600.0, "reserva"), tx(11, 5, 2000.0, "mercado"), tx(11, 6, 1300.0, "lazer"))
        assertEquals(listOf("✅ Essenciais: R$ 2.000,00 de R$ 2.500,00", "❌ Estilo de vida: R$ 1.300,00 de R$ 1.000,00, passou R$ 300,00 (30%)"),
            healthLines(closed, HealthPart.LIMITES))
        assertEquals(32, closed.parts.first { it.part == HealthPart.LIMITES }.points)
        assertEquals(listOf("⚠️ Guardou R$ 600,00. Meta do mês: R$ 1.500,00 (40%)"), healthLines(closed, HealthPart.GUARDAR))
        assertEquals(listOf("⚠️ 28 de 30 dias com até R$ 116,67 de gastos (sem fixos e parcelas)"), healthLines(closed, HealthPart.CONSTANCIA))

        val now = Healths.of(base.copy(txns = listOf(tx(12, 5, 400.0, "lazer"))), "2026-12", LocalDate.of(2026, 12, 10))!!
        assertEquals("⚠️ Estilo de vida: R$ 400,00, e até hoje cabiam R$ 322,58 (limite do mês: R$ 1.000,00)", healthLines(now, HealthPart.LIMITES)[1])
        assertEquals(listOf("❌ Não guardou nada. Esperado até hoje: R$ 483,87 (meta do mês: R$ 1.500,00)"), healthLines(now, HealthPart.GUARDAR))
    }

    @Test fun notMeasuredWithoutEnoughData() {
        val d = base.copy(txns = listOf(tx(12, 2, 50.0, "mercado")))
        assertNull(Healths.of(d, "2026-12", LocalDate.of(2026, 12, 6)))
        assertNotNull(Healths.of(d, "2026-12", LocalDate.of(2026, 12, 7)))
        assertNull(Healths.of(d, "2026-11", later))
        assertNull(Healths.of(d, "2026-09", later))
        assertNull(Healths.of(d, "2027-01", later))
        assertNull(Healths.of(d.copy(incomes = emptyList()), "2026-12", later))
    }

    @Test fun strategyWithoutSavingGoalStillGoesTo100() {
        val d = base.copy(
            settings = base.settings.copy(strategyId = "custom", customPercents = mapOf("essenciais" to 70, "estilo" to 30, "futuro" to 0)),
            txns = listOf(tx(11, 5, 50.0, "mercado")),
        )
        val h = Healths.of(d, "2026-11", later)!!
        assertEquals(100, h.score)
        assertTrue(h.parts.none { it.part == HealthPart.GUARDAR })
    }
}
