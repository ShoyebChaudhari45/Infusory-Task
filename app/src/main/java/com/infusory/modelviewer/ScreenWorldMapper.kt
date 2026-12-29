package com.infusory.modelviewer

import kotlin.math.tan

/**
 * The scene uses one fixed, non-orbiting perspective camera looking down -Z at the origin.
 * Every loaded model lives on (or near) the z=0 plane, and each container's on-screen
 * rectangle is converted to/from this camera's world space with simple perspective math,
 * instead of pulling Filament's view/projection matrices at runtime. This keeps the camera
 * predictable (no built-in orbit gesture to fight with our own per-container gestures) and
 * keeps all screen<->world conversions in one small, easily-reasoned-about place.
 */
object ScreenWorldMapper {

    const val CAMERA_DISTANCE = 4.0f
    const val VERTICAL_FOV_DEGREES = 45.0

    private val halfFovRad = Math.toRadians(VERTICAL_FOV_DEGREES / 2.0)
    private val tanHalfFov = tan(halfFovRad).toFloat()

    /** Lens focal length giving [VERTICAL_FOV_DEGREES] on Filament's 24mm-tall sensor. */
    val FOCAL_LENGTH_MM = 12.0 / tan(halfFovRad)

    /** World-space units visible per screen pixel, at a given world depth z (0 = the plane models sit on). */
    fun worldPerPixel(viewportHeightPx: Int, z: Float = 0f): Float {
        val depthFromCamera = CAMERA_DISTANCE - z
        val visibleHalfHeight = depthFromCamera * tanHalfFov
        return (2f * visibleHalfHeight) / viewportHeightPx.coerceAtLeast(1)
    }

    /** Screen-space rect center/size (px) -> world-space position on the z=0 plane. */
    fun screenCenterToWorld(
        centerXPx: Float,
        centerYPx: Float,
        viewportWidthPx: Int,
        viewportHeightPx: Int
    ): FloatArray {
        val wpp = worldPerPixel(viewportHeightPx, z = 0f)
        val worldX = (centerXPx - viewportWidthPx / 2f) * wpp
        val worldY = -(centerYPx - viewportHeightPx / 2f) * wpp
        return floatArrayOf(worldX, worldY)
    }

    /** Container size in px -> the "largest dimension" world size a unit-sized model should be scaled to. */
    fun screenSizeToWorld(sizePx: Float, viewportHeightPx: Int): Float {
        return sizePx * worldPerPixel(viewportHeightPx, z = 0f)
    }

    /** World-space position (already includes the model's own rotation/translation) -> screen px. */
    fun worldToScreen(
        worldX: Float,
        worldY: Float,
        worldZ: Float,
        viewportWidthPx: Int,
        viewportHeightPx: Int
    ): FloatArray {
        val wpp = worldPerPixel(viewportHeightPx, z = worldZ)
        val screenX = viewportWidthPx / 2f + worldX / wpp
        val screenY = viewportHeightPx / 2f - worldY / wpp
        return floatArrayOf(screenX, screenY)
    }
}
