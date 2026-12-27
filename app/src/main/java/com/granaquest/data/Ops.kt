package com.granaquest.data

import com.granaquest.logic.Budget
import com.granaquest.logic.Installments
import com.granaquest.nubank.Categorizer
import com.granaquest.nubank.NubankParser
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToLong

/** Operações puras sobre os dados (fáceis de testar). */

fun AppData.upsertTxn(t: Txn): AppData {
    val i = txns.indexOfFirst { it.id == t.id }
    return copy(txns = if (i >= 0) txns.toMutableList().also { it[i] = t } else txns + t)
}

fun AppData.deleteTxn(id: String): AppData =
    copy(txns = txns.filter { it.id != id }, payments = payments.filter { it.txnId != id })

private fun AppData.addMatchKey(fixedId: String, merchant: String): AppData {
    val k = FixedMatcher.learnKey(merchant)
    if (k.length < 3) return this
    return copy(fixed = fixed.map { f ->
        if (f.id == fixedId && k !in f.matchKeys) f.copy(matchKeys = f.matchKeys + k) else f
    })
}

/**
 * Salva um lançamento vindo do editor: cuida do vínculo com gasto fixo e aprende a categoria.
 * [updateFixedAmount] = o valor do fixo passa a ser o deste lançamento (o preço mudou).
 */
fun AppData.saveTxn(old: Txn?, new: Txn, updateFixedAmount: Boolean = false): AppData {
    var d = this
    var n = new
    if (old?.fixedId != null && (old.fixedId != n.fixedId || Budget.monthOf(old.date) != Budget.monthOf(n.date))) {
        d = d.copy(payments = d.payments.filter { it.txnId != old.id })
    }
    if (n.type != TxnType.EXPENSE) n = n.copy(fixedId = null)
    n = n.copy(linkNote = null)
    val fid = n.fixedId
    if (fid != null) {
        val m = Budget.monthOf(n.date)
        val previous = d.payments.firstOrNull { it.fixedId == fid && it.month == m }
        if (previous?.txnId != null && previous.txnId != n.id) {
            d = d.copy(txns = d.txns.map { if (it.id == previous.txnId) it.copy(fixedId = null, linkNote = null) else it })
        }
        d = d.copy(payments = d.payments.filter { !(it.fixedId == fid && it.month == m) } +
            FixedPayment(fid, m, n.amount, n.id, n.date))
        d = d.addMatchKey(fid, old?.description ?: n.description).learnDueDay(fid, n.date)
        if (updateFixedAmount) d = d.copy(fixed = d.fixed.map { if (it.id == fid) it.copy(amount = n.amount) else it })
    }
    if (old != null && old.source != Source.MANUAL && old.type == TxnType.EXPENSE && n.type == TxnType.EXPENSE &&
        old.categoryId != n.categoryId && fid == null
    ) {
        d = d.learn(old.description, n.categoryId)
    }
    // Trocar a categoria de uma parcela vale para as próximas da mesma compra.
    if (old != null && old.categoryId != n.categoryId && Installments.info(old) != null) {
        d = d.copy(txns = d.txns.map {
            if (it.id != old.id && it.date > old.date && Installments.samePurchase(old, it)) it.copy(categoryId = n.categoryId) else it
        })
    }
    return d.upsertTxn(n)
}

fun AppData.learn(merchant: String, categoryId: String): AppData {
    val k = Categorizer.key(FixedMatcher.stripParcela(merchant))
    if (k.length < 2) return this
    return copy(settings = settings.copy(merchantRules = settings.merchantRules + (k to categoryId)))
}

/** ✓ na lista: confirma a categoria (e, se estiver vinculado a um fixo, confirma o vínculo só para este mês). */
fun AppData.confirmTxn(id: String): AppData {
    val t = txns.firstOrNull { it.id == id } ?: return this
    if (t.fixedId != null) return resolveFixedLink(id, FixAction.THIS_MONTH)
    return copy(txns = txns.map { if (it.id == id) it.copy(needsReview = false) else it })
}

enum class FixAction { UPDATE_FIXED, THIS_MONTH, NOT_FIXED }

