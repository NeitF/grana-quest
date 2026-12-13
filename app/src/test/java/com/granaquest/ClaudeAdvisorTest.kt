package com.granaquest

import com.granaquest.ai.ClaudeAdvisor
import com.granaquest.data.AppData
import com.granaquest.data.FixedExpense
import com.granaquest.data.IncomeSource
import com.granaquest.data.Settings
import com.granaquest.data.ingestNubank
import com.granaquest.data.markFixedPaid
import com.granaquest.logic.Budget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Detalhe dos potes e o pedido de análise que vai para o app do Claude. */
class ClaudeAdvisorTest {
    private val dec = "2026-12"
    private fun at(d: Int, m: Int = 12) = Budget.startOfDay(LocalDate.of(2026, m, d)) + 12 * 3600_000L
    private lateinit var d: AppData

    @Before fun setup() {
        Budget.zone = ZoneId.of("America/Sao_Paulo")
        val netflix = FixedExpense(id = "nf", name = "Netflix", amount = 20.90, categoryId = "assinaturas", dueDay = 17, startMonth = "2026-11")
        val aluguel = FixedExpense(id = "al", name = "Aluguel", amount = 1500.0, categoryId = "moradia", dueDay = 5, startMonth = "2026-11")
        d = AppData(
            settings = Settings(onboardingDone = true, startedAt = at(1, 11)),
            incomes = listOf(IncomeSource(name = "Salário", amount = 5000.0)),
            fixed = listOf(netflix, aluguel),
        )
            .ingestNubank("1", "Compra aprovada", "Compra de R$ 42,90 APROVADA em IFOOD *IFOOD para o cartão com final 1234.", at(3))
            .ingestNubank("2", "Compra aprovada", "Compra de R$ 61,50 APROVADA em IFOOD *IFOOD para o cartão com final 1234.", at(8))
            .ingestNubank("3", "Compra aprovada", "Compra de R$ 230,00 APROVADA em SUPERMERCADO BOM PRECO para o cartão com final 1234.", at(4))
            .ingestNubank("4", "Estorno", "O estorno de R$ 12,00 da compra em IFOOD *IFOOD foi realizado.", at(9))
            .ingestNubank("5", "Compra aprovada", "Compra de R$ 99,00 APROVADA em LOJA DE ROUPAS para o cartão com final 1234.", at(20, 11))
            .markFixedPaid(netflix, "2026-11")
    }

    @Test fun entriesAddUpToTheBucket() {
        for (m in listOf(dec, "2026-11")) {
            val s = Budget.summary(d, m)
            s.buckets.forEach { b ->
                val sum = Budget.bucketEntries(d, m, b.bucket.id).sumOf { it.amount }
                assertEquals("${b.bucket.id} $m", b.used, sum, 0.001)
            }
        }
        val estilo = Budget.bucketEntries(d, dec, "estilo")
        assertTrue(estilo.any { it.amount < 0 })                 // estorno abate
        assertTrue(estilo.any { it.fixed?.id == "nf" && !it.paid }) // fixo de dezembro ainda não pago
        assertTrue(Budget.bucketEntries(d, dec, "essenciais").any { it.label.startsWith("Supermercado") })
    }

    @Test fun promptHasTheBucketData() {
        val p = ClaudeAdvisor.buildPrompt(d, dec, "estilo", LocalDate.of(2026, 12, 13))
        assertTrue(p, "POTE ANALISADO: Estilo de vida" in p)
        assertTrue(p, "dia 13 de 31" in p)
        assertTrue(p, "Netflix" in p)
        assertTrue(p, "Ifood" in p)
        assertTrue(p, "-R$" in p || "−R$" in p || "R$ -" in p)        // o estorno aparece negativo
        assertTrue(p, "MESES ANTERIORES" in p && "2026-11" in p)
        assertFalse(p, "Supermercado" in p)                       // é de outro pote
        assertFalse(p, "cartão com final" in p)                   // não manda o texto bruto da notificação
    }

    @Test fun fullRequestHasInstructionsAndData() {
        val r = ClaudeAdvisor.fullRequest(d, dec, "estilo", LocalDate.of(2026, 12, 13))
        assertTrue(r.startsWith("Seja meu coach financeiro"))
        assertTrue(r, "## Onde dá para economizar" in r)
        assertTrue(r, "POTE ANALISADO: Estilo de vida" in r)
        assertTrue(r, r.trimEnd().endsWith("onde dá para diminuir."))
    }

    @Test fun storeKeepsOnePerBucketAndMonth() {
        var x = ClaudeAdvisor.store(d, dec, "estilo", "a", 10.0, 1)
        x = ClaudeAdvisor.store(x, dec, "estilo", "b", 12.0, 2)
        x = ClaudeAdvisor.store(x, dec, "essenciais", "c", 5.0, 3)
        assertEquals(2, x.analyses.size)
        assertEquals("b", x.analyses.first { it.bucketId == "estilo" }.text)
    }
}
