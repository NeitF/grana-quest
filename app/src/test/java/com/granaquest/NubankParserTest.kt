package com.granaquest

import com.granaquest.nubank.Categorizer
import com.granaquest.nubank.CsvImport
import com.granaquest.nubank.NubankParser
import com.granaquest.nubank.NubankParser.Result
import com.granaquest.data.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NubankParserTest {
    private fun expense(title: String, text: String): Result.Expense {
        val r = NubankParser.parse(title, text)
        assertTrue("esperava gasto, veio $r", r is Result.Expense)
        return r as Result.Expense
    }

    @Test fun creditCardPurchase() {
        val r = expense("Compra aprovada", "Compra de R$ 25,90 APROVADA em PADARIA PAO QUENTE para o cartão com final 1234.")
        assertEquals(25.90, r.amount, 0.001)
        assertEquals("Padaria Pao Quente", r.merchant)
        assertEquals(false, r.transfer)
    }

    @Test fun debitPurchase() {
        val r = expense("Compra no débito aprovada", "Compra de R$ 12,50 no débito APROVADA em UBER *TRIP.")
        assertEquals(12.50, r.amount, 0.001)
        assertEquals("Uber *Trip", r.merchant)
        assertEquals("transporte", Categorizer.guess(r.merchant, r.transfer, emptyMap()))
    }

    @Test fun thousandsAndNbsp() {
        val r = expense("Compra aprovada", "Compra de R$ 1.234,56 APROVADA em MAGAZINE LUIZA.")
        assertEquals(1234.56, r.amount, 0.001)
        assertEquals("compras", Categorizer.guess(r.merchant, false, emptyMap()))
    }

    @Test fun pixSent() {
        val r = expense("Transferência enviada", "Você enviou uma transferência de R$ 1.250,00 para JOAO DA SILVA.")
        assertEquals(1250.0, r.amount, 0.001)
        assertEquals("Joao Da Silva", r.merchant)
        assertTrue(r.transfer)
        assertEquals("transferencias", Categorizer.guess(r.merchant, r.transfer, emptyMap()))
    }

    @Test fun pixSentAlternative() {
        val r = expense("Pix enviado", "Seu Pix de R$ 45,00 para Fulano Tal foi enviado com sucesso.")
        assertEquals(45.0, r.amount, 0.001)
        assertEquals("Fulano Tal", r.merchant)
    }

    @Test fun pixReceivedIsIncome() {
        val r = NubankParser.parse("Transferência recebida", "Você recebeu uma transferência de R$ 50,00 de MARIA SOUZA.")
        assertTrue(r is Result.Income)
        r as Result.Income
        assertEquals(50.0, r.amount, 0.001)
        assertEquals("Maria Souza", r.from)
    }

    @Test fun pixReceivedMentioningSender() {
        val r = NubankParser.parse("Pix recebido", "Você recebeu um Pix de R$ 80,00 enviado por Carlos.")
        assertTrue("$r", r is Result.Income)
    }

    @Test fun savingInCaixinha() {
        val r = NubankParser.parse("Dinheiro guardado", "Você guardou R$ 200,00 na caixinha Viagem.")
        assertTrue(r is Result.Saving)
        assertEquals(200.0, (r as Result.Saving).amount, 0.001)
    }

    @Test fun ignoredOnes() {
        val cases = listOf(
            "Pagamento recebido" to "Recebemos o pagamento da sua fatura de R$ 800,00.",
            "Compra recusada" to "Compra de R$ 30,00 em LOJA X recusada por saldo insuficiente.",
            "Resgate" to "Você resgatou R$ 100,00 da caixinha Reserva.",
            "Seu limite aumentou" to "Agora você tem R$ 5.000,00 de limite disponível.",
            "Fatura fechada" to "Sua fatura fechou em R$ 1.200,00 e vence dia 10.",
            "Nubank" to "Olá! Confira as novidades do app.",
        )
        for ((t, x) in cases) {
            val r = NubankParser.parse(t, x)
            assertTrue("deveria ignorar '$t': veio $r", r is Result.Ignored)
        }
    }

    @Test fun refundNotification() {
        val r = NubankParser.parse("Estorno", "O estorno de R$ 20,00 da compra em LOJA X foi realizado.")
        assertTrue("$r", r is Result.Refund)
        assertEquals("Loja X", (r as Result.Refund).merchant)
    }

    @Test fun installmentNotification() {
        val r = expense("Compra aprovada", "Compra de R$ 600,00 APROVADA em LOJA BOA em 10x para o cartão com final 1234.")
        assertEquals(10, r.installments)
        assertEquals("Loja Boa", r.merchant)
        val r2 = expense("Compra aprovada", "Compra de R$ 600,00 em 3x de R$ 200,00 APROVADA em LOJA BOA.")
        assertEquals(3, r2.installments)
        assertEquals(200.0, r2.perInstallment!!, 0.001)
    }

    @Test fun learnedRuleWins() {
        val learned = mapOf(Categorizer.key("Joao Da Silva") to "moradia")
        assertEquals("moradia", Categorizer.guess("Joao Da Silva", true, learned))
        assertEquals("restaurante", Categorizer.guess("IFOOD *IFOOD", false, emptyMap()))
        assertEquals("assinaturas", Categorizer.guess("NETFLIX.COM", false, emptyMap()))
        assertEquals("compras", Categorizer.guess("MERCADOLIVRE*VENDEDOR", false, emptyMap()))
        assertEquals("mercado", Categorizer.guess("SUPERMERCADO BOM PRECO", false, emptyMap()))
    }

    @Test fun csvCard() {
        val csv = "date,title,amount\n2026-12-01,Padaria Central,12.50\n2026-12-03,Pagamento recebido,-500.00\n2026-12-04,\"Loja, com virgula\",30.00\n"
        val list = CsvImport.parse(csv, emptyMap())
        assertEquals(2, list.size)
        assertEquals(12.50, list[0].amount, 0.001)
        assertEquals("Loja, com virgula", list[1].description)
    }

    @Test fun csvAccount() {
        val csv = "Data,Valor,Identificador,Descrição\n" +
            "01/12/2026,-45.90,a1,Compra no débito - IFOOD\n" +
            "02/12/2026,3000.00,a2,Transferência recebida pelo Pix - EMPRESA LTDA\n" +
            "03/12/2026,-800.00,a3,Pagamento de fatura\n" +
            "04/12/2026,-200.00,a4,Aplicação RDB\n"
        val list = CsvImport.parse(csv, emptyMap())
        assertEquals(3, list.size)
        assertEquals("restaurante", list[0].categoryId)
        assertEquals(TxnType.INCOME, list[1].type)
        assertEquals("reserva", list[2].categoryId)
    }
}