/** Sua resposta à pergunta "esta cobrança é o fixo X?". */
fun AppData.resolveFixedLink(txnId: String, action: FixAction): AppData {
    val t = txns.firstOrNull { it.id == txnId } ?: return this
    val fid = t.fixedId ?: return copy(txns = txns.map { if (it.id == txnId) it.copy(needsReview = false, linkNote = null) else it })
    return when (action) {
        FixAction.UPDATE_FIXED, FixAction.THIS_MONTH -> {
            var d = addMatchKey(fid, t.description).learnDueDay(fid, t.date)
            if (action == FixAction.UPDATE_FIXED) d = d.copy(fixed = d.fixed.map { if (it.id == fid) it.copy(amount = t.amount) else it })
            d.copy(txns = d.txns.map { if (it.id == txnId) it.copy(linkNote = null, needsReview = false) else it })
        }
        FixAction.NOT_FIXED -> {
            val ex = FixedMatcher.excludeKey(t.description, t.amount)
            copy(
                payments = payments.filter { !(it.fixedId == fid && it.txnId == txnId) },
                fixed = fixed.map { if (it.id == fid && ex !in it.excludes) it.copy(excludes = it.excludes + ex) else it },
                txns = txns.map {
                    if (it.id == txnId) it.copy(
                        fixedId = null, linkNote = null, needsReview = false,
                        categoryId = Categorizer.guess(it.description, false, settings.merchantRules),
                    ) else it
                },
            )
        }
    }
}

/**
 * Marca o fixo como pago no mês. Se já existe uma cobrança desse fixo no mês que ficou solta
 * (ex.: você desmarcou e marcou de novo), ela é religada, para não contar duas vezes.
 */
fun AppData.markFixedPaid(f: FixedExpense, month: String, now: Long = System.currentTimeMillis()): AppData {
    val loose = txns.filter {
        it.type == TxnType.EXPENSE && it.fixedId == null && Budget.monthOf(it.date) == month &&
            FixedMatcher.excludeKey(it.description, it.amount) !in f.excludes &&
            FixedMatcher.nameMatches(f, it.description)
    }.minByOrNull { abs(it.amount - f.amount) }
    val others = payments.filter { !(it.fixedId == f.id && it.month == month) }
    if (loose == null) return copy(payments = others + FixedPayment(f.id, month, f.amount, null, now))
    val note = if (FixedMatcher.close(loose.amount, f.amount)) null else LINK_MISMATCH
    return copy(
        payments = others + FixedPayment(f.id, month, loose.amount, loose.id, loose.date),
        txns = txns.map { if (it.id == loose.id) it.copy(fixedId = f.id, categoryId = f.categoryId, linkNote = note) else it },
    ).let { if (note == null) it.learnDueDay(f.id, loose.date) else it }
}

fun AppData.unmarkFixedPaid(f: FixedExpense, month: String): AppData {
    val p = payments.firstOrNull { it.fixedId == f.id && it.month == month } ?: return this
    return copy(
        payments = payments - p,
        txns = if (p.txnId != null) txns.map { if (it.id == p.txnId) it.copy(fixedId = null, linkNote = null) else it } else txns,
    )
}

fun AppData.upsertFixed(f: FixedExpense): AppData {
    val i = fixed.indexOfFirst { it.id == f.id }
    return copy(fixed = if (i >= 0) fixed.toMutableList().also { it[i] = f } else fixed + f)
}

/** Remove um gasto fixo a partir do mês [current]: cobranças desse mês em diante voltam a contar como gasto normal. */
fun AppData.endFixed(id: String, current: String): AppData {
    val f = fixed.firstOrNull { it.id == id } ?: return this
    val end = YearMonth.parse(current).minusMonths(1).toString()
    val removeAll = f.startMonth > end
    val newFixed = if (removeAll) fixed.filter { it.id != id } else fixed.map { if (it.id == id) it.copy(endMonth = end) else it }
    val dropped = payments.filter { it.fixedId == id && (removeAll || it.month > end) }
    val droppedTxns = dropped.mapNotNull { it.txnId }.toSet()
    return copy(
        fixed = newFixed,
        payments = payments - dropped.toSet(),
        txns = txns.map { if (it.id in droppedTxns) it.copy(fixedId = null, linkNote = null) else it },
    )
}

