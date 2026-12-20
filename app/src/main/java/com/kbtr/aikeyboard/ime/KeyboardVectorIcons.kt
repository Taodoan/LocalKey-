package com.kbtr.aikeyboard.ime

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

object KeyboardVectorIcons {
    enum class IconKind {
        APPS_GRID,
        TRANSLATE,
        CHAT_AI,
        CLIPBOARD,
        GLOBE,
        SETTINGS,
        ONE_HANDED,
        TEXT_EDIT,
        RESIZE,
        EMOJI,
        THEME,
        NUMBER_ROW,
        AI_MODE,
        OFFLINE_AUTO,
        CHECK,
        CLOSE,
    }

    fun iconForTool(tool: ToolbarToolId): IconKind = when (tool) {
        ToolbarToolId.TRANSLATE -> IconKind.TRANSLATE
        ToolbarToolId.CHAT_AI -> IconKind.CHAT_AI
        ToolbarToolId.CLIPBOARD -> IconKind.CLIPBOARD
        ToolbarToolId.LANGUAGE_SWITCH -> IconKind.GLOBE
        ToolbarToolId.ONE_HANDED -> IconKind.ONE_HANDED
        ToolbarToolId.TEXT_EDIT -> IconKind.TEXT_EDIT
        ToolbarToolId.RESIZE -> IconKind.RESIZE
        ToolbarToolId.EMOJI -> IconKind.EMOJI
        ToolbarToolId.THEME -> IconKind.THEME
        ToolbarToolId.NUMBER_ROW -> IconKind.NUMBER_ROW
        ToolbarToolId.AI_MODE -> IconKind.AI_MODE
        ToolbarToolId.OFFLINE_AUTO -> IconKind.OFFLINE_AUTO
        ToolbarToolId.SETTINGS -> IconKind.SETTINGS
    }

    fun create(kind: IconKind, tintColor: Int, sizePx: Int): Drawable {
        return VectorIconDrawable(kind, tintColor, sizePx.coerceAtLeast(1))
    }

    private class VectorIconDrawable(
        private val kind: IconKind,
        private val tintColor: Int,
        private val sizePx: Int,
    ) : Drawable() {
        private var currentAlpha: Int = 255
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 1.9f
            color = tintColor
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = tintColor
        }
        private val path = Path()
        private val rect = RectF()

        override fun getIntrinsicWidth(): Int = sizePx
        override fun getIntrinsicHeight(): Int = sizePx

        override fun setAlpha(alpha: Int) {
            currentAlpha = alpha.coerceIn(0, 255)
            val combined = ((Color.alpha(tintColor) * currentAlpha) / 255) shl 24 or
                (tintColor and 0x00FFFFFF)
            strokePaint.color = combined
            fillPaint.color = combined
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            strokePaint.colorFilter = colorFilter
            fillPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = if (b.width() > 0) b.width().toFloat() else sizePx.toFloat()
            val h = if (b.height() > 0) b.height().toFloat() else sizePx.toFloat()
            val side = min(w, h)
            val scale = side / 24f
            val tx = b.left + (w - side) * 0.5f
            val ty = b.top + (h - side) * 0.5f

            val save = canvas.save()
            canvas.translate(tx, ty)
            canvas.scale(scale, scale)
            strokePaint.strokeWidth = 1.9f

            when (kind) {
                IconKind.APPS_GRID -> drawAppsGrid(canvas)
                IconKind.TRANSLATE -> drawTranslate(canvas)
                IconKind.CHAT_AI -> drawChatAi(canvas)
                IconKind.CLIPBOARD -> drawClipboard(canvas)
                IconKind.GLOBE -> drawGlobe(canvas)
                IconKind.SETTINGS -> drawSettings(canvas)
                IconKind.ONE_HANDED -> drawOneHanded(canvas)
                IconKind.TEXT_EDIT -> drawTextEdit(canvas)
                IconKind.RESIZE -> drawResize(canvas)
                IconKind.EMOJI -> drawEmoji(canvas)
                IconKind.THEME -> drawTheme(canvas)
                IconKind.NUMBER_ROW -> drawNumberRow(canvas)
                IconKind.AI_MODE -> drawAiMode(canvas)
                IconKind.OFFLINE_AUTO -> drawOfflineAuto(canvas)
                IconKind.CHECK -> drawCheck(canvas)
                IconKind.CLOSE -> drawClose(canvas)
            }

            canvas.restoreToCount(save)
        }

