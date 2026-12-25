package com.kbtr.aikeyboard.ime

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class PopupCell(
    val id: String,
    val label: String = "",
    val iconKind: KeyboardVectorIcons.IconKind? = null,
)

class KeyPopupCanvasRenderer(private val density: Float) {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x3A000000
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private val drawRect = RectF()
    private val shadowRect = RectF()
    private val cellRect = RectF()
    private val menuRect = RectF()

    private val iconCache = HashMap<Long, Drawable>()

    // Active tap preview state
    private var activeTapOwner: View? = null
    private var tapAnchorLeft: Float = 0f
    private var tapAnchorTop: Float = 0f
    private var tapAnchorWidth: Float = 0f
    private var tapAnchorHeight: Float = 0f
    private var tapLabel: String = ""

    // Active long-press menu state
    private var activeMenuOwner: View? = null
    private var menuRows: List<List<PopupCell>> = emptyList()
    private var menuColCount: Int = 0
    private var menuCellWidth: Float = 0f
    private var menuCellHeight: Float = 0f
    private var menuPadding: Float = dp(5f)
    private var selectedRow: Int = -1
    private var selectedCol: Int = -1
    private var menuAnchorBottom: Float = 0f
    private var menuInitialRow: Int = -1
    private var menuInitialCol: Int = -1
    private var menuStartFingerX: Float = Float.NaN
    private var menuStartFingerY: Float = Float.NaN
    private var menuFingerSlid: Boolean = false

    var selectionChangedOnLastMove: Boolean = false
        private set

    val hasActiveLongPressMenu: Boolean
        get() = activeMenuOwner != null && menuRows.isNotEmpty()

    fun showTapPreview(
        owner: View,
        anchorLeft: Float,
        anchorTop: Float,
        anchorWidth: Float,
        anchorHeight: Float,
        label: String,
    ) {
        activeTapOwner = owner
        tapAnchorLeft = anchorLeft
        tapAnchorTop = anchorTop
        tapAnchorWidth = anchorWidth
        tapAnchorHeight = anchorHeight
        tapLabel = label
    }

    fun updateTapPreviewLabel(owner: View, label: String) {
        if (activeTapOwner === owner) {
            tapLabel = label
        }
    }

    fun dismissTapPreview(owner: View) {
        if (activeTapOwner === owner) {
            activeTapOwner = null
            tapLabel = ""
        }
    }

    fun dismissAll() {
        activeTapOwner = null
        tapLabel = ""
        clearLongPressMenu()
    }

    fun showLongPressMenu(
        owner: View,
        anchorLeft: Float,
        anchorTop: Float,
        anchorWidth: Float,
        anchorHeight: Float,
        containerWidth: Float,
        rows: List<List<PopupCell>>,
        initialRow: Int,
        initialCol: Int,
    ) {
        val nonEmptyRows = rows.filter { it.isNotEmpty() }
        if (nonEmptyRows.isEmpty()) {
            clearLongPressMenu()
            return
        }
        activeTapOwner = null
        tapLabel = ""

        val cols = nonEmptyRows.maxOf { it.size }
        val pad = dp(5f)
        val margin = dp(6f)
        val desiredCellW = dp(42f)
        val maxUsableW = (containerWidth - margin * 2f - pad * 2f).coerceAtLeast(dp(24f) * cols)
        val cellW = min(desiredCellW, maxUsableW / cols.toFloat()).coerceAtLeast(dp(26f))
        val cellH = dp(44f)
        val menuW = cellW * cols + pad * 2f
        val menuH = cellH * nonEmptyRows.size + pad * 2f

        val safeRow = initialRow.coerceIn(0, nonEmptyRows.lastIndex)
        val safeCol = initialCol.coerceIn(0, nonEmptyRows[safeRow].lastIndex)
        val centerX = anchorLeft + anchorWidth * 0.5f
        val maxLeft = max(margin, containerWidth - margin - menuW)
        val initialCellCenterOffset = pad + (safeCol + 0.5f) * cellW
        val left = (centerX - initialCellCenterOffset).coerceIn(margin, maxLeft)
        val top = (anchorTop - dp(6f) - menuH).coerceAtLeast(dp(2f))

        activeMenuOwner = owner
        menuRows = nonEmptyRows
        menuColCount = cols
        menuCellWidth = cellW
        menuCellHeight = cellH
        menuPadding = pad
        menuAnchorBottom = anchorTop + anchorHeight
        menuInitialRow = safeRow
        menuInitialCol = safeCol
        menuStartFingerX = Float.NaN
        menuStartFingerY = Float.NaN
        menuFingerSlid = false
        menuRect.set(left, top, left + menuW, top + menuH)

        selectedRow = safeRow
        selectedCol = safeCol
        selectionChangedOnLastMove = false
    }