fun AppData.upsertIncome(i: IncomeSource): AppData {
    val idx = incomes.indexOfFirst { it.id == i.id }
    return copy(incomes = if (idx >= 0) incomes.toMutableList().also { it[idx] = i } else incomes + i)
}

/** Categoria de um estorno: a mesma da compra original, se acharmos; senão um palpite pelo nome. */
private fun AppData.refundCategory(merchant: String, date: Long): String {
    val key = FixedMatcher.tokens(merchant).joinToString("")
    if (key.length >= 3) {
        txns.filter { it.type == TxnType.EXPENSE && it.date <= date + 86_400_000L }
            .sortedByDescending { it.date }
            .firstOrNull { val k = FixedMatcher.tokens(it.description).joinToString(""); k.isNotEmpty() && (k.contains(key) || key.contains(k)) }
            ?.let { return it.categoryId }
    }
    return Categorizer.guess(merchant, false, settings.merchantRules)
}

private fun round2(v: Double) = (v * 100).roundToLong() / 100.0

/** Processa uma notificação do Nubank. [key] evita contar a mesma notificação duas vezes. */
fun AppData.ingestNubank(key: String, title: String, text: String, time: Long): AppData {
    if (key in seenKeys) return this
    val result = NubankParser.parse(title, text)
    val label = when (result) {
        is NubankParser.Result.Expense ->
            "gasto de R$ %.2f em %s".format(result.amount, result.merchant) +
                if (result.installments > 1) " (${result.installments}x)" else ""
        is NubankParser.Result.Income -> "entrada de R$ %.2f (aguarda conferência)".format(result.amount)
        is NubankParser.Result.Saving -> "guardou R$ %.2f (Reserva)".format(result.amount)
        is NubankParser.Result.Withdrawal -> "resgate de R$ %.2f (sai da Reserva)".format(result.amount)
        is NubankParser.Result.Refund -> "estorno de R$ %.2f (%s)".format(result.amount, result.merchant)
        is NubankParser.Result.Ignored -> "ignorada: ${result.reason}"
    }
    var d = copy(
        seenKeys = (seenKeys + key).takeLast(400),
        nubankLog = (listOf(NubankLogEntry(time, title, text, if (settings.nubankEnabled) label else "captura desligada")) + nubankLog).take(80),
    )
    if (!settings.nubankEnabled) return d
    val raw = "$title | $text"
    return when (result) {
        is NubankParser.Result.Expense -> {
            val cat = Categorizer.guess(result.merchant, result.transfer, settings.merchantRules)
            if (result.installments > 1) {
                // Compra parcelada: cada parcela cai no mês em que vem na fatura.
                val n = result.installments
                val per = round2(result.perInstallment ?: (result.amount / n))
                val start = Budget.dateOf(time)
                val timeOfDay = time - Budget.startOfDay(start)
                val parts = (1..n).map { i ->
                    val amount = if (result.perInstallment == null && i == n) round2(result.amount - per * (n - 1)) else per
                    Txn(
                        date = Budget.startOfDay(start.plusMonths((i - 1).toLong())) + timeOfDay,
                        amount = amount, description = "${result.merchant} - Parcela $i/$n", source = Source.NUBANK,
                        needsReview = i == 1, raw = raw, categoryId = cat,
                    )
                }
                return d.copy(txns = d.txns + parts)
            }
            val t = Txn(date = time, amount = result.amount, description = result.merchant, source = Source.NUBANK,
                needsReview = true, raw = raw, categoryId = cat)
            val (nd, nt) = FixedMatcher.apply(d, t)
            d = nd
            return d.copy(txns = d.txns + nt)
        }
        is NubankParser.Result.Saving -> return d.copy(txns = d.txns + Txn(
            date = time, amount = result.amount, description = "Caixinha Nubank", source = Source.NUBANK,
            needsReview = true, raw = raw, categoryId = "reserva",
        ))
        is NubankParser.Result.Withdrawal -> return d.copy(txns = d.txns + withdrawal(result.amount, time, raw))
        is NubankParser.Result.Income -> return d.copy(txns = d.txns + Txn(
            date = time, amount = result.amount, description = result.from, source = Source.NUBANK,
            needsReview = true, raw = raw, categoryId = "renda_extra", type = TxnType.INCOME,
        ))
        is NubankParser.Result.Refund -> return d.copy(txns = d.txns + Txn(
            date = time, amount = result.amount, description = "Estorno: ${result.merchant}", source = Source.NUBANK,
            needsReview = true, raw = raw, type = TxnType.REFUND, categoryId = d.refundCategory(result.merchant, time),
        ))
        is NubankParser.Result.Ignored -> return d
    }
}

