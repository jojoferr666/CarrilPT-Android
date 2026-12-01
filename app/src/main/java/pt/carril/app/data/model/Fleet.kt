package pt.carril.app.data.model

/**
 * Modelo de material circulante.
 * @param image chave da imagem lateral (ver ui/components/TrainImages.kt); null = sem imagem.
 */
data class TrainModel(
    val code: String,
    val name: String,
    val description: String,
    val image: String?,
)

data class FleetUnit(val raw: String, val number: String, val model: TrainModel)

/**
 * Catálogo do material circulante de passageiros (CP e Fertagus).
 *  - [identify]: modelo a partir do número da unidade (dados em tempo real / contribuições);
 *  - [typicalFor]: material habitual de cada serviço/linha quando não se conhece a unidade.
 * Material de mercadorias e de serviço não tem modelo nem imagem (por agora).
 */
object FleetCatalog {
    val CPA4000 = TrainModel("CPA 4000", "Alfa Pendular", "Elétrico pendular, 6 caixas", "cpa4000")
    val UTE2240 = TrainModel("UTE 2240", "UTE 2240", "Unidade tripla elétrica", "ute2240")
    val UQE2300 = TrainModel("UQE 2300", "UQE 2300", "Unidade quádrupla elétrica", "uqe2300")
    val UQE2400 = TrainModel("UQE 2400", "UQE 2400", "Unidade quádrupla elétrica (Linha de Sintra)", "uqe2300")
    val UQE3150 = TrainModel("UQE 3150", "UQE 3150", "Unidade quádrupla elétrica (Linha de Cascais)", "uqe3250")
    val UQE3250 = TrainModel("UQE 3250", "UQE 3250", "Unidade quádrupla elétrica (Linha de Cascais)", "uqe3250")
    val UME3400 = TrainModel("UME 3400", "UME 3400", "Unidade múltipla elétrica (Urbanos do Porto)", "ume3400")
    val UQE3500CP = TrainModel("UQE 3500", "UQE 3500", "Dois pisos (Linha da Azambuja)", "uqe3500_cp")
    val UQE3500FT = TrainModel("UQE 3500", "UQE 3500 Fertagus", "Dois pisos (Fertagus)", "uqe3500_fertagus")
    val UTD592 = TrainModel("UTD 592", "UTD 592", "Automotora diesel (Renfe)", "utd592")
    val UDD0450 = TrainModel("UDD 0450", "UDD 0450", "Automotora diesel dupla", "udd0450_azul")
    val UDD0350 = TrainModel("AUT 350", "AUT 350", "Automotora diesel (Linha de Leste)", "udd0350")
    val UDD9630 = TrainModel("UDD 9630", "UDD 9630", "Automotora de via métrica (Linha do Vouga)", "udd9630")
    val LOC5600_CORAIL = TrainModel("LOC 5600", "LOC 5600 + Corail", "Locomotiva elétrica com carruagens Corail", "loc5600_corail")
    val LOC5600_SOREFAME = TrainModel("LOC 5600", "LOC 5600 + Sorefame", "Locomotiva elétrica com carruagens Sorefame", "loc5600_sorefame")
    val LOC2600_ARCO = TrainModel("LOC 2600", "LOC 2600 + Arco", "Locomotiva elétrica com carruagens Arco", "loc2600_arco")
    val LOC1400_DOURO = TrainModel("LOC 1400", "LOC 1400 + carruagens", "Locomotiva diesel (Linha do Douro)", "loc1400_douro")
    private val UNKNOWN = TrainModel("—", "Unidade", "Modelo desconhecido", null)

    /** Modelos que o contribuidor pode escolher (pela ordem em que aparecem na lista). */
    val models: List<TrainModel> = listOf(
        CPA4000, LOC5600_CORAIL, LOC5600_SOREFAME, LOC2600_ARCO, LOC1400_DOURO, UTE2240, UQE2300, UQE2400,
        UQE3150, UQE3250, UME3400, UQE3500CP, UQE3500FT, UTD592, UDD0450, UDD0350, UDD9630,
    )

    /** Modelo pelo nome guardado numa contribuição (ex.: "LOC 5600 + Sorefame"). */
    fun modelNamed(name: String?): TrainModel? = name?.let { n -> models.firstOrNull { it.name.equals(n, true) } }

    private val ranges: List<Pair<IntRange, TrainModel>> = listOf(
        4001..4099 to CPA4000,
        2201..2299 to UTE2240,
        2301..2399 to UQE2300,
        2401..2499 to UQE2400,
        3151..3199 to UQE3150,
        3251..3299 to UQE3250,
        3401..3499 to UME3400,
        3501..3599 to UQE3500CP,
        451..499 to UDD0450,
        351..399 to UDD0350,
        9631..9699 to UDD9630,
        5601..5699 to LOC5600_CORAIL,
        2601..2699 to LOC2600_ARCO,
        1401..1499 to LOC1400_DOURO,
    )