    fun updateLongPressFinger(inContainerX: Float, inContainerY: Float): PopupCell? {
        if (!hasActiveLongPressMenu) {
            selectionChangedOnLastMove = false
            return null
        }
        if (menuStartFingerX.isNaN()) {
            menuStartFingerX = inContainerX
            menuStartFingerY = inContainerY
        }
        if (!menuFingerSlid) {
            if (hypot(inContainerX - menuStartFingerX, inContainerY - menuStartFingerY) < dp(10f)) {
                selectedRow = menuInitialRow
                selectedCol = menuInitialCol
                selectionChangedOnLastMove = false
                return currentSelectedCell()
            }
            menuFingerSlid = true
        }
        val prevRow = selectedRow
        val prevCol = selectedCol
        val popupContentBottom = menuRect.bottom - menuPadding
        val bottomMargin = maxOf(dp(40f), (menuAnchorBottom - popupContentBottom) + dp(36f))
        val hit = KeyGestureLogic.resolvePopupCellIndex(
            fingerX = inContainerX,
            fingerY = inContainerY,
            popupRectLeft = menuRect.left + menuPadding,
            popupRectTop = menuRect.top + menuPadding,
            popupRectRight = menuRect.right - menuPadding,
            popupRectBottom = popupContentBottom,
            rowCount = menuRows.size,
            colCount = menuColCount,
            cancelMarginPx = dp(40f),
            bottomMarginPx = bottomMargin,
        )
        if (hit == null) {
            selectedRow = -1
            selectedCol = -1
            selectionChangedOnLastMove = (prevRow != -1 || prevCol != -1)
            return null
        }
        val row = hit.first.coerceIn(0, menuRows.lastIndex)
        val rowItems = menuRows[row]
        val col = hit.second.coerceIn(0, rowItems.lastIndex)
        selectedRow = row
        selectedCol = col
        selectionChangedOnLastMove = (row != prevRow || col != prevCol)
        return rowItems[col]
    }

    fun finishLongPressMenu(): PopupCell? {
        val result = currentSelectedCell()
        clearLongPressMenu()
        return result
    }

    fun draw(
        canvas: Canvas,
        cardBgColor: Int,
        borderColor: Int,
        accentColor: Int,
        textColor: Int,
        typeface: Typeface,
    ) {
        if (hasActiveLongPressMenu) {
            drawLongPressMenu(canvas, cardBgColor, borderColor, accentColor, textColor, typeface)
            return
        }
        if (activeTapOwner != null && tapLabel.isNotEmpty()) {
            drawTapPreview(canvas, cardBgColor, borderColor, textColor, typeface)
        }
    }

    private fun drawTapPreview(
        canvas: Canvas,
        cardBgColor: Int,
        borderColor: Int,
        textColor: Int,
        typeface: Typeface,
    ) {
        val bubbleW = max(tapAnchorWidth * 1.15f, dp(46f))
        val bubbleH = max(tapAnchorHeight * 1.15f, dp(52f))
        val margin = dp(4f)
        val containerW = canvas.width.toFloat()
        val rawLeft = tapAnchorLeft + (tapAnchorWidth - bubbleW) * 0.5f
        val left = if (containerW > bubbleW + margin * 2f) {
            rawLeft.coerceIn(margin, containerW - margin - bubbleW)
        } else {
            rawLeft.coerceAtLeast(margin)
        }
        val top = (tapAnchorTop - dp(8f) - bubbleH).coerceAtLeast(dp(2f))
        val radius = dp(12f)

        drawRect.set(left, top, left + bubbleW, top + bubbleH)
        shadowRect.set(drawRect.left, drawRect.top + dp(2f), drawRect.right, drawRect.bottom + dp(2.5f))
        canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint)

        bgPaint.color = cardBgColor
        canvas.drawRoundRect(drawRect, radius, radius, bgPaint)

        borderPaint.color = borderColor
        borderPaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(drawRect, radius, radius, borderPaint)

