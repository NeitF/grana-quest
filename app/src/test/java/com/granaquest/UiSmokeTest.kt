package com.granaquest

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.granaquest.data.Repository
import com.granaquest.data.ingestNubank
import com.granaquest.data.FixedExpense
import com.granaquest.logic.Budget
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

        rule.onNodeWithText("Gastos").performClick()
        rule.onNodeWithText("Para conferir (3)").assertIsDisplayed()

        rule.onNodeWithText("Fixos").performClick()
        rule.onNodeWithText("+ Adicionar gasto fixo").assertIsDisplayed()

        rule.onNodeWithText("Conquistas").performClick()
        rule.onAllNodesWithText("Primeiro passo").onFirst().performScrollTo().assertIsDisplayed()

        rule.onNodeWithText("Ajustes").performClick()
        rule.onNodeWithText("🧭 Estratégia").assertIsDisplayed()
        rule.onNodeWithText("🕊️  Lembre-se do que realmente importa").assertIsDisplayed()
    }
}
