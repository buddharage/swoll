package com.swoll.app.ui

import com.swoll.app.ui.coach.renderMarkdown
import com.swoll.app.ui.progress.estimatedOneRepMax
import org.junit.Assert.assertEquals
import org.junit.Test

class RenderingTest {
    @Test fun markdownMarkersAreRemoved() {
        val out = renderMarkdown("## Plan\n- **Squat** 3x5\n* keep *tight*\nUse 2*3 plates")
        assertEquals("Plan\n• Squat 3x5\n• keep tight\nUse 2*3 plates", out.text)
    }

    @Test fun boldAndItalicGetStyled() {
        val out = renderMarkdown("Go **heavy** and _not_ *slow*")
        assertEquals("Go heavy and _not_ slow", out.text)
        assertEquals(2, out.spanStyles.size)
    }

    @Test fun oneRepMaxUsesEpley() {
        assertEquals(100.0, estimatedOneRepMax(100.0, 1), 1e-9)
        assertEquals(116.67, estimatedOneRepMax(100.0, 5), 0.01)
    }
}
