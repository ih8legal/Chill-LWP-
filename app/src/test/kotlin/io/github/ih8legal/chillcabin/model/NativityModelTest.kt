package io.github.ih8legal.chillcabin.model

import org.junit.Assert.*
import org.junit.Test

class NativityModelTest {
    @Test fun onlyInDecember() {
        for (m in 1..11) for (d in 1..28) {
            assertEquals(0f, NativityModel.star(m, d), 0f); assertEquals(0f, NativityModel.light(m, d), 0f)
        }
        assertEquals("gone on Jan 1", NativityLook(0f, 0f), NativityModel.look(1, 1, 0f))
        assertEquals("still there on Dec 31", NativityLook(1f, 1f), NativityModel.look(12, 31, 0f))
    }
    @Test fun starGrowsEveryNightUntilTheEighteenth() {
        assertTrue("faint but there on the 1st", NativityModel.star(12, 1) in 0.1f..0.3f)
        for (d in 2..18) assertTrue("Dec $d", NativityModel.star(12, d) > NativityModel.star(12, d - 1))
        for (d in 18..31) assertEquals("Dec $d", 1f, NativityModel.star(12, d), 1e-6f)
    }
    @Test fun lightStartsAWeekBeforeChristmas() {
        for (d in 1..17) assertEquals("Dec $d", 0f, NativityModel.light(12, d), 0f)
        assertTrue(NativityModel.light(12, 18) > 0.3f)
        for (d in 19..24) assertTrue("Dec $d", NativityModel.light(12, d) > NativityModel.light(12, d - 1))
        for (d in 24..31) assertEquals("Dec $d", 1f, NativityModel.light(12, d), 1e-6f)
    }
    @Test fun nightOnly() {
        assertEquals(NativityLook(0f, 0f), NativityModel.look(12, 25, 1f))
        assertEquals(NativityLook(1f, 1f), NativityModel.look(12, 25, 0f))
        assertEquals(0.5f, NativityModel.look(12, 25, 0.5f).light, 1e-6f)
    }
    @Test fun twinkleIsGentleAndLoops() {
        var t = 0f
        while (t < 20f) { assertTrue(NativityModel.twinkle(t) in 0.89f..1.001f); t += 0.05f }
        assertEquals(NativityModel.twinkle(0f), NativityModel.twinkle(20f), 1e-3f)
    }
    @Test fun spotsStandOnTheLeftAtTheDefaultScroll() {
        // Tile = J = 2244 wide, screen I = 1008, origin -N0 (see PlacementsTest).
        for ((scene, n0) in listOf(0 to 618f, 1 to 0.15f * 2244f, 2 to 0.1f * 2244f)) {
            val s = NativitySpots.forScene(scene)!!
            val x = (s.x * 2244f - n0) / 1008f
            assertEquals("scene $scene", s.restX, x, 0.005f)
            val far = NativitySpots.REACH + NativitySpots.SIZE
            assertTrue("clear of the app names and the edge, wherever the ground is", x + far < 0.38f && x - far > 0.05f)
        }
        for (id in listOf(3, 4, 5, 6, 8, 9, 10)) assertNull("scene $id", NativitySpots.forScene(id))
    }
}
