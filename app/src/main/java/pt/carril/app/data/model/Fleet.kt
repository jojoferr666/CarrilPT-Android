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

/** @param note pintura/operador/estado desta unidade concreta (ex.: "Medway", "Demolida"). */
data class FleetUnit(val raw: String, val number: String, val model: TrainModel, val note: String? = null) {
    /** O mesmo, com o modelo indicado numa contribuição (se for conhecido). */
    fun withModel(name: String?): FleetUnit = FleetCatalog.modelNamed(name)?.let { copy(model = it) } ?: this
}

/**
 * Catálogo do material circulante (CP, Fertagus, Medway, Captrain, Takargo…).
 *  - [identify]: modelo a partir do número da unidade (dados em tempo real / contribuições);
 *  - [typicalFor]: material habitual de cada serviço/linha quando não se conhece a unidade.
 * Números, pinturas e estados das unidades indicados pelo autor da app (briefing 1.13, K).
 */
object FleetCatalog {
    val CPA4000 = TrainModel("CPA 4000", "Alfa Pendular", "Elétrico pendular, 6 caixas", "cpa4000")
    val UTE2240 = TrainModel("UTE 2240", "UTE 2240", "Unidade tripla elétrica", "ute2240")
    val UQE2300 = TrainModel("UQE 2300", "UQE 2300", "Unidade quádrupla elétrica", "uqe2300")
    val UQE2400 = TrainModel("UQE 2400", "UQE 2400", "Unidade quádrupla elétrica (Linha de Sintra)", "uqe2400")
    val UQE3150 = TrainModel("UQE 3150", "UQE 3150", "Unidade quádrupla elétrica (Linha de Cascais)", "uqe3150")
    val UQE3250 = TrainModel("UQE 3250", "UQE 3250", "Unidade quádrupla elétrica (Linha de Cascais)", "uqe3250")
    val UME3400 = TrainModel("UME 3400", "UME 3400", "Unidade múltipla elétrica (Urbanos do Porto)", "ume3400")
    val UQE3500CP = TrainModel("UQE 3500", "UQE 3500", "Dois pisos (Linha da Azambuja)", "uqe3500_cp")
    val UQE3500FT = TrainModel("UQE 3500", "UQE 3500 Fertagus", "Dois pisos (Fertagus)", "uqe3500_fertagus")
    val UTD592 = TrainModel("UTD 592", "UTD 592", "Automotora diesel (Renfe)", "utd592")
    val UDD0450 = TrainModel("UDD 0450", "UDD 0450", "Automotora diesel dupla", "udd0450_azul")
    val UDD0350 = TrainModel("AUT 0350", "AUT 0350", "Automotora diesel Allan (Linha de Leste)", "udd0350")
    val UDD9630 = TrainModel("UDD 9630", "UDD 9630", "Automotora de via métrica (Linha do Vouga)", "udd9630")
    val LOC5600_CORAIL = TrainModel("LOC 5600", "LOC 5600 + Corail", "Locomotiva elétrica com carruagens Corail", "loc5600_corail")
    val LOC5600_SOREFAME = TrainModel("LOC 5600", "LOC 5600 + Sorefame", "Locomotiva elétrica com carruagens Sorefame", "loc5600_sorefame")
    val LOC2600_ARCO = TrainModel("LOC 2600", "LOC 2600 + Arco", "Locomotiva elétrica com carruagens Arco", "loc2600_arco")
    val LOC1400_DOURO = TrainModel("LOC 1400", "LOC 1400 + carruagens", "Locomotiva diesel (Linha do Douro)", "loc1400_douro")

