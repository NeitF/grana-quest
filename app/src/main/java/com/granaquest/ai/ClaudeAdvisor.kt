package com.granaquest.ai

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import com.granaquest.data.AppData
import com.granaquest.data.Categories
import com.granaquest.data.Strategies
import com.granaquest.logic.Budget
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Análise de um pote com o Claude usando a SUA assinatura: o app monta o pedido completo
 * e entrega ao app do Claude (ou copia, para colar em claude.ai). Nada é cobrado à parte.
 */
object ClaudeAdvisor {
    const val CLAUDE_PACKAGE = "com.anthropic.claude"

    // ---------- Montagem do pedido ----------

    private val pt = Locale.forLanguageTag("pt-BR")
    private fun brl(v: Double): String = NumberFormat.getCurrencyInstance(pt).format(v).replace(' ', ' ')
    private val dayFmt = DateTimeFormatter.ofPattern("dd/MM")

    val INSTRUCTIONS = """
        Seja meu coach financeiro. Uso o Grana Quest, um app de finanças pessoais gamificado, e abaixo estão os gastos de UM pote do meu orçamento num mês.
        Analise com calma e responda com uma análise prática.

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
        - Estornos e resgates aparecem com valor negativo e já foram descontados.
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

    /** O pedido completo: instruções + dados, pronto para colar numa conversa nova do Claude. */
    fun fullRequest(d: AppData, month: String, bucketId: String, today: LocalDate = LocalDate.now()): String =
        INSTRUCTIONS + "\n\n---\n\n" + buildPrompt(d, month, bucketId, today)

    /**
     * Copia o pedido e abre o app do Claude com ele. Se o app não estiver instalado, abre a lista de
     * compartilhamento. Devolve false se nada pôde ser aberto (o texto continua copiado).
     */
    fun sendToClaude(context: Context, text: String): Boolean {
        copy(context, text)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        return try {
            context.startActivity(Intent(send).setPackage(CLAUDE_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(Intent.createChooser(send, "Enviar para o Claude").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        }
    }

    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Grana Quest", text))
    }

    fun clipboardText(context: Context): String? {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()?.ifEmpty { null }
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
