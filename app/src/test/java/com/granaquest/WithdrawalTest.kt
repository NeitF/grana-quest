package com.granaquest

import com.granaquest.data.AppData
import com.granaquest.data.IncomeSource
import com.granaquest.data.NubankLogEntry
import com.granaquest.data.Settings
import com.granaquest.data.TxnType
import com.granaquest.data.importTxns
import com.granaquest.data.ingestNubank
import com.granaquest.data.recoverWithdrawals
import com.granaquest.logic.Balance
import com.granaquest.logic.Budget
import com.granaquest.logic.HealthPart
import com.granaquest.logic.Healths
import com.granaquest.nubank.CsvImport
import com.granaquest.nubank.NubankParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Resgate desconta do que foi guardado. */
class WithdrawalTest {
    private lateinit var base: AppData
    private fun at(m: Int, d: Int, h: Int = 12) = Budget.startOfDay(LocalDate.of(2026, m, d)) + h * 3600_000L
    private val month = "2026-11"
    private fun saved(d: AppData) = Budget.summary(d, month).futureDone

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        base = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(10, 1), reserveInitial = 1000.0),
            incomes = listOf(IncomeSource(name = "Salário", amount = 5000.0)),
        ).ingestNubank("g", "Dinheiro guardado", "Você guardou R$ 1.500,00 na caixinha Reserva.", at(11, 5))
    }

    @Test fun withdrawalLowersEverythingButSpending() {
        assertEquals(1500.0, saved(base), 0.001)
        val d = base.ingestNubank("r", "Resgate", "Você resgatou R$ 500,00 da caixinha Reserva.", at(11, 20))
        assertEquals(TxnType.REFUND, d.txns.last().type)
        assertEquals(1000.0, saved(d), 0.001)
        assertEquals(2000.0, Budget.reserveBalance(d), 0.001)
        assertEquals(2000.0, Balance.draft(d, month, at(12, 1)).first { it.name.startsWith("Reserva") }.value!!, 0.001)
        val s = Budget.summary(d, month)
        assertEquals(0.0, s.spendUsed, 0.001)
        assertEquals(5000.0, s.income, 0.001)
        fun points(x: AppData) = Healths.of(x, month, LocalDate.of(2026, 12, 20))!!.parts.first { it.part == HealthPart.GUARDAR }.points
        assertEquals(35, points(base))
        assertEquals(23, points(d))
    }

    @Test fun recognisesTheUsualWordings() {
        listOf(
            "Resgate" to "R$ 80,00 da caixinha Viagem.",
            "Resgate realizado" to "Seu resgate de R$ 80,00 foi realizado com sucesso.",
            "Dinheiro resgatado" to "R$ 80,00 já caiu na sua conta.",
            "Caixinha" to "Você retirou R$ 80,00 da caixinha Viagem.",
        ).forEach { (t, x) ->
            val r = NubankParser.parse(t, x)
            assertEquals("$t | $x", NubankParser.Result.Withdrawal(80.0), r)
        }
    }

    @Test fun noticesAreNotWithdrawals() {
        listOf(
            "Resgate agendado" to "Seu resgate de R$ 80,00 foi agendado.",
            "Resgate cancelado" to "O resgate de R$ 80,00 foi cancelado.",
            "Cashback" to "Resgate seu cashback de R$ 10,00.",
            "Caixinha" to "Você pode fazer o resgate de R$ 80,00 quando quiser.",
        ).forEach { (t, x) ->
            val r = NubankParser.parse(t, x)
            assertTrue("$t | $x -> $r", r is NubankParser.Result.Ignored)
        }
        assertTrue(NubankParser.parse("Compra aprovada", "Compra de R$ 80,00 APROVADA em RESGATE BAR para o cartão com final 1234.") is NubankParser.Result.Expense)
        assertTrue(NubankParser.parse("Dinheiro guardado", "Você guardou R$ 80,00 na caixinha Viagem.") is NubankParser.Result.Saving)
    }

    @Test fun csvWithdrawalIsImportedOnce() {
        val csv = """
            Data,Valor,Identificador,Descrição
            05/11/2026,-1500.00,a,Aplicação RDB
            20/11/2026,500.00,b,Resgate RDB
        """.trimIndent()
        val list = CsvImport.parse(csv, emptyMap())
        // Já veio pela notificação: o CSV não repete nem o depósito nem o resgate.
        val notified = base.ingestNubank("r", "Resgate", "Você resgatou R$ 500,00 da caixinha Reserva.", at(11, 20, 9))
        assertEquals(0, notified.importTxns(list).second)
        val (d, added) = base.importTxns(list)
        assertEquals(1, added)
        assertEquals("reserva", d.txns.last().categoryId)
        assertEquals(1000.0, saved(d), 0.001)
        assertEquals(0, d.importTxns(list).second)
    }

    @Test fun oldIgnoredWithdrawalsAreRecoveredOnce() {
        val old = base.copy(nubankLog = listOf(
            NubankLogEntry(at(11, 20), "Resgate", "Você resgatou R$ 500,00 da caixinha Reserva.", "ignorada: resgate de caixinha"),
            NubankLogEntry(at(11, 21), "Caixinha", "Seu resgate de R$ 90,00 foi agendado.", "ignorada: resgate de caixinha"),
        ))
        val d = old.recoverWithdrawals()
        assertEquals(1000.0, saved(d), 0.001)
        assertEquals(2, d.txns.size)
        assertEquals(d, d.recoverWithdrawals())
    }
}
