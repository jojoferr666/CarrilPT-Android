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

    @Test fun legacyModelName() {
        assertEquals(FleetCatalog.UDD0350, FleetCatalog.modelNamed("AUT 350"))
        assertEquals(FleetCatalog.models.size, FleetCatalog.models.map { it.name }.distinct().size)
    }
}
