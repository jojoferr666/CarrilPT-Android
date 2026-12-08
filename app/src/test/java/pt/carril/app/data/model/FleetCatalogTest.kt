package pt.carril.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class FleetCatalogTest {
    private fun check(raw: String, model: String, note: String? = null, agency: String = "CP") {
        val u = FleetCatalog.identify(raw, agency)
        assertEquals(raw, model, u.model.name)
        assertEquals(raw, note, u.note)
    }

    @Test fun uqe3500ByNumberNotOperator() {
        check("3505", "UQE 3500 Fertagus", "Fertagus")
        check("3520", "UQE 3500")
        check("3570", "UQE 3500", agency = "FT")
    }

    @Test fun liveriesAndStates() {
        check("1404", "LOC 1400 Medway", "Medway")
        check("1413", "LOC 1400 original (azul)", "CP (pintura original)")
        check("1441", "LOC 1400", "Somafel")
        check("0459", "UDD 0450 amarela", "Pintura amarela")
        check("2294", "UTE 2240", "Demolida")
        check("5625", "LOC 5600 Medway + vagões", "Vendida e cedida à Medway")
    }

    @Test fun freightSeriesFromNumberAndOperator() {
        // 95230 (Captrain) com a 1552: série 1550 com contentores; isolada = só a locomotiva.
        assertEquals(FleetCatalog.CAPTRAIN1550_CONTENTORES, FleetCatalog.freightModel("1552", "Captrain Pt", false))
        assertEquals(FleetCatalog.CAPTRAIN1550, FleetCatalog.freightModel("1552", "CAPTRAIN PT", true))
        assertEquals(FleetCatalog.CAPTRAIN6000_CONTENTORES, FleetCatalog.freightModel("6002", "Captrain", false))
        assertEquals(FleetCatalog.MEDWAY4700_CONTENTORES, FleetCatalog.freightModel("4705", "Medway", false))
        assertEquals(FleetCatalog.MEDWAY1400, FleetCatalog.freightModel("1462", "Medway", false))
        assertEquals(null, FleetCatalog.freightModel("1552", "CP", false))
    }

    @Test fun legacyModelName() {
        assertEquals(FleetCatalog.UDD0350, FleetCatalog.modelNamed("AUT 350"))
        assertEquals(FleetCatalog.models.size, FleetCatalog.models.map { it.name }.distinct().size)
    }
}
