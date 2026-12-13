package com.granaquest.data

import com.granaquest.logic.Budget
import com.granaquest.nubank.Categorizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Decide se uma cobrança (notificação ou linha de CSV) é o pagamento de um gasto fixo,
 * para não contar a mesma despesa duas vezes.
 *
 *  1. Nome bate e valor bate  -> vincula direto (já estava contabilizado).
 *  2. Nome bate, valor diferente -> vincula provisoriamente e PERGUNTA (preço subiu? ou é outra cobrança?).
 *  3. Nome não bate, mas o valor é idêntico a um único fixo em aberto -> vincula e pede confirmação.
 *  Fixo removido não está ativo no mês, então a cobrança volta a contar normalmente.
 */
object FixedMatcher {
    private val STOP = setOf(
        "conta", "contas", "plano", "mensal", "mensalidade", "aula", "aulas", "pagamento", "assinatura",
        "servico", "servicos", "compra", "fatura", "cartao", "taxa", "das", "dos", "para",
    )
    private val parcelaRe = Regex("""(?i)\s*-?\s*parcela\s+\d+\s*/\s*\d+""")

    fun stripParcela(s: String): String = parcelaRe.replace(s, "").trim()

    /** Palavras só com letras, 3+ caracteres: "Dl*Spotify P4778" -> [spotify]. */
    fun tokens(s: String): List<String> =
        Categorizer.key(stripParcela(s)).split(' ')
            .map { t -> t.filter { it.isLetter() } }
            .filter { it.length >= 3 }

    fun learnKey(merchant: String): String = tokens(merchant).joinToString(" ")

    fun cents(v: Double): Long = (abs(v) * 100).roundToLong()

    fun excludeKey(merchant: String, amount: Double) = "${learnKey(merchant)}|${cents(amount)}"

    /** Diferença de centavos (ex.: 309,89 x 309,87) conta como o mesmo valor. */
    fun close(a: Double, b: Double): Boolean = abs(a - b) <= max(0.05, abs(b) * 0.003)

    fun nameMatches(f: FixedExpense, merchant: String): Boolean {
        val mt = tokens(merchant)
        if (mt.isEmpty()) return false
        val mk = mt.joinToString(" ")
        val mc = mt.joinToString("")
        if (f.matchKeys.any { it.isNotBlank() && mk.contains(it) }) return true
        val ft = tokens(f.name).filter { it !in STOP }
        if (ft.isEmpty()) return false
        val fc = ft.joinToString("")
        if (fc.length >= 4 && mc.contains(fc)) return true
        if (ft.any { it.length >= 5 && mc.contains(it) }) return true
        return mt.any { m ->
            ft.any { f2 -> (m.length >= 4 && f2.startsWith(m)) || (f2.length >= 5 && m.startsWith(f2)) }
        }
    }

    private fun AppData.linkedTxn(f: FixedExpense, month: String): Txn? =
        payments.firstOrNull { it.fixedId == f.id && it.month == month }?.txnId
            ?.let { id -> txns.firstOrNull { it.id == id } }

    /** Fixo livre para receber a cobrança: sem pagamento, marcado à mão, ou (se [weakOk]) com vínculo ainda não confirmado. */
    private fun AppData.available(f: FixedExpense, month: String, weakOk: Boolean): Boolean {
        val t = linkedTxn(f, month) ?: return true
        return weakOk && t.linkNote != null
    }

    fun apply(d: AppData, t: Txn): Pair<AppData, Txn> {
        if (t.type != TxnType.EXPENSE || t.amount <= 0 || t.fixedId != null) return d to t
        if (Regex("""(?i)parcela\s+\d+\s*/\s*\d+""").containsMatchIn(t.description)) return d to t
        val m = Budget.monthOf(t.date)
        val active = d.fixed.filter { Budget.isActive(it, m) }
        if (active.isEmpty()) return d to t
        val ex = excludeKey(t.description, t.amount)
        val byName = active.filter { ex !in it.excludes && nameMatches(it, t.description) }

        byName.filter { close(t.amount, it.amount) && d.available(it, m, weakOk = true) }
            .minByOrNull { abs(it.amount - t.amount) }
            ?.let { return link(d, t, it, null) }

        byName.filter { d.available(it, m, weakOk = false) }
            .minByOrNull { abs(it.amount - t.amount) }
            ?.let { return link(d, t, it, LINK_MISMATCH) }

        if (byName.isEmpty()) {
            val byAmount = active.filter { ex !in it.excludes && close(t.amount, it.amount) && d.available(it, m, weakOk = false) }
            if (byAmount.size == 1) return link(d, t, byAmount.first(), LINK_BY_AMOUNT)
        }
        return d to t
    }

    private fun link(d: AppData, t: Txn, f: FixedExpense, note: String?): Pair<AppData, Txn> {
        val m = Budget.monthOf(t.date)
        val prev = d.payments.firstOrNull { it.fixedId == f.id && it.month == m }
        var txns = d.txns
        // Um vínculo provisório anterior perde o lugar para a cobrança que bate nome e valor.
        prev?.txnId?.let { oldId ->
            txns = txns.map {
                if (it.id == oldId) it.copy(
                    fixedId = null, linkNote = null, needsReview = true,
                    categoryId = Categorizer.guess(it.description, false, d.settings.merchantRules),
                ) else it
            }
        }
        val payments = d.payments.filter { !(it.fixedId == f.id && it.month == m) } +
            FixedPayment(f.id, m, t.amount, t.id, t.date)
        var nd = d.copy(txns = txns, payments = payments)
        if (note == null) nd = nd.learnDueDay(f.id, t.date)
        return nd to t.copy(fixedId = f.id, categoryId = f.categoryId, linkNote = note)
    }
}

/** O vencimento do fixo passa a ser o dia em que a cobrança de fato caiu. */
fun AppData.learnDueDay(fixedId: String, date: Long): AppData {
    val day = Budget.dateOf(date).dayOfMonth
    return copy(fixed = fixed.map { if (it.id == fixedId && it.dueDay != day) it.copy(dueDay = day) else it })
}
