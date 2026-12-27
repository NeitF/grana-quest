package com.granaquest

import com.granaquest.data.AppData
import com.granaquest.data.FixedExpense
import com.granaquest.data.IncomeSource
import com.granaquest.data.Kind
import com.granaquest.data.Settings
import com.granaquest.data.Txn
import com.granaquest.data.TxnType
import com.granaquest.data.Wish
import com.granaquest.data.ingestNubank
import com.granaquest.data.saveTxn
import com.granaquest.logic.Balance
import com.granaquest.logic.Budget
import com.granaquest.logic.Fit
import com.granaquest.logic.Forecast
import com.granaquest.logic.Installments
import com.granaquest.logic.Wishes
import com.granaquest.logic.dropInstallments
import com.granaquest.logic.expandOldInstallments
import com.granaquest.logic.importCsv
import com.granaquest.logic.setBillTotal
import com.granaquest.nubank.CsvImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Renda 5000 em 50/20/30: essenciais 2500, estilo 1000. Dados inventados, no formato da fatura do Nubank. */
class InstallmentsTest {
    private lateinit var base: AppData
    private val today = LocalDate.of(2026, 12, 15)
    private val dec = "2026-12"
    private fun at(y: Int, m: Int, d: Int) = Budget.startOfDay(LocalDate.of(y, m, d)) + 12 * 3600_000L
    private fun csv(vararg lines: String) = CsvImport.parse("date,title,amount\n" + lines.joinToString("\n"), emptyMap())
    private fun AppData.sum(m: String) = Installments.of(this, m).sumOf { it.amount }

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        base = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(2026, 12, 1), strategyId = "turbo"),
            incomes = listOf(IncomeSource(name = "Salário", amount = 5000.0)),
        )
    }

    private val december = arrayOf(
        "2026-12-14,Curso Legal - Parcela 1/3,\"100,00\"",
        "2026-12-10,Padaria,\"30,00\"",
        "2026-12-01,Loja A - Parcela 9/12,\"50,00\"",
        "2026-12-01,Loja A - Parcela 9/12,\"50,00\"",
        "2026-12-01,Loja B - Parcela 2/2,\"70,00\"",
    )

    @Test fun oneBillFillsTheNextMonths() {
        val r = base.importCsv(csv(*december), dec)
        assertEquals(5, r.added)
        assertEquals(2 + 3 + 3, r.installments)                    // duas compras iguais na Loja A são duas
        assertEquals(200.0, r.data.sum("2027-01"), 0.001)
        assertEquals(200.0, r.data.sum("2027-02"), 0.001)
        assertEquals(100.0, r.data.sum("2027-03"), 0.001)
        assertEquals(0.0, r.data.sum("2027-04"), 0.001)
        assertEquals(500.0, Balance.futureInstallments(r.data, dec), 0.001)
        // De novo, nada muda.
        val again = r.data.importCsv(csv(*december), dec)
        assertEquals(0, again.added + again.installments)
        assertEquals(r.data, r.data.expandOldInstallments(dec).copy(installmentsExpanded = false))
    }

    @Test fun nextBillDoesNotDuplicate() {
        val d = base.importCsv(csv(*december), dec).data
        val r = d.importCsv(csv(
            "2027-01-20,Farmacia,\"25,00\"",
            "2027-01-01,Loja A - Parcela 10/12,\"50,00\"",
            "2027-01-01,Curso Legal - Parcela 2/3,\"100,00\"",
            "2027-01-01,Loja A - Parcela 10/12,\"50,00\"",
            "2027-01-01,Outra Loja - Parcela 10/12,\"50,00\"",     // mesmo valor e número, loja nova
        ), "2027-01")
        assertEquals(2, r.added)
        assertEquals(2, r.installments)
        assertEquals(250.0, r.data.sum("2027-01"), 0.001)
        assertEquals(250.0, r.data.sum("2027-02"), 0.001)
    }

    @Test fun oldBillStartsFromTheCurrentMonth() {
        val r = base.importCsv(csv("2026-10-01,Loja A - Parcela 3/6,\"50,00\""), dec)
        assertEquals(listOf("2026-10", "2026-12", "2027-01"), r.data.txns.map { Budget.monthOf(it.date) })
        assertEquals("Loja A - Parcela 6/6", r.data.txns.last().description)
        // A fatura de novembro, importada depois, só acrescenta a parcela que faltava.
        val n = r.data.importCsv(csv("2026-11-01,Loja A - Parcela 4/6,\"50,00\""), dec)
        assertEquals(1, n.added)
        assertEquals(0, n.installments)
    }

    @Test fun cancelledPurchaseHasNoFuture() {
        val r = base.importCsv(csv("2026-12-15,Htm*Curso Online - Parcela 1/12,\"51,40\"",
            "2026-12-21,\"Estorno de \"\"Htm*Curso Online\"\" (Hotmart)\",\"- 51,40\""), dec)
        assertEquals(1, r.data.txns.count { it.type == TxnType.REFUND })
        assertEquals(0, r.installments)
    }

    @Test fun typedTotalFillsTheGapAndIsAbsorbedByTheBill() {
        val now = at(2026, 12, 15)
        var d = base.setBillTotal("2027-01", 260.0, now)
        assertEquals(260.0, d.sum("2027-01"), 0.001)
        assertEquals(1000.0 - 260.0, Wishes.room(d, Kind.ESTILO, "2027-01", today), 0.001)
        // A fatura detalhada explica 200; restam 60 sem detalhe.
        d = d.importCsv(csv(*december), dec).data
        assertEquals(260.0, d.sum("2027-01"), 0.001)
        assertEquals(60.0, d.txns.single(Installments::isPlan).amount, 0.001)
        // Compra feita depois do total informado soma por cima.
        val bought = d.ingestNubank("n", "Compra aprovada", "Compra de R$ 90,00 em 3x APROVADA em LOJA NOVA para o cartão com final 1234.", at(2026, 12, 20))
        assertEquals(290.0, bought.sum("2027-01"), 0.001)
        // Corrigir o total troca a diferença; total menor que as parcelas não apaga nenhuma.
        assertEquals(300.0, d.setBillTotal("2027-01", 300.0, now).sum("2027-01"), 0.001)
        assertEquals(200.0, d.setBillTotal("2027-01", 150.0, now).sum("2027-01"), 0.001)
    }

    @Test fun forecastAddsInstallmentsAndFixed() {
        val d = base.copy(fixed = listOf(
            FixedExpense(name = "Aluguel", amount = 1500.0, categoryId = "moradia", startMonth = dec),
            FixedExpense(name = "Streaming", amount = 40.0, categoryId = "assinaturas", startMonth = dec, endMonth = "2027-01"),
        )).importCsv(csv(*december), dec).data
        val list = Forecast.months(d, today)
        assertEquals(6, list.size)
        val jan = list.first()
        assertEquals("2027-01", jan.month)
        assertEquals(1540.0, jan.fixedTotal, 0.001)
        assertEquals(200.0, jan.cardTotal, 0.001)
        assertEquals(1740.0, jan.committed, 0.001)
        assertEquals(3260.0, jan.left, 0.001)
        assertEquals(30.0, jan.habit, 0.001)                       // só a padaria: parcelas não são costume
        assertEquals(1500.0 + 200.0, list[1].committed, 0.001)
        assertEquals(1500.0, list[3].committed, 0.001)
    }

    @Test fun wishesSeeWhatIsAlreadyOwed() {
        val big = arrayOf("2026-12-01,Viagem Longa - Parcela 2/5,\"900,00\"")
        val wish = Wish("w", "Jogo", 400.0, "lazer", 12)
        assertEquals(Fit.CASH, Wishes.check(base, wish, today).fit)
        val d = base.importCsv(csv(*big), dec).data.let { x -> x.copy(txns = x.txns.map { it.copy(categoryId = "viagem") }) }
        val c = Wishes.check(d, wish, today)
        assertEquals(Fit.INSTALLMENTS, c.fit)                      // 100 livres por mês até março
        assertEquals(4, c.installments)
        assertEquals(0.0, c.left, 0.001)
        assertEquals(1000.0, Wishes.room(d, Kind.ESTILO, "2027-04", today), 0.001)
    }

    @Test fun oldInstallmentsDoNotBreakTheDailyBudget() {
        val d = base.importCsv(csv("2026-12-01,Loja A - Parcela 2/3,\"310,00\"", "2026-12-14,Loja B - Parcela 1/3,\"20,00\""), dec).data
        assertEquals((3500.0 - 310.0) / 31, Budget.dailyBase(Budget.summary(d, dec)), 0.001)
        assertEquals(15, Budget.streak(d, today))
    }

    @Test fun categoryChangeAndRemovalReachTheNextOnes() {
        val d = base.importCsv(csv(*december), dec).data
        val first = d.txns.first { it.description == "Curso Legal - Parcela 1/3" }
        val e = d.saveTxn(first, first.copy(categoryId = "educacao"))
        assertEquals(3, e.txns.count { it.description.startsWith("Curso Legal") && it.categoryId == "educacao" })
        val p = Installments.open(e, dec).first { it.name == "Curso Legal" }
        assertEquals(2, p.left)
        assertEquals("2027-02", p.last)
        val f = e.dropInstallments(p)
        assertEquals(100.0, f.sum("2027-01"), 0.001)
        assertTrue(f.txns.any { it.id == first.id })
        assertEquals(6, Installments.open(f, dec).single().left)   // as duas compras iguais aparecem juntas
    }
}