    // Gerado a partir de drawables.zip (briefing 1.13, I1): variantes de passageiros, especiais e mercadorias.
    val UDD0450_AMARELA = TrainModel("UDD 0450", "UDD 0450 amarela", "Automotora diesel dupla (pintura amarela)", "udd0450_amarela")
    val LOC5600_ARCO = TrainModel("LOC 5600", "LOC 5600 + Arco", "Locomotiva elétrica com carruagens Arco", "loc5600_arco")
    val LOC2600_CORAIL = TrainModel("LOC 2600", "LOC 2600 + Corail", "Locomotiva elétrica com carruagens Corail", "loc2600_corail")
    val LOC2600_SOREFAME = TrainModel("LOC 2600", "LOC 2600 + Sorefame", "Locomotiva elétrica com carruagens Sorefame", "loc2600_sorefame")
    val LOC2600_SCHINDLER = TrainModel("LOC 2600", "LOC 2600 + Schindler", "Locomotiva elétrica com carruagens Schindler", "loc2600_schindler")
    val LOC2600V_ARCO = TrainModel("LOC 2600", "LOC 2600 vermelha + Arco", "Locomotiva elétrica (pintura vermelha) com carruagens Arco", "loc2600v_arco")
    val LOC1400 = TrainModel("LOC 1400", "LOC 1400", "Locomotiva diesel", "loc1400")
    val LOC1400_AZUL = TrainModel("LOC 1400", "LOC 1400 original (azul)", "Locomotiva diesel com a pintura original", "loc1400_azul")
    val LOC1400_AZUL_CARR = TrainModel("LOC 1400", "LOC 1400 original + carruagens", "Locomotiva diesel (pintura original) com carruagens", "loc1400_azul_carr")
    val HISTORICO = TrainModel("Histórico", "Comboio histórico", "Composição histórica", "historico")
    val SOCORRO = TrainModel("LOC 1400", "Comboio de socorro", "Locomotiva diesel com grua de socorro", "socorro")
    val VAPOR = TrainModel("Vapor", "Comboio a vapor", "Locomotiva a vapor", "vapor")
    val IP_INSPECAO = TrainModel("IP", "Veículo de inspeção da IP", "Veículo de inspeção da via", "ip_inspecao")
    val MEDWAY1400 = TrainModel("LOC 1400", "LOC 1400 Medway", "Locomotiva diesel (Medway)", "medway1400")
    val MEDWAY1900 = TrainModel("LOC 1900", "LOC 1900 Medway", "Locomotiva (Medway)", "medway1900")
    val MEDWAY1900_VAGOES = TrainModel("LOC 1900", "LOC 1900 Medway + vagões", "Locomotiva (Medway) com vagões", "medway1900_vagoes")
    val MEDWAY1900_MISC = TrainModel("LOC 1900", "LOC 1900 Medway + vagões diversos", "Locomotiva (Medway) com vagões diversos", "medway1900_misc")
    val MEDWAY4700 = TrainModel("LOC 4700", "LOC 4700 Medway", "Locomotiva (Medway)", "medway4700")
    val MEDWAY4700_ALTOS = TrainModel("LOC 4700", "LOC 4700 Medway + vagões altos", "Locomotiva (Medway) com vagões altos", "medway4700_altos")
    val MEDWAY4700_CARROS = TrainModel("LOC 4700", "LOC 4700 Medway + automóveis", "Locomotiva (Medway) com automóveis", "medway4700_carros")
    val MEDWAY4700_CIMENTO = TrainModel("LOC 4700", "LOC 4700 Medway + cimento", "Locomotiva (Medway) com cimento", "medway4700_cimento")
    val MEDWAY4700_CONTENTORES = TrainModel("LOC 4700", "LOC 4700 Medway + contentores", "Locomotiva (Medway) com contentores", "medway4700_contentores")
    val MEDWAY4700_DUPLA = TrainModel("LOC 4700", "LOC 4700 Medway + dupla tração", "Locomotiva (Medway) com dupla tração", "medway4700_dupla")
    val MEDWAY4700_FUEIROS = TrainModel("LOC 4700", "LOC 4700 Medway + fueiros", "Locomotiva (Medway) com fueiros", "medway4700_fueiros")
    val MEDWAY4700_MADEIRA = TrainModel("LOC 4700", "LOC 4700 Medway + madeira", "Locomotiva (Medway) com madeira", "medway4700_madeira")
    val MEDWAY4700_PLATAFORMA = TrainModel("LOC 4700", "LOC 4700 Medway + plataformas", "Locomotiva (Medway) com plataformas", "medway4700_plataforma")
    val MEDWAY4700_TREMONHA = TrainModel("LOC 4700", "LOC 4700 Medway + tremonhas", "Locomotiva (Medway) com tremonhas", "medway4700_tremonha")
    val MEDWAY4700_VAGOES = TrainModel("LOC 4700", "LOC 4700 Medway + vagões", "Locomotiva (Medway) com vagões", "medway4700_vagoes")
    val MEDWAY4700_VAZIO = TrainModel("LOC 4700", "LOC 4700 Medway + vazio", "Locomotiva (Medway) com vazio", "medway4700_vazio")
    val MEDWAY5000 = TrainModel("LOC 5000", "LOC 5000 Medway", "Locomotiva (Medway)", "medway5000")
    val MEDWAY5000_CONTENTORES = TrainModel("LOC 5000", "LOC 5000 Medway + contentores", "Locomotiva (Medway) com contentores", "medway5000_contentores")
    val MEDWAY5000_FUEIROS = TrainModel("LOC 5000", "LOC 5000 Medway + fueiros", "Locomotiva (Medway) com fueiros", "medway5000_fueiros")
    val MEDWAY5000_MADEIRA = TrainModel("LOC 5000", "LOC 5000 Medway + madeira", "Locomotiva (Medway) com madeira", "medway5000_madeira")
    val MEDWAY5000_MISC = TrainModel("LOC 5000", "LOC 5000 Medway + vagões diversos", "Locomotiva (Medway) com vagões diversos", "medway5000_misc")
    val MEDWAY5000_VAGOES = TrainModel("LOC 5000", "LOC 5000 Medway + vagões", "Locomotiva (Medway) com vagões", "medway5000_vagoes")
    val MEDWAY5600_VAGOES = TrainModel("LOC 5600", "LOC 5600 Medway + vagões", "Locomotiva (Medway) com vagões", "medway5600_vagoes")
    val MEDWAY5600_ALTOS = TrainModel("LOC 5600", "LOC 5600 Medway + vagões altos", "Locomotiva (Medway) com vagões altos", "medway5600_altos")
    val MEDWAY5600_CIMENTO = TrainModel("LOC 5600", "LOC 5600 Medway + cimento", "Locomotiva (Medway) com cimento", "medway5600_cimento")
    val MEDWAY5600_CONTENTORES = TrainModel("LOC 5600", "LOC 5600 Medway + contentores", "Locomotiva (Medway) com contentores", "medway5600_contentores")
    val MEDWAY5600_TREMONHA = TrainModel("LOC 5600", "LOC 5600 Medway + tremonhas", "Locomotiva (Medway) com tremonhas", "medway5600_tremonha")
    val CAPTRAIN1550 = TrainModel("LOC 1550", "LOC 1550 Captrain", "Locomotiva (Captrain)", "captrain1550")
    val CAPTRAIN1550_CARROS = TrainModel("LOC 1550", "LOC 1550 Captrain + automóveis", "Locomotiva (Captrain) com automóveis", "captrain1550_carros")
    val CAPTRAIN1550_CONTENTORES = TrainModel("LOC 1550", "LOC 1550 Captrain + contentores", "Locomotiva (Captrain) com contentores", "captrain1550_contentores")
    val CAPTRAIN1550_PLATAFORMA = TrainModel("LOC 1550", "LOC 1550 Captrain + plataformas", "Locomotiva (Captrain) com plataformas", "captrain1550_plataforma")
    val CAPTRAIN1550_VAZIO = TrainModel("LOC 1550", "LOC 1550 Captrain + vazio", "Locomotiva (Captrain) com vazio", "captrain1550_vazio")
    val CAPTRAIN6000 = TrainModel("LOC 6000", "LOC 6000 Captrain", "Locomotiva (Captrain)", "captrain6000")
    val CAPTRAIN6000_AMONIACO = TrainModel("LOC 6000", "LOC 6000 Captrain + amoníaco", "Locomotiva (Captrain) com amoníaco", "captrain6000_amoniaco")
    val CAPTRAIN6000_CONTENTORES = TrainModel("LOC 6000", "LOC 6000 Captrain + contentores", "Locomotiva (Captrain) com contentores", "captrain6000_contentores")
    val CAPTRAIN6000_FUEIROS = TrainModel("LOC 6000", "LOC 6000 Captrain + fueiros", "Locomotiva (Captrain) com fueiros", "captrain6000_fueiros")
    val CAPTRAIN6000_JETFUEL = TrainModel("LOC 6000", "LOC 6000 Captrain + jet fuel", "Locomotiva (Captrain) com jet fuel", "captrain6000_jetfuel")
    val CAPTRAIN6000_MADEIRA = TrainModel("LOC 6000", "LOC 6000 Captrain + madeira", "Locomotiva (Captrain) com madeira", "captrain6000_madeira")
    val CAPTRAIN6000_TRAMESA = TrainModel("LOC 6000", "LOC 6000 Captrain + tramesa", "Locomotiva (Captrain) com tramesa", "captrain6000_tramesa")
    val TAKARGO_CIMENTO = TrainModel("Takargo", "Takargo + cimento", "Locomotiva (Takargo) com cimento", "takargo_cimento")
    val TAKARGO_CONTENTORES = TrainModel("Takargo", "Takargo + contentores", "Locomotiva (Takargo) com contentores", "takargo_contentores")
    val TAKARGO_FUEIROS = TrainModel("Takargo", "Takargo + fueiros", "Locomotiva (Takargo) com fueiros", "takargo_fueiros")
    val TAKARGO_MADEIRA = TrainModel("Takargo", "Takargo + madeira", "Locomotiva (Takargo) com madeira", "takargo_madeira")
    val CONTINENTAL = TrainModel("Continental", "Continental", "Composição Continental", "continental")

