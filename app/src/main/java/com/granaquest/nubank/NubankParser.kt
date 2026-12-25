package com.granaquest.nubank

import java.text.Normalizer

/**
 * Interpreta o texto das notificações do app do Nubank.
 * Não existe API pública do Nubank para pessoa física, então lemos as notificações
 * de compra/Pix que chegam no celular.
 */
object NubankParser {
    const val PACKAGE = "com.nu.production"

    sealed interface Result {
        /** [installments] > 1 = compra parcelada; [amount] é o total, [perInstallment] o valor da parcela se veio no texto. */
        data class Expense(
            val amount: Double,
            val merchant: String,
            val transfer: Boolean,
            val installments: Int = 1,
            val perInstallment: Double? = null,
        ) : Result
        data class Refund(val amount: Double, val merchant: String) : Result
        data class Income(val amount: Double, val from: String) : Result
        data class Saving(val amount: Double) : Result
        /** Dinheiro que saiu da caixinha/aplicação e voltou para a conta. */
        data class Withdrawal(val amount: Double) : Result
        data class Ignored(val reason: String) : Result
    }

    private val amountRe = Regex("""R\$\s*(\d{1,3}(?:\.\d{3})+(?:,\d{1,2})?|\d+(?:,\d{1,2})?)""")

    private val NEGATIVE = listOf(
        "recusad", "negad", "nao aprovad", "nao foi aprovad", "nao autorizad", "falhou", "nao concluid",
    )
    private val REFUND = listOf("estorn", "reembols", "devolvid", "devolucao", "cancelad")
    private val installmentsRe = Regex("""\b(\d{1,2})\s*(?:x\b|vezes|parcelas)""", RegexOption.IGNORE_CASE)
    private val perInstallmentRe =
        Regex("""\b\d{1,2}\s*x\s*de\s*R\$\s*(\d{1,3}(?:\.\d{3})+(?:,\d{1,2})?|\d+(?:,\d{1,2})?)""", RegexOption.IGNORE_CASE)
    private val SAVING = listOf("guardou", "guardad", "caixinha", "aplicou", "aplicacao", "investiu")
    private val withdrawalRe = Regex("""resgat|(?:retir(?:ou|ad[ao])|tirou)\b.*\bcaixinha|caixinha\b.*\bretirad""")
    /** Resgate que ainda não aconteceu ou que não é de dinheiro guardado. */
    private val NOT_WITHDRAWN = listOf("cancelad", "agendad", "cashback", "pontos", "cupom", "promo", "oferta", "beneficio", "premio")
    private val withdrawnRe = Regex("""resgatou|resgatad|retirou|retirad|tirou|resgate.*(?:realizad|conclui|efetuad|sucesso|feito|caiu|na (?:sua )?conta)""")
    private val INCOME = listOf("recebeu", "recebid", "deposito", "chegou", "caiu na sua conta")
    private val SOFT_IGNORE = listOf(
        "limite", "cashback", "rendeu", "rendimento", "emprestimo", "cobranca", "agendad",
        "vence", "lembrete", "disponivel", "oferta", "promo", "convite",
    )
    private val GENERIC_EXPENSE = listOf("compra", "pagamento", "pix", "transferencia", "debito", "saque", "pagou")

    fun norm(s: String): String =
        Normalizer.normalize(s.replace(' ', ' '), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("\\s+"), " ")
            .trim()

    fun toDouble(raw: String): Double? = raw.replace(".", "").replace(',', '.').toDoubleOrNull()

    /** Primeiro valor em R$ do texto. */
    fun amountIn(s: String): Double? = amountRe.find(s)?.groupValues?.get(1)?.let(::toDouble)

    private fun isStrongExpense(n: String): Boolean =
        ("compra" in n && ("aprovad" in n || "realizad" in n || "efetuad" in n)) ||
            "enviou" in n || "pix enviado" in n || "transferencia enviada" in n ||
            "transferencia realizada" in n || "pix realizado" in n || "pagamento realizado" in n ||
            "pagamento efetuado" in n || "pagamento aprovado" in n || "voce pagou" in n

