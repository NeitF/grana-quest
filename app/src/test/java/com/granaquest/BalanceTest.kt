package com.granaquest

import com.granaquest.data.AppData
import com.granaquest.data.BalanceItem
import com.granaquest.data.BalanceKind
import com.granaquest.data.FixedExpense
import com.granaquest.data.FixedPayment
import com.granaquest.data.IncomeSource
import com.granaquest.data.Repository
import com.granaquest.data.Settings
import com.granaquest.data.Txn
import com.granaquest.data.ingestNubank
import com.granaquest.logic.Balance
import com.granaquest.logic.Budget
import com.granaquest.logic.expandOldInstallments
import com.granaquest.logic.Trend
import com.granaquest.logic.closeMonths
import com.granaquest.logic.deleteSnapshot
import com.granaquest.logic.saveSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class BalanceTest {
    private lateinit var base: AppData
    private fun at(y: Int, m: Int, d: Int) = Budget.startOfDay(LocalDate.of(y, m, d)) + 12 * 3600_000L

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        base = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(2026, 10, 5), reserveInitial = 1000.0),
            incomes = listOf(IncomeSource(id = "s", name = "Salário", amount = 5000.0)),
        )
    }

    private fun items(conta: Double, fatura: Double) = listOf(
        BalanceItem("c", "Conta", BalanceKind.CONTA, conta),
        BalanceItem("r", "Reserva", BalanceKind.RESERVA, 1000.0),
        BalanceItem("b", "Carro", BalanceKind.BEM, 20000.0),
        BalanceItem("f", "Fatura", BalanceKind.CARTAO, fatura),
    )

    @Test fun netWorthAndTrend() {
        var d = base.saveSnapshot("2026-10", items(500.0, 1500.0), at(2026, 10, 30))
        assertEquals(20000.0, Balance.of(d, "2026-10")!!.net, 0.001)
        assertNull(Balance.change(d, "2026-10"))
        // Novembro ficou sem snapshot: dezembro compara com outubro.
        d = d.saveSnapshot("2026-12", items(1500.0, 500.0), at(2026, 12, 28))
        val c = Balance.change(d, "2026-12")!!
        assertEquals("2026-10", c.since)
        assertEquals(2000.0, c.amount, 0.001)
        assertEquals(10.0, c.percent!!, 0.001)
        assertEquals(Trend.UP, c.trend)
        assertEquals(Trend.FLAT, Balance.change(d.saveSnapshot("2026-12", items(550.0, 1500.0), at(2026, 12, 28)), "2026-12")!!.trend)
        assertEquals(Trend.DOWN, Balance.change(d.saveSnapshot("2026-12", items(0.0, 1500.0), at(2026, 12, 28)), "2026-12")!!.trend)
        assertEquals(1, d.deleteSnapshot("2026-12").snapshots.size)
    }

    @Test fun savingAgainReplacesTheMonth() {
        val d = base.saveSnapshot("2026-12", items(1.0, 0.0), at(2026, 12, 20)).saveSnapshot("2026-12", items(2.0, 0.0), at(2026, 12, 25))
        assertEquals(21002.0, d.snapshots.single().net, 0.001)
    }

    @Test fun percentIsHiddenWhenStartingInDebt() {
        val d = base.saveSnapshot("2026-10", listOf(BalanceItem("e", "Empréstimo", BalanceKind.EMPRESTIMO, 900.0)), at(2026, 10, 30))
            .saveSnapshot("2026-11", listOf(BalanceItem("e", "Empréstimo", BalanceKind.EMPRESTIMO, 400.0)), at(2026, 11, 28))
        val c = Balance.change(d, "2026-11")!!
        assertEquals(500.0, c.amount, 0.001)
        assertNull(c.percent)
        assertEquals(Trend.UP, c.trend)
    }

    @Test fun firstDraftFillsWhatTheAppKnows() {
        val d = base.copy(txns = listOf(Txn(date = at(2026, 12, 3), amount = 300.0, description = "Caixinha", categoryId = "reserva")))
        val draft = Balance.draft(d, "2026-12", at(2026, 12, 25)).associateBy { it.kind }
        assertEquals(1300.0, draft.getValue(BalanceKind.RESERVA).value!!, 0.001)
        assertNull(draft.getValue(BalanceKind.CONTA).value)
        assertNull(draft.getValue(BalanceKind.CARTAO).value)
    }

    @Test fun nextDraftAddsWhatWasSavedAndAsksTheRest() {
        val d = base.saveSnapshot("2026-11", items(500.0, 800.0), at(2026, 11, 28)).copy(
            fixed = listOf(FixedExpense(id = "a", name = "Aporte", amount = 200.0, categoryId = "investimento", startMonth = "2026-10")),
            payments = listOf(
                FixedPayment("a", "2026-11", 200.0, null, at(2026, 11, 5)),
                FixedPayment("a", "2026-12", 200.0, null, at(2026, 12, 5)),
            ),
            txns = listOf(
                Txn(date = at(2026, 11, 10), amount = 50.0, description = "Antes", categoryId = "reserva"),
                Txn(date = at(2026, 12, 10), amount = 300.0, description = "Depois", categoryId = "reserva"),
            ),
        )
        val draft = Balance.draft(d, "2026-12", at(2026, 12, 25))
        val byId = draft.associateBy { it.id }
        assertEquals(1300.0, byId.getValue("r").value!!, 0.001)
        assertEquals(20000.0, byId.getValue("b").value!!, 0.001)
        assertNull(byId.getValue("c").value)
        assertEquals(500.0, byId.getValue("c").previous!!, 0.001)
        assertNull(byId.getValue("f").value)
        // Só o aporte feito depois do último snapshot.
        assertEquals(200.0, draft.single { it.kind == BalanceKind.INVESTIMENTO }.value!!, 0.001)
        // Reabrir um snapshot já salvo não soma de novo.
        val saved = d.saveSnapshot("2026-12", draft.map { BalanceItem(it.id, it.name, it.kind, it.value ?: 0.0) }, at(2026, 12, 25))
        assertEquals(1300.0, Balance.draft(saved, "2026-12", at(2026, 12, 26)).first { it.id == "r" }.value!!, 0.001)
    }

    @Test fun futureInstallmentsFromNotificationAndCsv() {
        val notif = base.ingestNubank("p", "Compra aprovada",
            "Compra de R$ 600,00 em 6x APROVADA em LOJA TESTE para o cartão com final 1234.", at(2026, 12, 10))
        assertEquals(6, notif.txns.size)
        assertEquals(500.0, Balance.futureInstallments(notif, "2026-12"), 0.01)
        assertEquals(400.0, Balance.futureInstallments(notif, "2027-01"), 0.01)
        assertEquals(0.0, Balance.futureInstallments(notif, "2026-11"), 0.01)
        assertEquals(0.0, Balance.futureInstallments(notif, "2027-08"), 0.01)
        // CSV só traz as parcelas que já vieram na fatura.
        val csv = base.copy(txns = listOf(
            Txn(date = at(2026, 10, 9), amount = 80.0, description = "Magazine X - Parcela 2/10", categoryId = "compras"),
            Txn(date = at(2026, 11, 9), amount = 80.0, description = "Magazine X - Parcela 3/10", categoryId = "compras"),
        )).expandOldInstallments("2026-11")
        assertEquals(7 * 80.0, Balance.futureInstallments(csv, "2026-11"), 0.01)
        assertEquals(6 * 80.0, Balance.futureInstallments(csv, "2026-12"), 0.01)
    }

    @Test fun closedMonthsKeepTheirIncome() {
        val d = base.closeMonths("2026-12")
        assertEquals(setOf("2026-10", "2026-11"), d.closedIncome.keys)
        val raised = d.copy(incomes = d.incomes.map { it.copy(amount = 7000.0) })
        assertEquals(5000.0, Budget.income(raised, "2026-11"), 0.001)
        assertEquals(7000.0, Budget.income(raised, "2026-12"), 0.001)
        assertEquals(5000.0, raised.closeMonths("2027-01").closedIncome.getValue("2026-11"), 0.001)
        assertEquals(7000.0, raised.closeMonths("2027-01").closedIncome.getValue("2026-12"), 0.001)
    }

    @Test fun historyAndReminder() {
        val d = base.saveSnapshot("2026-11", items(1.0, 0.0), at(2026, 11, 28))
        val h = Balance.history(d, LocalDate.of(2026, 12, 25))
        assertEquals(listOf("2026-10", "2026-11", "2026-12"), h.map { it.month })
        assertTrue(h[1].closed && !h[2].closed)
        assertEquals("2026-12", Balance.due(d, LocalDate.of(2026, 12, 25)))
        assertNull(Balance.due(d, LocalDate.of(2026, 12, 15)))
        assertEquals("2026-12", Balance.due(d, LocalDate.of(2027, 1, 4)))
        assertNull(Balance.due(d, LocalDate.of(2026, 12, 4)))
    }

    @Test fun oldBackupStillOpens() {
        val old = """{"settings":{"onboardingDone":true,"startedAt":1},"incomes":[],"txns":[]}"""
        val d = Repository.json.decodeFromString(AppData.serializer(), old)
        assertTrue(d.snapshots.isEmpty() && d.closedIncome.isEmpty())
        val s = base.saveSnapshot("2026-12", items(1.0, 2.0), at(2026, 12, 25))
        assertEquals(s, Repository.json.decodeFromString(AppData.serializer(), Repository.json.encodeToString(AppData.serializer(), s)))
    }
}
