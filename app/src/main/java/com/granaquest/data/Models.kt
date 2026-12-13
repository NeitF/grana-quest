package com.granaquest.data

import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/** Natureza de um gasto: decide em qual "pote" da estratégia ele cai. */
@Serializable
enum class Kind { ESSENCIAL, ESTILO, EDUCACAO, DOACAO, RESERVA, INVESTIMENTO, RENDA }

@Serializable
enum class TxnType { EXPENSE, INCOME, REFUND }

@Serializable
enum class Source { MANUAL, NUBANK, CSV }

@Serializable
data class Txn(
    val id: String = newId(),
    val date: Long,
    val amount: Double,
    val description: String,
    val categoryId: String,
    val type: TxnType = TxnType.EXPENSE,
    val source: Source = Source.MANUAL,
    /** true = capturado automaticamente e ainda não conferido. Entradas só contam depois de conferidas. */
    val needsReview: Boolean = false,
    /** Se este lançamento é o pagamento de um gasto fixo. */
    val fixedId: String? = null,
    val raw: String? = null,
    /** Como foi vinculado ao fixo: null = certeza, [LINK_MISMATCH] ou [LINK_BY_AMOUNT] = aguarda sua resposta. */
    val linkNote: String? = null,
)

const val LINK_MISMATCH = "mismatch"
const val LINK_BY_AMOUNT = "by_amount"

@Serializable
data class IncomeSource(
    val id: String = newId(),
    val name: String,
    val amount: Double,
)

@Serializable
data class FixedExpense(
    val id: String = newId(),
    val name: String,
    val amount: Double,
    val categoryId: String,
    val dueDay: Int = 10,
    /** Mês (yyyy-MM) a partir do qual vale. */
    val startMonth: String,
    /** Último mês (yyyy-MM) em que vale; null = continua valendo. */
    val endMonth: String? = null,
    /** Nomes de cobrança aprendidos (ex.: "joao silva" para o Pix da guitarra). */
    val matchKeys: List<String> = emptyList(),
    /** "nome|centavos" que você disse que NÃO são este fixo. */
    val excludes: List<String> = emptyList(),
)

@Serializable
data class FixedPayment(
    val fixedId: String,
    val month: String,
    val amount: Double,
    val txnId: String? = null,
    val paidAt: Long = System.currentTimeMillis(),
)

@Serializable
data class NubankLogEntry(
    val time: Long,
    val title: String,
    val text: String,
    val result: String,
)

@Serializable
data class Settings(
    val onboardingDone: Boolean = false,
    val startedAt: Long = 0,
    val strategyId: String = "turbo",
    val customPercents: Map<String, Int> = mapOf("essenciais" to 50, "estilo" to 20, "futuro" to 30),
    val emergencyMonths: Int = 6,
    val reserveInitial: Double = 0.0,
    val nubankEnabled: Boolean = true,
    val githubRepo: String = "",
    val lastUpdateCheck: Long = 0,
    /** Comerciante normalizado -> categoria escolhida por você (o app aprende). */
    val merchantRules: Map<String, String> = emptyMap(),
)

/** Última análise do Claude para um pote num mês. */
@Serializable
data class Analysis(
    val month: String,
    val bucketId: String,
    val createdAt: Long,
    val text: String,
    /** Total do pote quando a análise foi feita, para avisar se mudou. */
    val usedAtTime: Double,
)

@Serializable
data class AppData(
    val settings: Settings = Settings(),
    val incomes: List<IncomeSource> = emptyList(),
    val fixed: List<FixedExpense> = emptyList(),
    val payments: List<FixedPayment> = emptyList(),
    val txns: List<Txn> = emptyList(),
    val nubankLog: List<NubankLogEntry> = emptyList(),
    val seenKeys: List<String> = emptyList(),
    val achievements: Set<String> = emptySet(),
    val analyses: List<Analysis> = emptyList(),
)
