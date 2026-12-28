package com.infusory.modelviewer

import io.github.sceneview.SceneView
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.node.ModelNode
import io.github.sceneview.node.Node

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

    /** Child nodes resolved by name once the model finishes loading, for label projection. */
    private var labelAnchorNodes: List<Pair<String, Node>> = emptyList()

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

    /**
     * Re-applies the container rect / rotation to [modelNode]. Cheap (a couple of float ops
     * and a transform write), so [MainActivity] calls it unconditionally every frame rather
     * than tracking "did the viewport size become available since the last update" itself -
     * that race only matters once, right after a model is added before the first layout pass,
     * but there's no reason to special-case it when just re-syncing is this inexpensive.
     */
    fun syncNodeTransform() {
        applyContainerToNode()
        applyRotationToNode()
    }

    fun attachModelNode(node: ModelNode) {
        modelNode = node
        // Empty nodes (no mesh) are where this task's part labels live. ModelNode.nodes is a
        // Map<String, Any> covering every child regardless of type - entities with no
        // mesh/light/camera component are plain Node instances (no ChildNode.name of their
        // own), so we keep the glTF name as the map key instead of reading it back off the node.
        labelAnchorNodes = labels.mapNotNull { label ->
            (node.nodes[label.nodeName] as? Node)?.let { label.nodeName to it }
        }
        applyContainerToNode()
        applyRotationToNode()
    }

    fun setContainerRect(centerX: Float, centerY: Float, width: Float, height: Float) {
        centerXPx = centerX
        centerYPx = centerY
        widthPx = width
        heightPx = height
        applyContainerToNode()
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
        applyRotationToNode()
    }

    fun applyZoom(factor: Float) {
        zoomFactor = (zoomFactor * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        applyContainerToNode()
    }

    /** Current screen-space anchor points for every labelled node, or empty if labels are hidden/not loaded. */
    fun currentScreenLabels(viewportWidthPx: Int, viewportHeightPx: Int): List<ScreenLabel> {
        if (!labelsVisible || labelAnchorNodes.isEmpty()) return emptyList()
        return labelAnchorNodes.mapNotNull { (nodeName, node) ->
            val textFor = labels.firstOrNull { it.nodeName == nodeName }?.text ?: return@mapNotNull null
            val world = node.worldPosition
            val screen = ScreenWorldMapper.worldToScreen(world.x, world.y, world.z, viewportWidthPx, viewportHeightPx)
            ScreenLabel(textFor, screen[0], screen[1])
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

    private fun applyContainerToNode() {
        val node = modelNode ?: return
        val viewportWidth = sceneView.width.takeIf { it > 0 } ?: return
        val viewportHeight = sceneView.height.takeIf { it > 0 } ?: return
        val worldXY = ScreenWorldMapper.screenCenterToWorld(centerXPx, centerYPx, viewportWidth, viewportHeight)
        node.position = Position(worldXY[0], worldXY[1], 0f)
        val worldSize = ScreenWorldMapper.screenSizeToWorld(minOf(widthPx, heightPx), viewportHeight) * zoomFactor
        node.setScale(worldSize)
    }

    private fun applyRotationToNode() {
        modelNode?.rotation = Rotation(pitchDeg, yawDeg, 0f)
    }

    companion object {
        private const val MIN_ZOOM = 0.3f
        private const val MAX_ZOOM = 4f
    }
}
