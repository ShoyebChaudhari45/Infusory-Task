package com.infusory.modelviewer

import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.filament.Skybox
import com.infusory.modelviewer.databinding.ActivityMainBinding
import io.github.sceneview.math.Position
import io.github.sceneview.node.ModelNode
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

class MainActivity : AppCompatActivity(), ModelContainerView.Listener {

    private lateinit var binding: ActivityMainBinding
    private val holders = mutableListOf<ModelInstanceHolder>()
    private var nextId = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Fixed, non-orbiting camera (see ScreenWorldMapper) - the SceneView's built-in
        // gesture manipulator never gets a chance to run since every touch lands on one of
        // our overlay views instead, but we also swallow anything that slips through.
        binding.sceneView.cameraNode.position = Position(0f, 0f, ScreenWorldMapper.CAMERA_DISTANCE)
        binding.sceneView.cameraNode.focalLength = ScreenWorldMapper.FOCAL_LENGTH_MM
        binding.sceneView.indirectLight = StudioLight.create(binding.sceneView.engine)
        binding.sceneView.skybox = Skybox.Builder().color(0.007f, 0.008f, 0.012f, 1f).build(binding.sceneView.engine)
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

        val containerView = ModelContainerView(this, entry.displayName, this)
        val containerSizePx = resources.displayMetrics.density * DEFAULT_CONTAINER_DP
        val (centerX, centerY) = freeSpot(containerSizePx)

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
        updateEmptyState()

        lifecycleScope.launch {
            val instance = binding.sceneView.modelLoader.loadModelInstance(entry.assetPath)
            // The box may have been closed while its model was still loading.
            if (holder !in holders) return@launch
            if (instance == null) {
                removeModel(holder)
                Toast.makeText(this@MainActivity, getString(R.string.load_failed, entry.displayName), Toast.LENGTH_LONG).show()
                return@launch
            }
            val hierarchy = GltfHierarchy.capture(binding.sceneView.engine, instance)
            val node = ModelNode(modelInstance = instance)
            binding.sceneView.addChildNode(node)
            hierarchy.restore()
            holder.attachModelNode(node)
        }
    }

    /** Centre for a new box: the candidate spot that overlaps the existing boxes least. */
    private fun freeSpot(sizePx: Float): Pair<Float, Float> {
        val width = binding.containerLayer.width.toFloat()
        val height = binding.containerLayer.height.toFloat()
        val margin = 8 * resources.displayMetrics.density
        val xs = listOf(width / 2f, sizePx / 2f + margin, width - sizePx / 2f - margin)
        val ys = listOf(height / 2f, sizePx / 2f + margin, height - sizePx / 2f - margin)
        val spots = ys.flatMap { y -> xs.map { x -> x to y } }
        return spots.minByOrNull { (x, y) ->
            holders.sumOf { h ->
                val overlapX = ((sizePx + h.widthPx) / 2f - abs(x - h.centerXPx)).coerceAtLeast(0f)
                val overlapY = ((sizePx + h.heightPx) / 2f - abs(y - h.centerYPx)).coerceAtLeast(0f)
                (overlapX * overlapY).toDouble()
            }
        } ?: (width / 2f to height / 2f)
    }

    private fun updateEmptyState() {
        binding.emptyState.visibility = if (holders.isEmpty()) View.VISIBLE else View.GONE
        // Icon-only once models are on screen, so the button doesn't cover them.
        if (holders.isEmpty()) binding.addModelFab.extend() else binding.addModelFab.shrink()
    }

    private fun removeModel(holder: ModelInstanceHolder) {
        holder.close()
        holders.remove(holder)
        updateEmptyState()
    }

    private fun refreshAllLabels() {
        val width = binding.sceneView.width
        val height = binding.sceneView.height
        if (width == 0 || height == 0) return
        holders.forEach {
            it.syncNodeTransform()
            it.updateLoading()
        }
        val all = holders.flatMap { it.currentScreenLabels(width, height) }
        binding.labelOverlay.updateLabels(all, holders.map { it.headerRect() })
    }

    private fun holderFor(view: ModelContainerView): ModelInstanceHolder? =
        holders.firstOrNull { it.containerView === view }

    // ---- ModelContainerView.Listener ----

    override fun onDrag(view: ModelContainerView, dxPx: Float, dyPx: Float) {
        val holder = holderFor(view) ?: return
        val layer = binding.containerLayer
        val newCenterX = keepInside(holder.centerXPx + dxPx, holder.widthPx, layer.width)
        val newCenterY = keepInside(holder.centerYPx + dyPx, holder.heightPx, layer.height)
        moveContainer(view, holder, newCenterX, newCenterY)
    }

    override fun onResize(view: ModelContainerView, scaleFactor: Float) {
        val holder = holderFor(view) ?: return
        val minSizePx = MIN_CONTAINER_DP * resources.displayMetrics.density
        val maxSizePx = min(binding.containerLayer.width, binding.containerLayer.height) * 0.9f
        val newWidth = (holder.widthPx * scaleFactor).coerceIn(minSizePx, maxSizePx)
        val newHeight = (holder.heightPx * scaleFactor).coerceIn(minSizePx, maxSizePx)
        resizeContainer(view, holder, newWidth, newHeight)
        val layer = binding.containerLayer
        moveContainer(
            view, holder,
            keepInside(holder.centerXPx, newWidth, layer.width),
            keepInside(holder.centerYPx, newHeight, layer.height)
        )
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

    /** Clamps a box centre so the whole box, and with it the buttons, stays on screen. */
    private fun keepInside(center: Float, sizePx: Float, limitPx: Int): Float =
        center.coerceIn(sizePx / 2f, (limitPx - sizePx / 2f).coerceAtLeast(sizePx / 2f))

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
        private const val DEFAULT_CONTAINER_DP = 260
        private const val MIN_CONTAINER_DP = 220
    }
}
