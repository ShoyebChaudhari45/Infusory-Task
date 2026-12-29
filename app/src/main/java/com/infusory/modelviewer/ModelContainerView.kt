package com.infusory.modelviewer

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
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
    private val title: String,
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
        cornerRadius = CORNER_DP * resources.displayMetrics.density
    }

    private val modeText = text(11f, R.color.text_secondary)
    private val interactionButton = makeButton(R.drawable.ic_rotate) { listener.onInteractionToggleTapped(this) }
    private val labelButton = makeButton(R.drawable.ic_label) { listener.onLabelToggleTapped(this) }
    private val closeButton = makeButton(R.drawable.ic_close) { listener.onCloseTapped(this) }
    private val loadingSpinner = ProgressBar(context)

    // Single-pointer drag tracking.
    private var primaryPointerId = MotionEvent.INVALID_POINTER_ID
    private var lastX = 0f
    private var lastY = 0f

    // Second-pointer pinch tracking.
    private var secondaryPointerId = MotionEvent.INVALID_POINTER_ID
    private var lastPinchDistance = 0f

    init {
        background = border
        // Keeps the header inside the border instead of on top of it.
        setPadding(dp(2), dp(2), dp(2), dp(2))
        addView(header(), LayoutParams(LayoutParams.MATCH_PARENT, dp(HEADER_DP)))
        addView(loadingSpinner, LayoutParams(dp(40), dp(40), Gravity.CENTER).apply { topMargin = dp(HEADER_DP) / 2 })
        closeButton.contentDescription = context.getString(R.string.close_model, title)
        setInteractionMode(false)
        setLabelsVisible(false)
    }

    /** Name and current mode on the left, the three buttons on the right; the model sits below it. */
    private fun header() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            setColor(ContextCompat.getColor(context, R.color.container_header))
            val r = dp(CORNER_DP).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        val titles = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            addView(text(14f, R.color.text_primary).apply { text = title })
            addView(modeText)
        }
        addView(titles, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        listOf(interactionButton, labelButton, closeButton).forEach {
            addView(it, LinearLayout.LayoutParams(dp(BUTTON_DP), dp(BUTTON_DP)))
        }
    }

    private fun text(sizeSp: Float, colorRes: Int) = TextView(context).apply {
        textSize = sizeSp
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(ContextCompat.getColor(context, colorRes))
    }

    private fun makeButton(iconRes: Int, onClick: () -> Unit) = ImageButton(context).apply {
        setImageResource(iconRes)
        setOnClickListener { onClick() }
        setActive(this, null)
    }

    /** Fills the button with [activeColorRes] while its mode is on; null means off. */
    private fun setActive(button: ImageButton, activeColorRes: Int?) {
        val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (activeColorRes != null) ContextCompat.getColor(context, activeColorRes) else Color.TRANSPARENT)
        }
        // 48dp touch target, 36dp visible circle.
        button.background = InsetDrawable(circle, dp(6))
        button.imageTintList = ContextCompat.getColorStateList(
            context, if (activeColorRes != null) R.color.on_accent else R.color.text_primary
        )
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    fun setInteractionMode(active: Boolean) {
        isInteractionMode = active
        val borderColor = if (active) R.color.container_border_interaction else R.color.container_border_normal
        border.setStroke(dp(2), ContextCompat.getColor(context, borderColor))
        setActive(interactionButton, if (active) R.color.container_border_interaction else null)
        modeText.setText(if (active) R.string.mode_rotate else R.string.mode_move)
        interactionButton.contentDescription =
            context.getString(if (active) R.string.stop_rotating else R.string.start_rotating, title)
    }

    fun setLabelsVisible(visible: Boolean) {
        setActive(labelButton, if (visible) R.color.label_connector else null)
        labelButton.contentDescription =
            context.getString(if (visible) R.string.hide_labels else R.string.show_labels, title)
    }

    fun setLoading(loading: Boolean) {
        loadingSpinner.visibility = if (loading) View.VISIBLE else View.GONE
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                bringToFront()
                primaryPointerId = event.getPointerId(0)
                lastX = screenX(event, 0)
                lastY = screenY(event, 0)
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
                        val x = screenX(event, index)
                        val y = screenY(event, index)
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
                        lastX = screenX(event, index)
                        lastY = screenY(event, index)
                    }
                } else if (liftedId == primaryPointerId) {
                    // The finger we were tracking as primary left; promote the other one.
                    primaryPointerId = secondaryPointerId
                    secondaryPointerId = MotionEvent.INVALID_POINTER_ID
                    val index = findPointerIndex(event, primaryPointerId)
                    if (index != -1) {
                        lastX = screenX(event, index)
                        lastY = screenY(event, index)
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

    // Drags are measured in screen coordinates: this view moves under the finger while it is being
    // dragged, so view-relative coordinates would only report about half of the real movement.
    // (MotionEvent.getRawX(index) needs API 29, hence the offset from pointer 0.)
    private fun screenX(event: MotionEvent, index: Int) = event.getX(index) + (event.rawX - event.x)

    private fun screenY(event: MotionEvent, index: Int) = event.getY(index) + (event.rawY - event.y)

    private fun pointerDistance(event: MotionEvent): Float {
        val i0 = findPointerIndex(event, primaryPointerId)
        val i1 = findPointerIndex(event, secondaryPointerId)
        if (i0 == -1 || i1 == -1) return 0f
        val dx = event.getX(i0) - event.getX(i1)
        val dy = event.getY(i0) - event.getY(i1)
        return hypot(dx, dy)
    }

    companion object {
        /** Height of the title/button bar; the model is fitted into the space below it. */
        const val HEADER_DP = 48

        private const val BUTTON_DP = 48
        private const val CORNER_DP = 12
        private const val ROTATE_SENSITIVITY = 0.4f
    }
}
