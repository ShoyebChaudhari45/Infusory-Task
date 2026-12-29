package com.infusory.modelviewer

import android.graphics.RectF
import io.github.sceneview.SceneView
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.math.Scale
import io.github.sceneview.math.Transform
import io.github.sceneview.math.toQuaternion
import io.github.sceneview.node.ModelNode

/**
 * Everything one on-screen model needs: its chrome ([containerView]), its render node
 * ([modelNode]), and the small bit of state the two gesture modes read/write (section 1.7 -
 * normal mode moves/resizes the container; interaction mode rotates/zooms the model instead,
 * and the two never touch the same state at the same time because [ModelContainerView] only
 * ever calls one set of callbacks per mode).
 */
class ModelInstanceHolder(
    val id: Long,
    val catalogEntry: CatalogEntry,
    val containerView: ModelContainerView,
    private val sceneView: SceneView,
    private val labels: List<NodeLabel>
) {
    var modelNode: ModelNode? = null
        private set

    /** Label text -> Filament entity of its empty node, resolved once the model finishes loading. */
    private var labelAnchors: List<Pair<String, Int>> = emptyList()

    /** Scale that makes the model's largest dimension 1 world unit, and its bounding-box centre. */
    private var unitScale = 1f
    private var modelCenter = Position(0f, 0f, 0f)

    var labelsVisible = false
        private set

    // Container rect, in containerLayer (= screen) pixel coordinates.
    var centerXPx = 0f
    var centerYPx = 0f
    var widthPx = 0f
    var heightPx = 0f

    // Interaction-mode-only state; never touched while in normal mode.
    private var yawDeg = 0f
    private var pitchDeg = 0f
    private var zoomFactor = 1f

    private val worldMatrix = FloatArray(16)

    /**
     * Re-applies the container rect / rotation to [modelNode]. Cheap (a couple of float ops
     * and a transform write), so [MainActivity] calls it unconditionally every frame rather
     * than tracking "did the viewport size become available since the last update" itself -
     * that race only matters once, right after a model is added before the first layout pass,
     * but there's no reason to special-case it when just re-syncing is this inexpensive.
     */
    fun syncNodeTransform() {
        applyTransformToNode()
    }

    private var framesSinceAttach = 0

    /** Keeps the spinner up until the loaded model has had a few frames to appear. */
    fun updateLoading() {
        if (modelNode == null || framesSinceAttach >= FRAMES_UNTIL_DRAWN) return
        if (++framesSinceAttach == FRAMES_UNTIL_DRAWN) containerView.setLoading(false)
    }

    /** Screen rect of the box's title bar, which labels must not cover. */
    fun headerRect(): RectF {
        val top = centerYPx - heightPx / 2f
        val headerPx = ModelContainerView.HEADER_DP * containerView.resources.displayMetrics.density
        return RectF(centerXPx - widthPx / 2f, top, centerXPx + widthPx / 2f, top + headerPx)
    }

    fun attachModelNode(node: ModelNode) {
        modelNode = node
        val box = node.boundingBox
        modelCenter = Position(box.center[0], box.center[1], box.center[2])
        unitScale = 0.5f / box.halfExtent.max().coerceAtLeast(1e-6f)
        // Part labels live on empty nodes (no mesh). ModelNode.nodes only contains mesh, light
        // and camera nodes, so the empties are looked up by name on the Filament asset itself.
        labelAnchors = labels.mapNotNull { label ->
            val entity = node.modelInstance.asset.getFirstEntityByName(label.nodeName)
            if (entity != 0) label.text to entity else null
        }
        applyTransformToNode()
    }

    fun setContainerRect(centerX: Float, centerY: Float, width: Float, height: Float) {
        centerXPx = centerX
        centerYPx = centerY
        widthPx = width
        heightPx = height
        applyTransformToNode()
    }

    fun toggleInteractionMode() {
        containerView.setInteractionMode(!containerView.isInteractionMode)
    }

    fun toggleLabels() {
        labelsVisible = !labelsVisible
        containerView.setLabelsVisible(labelsVisible)
    }

    fun applyRotation(dYawDeg: Float, dPitchDeg: Float) {
        yawDeg = (yawDeg + dYawDeg) % 360f
        pitchDeg = (pitchDeg + dPitchDeg).coerceIn(-85f, 85f)
        applyTransformToNode()
    }

    fun applyZoom(factor: Float) {
        zoomFactor = (zoomFactor * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        applyTransformToNode()
    }

    /** Current screen-space anchor points for every labelled node, or empty if labels are hidden/not loaded. */
    fun currentScreenLabels(viewportWidthPx: Int, viewportHeightPx: Int): List<ScreenLabel> {
        if (!labelsVisible || modelNode == null) return emptyList()
        val transforms = sceneView.engine.transformManager
        return labelAnchors.map { (text, entity) ->
            // Column-major 4x4: the translation is elements 12..14.
            val world = transforms.getWorldTransform(transforms.getInstance(entity), worldMatrix)
            val screen = ScreenWorldMapper.worldToScreen(world[12], world[13], world[14], viewportWidthPx, viewportHeightPx)
            ScreenLabel(text, screen[0], screen[1])
        }
    }

    fun close() {
        (containerView.parent as? android.view.ViewGroup)?.removeView(containerView)
        modelNode?.let { node ->
            sceneView.removeChildNode(node)
            node.destroy()
        }
        modelNode = null
    }

    /**
     * Writes position, rotation and scale in one go. (Node.setScale(Float) in SceneView 1.2.6
     * only changes a temporary copy, so it can't be used here.) The position is offset so the
     * model's bounding-box centre, not its glTF origin, sits in the middle of the container and
     * is the point it rotates around.
     */
    private fun applyTransformToNode() {
        val node = modelNode ?: return
        val viewportWidth = sceneView.width.takeIf { it > 0 } ?: return
        val viewportHeight = sceneView.height.takeIf { it > 0 } ?: return
        val headerPx = ModelContainerView.HEADER_DP * containerView.resources.displayMetrics.density
        val worldXY = ScreenWorldMapper.screenCenterToWorld(centerXPx, centerYPx + headerPx / 2f, viewportWidth, viewportHeight)
        val worldSize = ScreenWorldMapper.screenSizeToWorld(
            minOf(widthPx, heightPx - headerPx) * CONTENT_FILL, viewportHeight
        ) * zoomFactor
        val scale = worldSize * unitScale
        val rotation = Rotation(pitchDeg, yawDeg, 0f).toQuaternion()
        val position = Position(worldXY[0], worldXY[1], 0f) - rotation * (modelCenter * scale)
        node.transform = Transform(position, rotation, Scale(scale))
    }

    companion object {
        /** Leaves a small margin between the model and its box. */
        private const val CONTENT_FILL = 0.92f
        private const val FRAMES_UNTIL_DRAWN = 10
        private const val MIN_ZOOM = 0.3f
        private const val MAX_ZOOM = 4f
    }
}
