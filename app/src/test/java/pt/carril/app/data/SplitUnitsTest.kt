package pt.carril.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import pt.carril.app.data.local.LocalStore

class SplitUnitsTest {
    @Test fun coupledUnits() {
        assertEquals(listOf("2241", "2245"), LocalStore.splitUnits("2241+2245"))
        assertEquals(listOf("2282", "5605"), LocalStore.splitUnits("2282 (MUX-LSA) / 5605 (GUA-MUX)"))
        assertEquals(listOf("592.203"), LocalStore.splitUnits("592.203"))
        assertEquals(emptyList<String>(), LocalStore.splitUnits("N.D."))
    }
}
