package com.granaquest

import com.granaquest.data.AppData
import com.granaquest.data.FixedExpense
import com.granaquest.data.IncomeSource
import com.granaquest.data.Settings
import com.granaquest.data.Txn
import com.granaquest.data.TxnType
import com.granaquest.data.confirmTxn
import com.granaquest.data.endFixed
import com.granaquest.data.importTxns
import com.granaquest.data.ingestNubank
import com.granaquest.data.markFixedPaid
import com.granaquest.data.saveTxn
import com.granaquest.data.unmarkFixedPaid
import com.granaquest.logic.Budget
import com.granaquest.logic.Game
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LogicTest {
    private val today = LocalDate.of(2026, 12, 12)
    private fun at(d: LocalDate, hour: Int = 12) = Budget.startOfDay(d) + hour * 3600_000L
    private val month = "2026-12"

    private lateinit var base: AppData

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        base = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(LocalDate.of(2026, 12, 1)), strategyId = "turbo"),
            incomes = listOf(IncomeSource(name = "Salário", amount = 5000.0)),
            fixed = listOf(
                FixedExpense(id = "aluguel", name = "Aluguel", amount = 1500.0, categoryId = "moradia", dueDay = 5, startMonth = month),
                FixedExpense(id = "aporte", name = "Aporte", amount = 1000.0, categoryId = "investimento", dueDay = 5, startMonth = month),
            ),
        )
    }

    @Test fun bucketsFollowStrategy() {
        val d = base.copy(txns = listOf(
            Txn(date = at(today), amount = 300.0, description = "Mercado", categoryId = "mercado"),
            Txn(date = at(today), amount = 200.0, description = "Bar", categoryId = "restaurante"),
        ))
        val s = Budget.summary(d, month)
        val ess = s.buckets.first { it.bucket.id == "essenciais" }
        val est = s.buckets.first { it.bucket.id == "estilo" }
        val fut = s.buckets.first { it.bucket.id == "futuro" }
        assertEquals(2500.0, ess.limit, 0.01)
        assertEquals(1800.0, ess.used, 0.01) // aluguel + mercado
        assertEquals(1000.0, est.limit, 0.01)
        assertEquals(200.0, est.used, 0.01)
        assertEquals(1500.0, fut.limit, 0.01)
        assertEquals(1000.0, fut.used, 0.01) // aporte fixo
        assertFalse(fut.goalMet)
        // 3500 de limite de gasto - 2000 usados = 1500 / 20 dias restantes
        assertEquals(75.0, Budget.dailyAllowance(s, today), 0.01)
    }

    @Test fun nubankPurchaseFlowsIntoBudgetAndAvoidsDuplicates() {
        var d = base.ingestNubank("k1", "Compra aprovada", "Compra de R$ 50,00 APROVADA em IFOOD *IFOOD para o cartão com final 1234.", at(today))
        d = d.ingestNubank("k1", "Compra aprovada", "Compra de R$ 50,00 APROVADA em IFOOD *IFOOD para o cartão com final 1234.", at(today))
        assertEquals(1, d.txns.size)
        val t = d.txns.single()
        assertEquals("restaurante", t.categoryId)
        assertTrue(t.needsReview)
        assertEquals(50.0, Budget.summary(d, month).buckets.first { it.bucket.id == "estilo" }.used, 0.01)
        assertEquals(1, d.nubankLog.size)
    }

    @Test fun incomeOnlyCountsAfterConfirmation() {
        var d = base.ingestNubank("k2", "Transferência recebida", "Você recebeu uma transferência de R$ 300,00 de FULANO.", at(today))
        assertEquals(5000.0, Budget.summary(d, month).income, 0.01)
        d = d.confirmTxn(d.txns.single().id)
        assertEquals(5300.0, Budget.summary(d, month).income, 0.01)
    }

    @Test fun nubankPaymentAutoLinksFixed() {
        val d = base.ingestNubank("k3", "Pix enviado", "Seu Pix de R$ 1.500,00 para IMOBILIARIA XYZ foi enviado com sucesso.", at(today))
        val t = d.txns.single()
        assertEquals("aluguel", t.fixedId)
        assertEquals("moradia", t.categoryId)
        val s = Budget.summary(d, month)
        assertEquals(1, s.fixedPaid)
        // Não conta duas vezes: continua 1500 nos essenciais
        assertEquals(1500.0, s.buckets.first { it.bucket.id == "essenciais" }.used, 0.01)
        // Desmarcar o fixo desfaz o vínculo
        val u = d.unmarkFixedPaid(d.fixed.first { it.id == "aluguel" }, month)
        assertNull(u.txns.single().fixedId)
    }

    @Test fun recategorizingTeachesTheApp() {
        var d = base.ingestNubank("k4", "Transferência enviada", "Você enviou uma transferência de R$ 80,00 para JOSE DIARISTA.", at(today))
        val t = d.txns.single()
        assertEquals("transferencias", t.categoryId)
        d = d.saveTxn(t, t.copy(categoryId = "contas", needsReview = false))
        d = d.ingestNubank("k5", "Transferência enviada", "Você enviou uma transferência de R$ 80,00 para JOSE DIARISTA.", at(today.plusDays(1)))
        assertEquals("contas", d.txns.last().categoryId)
    }

    @Test fun goalMetAndXp() {
        var d = base.markFixedPaid(base.fixed.first { it.id == "aporte" }, month, at(LocalDate.of(2026, 12, 3)))
        d = d.copy(txns = d.txns + Txn(date = at(today), amount = 500.0, description = "Caixinha", categoryId = "reserva"))
        val s = Budget.summary(d, month)
        assertTrue(s.futureGoalMet)
        val p = Game.player(d, today)
        assertTrue(p.achievements.first { it.id == "meta_batida" }.unlocked)
        assertTrue(p.achievements.first { it.id == "pague_se" }.unlocked)
        assertTrue(p.xp >= Game.XP_GOAL_MONTH)
        assertEquals(500.0, p.reserve, 0.01)
    }

    @Test fun streakCountsDaysWithinBudget() {
        // base diária = (3500 - 1500 aluguel) / 31 ≈ 64,5
        val d = base.copy(txns = listOf(
            Txn(date = at(today), amount = 30.0, description = "a", categoryId = "restaurante"),
            Txn(date = at(today.minusDays(1)), amount = 60.0, description = "b", categoryId = "mercado"),
            Txn(date = at(today.minusDays(2)), amount = 200.0, description = "c", categoryId = "compras"),
        ))
        assertEquals(2, Budget.streak(d, today))
    }

    @Test fun removingFixedKeepsHistory() {
        val d = base.copy(fixed = base.fixed.map { it.copy(startMonth = "2026-10") })
        val e = d.endFixed("aluguel", month)
        val f = e.fixed.first { it.id == "aluguel" }
        assertEquals("2026-11", f.endMonth)
        assertTrue(Budget.isActive(f, "2026-11"))
        assertFalse(Budget.isActive(f, month))
        // criado e removido no mesmo mês: some de vez
        assertTrue(base.endFixed("aluguel", month).fixed.none { it.id == "aluguel" })
    }

    @Test fun csvImportSkipsDuplicates() {
        val t = Txn(date = at(today), amount = 42.0, description = "X", categoryId = "outros")
        val d = base.copy(txns = listOf(t))
        val (n, added) = d.importTxns(listOf(t.copy(id = "new"), Txn(date = at(today), amount = 10.0, description = "Y", categoryId = "outros", type = TxnType.EXPENSE)))
        assertEquals(1, added)
        assertEquals(2, n.txns.size)
    }

    @Test fun levels() {
        assertEquals(1, Game.levelFor(0))
        assertEquals(1, Game.levelFor(99))
        assertEquals(2, Game.levelFor(100))
        assertEquals(3, Game.levelFor(300))
        assertEquals(4, Game.levelFor(650))
        assertNotNull(Game.titleFor(20))
    }
}
