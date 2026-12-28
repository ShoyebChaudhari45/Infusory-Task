package com.infusory.modelviewer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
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

    private var labels: List<ScreenLabel> = emptyList()

    private val connectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.label_connector)
        strokeWidth = 3f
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
        textSize = 28f
    }

    private val textBounds = android.graphics.Rect()
    private val padding = 12f
    private val labelOffsetY = -60f

    init {
        setWillNotDraw(false)
    }

    /** Called once per rendered frame from [MainActivity]; cheap enough to run unthrottled. */
    fun updateLabels(newLabels: List<ScreenLabel>) {
        labels = newLabels
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (label in labels) {
            val labelX = label.anchorX
            val labelY = label.anchorY + labelOffsetY

            canvas.drawLine(label.anchorX, label.anchorY, labelX, labelY, connectorPaint)
            canvas.drawCircle(label.anchorX, label.anchorY, 6f, dotPaint)

            textPaint.getTextBounds(label.text, 0, label.text.length, textBounds)
            val halfWidth = textBounds.width() / 2f + padding
            val rect = RectF(
                labelX - halfWidth,
                labelY - textBounds.height() - padding,
                labelX + halfWidth,
                labelY + padding
            )
            canvas.drawRoundRect(rect, 10f, 10f, backgroundPaint)
            canvas.drawText(label.text, labelX - textBounds.width() / 2f, labelY - padding / 2f, textPaint)
        }
    }
}
