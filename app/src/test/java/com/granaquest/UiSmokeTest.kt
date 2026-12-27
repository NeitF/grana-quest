package com.granaquest

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.granaquest.data.Repository
import com.granaquest.data.ingestNubank
import com.granaquest.data.FixedExpense
import com.granaquest.logic.Budget
import com.granaquest.logic.seedReminders
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Abre o app de verdade (Robolectric), faz o onboarding e passa por todas as abas. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class UiSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()


    @Test fun onboardingAndTabs() {
        rule.onNodeWithText("Grana Quest").assertIsDisplayed()
        rule.onNodeWithText("🕊️  Lembre-se do que realmente importa").assertIsDisplayed()
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("5000")
        rule.onNodeWithText("Começar a jornada").performScrollTo().performClick()
        rule.waitForIdle()

        // Primeira conquista aparece logo após cadastrar a renda
        rule.onNodeWithText("Conquista desbloqueada!").assertIsDisplayed()
        rule.onNodeWithText("Boa! 🎉").performClick()

        // Simula notificações do Nubank chegando
        val repo = Repository.get(rule.activity)
        val now = System.currentTimeMillis()
        val month = Budget.monthOf(LocalDate.now())
        repo.update {
            it.copy(fixed = it.fixed + FixedExpense(name = "Aluguel", amount = 1500.0, categoryId = "moradia", dueDay = 5, startMonth = month))
                .ingestNubank("a", "Compra aprovada", "Compra de R$ 42,90 APROVADA em IFOOD *IFOOD para o cartão com final 1234.", now)
                .ingestNubank("b", "Compra aprovada", "Compra de R$ 230,00 APROVADA em SUPERMERCADO BOM PRECO para o cartão com final 1234.", now)
                .ingestNubank("c", "Dinheiro guardado", "Você guardou R$ 500,00 na caixinha Reserva.", now)
        }
        rule.waitForIdle()
        if (rule.onAllNodesWithText("Boa! 🎉").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithText("Boa! 🎉").performClick()
        }

        rule.onNodeWithText("Pode gastar hoje").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("🕊️  Lembre-se do que realmente importa").performClick()
        rule.onNodeWithText("O que Jesus ensina sobre ansiedade e bens").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Voltar").performScrollTo().performClick()
        rule.onNodeWithText("Pode gastar hoje").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("💰 Para onde vai sua renda").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Sobram no fim do mês").performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("Fixos a pagar").onFirst().performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("inclui R$ 1.500,00 de fixos a pagar: Aluguel").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Essenciais · 50%").performScrollTo().assertIsDisplayed()

        // Tocar no pote abre os lançamentos do mês
        rule.onNodeWithText("Essenciais · 50%").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Por categoria").assertIsDisplayed()
        rule.onAllNodesWithText("Aluguel").onFirst().performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("Supermercado Bom Preco").onFirst().performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("✨ Análise com Claude").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Enviar para o Claude").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Só copiar o pedido").performScrollTo().performClick()
        val clip = (rule.activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
            .primaryClip!!.getItemAt(0).text.toString()
        org.junit.Assert.assertTrue(clip.startsWith("Seja meu coach financeiro") && "Supermercado Bom Preco" in clip)
        // Simula copiar a resposta do Claude e colar no app
        (rule.activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
            .setPrimaryClip(android.content.ClipData.newPlainText("r", "## Onde está o dinheiro\n- **Aluguel**: R$ 1.500,00"))
        rule.onNodeWithText("📋 Colar resposta do Claude").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Onde está o dinheiro").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("‹ Início").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Pode gastar hoje").performScrollTo().assertIsDisplayed()

        // Medidor de saúde financeira: resumo no Início e detalhe na tela do mês
        rule.onNodeWithText("🩺 Saúde financeira").performScrollTo().performClick()
        rule.waitForIdle()
        if (LocalDate.now().dayOfMonth >= com.granaquest.logic.Healths.MIN_DAY) {
            rule.onNodeWithText("Respeitar os limites").performScrollTo().assertIsDisplayed()
        } else {
            rule.onNodeWithText("Medindo…", substring = true).performScrollTo().assertIsDisplayed()
        }
        rule.onNodeWithText("‹ Início").performScrollTo().performClick()
        rule.waitForIdle()

        // Balanço: tira o primeiro snapshot e vê a comparação com um mês anterior
        rule.onNodeWithText("📊 Balanço patrimonial").performScrollTo().performClick()
        rule.waitForIdle()
        // Nos primeiros dias do mês a tela pode abrir no mês anterior; aqui o app acabou de ser instalado.
        rule.onNodeWithText("📸 Tirar snapshot", substring = true).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Faltam preencher 2 valores.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Salvar snapshot").assertIsNotEnabled()
        rule.onNode(hasSetTextAction() and hasText("Dinheiro em conta", substring = true)).performScrollTo().performTextInput("2000")
        rule.onNode(hasSetTextAction() and hasText("Fatura do cartão em aberto", substring = true)).performScrollTo().performTextInput("300")
        rule.onNodeWithText("Salvar snapshot").performScrollTo().performClick()
        rule.waitForIdle()
        // 2000 em conta + 500 da caixinha − 300 de fatura
        org.junit.Assert.assertEquals(2200.0, repo.data.value.snapshots.single().net, 0.001)
        rule.onAllNodesWithText("R$ 2.200,00").onFirst().performScrollTo().assertIsDisplayed()
        val before = Budget.ym(month).minusMonths(1).toString()
        repo.update { d ->
            val cur = d.snapshots.single()
            d.copy(snapshots = listOf(cur.copy(month = before, items = cur.items.map { if (it.kind.debt) it.copy(value = 800.0) else it }), cur))
        }
        rule.waitForIdle()
        rule.onNodeWithText("▲ AVANÇOU").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Evolução do patrimônio").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("O que você deve").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Mês a mês").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("‹ Início").performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Gastos").performClick()
        rule.onNodeWithText("Para conferir (3)").assertIsDisplayed()

        rule.onNodeWithText("Fixos").performClick()
        rule.onNodeWithText("+ Adicionar gasto fixo").assertIsDisplayed()

        // Contas: cadastra duas, informa o pagamento e confere o saldo
        rule.onNodeWithText("Contas").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("Itaú").onFirst().performScrollTo().performClick()
        rule.onNode(hasSetTextAction() and hasText("Saldo: Itaú", substring = true)).performScrollTo().performTextInput("5000")
        rule.onNode(hasSetTextAction() and hasText("Saldo: Nubank", substring = true)).performScrollTo().performTextInput("100")
        rule.onNodeWithText("Salvar contas").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("R$ 5.100,00").performScrollTo().assertIsDisplayed()
        rule.onNode(hasText("Informar pagamento") or hasText("Ainda não estão: informar agora")).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("Total da fatura do Nubank", substring = true)).performScrollTo().performTextInput("1200")
        // O aluguel não aparece na fatura: marca como Pix e entra no total
        repo.update { d -> d.copy(fixed = d.fixed.map { it.copy(startMonth = Budget.ym(month).minusMonths(1).toString()) }) }
        rule.waitForIdle()
        rule.onNodeWithText("Aluguel").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("R$ 2.700,00").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Paguei, descontar").performScrollTo().performClick()
        rule.waitForIdle()
        org.junit.Assert.assertEquals(-2700.0, repo.data.value.accountMoves.single { it.lines.isNotEmpty() }.amount, 0.001)
        rule.onNodeWithText("Movimentos").performScrollTo().assertIsDisplayed()

        // Desejos: adiciona um jogo e recebe o veredito
        rule.onNodeWithText("Desejos").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("+ Adicionar desejo").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("O que você quer", substring = true)).performTextInput("Jogo novo")
        rule.onNode(hasSetTextAction() and hasText("Preço", substring = true)).performTextInput("90")
        rule.onNodeWithText("Salvar desejo").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Jogo novo").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Cabe à vista em Estilo de vida.", substring = true).performScrollTo().assertIsDisplayed()

        // Próximos meses: digita o total de uma fatura e ele entra na previsão
        rule.onNodeWithText("Toque para ver a previsão e trazer suas faturas ›").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Digitar o total das faturas").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onAllNodes(hasSetTextAction()).onFirst().performScrollTo().performTextInput("432,10")
        rule.onNodeWithText("Salvar faturas").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Você já deve em parcelas", substring = true).performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithText("R$ 432,10").onFirst().performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("‹ Desejos").performScrollTo().performClick()
        rule.waitForIdle()

        // Lembretes: o app atualizado já traz o Imposto de Renda; cadastra o IPVA pela sugestão
        repo.update { it.seedReminders(LocalDate.now(), now) }
        rule.onNodeWithText("Início").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Toque para ver os lembretes ›").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Declaração do Imposto de Renda").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("IPVA").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("Valor (se souber)", substring = true)).performScrollTo().performTextInput("300")
        rule.onNodeWithText("Salvar lembrete").performScrollTo().performClick()
        rule.waitForIdle()
        org.junit.Assert.assertEquals(300.0, repo.data.value.reminders.single { it.title == "IPVA" }.amount!!, 0.001)
        rule.onNodeWithText("‹ Início").performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("🏆 Toque para ver as conquistas ›").performScrollTo().performClick()
        rule.onAllNodesWithText("Primeiro passo").onFirst().performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("‹ Início").performClick()

        rule.onNodeWithText("Ajustes").performClick()
        rule.onNodeWithText("🧭 Estratégia").assertIsDisplayed()
        rule.onNodeWithText("🕊️  Lembre-se do que realmente importa").assertIsDisplayed()
    }
}
