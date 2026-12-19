package dev.mobs.render

import org.junit.Assert.*
import org.junit.Test

class BrowserScaleTest {
    @Test fun restoresOutputScaleAfterEachCut() {
        val page = BrowserScale()
        assertNull(page.takeCorrection())
        for (scale in listOf(2.625f, 2f, 1.5f)) {
            page.viewportChanged()
            page.changed(scale)
            assertEquals(1f, scale * requireNotNull(page.takeCorrection()), .001f)
            page.changed(1f)
            assertNull(page.takeCorrection())
        }
    }

    @Test fun rapidCutsCannotApplyTheSameZoomTwice() {
        val page = BrowserScale()
        page.changed(2f)
        assertNotNull(page.takeCorrection())
        page.viewportChanged()
        assertNull(page.takeCorrection())
    }

    @Test fun ignoresTransientZoomAndRounding() {
        val page = BrowserScale()
        page.changed(3f)
        page.changed(1f)
        assertNull(page.takeCorrection())
        for (value in listOf(1.001f, .5f, 0f, Float.NaN, Float.POSITIVE_INFINITY)) {
            page.changed(value)
            assertNull(page.takeCorrection())
        }
    }

    @Test fun clampedPageDoesNotTriggerRepeatedZoomOperations() {
        val page = BrowserScale()
        page.changed(3f)
        assertNotNull(page.takeCorrection())
        page.changed(2f)
        repeat(30) { assertNull(page.takeCorrection()) }
        page.viewportChanged()
        assertEquals(.5f, requireNotNull(page.takeCorrection()), .001f)
    }
}