    private val UNKNOWN = TrainModel("—", "Unidade", "Modelo desconhecido", null)

    /** Modelos que o contribuidor pode escolher (pela ordem em que aparecem na lista). */
    val models: List<TrainModel> = listOf(
        CPA4000, LOC5600_CORAIL, LOC5600_SOREFAME, LOC5600_ARCO, LOC2600_ARCO, LOC2600_CORAIL, LOC2600_SOREFAME,
        LOC2600_SCHINDLER, LOC2600V_ARCO, LOC1400_DOURO, LOC1400, LOC1400_AZUL, LOC1400_AZUL_CARR, UTE2240, UQE2300,
        UQE2400, UQE3150, UQE3250, UME3400, UQE3500CP, UQE3500FT, UTD592, UDD0450, UDD0450_AMARELA, UDD0350, UDD9630,
        HISTORICO, SOCORRO, VAPOR, IP_INSPECAO,
        MEDWAY1400,
        MEDWAY1900,
        MEDWAY1900_VAGOES,
        MEDWAY1900_MISC,
        MEDWAY4700,
        MEDWAY4700_ALTOS,
        MEDWAY4700_CARROS,
        MEDWAY4700_CIMENTO,
        MEDWAY4700_CONTENTORES,
        MEDWAY4700_DUPLA,
        MEDWAY4700_FUEIROS,
        MEDWAY4700_MADEIRA,
        MEDWAY4700_PLATAFORMA,
        MEDWAY4700_TREMONHA,
        MEDWAY4700_VAGOES,
        MEDWAY4700_VAZIO,
        MEDWAY5000,
        MEDWAY5000_CONTENTORES,
        MEDWAY5000_FUEIROS,
        MEDWAY5000_MADEIRA,
        MEDWAY5000_MISC,
        MEDWAY5000_VAGOES,
        MEDWAY5600_VAGOES,
        MEDWAY5600_ALTOS,
        MEDWAY5600_CIMENTO,
        MEDWAY5600_CONTENTORES,
        MEDWAY5600_TREMONHA,
        CAPTRAIN1550,
        CAPTRAIN1550_CARROS,
        CAPTRAIN1550_CONTENTORES,
        CAPTRAIN1550_PLATAFORMA,
        CAPTRAIN1550_VAZIO,
        CAPTRAIN6000,
        CAPTRAIN6000_AMONIACO,
        CAPTRAIN6000_CONTENTORES,
        CAPTRAIN6000_FUEIROS,
        CAPTRAIN6000_JETFUEL,
        CAPTRAIN6000_MADEIRA,
        CAPTRAIN6000_TRAMESA,
        TAKARGO_CIMENTO,
        TAKARGO_CONTENTORES,
        TAKARGO_FUEIROS,
        TAKARGO_MADEIRA,
        CONTINENTAL,
    )

