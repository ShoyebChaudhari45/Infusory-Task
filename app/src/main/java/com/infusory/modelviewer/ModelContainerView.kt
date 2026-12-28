package com.infusory.modelviewer

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.core.content.ContextCompat
import kotlin.math.hypot

/**
 * The draggable/resizable chrome for one on-screen model: a border + the three always-visible
 * buttons (interaction toggle, label toggle, close). It never touches the 3D content itself -
 * it only reports gesture deltas and button taps to [Listener]; [MainActivity] decides what a
 * delta means (move/resize vs. rotate/zoom) and applies it to both this view's bounds and the
 * matching [io.github.sceneview.node.ModelNode].
 *
 * Touch model: a one-finger drag reports onDrag/onRotate depending on [isInteractionMode]; a
 * two-finger pinch reports onScale/onZoom the same way. The two gesture sets never fire in the
 * same mode (section 1.7 of the spec), since both read the same [isInteractionMode] flag.
 */
class ModelContainerView(
    context: Context,
    private val listener: Listener
) : FrameLayout(context) {

    interface Listener {
        fun onDrag(view: ModelContainerView, dxPx: Float, dyPx: Float)
        fun onResize(view: ModelContainerView, scaleFactor: Float)
        fun onRotate(view: ModelContainerView, dYawDeg: Float, dPitchDeg: Float)
        fun onZoom(view: ModelContainerView, scaleFactor: Float)
        fun onInteractionToggleTapped(view: ModelContainerView)
        fun onLabelToggleTapped(view: ModelContainerView)
        fun onCloseTapped(view: ModelContainerView)
    }

    var isInteractionMode = false
        private set

    private val border = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(0x00000000)
        cornerRadius = 12f
    }

    private val interactionButton: ImageButton
    private val labelButton: ImageButton
    private val closeButton: ImageButton

    // Single-pointer drag tracking.
    private var primaryPointerId = MotionEvent.INVALID_POINTER_ID
    private var lastX = 0f
    private var lastY = 0f

    // Second-pointer pinch tracking.
    private var secondaryPointerId = MotionEvent.INVALID_POINTER_ID
    private var lastPinchDistance = 0f

    init {
        background = border
        setPadding(4, 4, 4, 4)

        interactionButton = makeButton(android.R.drawable.ic_menu_rotate) {
            listener.onInteractionToggleTapped(this)
        }
        labelButton = makeButton(android.R.drawable.ic_menu_info_details) {
            listener.onLabelToggleTapped(this)
        }
        closeButton = makeButton(android.R.drawable.ic_menu_close_clear_cancel) {
            listener.onCloseTapped(this)
        }

        addView(buttonColumn(interactionButton, labelButton, closeButton))
        refreshModeVisuals()
    }

    private fun buttonColumn(vararg buttons: ImageButton): View {
        val column = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        buttons.forEach { column.addView(it) }
        val lp = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        lp.gravity = Gravity.TOP or Gravity.END
        column.layoutParams = lp
        return column
    }

    private fun makeButton(iconRes: Int, onClick: () -> Unit): ImageButton {
        val sizePx = (32 * resources.displayMetrics.density).toInt()
        val marginPx = (4 * resources.displayMetrics.density).toInt()
        return ImageButton(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, iconRes))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(context, R.color.button_background))
            }
            imageTintList = ContextCompat.getColorStateList(context, R.color.button_icon)
            val lp = android.widget.LinearLayout.LayoutParams(sizePx, sizePx)
            lp.setMargins(marginPx, marginPx, marginPx, marginPx)
            layoutParams = lp
            setOnClickListener { onClick() }
        }
    }

    fun setInteractionMode(active: Boolean) {
        isInteractionMode = active
        refreshModeVisuals()
    }

    fun setLabelsVisible(visible: Boolean) {
        labelButton.alpha = if (visible) 1f else 0.55f
    }

    private fun refreshModeVisuals() {
        val colorRes = if (isInteractionMode) R.color.container_border_interaction else R.color.container_border_normal
        border.setStroke((2 * resources.displayMetrics.density).toInt(), ContextCompat.getColor(context, colorRes))
        interactionButton.alpha = if (isInteractionMode) 1f else 0.7f
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                primaryPointerId = event.getPointerId(0)
                lastX = event.x
                lastY = event.y
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (secondaryPointerId == MotionEvent.INVALID_POINTER_ID) {
                    val newIndex = event.actionIndex
                    secondaryPointerId = event.getPointerId(newIndex)
                    lastPinchDistance = pointerDistance(event)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (secondaryPointerId != MotionEvent.INVALID_POINTER_ID &&
                    findPointerIndex(event, secondaryPointerId) != -1
                ) {
                    val distance = pointerDistance(event)
                    if (lastPinchDistance > 0f) {
                        val factor = distance / lastPinchDistance
                        if (isInteractionMode) listener.onZoom(this, factor) else listener.onResize(this, factor)
                    }
                    lastPinchDistance = distance
                } else {
                    val index = findPointerIndex(event, primaryPointerId)
                    if (index != -1) {
                        val x = event.getX(index)
                        val y = event.getY(index)
                        val dx = x - lastX
                        val dy = y - lastY
                        if (isInteractionMode) {
                            listener.onRotate(this, dx * ROTATE_SENSITIVITY, dy * ROTATE_SENSITIVITY)
                        } else {
                            listener.onDrag(this, dx, dy)
                        }
                        lastX = x
                        lastY = y
                    }
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val liftedId = event.getPointerId(event.actionIndex)
                if (liftedId == secondaryPointerId) {
                    secondaryPointerId = MotionEvent.INVALID_POINTER_ID
                    val index = findPointerIndex(event, primaryPointerId)
                    if (index != -1) {
                        lastX = event.getX(index)
                        lastY = event.getY(index)
                    }
                } else if (liftedId == primaryPointerId) {
                    // The finger we were tracking as primary left; promote the other one.
                    primaryPointerId = secondaryPointerId
                    secondaryPointerId = MotionEvent.INVALID_POINTER_ID
                    val index = findPointerIndex(event, primaryPointerId)
                    if (index != -1) {
                        lastX = event.getX(index)
                        lastY = event.getY(index)
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                primaryPointerId = MotionEvent.INVALID_POINTER_ID
                secondaryPointerId = MotionEvent.INVALID_POINTER_ID
                lastPinchDistance = 0f
            }
        }
        return true
    }

    private fun findPointerIndex(event: MotionEvent, pointerId: Int): Int {
        if (pointerId == MotionEvent.INVALID_POINTER_ID) return -1
        return event.findPointerIndex(pointerId)
    }

    private fun pointerDistance(event: MotionEvent): Float {
        val i0 = findPointerIndex(event, primaryPointerId)
        val i1 = findPointerIndex(event, secondaryPointerId)
        if (i0 == -1 || i1 == -1) return 0f
        val dx = event.getX(i0) - event.getX(i1)
        val dy = event.getY(i0) - event.getY(i1)
        return hypot(dx, dy)
    }

    companion object {
        private const val ROTATE_SENSITIVITY = 0.4f
    }
}
