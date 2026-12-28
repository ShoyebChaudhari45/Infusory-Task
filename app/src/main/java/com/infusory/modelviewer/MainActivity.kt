package com.infusory.modelviewer

import android.os.Bundle
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.infusory.modelviewer.databinding.ActivityMainBinding
import io.github.sceneview.math.Position
import io.github.sceneview.node.ModelNode
import kotlinx.coroutines.launch
import kotlin.math.min

class MainActivity : AppCompatActivity(), ModelContainerView.Listener {

    private lateinit var binding: ActivityMainBinding
    private val holders = mutableListOf<ModelInstanceHolder>()
    private var nextId = 0L
    private var addedCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Fixed, non-orbiting camera (see ScreenWorldMapper) - the SceneView's built-in
        // gesture manipulator never gets a chance to run since every touch lands on one of
        // our overlay views instead, but we also swallow anything that slips through.
        binding.sceneView.cameraNode.position = Position(0f, 0f, ScreenWorldMapper.CAMERA_DISTANCE)
        binding.sceneView.setOnTouchListener { _, _ -> true }

        binding.sceneView.post { refreshAllLabels() }
        binding.sceneView.onFrame = { refreshAllLabels() }

        binding.addModelFab.setOnClickListener {
            ModelPickerSheet(this) { entry -> addModel(entry) }.show()
        }
    }

    private fun addModel(entry: CatalogEntry) {
        val id = nextId++
        val labels = GlbLabelParser.parseLabels(this, entry.assetPath)

        val containerView = ModelContainerView(this, this)
        val containerSizePx = resources.displayMetrics.density * DEFAULT_CONTAINER_DP
        val cascadeOffset = (addedCount % 4) * (24 * resources.displayMetrics.density)
        addedCount++

        val centerX = binding.containerLayer.width / 2f + cascadeOffset
        val centerY = binding.containerLayer.height / 2f + cascadeOffset

        val lp = FrameLayout.LayoutParams(containerSizePx.toInt(), containerSizePx.toInt()).apply {
            leftMargin = (centerX - containerSizePx / 2f).toInt()
            topMargin = (centerY - containerSizePx / 2f).toInt()
        }
        containerView.layoutParams = lp
        containerView.tag = id
        binding.containerLayer.addView(containerView)

        val holder = ModelInstanceHolder(id, entry, containerView, binding.sceneView, labels)
        holder.setContainerRect(centerX, centerY, containerSizePx, containerSizePx)
        holders.add(holder)

        lifecycleScope.launch {
            val instance = binding.sceneView.modelLoader.loadModelInstance(entry.assetPath) ?: return@launch
            val node = ModelNode(modelInstance = instance, scaleToUnits = 1f, centerOrigin = Position(0f, 0f, 0f))
            binding.sceneView.addChildNode(node)
            holder.attachModelNode(node)
        }
    }

    private fun removeModel(holder: ModelInstanceHolder) {
        holder.close()
        holders.remove(holder)
    }

    private fun refreshAllLabels() {
        val width = binding.sceneView.width
        val height = binding.sceneView.height
        if (width == 0 || height == 0) return
        holders.forEach { it.syncNodeTransform() }
        val all = holders.flatMap { it.currentScreenLabels(width, height) }
        binding.labelOverlay.updateLabels(all)
    }

    private fun holderFor(view: ModelContainerView): ModelInstanceHolder? =
        holders.firstOrNull { it.containerView === view }

    // ---- ModelContainerView.Listener ----

    override fun onDrag(view: ModelContainerView, dxPx: Float, dyPx: Float) {
        val holder = holderFor(view) ?: return
        val layer = binding.containerLayer
        val newCenterX = (holder.centerXPx + dxPx).coerceIn(0f, layer.width.toFloat())
        val newCenterY = (holder.centerYPx + dyPx).coerceIn(0f, layer.height.toFloat())
        moveContainer(view, holder, newCenterX, newCenterY)
    }

    override fun onResize(view: ModelContainerView, scaleFactor: Float) {
        val holder = holderFor(view) ?: return
        val minSizePx = MIN_CONTAINER_DP * resources.displayMetrics.density
        val maxSizePx = min(binding.containerLayer.width, binding.containerLayer.height) * 0.9f
        val newWidth = (holder.widthPx * scaleFactor).coerceIn(minSizePx, maxSizePx)
        val newHeight = (holder.heightPx * scaleFactor).coerceIn(minSizePx, maxSizePx)
        resizeContainer(view, holder, newWidth, newHeight)
    }

    override fun onRotate(view: ModelContainerView, dYawDeg: Float, dPitchDeg: Float) {
        holderFor(view)?.applyRotation(dYawDeg, dPitchDeg)
    }

    override fun onZoom(view: ModelContainerView, scaleFactor: Float) {
        holderFor(view)?.applyZoom(scaleFactor)
    }

    override fun onInteractionToggleTapped(view: ModelContainerView) {
        holderFor(view)?.toggleInteractionMode()
    }

    override fun onLabelToggleTapped(view: ModelContainerView) {
        holderFor(view)?.toggleLabels()
    }

    override fun onCloseTapped(view: ModelContainerView) {
        holderFor(view)?.let { removeModel(it) }
    }

    private fun moveContainer(view: ModelContainerView, holder: ModelInstanceHolder, centerX: Float, centerY: Float) {
        val lp = view.layoutParams as FrameLayout.LayoutParams
        lp.leftMargin = (centerX - holder.widthPx / 2f).toInt()
        lp.topMargin = (centerY - holder.heightPx / 2f).toInt()
        view.layoutParams = lp
        holder.setContainerRect(centerX, centerY, holder.widthPx, holder.heightPx)
    }

    private fun resizeContainer(view: ModelContainerView, holder: ModelInstanceHolder, width: Float, height: Float) {
        val lp = view.layoutParams as FrameLayout.LayoutParams
        lp.width = width.toInt()
        lp.height = height.toInt()
        lp.leftMargin = (holder.centerXPx - width / 2f).toInt()
        lp.topMargin = (holder.centerYPx - height / 2f).toInt()
        view.layoutParams = lp
        holder.setContainerRect(holder.centerXPx, holder.centerYPx, width, height)
    }

    companion object {
        private const val DEFAULT_CONTAINER_DP = 220
        private const val MIN_CONTAINER_DP = 80
    }
}
