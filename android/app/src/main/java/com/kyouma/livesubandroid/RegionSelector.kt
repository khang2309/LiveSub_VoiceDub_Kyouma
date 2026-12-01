package com.kyouma.livesubandroid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/** Transparent full-screen overlay used to drag-select the OCR capture rectangle. */
class RegionSelector(
    context: Context,
    private val onSelected: (RectF) -> Unit,
    private val onCancelled: () -> Unit
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF39B8FF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val shade = Paint().apply { color = 0x55000000 }
    private val selection = RectF()
    private var startX = 0f
    private var startY = 0f
    private var selecting = false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(0x22000000)
        if (selecting || !selection.isEmpty()) {
            canvas.drawRect(selection, shade)
            canvas.drawRect(selection, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                selection.set(startX, startY, startX, startY)
                selecting = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (selecting) {
                    selection.set(
                        minOf(startX, event.x), minOf(startY, event.y),
                        maxOf(startX, event.x), maxOf(startY, event.y)
                    )
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                selecting = false
                selection.set(
                    minOf(startX, event.x), minOf(startY, event.y),
                    maxOf(startX, event.x), maxOf(startY, event.y)
                )
                invalidate()
                if (selection.width() >= 40f && selection.height() >= 30f) {
                    onSelected(RectF(selection))
                } else {
                    onCancelled()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                selecting = false
                onCancelled()
                return true
            }
        }
        return true
    }
}
