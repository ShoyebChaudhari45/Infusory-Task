package com.infusory.modelviewer

import com.google.android.filament.Engine
import com.google.android.filament.IndirectLight
import com.google.android.filament.Texture
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A small generated image-based light. Metallic PBR materials (the light bulb, most of the
 * microscope) have no diffuse response, so with only SceneView's directional light they render
 * black: they need something to reflect. A 64px gradient "studio" cubemap (bright above, dim
 * below) is enough for that and avoids shipping an HDR asset.
 */
object StudioLight {

    private const val FACE_SIZE = 64
    private const val INTENSITY = 30_000f

    fun create(engine: Engine): IndirectLight {
        val faceBytes = FACE_SIZE * FACE_SIZE * 3 * Float.SIZE_BYTES
        val buffer = ByteBuffer.allocateDirect(faceBytes * 6).order(ByteOrder.nativeOrder())
        // Filament's cubemap face order: +X, -X, +Y, -Y, +Z, -Z.
        for (face in 0 until 6) {
            for (row in 0 until FACE_SIZE) {
                val v = 1f - 2f * (row + 0.5f) / FACE_SIZE
                val brightness = when (face) {
                    2 -> 1.6f
                    3 -> 0.25f
                    else -> 0.6f + 0.5f * v
                }
                repeat(FACE_SIZE * 3) { buffer.putFloat(brightness) }
            }
        }
        buffer.flip()

        val reflections = Texture.Builder()
            .width(FACE_SIZE)
            .height(FACE_SIZE)
            .levels(7)
            .format(Texture.InternalFormat.R11F_G11F_B10F)
            .sampler(Texture.Sampler.SAMPLER_CUBEMAP)
            .build(engine)
        reflections.generatePrefilterMipmap(
            engine,
            Texture.PixelBufferDescriptor(buffer, Texture.Format.RGB, Texture.Type.FLOAT),
            IntArray(6) { it * faceBytes },
            Texture.PrefilterOptions().apply { sampleCount = 16 }
        )

        return IndirectLight.Builder()
            .reflections(reflections)
            .irradiance(1, floatArrayOf(0.7f, 0.7f, 0.7f))
            .intensity(INTENSITY)
            .build(engine)
    }
}
