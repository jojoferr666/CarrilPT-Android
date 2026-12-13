package pt.carril.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class StopSummaryTest {
    private fun show(rows: List<StopRow>) = rows.joinToString(" ") { r ->
        when (r) { is StopRow.Stop -> "${r.index}"; is StopRow.Hidden -> "[${r.from}-${r.to}]" }
    }

    @Test fun shortTrainShowsAll() = assertEquals("0 1 2 3 4 5 6 7", show(summarizeStops(8, 3)))

    @Test fun middleOfLongTrain() = assertEquals("0 [1-7] 8 9 10 11 12 [13-19] 20", show(summarizeStops(21, 10)))

    @Test fun notStartedShowsFirstStops() = assertEquals("0 1 2 [3-19] 20", show(summarizeStops(21, null)))

    @Test fun singleHiddenStopIsShown() = assertEquals("0 1 2 3 4 5 [6-11] 12", show(summarizeStops(13, 3)))

    @Test fun nearEnd() = assertEquals("0 [1-16] 17 18 19 20", show(summarizeStops(21, 19)))
}