        private fun drawAppsGrid(canvas: Canvas) {
            val r = 1.8f
            rect.set(4.5f, 4.5f, 10.5f, 10.5f)
            canvas.drawRoundRect(rect, r, r, fillPaint)
            rect.set(13.5f, 4.5f, 19.5f, 10.5f)
            canvas.drawRoundRect(rect, r, r, fillPaint)
            rect.set(4.5f, 13.5f, 10.5f, 19.5f)
            canvas.drawRoundRect(rect, r, r, fillPaint)
            rect.set(13.5f, 13.5f, 19.5f, 19.5f)
            canvas.drawRoundRect(rect, r, r, fillPaint)
        }

        private fun drawTranslate(canvas: Canvas) {
            // Left language glyph (stylized 文 / character)
            strokePaint.strokeWidth = 1.8f
            canvas.drawLine(4.5f, 7.2f, 12.2f, 7.2f, strokePaint)
            canvas.drawLine(8.3f, 4.8f, 8.3f, 7.2f, strokePaint)
            path.reset()
            path.moveTo(10.8f, 7.2f)
            path.quadTo(9.4f, 11.4f, 5.2f, 14.3f)
            canvas.drawPath(path, strokePaint)
            path.reset()
            path.moveTo(6.3f, 9.2f)
            path.quadTo(8.3f, 12.0f, 11.3f, 13.9f)
            canvas.drawPath(path, strokePaint)

            // Right glyph (crisp A)
            path.reset()
            path.moveTo(12.2f, 19.2f)
            path.lineTo(15.8f, 10.2f)
            path.lineTo(19.4f, 19.2f)
            canvas.drawPath(path, strokePaint)
            canvas.drawLine(13.5f, 16.2f, 18.1f, 16.2f, strokePaint)
        }

        private fun drawChatAi(canvas: Canvas) {
            strokePaint.strokeWidth = 1.85f
            path.reset()
            path.moveTo(6f, 5.2f)
            path.lineTo(18f, 5.2f)
            path.quadTo(20f, 5.2f, 20f, 7.2f)
            path.lineTo(20f, 14.2f)
            path.quadTo(20f, 16.2f, 18f, 16.2f)
            path.lineTo(10.2f, 16.2f)
            path.lineTo(6.2f, 19.6f)
            path.lineTo(6.2f, 16.2f)
            path.lineTo(6f, 16.2f)
            path.quadTo(4f, 16.2f, 4f, 14.2f)
            path.lineTo(4f, 7.2f)
            path.quadTo(4f, 5.2f, 6f, 5.2f)
            path.close()
            canvas.drawPath(path, strokePaint)

            // 4-point AI sparkle inside bubble
            drawSparkle(canvas, cx = 12f, cy = 10.7f, outerR = 3.2f, innerR = 1.05f)
        }

        private fun drawClipboard(canvas: Canvas) {
            strokePaint.strokeWidth = 1.85f
            rect.set(5.5f, 5.8f, 18.5f, 19.8f)
            canvas.drawRoundRect(rect, 2.2f, 2.2f, strokePaint)
            rect.set(9.0f, 3.8f, 15.0f, 7.0f)
            canvas.drawRoundRect(rect, 1.4f, 1.4f, fillPaint)
            canvas.drawLine(8.8f, 11.4f, 15.2f, 11.4f, strokePaint)
            canvas.drawLine(8.8f, 15.2f, 13.4f, 15.2f, strokePaint)
        }

        private fun drawGlobe(canvas: Canvas) {
            strokePaint.strokeWidth = 1.8f
            canvas.drawCircle(12f, 12f, 8.2f, strokePaint)
            rect.set(8.2f, 3.8f, 15.8f, 20.2f)
            canvas.drawOval(rect, strokePaint)
            canvas.drawLine(4.1f, 9.6f, 19.9f, 9.6f, strokePaint)
            canvas.drawLine(4.1f, 14.4f, 19.9f, 14.4f, strokePaint)
        }

