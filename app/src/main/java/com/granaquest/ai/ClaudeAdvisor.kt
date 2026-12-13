package com.granaquest.ai

import android.content.Context
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.OverloadedException
import com.anthropic.errors.PaymentRequiredException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import com.granaquest.data.AppData
import com.granaquest.data.Categories
import com.granaquest.data.Strategies
import com.granaquest.logic.Budget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.NumberFormat
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Análise de um pote do mês com o Claude (Sonnet 5.5, esforço alto). */
object ClaudeAdvisor {
    const val MODEL = "claude-sonnet-5-5"

    // ---------- Chave da API: fica só no aparelho, fora do backup ----------

    private fun keyFile(ctx: Context) = File(ctx.noBackupFilesDir, "claude_api_key")

    fun getKey(ctx: Context): String? = keyFile(ctx).takeIf { it.exists() }?.readText()?.trim()?.ifEmpty { null }

    fun setKey(ctx: Context, key: String) = keyFile(ctx).writeText(key.trim())

    fun clearKey(ctx: Context) {
        keyFile(ctx).delete()
    }

    // ---------- Montagem do pedido ----------

    private val pt = Locale.forLanguageTag("pt-BR")
    private fun brl(v: Double): String = NumberFormat.getCurrencyInstance(pt).format(v).replace(' ', ' ')
    private val dayFmt = DateTimeFormatter.ofPattern("dd/MM")

    val SYSTEM = """
        Você é o coach financeiro do Grana Quest, um app de finanças pessoais gamificado, falando com uma pessoa no Brasil.
        Você recebe os gastos de UM pote do orçamento num mês e responde com uma análise prática.

        Estrutura da resposta:
        ## Onde está o dinheiro
        As 3 a 5 maiores fontes de gasto (categoria ou comerciante), com valor e % do pote.
        ## Onde dá para economizar
        Cortes concretos e realistas, cada um com a economia mensal estimada em R$. Separe o que é gasto fixo (cancelar, renegociar, trocar de plano) do que é hábito (frequência, valor médio). Só aponte padrões que os dados mostram: assinaturas parecidas, delivery frequente, parcelas que comprometem os próximos meses, compras por impulso.
        ## O que está ok
        O que não vale a pena cortar, em uma ou duas linhas.
        ## Missão do próximo mês
        Uma meta simples e mensurável, com valor.

        Regras:
        - Baseie-se só nos dados enviados; nunca invente lançamentos ou valores.
        - Se o mês ainda está em andamento, diga isso e projete o fim do mês pelo ritmo atual.
        - Estornos aparecem com valor negativo e já foram descontados.
        - Não recomende produtos de investimento específicos.
        - Português do Brasil, tom direto e encorajador, até 350 palavras. Use ## para títulos, "- " para listas e **negrito** para valores. Sem tabelas.
    """.trimIndent()

    /** O texto com os dados do pote que vai para o Claude. Não inclui chaves, notificações brutas nem dados de outros potes além do total. */
    fun buildPrompt(d: AppData, month: String, bucketId: String, today: LocalDate = LocalDate.now()): String {
        val s = Budget.summary(d, month)
        val bs = s.buckets.first { it.bucket.id == bucketId }
        val ym = Budget.ym(month)
        val entries = Budget.bucketEntries(d, month, bucketId)
        val sb = StringBuilder()

        val monthName = ym.month.getDisplayName(java.time.format.TextStyle.FULL, pt) + " de " + ym.year
        val progress = when {
            Budget.monthOf(today) == month -> "mês em andamento: dia ${today.dayOfMonth} de ${ym.lengthOfMonth()}"
            today.isBefore(ym.atDay(1)) -> "mês futuro"
            else -> "mês fechado"
        }
        sb.appendLine("Mês: $monthName ($progress)")
        sb.appendLine("Renda do mês: ${brl(s.income)}")
        sb.appendLine("Estratégia: ${s.strategy.name} (" + s.buckets.joinToString(", ") { "${it.bucket.name} ${it.bucket.percent}%" } + ")")
        sb.appendLine()
        sb.appendLine("POTE ANALISADO: ${bs.bucket.name} (${bs.bucket.percent}% da renda)")
        sb.appendLine("Limite: ${brl(bs.limit)} · Usado: ${brl(bs.used)} · " +
            if (bs.remaining >= 0) "Sobra: ${brl(bs.remaining)}" else "Estourou em ${brl(-bs.remaining)}")
        s.buckets.filter { it.bucket.id != bucketId }.forEach {
            sb.appendLine("(Outro pote: ${it.bucket.name} usou ${brl(it.used)} de ${brl(it.limit)})")
        }

        sb.appendLine()
        sb.appendLine("TOTAL POR CATEGORIA:")
        entries.groupBy { it.categoryId }.mapValues { (_, v) -> v.sumOf { it.amount } }
            .entries.sortedByDescending { it.value }
            .forEach { (cat, v) ->
                val pct = if (bs.used > 0) " (${(v / bs.used * 100).toInt()}%)" else ""
                sb.appendLine("- ${Categories.byId(cat).name}: ${brl(v)}$pct")
            }

        val fixed = entries.filter { it.fixed != null }
        if (fixed.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("GASTOS FIXOS NESTE POTE (todo mês):")
            fixed.forEach {
                sb.appendLine("- ${it.label}: ${brl(it.amount)} · ${Categories.byId(it.categoryId).name} · " +
                    (if (it.paid) "pago" else "ainda não pago") + " · vence dia ${it.fixed!!.dueDay}")
            }
        }

        val txns = entries.filter { it.txn != null }.sortedBy { it.date }
        sb.appendLine()
        sb.appendLine("LANÇAMENTOS VARIÁVEIS (${txns.size}):")
        if (txns.isEmpty()) sb.appendLine("- nenhum")
        txns.forEach {
            val date = Budget.dateOf(it.date!!).format(dayFmt)
            sb.appendLine("- $date · ${it.label} · ${Categories.byId(it.categoryId).name} · ${brl(it.amount)}")
        }

        // Comparação com os meses anteriores que têm dados
        val history = (1..3).map { ym.minusMonths(it.toLong()).toString() }
            .map { m -> m to Budget.bucketEntries(d, m, bucketId).filter { it.txn != null || it.paid } }
            .filter { (_, e) -> e.isNotEmpty() }
        if (history.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("MESES ANTERIORES (mesmo pote):")
            history.forEach { (m, e) ->
                val top = e.groupBy { it.categoryId }.mapValues { (_, v) -> v.sumOf { it.amount } }
                    .entries.sortedByDescending { it.value }.take(4)
                    .joinToString(", ") { "${Categories.byId(it.key).name} ${brl(it.value)}" }
                sb.appendLine("- $m: total ${brl(e.sumOf { it.amount })} · $top")
            }
        }
        sb.appendLine()
        sb.append("Analise onde estão os maiores gastos deste pote e onde dá para diminuir.")
        return sb.toString()
    }

