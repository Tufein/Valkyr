package com.tufein.valkyr.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatePictureTrimTest {
    private val game = "Sonic.md"
    private fun pics(n: Int) = (1..n).map { StatePreviews.Candidate("Sonic.state$it.png", 10_000L - it) } // newest first

    @Test fun `a tidy-up keeps the newest few and lists the rest`() {
        val plan = StatePreviews.trimPlan(pics(10), game)
        assertEquals((7..10).map { "Sonic.state$it.png" }, plan.map { it.name })
    }

    @Test fun `nothing to remove when there are few pictures`() {
        assertTrue(StatePreviews.trimPlan(pics(StatePreviews.KEEP_PICTURES), game).isEmpty())
    }

    @Test fun `the automatic picture stays whatever its age and keep never drops below one`() {
        val list = pics(8) + StatePreviews.Candidate("Sonic.state.auto.png", 1L)
        assertFalse(StatePreviews.trimPlan(list, game).any { it.name.endsWith("auto.png") })
        assertEquals(7, StatePreviews.trimPlan(pics(8), game, keep = 0).size)
    }

    @Test fun `only state pictures of that game may be deleted`() {
        assertTrue(StatePreviews.isPreview("Sonic.state3.png", game))
        assertTrue(StatePreviews.isPreview("SONIC.STATE.AUTO.PNG", game))
        assertFalse(StatePreviews.isPreview("Sonic.state3", game))
        assertFalse(StatePreviews.isPreview("Sonic.srm", game))
        assertFalse(StatePreviews.isPreview("Sonic 2.state1.png", game))
        assertFalse(StatePreviews.isPreview("Sonic.png", game))
    }
}