        private fun drawSettings(canvas: Canvas) {
            // Smooth 8-tooth gear outline with center hole
            strokePaint.strokeWidth = 1.8f
            path.reset()
            val cx = 12f
            val cy = 12f
            val outerR = 8.4f
            val innerR = 6.2f
            val teeth = 8
            val step = (2.0 * PI) / teeth
            for (i in 0 until teeth) {
                val base = i * step
                val a0 = base - 0.16
                val a1 = base + 0.16
                val a2 = base + step * 0.5 - 0.16
                val a3 = base + step * 0.5 + 0.16
                val x0 = cx + (outerR * cos(a0)).toFloat()
                val y0 = cy + (outerR * sin(a0)).toFloat()
                val x1 = cx + (outerR * cos(a1)).toFloat()
                val y1 = cy + (outerR * sin(a1)).toFloat()
                val x2 = cx + (innerR * cos(a2)).toFloat()
                val y2 = cy + (innerR * sin(a2)).toFloat()
                val x3 = cx + (innerR * cos(a3)).toFloat()
                val y3 = cy + (innerR * sin(a3)).toFloat()
                if (i == 0) path.moveTo(x0, y0) else path.lineTo(x0, y0)
                path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                path.lineTo(x3, y3)
            }
            path.close()
            canvas.drawPath(path, strokePaint)
            canvas.drawCircle(cx, cy, 2.7f, strokePaint)
        }

        private fun drawOneHanded(canvas: Canvas) {
            strokePaint.strokeWidth = 1.8f
            rect.set(5.2f, 3.6f, 18.8f, 20.4f)
            canvas.drawRoundRect(rect, 2.3f, 2.3f, strokePaint)
            // Compact shifted keyboard area
            rect.set(10.0f, 11.4f, 17.0f, 17.8f)
            canvas.drawRoundRect(rect, 1.3f, 1.3f, fillPaint)
            // Left arrow indicating shrink
            path.reset()
            path.moveTo(8.5f, 12.6f)
            path.lineTo(6.9f, 14.6f)
            path.lineTo(8.5f, 16.6f)
            canvas.drawPath(path, strokePaint)
        }

        private fun drawTextEdit(canvas: Canvas) {
            strokePaint.strokeWidth = 1.85f
            // I-beam cursor
            canvas.drawLine(12f, 5.2f, 12f, 18.8f, strokePaint)
            canvas.drawLine(9.5f, 5.2f, 14.5f, 5.2f, strokePaint)
            canvas.drawLine(9.5f, 18.8f, 14.5f, 18.8f, strokePaint)
            // Left triangle arrow
            path.reset()
            path.moveTo(7.8f, 9.4f)
            path.lineTo(4.4f, 12.0f)
            path.lineTo(7.8f, 14.6f)
            path.close()
            canvas.drawPath(path, fillPaint)
            // Right triangle arrow
            path.reset()
            path.moveTo(16.2f, 9.4f)
            path.lineTo(19.6f, 12.0f)
            path.lineTo(16.2f, 14.6f)
            path.close()
            canvas.drawPath(path, fillPaint)
        }

        private fun drawResize(canvas: Canvas) {
            strokePaint.strokeWidth = 1.85f
            rect.set(4.4f, 10.0f, 19.6f, 19.4f)
            canvas.drawRoundRect(rect, 2.0f, 2.0f, strokePaint)
            // Vertical up-arrow above keyboard frame
            canvas.drawLine(12f, 3.8f, 12f, 10.0f, strokePaint)
            path.reset()
            path.moveTo(9.0f, 6.6f)
            path.lineTo(12f, 3.6f)
            path.lineTo(15.0f, 6.6f)
            canvas.drawPath(path, strokePaint)
            // Inner key dots
            canvas.drawCircle(8.3f, 13.5f, 0.95f, fillPaint)
            canvas.drawCircle(12.0f, 13.5f, 0.95f, fillPaint)
            canvas.drawCircle(15.7f, 13.5f, 0.95f, fillPaint)
            canvas.drawLine(8.6f, 16.6f, 15.4f, 16.6f, strokePaint)
        }

        private fun drawEmoji(canvas: Canvas) {
            strokePaint.strokeWidth = 1.85f
            canvas.drawCircle(12f, 12f, 8.2f, strokePaint)
            canvas.drawCircle(9.1f, 9.9f, 1.15f, fillPaint)
            canvas.drawCircle(14.9f, 9.9f, 1.15f, fillPaint)
            rect.set(7.6f, 8.8f, 16.4f, 16.8f)
            canvas.drawArc(rect, 25f, 130f, false, strokePaint)
        }