    fun params(prompt: String): MessageCreateParams = MessageCreateParams.builder()
        .model(MODEL)
        .maxTokens(16000L)
        .system(SYSTEM)
        .addUserMessage(prompt)
        .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.HIGH).build())
        // Se o modelo recusar (raro), o servidor tenta outro modelo automaticamente.
        .fallbacksDefault()
        .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
        .build()

    class AdvisorError(message: String) : Exception(message)

    /** Chama a API. Lança [AdvisorError] com uma mensagem pronta para mostrar. */
    suspend fun analyze(apiKey: String, prompt: String, baseUrl: String? = null): String = withContext(Dispatchers.IO) {
        val builder = AnthropicOkHttpClient.builder()
            .apiKey(apiKey)
            .timeout(Duration.ofMinutes(5))
            .maxRetries(2)
        if (baseUrl != null) builder.baseUrl(baseUrl)
        val client = builder.build()
        try {
            val msg = client.beta().messages().create(params(prompt))
            val text = msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n").trim()
            val stop = msg.stopReason().orElse(null)
            when {
                stop == BetaStopReason.REFUSAL ->
                    throw AdvisorError("O Claude não quis analisar estes dados. Tente de novo mais tarde.")
                text.isEmpty() -> throw AdvisorError("O Claude não devolveu texto. Tente de novo.")
                stop == BetaStopReason.MAX_TOKENS -> "$text\n\n(A resposta foi cortada por ser longa demais.)"
                else -> text
            }
        } catch (e: AdvisorError) {
            throw e
        } catch (e: UnauthorizedException) {
            throw AdvisorError("Chave da API inválida. Confira a chave em Ajustes › Análise com Claude.")
        } catch (e: PermissionDeniedException) {
            throw AdvisorError("Esta chave não tem permissão para usar o $MODEL.")
        } catch (e: PaymentRequiredException) {
            throw AdvisorError("Sem créditos na conta da API. Adicione créditos no Claude Console.")
        } catch (e: RateLimitException) {
            throw AdvisorError("Muitos pedidos seguidos. Espere um minuto e tente de novo.")
        } catch (e: OverloadedException) {
            throw AdvisorError("O Claude está sobrecarregado agora. Tente de novo em alguns minutos.")
        } catch (e: AnthropicServiceException) {
            val low = (e.message ?: "").lowercase()
            if ("credit" in low || "billing" in low) {
                throw AdvisorError("Sem créditos na conta da API. Adicione créditos no Claude Console.")
            }
            throw AdvisorError("Erro da API (${e.statusCode()}): ${e.message}")
        } catch (e: AnthropicIoException) {
            throw AdvisorError("Sem conexão com a internet, ou ela caiu no meio da análise.")
        } finally {
            client.close()
        }
    }

    /** Guarda a análise (uma por pote e mês, no máximo 24). */
    fun store(d: AppData, month: String, bucketId: String, text: String, used: Double, now: Long = System.currentTimeMillis()): AppData =
        d.copy(
            analyses = (d.analyses.filter { !(it.month == month && it.bucketId == bucketId) } +
                com.granaquest.data.Analysis(month, bucketId, now, text, used)).takeLast(24),
        )

    fun bucketName(d: AppData, bucketId: String): String =
        Strategies.resolve(d.settings).buckets.firstOrNull { it.id == bucketId }?.name ?: bucketId
}
