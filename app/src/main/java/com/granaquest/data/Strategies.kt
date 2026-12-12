package com.granaquest.data

data class Bucket(
    val id: String,
    val name: String,
    val emoji: String,
    val percent: Int,
    val kinds: Set<Kind>,
) {
    /** Potes de "futuro" são metas a atingir; os demais são limites a não estourar. */
    val isFuture: Boolean get() = kinds.any { Categories.isFuture(it) }
}

data class Strategy(
    val id: String,
    val name: String,
    val tagline: String,
    val description: String,
    val buckets: List<Bucket>,
)

object Strategies {
    private val LIFE = setOf(Kind.ESTILO, Kind.EDUCACAO, Kind.DOACAO)
    private val FUTURE = setOf(Kind.RESERVA, Kind.INVESTIMENTO)

    val turbo = Strategy(
        id = "turbo",
        name = "70/30 turbinado",
        tagline = "50 essenciais · 20 estilo de vida · 30 futuro",
        description = "O seu 70/30, mas dividindo os 70% em dois potes. Assim você enxerga quando " +
            "as contas fixas estão engolindo o dinheiro de \"fazer o que quero\". Os 30% de futuro " +
            "seguem uma ordem: 1) quitar dívidas caras, 2) montar a reserva de emergência, " +
            "3) investir no longo prazo.",
        buckets = listOf(
            Bucket("essenciais", "Essenciais", "🏠", 50, setOf(Kind.ESSENCIAL)),
            Bucket("estilo", "Estilo de vida", "🎉", 20, LIFE),
            Bucket("futuro", "Futuro", "🚀", 30, FUTURE),
        ),
    )

    val classic = Strategy(
        id = "70_30",
        name = "70/30 clássico",
        tagline = "70 para viver · 30 para o futuro",
        description = "Simples: 70% para tudo que você gasta e 30% para guardar e investir. " +
            "Funciona bem quando as contas fixas são baixas. O ponto fraco: não mostra se o " +
            "essencial está crescendo demais.",
        buckets = listOf(
            Bucket("viver", "Viver", "🏡", 70, setOf(Kind.ESSENCIAL) + LIFE),
            Bucket("futuro", "Futuro", "🚀", 30, FUTURE),
        ),
    )

    val fiftyThirtyTwenty = Strategy(
        id = "50_30_20",
        name = "50/30/20",
        tagline = "50 necessidades · 30 desejos · 20 futuro",
        description = "A regra mais conhecida. Dá mais espaço para desejos e guarda menos (20%). " +
            "Boa para começar se 30% de poupança ainda parece pesado.",
        buckets = listOf(
            Bucket("essenciais", "Necessidades", "🏠", 50, setOf(Kind.ESSENCIAL)),
            Bucket("estilo", "Desejos", "🎉", 30, LIFE),
            Bucket("futuro", "Futuro", "🚀", 20, FUTURE),
        ),
    )

    val sixJars = Strategy(
        id = "6_potes",
        name = "6 potes",
        tagline = "55 · 10 · 10 · 10 · 10 · 5",
        description = "Método dos 6 potes: necessidades 55%, diversão 10%, educação 10%, " +
            "poupança de longo prazo 10%, liberdade financeira (investimentos) 10% e doação 5%. " +
            "Mais detalhado, bom para quem quer investir em si mesmo também.",
        buckets = listOf(
            Bucket("essenciais", "Necessidades", "🏠", 55, setOf(Kind.ESSENCIAL)),
            Bucket("diversao", "Diversão", "🎉", 10, setOf(Kind.ESTILO)),
            Bucket("educacao", "Educação", "📚", 10, setOf(Kind.EDUCACAO)),
            Bucket("doacao", "Doação", "🎁", 5, setOf(Kind.DOACAO)),
            Bucket("poupanca", "Poupança", "🛟", 10, setOf(Kind.RESERVA)),
            Bucket("liberdade", "Liberdade financeira", "📈", 10, setOf(Kind.INVESTIMENTO)),
        ),
    )

    val presets = listOf(turbo, classic, fiftyThirtyTwenty, sixJars)

    fun custom(p: Map<String, Int>) = Strategy(
        id = "custom",
        name = "Personalizada",
        tagline = "${p["essenciais"] ?: 50} · ${p["estilo"] ?: 20} · ${p["futuro"] ?: 30}",
        description = "Você escolhe as porcentagens dos três potes.",
        buckets = listOf(
            Bucket("essenciais", "Essenciais", "🏠", p["essenciais"] ?: 50, setOf(Kind.ESSENCIAL)),
            Bucket("estilo", "Estilo de vida", "🎉", p["estilo"] ?: 20, LIFE),
            Bucket("futuro", "Futuro", "🚀", p["futuro"] ?: 30, FUTURE),
        ),
    )

    fun resolve(s: Settings): Strategy =
        if (s.strategyId == "custom") custom(s.customPercents)
        else presets.firstOrNull { it.id == s.strategyId } ?: turbo

    const val GUIDE = """Ordem de prioridade dos 30% de futuro:

1. Dívidas caras primeiro. Rotativo do cartão e cheque especial cobram muito mais do que qualquer investimento rende. Quitar é o melhor "investimento".

2. Reserva de emergência. Junte o equivalente a 6 meses dos seus gastos essenciais numa aplicação de baixo risco com liquidez diária (dá para resgatar no mesmo dia). É o seu escudo contra imprevistos.

3. Longo prazo. Com o escudo cheio, os 30% passam a ir para objetivos maiores (aposentadoria, imóvel, viagem grande).

Pague-se primeiro: no dia em que o salário cai, separe os 30% antes de gastar. Cadastre isso como um gasto fixo na categoria Reserva ou Investimentos para não esquecer.

Se os essenciais passarem de 50%, corte do estilo de vida, nunca do futuro. Se passarem de 70%, o problema é estrutural: renegocie aluguel, planos e assinaturas."""
}
