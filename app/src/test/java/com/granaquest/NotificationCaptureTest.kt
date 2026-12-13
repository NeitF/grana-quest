package com.granaquest

import com.granaquest.data.AppData
import com.granaquest.data.FixedExpense
import com.granaquest.data.IncomeSource
import com.granaquest.data.Settings
import com.granaquest.data.ingestNubank
import com.granaquest.logic.Budget
import com.granaquest.nubank.NubankParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Segunda cobrança do mesmo lugar de um fixo já pago continua entrando como gasto. */
class NotificationCaptureTest {
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = Budget.startOfDay(LocalDate.of(y, m, d)) + h * 3600_000L
    private val title = "Compra no crédito aprovada"
    private val text = "Compra de R\$ 99,00 APROVADA em EBN *ADOBE para o cartão com final 0121."

    @Before fun setup() { Budget.zone = ZoneId.of("America/Sao_Paulo") }

    @Test fun creditTitleIsParsed() {
        val r = NubankParser.parse(title, text)
        assertTrue(r.toString(), r is NubankParser.Result.Expense)
        r as NubankParser.Result.Expense
        assertEquals(99.0, r.amount, 0.001)
        assertEquals("Ebn *Adobe", r.merchant)
    }

    @Test fun extraChargeFromAPaidFixedStillShowsUp() {
        var d = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(2026, 10, 1)),
            incomes = listOf(IncomeSource(name = "Salário", amount = 5000.0)),
            fixed = listOf(FixedExpense(id = "adobe", name = "Adobe", amount = 55.0, categoryId = "assinaturas", startMonth = "2026-10")),
        )
        d = d.ingestNubank("a", "Compra no crédito aprovada", "Compra de R\$ 55,00 APROVADA em EBN *ADOBE para o cartão com final 0121.", at(2026, 12, 12))
        assertEquals("adobe", d.txns.single().fixedId)
        d = d.ingestNubank("b", title, text, at(2026, 12, 13, 15))
        assertEquals(2, d.txns.size)
        val extra = d.txns.last()
        assertEquals(99.0, extra.amount, 0.001)
        assertNull(extra.fixedId)
        assertTrue(d.nubankLog.first().result.startsWith("gasto de R$"))
    }
}
