package com.infusory.modelviewer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat

data class ScreenLabel(val text: String, val anchorX: Float, val anchorY: Float)

/**
 * Transparent canvas drawn above every [ModelContainerView], so a label can sit outside its
 * model's container (e.g. a part near the container's edge) without being clipped. Recomputing
 * [ScreenLabel] positions every frame is cheap (it is just the projection math in
 * [ScreenWorldMapper] over however many labelled nodes are currently visible), so this view is
 * driven straight from the SceneView's onFrame callback rather than a separate timer.
 */
class LabelOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private var labels: List<ScreenLabel> = emptyList()
    private var keepClear: List<RectF> = emptyList()

    private val connectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.label_connector)
        strokeWidth = 1.5f * density
        style = Paint.Style.STROKE
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.label_connector)
        style = Paint.Style.FILL
    }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.label_background)
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.label_text)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
    }

    private val placed = mutableListOf<RectF>()
    private val paddingX = 6f * density
    private val paddingY = 3f * density
    private val gap = 2f * density
    private val connectorLength = 16f * density

    init {
        setWillNotDraw(false)
    }

    /** Called once per rendered frame from [MainActivity]; cheap enough to run unthrottled. */
    fun updateLabels(newLabels: List<ScreenLabel>, headers: List<RectF>) {
        labels = newLabels
        keepClear = headers
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val metrics = textPaint.fontMetrics
        val boxHeight = metrics.descent - metrics.ascent + 2 * paddingY
        placed.clear()

        // Each label takes the free position nearest to its anchor, clear of other labels and of
        // the box headers, so it never hides a button.
        val sorted = labels.sortedByDescending { it.anchorY }
        val boxes = sorted.map { label ->
            val boxWidth = textPaint.measureText(label.text) + 2 * paddingX
            val box = RectF(0f, 0f, boxWidth, boxHeight)
            // If every candidate is taken, fall back to the usual spot above the anchor.
            if (candidates(label, boxWidth, boxHeight).none { (left, top) -> box.moveTo(left, top); isFree(box) }) {
                val (left, top) = candidates(label, boxWidth, boxHeight).first()
                box.moveTo(left, top)
            }
            placed.add(box)
            box
        }

        // All connectors first, then the boxes, so lines never cross the text.
        sorted.forEachIndexed { i, label ->
            val x = label.anchorX.coerceIn(boxes[i].left, boxes[i].right)
            val y = label.anchorY.coerceIn(boxes[i].top, boxes[i].bottom)
            canvas.drawLine(label.anchorX, label.anchorY, x, y, connectorPaint)
            canvas.drawCircle(label.anchorX, label.anchorY, 3f * density, dotPaint)
        }
        sorted.forEachIndexed { i, label ->
            canvas.drawRoundRect(boxes[i], 6f * density, 6f * density, backgroundPaint)
            canvas.drawText(label.text, boxes[i].left + paddingX, boxes[i].top + paddingY - metrics.ascent, textPaint)
        }
    }

    /** Top-left positions to try, best first: above the anchor, beside it, then further up and down. */
    private fun candidates(label: ScreenLabel, boxWidth: Float, boxHeight: Float) = sequence {
        val centered = label.anchorX - boxWidth / 2f
        val above = label.anchorY - connectorLength - boxHeight
        yield(centered to above)
        for (i in 1..3) {
            val beside = label.anchorY - boxHeight / 2f
            yield(label.anchorX + i * connectorLength to beside)
            yield(label.anchorX - i * connectorLength - boxWidth to beside)
        }
        for (i in 1..MAX_VERTICAL_STEPS) {
            val offset = i * (boxHeight + gap) / 2f
            yield(centered to above - offset)
            yield(centered to above + offset)
        }
    }

    private fun RectF.moveTo(left: Float, top: Float) {
        offsetTo(left.coerceIn(0f, (this@LabelOverlayView.width - width()).coerceAtLeast(0f)), top)
    }

    private fun isFree(box: RectF) =
        placed.none { RectF.intersects(it, box) } && keepClear.none { RectF.intersects(it, box) }

    private companion object {
        const val MAX_VERTICAL_STEPS = 12
    }
}
