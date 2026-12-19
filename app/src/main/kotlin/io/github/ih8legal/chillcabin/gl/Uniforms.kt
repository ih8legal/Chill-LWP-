package io.github.ih8legal.chillcabin.gl

import io.github.ih8legal.chillcabin.model.Placement
import io.github.ih8legal.chillcabin.model.SmokeParams

/** Pure geometry for the plume quad, in the near hill layer's model space (the space layerDraw's MVP maps to clip). */
object Uniforms {
    fun quadRect(
        tileX: Float, tileY: Float, tileW: Float, tileH: Float, skyH: Float,
        pl: Placement, p: SmokeParams,
    ): FloatArray = floatArrayOf(0f, 0f, 0f, 0f) // STUB
    fun baseColumn(tileX: Float, tileW: Float, pl: Placement, p: SmokeParams, rect: FloatArray): FloatArray =
        floatArrayOf(0f, 0f, 0f) // STUB
}
