package com.kyouma.livesubandroid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/**
 * Full-screen OCR region editor.
 *
 * First drag creates a rectangle. The user can then resize it with eight handles
 * (four corners and four edge midpoints), move it by dragging inside, and confirm.
 */
class RegionSelector(
    context: Context,
    private val onSelected: (RectF) -> Unit,
    private val onCancelled: () -> Unit
) : View(context) {
    // Canvas drawing coordinates are physical pixels; scale controls from dp/sp so
    // the selector remains usable on high-density phones such as the Redmi K70.
    private val density = resources.displayMetrics.density
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF39B8FF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x5539B8FF
        style = Paint.Style.FILL
    }
    private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.FILL
    }
    private val handleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF087DBB.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 20f * density
        textAlign = Paint.Align.CENTER
        setShadowLayer(6f, 0f, 2f, android.graphics.Color.BLACK)
    }
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xEE17394B.toInt()
        style = Paint.Style.FILL
    }
    private val buttonTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 16f * density
        textAlign = Paint.Align.CENTER
    }

    private val selection = RectF()
    private val original = RectF()
    private val confirmButton = RectF()
    private val cancelButton = RectF()
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var selecting = false
    private var editing = false
    private var activeHandle = -1
    private var movingSelection = false
    private var selectionHint: String? = null

    private val handleRadius = 7f * density
    private val touchRadius = 20f * density
    private val minSelectionWidth = 48f * density
    private val minSelectionHeight = 40f * density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(0x99000000.toInt())
        hintPaint.textSize = 20f * density
        canvas.drawText(
            if (editing) "KÉO 8 ĐIỂM ĐỂ CÂN CHỈNH VÙNG QUÉT" else "KÉO ĐỂ KHOANH VÙNG VĂN BẢN",
            width / 2f, 60f * density, hintPaint
        )
        hintPaint.textSize = 14f * density
        canvas.drawText(
            if (editing) "Kéo bên trong khung để di chuyển • Chọn Xác nhận khi hoàn tất"
            else "Thả tay để tạo khung, sau đó chỉnh bằng 8 điểm",
            width / 2f, 92f * density, hintPaint
        )

        selectionHint?.let { hint ->
            hintPaint.textSize = 14f * density
            canvas.drawText(hint, width / 2f, 122f * density, hintPaint)
        }

        if (!selection.isEmpty()) {
            canvas.drawRect(selection, shade)
            canvas.drawRect(selection, outline)
            if (editing) {
                handlePoints().forEach { point ->
                    canvas.drawCircle(point.first, point.second, handleRadius + 5f, handleFill)
                    canvas.drawCircle(point.first, point.second, handleRadius + 5f, handleStroke)
                    canvas.drawCircle(point.first, point.second, 7f, handleStroke)
                }
                drawActionButton(canvas, confirmButton, "XÁC NHẬN")
                drawActionButton(canvas, cancelButton, "HỦY")
            }
        }
    }

    private fun drawActionButton(canvas: Canvas, rect: RectF, label: String) {
        canvas.drawRoundRect(rect, 16f, 16f, buttonPaint)
        val baseline = rect.centerY() - (buttonTextPaint.ascent() + buttonTextPaint.descent()) / 2f
        canvas.drawText(label, rect.centerX(), baseline, buttonTextPaint)
    }

    private fun updateButtonBounds() {
        val buttonWidth = (width * 0.38f).coerceAtMost(180f * density)
        val buttonHeight = 56f * density
        val gap = 12f * density
        val total = buttonWidth * 2f + gap
        val left = (width - total) / 2f
        val top = (height - buttonHeight - 24f * density).coerceAtLeast(180f * density)
        confirmButton.set(left, top, left + buttonWidth, top + buttonHeight)
        cancelButton.set(left + buttonWidth + gap, top, left + total, top + buttonHeight)
    }

    private fun handlePoints(): List<Pair<Float, Float>> = listOf(
        selection.left to selection.top,
        selection.centerX() to selection.top,
        selection.right to selection.top,
        selection.right to selection.centerY(),
        selection.right to selection.bottom,
        selection.centerX() to selection.bottom,
        selection.left to selection.bottom,
        selection.left to selection.centerY()
    )

    private fun findHandle(x: Float, y: Float): Int {
        var best = -1
        var bestDistance = touchRadius
        handlePoints().forEachIndexed { index, point ->
            val distance = hypot(x - point.first, y - point.second)
            if (distance <= bestDistance) {
                bestDistance = distance
                best = index
            }
        }
        return best
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = event.x
                val y = event.y
                if (editing) {
                    updateButtonBounds()
                    if (confirmButton.contains(x, y)) {
                        onSelected(RectF(selection))
                        return true
                    }
                    if (cancelButton.contains(x, y)) {
                        onCancelled()
                        return true
                    }
                    activeHandle = findHandle(x, y)
                    original.set(selection)
                    lastX = x
                    lastY = y
                    movingSelection = activeHandle == -1 && selection.contains(x, y)
                    if (activeHandle == -1 && !movingSelection) {
                        beginNewSelection(x, y)
                    }
                } else {
                    beginNewSelection(x, y)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (selecting) {
                    selection.set(
                        minOf(startX, event.x), minOf(startY, event.y),
                        maxOf(startX, event.x), maxOf(startY, event.y)
                    )
                } else if (editing && activeHandle >= 0) {
                    resizeFromHandle(event.x - lastX, event.y - lastY)
                    lastX = event.x
                    lastY = event.y
                } else if (editing && movingSelection) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    val clampedDx = dx.coerceIn(-selection.left, width - selection.right)
                    val clampedDy = dy.coerceIn(-selection.top, height - selection.bottom)
                    selection.offset(clampedDx, clampedDy)
                    lastX = event.x
                    lastY = event.y
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (selecting) {
                    selecting = false
                    selection.set(
                        minOf(startX, event.x), minOf(startY, event.y),
                        maxOf(startX, event.x), maxOf(startY, event.y)
                    )
                    if (selection.width() >= minSelectionWidth &&
                        selection.height() >= minSelectionHeight
                    ) {
                        editing = true
                        selectionHint = null
                        updateButtonBounds()
                    } else {
                        selection.setEmpty()
                        editing = false
                        selectionHint = "Vùng quá nhỏ. Hãy kéo lại vùng lớn hơn."
                    }
                }
                activeHandle = -1
                movingSelection = false
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                selecting = false
                activeHandle = -1
                movingSelection = false
                if (!editing) selection.setEmpty()
                selectionHint = "Thao tác bị gián đoạn. Hãy kéo lại vùng cần quét."
                invalidate()
                return true
            }
        }
        return true
    }

    private fun beginNewSelection(x: Float, y: Float) {
        startX = x.coerceIn(0f, width.toFloat())
        startY = y.coerceIn(0f, height.toFloat())
        selection.set(startX, startY, startX, startY)
        selectionHint = null
        selecting = true
        editing = false
        activeHandle = -1
        movingSelection = false
    }

    private fun resizeFromHandle(dx: Float, dy: Float) {
        val minLeft = 0f
        val minTop = 0f
        val maxRight = width.toFloat()
        val maxBottom = height.toFloat()
        when (activeHandle) {
            0 -> {
                selection.left = (selection.left + dx).coerceIn(minLeft, selection.right - minSelectionWidth)
                selection.top = (selection.top + dy).coerceIn(minTop, selection.bottom - minSelectionHeight)
            }
            1 -> selection.top = (selection.top + dy).coerceIn(minTop, selection.bottom - minSelectionHeight)
            2 -> {
                selection.right = (selection.right + dx).coerceIn(selection.left + minSelectionWidth, maxRight)
                selection.top = (selection.top + dy).coerceIn(minTop, selection.bottom - minSelectionHeight)
            }
            3 -> selection.right = (selection.right + dx).coerceIn(selection.left + minSelectionWidth, maxRight)
            4 -> {
                selection.right = (selection.right + dx).coerceIn(selection.left + minSelectionWidth, maxRight)
                selection.bottom = (selection.bottom + dy).coerceIn(selection.top + minSelectionHeight, maxBottom)
            }
            5 -> selection.bottom = (selection.bottom + dy).coerceIn(selection.top + minSelectionHeight, maxBottom)
            6 -> {
                selection.left = (selection.left + dx).coerceIn(minLeft, selection.right - minSelectionWidth)
                selection.bottom = (selection.bottom + dy).coerceIn(selection.top + minSelectionHeight, maxBottom)
            }
            7 -> selection.left = (selection.left + dx).coerceIn(minLeft, selection.right - minSelectionWidth)
        }
    }
}
