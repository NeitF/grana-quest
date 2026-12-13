package com.granaquest.nubank

/** Adivinha a categoria pelo nome do estabelecimento. Regras aprendidas com você vêm primeiro. */
object Categorizer {
    private val rules: List<Pair<List<String>, String>> = listOf(
        listOf(
            "netflix", "spotify", "amazon prime", "primevideo", "prime video", "disney", "hbo", "max.com",
            "globoplay", "youtube", "deezer", "apple.com", "google one", "icloud", "chatgpt", "openai",
            "claude.ai", "anthropic", "crunchyro", "paramount", "game pass", "playstation plus",
            "amazonprime", "adobe", "nordvpn", "nord vpn", "dl spotify",
        ) to "assinaturas",
        listOf(
            "ifood", "rappi", "restaurante", "lanchonete", "burger", "pizza", "mcdonald", "subway",
            "padaria", "cafeteria", " cafe ", " bar ", "churrasc", "sushi", "acai", "outback", "habib",
            "starbucks", "delivery", "bk brasil", "giraffas", "spoleto", "coco bambu",
        ) to "restaurante",
        listOf(
            "uber", "99app", "99pop", "99 tecnologia", "cabify", "posto", "shell", "ipiranga", "petrobras",
            "combustivel", "estacionamento", "sem parar", "conectcar", "veloe", "metro", "bilhete unico",
            "onibus", "br mania", "auto posto", "estapar", "zul ",
        ) to "transporte",
        listOf(
            "mercadolivre", "mercado livre", "mercadopago", "amazon", "shopee", "magalu", "magazine luiza",
            "shein", "aliexpress", "americanas", "casas bahia", "renner", "riachuelo", "c&a", "zara",
            "centauro", "netshoes", "kabum", "decathlon", "leroy", "temu",
        ) to "compras",
        listOf(
            "supermercado", "mercado", "carrefour", "assai", "atacadao", "pao de acucar", "hortifruti",
            "sacolao", "atacarejo", "bompreco", "sams club", "zaffari", "savegnago", "oba hortifruti",
            "sonda", "st marche", "dia brasil", "minuto pa",
        ) to "mercado",
        listOf(
            "farmacia", "drogaria", "droga raia", "drogasil", "pague menos", "panvel", "pacheco", "nissei",
            "hospital", "clinica", "laboratorio", "dentista", "unimed", "odonto", "consulta", "hapvida",
            "vittude", "psicolog", "psiquiatr", "terapia", "zenklub",
        ) to "saude",
        listOf(
            "steam", "playstation", "nintendo", "xbox", "cinema", "cinemark", "ingresso", "sympla",
            "teatro", "boliche", "eventim", "ticketmaster",
        ) to "lazer",
        listOf(
            "enel", "cemig", "copel", "celesc", "sabesp", "cedae", "copasa", "sanepar", "claro", "vivo",
            " tim ", "internet", "energia", "comgas", "naturgy", "condominio", "light sa",
        ) to "contas",
        listOf("aluguel", "imobiliaria", "quintoandar", "quinto andar") to "moradia",
        listOf(
            "escola", "faculdade", "universidade", "curso", "udemy", "alura", "hotmart", "livraria",
            "kindle", "coursera", "duolingo", "literatura", "livro", "kiwify",
        ) to "educacao",
        listOf(
            "salao", "barbearia", "barber", "cabeleireiro", "estetica", "academia", "smartfit",
            "smart fit", "bluefit", "gympass", "wellhub", "boticario", "natura", "sephora",
        ) to "pessoal",
        listOf("iptu", "ipva", "detran", "seguro", "allianz", "porto seg", "receita federal", "darf") to "impostos",
        listOf(
            "hotel", "airbnb", "booking", "decolar", "latam", "gol linhas", "azul linhas", "voeazul",
            "123milhas", "hurb", "pousada",
        ) to "viagem",
    )

    fun key(merchant: String): String =
        NubankParser.norm(merchant).replace(Regex("[^a-z0-9&. ]"), " ").replace(Regex("\\s+"), " ").trim()

    fun guess(merchant: String, transfer: Boolean, learned: Map<String, String>): String {
        val k = key(merchant)
        learned[k]?.let { return it }
        learned.entries.firstOrNull { it.key.length >= 4 && k.contains(it.key) }?.let { return it.value }
        val padded = " $k "
        for ((words, cat) in rules) if (words.any { padded.contains(it) }) return cat
        return if (transfer) "transferencias" else "outros"
    }
}
