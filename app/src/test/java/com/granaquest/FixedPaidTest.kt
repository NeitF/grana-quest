package com.granaquest

import com.granaquest.data.AppData
import com.granaquest.data.FixAction
import com.granaquest.data.FixedExpense
import com.granaquest.data.IncomeSource
import com.granaquest.data.Settings
import com.granaquest.data.confirmTxn
import com.granaquest.data.ingestNubank
import com.granaquest.data.markFixedPaid
import com.granaquest.data.resolveFixedLink
import com.granaquest.data.unmarkFixedPaid
import com.granaquest.logic.Budget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Pagamento automático dos fixos e vencimento aprendido pela cobrança. */
class FixedPaidTest {
    private val dec = "2026-12"
    private fun at(y: Int, m: Int, d: Int) = Budget.startOfDay(LocalDate.of(y, m, d)) + 12 * 3600_000L
    private lateinit var base: AppData

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        base = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(2026, 12, 1)),
            incomes = listOf(IncomeSource(name = "Salário", amount = 5000.0)),
            fixed = listOf(
                FixedExpense(id = "netflix", name = "Netflix", amount = 20.90, categoryId = "assinaturas", dueDay = 10, startMonth = dec),
                FixedExpense(id = "aula", name = "Aula de violão", amount = 300.0, categoryId = "educacao", dueDay = 10, startMonth = dec),
            ),
        )
    }

    private fun spent(d: AppData) = Budget.summary(d, dec).spendUsed
    private fun netflixCharge(d: AppData, day: Int, value: String = "20,90", key: String = "n") =
        d.ingestNubank(key, "Compra aprovada", "Compra de R$ $value APROVADA em NETFLIX.COM para o cartão com final 1234.", at(2026, 12, day))

    @Test fun chargeMarksPaidAndLearnsDueDay() {
        val d = netflixCharge(base, 17)
        val s = Budget.summary(d, dec)
        assertEquals(1, s.fixedPaid)
        assertEquals(17, d.fixed.first { it.id == "netflix" }.dueDay)
    }

    @Test fun dueDayNotChangedWhileTheAppIsStillAsking() {
        var d = netflixCharge(base, 17, "25,90")
        assertEquals(10, d.fixed.first { it.id == "netflix" }.dueDay)
        d = d.resolveFixedLink(d.txns.single().id, FixAction.UPDATE_FIXED)
        assertEquals(17, d.fixed.first { it.id == "netflix" }.dueDay)
    }

    @Test fun pixConfirmationLearnsDueDay() {
        var d = base.ingestNubank("p", "Transferência enviada", "Você enviou uma transferência de R$ 300,00 para FULANO.", at(2026, 12, 5))
        d = d.confirmTxn(d.txns.single().id)
        assertEquals(5, d.fixed.first { it.id == "aula" }.dueDay)
    }

    @Test fun uncheckAndCheckAgainRelinksTheCharge() {
        val linked = netflixCharge(base, 17)
        val total = spent(linked)
        val f = linked.fixed.first { it.id == "netflix" }
        val unchecked = linked.unmarkFixedPaid(f, dec)
        assertEquals(0, Budget.summary(unchecked, dec).fixedPaid)
        val rechecked = unchecked.markFixedPaid(f, dec)
        assertEquals(1, Budget.summary(rechecked, dec).fixedPaid)
        assertEquals("netflix", rechecked.txns.single().fixedId)
        assertNull(rechecked.txns.single().linkNote)
        assertEquals(total, spent(rechecked), 0.001)
    }

    @Test fun manualCheckWithoutChargeStillWorks() {
        val d = base.markFixedPaid(base.fixed.first { it.id == "netflix" }, dec)
        assertEquals(1, Budget.summary(d, dec).fixedPaid)
        assertEquals(spent(base), spent(d), 0.001)
    }
}
