package io.github.ih8legal.chillcabin.gl

import org.junit.Assert.*
import org.junit.Test

class NativityArtTest {
    @Test fun everyShapeParsesAndFitsTheTexture() {
        for (s in NativityArt.SHAPES) {
            val cmds = NativityArt.parse(s.d)
            assertTrue(cmds.first().op == 'M' || cmds.first().op == 'O')
            for (c in cmds) {
                val pts = if (c.op == 'O') listOf(c.v[0] - c.v[2] to c.v[1] - c.v[3], c.v[0] + c.v[2] to c.v[1] + c.v[3])
                else c.v.toList().chunked(2).map { it[0] to it[1] }
                for ((x, y) in pts) {
                    val r = s.stroke / 2
                    assertTrue("$x", x - r >= -NativityArt.HALF && x + r <= NativityArt.HALF)
                    assertTrue("$y", y - r >= NativityArt.TOP && y + r <= NativityArt.TOP + 2 * NativityArt.HALF)
                }
            }
        }
        for (ch in NativityArt.Channel.values()) assertTrue("$ch", NativityArt.SHAPES.any { it.channel == ch })
    }
    @Test fun badPathsAreRefused() {
        for (d in listOf("M 1", "X 1 2", "M 1 2 L 3", "1 2")) {
            assertThrows(d, IllegalArgumentException::class.java) { NativityArt.parse(d) }
        }
    }
    @Test fun shaderNumbersMatchTheConstants() {
        assertTrue(NativityShaders.STAR.contains("* 2.0 * ${NativityShaders.STAR_EXTENT};"))
        assertTrue(NativityShaders.LIGHT.contains("* 2.0 * ${NativityShaders.LIGHT_HALF};"))
        assertTrue(NativityShaders.LIGHT.contains("mix(-uSpan, ${NativityShaders.LIGHT_BELOW}, vUv.y)"))
        assertTrue(NativityShaders.SCENE.contains("(vUv.x - 0.5) * 1.08, -0.80 + 1.08 * vUv.y"))
        assertEquals(1.08f, 2 * NativityArt.HALF, 1e-6f); assertEquals(-0.80f, NativityArt.TOP, 0f)
    }
}