    /** Nomes antigos guardados em contribuições anteriores. */
    private val legacyNames = mapOf("AUT 350" to UDD0350)

    /** Modelo pelo nome guardado numa contribuição (ex.: "LOC 5600 + Sorefame"). */
    fun modelNamed(name: String?): TrainModel? = name?.let { n -> models.firstOrNull { it.name.equals(n, true) } ?: legacyNames[n] }

    private val ranges: List<Pair<IntRange, TrainModel>> = listOf(
        4001..4010 to CPA4000,
        2241..2297 to UTE2240,
        2301..2342 to UQE2300,
        2401..2414 to UQE2400,
        3151..3163 to UQE3150,
        3251..3271 to UQE3250,
        3401..3434 to UME3400,
        451..469 to UDD0450,
        351..369 to UDD0350,
        9631..9637 to UDD9630,
        5601..5620 to LOC5600_CORAIL,
        5621..5630 to MEDWAY5600_VAGOES,
        2601..2612 to LOC2600_ARCO,
        2621..2629 to LOC2600_ARCO,
        1401..1499 to LOC1400_DOURO,
        4701..4725 to MEDWAY4700,
    )

    /** UQE 3500: atribuída pelo número, não pelo operador. */
    private val ftUnits = (3501..3518) + (3551..3568)
    private val cpUnits3500 = (3519..3530) + (3569..3580)

