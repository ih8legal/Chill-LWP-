package io.github.ih8legal.chillcabin.gl

import org.junit.Assert.*
import org.junit.Test

/** The parts of the app's hill shader that SceneLight repeats, with values read from 2.1.2. */
class SceneLightTest {
    @Test fun sunIsThereByDayAndGoneAtNight() {
        assertEquals(1f, SceneLight.sunPresence(1.10f, 1.07f, 0.93f, 0.89f), 1e-4f)
        assertEquals(0f, SceneLight.sunPresence(0f, 0f, 0f, -0.55f), 0f)
        assertEquals(0f, SceneLight.sunPresence(1.10f, 0.83f, 0.61f, -0.6f), 0f)
        val low = SceneLight.sunPresence(1.10f, 0.83f, 0.61f, -0.2f)
        assertTrue("$low", low > 0f && low < 1f)
    }

    @Test fun moreFogMeansMoreHaze() {
        assertEquals(0f, SceneLight.haze(0f), 0f)
        assertEquals(0f, SceneLight.haze(-1f), 0f)
        assertTrue(SceneLight.haze(0.10f) < 0.2f) // clear day
        assertTrue(SceneLight.haze(0.9f) > 0.7f)  // fog
        assertTrue(SceneLight.haze(50f) <= 1f)
    }

    @Test fun sunlitShareStaysInRange() {
        assertEquals(0f, SceneLight.sunShare(0f, 0.16f), 0f)
        assertEquals(0.35f, SceneLight.sunShare(1f, 0.16f), 1e-5f)
        assertTrue(SceneLight.sunShare(1f, 9f) <= 0.85f)
    }
}
