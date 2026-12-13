package com.granaquest

import com.granaquest.data.AppData
import com.granaquest.data.FixedExpense
import com.granaquest.data.IncomeSource
import com.granaquest.data.Settings
import com.granaquest.data.ingestNubank
import com.granaquest.logic.Budget
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Usado (já saiu) x previsto (com os fixos que ainda vão cair) e quanto sobra da renda. */
class ProjectionTest {
    private val dec = "2026-12"
    private fun at(d: Int) = Budget.startOfDay(LocalDate.of(2026, 12, d)) + 12 * 3600_000L
    private lateinit var d: AppData

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        d = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(1)),
            incomes = listOf(IncomeSource(name = "Salário", amount = 5000.0)),
            fixed = listOf(
                FixedExpense(id = "nf", name = "Netflix", amount = 20.90, categoryId = "assinaturas", dueDay = 17, startMonth = dec),
                FixedExpense(id = "al", name = "Aluguel", amount = 1500.0, categoryId = "moradia", dueDay = 5, startMonth = dec),
                FixedExpense(id = "ap", name = "Aporte", amount = 500.0, categoryId = "investimento", dueDay = 10, startMonth = dec),
            ),
        )
            .ingestNubank("1", "Compra aprovada", "Compra de R$ 230,00 APROVADA em SUPERMERCADO BOM PRECO para o cartão com final 1234.", at(4))
            .ingestNubank("2", "Compra aprovada", "Compra de R$ 20,90 APROVADA em NETFLIX.COM para o cartão com final 1234.", at(17))
            .ingestNubank("3", "Dinheiro guardado", "Você guardou R$ 300,00 na caixinha Reserva.", at(6))
    }

    @Test fun spentAndPendingPerBucket() {
        val s = Budget.summary(d, dec)
        val ess = s.buckets.first { it.bucket.id == "essenciais" }
        assertEquals(230.0, ess.spent, 0.001)        // só o mercado saiu
        assertEquals(1500.0, ess.pending, 0.001)     // aluguel ainda vai cair
        assertEquals(1730.0, ess.used, 0.001)        // previsto
        assertEquals(listOf("Aluguel"), ess.pendingNames)

        val estilo = s.buckets.first { it.bucket.id == "estilo" }
        assertEquals(20.90, estilo.spent, 0.001)     // Netflix já foi debitada
        assertEquals(0.0, estilo.pending, 0.001)

        val futuro = s.buckets.first { it.bucket.id == "futuro" }
        assertEquals(300.0, futuro.spent, 0.001)
        assertEquals(500.0, futuro.pending, 0.001)
    }

    @Test fun leftoverCountsEverythingIncludingUnpaidFixed() {
        val s = Budget.summary(d, dec)
        assertEquals(2000.0, s.pendingFixed, 0.001)
        // 5000 - (230 + 1500) - 20,90 - (300 + 500)
        assertEquals(2449.10, s.leftover, 0.001)
    }

    @Test fun leftoverNegativeWhenOverIncome() {
        val big = d.ingestNubank("4", "Compra aprovada", "Compra de R$ 3.000,00 APROVADA em LOJA DE TV para o cartão com final 1234.", at(8))
        assertEquals(-550.90, Budget.summary(big, dec).leftover, 0.001)
    }
}