        textPaint.typeface = typeface
        textPaint.color = textColor
        textPaint.textSize = when {
            tapLabel.length >= 3 -> dp(16f)
            tapLabel.length == 2 -> dp(20f)
            else -> dp(24f)
        }
        val fm = textPaint.fontMetrics
        val baseline = drawRect.centerY() - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(tapLabel, drawRect.centerX(), baseline, textPaint)
    }

    private fun drawLongPressMenu(
        canvas: Canvas,
        cardBgColor: Int,
        borderColor: Int,
        accentColor: Int,
        textColor: Int,
        typeface: Typeface,
    ) {
        val cardRadius = dp(14f)
        shadowRect.set(menuRect.left, menuRect.top + dp(2.5f), menuRect.right, menuRect.bottom + dp(3.5f))
        canvas.drawRoundRect(shadowRect, cardRadius, cardRadius, shadowPaint)

        bgPaint.color = cardBgColor
        canvas.drawRoundRect(menuRect, cardRadius, cardRadius, bgPaint)

        borderPaint.color = borderColor
        borderPaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(menuRect, cardRadius, cardRadius, borderPaint)

        val selectedContentColor = contrastContentColor(accentColor)
        val pillRadius = dp(10f)
        val iconSize = dp(21f).toInt().coerceAtLeast(16)
        textPaint.typeface = typeface

        for (r in menuRows.indices) {
            val rowItems = menuRows[r]
            for (c in rowItems.indices) {
                val cellLeft = menuRect.left + menuPadding + c * menuCellWidth
                val cellTop = menuRect.top + menuPadding + r * menuCellHeight
                cellRect.set(cellLeft, cellTop, cellLeft + menuCellWidth, cellTop + menuCellHeight)

                val isSelected = (r == selectedRow && c == selectedCol)
                if (isSelected) {
                    accentPaint.color = accentColor
                    canvas.drawRoundRect(
                        cellRect.left + dp(2f),
                        cellRect.top + dp(2f),
                        cellRect.right - dp(2f),
                        cellRect.bottom - dp(2f),
                        pillRadius,
                        pillRadius,
                        accentPaint,
                    )
                }

                val cell = rowItems[c]
                val fgColor = if (isSelected) selectedContentColor else textColor
                val iconKind = cell.iconKind
                if (iconKind != null) {
                    val icon = getCachedIcon(iconKind, fgColor, iconSize)
                    val cx = cellRect.centerX().toInt()
                    val cy = cellRect.centerY().toInt()
                    val half = iconSize / 2
                    icon.setBounds(cx - half, cy - half, cx + half, cy + half)
                    icon.draw(canvas)
                } else if (cell.label.isNotEmpty()) {
                    textPaint.color = fgColor
                    textPaint.textSize = when {
                        cell.label.length >= 3 -> dp(14f)
                        cell.label.length == 2 -> dp(16f)
                        else -> dp(19f)
                    }
                    val fm = textPaint.fontMetrics
                    val baseline = cellRect.centerY() - (fm.ascent + fm.descent) * 0.5f
                    canvas.drawText(cell.label, cellRect.centerX(), baseline, textPaint)
                }
            }
        }
    }

    private fun currentSelectedCell(): PopupCell? {
        if (selectedRow !in menuRows.indices) return null
        val row = menuRows[selectedRow]
        return if (selectedCol in row.indices) row[selectedCol] else null
    }

    private fun clearLongPressMenu() {
        activeMenuOwner = null
        menuRows = emptyList()
        menuColCount = 0
        menuAnchorBottom = 0f
        menuInitialRow = -1
        menuInitialCol = -1
        menuStartFingerX = Float.NaN
        menuStartFingerY = Float.NaN
        menuFingerSlid = false
        selectedRow = -1
        selectedCol = -1
        selectionChangedOnLastMove = false
    }

    private fun getCachedIcon(
        kind: KeyboardVectorIcons.IconKind,
        tintColor: Int,
        sizePx: Int,
    ): Drawable {
        val key = (kind.ordinal.toLong() shl 32) or (tintColor.toLong() and 0xFFFFFFFFL)
        return iconCache.getOrPut(key) {
            KeyboardVectorIcons.create(kind, tintColor, sizePx)
        }
    }

    private fun contrastContentColor(bgColor: Int): Int {
        val r = Color.red(bgColor) / 255.0
        val g = Color.green(bgColor) / 255.0
        val b = Color.blue(bgColor) / 255.0
        val luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
        return if (luminance > 0.62) 0xFF0F172A.toInt() else 0xFFFFFFFF.toInt()
    }

    private fun dp(value: Float): Float = value * density
}
