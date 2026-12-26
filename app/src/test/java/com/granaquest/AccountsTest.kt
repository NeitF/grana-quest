package com.granaquest

import com.granaquest.data.Account
import com.granaquest.data.AccountRole
import com.granaquest.data.AppData
import com.granaquest.data.BalanceKind
import com.granaquest.data.BillLine
import com.granaquest.data.FixedExpense
import com.granaquest.data.FixedPayment
import com.granaquest.data.IncomeSource
import com.granaquest.data.MoveKind
import com.granaquest.data.NubankLogEntry
import com.granaquest.data.Repository
import com.granaquest.data.Settings
import com.granaquest.data.Source
import com.granaquest.data.Txn
import com.granaquest.data.ingestNubank
import com.granaquest.logic.Accounts
import com.granaquest.logic.Balance
import com.granaquest.logic.Budget
import com.granaquest.logic.creditSalaries
import com.granaquest.logic.payBill
import com.granaquest.logic.registerSalary
import com.granaquest.logic.saveAccount
import com.granaquest.logic.setupAccounts
import com.granaquest.logic.undoMove
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AccountsTest {
    private lateinit var base: AppData
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d)
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = Budget.startOfDay(day(y, m, d)) + h * 3600_000L
    private fun bal(d: AppData, id: String = "s") = Accounts.balance(d, d.accounts.first { it.id == id })

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        val t = at(2026, 12, 26)
        base = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(2026, 12, 1)),
            incomes = listOf(IncomeSource(name = "Salário", amount = 4000.0)),
        ).setupAccounts(listOf(
            Account("s", "Banco A", AccountRole.SALARIO, 3000.0, t),
            Account("c", "Banco B", AccountRole.COMPRAS, 100.0, t),
            Account("z", "Banco C", AccountRole.SEGURA, 9000.0, t),
        ), day(2026, 12, 26))
    }

    @Test fun fifthBusinessDay() {
        assertEquals(day(2027, 1, 8), Accounts.payday("2027-01"))   // 1/1 é feriado
        assertEquals(day(2027, 2, 5), Accounts.payday("2027-02"))
        assertEquals(day(2026, 12, 7), Accounts.payday("2026-12"))
        assertEquals(day(2026, 4, 8), Accounts.payday("2026-04"))   // Sexta-feira Santa em 3/4
        assertEquals(day(2028, 3, 7), Accounts.payday("2028-03"))
        assertTrue(day(2027, 2, 9) in Accounts.holidays(2027))      // Terça de Carnaval
    }

    @Test fun salaryIsAddedOnceOnTheDay() {
        assertEquals(base, base.creditSalaries(day(2026, 12, 31)))   // o de dezembro já estava no saldo
        assertEquals(3000.0, bal(base.creditSalaries(day(2027, 1, 7))), 0.001)
        val d = base.creditSalaries(day(2027, 1, 8))
        assertEquals(7000.0, bal(d), 0.001)
        assertEquals(d, d.creditSalaries(day(2027, 1, 20)))
        // App fechado por dois meses: soma os dois.
        assertEquals(11000.0, bal(base.creditSalaries(day(2027, 2, 15))), 0.001)
        assertEquals("2027-02", Accounts.nextSalary(d, day(2027, 1, 20))!!.first)
    }

    @Test fun earlySalaryAndUndo() {
        var d = base.registerSalary("2027-01", 4100.0, at(2027, 1, 7))
        assertEquals(7100.0, bal(d), 0.001)
        d = d.creditSalaries(day(2027, 1, 8))
        assertEquals(7100.0, bal(d), 0.001)
        d = d.undoMove(d.accountMoves.single().id)
        assertEquals(3000.0, bal(d), 0.001)
        // Desfeito não volta sozinho, mas dá para registrar.
        assertEquals(d, d.creditSalaries(day(2027, 1, 9)))
        assertEquals("2027-01", Accounts.nextSalary(d, day(2027, 1, 9))!!.first)
        assertEquals(7000.0, bal(d.registerSalary("2027-01", 4000.0, at(2027, 1, 9))), 0.001)
    }

    @Test fun billLeavesTheSalaryAccountOnly() {
        assertFalse(Accounts.billPending(base, day(2026, 12, 28)))
        assertTrue(Accounts.billPending(base, day(2027, 1, 2)))
        val d = base.payBill("2027-01", listOf(BillLine("Fatura do Nubank", 1500.0), BillLine("Aula", 300.0)), at(2027, 1, 5))
        assertEquals(1200.0, bal(d), 0.001)
        assertEquals(100.0, bal(d, "c"), 0.001)
        assertEquals(1300.0, Accounts.available(d), 0.001)
        assertFalse(Accounts.billPending(d, day(2027, 1, 5)))
        assertTrue(Accounts.billPending(d, day(2027, 2, 1)))
        // Não vira gasto: os potes não mudam.
        assertEquals(Budget.summary(base, "2027-01").spendUsed, Budget.summary(d, "2027-01").spendUsed, 0.001)
        assertEquals(3000.0, bal(d.undoMove(d.accountMoves.single().id)), 0.001)
        // Informar de novo substitui.
        assertEquals(2000.0, bal(d.payBill("2027-01", listOf(BillLine("Fatura do Nubank", 1000.0)), at(2027, 1, 6))), 0.001)
    }

    @Test fun typingTheRealBalanceRestartsFromIt() {
        var d = base.payBill("2027-01", listOf(BillLine("Fatura do Nubank", 1000.0)), at(2027, 1, 5))
        val a = d.accounts.first { it.id == "s" }
        // Só renomear não mexe no saldo nem no ponto de partida.
        val renamed = d.saveAccount(a.copy(name = "X"), 2000.0, at(2027, 1, 6))
        assertEquals(a.baseAt, renamed.accounts.first { it.id == "s" }.baseAt)
        d = d.saveAccount(a, 1950.0, at(2027, 1, 6))
        assertEquals(1950.0, bal(d), 0.001)
        assertFalse(Accounts.billPending(d, day(2027, 1, 6)))
        assertEquals(1950.0, bal(d.undoMove(d.accountMoves.single().id)), 0.001)
        assertEquals(5950.0, bal(d.creditSalaries(day(2027, 1, 8))), 0.001)
    }

    @Test fun estimateSkipsPixAndSavings() {
        val card = FixedExpense("st", "Streaming", 20.0, "assinaturas", startMonth = "2026-12")
        val lesson = FixedExpense("gu", "Aula", 300.0, "educacao", startMonth = "2026-12")
        val d = base.copy(
            fixed = listOf(card, lesson),
            payments = listOf(FixedPayment("st", "2026-12", 21.0, "t1", at(2026, 12, 3)), FixedPayment("gu", "2026-12", 300.0, null, at(2026, 12, 4))),
            txns = listOf(
                Txn("t1", at(2026, 12, 3), 21.0, "Streaming", "assinaturas", source = Source.CSV, fixedId = "st"),
                Txn("t2", at(2026, 12, 9), 100.0, "Loja", "compras", source = Source.CSV),
                Txn("t3", at(2027, 1, 1), 70.0, "Janeiro", "compras", source = Source.CSV),
            ),
        ).ingestNubank("p", "Pix enviado", "Você enviou um Pix de R$ 45,00 para Fulano.", at(2026, 12, 10))
            .ingestNubank("g", "Dinheiro guardado", "Você guardou R$ 200,00 na caixinha Reserva.", at(2026, 12, 11))
        assertFalse(Accounts.isPix(d, card))
        assertTrue(Accounts.isPix(d, lesson))
        assertFalse(Accounts.isPix(d, lesson.copy(viaPix = false)))
        assertEquals(121.0, Accounts.suggestBill(d, "2027-01", at(2027, 1, 3)).amount, 0.001)
        assertEquals(listOf(21.0, 300.0), Accounts.fixedOf(d, "2027-01").map { it.second })
        // O aviso do Nubank vale mais que a estimativa.
        val closed = d.copy(nubankLog = d.nubankLog + NubankLogEntry(at(2027, 1, 1), "Fatura fechada", "Sua fatura fechou em R$ 1.234,56 e vence dia 8.", ""))
        assertEquals(1234.56, Accounts.suggestBill(closed, "2027-01", at(2027, 1, 3)).amount, 0.001)
    }

    @Test fun snapshotUsesTheAccounts() {
        fun cash(m: String, now: Long) = Balance.draft(base, m, now).first { it.kind == BalanceKind.CONTA }.value
        assertEquals(3100.0, cash("2026-12", at(2026, 12, 27))!!, 0.001)
        assertNull(cash("2026-12", at(2027, 1, 5)))
    }

    @Test fun safeAccountIsTheEmergencyShield() {
        // O saldo inicial de Ajustes não soma por cima da zona segura.
        val d = base.copy(settings = base.settings.copy(reserveInitial = 9000.0))
        assertEquals(9000.0, Budget.reserveBalance(d), 0.001)
        assertEquals(9000.0, com.granaquest.logic.Game.player(d, day(2026, 12, 26)).reserve, 0.001)
        // Caixinha fica no Nubank: soma, mesmo anterior ao saldo informado.
        val box = d.ingestNubank("g", "Dinheiro guardado", "Você guardou R$ 200,00 na caixinha Viagem.", at(2026, 12, 11))
        assertEquals(9200.0, Budget.reserveBalance(box), 0.001)
        // Depósito na zona segura: antes do saldo informado já está nele; depois, soma até você atualizar.
        fun dep(m: Int, dd: Int, y: Int) = d.copy(txns = listOf(Txn(date = at(y, m, dd), amount = 500.0, description = "Depósito", categoryId = "reserva")))
        assertEquals(9000.0, Budget.reserveBalance(dep(12, 10, 2026)), 0.001)
        val after = dep(1, 10, 2027)
        assertEquals(9500.0, Budget.reserveBalance(after), 0.001)
        val z = after.accounts.first { it.id == "z" }
        assertEquals(9500.0, Budget.reserveBalance(after.saveAccount(z, 9500.0, at(2027, 1, 11))), 0.001)
        // Snapshot do mês atual já traz a reserva certa; de mês passado, pergunta.
        fun shield(m: String, now: Long) = Balance.draft(box, m, now).first { it.kind == BalanceKind.RESERVA }.value
        assertEquals(9200.0, shield("2026-12", at(2026, 12, 27))!!, 0.001)
        assertNull(shield("2026-12", at(2027, 1, 5)))
    }

    @Test fun survivesBackup() {
        val d = base.payBill("2027-01", listOf(BillLine("Fatura do Nubank", 10.0)), at(2027, 1, 5))
        assertEquals(d, Repository.json.decodeFromString(AppData.serializer(), Repository.json.encodeToString(AppData.serializer(), d)))
        assertEquals(MoveKind.BILL, d.accountMoves.single().kind)
    }
}