        private fun drawTheme(canvas: Canvas) {
            strokePaint.strokeWidth = 1.8f
            path.reset()
            path.moveTo(12f, 4.2f)
            path.cubicTo(16.9f, 4.2f, 20.0f, 7.4f, 20.0f, 11.4f)
            path.cubicTo(20.0f, 14.0f, 18.2f, 15.4f, 16.0f, 15.4f)
            path.lineTo(14.4f, 15.4f)
            path.cubicTo(13.2f, 15.4f, 12.6f, 16.2f, 12.9f, 17.3f)
            path.cubicTo(13.2f, 18.6f, 12.4f, 19.8f, 10.9f, 19.8f)
            path.cubicTo(6.9f, 19.8f, 4.0f, 16.3f, 4.0f, 12.0f)
            path.cubicTo(4.0f, 7.5f, 7.5f, 4.2f, 12f, 4.2f)
            path.close()
            canvas.drawPath(path, strokePaint)

            canvas.drawCircle(8.4f, 10.2f, 1.25f, fillPaint)
            canvas.drawCircle(11.6f, 7.9f, 1.25f, fillPaint)
            canvas.drawCircle(15.2f, 9.2f, 1.25f, fillPaint)
            canvas.drawCircle(8.2f, 14.1f, 1.25f, fillPaint)
        }

        private fun drawNumberRow(canvas: Canvas) {
            strokePaint.strokeWidth = 1.75f
            rect.set(3.6f, 7.2f, 20.4f, 16.8f)
            canvas.drawRoundRect(rect, 2.2f, 2.2f, strokePaint)
            // "1"
            path.reset()
            path.moveTo(6.8f, 10.6f)
            path.lineTo(7.9f, 9.6f)
            path.lineTo(7.9f, 14.4f)
            canvas.drawPath(path, strokePaint)
            // "2"
            path.reset()
            path.moveTo(10.5f, 10.5f)
            path.quadTo(11.9f, 9.0f, 13.2f, 10.4f)
            path.quadTo(13.5f, 11.4f, 10.6f, 14.4f)
            path.lineTo(13.4f, 14.4f)
            canvas.drawPath(path, strokePaint)
            // "3"
            path.reset()
            path.moveTo(15.6f, 9.9f)
            path.lineTo(17.9f, 9.9f)
            path.lineTo(16.6f, 11.9f)
            path.quadTo(18.4f, 12.1f, 17.9f, 13.8f)
            path.quadTo(17.2f, 14.9f, 15.6f, 14.1f)
            canvas.drawPath(path, strokePaint)
        }

        private fun drawAiMode(canvas: Canvas) {
            drawSparkle(canvas, cx = 10.8f, cy = 12.4f, outerR = 6.8f, innerR = 2.0f)
            drawSparkle(canvas, cx = 17.8f, cy = 6.6f, outerR = 3.0f, innerR = 0.95f)
        }

        private fun drawOfflineAuto(canvas: Canvas) {
            // Lightning bolt inside open sync arc
            strokePaint.strokeWidth = 1.8f
            rect.set(4.0f, 4.0f, 20.0f, 20.0f)
            canvas.drawArc(rect, 35f, 290f, false, strokePaint)

            path.reset()
            path.moveTo(13.1f, 6.9f)
            path.lineTo(8.8f, 12.9f)
            path.lineTo(11.9f, 12.9f)
            path.lineTo(10.9f, 17.3f)
            path.lineTo(15.3f, 11.1f)
            path.lineTo(12.2f, 11.1f)
            path.close()
            canvas.drawPath(path, fillPaint)
        }

        private fun drawCheck(canvas: Canvas) {
            strokePaint.strokeWidth = 2.3f
            path.reset()
            path.moveTo(5.2f, 12.4f)
            path.lineTo(9.8f, 17.0f)
            path.lineTo(18.8f, 7.6f)
            canvas.drawPath(path, strokePaint)
        }

        private fun drawClose(canvas: Canvas) {
            strokePaint.strokeWidth = 2.2f
            canvas.drawLine(6.2f, 6.2f, 17.8f, 17.8f, strokePaint)
            canvas.drawLine(17.8f, 6.2f, 6.2f, 17.8f, strokePaint)
        }

        private fun drawSparkle(
            canvas: Canvas,
            cx: Float,
            cy: Float,
            outerR: Float,
            innerR: Float,
        ) {
            path.reset()
            path.moveTo(cx, cy - outerR)
            path.quadTo(cx + innerR * 0.25f, cy - innerR * 0.25f, cx + outerR, cy)
            path.quadTo(cx + innerR * 0.25f, cy + innerR * 0.25f, cx, cy + outerR)
            path.quadTo(cx - innerR * 0.25f, cy + innerR * 0.25f, cx - outerR, cy)
            path.quadTo(cx - innerR * 0.25f, cy - innerR * 0.25f, cx, cy - outerR)
            path.close()
            canvas.drawPath(path, fillPaint)
        }
    }
}