    /** Pintura, operador e estado de cada unidade (K). */
    private val notes: Map<Int, String> = buildMap {
        listOf(1404, 1412, 1422, 1428, 1431, 1435, 1437, 1444, 1446, 1450, 1456, 1462, 1463, 1465, 1466).forEach { put(it, "Medway") }
        listOf(1408, 1415, 1429, 1432, 1436, 1438, 1455).forEach { put(it, "CP") }
        listOf(1413, 1424).forEach { put(it, "CP (pintura original)") }
        listOf(1427, 1461).forEach { put(it, "Em reparação") }
        listOf(1441, 1464).forEach { put(it, "Somafel") }
        listOf(1445, 1449).forEach { put(it, "Captrain") }
        listOf(459, 461).forEach { put(it, "Pintura amarela") }
        (451..469).filter { it != 459 && it != 461 }.forEach { put(it, "Pintura azul") }
        put(2294, "Demolida")
        put(2287, "Encostada para peças")
        (5621..5630).forEach { put(it, "Vendida e cedida à Medway") }
        (4701..4725).forEach { put(it, "Medway") }
        ftUnits.forEach { put(it, "Fertagus") }
    }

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
        val n = digits.toIntOrNull()
        if (n != null && n in ftUnits) return FleetUnit(raw, n.toString(), UQE3500FT, notes[n])
        if (n != null && n in cpUnits3500) return FleetUnit(raw, n.toString(), UQE3500CP)
        if (agencyId.equals("FT", true) || raw.uppercase().startsWith("UQE")) {
            val num = digits.trimStart('0')
            return FleetUnit(raw, num.ifEmpty { raw }, UQE3500FT)
        }
        var model = n?.let { num -> ranges.firstOrNull { num in it.first }?.second } ?: UNKNOWN
        if (model == LOC5600_CORAIL && beiras(routeHint)) model = LOC5600_SOREFAME
        if (model == UDD0450 && (n == 459 || n == 461)) model = UDD0450_AMARELA
        if (model == LOC1400_DOURO) model = when (notes[n]) {
            "Medway" -> MEDWAY1400
            "CP (pintura original)" -> LOC1400_AZUL
            "Somafel", "Captrain", "Em reparação" -> LOC1400
            else -> LOC1400_DOURO
        }
        val number = if (n != null && n < 1000) digits.padStart(4, '0') else digits.ifEmpty { raw }
        return FleetUnit(raw, number, model, n?.let { notes[it] })
    }

    private fun typical(model: TrainModel) = listOf(FleetUnit(raw = "", number = "", model = model))

    /**
     * Mercadorias: série pelo número (1552 → 1550, 1462 → 1400) e operador do comboio (Captrain, Medway).
     * Sem mais informação, com contentores; [isolated] = locomotiva isolada.
     */
    fun freightModel(number: String, operator: String?, isolated: Boolean): TrainModel? {
        val op = listOf("captrain", "medway").firstOrNull { operator?.contains(it, true) == true } ?: return null
        val n = number.filter { it.isDigit() }.toIntOrNull() ?: return null
        for (series in listOf(n / 50 * 50, n / 100 * 100).distinct()) {
            val base = "$op$series"
            val loaded = models.firstOrNull { it.image == "${base}_contentores" }
            val alone = models.firstOrNull { it.image == base }
            (if (isolated) alone ?: loaded else loaded ?: alone)?.let { return it }
        }
        return null
    }

    /** Mercadorias sem desenho da série: o desenho padrão do operador (Captrain, Medway). */
    fun freightDefault(operator: String?): TrainModel? = when {
        operator?.contains("captrain", true) == true -> CAPTRAIN6000_CONTENTORES
        operator?.contains("medway", true) == true -> MEDWAY4700_CONTENTORES
        else -> null
    }

    /**
     * Material habitual de cada serviço quando não se conhece a unidade concreta.
     * Regras indicadas pelo autor da app (atualizar aqui quando o material mudar).
     */
    fun typicalFor(category: ServiceCategory, origin: String?, destination: String?): List<FleetUnit>? {
        val route = "${origin.orEmpty()} ${destination.orEmpty()}"
        return when (category) {
            // Mercadorias e serviço: sem material habitual (depende de cada dia).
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