    private fun mentions(text: String, vararg words: String) = words.any { text.contains(it, ignoreCase = true) }

    private fun beiras(route: String) = mentions(route, "Covilhã", "Castelo Branco", "Guarda", "Vilar Formoso", "Mangualde", "Beira")

    /**
     * @param routeHint origem/destino do comboio, para escolher a variante (ex.: Sorefame nas Beiras).
     */
    fun identify(raw: String, agencyId: String = "CP", routeHint: String = ""): FleetUnit {
        val digits = raw.filter { it.isDigit() }
        // UTD 592 (Renfe): 592xxx ou 592.2xx
        if (digits.startsWith("592") && digits.length >= 5) {
            return FleetUnit(raw, "${digits.take(3)}-${digits.drop(3)}", UTD592)
        }
        if (agencyId.equals("FT", true) || raw.uppercase().startsWith("UQE")) {
            val n = digits.trimStart('0')
            return FleetUnit(raw, n.ifEmpty { raw }, UQE3500FT)
        }
        val n = digits.toIntOrNull()
        var model = n?.let { num -> ranges.firstOrNull { num in it.first }?.second } ?: UNKNOWN
        if (model == LOC5600_CORAIL && beiras(routeHint)) model = LOC5600_SOREFAME
        val number = if (n != null && n < 1000) digits.padStart(4, '0') else digits.ifEmpty { raw }
        return FleetUnit(raw, number, model)
    }

    private fun typical(model: TrainModel) = listOf(FleetUnit(raw = "", number = "", model = model))

    /**
     * Material habitual de cada serviço quando não se conhece a unidade concreta.
     * Regras indicadas pelo autor da app (atualizar aqui quando o material mudar).
     */
    fun typicalFor(category: ServiceCategory, origin: String?, destination: String?): List<FleetUnit>? {
        val route = "${origin.orEmpty()} ${destination.orEmpty()}"
        return when (category) {
            // Mercadorias e serviço: sem modelo por agora.
            ServiceCategory.MERCADORIAS, ServiceCategory.SERVICO -> null
            ServiceCategory.ALFA -> typical(CPA4000)
            ServiceCategory.IC -> typical(if (beiras(route)) LOC5600_SOREFAME else LOC5600_CORAIL)
            ServiceCategory.FERTAGUS -> typical(UQE3500FT)
            ServiceCategory.INTERNACIONAL -> when {
                mentions(route, "Badajoz") -> typical(UDD0350)
                else -> typical(LOC2600_ARCO) // Celta (Porto – Vigo)
            }
            ServiceCategory.URBANO -> when {
                mentions(route, "Cascais", "Cais do Sodré", "Oeiras", "Algés", "São Pedro do Estoril", "Estoril") -> typical(UQE3250)
                mentions(route, "Azambuja", "Castanheira", "Vila Franca", "Alverca", "Santa Apolónia") -> typical(UQE3500CP)
                mentions(route, "Sintra", "Rossio", "Mira Sintra", "Meleças", "Cacém", "Alcântara", "Agualva", "Amadora") -> typical(UQE2400)
                mentions(route, "Porto", "Campanhã", "São Bento", "Braga", "Guimarães", "Aveiro", "Marco", "Caíde", "Ermesinde", "Penafiel", "Espinho", "Ovar", "Nine") -> typical(UME3400)
                mentions(route, "Coimbra", "Figueira") -> typical(UTE2240)
                else -> typical(UTE2240)
            }
            ServiceCategory.IR -> when {
                mentions(route, "Badajoz", "Elvas", "Portalegre") -> typical(UDD0350)
                mentions(route, "Valença", "Viana do Castelo") -> typical(LOC2600_ARCO)
                mentions(route, "Pocinho", "Régua", "Tua") -> typical(LOC1400_DOURO)
                oeste(route) -> typical(UDD0450)
                else -> typical(UTE2240)
            }
            ServiceCategory.REGIONAL -> when {
                mentions(route, "Badajoz", "Elvas", "Portalegre") -> typical(UDD0350)
                mentions(route, "Sernada", "Oliveira de Azeméis", "Macinhata", "Vouga") -> typical(UDD9630)
                mentions(route, "Pocinho", "Tua") || (mentions(route, "Régua") && !mentions(route, "Porto")) -> typical(UTD592)
                oeste(route) -> typical(UDD0450)
                else -> typical(UTE2240) // Regionais em geral e Linha do Algarve
            }
            ServiceCategory.ESPECIAL, ServiceCategory.OUTRO -> null
        }
    }

    private fun oeste(route: String) =
        mentions(route, "Caldas da Rainha", "Caldas", "Torres Vedras", "Leiria", "Óbidos", "Bombarral", "Marinha Grande", "Meleças", "Mira Sintra", "Louriçal")
}