private fun withdrawal(amount: Double, time: Long, raw: String) = Txn(
    date = time, amount = amount, description = "Resgate da caixinha", source = Source.NUBANK,
    needsReview = true, raw = raw, type = TxnType.REFUND, categoryId = "reserva",
)

/** Versões antigas ignoravam resgates: recupera os que ainda estão no diagnóstico, uma única vez. */
fun AppData.recoverWithdrawals(): AppData {
    val old = "ignorada: resgate de caixinha"
    if (nubankLog.none { it.result == old }) return this
    val found = ArrayList<Txn>()
    val log = nubankLog.map { e ->
        if (e.result != old) return@map e
        val r = NubankParser.parse(e.title, e.text)
        if (r is NubankParser.Result.Withdrawal) {
            found += withdrawal(r.amount, e.time, "${e.title} | ${e.text}")
            e.copy(result = "resgate de R$ %.2f (recuperado)".format(r.amount))
        } else e.copy(result = "ignorada: aviso sobre resgate")
    }
    return copy(nubankLog = log).importTxns(found).first
}

private val parcelaInfo = Regex("""(?i)parcela\s+(\d+)\s*/\s*(\d+)""")

/** Uma linha "X - Parcela 3/12" do CSV já existe se uma notificação parcelada criou a mesma parcela. */
private fun parcelaDup(existing: List<Txn>, used: MutableSet<String>, t: Txn): Txn? {
    val p = parcelaInfo.find(t.description) ?: return null
    val k = FixedMatcher.tokens(t.description).joinToString("")
    val match = existing.filter { e ->
        e.id !in used && e.type == t.type && abs(e.amount - t.amount) <= 0.05 &&
            abs(e.date - t.date) <= 45L * 86_400_000L &&
            parcelaInfo.find(e.description)?.let { it.groupValues[1] == p.groupValues[1] && it.groupValues[2] == p.groupValues[2] } == true &&
            FixedMatcher.tokens(e.description).joinToString("").let { ek -> ek.isNotEmpty() && (ek.contains(k) || k.contains(ek)) }
    }.minWithOrNull(compareBy({ !Installments.exactName(it.description, t.description) }, { abs(it.date - t.date) })) ?: return null
    used += match.id
    return match
}

/**
 * Importa lançamentos do CSV:
 *  - pula o que já existe (mesmo dia, valor e tipo; ou a mesma parcela),
 *  - vincula cobranças de gastos fixos (nunca conta em dobro),
 *  - estornos entram como valor que volta para o pote.
 */
fun AppData.importTxns(list: List<Txn>): Pair<AppData, Int> {
    // As parcelas de compras antigas caem todas no dia 1º: o número da parcela ajuda a não confundir lojas de mesmo valor.
    fun k(t: Txn) = "${t.type}|${Budget.dateOf(t.date)}|${FixedMatcher.cents(t.amount)}" +
        (Installments.info(t)?.takeIf { it.first > 1 }?.let { "|${it.first}/${it.second}" } ?: "")
    val counts = HashMap<String, Int>()
    txns.forEach { counts.merge(k(it), 1, Int::plus) }
    val existing = txns
    val used = HashSet<String>()
    var d = this
    var added = 0
    for (t0 in list.sortedBy { it.date }) {
        val twin = parcelaDup(existing, used, t0)
        if (twin != null) { counts.computeIfPresent(k(twin)) { _, c -> c - 1 }; continue }
        val key = k(t0)
        val c = counts[key] ?: 0
        if (c > 0) { counts[key] = c - 1; continue }
        val t = if (t0.type == TxnType.REFUND && !Categories.isFuture(Budget.kindOf(t0))) t0.copy(categoryId = d.refundCategory(t0.description.removePrefix("Estorno: "), t0.date)) else t0
        val (nd, nt) = FixedMatcher.apply(d, t)
        d = nd.copy(txns = nd.txns + nt)
        added++
    }
    return d to added
}
