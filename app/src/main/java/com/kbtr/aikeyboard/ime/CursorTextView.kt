package com.kbtr.aikeyboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.OverScroller
import android.widget.TextView
import kotlin.math.abs

/**
 * Focus-safe native TextView that renders a blinking caret at [cursorIndex], supports
 * vertical drag scrolling with 120Hz inertial fling, tapping anywhere in the text to
 * reposition the cursor, and long-pressing for quick Paste/Copy.
 *
 * Never requests input focus, so it can safely live inside an InputMethodService.
 */
class CursorTextView(context: Context) : TextView(context) {

    private val blinkHandler = Handler(Looper.getMainLooper())
    private var caretVisible = true
    private val caretPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3B82F6")
        strokeWidth = 2f * resources.displayMetrics.density
    }

    private val scrollbarThumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrollbarTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrollbarRect = RectF()

    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity

    private var downX = 0f
    private var downY = 0f
    private var lastTouchY = 0f
    private var isDragging = false
    private var longPressFired = false

    private val blinkRunnable = object : Runnable {
        override fun run() {
            if (showCursor && isAttachedToWindow) {
                caretVisible = !caretVisible
                invalidate()
                blinkHandler.postDelayed(this, BLINK_INTERVAL_MS)
            }
        }
    }

    private val longPressRunnable = Runnable {
        longPressFired = true
        onLongPressBox?.invoke()
    }

    private var ensureVisibleRunnable: Runnable? = null

    var scrollbarColor: Int = DEFAULT_SCROLLBAR_COLOR
        set(value) {
            if (field != value) {
                field = value
                applyScrollbarColor(value)
                invalidate()
            }
        }

    var cursorIndex: Int = 0
        set(value) {
            field = value.coerceAtLeast(0)
            resetBlink()
            ensureCursorVisible()
            if (layout == null || height <= 0) {
                scheduleEnsureCursorVisible()
            }
            invalidate()
        }

    var isShowingPlaceholder: Boolean = false

    var showCursor: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (value) resetBlink() else stopBlink()
                invalidate()
            }
        }

    var onCursorTapped: ((Int) -> Unit)? = null
    var onLongPressBox: (() -> Unit)? = null

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        isClickable = true
        ensureVisibleRunnable = Runnable { ensureCursorVisible() }
        applyScrollbarColor(scrollbarColor)
    }

    private fun scheduleEnsureCursorVisible() {
        val runnable = ensureVisibleRunnable ?: return
        removeCallbacks(runnable)
        post(runnable)
    }

    private fun applyScrollbarColor(color: Int) {
        scrollbarThumbPaint.color = color
        val trackAlpha = (Color.alpha(color) * 0.25f).toInt().coerceIn(0, 60)
        scrollbarTrackPaint.color = Color.argb(
            trackAlpha,
            Color.red(color),
            Color.green(color),
            Color.blue(color),
        )
    }

    fun maxScrollOffsetY(): Int {
        val ly = layout ?: return 0
        val viewportHeight = (height - totalPaddingTop - totalPaddingBottom).coerceAtLeast(0)
        return (ly.height - viewportHeight).coerceAtLeast(0)
    }

    fun ensureCursorVisible() {
        val ly = layout
        if (ly == null || height <= 0 || isShowingPlaceholder || text.isNullOrEmpty()) {
            if (scrollY != 0) {
                scroller.abortAnimation()
                scrollTo(0, 0)
            }
            return
        }
        val viewportHeight = (height - totalPaddingTop - totalPaddingBottom).coerceAtLeast(0)
        if (viewportHeight <= 0) return

        val maxScroll = (ly.height - viewportHeight).coerceAtLeast(0)
        val clampedIdx = cursorIndex.coerceIn(0, text.length)
        val line = ly.getLineForOffset(clampedIdx).coerceIn(0, (ly.lineCount - 1).coerceAtLeast(0))
        val lineTop = ly.getLineTop(line)
        val lineBottom = ly.getLineBottom(line)

        var targetScrollY = scrollY.coerceIn(0, maxScroll)
        if (lineTop < targetScrollY) {
            targetScrollY = lineTop
        } else if (lineBottom > targetScrollY + viewportHeight) {
            targetScrollY = lineBottom - viewportHeight
        }
        targetScrollY = targetScrollY.coerceIn(0, maxScroll)
        if (targetScrollY != scrollY) {
            scroller.abortAnimation()
            scrollTo(0, targetScrollY)
        }
    }

    private fun resetBlink() {
        blinkHandler.removeCallbacks(blinkRunnable)
        caretVisible = true
        if (showCursor && isAttachedToWindow) {
            blinkHandler.postDelayed(blinkRunnable, BLINK_INTERVAL_MS)
        }
    }

    private fun stopBlink() {
        blinkHandler.removeCallbacks(blinkRunnable)
        caretVisible = false
    }

    private fun recycleVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (showCursor) resetBlink()
    }

    override fun onDetachedFromWindow() {
        stopBlink()
        blinkHandler.removeCallbacks(longPressRunnable)
        ensureVisibleRunnable?.let { removeCallbacks(it) }
        scroller.abortAnimation()
        recycleVelocityTracker()
        super.onDetachedFromWindow()
    }

    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        scheduleEnsureCursorVisible()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        ensureCursorVisible()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        ensureCursorVisible()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            val maxScroll = maxScrollOffsetY()
            val nextY = scroller.currY.coerceIn(0, maxScroll)
            if (nextY != scrollY) {
                scrollTo(0, nextY)
            } else if (nextY == 0 || nextY == maxScroll) {
                scroller.abortAnimation()
            }
            postInvalidateOnAnimation()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (!scroller.isFinished) {
                    scroller.abortAnimation()
                }
                recycleVelocityTracker()
                velocityTracker = VelocityTracker.obtain()?.also { it.addMovement(event) }
                downX = event.x
                downY = event.y
                lastTouchY = event.y
                isDragging = false
                longPressFired = false
                blinkHandler.removeCallbacks(longPressRunnable)
                blinkHandler.postDelayed(longPressRunnable, LONG_PRESS_TIMEOUT_MS)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val dx = event.x - downX
                val dy = event.y - downY
                if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                    blinkHandler.removeCallbacks(longPressRunnable)
                }
                val maxScroll = maxScrollOffsetY()
                if (!isDragging && maxScroll > 0 && abs(dy) > touchSlop && abs(dy) >= abs(dx)) {
                    isDragging = true
                    lastTouchY = event.y
                }
                if (isDragging) {
                    val deltaY = (lastTouchY - event.y).toInt()
                    lastTouchY = event.y
                    if (deltaY != 0) {
                        val nextY = (scrollY + deltaY).coerceIn(0, maxScroll)
                        if (nextY != scrollY) {
                            scrollTo(0, nextY)
                        }
                    }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                blinkHandler.removeCallbacks(longPressRunnable)
                if (isDragging) {
                    velocityTracker?.addMovement(event)
                    velocityTracker?.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                    val vy = velocityTracker?.yVelocity ?: 0f
                    val maxScroll = maxScrollOffsetY()
                    if (abs(vy) >= minFlingVelocity && maxScroll > 0) {
                        scroller.fling(0, scrollY, 0, (-vy).toInt(), 0, 0, 0, maxScroll)
                        postInvalidateOnAnimation()
                    }
                } else if (!longPressFired) {
                    val offset = if (isShowingPlaceholder || text.isNullOrEmpty()) {
                        0
                    } else {
                        computeOffset(event.x, event.y)
                    }
                    cursorIndex = offset
                    onCursorTapped?.invoke(offset)
                }
                recycleVelocityTracker()
                isDragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                blinkHandler.removeCallbacks(longPressRunnable)
                recycleVelocityTracker()
                isDragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun computeOffset(x: Float, y: Float): Int {
        val ly = layout ?: return text.length
        val adjX = (x - totalPaddingLeft + scrollX).coerceAtLeast(0f)
        val adjY = (y - totalPaddingTop + scrollY).coerceAtLeast(0f)
        val line = ly.getLineForVertical(adjY.toInt()).coerceIn(0, (ly.lineCount - 1).coerceAtLeast(0))
        return ly.getOffsetForHorizontal(line, adjX).coerceIn(0, text.length)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val density = resources.displayMetrics.density
        val ly = layout

        // Note: View.draw() already translates Canvas by (-scrollX, -scrollY) before onDraw().
        if (showCursor && caretVisible) {
            val pad = 1f * density
            if (isShowingPlaceholder || text.isNullOrEmpty() || ly == null) {
                val cx = totalPaddingLeft.toFloat() + pad
                val fh = textSize * 1.25f
                val topY = scrollY + (height - fh) / 2f
                val botY = topY + fh
                canvas.drawLine(cx, topY + pad, cx, botY - pad, caretPaint)
            } else {
                val vpLeft = (scrollX + totalPaddingLeft).toFloat()
                val vpTop = (scrollY + totalPaddingTop).toFloat()
                val vpRight = (scrollX + width - totalPaddingRight).toFloat().coerceAtLeast(vpLeft)
                val vpBottom = (scrollY + height - totalPaddingBottom).toFloat().coerceAtLeast(vpTop)
                val halfStroke = caretPaint.strokeWidth / 2f

                val clamped = cursorIndex.coerceIn(0, text.length)
                val line = ly.getLineForOffset(clamped).coerceIn(0, (ly.lineCount - 1).coerceAtLeast(0))
                val cx = (totalPaddingLeft + ly.getPrimaryHorizontal(clamped)).coerceIn(vpLeft, vpRight)
                val topY = (totalPaddingTop + ly.getLineTop(line)).toFloat()
                val botY = (totalPaddingTop + ly.getLineBottom(line)).toFloat()

                canvas.save()
                canvas.clipRect(vpLeft - halfStroke, vpTop, vpRight + halfStroke, vpBottom)
                canvas.drawLine(cx, topY + pad, cx, botY - pad, caretPaint)
                canvas.restore()
            }
        }

        val maxScroll = maxScrollOffsetY()
        if (maxScroll > 0 && ly != null) {
            val barWidth = 3f * density
            val barRadius = barWidth / 2f
            val padRight = totalPaddingRight.toFloat()
            val barRight = if (padRight >= barWidth + 2f * density) {
                scrollX + width - (padRight - barWidth) / 2f
            } else {
                scrollX + width - 2f * density
            }
            val barLeft = barRight - barWidth
            val trackTop = (scrollY + totalPaddingTop).toFloat()
            val trackBottom = (scrollY + height - totalPaddingBottom).toFloat()
            val trackHeight = (trackBottom - trackTop).coerceAtLeast(0f)

            if (trackHeight > barWidth) {
                scrollbarRect.set(barLeft, trackTop, barRight, trackBottom)
                canvas.drawRoundRect(scrollbarRect, barRadius, barRadius, scrollbarTrackPaint)

                val contentHeight = ly.height.toFloat().coerceAtLeast(trackHeight)
                val minThumbHeight = (18f * density).coerceAtMost(trackHeight)
                val thumbHeight = (trackHeight * (trackHeight / contentHeight)).coerceIn(minThumbHeight, trackHeight)
                val scrollFraction = (scrollY.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f)
                val thumbTop = trackTop + (trackHeight - thumbHeight) * scrollFraction
                scrollbarRect.set(barLeft, thumbTop, barRight, thumbTop + thumbHeight)
                canvas.drawRoundRect(scrollbarRect, barRadius, barRadius, scrollbarThumbPaint)
            }
        }
    }

    companion object {
        private const val BLINK_INTERVAL_MS = 530L
        private const val LONG_PRESS_TIMEOUT_MS = 450L
        private val DEFAULT_SCROLLBAR_COLOR = Color.argb(120, 59, 130, 246)
    }
}
