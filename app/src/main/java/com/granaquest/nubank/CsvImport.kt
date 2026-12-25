package com.granaquest.nubank

import com.granaquest.data.Source
import com.granaquest.data.Txn
import com.granaquest.data.TxnType
import com.granaquest.logic.Budget
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Importa os CSVs que o próprio app do Nubank exporta:
 *  - Fatura do cartão: "date,title,amount" (2026-12-01,Padaria,12.50)
 *    Resgate de caixinha/RDB no extrato desconta do que foi guardado.
 *  - Extrato da conta: "Data,Valor,Identificador,Descrição" (01/12/2026,-12.50,id,Compra no débito...)
 */
object CsvImport {
    private val br = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    fun splitLine(line: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out += sb.toString().trim(); sb.clear() }
                else -> sb.append(c)
            }
            i++
        }
        out += sb.toString().trim()
        return out
    }

    private fun parseDate(s: String): LocalDate? = runCatching {
        if (s.contains('/')) LocalDate.parse(s, br) else LocalDate.parse(s.take(10))
    }.getOrNull()

    private fun money(s: String): Double? {
        val v = s.replace("R$", "").replace(" ", "")
        return if (v.contains(',')) v.replace(".", "").replace(',', '.').toDoubleOrNull() else v.toDoubleOrNull()
    }

    fun parse(text: String, learned: Map<String, String>): List<Txn> {
        val lines = text.removePrefix("﻿").lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        val header = splitLine(lines[0]).map { NubankParser.norm(it) }
        val out = ArrayList<Txn>()
        val iDate = header.indexOfFirst { it == "date" || it == "data" }
        val iAmount = header.indexOfFirst { it == "amount" || it == "valor" }
        val iDesc = header.indexOfFirst { it == "title" || it == "descricao" }
        if (iDate < 0 || iAmount < 0 || iDesc < 0) return emptyList()
        val isCard = header.contains("title")

        for (line in lines.drop(1)) {
            val cols = splitLine(line)
            if (cols.size <= maxOf(iDate, iAmount, iDesc)) continue
            val date = parseDate(cols[iDate]) ?: continue
            val raw = money(cols[iAmount]) ?: continue
            val desc = NubankParser.clean(cols[iDesc])
            val n = NubankParser.norm(desc)
            val time = Budget.startOfDay(date) + 12 * 3600_000L
            if (isCard) {
                // Na fatura, valores negativos são pagamento da fatura (ignorado) ou estornos (abatem o gasto).
                if (raw < 0 && n.startsWith("estorno")) {
                    val name = Regex("\"(.+?)\"").find(cols[iDesc])?.groupValues?.get(1)
                        ?: cols[iDesc].substringAfter("Estorno de", cols[iDesc]).trim()
                    out += Txn(date = time, amount = -raw, description = "Estorno: ${NubankParser.clean(name)}", source = Source.CSV,
                        needsReview = true, type = TxnType.REFUND, categoryId = Categorizer.guess(name, false, learned))
                    continue
                }
                if (raw <= 0) continue
                out += Txn(date = time, amount = raw, description = desc, source = Source.CSV, needsReview = true,
                    categoryId = Categorizer.guess(desc, false, learned))
            } else {
                if ("fatura" in n || raw == 0.0) continue
                if ("resgate" in n) {
                    if (raw > 0 && "cashback" !in n && "pontos" !in n) out += Txn(date = time, amount = raw, description = desc,
                        source = Source.CSV, needsReview = true, type = TxnType.REFUND, categoryId = "reserva")
                    continue
                }
                if (raw < 0) {
                    val saving = "aplicacao" in n || "caixinha" in n || "rdb" in n
                    val transfer = "pix" in n || "transferencia" in n
                    val merchant = desc.substringAfter(" - ", desc).ifBlank { desc }
                    out += Txn(date = time, amount = -raw, description = merchant, source = Source.CSV, needsReview = true,
                        categoryId = if (saving) "reserva" else Categorizer.guess(merchant, transfer, learned))
                } else if ("estorno" in n || "reembolso" in n) {
                    val merchant = desc.substringAfter(" - ", desc).ifBlank { desc }
                    out += Txn(date = time, amount = raw, description = "Estorno: $merchant", source = Source.CSV, needsReview = true,
                        type = TxnType.REFUND, categoryId = Categorizer.guess(merchant, false, learned))
                } else {
                    out += Txn(date = time, amount = raw, description = desc, source = Source.CSV, needsReview = true,
                        type = TxnType.INCOME, categoryId = "renda_extra")
                }
            }
        }
        return out
    }
}