    fun parse(title: String, text: String): Result {
        val t = title.replace(' ', ' ').trim()
        val x = text.replace(' ', ' ').trim()
        val src = if (amountRe.containsMatchIn(x)) x else "$t. $x"
        val m = amountRe.find(src) ?: return Result.Ignored("sem valor em R$")
        val amount = toDouble(m.groupValues[1]) ?: return Result.Ignored("valor inválido")
        if (amount <= 0) return Result.Ignored("valor zero")

        val n = norm("$t. $x")
        NEGATIVE.firstOrNull { it in n }?.let { return Result.Ignored("não aprovada ($it)") }
        if (!isStrongExpense(n) && withdrawalRe.containsMatchIn(n)) {
            NOT_WITHDRAWN.firstOrNull { it in n }?.let { return Result.Ignored("resgate não contado ($it)") }
            return if (norm(t) == "resgate" || withdrawnRe.containsMatchIn(n)) Result.Withdrawal(amount)
            else Result.Ignored("aviso sobre resgate")
        }
        if (REFUND.any { it in n }) {
            return Result.Refund(amount, counterpartExpense(src) ?: counterpartIncome(src) ?: t.ifBlank { "Nubank" })
        }
        if ("fatura" in n && "compra" !in n) return Result.Ignored("aviso ou pagamento de fatura")
        if (SAVING.any { it in n }) return Result.Saving(amount)

        val nt = norm(t)
        val isIncome = INCOME.any { it in nt } || (!isStrongExpense(nt) && INCOME.any { it in n })
        if (isIncome) return Result.Income(amount, counterpartIncome(src) ?: t.ifBlank { "Entrada" })

        val strong = isStrongExpense(n)
        if (!strong) {
            SOFT_IGNORE.firstOrNull { it in n }?.let { return Result.Ignored("aviso, não é gasto ($it)") }
            if (GENERIC_EXPENSE.none { it in n }) return Result.Ignored("tipo de notificação não reconhecido")
        }
        val transfer = "pix" in n || "transferencia" in n || "enviou" in n
        val parts = installmentsRe.find(src)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 2..48 && !transfer } ?: 1
        val per = if (parts > 1) perInstallmentRe.find(src)?.groupValues?.get(1)?.let(::toDouble) else null
        return Result.Expense(amount, counterpartExpense(src) ?: t.ifBlank { "Nubank" }, transfer, parts, per)
    }

    private val STOP = """(?=\s+(?:em\s+)?\d{1,2}\s*x\b|\s+(?:para|com|no|usando|pelo)\s+(?:o\s+|seu\s+)?cart|\s+no\s+valor|\s+de\s+R\$|\s+foi\b|\s+com\s+sucesso|\s+às?\s+\d|\.\s|\.$|,\s|$)"""
    private val expensePatterns = listOf(
        Regex("""aprovad[ao]\s+(?:em|no|na)\s+(.+?)$STOP""", RegexOption.IGNORE_CASE),
        Regex("""\bem\s+(?!\d+x\b)(.+?)$STOP""", RegexOption.IGNORE_CASE),
        Regex("""\bpara\s+(?!o\s+cart)(.+?)$STOP""", RegexOption.IGNORE_CASE),
    )
    private val incomePatterns = listOf(
        Regex("""\b(?:de|por)\s+(?!R\$)(\p{L}.+?)$STOP""", RegexOption.IGNORE_CASE),
    )

    private fun firstMatch(src: String, patterns: List<Regex>): String? {
        for (p in patterns) {
            val g = p.find(src)?.groupValues?.get(1)?.let(::clean)
            if (!g.isNullOrBlank() && !g.startsWith("R$")) return g
        }
        return null
    }

    fun counterpartExpense(src: String) = firstMatch(src, expensePatterns)
    fun counterpartIncome(src: String) = firstMatch(src, incomePatterns)

    fun clean(s: String): String {
        val c = s.trim().trimEnd('.', ',', ';', '!', ' ').replace(Regex("\\s+"), " ").take(48)
        val letters = c.filter { it.isLetter() }
        return if (letters.isNotEmpty() && letters.all { it.isUpperCase() }) titleCase(c) else c
    }

    /** "PAG*STEAM" -> "Pag*Steam": maiúscula no início de cada pedaço de letras. */
    private fun titleCase(s: String): String {
        val sb = StringBuilder()
        var prevLetter = false
        for (c in s.lowercase()) {
            sb.append(if (c.isLetter() && !prevLetter) c.titlecase() else c.toString())
            prevLetter = c.isLetter() || c.isDigit()
        }
        return sb.toString()
    }
}
