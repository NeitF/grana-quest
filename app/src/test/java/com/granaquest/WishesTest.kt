package com.granaquest

import com.granaquest.data.AppData
import com.granaquest.data.FixedExpense
import com.granaquest.data.IncomeSource
import com.granaquest.data.Kind
import com.granaquest.data.Reminder
import com.granaquest.data.Repository
import com.granaquest.data.Settings
import com.granaquest.data.Txn
import com.granaquest.data.Wish
import com.granaquest.logic.Budget
import com.granaquest.logic.Fit
import com.granaquest.logic.Reminders
import com.granaquest.logic.Wishes
import com.granaquest.logic.deleteReminder
import com.granaquest.logic.expandOldInstallments
import com.granaquest.logic.reminderDone
import com.granaquest.logic.reminderUndone
import com.granaquest.logic.seedReminders
import com.granaquest.ui.wishText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Renda 5000 em 50/20/30: essenciais 2500, estilo 1000. */
class WishesTest {
    private lateinit var base: AppData
    private val today = LocalDate.of(2026, 12, 15)
    private fun at(y: Int, m: Int, d: Int) = Budget.startOfDay(LocalDate.of(y, m, d)) + 12 * 3600_000L
    private fun tx(m: Int, d: Int, v: Double, cat: String, name: String = "x") = Txn(date = at(2026, m, d), amount = v, description = name, categoryId = cat)
    private fun game(price: Double, n: Int = 12) = Wish("w", "Jogo", price, "lazer", n)
    private fun reminder(date: String, amount: Double?, lead: Int, yearly: Boolean = true) =
        Reminder("r", "IPVA", date, yearly, lead, amount, createdAt = at(2026, 11, 1))

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        base = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(2026, 12, 1), strategyId = "turbo"),
            incomes = listOf(IncomeSource(name = "Salário", amount = 5000.0)),
        )
    }

    @Test fun fitsInCash() {
        val c = Wishes.check(base.copy(txns = listOf(tx(12, 5, 300.0, "lazer"))), game(400.0), today)
        assertEquals(Fit.CASH, c.fit)
        assertEquals(700.0, c.freeNow, 0.001)
        assertEquals(300.0, c.left, 0.001)
        assertTrue(wishText(c).startsWith("Cabe à vista em Estilo de vida. Depois da compra sobram R$ 300,00"))
    }

    @Test fun fitsOnlyInInstallments() {
        val d = base.copy(txns = listOf(tx(12, 5, 800.0, "lazer")))
        val c = Wishes.check(d, game(400.0), today)
        assertEquals(Fit.INSTALLMENTS, c.fit)
        assertEquals(2, c.installments)
        assertEquals(200.0, c.perMonth, 0.001)
        assertEquals(800.0, c.left, 0.001)
        assertFalse(c.tight)                                       // costuma gastar 800 e sobram 800
        val expensive = Wishes.check(d, game(600.0), today)
        assertEquals(3, expensive.installments)
        // Com 850 gastos, a menor parcela que cabe é 3x de 133; sobram 866, acima do costume.
        val more = Wishes.check(base.copy(txns = listOf(tx(12, 5, 950.0, "lazer"))), game(400.0), today)
        assertEquals(8, more.installments)
        assertFalse(more.tight)
        assertTrue(Wishes.check(base.copy(txns = listOf(tx(12, 5, 900.0, "lazer"))), game(600.0), today).let { it.installments == 6 && !it.tight })
    }

    @Test fun waitsWhenThisMonthIsOver() {
        val d = base.copy(txns = listOf(tx(12, 5, 1300.0, "lazer")))
        val c = Wishes.check(d, game(400.0), today)
        assertEquals(Fit.LATER, c.fit)
        assertEquals("2027-01", c.month)
        assertEquals(1, c.installments)
        assertEquals(600.0, c.left, 0.001)
        assertTrue(c.tight)                                        // costuma gastar 1300
        assertTrue(wishText(c), wishText(c).startsWith("Agora não: não há espaço livre neste mês. Espere janeiro: cabe à vista, e sobrariam R$ 600,00"))
        assertTrue("teria que cortar" in wishText(c))
    }

    @Test fun neverFits() {
        val c = Wishes.check(base, game(5000.0, 3), today)
        assertEquals(Fit.NO, c.fit)
        assertTrue(wishText(c).startsWith("Não cabe agora nem nos próximos meses, mesmo em 3x"))
        assertEquals(Fit.INSTALLMENTS, Wishes.check(base, game(5000.0, 12), today).fit)
    }

    @Test fun futureMonthsCountFixedAndInstallments() {
        val d = base.copy(
            fixed = listOf(FixedExpense(name = "Streaming", amount = 100.0, categoryId = "assinaturas", startMonth = "2026-12")),
            // Parcela do CSV: só a 2ª de 4 apareceu; a compra nova por notificação já criou os meses seguintes.
            txns = listOf(
                tx(12, 9, 50.0, "compras", "Loja A - Parcela 2/4"),
                tx(12, 10, 70.0, "compras", "Loja B - Parcela 1/3"),
                Txn(date = at(2027, 1, 10), amount = 70.0, description = "Loja B - Parcela 2/3", categoryId = "compras"),
                Txn(date = at(2027, 2, 10), amount = 70.0, description = "Loja B - Parcela 3/3", categoryId = "compras"),
            ),
        ).expandOldInstallments("2026-12")
        fun room(m: String) = Wishes.room(d, Kind.ESTILO, m, today)
        assertEquals(780.0, room("2026-12"), 0.001)
        assertEquals(780.0, room("2027-01"), 0.001)
        assertEquals(780.0, room("2027-02"), 0.001)
        assertEquals(900.0, room("2027-03"), 0.001)
        assertEquals(0.0, Wishes.habit(d, Kind.ESTILO, today), 0.001)
    }

    @Test fun obligationsComeFirst() {
        // Estilo tem 1000 livres, mas essenciais já usou 2300 e há 900 de IPVA para separar neste mês.
        val d = base.copy(txns = listOf(tx(12, 5, 2300.0, "mercado")), reminders = listOf(reminder("2026-12-28", 900.0, 10)))
        assertEquals(300.0, Wishes.room(d, Kind.ESTILO, "2026-12", today), 0.001)
        assertEquals(Fit.CASH, Wishes.check(d.deleteReminder("r"), game(400.0), today).fit)
        assertEquals(Fit.INSTALLMENTS, Wishes.check(d, game(400.0), today).fit)
        val s = Budget.summary(d, "2026-12")
        assertEquals(300.0 / 17, Budget.dailyAllowance(s, today, Reminders.reserved(d, "2026-12", today)), 0.001)
    }

    @Test fun reminderWindowShareAndDone() {
        val r = reminder("2027-01-10", 900.0, 60)                  // abre em 11/11
        assertFalse(Reminders.isOpen(r, LocalDate.of(2026, 11, 10)))
        assertTrue(Reminders.isOpen(r, today))
        assertEquals(300.0, Reminders.share(r, "2026-12", today), 0.001)   // nov, dez, jan
        assertEquals(0.0, Reminders.share(r, "2027-02", today), 0.001)
        val late = LocalDate.of(2027, 1, 12)
        assertEquals("atrasado há 2 dias", Reminders.whenText(Reminders.next(r, late)!!, late))
        var d = base.copy(reminders = listOf(r)).reminderDone("r", late)
        assertEquals(LocalDate.of(2028, 1, 10), Reminders.next(d.reminders.single(), late))
        assertEquals(0.0, Reminders.reserved(d, "2027-01", late), 0.001)
        d = d.reminderUndone("r")
        assertEquals(LocalDate.of(2027, 1, 10), Reminders.next(d.reminders.single(), late))
        assertNull(Reminders.next(r.copy(yearly = false, doneUntil = "2027-01-10"), late))
        // Esquecido por mais de 30 dias: pula para o próximo ano.
        assertEquals(LocalDate.of(2028, 1, 10), Reminders.next(r, LocalDate.of(2027, 3, 1)))
    }

    @Test fun incomeTaxShowsFromJanuaryAndIsSeededOnce() {
        val d = base.seedReminders(today, at(2026, 12, 15))
        val ir = d.reminders.single()
        assertEquals("2027-05-28", ir.date)
        assertFalse(Reminders.isOpen(ir, LocalDate.of(2026, 12, 31)))
        assertTrue(Reminders.isOpen(ir, LocalDate.of(2027, 1, 1)))
        assertEquals(d, d.seedReminders(today, 0))
        assertTrue(d.deleteReminder(ir.id).seedReminders(today, 0).reminders.isEmpty())
        assertEquals(d, Repository.json.decodeFromString(AppData.serializer(), Repository.json.encodeToString(AppData.serializer(), d)))
    }

    @Test fun eachStageNotifiesOnce() {
        val r = reminder("2027-01-10", null, 60)
        var d = base.copy(reminders = listOf(r))
        val seen = ArrayList<LocalDate>()
        var day = LocalDate.of(2026, 11, 1)
        while (day <= LocalDate.of(2027, 1, 20)) {
            Reminders.toNotify(d, day).forEach { (x, due) ->
                seen += day
                d = d.copy(reminders = listOf(x.copy(notified = Reminders.stage(due, day))))
            }
            day = day.plusDays(1)
        }
        assertEquals(listOf("2026-11-11", "2026-12-11", "2027-01-03", "2027-01-09", "2027-01-10", "2027-01-11"), seen.map { it.toString() })
    }
}
