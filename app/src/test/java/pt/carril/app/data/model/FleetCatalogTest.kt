package pt.carril.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class FleetCatalogTest {
    private fun check(raw: String, model: String, agency: String = "CP", operator: String? = null, isolated: Boolean = false) =
        assertEquals(raw, model, FleetCatalog.identify(raw, agency, operator = operator, isolated = isolated).model.name)

    @Test fun drawingComesFromTrainOperator() {
        // 731 (IC da CP) com a 5628: desenho da CP, não da Medway.
        check("5628", "LOC 5600 + Corail", operator = "CP Longo Curso")
        check("5628", "LOC 5600 Medway + contentores", operator = "MEDWAY")
        check("1404", "LOC 1400 + carruagens")
        check("1404", "LOC 1400 Medway", operator = "Medway")
        check("3599", "UQE 3500") // fora da lista: pelo operador
        check("3599", "UQE 3500 Fertagus", agency = "FT")
        check("0457", "UDD 0450")
    }

    @Test fun authorListFor3500And0450() {
        check("3505", "UQE 3500 Fertagus")
        check("3555", "UQE 3500 Fertagus", agency = "CP")
        check("3520", "UQE 3500", agency = "FT")
        check("3575", "UQE 3500")
        check("0459", "UDD 0450 amarela")
        check("461", "UDD 0450 amarela")
        check("0464", "UDD 0450")
        check("4705", "Unidade") // sem operador Medway não há desenho da série 4700
    }

    @Test fun isolatedCpLocomotive() {
        check("2603", "LOC 2600", isolated = true)
        check("2603", "LOC 2600 + Arco")
        check("1404", "LOC 1400", isolated = true)
        check("5610", "LOC 5600 + Corail", isolated = true) // sem desenho isolado da 5600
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
