package com.granaquest

import com.granaquest.data.AppData
import com.granaquest.data.FixAction
import com.granaquest.data.FixedExpense
import com.granaquest.data.IncomeSource
import com.granaquest.data.LINK_BY_AMOUNT
import com.granaquest.data.LINK_MISMATCH
import com.granaquest.data.Settings
import com.granaquest.data.TxnType
import com.granaquest.data.confirmTxn
import com.granaquest.data.endFixed
import com.granaquest.data.importTxns
import com.granaquest.data.ingestNubank
import com.granaquest.data.markFixedPaid
import com.granaquest.data.resolveFixedLink
import com.granaquest.logic.Budget
import com.granaquest.nubank.CsvImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Gastos fixos nunca podem contar em dobro. */
class FixedMatchTest {
    private val dec = "2026-12"
    private fun at(y: Int, m: Int, d: Int) = Budget.startOfDay(LocalDate.of(y, m, d)) + 12 * 3600_000L
    private lateinit var base: AppData

    private fun fx(id: String, name: String, amount: Double, cat: String) =
        FixedExpense(id = id, name = name, amount = amount, categoryId = cat, startMonth = "2026-10")

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        base = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(2026, 10, 1)),
            incomes = listOf(IncomeSource(name = "Salário", amount = 5000.0)),
            fixed = listOf(
                fx("guitarra", "Guitarra", 300.00, "educacao"),
                fx("seguro", "Seguro", 250.39, "impostos"),
                fx("netflix", "Netflix", 20.90, "assinaturas"),
                fx("spotify", "Spotify", 23.90, "assinaturas"),
                fx("prime", "Prime Video", 19.90, "assinaturas"),
                fx("crunchy", "Crunchyroll", 19.90, "assinaturas"),
                fx("adobe", "Adobe", 55.00, "assinaturas"),
            ),
        )
    }

    private fun card(merchant: String, value: String) =
        "Compra de R$ $value APROVADA em $merchant para o cartão com final 1234."

    private fun spent(d: AppData, m: String) = Budget.summary(d, m).let { it.spendUsed + it.futureDone }

    @Test fun fixedChargesAreRecognisedByNameAndNeverDoubleCounted() {
        val before = spent(base, dec)
        var d = base
        listOf(
            "NETFLIX.COM" to "20,90", "DL*SPOTIFY P4778" to "23,90", "AMAZONPRIMEBR" to "19,90",
            "EBN*CRUNCHYRO" to "19,90", "ADOBE" to "55,00", "MINHA SEGU*08 DE" to "250,37",
        ).forEachIndexed { i, (m, v) -> d = d.ingestNubank("k$i", "Compra aprovada", card(m, v), at(2026, 12, 10)) }
        assertEquals(6, d.txns.size)
        d.txns.forEach {
            assertTrue("${it.description} deveria estar vinculado", it.fixedId != null)
            assertNull("${it.description} não deveria perguntar", it.linkNote)
        }
        // Só a diferença de centavos do seguro muda o total.
        assertEquals(before - 0.02, spent(d, dec), 0.001)
        assertEquals(6, Budget.summary(d, dec).fixedPaid)
    }

    @Test fun priceIncreaseAsksAndCanUpdateTheFixed() {
        var d = base.ingestNubank("n", "Compra aprovada", card("NETFLIX.COM", "25,90"), at(2026, 12, 17))
        val t = d.txns.single()
        assertEquals("netflix", t.fixedId)
        assertEquals(LINK_MISMATCH, t.linkNote)
        // Provisoriamente conta o valor real, sem duplicar.
        assertEquals(spent(base, dec) + 5.0, spent(d, dec), 0.001)

        d = d.resolveFixedLink(t.id, FixAction.UPDATE_FIXED)
        assertEquals(25.90, d.fixed.first { it.id == "netflix" }.amount, 0.001)
        assertNull(d.txns.single().linkNote)
        // Mês seguinte: 25,90 já é o valor normal, entra direto.
        d = d.ingestNubank("n2", "Compra aprovada", card("NETFLIX.COM", "25,90"), at(2027, 1, 17))
        assertNull(d.txns.last().linkNote)
        assertEquals("netflix", d.txns.last().fixedId)
    }

    @Test fun otherChargeFromSameMerchantIsRemembered() {
        // Adobe 34 (Lightroom) não é o fixo Adobe 55.
        var d = base.ingestNubank("a", "Compra aprovada", card("ADOBE", "34,00"), at(2026, 12, 5))
        assertEquals(LINK_MISMATCH, d.txns.single().linkNote)
        d = d.resolveFixedLink(d.txns.single().id, FixAction.NOT_FIXED)
        assertNull(d.txns.single().fixedId)
        assertEquals(0, Budget.summary(d, dec).fixedPaid)
        // O Adobe 55 de verdade ainda entra como fixo.
        d = d.ingestNubank("b", "Compra aprovada", card("ADOBE", "55,00"), at(2026, 12, 12))
        assertEquals("adobe", d.txns.last().fixedId)
        assertNull(d.txns.last().linkNote)
        // Mês que vem, Adobe 34 não pergunta de novo.
        d = d.ingestNubank("c", "Compra aprovada", card("ADOBE", "34,00"), at(2027, 1, 5))
        assertNull(d.txns.last().fixedId)
    }

    @Test fun exactChargeTakesThePlaceOfAnUnansweredGuess() {
        var d = base.ingestNubank("a", "Compra aprovada", card("ADOBE", "34,00"), at(2026, 12, 5))
        d = d.ingestNubank("b", "Compra aprovada", card("ADOBE", "55,00"), at(2026, 12, 12))
        val lightroom = d.txns.first { it.amount == 34.0 }
        val fixed = d.txns.first { it.amount == 55.0 }
        assertEquals("adobe", fixed.fixedId)
        assertNull(lightroom.fixedId)
        assertTrue(lightroom.needsReview)
        assertEquals(spent(base, dec) + 34.0, spent(d, dec), 0.001)
    }

    @Test fun pixForGuitarLearnsTheRecipientAndAsksWhenPriceChanges() {
        val pix = { v: String -> "Você enviou uma transferência de R$ $v para FULANO PROFESSOR DE MUSICA." }
        var d = base.ingestNubank("g1", "Transferência enviada", pix("300,00"), at(2026, 12, 5))
        val t = d.txns.single()
        assertEquals("guitarra", t.fixedId)
        assertEquals(LINK_BY_AMOUNT, t.linkNote)
        d = d.confirmTxn(t.id)
        assertTrue(d.fixed.first { it.id == "guitarra" }.matchKeys.isNotEmpty())
        // Mês seguinte a aula sobe para 320,00: reconhece pelo nome e pergunta.
        d = d.ingestNubank("g2", "Transferência enviada", pix("320,00"), at(2027, 1, 5))
        assertEquals("guitarra", d.txns.last().fixedId)
        assertEquals(LINK_MISMATCH, d.txns.last().linkNote)
    }

    @Test fun removedFixedCountsChargesNormallyAgain() {
        val d0 = base.endFixed("netflix", dec)
        val d = d0.ingestNubank("n", "Compra aprovada", card("NETFLIX.COM", "20,90"), at(2026, 12, 17))
        assertNull(d.txns.single().fixedId)
        assertEquals(spent(d0, dec) + 20.90, spent(d, dec), 0.001)
    }

    @Test fun manuallyPaidFixedAbsorbsTheNotification() {
        val d0 = base.markFixedPaid(base.fixed.first { it.id == "spotify" }, dec)
        val d = d0.ingestNubank("s", "Compra aprovada", card("DL*SPOTIFY P4778", "23,90"), at(2026, 12, 1))
        assertEquals("spotify", d.txns.single().fixedId)
        assertEquals(spent(d0, dec), spent(d, dec), 0.001)
    }

    @Test fun secondChargeAfterFixedIsPaidCountsNormally() {
        var d = base.ingestNubank("1", "Compra aprovada", card("NETFLIX.COM", "20,90"), at(2026, 12, 3))
        d = d.ingestNubank("2", "Compra aprovada", card("NETFLIX.COM", "20,90"), at(2026, 12, 20))
        assertNull(d.txns.last().fixedId)
        assertEquals(spent(base, dec) + 20.90, spent(d, dec), 0.001)
    }

    @Test fun unrelatedChargeWithSimilarWordIsNotLinked() {
        val d = base.ingestNubank("x", "Compra aprovada", card("AMAZON RETAIL CPI", "19,90"), at(2026, 12, 3))
        // 19,90 bate com Prime Video e Crunchyroll: dois candidatos, então não vincula pelo valor.
        assertNull(d.txns.single().fixedId)
    }

    @Test fun refundsGiveMoneyBack() {
        var d = base.ingestNubank("p", "Compra aprovada", card("LOJA DE TINTAS", "100,00"), at(2026, 12, 3))
        val after = spent(d, dec)
        d = d.ingestNubank("e", "Estorno", "O estorno de R$ 40,00 da compra em LOJA DE TINTAS foi realizado.", at(2026, 12, 4))
        assertEquals(TxnType.REFUND, d.txns.last().type)
        assertEquals(after - 40.0, spent(d, dec), 0.001)
    }

    @Test fun installmentPurchaseIsSpreadAndCsvDoesNotDuplicateIt() {
        var d = base.ingestNubank("i", "Compra aprovada", "Compra de R$ 229,92 APROVADA em PAG*STEAM em 3x para o cartão com final 1234.", at(2026, 12, 30))
        assertEquals(3, d.txns.size)
        assertEquals(76.64, d.txns[0].amount, 0.001)
        assertEquals("Pag*Steam - Parcela 2/3", d.txns[1].description)
        assertEquals("2027-01", Budget.monthOf(d.txns[1].date))
        val csv = "date,title,amount\n2026-12-30,Pag*Steam - Parcela 1/3,\"76,64\"\n2027-02-01,Pag*Steam - Parcela 2/3,\"76,64\"\n"
        val (d2, added) = d.importTxns(CsvImport.parse(csv, emptyMap()))
        assertEquals(0, added)
        assertEquals(3, d2.txns.size)
    }

    @Test fun realWorldCsvFormat() {
        // Mesmo formato da fatura exportada pelo Nubank (valores com vírgula, estornos, pagamento).
        val csv = """
            date,title,amount
            2026-12-30,Pag*Steam - Parcela 1/3,"76,64"
            2026-12-21,"Estorno de ""Htm*Curso Online"" (Hotmart)","- 51,40"
            2026-12-17,Netflix.Com,"20,90"
            2026-12-16,Minha Segu*08 de,"250,37"
            2026-12-15,Htm*Curso Online - Parcela 1/12,"51,40"
            2026-12-13,"Estorno de ""Adobe"" (Adobe)","- 26,43"
            2026-12-12,Adobe,"55,00"
            2026-12-05,Adobe,"34,00"
            2026-12-03,Pagamento recebido,"- 2.933,99"
            2026-12-01,Dl*Spotify P4778,"23,90"
            2026-12-01,Amazon Retail Cpi - Parcela 9/12,"15,50"
            2026-12-01,Amazon Retail Cpi - Parcela 9/12,"12,30"
        """.trimIndent()
        val list = CsvImport.parse(csv, emptyMap())
        assertEquals(11, list.size)
        val (d, added) = base.importTxns(list)
        assertEquals(11, added)
        assertEquals(setOf("netflix", "seguro", "adobe", "spotify"), d.txns.mapNotNull { it.fixedId }.toSet())
        assertTrue(d.txns.none { it.linkNote != null })
        assertEquals(2, d.txns.count { it.type == TxnType.REFUND })
        val adobeRefund = d.txns.first { it.description.contains("Adobe") && it.type == TxnType.REFUND }
        assertEquals("assinaturas", adobeRefund.categoryId)
        // Fixos contam uma vez; extras: steam + hotmart(−estorno) + adobe 34(−estorno 26,43) + amazon x2 + centavos do seguro
        val expected = spent(base, dec) + 76.64 + (51.40 - 51.40) + (34.00 - 26.43) + 15.50 + 12.30 - 0.02
        assertEquals(expected, spent(d, dec), 0.001)
        // Importar de novo não duplica nada.
        assertEquals(0, d.importTxns(list).second)
    }
}
