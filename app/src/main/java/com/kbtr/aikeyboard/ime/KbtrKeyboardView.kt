package com.kbtr.aikeyboard.ime

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import androidx.core.graphics.ColorUtils
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.kbtr.aikeyboard.ai.LanguageCatalog
import com.kbtr.aikeyboard.ai.LanguageOption
import com.kbtr.aikeyboard.ai.ModelLoadState
import com.kbtr.aikeyboard.ai.SmartReplyOption
import com.kbtr.aikeyboard.ai.TranslatedChatItem
import com.kbtr.aikeyboard.ai.TranslationTone
import com.kbtr.aikeyboard.clipboard.ClipboardEntry
import com.kbtr.aikeyboard.clipboard.ClipboardEntryType
import com.kbtr.aikeyboard.clipboard.ClipboardHistoryManager
import com.kbtr.aikeyboard.context.ChatRole
import com.kbtr.aikeyboard.data.EmojiSizingConfig
import com.kbtr.aikeyboard.data.EngineMode
import com.kbtr.aikeyboard.data.KbtrSettings
import com.kbtr.aikeyboard.data.KbtrSettingsBounds
import com.kbtr.aikeyboard.data.KeyFontStyle
import com.kbtr.aikeyboard.data.KeyboardThemePresets
import com.kbtr.aikeyboard.data.KeyboardThemeResolver
import com.kbtr.aikeyboard.data.OneHandedMode
import com.kbtr.aikeyboard.data.ThemeWallpaperHelper
import com.kbtr.aikeyboard.data.TypingLayoutMode
import com.kbtr.aikeyboard.pinyin.PinyinCandidate
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

enum class AiPanelMode {
    NONE,
    TRANSLATE_LIVE,
    CHAT_ASSISTANT,
    LANGUAGE_PICKER,
    CLIPBOARD,
    QUICK_MENU,
    TEXT_EDIT,
    RESIZE,
    THEME_QUICK,
}

enum class ChatSubTab {
    READ,
    REPLIES,
}

enum class LiveSyncVisualState {
    IDLE,
    TYPING_WAIT,
    SYNCING,
    SYNCED,
    DIRTY_MANUAL,
    ERROR,
}

enum class KeyboardLayer {
    ALPHA,
    SYMBOLS_1,
    SYMBOLS_2,
    EMOJI,
}

enum class ShiftState {
    OFF,
    ONCE,
    LOCK,
}

enum class InternalInputTarget {
    NONE,
    DRAFT_TRANSLATE,
    REPLY_INTENT,
}

interface KeyboardActionListener {
    fun onCharKey(ch: Char)
    fun onTextInsert(text: String)
    fun onBackspace()
    fun onSpace()
    fun onEnter()
    fun onSwitchIme()
    fun onToggleTelex()
    fun onShiftStateChanged(state: ShiftState)
    fun onOpenSettings()
    fun onOpenAppInfoForRestrictedSettings()
    fun onOpenAccessibilitySettings()
    fun onAiPanelChanged(mode: AiPanelMode)
    fun onChatSubTabChanged(tab: ChatSubTab)
    fun onInternalBoxFocused(target: InternalInputTarget)
    fun onRescanChat()
    fun onSilentScreenshotScan()
    fun onTriggerLiveTranslateNow()
    fun onGenerateSmartReplies()
    fun onApplySmartReply(reply: SmartReplyOption)
    fun onSelectTargetLanguage(code: String, customName: String?)
    fun onSelectTone(tone: TranslationTone)
    fun onClearInternalInput(target: InternalInputTarget)
    fun onCycleEngineMode()
    fun onInternalCursorChanged(target: InternalInputTarget, position: Int)
    fun onMoveCursorBy(delta: Int)
    fun onCopyDraft()
    fun onPasteToDraft()
    fun onClipboardPanelOpened()
    fun onPasteClipboardEntry(entry: ClipboardEntry)
    fun onDeleteClipboardEntry(id: String)
    fun onClearClipboard()
    fun onToggleClipboardEnabled()
    fun onRequestMediaPermission()
    fun onEmojiUsed(emoji: String)
    fun onDeleteWord()
    fun onCycleTypingLayout()
    fun onSelectPinyinCandidate(candidate: PinyinCandidate)
    fun onSetOneHandedMode(mode: OneHandedMode)
    fun onSetEngineMode(mode: EngineMode)
    fun onToggleNumberRow()
    fun onToggleOfflineAutoTranslate()
    fun onTextEditAction(action: TextEditAction)
    fun onSetPinnedToolbarTools(tools: List<ToolbarToolId>)
    fun onResetPinnedToolbarTools()
    fun onSetKeyboardHeightPercent(percent: Int)
    fun onSetKeyboardBottomLiftDp(dp: Int)
    fun onApplyThemePresetId(presetId: String)
}

/**
 * Pure native Android View keyboard UI (v1.1):
 * - Minimalist 4-control Gboard-style top bar (zero horizontal clipping)
 * - Gboard-style Live AI Translate strip (type -> auto-syncs to host chat, delete -> deletes host chat)
 * - Unified Chat Assistant panel (Read Chat + Smart Replies sub-tabs + Restricted Settings guide)
 * - Taller ergonomic key grid with configurable height % and bottom chin lift
 */
class KbtrKeyboardView(
    context: Context,
    private val listener: KeyboardActionListener,
) : LinearLayout(context) {

    // Dynamic theme palette (updated from KbtrSettings)
    private var cBg = Color.parseColor("#0F172A")
    private var cBarBg = Color.parseColor("#111C31")
    private var cPanelBg = Color.parseColor("#E6162238")
    private var cKeyBg = Color.parseColor("#EB1E293B")
    private var cKeyPressed = Color.parseColor("#334155")
    private var cKeyAlt = Color.parseColor("#EB172033")
    private var cKeyBorder = Color.parseColor("#47FFFFFF")
    private var cAccent = Color.parseColor("#2563EB")
    private var cAccentSoft = Color.parseColor("#1E3A8A")
    private var cAccentText = Color.parseColor("#93C5FD")
    private var cTextPrimary = Color.parseColor("#F8FAFC")
    private var cTextSecondary = Color.parseColor("#94A3B8")
    private val cGreen = Color.parseColor("#10B981")
    private val cAmber = Color.parseColor("#F59E0B")
    private val cRed = Color.parseColor("#EF4444")
    private val cPartnerBubble = Color.parseColor("#1E293B")
    private val cMeBubble = Color.parseColor("#1D4ED8")

    private var wallpaperBitmap: Bitmap? = null
    private var loadedWallpaperKey: String = ""
    private val themeBgDrawable = ThemeBackgroundDrawable()

    private val handler = Handler(Looper.getMainLooper())
    private val thumbExecutor = Executors.newSingleThreadExecutor()
    private var repeatRunnable: Runnable? = null
    private var globeLongPressRunnable: Runnable? = null

    private val audioManager: AudioManager? by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    private val vibrator: Vibrator? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private var currentSettings = KbtrSettings()
    private var effectiveTheme: KeyboardThemeResolver.EffectiveThemeColors =
        KeyboardThemeResolver.resolve(currentSettings, isSystemDark = false)
    private var currentLayer = KeyboardLayer.ALPHA
    private var currentShift = ShiftState.OFF
    private var currentPanel = AiPanelMode.NONE
    private var currentChatSubTab = ChatSubTab.READ
    private var currentImeActionLabel = "↵"
    private var activeInternalTarget = InternalInputTarget.NONE
    private var isPasswordFieldFocused = false
    private var systemBottomInsetPx = 0
    private var systemLeftInsetPx = 0
    private var systemRightInsetPx = 0
    private var activeLongPressRunnable: Runnable? = null

    // Zero-IPC in-window canvas renderer for tap preview & long-press slide-to-select menus
    private val popupRenderer = KeyPopupCanvasRenderer(resources.displayMetrics.density)

    // Multi-touch rollover: flushes an earlier held char key when the next key goes down
    private var pendingCharKeyOwner: View? = null
    private var pendingCharKeyFlush: (() -> Unit)? = null

    // Quick Tools customize / hold-and-drag overlay state
    private var isToolbarCustomizeMode = false
    private var quickMenuCurrentPage = 0
    private var lastKeyGridHeightPx = 0
    private var toolDragActive = false
    private var toolDragTool: ToolbarToolId? = null
    private var toolDragFromSlot = -1
    private var toolDragX = 0f
    private var toolDragY = 0f
    private var toolDragHoverSlot = -1
    private var toolDragIcon: Drawable? = null
    private var toolDragHoldRunnable: Runnable? = null
    private val touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val dragPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dragDashEffect = DashPathEffect(floatArrayOf(dpF(5f), dpF(4f)), 0f)
    private val dragTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    // Text-edit panel selection state & repeat runnable
    private var selectionModeActive = false
    private var textEditSelectBtn: TextView? = null
    private var textEditRepeatRunnable: Runnable? = null

    // Resize panel live controls (updated in-place so SeekBar drags stay smooth)
    private var resizeHeightLabel: TextView? = null
    private var resizeHeightSeekBar: SeekBar? = null
    private var resizeLiftLabel: TextView? = null
    private var resizeLiftSeekBar: SeekBar? = null
    private var isUpdatingResizeControls = false

    // Pinyin composing & candidate state
    private var currentPinyinDisplay: String = ""
    private var currentPinyinCandidates: List<PinyinCandidate> = emptyList()

    private var draftText = ""
    private var draftCursor = 0
    private var replyIntentText = ""
    private var replyIntentCursor = 0
    private var liveSyncState = LiveSyncVisualState.IDLE
    private var liveSyncMessage = ""
    private var showToneRow = false
    private var languagePickerReturnMode = AiPanelMode.TRANSLATE_LIVE
    private var selectedEmojiCategoryId = EmojiCatalog.RECENT_ID

    // Clipboard state
    private var clipboardEntries: List<ClipboardEntry> = emptyList()
    private var clipboardEnabledState: Boolean = true
    private var clipboardHasMediaPerm: Boolean = false

    // Minimal Gboard-style vector-icon top toolbar views
    private data class ToolbarSlotView(
        val container: FrameLayout,
        val iconView: ImageView,
        val badgeView: TextView,
        var boundTool: ToolbarToolId? = null,
    )

    private data class LongPressMenuSpec(
        val rows: List<List<PopupCell>>,
        val initialRow: Int,
        val initialCol: Int,
        val onSelected: (PopupCell) -> Unit,
    )

    private lateinit var toolbarBar: LinearLayout
    private lateinit var toolbarMenuBtn: FrameLayout
    private lateinit var toolbarMenuIconView: ImageView
    private lateinit var toolbarSlotsRow: LinearLayout
    private val toolbarSlotViews = mutableListOf<ToolbarSlotView>()

    // Offline RAM status & Quick Menu subviews
    private var offlineLoadState = ModelLoadState.UNLOADED
    private var offlineStatusText = ""
    private var quickMenuRamBadgeView: TextView? = null
    private var quickMenuTitleView: TextView? = null
    private var quickMenuCustomizeToggleView: TextView? = null

    // Drawer + Pinyin candidate strip + one-handed wrapper + key grid
    private lateinit var aiPanelContainer: LinearLayout
    private lateinit var pinyinCandidateBar: LinearLayout
    private lateinit var pinyinComposingView: TextView
    private lateinit var pinyinCandidatesScroll: HorizontalScrollView
    private lateinit var pinyinCandidatesRow: LinearLayout
    private lateinit var pinyinHintView: TextView
    private lateinit var oneHandedWrapper: LinearLayout
    private lateinit var keyGridContainer: LinearLayout

    // Live Translate strip subviews
    private lateinit var liveLangPillView: TextView
    private lateinit var liveTonePillView: TextView
    private lateinit var liveToneRowContainer: HorizontalScrollView
    private lateinit var liveToneChipsRow: LinearLayout
    private lateinit var liveCopyBtn: TextView
    private lateinit var draftBoxContainer: LinearLayout
    private lateinit var draftBoxView: CursorTextView
    private lateinit var liveProgressBar: ProgressBar
    private lateinit var liveStatusView: TextView

    // Unified Chat Assistant subviews
    private lateinit var chatTabReadBtn: TextView
    private lateinit var chatTabRepliesBtn: TextView
    private lateinit var chatContentContainer: LinearLayout
    private lateinit var chatLoadingBar: ProgressBar
    private lateinit var chatStatusView: TextView
    private lateinit var readChatList: LinearLayout
    private lateinit var detectedLangBadge: TextView
    private lateinit var replyIntentBoxView: CursorTextView
    private lateinit var repliesListView: LinearLayout

    // Clipboard panel subviews
    private lateinit var clipboardBodyContainer: LinearLayout
    private lateinit var clipboardHeaderCountView: TextView
    private lateinit var clipboardTogglePill: TextView
    private lateinit var clipboardClearBtn: TextView

    // Dynamic key labels (for in-place Shift without rebuilding key views mid-typing!)
    private val alphaKeyViews = mutableListOf<Pair<TextView, Char>>()
    private var shiftKeyView: TextView? = null
    private var shiftKeyBg: GradientDrawable? = null
    private var lastSpaceView: TextView? = null
    private var lastEnterView: TextView? = null
    private var lastEnterBg: GradientDrawable? = null
    private var lastEnterRestingColor: Int = cAccent

    init {
        orientation = VERTICAL
        applyThemeColors(currentSettings)
        background = themeBgDrawable
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        applyContainerPadding()

        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            if (bars.bottom != systemBottomInsetPx ||
                bars.left != systemLeftInsetPx ||
                bars.right != systemRightInsetPx
            ) {
                systemBottomInsetPx = bars.bottom
                systemLeftInsetPx = bars.left
                systemRightInsetPx = bars.right
                applyContainerPadding()
            }
            insets
        }

        buildMinimalToolbar()
        buildAiPanelContainer()
        buildPinyinCandidateBar()
        buildKeyGridContainer()
        rebuildKeys()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean = false

    private fun isLandscape(): Boolean {
        return resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    }

    private fun isSystemDarkMode(): Boolean {
        return (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun onOrientationChanged() {
        applyThemeColors(currentSettings)
        applyChromeThemeColors()
        applyContainerPadding()
        applyToolbarMetrics()
        applyPinyinBarMetrics()
        if (currentPanel != AiPanelMode.NONE) {
            renderAiPanel(currentPanel)
        }
        rebuildKeys()
    }

    private fun applyContainerPadding() {
        val land = isLandscape()
        val topPad = if (land) dp(3) else dp(5)
        val baseSide = dp(3)
        val leftPad = maxOf(baseSide, systemLeftInsetPx)
        val rightPad = maxOf(baseSide, systemRightInsetPx)
        val bottomPad = if (land) {
            maxOf(dp(4), systemBottomInsetPx)
        } else {
            maxOf(systemBottomInsetPx, dp(currentSettings.keyboardBottomLiftDp.coerceAtLeast(4)))
        }
        setPadding(leftPad, topPad, rightPad, bottomPad)
    }

    private inner class ThemeBackgroundDrawable : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val srcRect = Rect()
        private val dstRect = Rect()

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val bmp = wallpaperBitmap
            if (bmp != null && !bmp.isRecycled) {
                val vw = b.width().toFloat()
                val vh = b.height().toFloat()
                val bw = bmp.width.toFloat()
                val bh = bmp.height.toFloat()
                val scale = maxOf(vw / bw, vh / bh)
                val sw = vw / scale
                val sh = vh / scale
                val left = ((bw - sw) / 2f).toInt().coerceAtLeast(0)
                val top = ((bh - sh) / 2f).toInt().coerceAtLeast(0)
                srcRect.set(left, top, (left + sw).toInt().coerceAtMost(bmp.width), (top + sh).toInt().coerceAtMost(bmp.height))
                dstRect.set(b)
                paint.shader = null
                paint.alpha = 255
                canvas.drawBitmap(bmp, srcRect, dstRect, paint)
                val overlayAlpha = ((effectiveTheme.bgOverlayPercent.coerceIn(0, 80) * 255) / 100)
                if (overlayAlpha > 0) {
                    paint.color = Color.argb(overlayAlpha, 0, 0, 0)
                    canvas.drawRect(b, paint)
                }
            } else {
                paint.shader = LinearGradient(
                    0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                    effectiveTheme.bgStartColor,
                    effectiveTheme.bgEndColor,
                    Shader.TileMode.CLAMP,
                )
                paint.alpha = 255
                canvas.drawRect(b, paint)
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }

    private fun applyThemeColors(settings: KbtrSettings) {
        val effective = KeyboardThemeResolver.resolve(settings, isSystemDarkMode())
        effectiveTheme = effective

        val opacity = effective.keyOpacityPercent.coerceIn(0, 100)
        val keyAlpha = (opacity * 255) / 100
        val altAlpha = ((opacity * 0.85f).toInt().coerceIn(0, 100) * 255) / 100
        val pressedAlpha = ((opacity + 28).coerceIn(25, 100) * 255) / 100

        val baseKey = effective.keyColor
        val isDarkKey = ColorUtils.calculateLuminance(baseKey) < 0.4
        val isLightBg = ColorUtils.calculateLuminance(effective.bgStartColor) > 0.55 &&
            !ThemeWallpaperHelper.hasWallpaper(effective.wallpaperPath)

        cBg = effective.bgEndColor
        cAccent = effective.accentColor
        cAccentSoft = ColorUtils.setAlphaComponent(cAccent, 96)
        cAccentText = ColorUtils.blendARGB(cAccent, Color.WHITE, if (isLightBg) 0.1f else 0.5f)
        cTextPrimary = effective.keyTextColor
        cTextSecondary = ColorUtils.setAlphaComponent(cTextPrimary, 178)

        cKeyBg = ColorUtils.setAlphaComponent(baseKey, keyAlpha)
        val altBase = ColorUtils.blendARGB(baseKey, if (isDarkKey) Color.BLACK else Color.WHITE, 0.18f)
        cKeyAlt = ColorUtils.setAlphaComponent(altBase, altAlpha)
        val pressedBase = ColorUtils.blendARGB(baseKey, if (isDarkKey) Color.WHITE else Color.BLACK, 0.25f)
        cKeyPressed = ColorUtils.setAlphaComponent(pressedBase, pressedAlpha)
        cKeyBorder = ColorUtils.setAlphaComponent(cTextPrimary, 72)

        val barAlpha = (opacity.coerceAtLeast(35) * 255) / 100
        cBarBg = ColorUtils.setAlphaComponent(effective.bgStartColor, barAlpha)
        // Keep drawer panel readable over bright/busy wallpapers
        cPanelBg = ColorUtils.setAlphaComponent(
            if (isLightBg) 0xFFF1F5F9.toInt() else 0xFF162238.toInt(),
            232,
        )

        val key = "${effective.wallpaperPath}#${effective.wallpaperVersion}"
        if (key != loadedWallpaperKey) {
            loadedWallpaperKey = key
            loadWallpaperAsync(effective.wallpaperPath, key)
        }
        themeBgDrawable.invalidateSelf()
        invalidate()
    }

    private fun applyChromeThemeColors() {
        if (::toolbarBar.isInitialized) {
            toolbarBar.background = roundedDrawable(color = cBarBg, radiusDp = 12f)
        }
        if (::aiPanelContainer.isInitialized) {
            aiPanelContainer.background = roundedDrawable(color = cPanelBg, radiusDp = 14f, strokeColor = Color.parseColor("#24344D"))
        }
        if (::pinyinCandidateBar.isInitialized) {
            pinyinCandidateBar.background = roundedDrawable(color = cBarBg, radiusDp = 12f)
            renderPinyinCandidateBar()
        }
        val sbColor = ColorUtils.setAlphaComponent(cAccentText, 165)
        if (::draftBoxView.isInitialized) {
            draftBoxView.scrollbarColor = sbColor
        }
        if (::replyIntentBoxView.isInitialized) {
            replyIntentBoxView.scrollbarColor = sbColor
        }
        updateToolbarState()
    }

    private fun loadWallpaperAsync(path: String, expectedKey: String) {
        if (!ThemeWallpaperHelper.hasWallpaper(path)) {
            val old = wallpaperBitmap
            wallpaperBitmap = null
            themeBgDrawable.invalidateSelf()
            if (old != null && !old.isRecycled) {
                handler.postDelayed({ runCatching { old.recycle() } }, 150L)
            }
            return
        }
        thumbExecutor.execute {
            val bmp = runCatching {
                BitmapFactory.decodeFile(path)
            }.getOrNull()
            handler.post {
                if (loadedWallpaperKey == expectedKey) {
                    val old = wallpaperBitmap
                    wallpaperBitmap = bmp
                    themeBgDrawable.invalidateSelf()
                    invalidate()
                    if (old != null && old !== bmp && !old.isRecycled) {
                        handler.postDelayed({ runCatching { old.recycle() } }, 150L)
                    }
                } else if (bmp != null && !bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    fun applySettings(settings: KbtrSettings) {
        val prev = currentSettings
        val nextEffective = KeyboardThemeResolver.resolve(settings, isSystemDarkMode())
        val themeChanged = effectiveTheme != nextEffective || prev.themePresetId != settings.themePresetId

        val geometryChanged = themeChanged ||
            prev.showNumberRow != settings.showNumberRow ||
            prev.numberRowForPassword != settings.numberRowForPassword ||
            prev.telexEnabled != settings.telexEnabled ||
            prev.typingLayoutMode != settings.typingLayoutMode ||
            prev.keyboardHeightPercent != settings.keyboardHeightPercent ||
            prev.showCommaKey != settings.showCommaKey ||
            prev.showPeriodKey != settings.showPeriodKey ||
            prev.keyFontStyle != settings.keyFontStyle ||
            prev.keyFontSizePercent != settings.keyFontSizePercent ||
            prev.emojiSizeLevel != settings.emojiSizeLevel ||
            prev.oneHandedMode != settings.oneHandedMode ||
            prev.swipeDownForSymbols != settings.swipeDownForSymbols ||
            prev.longPressForSymbols != settings.longPressForSymbols
        val liftChanged = prev.keyboardBottomLiftDp != settings.keyboardBottomLiftDp
        currentSettings = settings
        if (themeChanged) {
            applyThemeColors(settings)
            applyChromeThemeColors()
        }
        if (liftChanged) {
            applyContainerPadding()
        }
        updateToolbarState()
        updateLiveTranslateHeader()
        updatePinyinCandidateBarVisibility()
        if (geometryChanged) {
            rebuildKeys()
            if (currentPanel == AiPanelMode.RESIZE && !themeChanged) {
                syncResizeControlsInPlace()
            } else if ((themeChanged && currentPanel != AiPanelMode.NONE) ||
                currentPanel == AiPanelMode.QUICK_MENU ||
                currentPanel == AiPanelMode.THEME_QUICK
            ) {
                renderAiPanel(currentPanel)
            }
        } else {
            updateSpaceAndTelexLabels()
            if (currentPanel == AiPanelMode.RESIZE && liftChanged) {
                syncResizeControlsInPlace()
            } else if (currentPanel == AiPanelMode.QUICK_MENU) {
                renderAiPanel(AiPanelMode.QUICK_MENU)
            }
        }
        if (currentPanel == AiPanelMode.TRANSLATE_LIVE && ::liveToneChipsRow.isInitialized) {
            renderToneChips(liveToneChipsRow)
        }
    }

    fun setPasswordFieldFocused(focused: Boolean) {
        if (isPasswordFieldFocused == focused) return
        val wasShowingNum = shouldShowSeparateNumberRow()
        isPasswordFieldFocused = focused
        val nowShowingNum = shouldShowSeparateNumberRow()
        updatePinyinCandidateBarVisibility()
        if (wasShowingNum != nowShowingNum && currentLayer == KeyboardLayer.ALPHA) {
            rebuildKeys()
        }
    }

    fun updatePinyinState(composingDisplay: String, candidates: List<PinyinCandidate>) {
        currentPinyinDisplay = composingDisplay
        currentPinyinCandidates = candidates
        if (::pinyinCandidateBar.isInitialized) {
            renderPinyinCandidateBar()
        }
    }

    fun setActiveInternalTarget(target: InternalInputTarget) {
        activeInternalTarget = target
        if (::draftBoxView.isInitialized) {
            draftBoxView.showCursor = (target == InternalInputTarget.DRAFT_TRANSLATE)
        }
        if (::draftBoxContainer.isInitialized) {
            val focused = target == InternalInputTarget.DRAFT_TRANSLATE
            val isLightPanel = ColorUtils.calculateLuminance(cPanelBg) > 0.55
            val boxBg = if (isLightPanel) Color.WHITE else Color.parseColor("#0F172A")
            draftBoxContainer.background = roundedDrawable(
                color = boxBg,
                radiusDp = 12f,
                strokeColor = if (focused) cAccent else Color.parseColor("#334155"),
                strokeWidthDp = if (focused) 2 else 1,
            )
        }
        if (::replyIntentBoxView.isInitialized) {
            val focused = target == InternalInputTarget.REPLY_INTENT
            replyIntentBoxView.showCursor = focused
            replyIntentBoxView.background = roundedDrawable(
                color = cBg,
                radiusDp = 10f,
                strokeColor = if (focused) cAccent else Color.parseColor("#334155"),
                strokeWidthDp = if (focused) 2 else 1,
            )
        }
        updateEnterKeyVisual()
    }

    fun resetToDefaultKeyboard() {
        cancelDigitLongPress()
        cancelToolDrag()
        stopTextEditRepeat()
        dismissAllPopups()
        isToolbarCustomizeMode = false
        selectionModeActive = false
        currentPanel = AiPanelMode.NONE
        if (::aiPanelContainer.isInitialized) {
            aiPanelContainer.visibility = View.GONE
        }
        if (::oneHandedWrapper.isInitialized) {
            oneHandedWrapper.visibility = View.VISIBLE
        }
        activeInternalTarget = InternalInputTarget.NONE
        if (::draftBoxView.isInitialized) {
            draftBoxView.showCursor = false
        }
        if (::replyIntentBoxView.isInitialized) {
            replyIntentBoxView.showCursor = false
        }
        if (currentLayer != KeyboardLayer.ALPHA) {
            currentLayer = KeyboardLayer.ALPHA
            rebuildKeys()
        } else {
            updatePinyinCandidateBarVisibility()
        }
        updateToolbarState()
        updateEnterKeyVisual()
    }

    fun setSelectionModeActive(active: Boolean) {
        selectionModeActive = active
        updateTextEditSelectionButtonVisual()
    }

    fun setImeAction(imeOptions: Int) {
        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        currentImeActionLabel = when (action) {
            EditorInfo.IME_ACTION_SEND -> "Gửi"
            EditorInfo.IME_ACTION_SEARCH -> "Tìm"
            EditorInfo.IME_ACTION_DONE -> "Xong"
            EditorInfo.IME_ACTION_GO -> "Đi"
            EditorInfo.IME_ACTION_NEXT -> "Tiếp"
            else -> "↵"
        }
        updateEnterKeyVisual()
    }

    fun setShiftState(state: ShiftState) {
        if (currentShift != state) {
            currentShift = state
            updateShiftVisualsInPlace()
        }
    }

    private fun updateShiftVisualsInPlace() {
        val upper = currentShift != ShiftState.OFF
        for ((tv, baseLower) in alphaKeyViews) {
            tv.text = (if (upper) baseLower.uppercaseChar() else baseLower).toString()
        }
        shiftKeyView?.text = when (currentShift) {
            ShiftState.OFF -> "⇧"
            ShiftState.ONCE -> "⬆"
            ShiftState.LOCK -> "⇪"
        }
        shiftKeyBg?.setColor(if (currentShift == ShiftState.OFF) cKeyAlt else cAccent)
        shiftKeyView?.invalidate()
    }

    fun setPanelMode(mode: AiPanelMode) {
        dismissAllPopups()
        cancelToolDrag()
        stopTextEditRepeat()
        if (::oneHandedWrapper.isInitialized && oneHandedWrapper.visibility == View.VISIBLE && oneHandedWrapper.height > 0) {
            lastKeyGridHeightPx = oneHandedWrapper.height
        }
        if (mode != AiPanelMode.QUICK_MENU) {
            isToolbarCustomizeMode = false
        }
        if (mode == AiPanelMode.LANGUAGE_PICKER && currentPanel != AiPanelMode.LANGUAGE_PICKER) {
            languagePickerReturnMode = if (currentPanel == AiPanelMode.CHAT_ASSISTANT) {
                AiPanelMode.CHAT_ASSISTANT
            } else {
                AiPanelMode.TRANSLATE_LIVE
            }
        }
        currentPanel = mode
        if (::oneHandedWrapper.isInitialized) {
            oneHandedWrapper.visibility = if (mode == AiPanelMode.QUICK_MENU) View.GONE else View.VISIBLE
        }
        updatePinyinCandidateBarVisibility()
        updateToolbarState()
        if (mode == AiPanelMode.NONE) {
            aiPanelContainer.visibility = View.GONE
            activeInternalTarget = InternalInputTarget.NONE
            listener.onInternalBoxFocused(InternalInputTarget.NONE)
            updateEnterKeyVisual()
            return
        }
        aiPanelContainer.visibility = View.VISIBLE
        renderAiPanel(mode)
        updateEnterKeyVisual()
    }

    fun setChatSubTab(tab: ChatSubTab) {
        currentChatSubTab = tab
        if (currentPanel == AiPanelMode.CHAT_ASSISTANT) {
            updateChatTabButtons()
            renderChatSubTabContent()
        }
    }

    fun setInternalText(target: InternalInputTarget, text: String, cursorPos: Int = text.length) {
        val clamped = cursorPos.coerceIn(0, text.length)
        when (target) {
            InternalInputTarget.DRAFT_TRANSLATE -> {
                draftText = text
                draftCursor = clamped
                if (::draftBoxView.isInitialized) {
                    val hint = if (isAutoSyncHint()) {
                        "Nhập để tự dịch lên ô chat..."
                    } else {
                        "Nhập rồi bấm Enter để dịch Offline..."
                    }
                    updateInternalBoxDisplay(
                        draftBoxView,
                        text,
                        clamped,
                        hint,
                        activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE,
                    )
                }
                if (::liveCopyBtn.isInitialized) {
                    liveCopyBtn.alpha = if (text.isNotEmpty()) 1f else 0.45f
                }
            }
            InternalInputTarget.REPLY_INTENT -> {
                replyIntentText = text
                replyIntentCursor = clamped
                if (::replyIntentBoxView.isInitialized) {
                    updateInternalBoxDisplay(
                        replyIntentBoxView,
                        text,
                        clamped,
                        "Ý muốn trả lời (tùy chọn): vd \"hẹn mai 3h\"",
                        activeInternalTarget == InternalInputTarget.REPLY_INTENT,
                    )
                }
            }
            InternalInputTarget.NONE -> Unit
        }
    }

    fun updateClipboardEntries(
        entries: List<ClipboardEntry>,
        enabled: Boolean,
        hasMediaPermission: Boolean,
    ) {
        clipboardEntries = entries
        clipboardEnabledState = enabled
        clipboardHasMediaPerm = hasMediaPermission
        updateToolbarState()
        if (currentPanel == AiPanelMode.CLIPBOARD && ::clipboardBodyContainer.isInitialized) {
            renderClipboardBody()
        }
    }

    fun updateOfflineStatus(loadState: ModelLoadState, statusText: String) {
        offlineLoadState = loadState
        offlineStatusText = statusText
        if (currentPanel == AiPanelMode.QUICK_MENU) {
            updateQuickMenuRamBadge()
        }
    }

    fun setLiveSyncStatus(state: LiveSyncVisualState, message: String = "") {
        liveSyncState = state
        liveSyncMessage = message
        updateLiveSyncVisuals()
        updateEnterKeyVisual()
    }

    fun setChatLoading(loading: Boolean, statusText: String = "") {
        if (::chatLoadingBar.isInitialized) {
            chatLoadingBar.visibility = if (loading) View.VISIBLE else View.GONE
        }
        if (::chatStatusView.isInitialized) {
            if (statusText.isNotBlank()) {
                chatStatusView.visibility = View.VISIBLE
                chatStatusView.text = statusText
            } else if (!loading) {
                chatStatusView.visibility = View.GONE
            }
        }
    }

    fun showReadChatResults(
        detectedLanguage: String,
        items: List<TranslatedChatItem>,
        metaLabel: String,
        accessibilityEnabled: Boolean,
        emptyHint: String? = null,
    ) {
        if (currentPanel != AiPanelMode.CHAT_ASSISTANT || currentChatSubTab != ChatSubTab.READ) {
            currentChatSubTab = ChatSubTab.READ
            setPanelMode(AiPanelMode.CHAT_ASSISTANT)
        }
        if (!::readChatList.isInitialized) return
        detectedLangBadge.text = "Ngôn ngữ: $detectedLanguage" + if (metaLabel.isNotBlank()) " • $metaLabel" else ""
        readChatList.removeAllViews()

        if (!accessibilityEnabled) {
            readChatList.addView(createRestrictedSettingsBanner())
            return
        }

        if (items.isEmpty()) {
            val hint = emptyHint ?: "Chưa thấy bong bóng chat nào. Mở đoạn chat rồi bấm \"Quét lại\", hoặc dùng \"Quét ảnh\" nếu app chặn đọc chữ."
            readChatList.addView(createMutedText(hint))
            return
        }

        for (item in items) {
            val row = LinearLayout(context).apply {
                orientation = VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
                background = roundedDrawable(
                    color = if (item.role == ChatRole.ME) cMeBubble else cPartnerBubble,
                    radiusDp = 10f,
                )
                setPadding(dp(10), dp(7), dp(10), dp(7))
            }
            val roleLabel = when (item.role) {
                ChatRole.PARTNER -> "Đối phương"
                ChatRole.ME -> "Tôi"
                ChatRole.UNKNOWN -> "Tin nhắn"
            }
            val translatedTv = TextView(context).apply {
                text = item.translated
                setTextColor(cTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTypeface(null, Typeface.BOLD)
            }
            val origTv = TextView(context).apply {
                text = "$roleLabel: ${item.original}"
                setTextColor(if (item.role == ChatRole.ME) Color.parseColor("#DBEAFE") else cTextSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(0, dp(2), 0, 0)
            }
            row.addView(translatedTv)
            if (item.original.isNotBlank()) row.addView(origTv)
            readChatList.addView(row)
        }
    }

    fun showSmartReplies(
        replies: List<SmartReplyOption>,
        metaLabel: String,
        accessibilityEnabled: Boolean,
        errorMsg: String? = null,
    ) {
        if (currentPanel != AiPanelMode.CHAT_ASSISTANT || currentChatSubTab != ChatSubTab.REPLIES) {
            currentChatSubTab = ChatSubTab.REPLIES
            setPanelMode(AiPanelMode.CHAT_ASSISTANT)
        }
        if (!::repliesListView.isInitialized) return
        repliesListView.removeAllViews()

        if (!accessibilityEnabled && replies.isEmpty() && errorMsg == null) {
            repliesListView.addView(createRestrictedSettingsBanner())
        }
        if (errorMsg != null) {
            repliesListView.addView(createMutedText(errorMsg))
            return
        }
        if (replies.isEmpty()) {
            repliesListView.addView(createMutedText("Bấm \"Tạo 3 câu\" để AI soạn sẵn câu trả lời đúng ngữ cảnh."))
            return
        }
        if (metaLabel.isNotBlank()) {
            val meta = TextView(context).apply {
                text = metaLabel
                setTextColor(cTextSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setPadding(dp(2), 0, 0, dp(4))
            }
            repliesListView.addView(meta)
        }
        for (option in replies) {
            val card = LinearLayout(context).apply {
                orientation = VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
                background = roundedDrawable(color = cKeyBg, radiusDp = 10f, strokeColor = cAccent)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                isClickable = true
                setOnClickListener {
                    performKeyHaptic(this)
                    listener.onApplySmartReply(option)
                }
            }
            val main = TextView(context).apply {
                text = option.replyText
                setTextColor(cTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTypeface(null, Typeface.BOLD)
            }
            card.addView(main)
            if (option.meaningInReadingLang.isNotBlank()) {
                val sub = TextView(context).apply {
                    text = option.meaningInReadingLang
                    setTextColor(cAccentText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    setPadding(0, dp(2), 0, 0)
                }
                card.addView(sub)
            }
            repliesListView.addView(card)
        }
    }

    // ---- Minimal Gboard-style vector-icon top toolbar ----

    private fun buildMinimalToolbar() {
        toolbarBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(color = cBarBg, radiusDp = 12f)
        }

        toolbarMenuIconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            isClickable = false
            isFocusable = false
        }
        toolbarMenuBtn = FrameLayout(context).apply {
            isClickable = true
            isFocusable = false
            addView(
                toolbarMenuIconView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            setOnClickListener {
                performKeyHaptic(this)
                if (isToolbarCustomizeMode) {
                    isToolbarCustomizeMode = false
                    cancelToolDrag()
                    updateToolbarState()
                    if (currentPanel == AiPanelMode.QUICK_MENU) {
                        renderAiPanel(AiPanelMode.QUICK_MENU)
                    }
                    return@setOnClickListener
                }
                val next = if (currentPanel != AiPanelMode.NONE) AiPanelMode.NONE else AiPanelMode.QUICK_MENU
                setPanelMode(next)
                listener.onAiPanelChanged(next)
            }
        }

        toolbarSlotsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        }

        toolbarSlotViews.clear()
        for (slotIndex in 0 until ToolbarCustomizationPolicy.MAX_PINNED_SLOTS) {
            val slotView = createToolbarSlotView(slotIndex)
            toolbarSlotViews.add(slotView)
            toolbarSlotsRow.addView(slotView.container)
        }

        toolbarBar.addView(toolbarMenuBtn)
        toolbarBar.addView(toolbarSlotsRow)
        addView(toolbarBar)
        applyToolbarMetrics()
        updateToolbarState()
    }

    private fun createToolbarSlotView(slotIndex: Int): ToolbarSlotView {
        val iconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            isClickable = false
            isFocusable = false
        }
        val badgeView = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.5f)
            setTypeface(null, Typeface.BOLD)
            includeFontPadding = false
            gravity = Gravity.CENTER
            isClickable = false
            isFocusable = false
            visibility = View.GONE
            setPadding(dp(3), 0, dp(3), 0)
        }
        val container = FrameLayout(context).apply {
            isClickable = true
            isFocusable = false
            addView(
                iconView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            addView(
                badgeView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.END,
                ).apply {
                    rightMargin = dp(6)
                    bottomMargin = dp(2)
                },
            )
        }
        val slot = ToolbarSlotView(container = container, iconView = iconView, badgeView = badgeView)

        var downX = 0f
        var downY = 0f
        var longActionFired = false
        var draggingThisSlot = false
        var localHoldRunnable: Runnable? = null

        container.setOnTouchListener { v, event ->
            val tool = slot.boundTool ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    longActionFired = false
                    draggingThisSlot = false
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    v.alpha = 0.72f
                    performKeyFeedback(v)
                    localHoldRunnable?.let { handler.removeCallbacks(it) }
                    globeLongPressRunnable?.let { handler.removeCallbacks(it) }
                    if (currentPanel == AiPanelMode.QUICK_MENU) {
                        val origin = originInSelf(v)
                        val r = Runnable {
                            longActionFired = true
                            draggingThisSlot = true
                            v.alpha = 0.35f
                            startToolDrag(
                                tool = tool,
                                fromSlot = slotIndex,
                                startX = origin.x + downX,
                                startY = origin.y + downY,
                            )
                        }
                        localHoldRunnable = r
                        toolDragHoldRunnable = r
                        handler.postDelayed(r, 240L)
                    } else if (tool == ToolbarToolId.LANGUAGE_SWITCH) {
                        val r = Runnable {
                            longActionFired = true
                            performKeyHaptic(v)
                            listener.onSwitchIme()
                        }
                        localHoldRunnable = r
                        globeLongPressRunnable = r
                        handler.postDelayed(r, 400L)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (draggingThisSlot) {
                        val origin = originInSelf(v)
                        updateToolDrag(origin.x + event.x, origin.y + event.y)
                    } else if (localHoldRunnable != null &&
                        (abs(event.x - downX) > touchSlopPx || abs(event.y - downY) > touchSlopPx)
                    ) {
                        localHoldRunnable?.let { handler.removeCallbacks(it) }
                        if (toolDragHoldRunnable === localHoldRunnable) toolDragHoldRunnable = null
                        if (globeLongPressRunnable === localHoldRunnable) globeLongPressRunnable = null
                        localHoldRunnable = null
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    localHoldRunnable?.let { handler.removeCallbacks(it) }
                    if (toolDragHoldRunnable === localHoldRunnable) toolDragHoldRunnable = null
                    if (globeLongPressRunnable === localHoldRunnable) globeLongPressRunnable = null
                    localHoldRunnable = null
                    v.alpha = 1f
                    if (draggingThisSlot) {
                        draggingThisSlot = false
                        finishToolDrag()
                    } else if (!longActionFired) {
                        if (isToolbarCustomizeMode && currentPanel == AiPanelMode.QUICK_MENU) {
                            val pinned = currentSettings.pinnedToolbarTools
                            if (pinned.size > 1) {
                                listener.onSetPinnedToolbarTools(ToolbarCustomizationPolicy.unpinTool(pinned, tool))
                            }
                        } else {
                            executeToolbarTool(tool)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    localHoldRunnable?.let { handler.removeCallbacks(it) }
                    if (toolDragHoldRunnable === localHoldRunnable) toolDragHoldRunnable = null
                    if (globeLongPressRunnable === localHoldRunnable) globeLongPressRunnable = null
                    localHoldRunnable = null
                    v.alpha = 1f
                    if (draggingThisSlot) {
                        draggingThisSlot = false
                        cancelToolDrag()
                    }
                    true
                }
                else -> true
            }
        }
        return slot
    }

    private fun applyToolbarMetrics() {
        if (!::toolbarBar.isInitialized) return
        val land = isLandscape()
        val barH = if (land) dp(34) else dp(44)
        val btnH = if (land) dp(28) else dp(34)
        val menuW = if (land) dp(34) else dp(38)
        val padV = if (land) dp(3) else dp(5)
        toolbarBar.setPadding(dp(6), padV, dp(6), padV)
        toolbarBar.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, barH).apply {
            leftMargin = dp(2)
            rightMargin = dp(2)
            bottomMargin = if (land) dp(3) else dp(5)
        }
        toolbarMenuBtn.layoutParams = LayoutParams(menuW, btnH).apply {
            rightMargin = dp(6)
        }
        for ((idx, slot) in toolbarSlotViews.withIndex()) {
            slot.container.layoutParams = LayoutParams(0, btnH, 1f).apply {
                if (idx > 0) leftMargin = dp(4)
            }
        }
        updateToolbarState()
    }

    private fun isToolActiveOrHighlighted(tool: ToolbarToolId): Boolean = when (tool) {
        ToolbarToolId.TRANSLATE -> currentPanel == AiPanelMode.TRANSLATE_LIVE || currentPanel == AiPanelMode.LANGUAGE_PICKER
        ToolbarToolId.CHAT_AI -> currentPanel == AiPanelMode.CHAT_ASSISTANT
        ToolbarToolId.CLIPBOARD -> currentPanel == AiPanelMode.CLIPBOARD
        ToolbarToolId.TEXT_EDIT -> currentPanel == AiPanelMode.TEXT_EDIT
        ToolbarToolId.RESIZE -> currentPanel == AiPanelMode.RESIZE
        ToolbarToolId.THEME -> currentPanel == AiPanelMode.THEME_QUICK
        ToolbarToolId.EMOJI -> currentLayer == KeyboardLayer.EMOJI && currentPanel == AiPanelMode.NONE
        ToolbarToolId.ONE_HANDED -> currentSettings.oneHandedMode != OneHandedMode.OFF
        ToolbarToolId.NUMBER_ROW -> currentSettings.showNumberRow
        ToolbarToolId.OFFLINE_AUTO -> currentSettings.offlineAutoTranslate
        ToolbarToolId.LANGUAGE_SWITCH -> currentSettings.typingLayoutMode != TypingLayoutMode.ENGLISH_US
        ToolbarToolId.AI_MODE, ToolbarToolId.SETTINGS -> false
    }

    private fun updateToolbarState() {
        if (!::toolbarBar.isInitialized) return
        val land = isLandscape()
        val iconSizePx = dp(if (land) 18 else 21)

        // Leftmost anchored menu / close / check button
        val menuIconKind = when {
            isToolbarCustomizeMode -> KeyboardVectorIcons.IconKind.CHECK
            currentPanel != AiPanelMode.NONE -> KeyboardVectorIcons.IconKind.CLOSE
            else -> KeyboardVectorIcons.IconKind.APPS_GRID
        }
        val menuActive = isToolbarCustomizeMode || currentPanel != AiPanelMode.NONE
        val menuTint = if (menuActive) Color.WHITE else cTextPrimary
        toolbarMenuBtn.background = roundedDrawable(
            color = if (menuActive) cAccent else cKeyBg,
            radiusDp = 17f,
        )
        toolbarMenuIconView.setImageDrawable(
            KeyboardVectorIcons.create(menuIconKind, menuTint, iconSizePx),
        )

        // 4 evenly spaced customizable pinned tool slots
        val pinned = currentSettings.pinnedToolbarTools
        for ((idx, slot) in toolbarSlotViews.withIndex()) {
            val tool = pinned.getOrNull(idx)
            slot.boundTool = tool
            if (tool == null) {
                slot.iconView.setImageDrawable(null)
                slot.badgeView.visibility = View.GONE
                slot.container.background = if (isToolbarCustomizeMode) {
                    roundedDrawable(color = Color.TRANSPARENT, radiusDp = 16f, strokeColor = cKeyBorder)
                } else {
                    null
                }
                slot.container.alpha = 1f
                continue
            }

            val isPanelOrToggleActive = isToolActiveOrHighlighted(tool)
            val isHardAccent = when (tool) {
                ToolbarToolId.TRANSLATE,
                ToolbarToolId.CHAT_AI,
                ToolbarToolId.CLIPBOARD,
                ToolbarToolId.TEXT_EDIT,
                ToolbarToolId.RESIZE,
                ToolbarToolId.THEME,
                ToolbarToolId.EMOJI,
                -> isPanelOrToggleActive
                else -> false
            }
            val hasClipboardItems = tool == ToolbarToolId.CLIPBOARD &&
                clipboardEnabledState &&
                clipboardEntries.isNotEmpty()

            val bgColor = when {
                isHardAccent -> cAccent
                isPanelOrToggleActive -> cAccentSoft
                isToolbarCustomizeMode -> cKeyBg
                else -> Color.TRANSPARENT
            }
            val strokeColor = when {
                isToolbarCustomizeMode -> cAccentText
                !isHardAccent && hasClipboardItems -> cGreen
                tool == ToolbarToolId.LANGUAGE_SWITCH && currentSettings.typingLayoutMode == TypingLayoutMode.CHINESE_PINYIN -> cGreen
                tool == ToolbarToolId.LANGUAGE_SWITCH && currentSettings.typingLayoutMode == TypingLayoutMode.VIETNAMESE_TELEX -> cAccent
                else -> null
            }
            val tintColor = when {
                isHardAccent -> Color.WHITE
                isPanelOrToggleActive -> cAccentText
                else -> cTextPrimary
            }

            slot.container.background = roundedDrawable(
                color = bgColor,
                radiusDp = 16f,
                strokeColor = strokeColor,
            )
            slot.container.alpha = if (tool == ToolbarToolId.CLIPBOARD && !clipboardEnabledState && !isHardAccent) 0.55f else 1f
            slot.iconView.setImageDrawable(
                KeyboardVectorIcons.create(KeyboardVectorIcons.iconForTool(tool), tintColor, iconSizePx),
            )

            // Compact contextual badge (language mode / clipboard dot / translate target)
            when (tool) {
                ToolbarToolId.LANGUAGE_SWITCH -> {
                    val mode = currentSettings.typingLayoutMode
                    val badgeColor = when (mode) {
                        TypingLayoutMode.VIETNAMESE_TELEX -> cAccent
                        TypingLayoutMode.ENGLISH_US -> Color.parseColor("#475569")
                        TypingLayoutMode.CHINESE_PINYIN -> cGreen
                    }
                    slot.badgeView.visibility = View.VISIBLE
                    slot.badgeView.text = mode.shortBadge
                    slot.badgeView.background = roundedDrawable(color = badgeColor, radiusDp = 4f)
                }
                ToolbarToolId.CLIPBOARD -> {
                    if (hasClipboardItems && !isHardAccent) {
                        slot.badgeView.visibility = View.VISIBLE
                        slot.badgeView.text = clipboardEntries.size.toString()
                        slot.badgeView.background = roundedDrawable(color = cGreen, radiusDp = 5f)
                    } else {
                        slot.badgeView.visibility = View.GONE
                    }
                }
                else -> {
                    slot.badgeView.visibility = View.GONE
                }
            }
        }
    }

    private fun executeToolbarTool(tool: ToolbarToolId) {
        when (tool) {
            ToolbarToolId.TRANSLATE -> toggleAiPanel(AiPanelMode.TRANSLATE_LIVE)
            ToolbarToolId.CHAT_AI -> toggleAiPanel(AiPanelMode.CHAT_ASSISTANT)
            ToolbarToolId.CLIPBOARD -> {
                val next = if (currentPanel == AiPanelMode.CLIPBOARD) AiPanelMode.NONE else AiPanelMode.CLIPBOARD
                setPanelMode(next)
                listener.onAiPanelChanged(next)
                if (next == AiPanelMode.CLIPBOARD) {
                    listener.onClipboardPanelOpened()
                }
            }
            ToolbarToolId.LANGUAGE_SWITCH -> listener.onCycleTypingLayout()
            ToolbarToolId.ONE_HANDED -> {
                val nextMode = when (currentSettings.oneHandedMode) {
                    OneHandedMode.OFF -> OneHandedMode.RIGHT
                    OneHandedMode.RIGHT -> OneHandedMode.LEFT
                    OneHandedMode.LEFT -> OneHandedMode.OFF
                }
                listener.onSetOneHandedMode(nextMode)
            }
            ToolbarToolId.TEXT_EDIT -> toggleAiPanel(AiPanelMode.TEXT_EDIT)
            ToolbarToolId.RESIZE -> toggleAiPanel(AiPanelMode.RESIZE)
            ToolbarToolId.EMOJI -> {
                if (currentPanel != AiPanelMode.NONE) {
                    setPanelMode(AiPanelMode.NONE)
                    listener.onAiPanelChanged(AiPanelMode.NONE)
                }
                currentLayer = if (currentLayer == KeyboardLayer.EMOJI) KeyboardLayer.ALPHA else KeyboardLayer.EMOJI
                rebuildKeys()
                updateToolbarState()
            }
            ToolbarToolId.THEME -> toggleAiPanel(AiPanelMode.THEME_QUICK)
            ToolbarToolId.NUMBER_ROW -> listener.onToggleNumberRow()
            ToolbarToolId.AI_MODE -> listener.onCycleEngineMode()
            ToolbarToolId.OFFLINE_AUTO -> listener.onToggleOfflineAutoTranslate()
            ToolbarToolId.SETTINGS -> listener.onOpenSettings()
        }
    }

    private fun toggleAiPanel(target: AiPanelMode) {
        val next = if (currentPanel == target) AiPanelMode.NONE else target
        setPanelMode(next)
        listener.onAiPanelChanged(next)
    }

    private fun buildAiPanelContainer() {
        aiPanelContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            background = roundedDrawable(color = cPanelBg, radiusDp = 14f, strokeColor = Color.parseColor("#24344D"))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(2)
                rightMargin = dp(2)
                bottomMargin = dp(6)
            }
        }
        addView(aiPanelContainer)
    }

    // ---- Simplified Chinese Pinyin candidate bar ----

    private fun buildPinyinCandidateBar() {
        pinyinCandidateBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = roundedDrawable(color = cBarBg, radiusDp = 12f)
        }

        pinyinComposingView = TextView(context).apply {
            setTextColor(cAccentText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            background = roundedDrawable(color = cAccentSoft, radiusDp = 8f)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(6)
            }
        }

        pinyinHintView = TextView(context).apply {
            text = "拼音 • Gõ pinyin (vd: nihao)"
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        }

        pinyinCandidatesRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        pinyinCandidatesScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            addView(pinyinCandidatesRow)
        }

        pinyinCandidateBar.addView(pinyinComposingView)
        pinyinCandidateBar.addView(pinyinHintView)
        pinyinCandidateBar.addView(pinyinCandidatesScroll)
        addView(pinyinCandidateBar)
        applyPinyinBarMetrics()
        updatePinyinCandidateBarVisibility()
    }

    private fun applyPinyinBarMetrics() {
        if (!::pinyinCandidateBar.isInitialized) return
        val land = isLandscape()
        val barH = if (land) dp(32) else dp(38)
        pinyinCandidateBar.setPadding(dp(6), dp(3), dp(6), dp(3))
        pinyinCandidateBar.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, barH).apply {
            leftMargin = dp(2)
            rightMargin = dp(2)
            bottomMargin = if (land) dp(3) else dp(5)
        }
    }

    private fun updatePinyinCandidateBarVisibility() {
        if (!::pinyinCandidateBar.isInitialized) return
        val visible = currentSettings.typingLayoutMode == TypingLayoutMode.CHINESE_PINYIN &&
            currentLayer == KeyboardLayer.ALPHA &&
            currentPanel != AiPanelMode.QUICK_MENU
        pinyinCandidateBar.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) {
            renderPinyinCandidateBar()
        }
    }

    private fun renderPinyinCandidateBar() {
        if (!::pinyinCandidateBar.isInitialized) return
        if (currentPinyinDisplay.isEmpty() && currentPinyinCandidates.isEmpty()) {
            pinyinComposingView.visibility = View.GONE
            pinyinCandidatesScroll.visibility = View.GONE
            pinyinHintView.visibility = View.VISIBLE
            pinyinHintView.text = if (isPasswordFieldFocused) {
                "Mật khẩu • Nhập ký tự trực tiếp"
            } else {
                "拼音 • Gõ pinyin (vd: nihao)"
            }
            pinyinHintView.setTextColor(cTextSecondary)
            return
        }

        pinyinHintView.visibility = View.GONE
        if (currentPinyinDisplay.isNotEmpty()) {
            pinyinComposingView.visibility = View.VISIBLE
            pinyinComposingView.text = currentPinyinDisplay
            pinyinComposingView.setTextColor(cAccentText)
            pinyinComposingView.background = roundedDrawable(color = cAccentSoft, radiusDp = 8f)
        } else {
            pinyinComposingView.visibility = View.GONE
        }

        pinyinCandidatesScroll.visibility = View.VISIBLE
        pinyinCandidatesRow.removeAllViews()
        val chipH = if (isLandscape()) dp(25) else dp(30)
        for ((index, cand) in currentPinyinCandidates.withIndex()) {
            val isFirst = index == 0
            val chip = TextView(context).apply {
                text = cand.text
                setTextColor(if (isFirst) Color.WHITE else cTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLandscape()) 14.5f else 16f)
                setTypeface(null, if (isFirst) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                includeFontPadding = false
                background = roundedDrawable(
                    color = if (isFirst) cAccent else cKeyBg,
                    radiusDp = 9f,
                )
                setPadding(dp(11), 0, dp(11), 0)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, chipH).apply {
                    rightMargin = dp(5)
                }
                isClickable = true
                isFocusable = false
                setOnClickListener {
                    performKeyFeedback(this)
                    listener.onSelectPinyinCandidate(cand)
                }
            }
            pinyinCandidatesRow.addView(chip)
        }
        pinyinCandidatesScroll.scrollTo(0, 0)
    }

    private fun renderAiPanel(mode: AiPanelMode) {
        quickMenuRamBadgeView = null
        quickMenuTitleView = null
        quickMenuCustomizeToggleView = null
        textEditSelectBtn = null
        resizeHeightLabel = null
        resizeHeightSeekBar = null
        resizeLiftLabel = null
        resizeLiftSeekBar = null
        aiPanelContainer.removeAllViews()
        when (mode) {
            AiPanelMode.TRANSLATE_LIVE -> renderLiveTranslateStrip()
            AiPanelMode.CHAT_ASSISTANT -> renderChatAssistantPanel()
            AiPanelMode.LANGUAGE_PICKER -> renderLanguagePickerPanel()
            AiPanelMode.CLIPBOARD -> renderClipboardPanel()
            AiPanelMode.QUICK_MENU -> renderQuickMenuPanel()
            AiPanelMode.TEXT_EDIT -> renderTextEditPanel()
            AiPanelMode.RESIZE -> renderResizePanel()
            AiPanelMode.THEME_QUICK -> renderThemeQuickPanel()
            AiPanelMode.NONE -> Unit
        }
    }

    // ---- Gboard-style Live AI Translate strip ----

    private fun renderLiveTranslateStrip() {
        // Row 1: Language pill + Tone pill + Close
        val topRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(if (isLandscape()) 26 else 32)).apply {
                bottomMargin = dp(if (isLandscape()) 3 else 6)
            }
        }

        liveLangPillView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(cAccentText)
            gravity = Gravity.CENTER
            background = roundedDrawable(color = cKeyBg, radiusDp = 14f, strokeColor = Color.parseColor("#334155"))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(30)).apply {
                rightMargin = dp(6)
            }
            setOnClickListener {
                performKeyHaptic(this)
                setPanelMode(AiPanelMode.LANGUAGE_PICKER)
            }
        }

        liveTonePillView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(cTextPrimary)
            gravity = Gravity.CENTER
            background = roundedDrawable(color = cKeyBg, radiusDp = 14f)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(30))
            setOnClickListener {
                performKeyHaptic(this)
                showToneRow = !showToneRow
                if (::liveToneRowContainer.isInitialized) {
                    liveToneRowContainer.visibility = if (showToneRow) View.VISIBLE else View.GONE
                }
            }
        }

        val spacer = View(context).apply { layoutParams = LayoutParams(0, 1, 1f) }

        val pasteBtn = TextView(context).apply {
            text = "📋 Dán"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(cTextPrimary)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedDrawable(color = cKeyBg, radiusDp = 12f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)).apply { rightMargin = dp(4) }
            setOnClickListener {
                performKeyHaptic(this)
                listener.onPasteToDraft()
            }
        }

        liveCopyBtn = TextView(context).apply {
            text = "⧉ Chép"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(cTextPrimary)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedDrawable(color = cKeyBg, radiusDp = 12f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            alpha = if (draftText.isNotEmpty()) 1f else 0.45f
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)).apply { rightMargin = dp(2) }
            setOnClickListener {
                performKeyHaptic(this)
                listener.onCopyDraft()
            }
        }

        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(4), dp(4))
            setOnClickListener {
                performKeyHaptic(this)
                setPanelMode(AiPanelMode.NONE)
                listener.onAiPanelChanged(AiPanelMode.NONE)
            }
        }

        topRow.addView(liveLangPillView)
        topRow.addView(liveTonePillView)
        topRow.addView(spacer)
        topRow.addView(pasteBtn)
        topRow.addView(liveCopyBtn)
        topRow.addView(closeBtn)
        aiPanelContainer.addView(topRow)

        // Optional collapsible tone chips row
        liveToneChipsRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        liveToneRowContainer = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            visibility = if (showToneRow) View.VISIBLE else View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
            addView(liveToneChipsRow)
        }
        renderToneChips(liveToneChipsRow)
        aiPanelContainer.addView(liveToneRowContainer)

        // Row 2: Pure Focus-safe CursorTextView Live Compose Box
        val isLightPanel = ColorUtils.calculateLuminance(cPanelBg) > 0.55
        val boxBgColor = if (isLightPanel) Color.WHITE else Color.parseColor("#0F172A")
        draftBoxContainer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(
                color = boxBgColor,
                radiusDp = 12f,
                strokeColor = cAccent,
                strokeWidthDp = 2,
            )
            val vPad = dp(if (isLandscape()) 5 else 8)
            setPadding(dp(12), vPad, dp(12), vPad)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            minimumHeight = dp(if (isLandscape()) 34 else 46)
            setOnClickListener {
                activeInternalTarget = InternalInputTarget.DRAFT_TRANSLATE
                listener.onInternalBoxFocused(InternalInputTarget.DRAFT_TRANSLATE)
                setActiveInternalTarget(InternalInputTarget.DRAFT_TRANSLATE)
                setInternalText(InternalInputTarget.DRAFT_TRANSLATE, draftText, draftCursor)
            }
        }

        draftBoxView = CursorTextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            maxLines = if (isLandscape()) 1 else 3
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLandscape()) 13f else 14f)
            setPadding(dp(2), dp(2), dp(8), dp(2))
            scrollbarColor = ColorUtils.setAlphaComponent(cAccentText, 165)
            onCursorTapped = { pos ->
                activeInternalTarget = InternalInputTarget.DRAFT_TRANSLATE
                listener.onInternalBoxFocused(InternalInputTarget.DRAFT_TRANSLATE)
                draftCursor = pos
                setActiveInternalTarget(InternalInputTarget.DRAFT_TRANSLATE)
                listener.onInternalCursorChanged(InternalInputTarget.DRAFT_TRANSLATE, pos)
            }
            onLongPressBox = {
                performKeyHaptic(this)
                if (draftText.isEmpty()) {
                    listener.onPasteToDraft()
                } else {
                    listener.onCopyDraft()
                }
            }
        }

        draftBoxContainer.addView(draftBoxView)
        aiPanelContainer.addView(draftBoxContainer)

        val statusRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), 0)
        }
        liveProgressBar = ProgressBar(context).apply {
            visibility = View.GONE
            layoutParams = LayoutParams(dp(14), dp(14)).apply {
                rightMargin = dp(6)
            }
        }
        liveStatusView = TextView(context).apply {
            visibility = View.GONE
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        statusRow.addView(liveProgressBar)
        statusRow.addView(liveStatusView)
        aiPanelContainer.addView(statusRow)

        activeInternalTarget = InternalInputTarget.DRAFT_TRANSLATE
        listener.onInternalBoxFocused(InternalInputTarget.DRAFT_TRANSLATE)
        updateLiveTranslateHeader()
        setInternalText(InternalInputTarget.DRAFT_TRANSLATE, draftText, draftCursor)
        updateLiveSyncVisuals()
    }

    private fun updateLiveTranslateHeader() {
        if (::liveLangPillView.isInitialized) {
            val targetLabel = LanguageCatalog.resolveShortLabel(
                currentSettings.targetLanguage,
                currentSettings.customLanguage,
            )
            liveLangPillView.text = "Auto → $targetLabel ▾"
        }
        if (::liveTonePillView.isInitialized) {
            liveTonePillView.text = "${currentSettings.tone.shortLabel} ▾"
        }
    }

    private fun updateLiveSyncVisuals() {
        if (!::liveProgressBar.isInitialized || !::liveStatusView.isInitialized) {
            return
        }
        when (liveSyncState) {
            LiveSyncVisualState.IDLE -> {
                liveProgressBar.visibility = View.GONE
                if (liveSyncMessage.isNotBlank()) {
                    liveStatusView.visibility = View.VISIBLE
                    liveStatusView.setTextColor(cTextSecondary)
                    liveStatusView.text = liveSyncMessage
                } else {
                    liveStatusView.visibility = View.GONE
                }
            }
            LiveSyncVisualState.TYPING_WAIT -> {
                liveProgressBar.visibility = View.GONE
                liveStatusView.visibility = View.VISIBLE
                liveStatusView.setTextColor(cAccentText)
                liveStatusView.text = liveSyncMessage.ifBlank { "Sẽ tự dịch lên ô chat..." }
            }
            LiveSyncVisualState.SYNCING -> {
                liveProgressBar.visibility = View.VISIBLE
                liveStatusView.visibility = View.VISIBLE
                liveStatusView.setTextColor(cAccentText)
                liveStatusView.text = liveSyncMessage.ifBlank { "Đang dịch & đồng bộ lên ô chat..." }
            }
            LiveSyncVisualState.SYNCED -> {
                liveProgressBar.visibility = View.GONE
                liveStatusView.visibility = View.VISIBLE
                liveStatusView.setTextColor(cGreen)
                liveStatusView.text = liveSyncMessage.ifBlank { "Đã đồng bộ • bấm Gửi để gửi ngay" }
            }
            LiveSyncVisualState.DIRTY_MANUAL -> {
                liveProgressBar.visibility = View.GONE
                liveStatusView.visibility = View.VISIBLE
                liveStatusView.setTextColor(cAmber)
                liveStatusView.text = liveSyncMessage.ifBlank { "Offline: bấm Enter để dịch" }
            }
            LiveSyncVisualState.ERROR -> {
                liveProgressBar.visibility = View.GONE
                liveStatusView.visibility = View.VISIBLE
                liveStatusView.setTextColor(Color.parseColor("#FCA5A5"))
                liveStatusView.text = liveSyncMessage.ifBlank { "Dịch thất bại" }
            }
        }
    }

    // ---- Unified Chat Assistant panel (Read Chat + Smart Replies) ----

    private fun renderChatAssistantPanel() {
        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(34)).apply {
                bottomMargin = dp(6)
            }
        }

        val tabsBox = LinearLayout(context).apply {
            orientation = HORIZONTAL
            background = roundedDrawable(color = cBg, radiusDp = 10f)
            setPadding(dp(2), dp(2), dp(2), dp(2))
            layoutParams = LayoutParams(0, dp(32), 1f)
        }

        chatTabReadBtn = TextView(context).apply {
            text = "👁 Đọc đoạn chat"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener {
                performKeyHaptic(this)
                currentChatSubTab = ChatSubTab.READ
                updateChatTabButtons()
                renderChatSubTabContent()
                listener.onChatSubTabChanged(ChatSubTab.READ)
            }
        }

        chatTabRepliesBtn = TextView(context).apply {
            text = "✨ Gợi ý trả lời"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener {
                performKeyHaptic(this)
                currentChatSubTab = ChatSubTab.REPLIES
                updateChatTabButtons()
                renderChatSubTabContent()
                listener.onChatSubTabChanged(ChatSubTab.REPLIES)
            }
        }

        tabsBox.addView(chatTabReadBtn)
        tabsBox.addView(chatTabRepliesBtn)

        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(4), dp(4))
            setOnClickListener {
                performKeyHaptic(this)
                setPanelMode(AiPanelMode.NONE)
                listener.onAiPanelChanged(AiPanelMode.NONE)
            }
        }

        headerRow.addView(tabsBox)
        headerRow.addView(closeBtn)
        aiPanelContainer.addView(headerRow)

        chatLoadingBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(4)).apply {
                bottomMargin = dp(4)
            }
        }
        aiPanelContainer.addView(chatLoadingBar)

        chatStatusView = TextView(context).apply {
            visibility = View.GONE
            setTextColor(cAccentText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(2), 0, 0, dp(4))
        }
        aiPanelContainer.addView(chatStatusView)

        chatContentContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        aiPanelContainer.addView(chatContentContainer)

        updateChatTabButtons()
        renderChatSubTabContent()
    }

    private fun updateChatTabButtons() {
        if (!::chatTabReadBtn.isInitialized || !::chatTabRepliesBtn.isInitialized) return
        val isRead = currentChatSubTab == ChatSubTab.READ
        chatTabReadBtn.background = roundedDrawable(if (isRead) cAccent else Color.TRANSPARENT, 8f)
        chatTabReadBtn.setTextColor(if (isRead) Color.WHITE else cTextSecondary)
        chatTabRepliesBtn.background = roundedDrawable(if (!isRead) cAccent else Color.TRANSPARENT, 8f)
        chatTabRepliesBtn.setTextColor(if (!isRead) Color.WHITE else cTextSecondary)
    }

    private fun renderChatSubTabContent() {
        if (!::chatContentContainer.isInitialized) return
        chatContentContainer.removeAllViews()
        if (currentChatSubTab == ChatSubTab.READ) {
            activeInternalTarget = InternalInputTarget.NONE
            listener.onInternalBoxFocused(InternalInputTarget.NONE)

            val actionRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }
            detectedLangBadge = TextView(context).apply {
                text = "Đang chuẩn bị quét..."
                setTextColor(cTextSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            }
            val rescanBtn = makeSmallButton("🔄 Quét lại", cAccent) { listener.onRescanChat() }
            val ocrBtn = makeSmallButton("📷 Quét ảnh", cKeyBg) { listener.onSilentScreenshotScan() }.apply {
                (layoutParams as LayoutParams).leftMargin = dp(6)
            }
            actionRow.addView(detectedLangBadge)
            actionRow.addView(rescanBtn)
            actionRow.addView(ocrBtn)
            chatContentContainer.addView(actionRow)

            val scroll = ScrollView(context).apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(if (isLandscape()) 95 else 165))
            }
            readChatList = LinearLayout(context).apply { orientation = VERTICAL }
            scroll.addView(readChatList)
            chatContentContainer.addView(scroll)
        } else {
            val intentRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }
            replyIntentBoxView = CursorTextView(context).apply {
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                background = roundedDrawable(
                    color = cBg,
                    radiusDp = 10f,
                    strokeColor = if (activeInternalTarget == InternalInputTarget.REPLY_INTENT) cAccent else Color.parseColor("#334155"),
                )
                setPadding(dp(9), dp(7), dp(11), dp(7))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                maxLines = 2
                scrollbarColor = ColorUtils.setAlphaComponent(cAccentText, 165)
                onCursorTapped = { pos ->
                    activeInternalTarget = InternalInputTarget.REPLY_INTENT
                    listener.onInternalBoxFocused(InternalInputTarget.REPLY_INTENT)
                    replyIntentCursor = pos
                    listener.onInternalCursorChanged(InternalInputTarget.REPLY_INTENT, pos)
                    background = roundedDrawable(color = cBg, radiusDp = 10f, strokeColor = cAccent)
                    setInternalText(InternalInputTarget.REPLY_INTENT, replyIntentText, pos)
                    updateEnterKeyVisual()
                }
            }
            setInternalText(InternalInputTarget.REPLY_INTENT, replyIntentText, replyIntentCursor)

            val genBtn = makeSmallButton("✨ Tạo 3 câu", cAccent) {
                listener.onGenerateSmartReplies()
            }.apply {
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)).apply { leftMargin = dp(6) }
            }
            intentRow.addView(replyIntentBoxView)
            intentRow.addView(genBtn)
            chatContentContainer.addView(intentRow)

            val scroll = ScrollView(context).apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(if (isLandscape()) 85 else 145))
            }
            repliesListView = LinearLayout(context).apply { orientation = VERTICAL }
            scroll.addView(repliesListView)
            chatContentContainer.addView(scroll)
        }
        updateEnterKeyVisual()
    }

    private fun createRestrictedSettingsBanner(): View {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            background = roundedDrawable(color = cKeyBg, radiusDp = 12f, strokeColor = cAmber)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val title = TextView(context).apply {
            text = "Chưa bật quyền Đọc ngữ cảnh Chat (Trợ năng)"
            setTextColor(cAmber)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(4))
        }
        val body = TextView(context).apply {
            text = "Nếu Android báo \"Cài đặt bị hạn chế / từ chối cấp quyền\": bấm (1) Gỡ hạn chế → bật \"Cho phép cài đặt bị hạn chế\", sau đó bấm (2) Bật Trợ năng → Kbtr AI Keyboard."
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(0, 0, 0, dp(8))
        }
        val btnRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        val appInfoBtn = makeSmallButton("1. Gỡ hạn chế", cKeyAlt) {
            listener.onOpenAppInfoForRestrictedSettings()
        }.apply {
            layoutParams = LayoutParams(0, dp(34), 1f)
            background = roundedDrawable(cKeyAlt, 9f, strokeColor = cAmber)
        }
        val a11yBtn = makeSmallButton("2. Bật Trợ năng", cAccent) {
            listener.onOpenAccessibilitySettings()
        }.apply {
            layoutParams = LayoutParams(0, dp(34), 1f).apply { leftMargin = dp(6) }
        }
        btnRow.addView(appInfoBtn)
        btnRow.addView(a11yBtn)
        box.addView(title)
        box.addView(body)
        box.addView(btnRow)
        return box
    }

    // ---- Tone chips & Language Picker ----

    private fun renderToneChips(row: LinearLayout) {
        row.removeAllViews()
        for (tone in TranslationTone.entries) {
            val selected = tone == currentSettings.tone
            val chip = TextView(context).apply {
                text = tone.shortLabel
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (selected) Color.WHITE else cTextSecondary)
                background = roundedDrawable(color = if (selected) cAccent else cKeyBg, radiusDp = 14f)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(5)
                }
                setOnClickListener {
                    performKeyHaptic(this)
                    listener.onSelectTone(tone)
                    updateLiveTranslateHeader()
                    renderToneChips(row)
                }
            }
            row.addView(chip)
        }
    }

    private fun renderLanguagePickerPanel() {
        activeInternalTarget = InternalInputTarget.NONE
        listener.onInternalBoxFocused(InternalInputTarget.NONE)

        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(30)).apply {
                bottomMargin = dp(6)
            }
        }
        val titleTv = TextView(context).apply {
            text = "🌍 Chọn ngôn ngữ đích (nguồn tự phát hiện)"
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        val backBtn = TextView(context).apply {
            text = "Quay lại"
            setTextColor(cAccentText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setOnClickListener {
                performKeyHaptic(this)
                setPanelMode(languagePickerReturnMode)
                listener.onAiPanelChanged(languagePickerReturnMode)
            }
        }
        headerRow.addView(titleTv)
        headerRow.addView(backBtn)
        aiPanelContainer.addView(headerRow)

        val favoritesRow = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
        }
        val favInner = LinearLayout(context).apply { orientation = HORIZONTAL }
        favInner.addView(makeLangChip(LanguageCatalog.AUTO_PARTNER))
        for (code in currentSettings.favoriteLanguages) {
            val opt = LanguageCatalog.findByCode(code) ?: continue
            favInner.addView(makeLangChip(opt))
        }
        favoritesRow.addView(favInner)
        aiPanelContainer.addView(favoritesRow)

        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(165))
        }
        val list = LinearLayout(context).apply { orientation = VERTICAL }
        for (opt in LanguageCatalog.TARGET_OPTIONS) {
            val selected = opt.code == currentSettings.targetLanguage
            val row = TextView(context).apply {
                text = "${opt.flag}  ${opt.nameVi} (${opt.nativeName})"
                setTextColor(if (selected) Color.WHITE else cTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                background = roundedDrawable(
                    color = if (selected) cAccent else cKeyBg,
                    radiusDp = 8f,
                )
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(4)
                }
                setOnClickListener {
                    performKeyHaptic(this)
                    listener.onSelectTargetLanguage(opt.code, null)
                    setPanelMode(languagePickerReturnMode)
                    listener.onAiPanelChanged(languagePickerReturnMode)
                }
            }
            list.addView(row)
        }
        scroll.addView(list)
        aiPanelContainer.addView(scroll)
    }

    private fun makeLangChip(opt: LanguageOption): TextView {
        val selected = opt.code == currentSettings.targetLanguage
        return TextView(context).apply {
            text = if (opt.code == LanguageCatalog.AUTO_PARTNER_CODE) "🤖 Auto" else "${opt.flag} ${opt.nameVi.removePrefix("Tiếng ")}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(if (selected) Color.WHITE else cTextPrimary)
            setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            background = roundedDrawable(color = if (selected) cAccent else cKeyBg, radiusDp = 14f)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(5)
            }
            setOnClickListener {
                performKeyHaptic(this)
                listener.onSelectTargetLanguage(opt.code, null)
                setPanelMode(languagePickerReturnMode)
                listener.onAiPanelChanged(languagePickerReturnMode)
            }
        }
    }

    private fun isAutoSyncHint(): Boolean {
        return ToolbarAndCommaPolicy.isAutoSyncEnabled(
            engineMode = currentSettings.engineMode,
            hasOnlineApiKey = currentSettings.hasOnlineApiKey(),
            offlineAutoTranslate = currentSettings.offlineAutoTranslate,
            hasOfflineModel = currentSettings.hasOfflineModel(),
        )
    }

    // ---- Full-body 2-column paged Quick Tools Grid (Gboard style) ----

    private fun renderQuickMenuPanel() {
        activeInternalTarget = InternalInputTarget.NONE
        listener.onInternalBoxFocused(InternalInputTarget.NONE)

        val land = isLandscape()
        val targetBodyH = if (lastKeyGridHeightPx > dp(120)) {
            lastKeyGridHeightPx
        } else {
            dp(if (land) 168 else 246)
        }

        val rootCol = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, targetBodyH)
        }

        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(if (land) 26 else 30)).apply {
                bottomMargin = dp(if (land) 4 else 6)
            }
        }

        val titleTv = TextView(context).apply {
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (land) 11.5f else 12.5f)
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        quickMenuTitleView = titleTv

        val ramBadge = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(7), dp(2), dp(7), dp(2))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(6)
            }
        }
        quickMenuRamBadgeView = ramBadge
        updateQuickMenuRamBadge()

        val customizeBtn = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            isClickable = true
            isFocusable = false
            setPadding(dp(8), dp(3), dp(8), dp(3))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(4)
            }
            setOnClickListener {
                performKeyHaptic(this)
                isToolbarCustomizeMode = !isToolbarCustomizeMode
                updateToolbarState()
                renderAiPanel(AiPanelMode.QUICK_MENU)
            }
        }
        quickMenuCustomizeToggleView = customizeBtn
        updateQuickMenuHeaderMode()

        val resetToolbarBtn = TextView(context).apply {
            text = "Mặc định"
            setTextColor(cAccentText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            isClickable = true
            isFocusable = false
            background = roundedDrawable(color = cKeyBg, radiusDp = 8f)
            setPadding(dp(7), dp(3), dp(7), dp(3))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(4)
            }
            visibility = if (isToolbarCustomizeMode &&
                currentSettings.pinnedToolbarTools != ToolbarCustomizationPolicy.DEFAULT_PINNED
            ) {
                View.VISIBLE
            } else {
                View.GONE
            }
            setOnClickListener {
                performKeyHaptic(this)
                listener.onResetPinnedToolbarTools()
            }
        }
        if (resetToolbarBtn.visibility == View.VISIBLE) {
            ramBadge.visibility = View.GONE
        }

        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = false
            setPadding(dp(6), dp(2), dp(4), dp(2))
            setOnClickListener {
                performKeyHaptic(this)
                setPanelMode(AiPanelMode.NONE)
                listener.onAiPanelChanged(AiPanelMode.NONE)
            }
        }

        headerRow.addView(titleTv)
        headerRow.addView(ramBadge)
        headerRow.addView(resetToolbarBtn)
        headerRow.addView(customizeBtn)
        headerRow.addView(closeBtn)
        rootCol.addView(headerRow)

        val pages = ToolbarCustomizationPolicy.gridPagesFor(currentSettings.pinnedToolbarTools)
            .ifEmpty { listOf(emptyList()) }
        quickMenuCurrentPage = quickMenuCurrentPage.coerceIn(0, pages.lastIndex)

        val dotsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(if (land) 14 else 18)).apply {
                topMargin = dp(4)
            }
        }
        val dotViews = mutableListOf<View>()

        val fallbackPageW = (width - paddingLeft - paddingRight - dp(20))
            .coerceAtLeast(resources.displayMetrics.widthPixels - dp(28))
        val pageContainers = mutableListOf<LinearLayout>()
        val pagesStrip = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        }

        val pager = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            addView(pagesStrip)
        }

        fun updateDots(activeIdx: Int) {
            quickMenuCurrentPage = activeIdx.coerceIn(0, pages.lastIndex)
            for ((i, dot) in dotViews.withIndex()) {
                val active = i == quickMenuCurrentPage
                dot.background = roundedDrawable(
                    color = if (active) cAccent else ColorUtils.setAlphaComponent(cTextSecondary, 110),
                    radiusDp = 4f,
                )
                val lp = dot.layoutParams as LayoutParams
                lp.width = dp(if (active) 16 else 6)
                dot.layoutParams = lp
            }
        }

        for (pageItems in pages) {
            val pageCol = LinearLayout(context).apply {
                orientation = VERTICAL
                layoutParams = LayoutParams(fallbackPageW, LayoutParams.MATCH_PARENT)
            }
            for (rowIdx in 0 until 3) {
                val row = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                        if (rowIdx < 2) bottomMargin = dp(if (land) 5 else 7)
                    }
                }
                for (colIdx in 0 until 2) {
                    val tool = pageItems.getOrNull(rowIdx * 2 + colIdx)
                    val cellView: View = if (tool != null) {
                        createQuickToolTile(tool, pager)
                    } else {
                        View(context)
                    }
                    cellView.layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                        if (colIdx == 1) leftMargin = dp(if (land) 6 else 8)
                    }
                    row.addView(cellView)
                }
                pageCol.addView(row)
            }
            pageContainers.add(pageCol)
            pagesStrip.addView(pageCol)
        }

        if (pages.size > 1) {
            for (pageIndex in pages.indices) {
                val dot = View(context).apply {
                    layoutParams = LayoutParams(dp(6), dp(6)).apply {
                        leftMargin = dp(3)
                        rightMargin = dp(3)
                    }
                    isClickable = true
                    setOnClickListener {
                        val pageW = if (pager.width > 0) pager.width else fallbackPageW
                        pager.smoothScrollTo(pageIndex * pageW, 0)
                        updateDots(pageIndex)
                    }
                }
                dotViews.add(dot)
                dotsRow.addView(dot)
            }
            updateDots(quickMenuCurrentPage)
        } else {
            dotsRow.visibility = View.GONE
        }

        var pagerDownScrollX = 0
        pager.setOnTouchListener { v, event ->
            if (toolDragActive) return@setOnTouchListener true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pagerDownScrollX = v.scrollX
                    false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val pageW = if (v.width > 0) v.width else fallbackPageW
                    if (pageW > 0 && pages.size > 1) {
                        val delta = v.scrollX - pagerDownScrollX
                        val targetPage = when {
                            delta > pageW * 0.18f -> (quickMenuCurrentPage + 1).coerceAtMost(pages.lastIndex)
                            delta < -pageW * 0.18f -> (quickMenuCurrentPage - 1).coerceAtLeast(0)
                            else -> ((v.scrollX + pageW / 2) / pageW).coerceIn(0, pages.lastIndex)
                        }
                        (v as HorizontalScrollView).post {
                            v.smoothScrollTo(targetPage * pageW, 0)
                        }
                        updateDots(targetPage)
                    }
                    false
                }
                else -> false
            }
        }

        pager.addOnLayoutChangeListener { v, left, _, right, _, oldLeft, _, oldRight, _ ->
            val measuredW = right - left
            val prevW = oldRight - oldLeft
            if (measuredW > 0 && measuredW != prevW) {
                for (pageView in pageContainers) {
                    val lp = pageView.layoutParams
                    if (lp.width != measuredW) {
                        lp.width = measuredW
                        pageView.layoutParams = lp
                    }
                }
                v.post { v.scrollTo(quickMenuCurrentPage * measuredW, 0) }
            }
        }

        rootCol.addView(pager)
        rootCol.addView(dotsRow)
        aiPanelContainer.addView(rootCol)
    }

    private fun updateQuickMenuHeaderMode() {
        val customizing = isToolbarCustomizeMode || toolDragActive
        quickMenuTitleView?.text = if (customizing) {
            "Giữ và kéo để tùy chỉnh"
        } else {
            "Tiện ích nhanh"
        }
        quickMenuCustomizeToggleView?.apply {
            text = if (isToolbarCustomizeMode) "Xong" else "Sửa"
            setTextColor(if (isToolbarCustomizeMode) Color.WHITE else cAccentText)
            background = roundedDrawable(
                color = if (isToolbarCustomizeMode) cAccent else cKeyBg,
                radiusDp = 8f,
            )
        }
    }

    private fun toolSubtitle(tool: ToolbarToolId): String? = when (tool) {
        ToolbarToolId.AI_MODE -> currentSettings.engineMode.labelVi
        ToolbarToolId.ONE_HANDED -> currentSettings.oneHandedMode.labelVi
        ToolbarToolId.NUMBER_ROW -> if (currentSettings.showNumberRow) "Đang bật" else "Đang tắt"
        ToolbarToolId.OFFLINE_AUTO -> if (currentSettings.offlineAutoTranslate) "Tự dịch" else "Thủ công"
        ToolbarToolId.LANGUAGE_SWITCH -> currentSettings.typingLayoutMode.shortBadge
        ToolbarToolId.CLIPBOARD -> if (clipboardEnabledState) "${clipboardEntries.size} mục" else "Đang tắt"
        ToolbarToolId.RESIZE -> "${currentSettings.keyboardHeightPercent}%"
        else -> null
    }

    private fun createQuickToolTile(tool: ToolbarToolId, pager: HorizontalScrollView): View {
        val land = isLandscape()
        val highlighted = isToolActiveOrHighlighted(tool)
        val tileBg = roundedDrawable(
            color = if (highlighted) cAccentSoft else cKeyBg,
            radiusDp = 14f,
            strokeColor = if (highlighted) cAccent else ColorUtils.setAlphaComponent(cKeyBorder, 90),
        )
        val iconTint = if (highlighted) cAccentText else cTextPrimary
        val iconSize = dp(if (land) 19 else 22)

        val tile = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = tileBg
            setPadding(dp(if (land) 10 else 12), dp(4), dp(10), dp(4))
            isClickable = true
            isFocusable = false
        }

        val iconView = ImageView(context).apply {
            setImageDrawable(KeyboardVectorIcons.create(KeyboardVectorIcons.iconForTool(tool), iconTint, iconSize))
            scaleType = ImageView.ScaleType.CENTER
            isClickable = false
            isFocusable = false
            layoutParams = LayoutParams(dp(if (land) 26 else 30), dp(if (land) 26 else 30)).apply {
                rightMargin = dp(8)
            }
        }

        val textCol = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(context).apply {
            text = tool.titleVi
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (land) 11.5f else 12.8f)
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        })
        val sub = toolSubtitle(tool)
        if (!sub.isNullOrBlank()) {
            textCol.addView(TextView(context).apply {
                text = sub
                setTextColor(if (highlighted) cAccentText else cTextSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (land) 9.5f else 10.5f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                setPadding(0, dp(1), 0, 0)
            })
        }

        tile.addView(iconView)
        tile.addView(textCol)

        var downX = 0f
        var downY = 0f
        var movedPastSlop = false
        var draggingThisTile = false
        var localHoldRunnable: Runnable? = null

        tile.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    movedPastSlop = false
                    draggingThisTile = false
                    tileBg.setColor(cKeyPressed)
                    v.invalidate()
                    localHoldRunnable?.let { handler.removeCallbacks(it) }
                    val r = Runnable {
                        draggingThisTile = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        pager.requestDisallowInterceptTouchEvent(true)
                        v.alpha = 0.35f
                        val origin = originInSelf(v)
                        startToolDrag(
                            tool = tool,
                            fromSlot = -1,
                            startX = origin.x + downX,
                            startY = origin.y + downY,
                        )
                    }
                    localHoldRunnable = r
                    toolDragHoldRunnable = r
                    handler.postDelayed(r, 250L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (draggingThisTile) {
                        val origin = originInSelf(v)
                        updateToolDrag(origin.x + event.x, origin.y + event.y)
                        true
                    } else {
                        val dx = abs(event.x - downX)
                        val dy = abs(event.y - downY)
                        if (dx > touchSlopPx || dy > touchSlopPx) {
                            movedPastSlop = true
                            localHoldRunnable?.let { handler.removeCallbacks(it) }
                            if (toolDragHoldRunnable === localHoldRunnable) toolDragHoldRunnable = null
                            localHoldRunnable = null
                            tileBg.setColor(if (highlighted) cAccentSoft else cKeyBg)
                            v.invalidate()
                            false
                        } else {
                            true
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    localHoldRunnable?.let { handler.removeCallbacks(it) }
                    if (toolDragHoldRunnable === localHoldRunnable) toolDragHoldRunnable = null
                    localHoldRunnable = null
                    v.alpha = 1f
                    tileBg.setColor(if (highlighted) cAccentSoft else cKeyBg)
                    v.invalidate()
                    if (draggingThisTile) {
                        draggingThisTile = false
                        finishToolDrag()
                    } else if (!movedPastSlop) {
                        performKeyHaptic(v)
                        if (isToolbarCustomizeMode) {
                            val pinned = currentSettings.pinnedToolbarTools
                            val targetSlot = pinned.size.coerceAtMost(ToolbarCustomizationPolicy.MAX_PINNED_SLOTS - 1)
                            listener.onSetPinnedToolbarTools(
                                ToolbarCustomizationPolicy.pinToolAt(pinned, tool, targetSlot),
                            )
                        } else {
                            executeToolbarTool(tool)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    localHoldRunnable?.let { handler.removeCallbacks(it) }
                    if (toolDragHoldRunnable === localHoldRunnable) toolDragHoldRunnable = null
                    localHoldRunnable = null
                    v.alpha = 1f
                    tileBg.setColor(if (highlighted) cAccentSoft else cKeyBg)
                    v.invalidate()
                    if (draggingThisTile) {
                        draggingThisTile = false
                        cancelToolDrag()
                    }
                    true
                }
                else -> false
            }
        }
        return tile
    }

    private fun startToolDrag(tool: ToolbarToolId, fromSlot: Int, startX: Float, startY: Float) {
        isToolbarCustomizeMode = true
        toolDragActive = true
        toolDragTool = tool
        toolDragFromSlot = fromSlot
        toolDragX = startX
        toolDragY = startY
        toolDragIcon = KeyboardVectorIcons.create(KeyboardVectorIcons.iconForTool(tool), Color.WHITE, dp(24))
        toolDragHoverSlot = resolveToolbarDropSlot(startX, startY)
        performKeyHaptic(this)
        updateToolbarState()
        updateQuickMenuHeaderMode()
        invalidate()
    }

    private fun updateToolDrag(x: Float, y: Float) {
        if (!toolDragActive) return
        toolDragX = x
        toolDragY = y
        val nextHover = resolveToolbarDropSlot(x, y)
        if (nextHover != toolDragHoverSlot) {
            toolDragHoverSlot = nextHover
            if (nextHover >= 0) performKeyHaptic(this)
        }
        invalidate()
    }

    private fun finishToolDrag() {
        val dragged = toolDragTool
        val fromSlot = toolDragFromSlot
        val hoverSlot = toolDragHoverSlot
        val barBottom = if (::toolbarBar.isInitialized) originInSelf(toolbarBar).y + toolbarBar.height else 0f
        val releasedInUnpinZone = fromSlot >= 0 && toolDragY > barBottom + dpF(10f)
        clearToolDragState()
        if (dragged != null) {
            val pinned = currentSettings.pinnedToolbarTools
            when {
                hoverSlot >= 0 -> {
                    listener.onSetPinnedToolbarTools(ToolbarCustomizationPolicy.pinToolAt(pinned, dragged, hoverSlot))
                }
                releasedInUnpinZone && pinned.size > 1 -> {
                    listener.onSetPinnedToolbarTools(ToolbarCustomizationPolicy.unpinTool(pinned, dragged))
                }
            }
        }
        updateToolbarState()
        updateQuickMenuHeaderMode()
        invalidate()
    }

    private fun cancelToolDrag() {
        toolDragHoldRunnable?.let { handler.removeCallbacks(it) }
        toolDragHoldRunnable = null
        if (!toolDragActive) return
        clearToolDragState()
        updateQuickMenuHeaderMode()
        invalidate()
    }

    private fun clearToolDragState() {
        toolDragActive = false
        toolDragTool = null
        toolDragFromSlot = -1
        toolDragHoverSlot = -1
        toolDragIcon = null
    }

    private fun resolveToolbarDropSlot(x: Float, y: Float): Int {
        if (!::toolbarBar.isInitialized) return -1
        val barOrigin = originInSelf(toolbarBar)
        val bandTop = barOrigin.y - dpF(28f)
        val bandBottom = barOrigin.y + toolbarBar.height + dpF(26f)
        if (y !in bandTop..bandBottom) return -1
        for ((idx, slot) in toolbarSlotViews.withIndex()) {
            val o = originInSelf(slot.container)
            if (x >= o.x - dpF(4f) && x <= o.x + slot.container.width + dpF(4f)) {
                return idx
            }
        }
        return -1
    }

    // ---- Gboard-style Text Editing D-Pad panel ----

    private fun renderTextEditPanel() {
        val land = isLandscape()
        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(28)).apply {
                bottomMargin = dp(6)
            }
        }
        headerRow.addView(TextView(context).apply {
            text = "Sửa văn bản"
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(TextView(context).apply {
            text = "✕"
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            isClickable = true
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setOnClickListener {
                performKeyHaptic(this)
                setPanelMode(AiPanelMode.NONE)
                listener.onAiPanelChanged(AiPanelMode.NONE)
            }
        })
        aiPanelContainer.addView(headerRow)

        val btnH = dp(if (land) 30 else 38)
        val gap = dp(5)

        val bodyRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }

        // Left column: Đầu / Cuối / Chọn hết
        val leftCol = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = gap
            }
        }
        leftCol.addView(makeTextEditButton("Đầu", TextEditAction.MOVE_LINE_START, btnH, bottomGap = gap))
        leftCol.addView(makeTextEditButton("Cuối", TextEditAction.MOVE_LINE_END, btnH, bottomGap = gap))
        leftCol.addView(makeTextEditButton("Chọn hết", TextEditAction.SELECT_ALL, btnH))

        // Center D-Pad: ▲ / (◀ Chọn ▶) / ▼
        val centerCol = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.9f).apply {
                rightMargin = gap
            }
        }
        centerCol.addView(makeTextEditButton("▲", TextEditAction.MOVE_UP, btnH, repeatable = true, bottomGap = gap))
        val midRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, btnH).apply {
                bottomMargin = gap
            }
        }
        val leftNavBtn = makeTextEditButton("◀", TextEditAction.MOVE_LEFT, btnH, repeatable = true).apply {
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { rightMargin = gap }
        }
        val selectBtn = makeTextEditButton("Chọn", TextEditAction.TOGGLE_SELECTION, btnH).apply {
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.15f).apply { rightMargin = gap }
        }
        textEditSelectBtn = selectBtn
        updateTextEditSelectionButtonVisual()
        val rightNavBtn = makeTextEditButton("▶", TextEditAction.MOVE_RIGHT, btnH, repeatable = true).apply {
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        }
        midRow.addView(leftNavBtn)
        midRow.addView(selectBtn)
        midRow.addView(rightNavBtn)
        centerCol.addView(midRow)
        centerCol.addView(makeTextEditButton("▼", TextEditAction.MOVE_DOWN, btnH, repeatable = true))

        // Right column: Cắt / Chép / Dán & ⌫
        val rightCol = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.1f)
        }
        rightCol.addView(makeTextEditButton("Cắt", TextEditAction.CUT, btnH, bottomGap = gap))
        rightCol.addView(makeTextEditButton("Chép", TextEditAction.COPY, btnH, bottomGap = gap))
        val pasteDelRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, btnH)
        }
        pasteDelRow.addView(makeTextEditButton("Dán", TextEditAction.PASTE, btnH).apply {
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { rightMargin = gap }
        })
        pasteDelRow.addView(makeTextEditButton("⌫", TextEditAction.BACKSPACE, btnH, repeatable = true, bgColor = cKeyAlt).apply {
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 0.9f)
        })
        rightCol.addView(pasteDelRow)

        bodyRow.addView(leftCol)
        bodyRow.addView(centerCol)
        bodyRow.addView(rightCol)
        aiPanelContainer.addView(bodyRow)
    }

    private fun makeTextEditButton(
        label: String,
        action: TextEditAction,
        heightPx: Int,
        repeatable: Boolean = false,
        bgColor: Int = cKeyBg,
        bottomGap: Int = 0,
    ): TextView {
        val drawable = roundedDrawable(color = bgColor, radiusDp = 10f, strokeColor = ColorUtils.setAlphaComponent(cKeyBorder, 80))
        return TextView(context).apply {
            text = label
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            background = drawable
            isClickable = true
            isFocusable = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, heightPx).apply {
                bottomMargin = bottomGap
            }
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        drawable.setColor(cKeyPressed)
                        v.invalidate()
                        performKeyFeedback(v)
                        listener.onTextEditAction(action)
                        if (repeatable) {
                            stopTextEditRepeat()
                            val r = object : Runnable {
                                override fun run() {
                                    listener.onTextEditAction(action)
                                    handler.postDelayed(this, 65L)
                                }
                            }
                            textEditRepeatRunnable = r
                            handler.postDelayed(r, 320L)
                        }
                        true
                    }
                    MotionEvent.ACTION_MOVE -> true
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (repeatable) stopTextEditRepeat()
                        if (v === textEditSelectBtn) {
                            updateTextEditSelectionButtonVisual()
                        } else {
                            drawable.setColor(bgColor)
                            v.invalidate()
                        }
                        true
                    }
                    else -> true
                }
            }
        }
    }

    private fun updateTextEditSelectionButtonVisual() {
        val btn = textEditSelectBtn ?: return
        btn.background = roundedDrawable(
            color = if (selectionModeActive) cAccent else cKeyBg,
            radiusDp = 10f,
            strokeColor = if (selectionModeActive) cAccent else ColorUtils.setAlphaComponent(cKeyBorder, 80),
        )
        btn.setTextColor(if (selectionModeActive) Color.WHITE else cTextPrimary)
        btn.invalidate()
    }

    private fun stopTextEditRepeat() {
        textEditRepeatRunnable?.let { handler.removeCallbacks(it) }
        textEditRepeatRunnable = null
    }

    // ---- Live In-Keyboard Resize panel (keeps key grid visible below!) ----

    private fun renderResizePanel() {
        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(28)).apply {
                bottomMargin = dp(6)
            }
        }
        headerRow.addView(TextView(context).apply {
            text = "Đổi cỡ bàn phím"
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(TextView(context).apply {
            text = "Mặc định"
            setTextColor(cAccentText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
            background = roundedDrawable(color = cKeyBg, radiusDp = 8f)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            isClickable = true
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(6)
            }
            setOnClickListener {
                performKeyHaptic(this)
                val defaults = KbtrSettings()
                listener.onSetKeyboardHeightPercent(defaults.keyboardHeightPercent)
                listener.onSetKeyboardBottomLiftDp(defaults.keyboardBottomLiftDp)
            }
        })
        headerRow.addView(TextView(context).apply {
            text = "✕"
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            isClickable = true
            setPadding(dp(6), dp(2), dp(4), dp(2))
            setOnClickListener {
                performKeyHaptic(this)
                setPanelMode(AiPanelMode.NONE)
                listener.onAiPanelChanged(AiPanelMode.NONE)
            }
        })
        aiPanelContainer.addView(headerRow)

        // Height % control row (85..135%)
        val heightLabel = TextView(context).apply {
            text = "Chiều cao phím: ${currentSettings.keyboardHeightPercent}%"
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(2)
            }
        }
        resizeHeightLabel = heightLabel
        aiPanelContainer.addView(heightLabel)

        val heightRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(32)).apply {
                bottomMargin = dp(6)
            }
        }
        heightRow.addView(makeSmallButton("−", cKeyBg) {
            listener.onSetKeyboardHeightPercent((currentSettings.keyboardHeightPercent - 5).coerceIn(85, 135))
        }.apply {
            setTextColor(cTextPrimary)
            layoutParams = LayoutParams(dp(34), dp(28))
            setPadding(0, 0, 0, 0)
        })
        val heightSeek = SeekBar(context).apply {
            max = 50 // 85..135
            progress = (currentSettings.keyboardHeightPercent - 85).coerceIn(0, 50)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(6)
                rightMargin = dp(6)
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser || isUpdatingResizeControls) return
                    val pct = (85 + progress).coerceIn(85, 135)
                    resizeHeightLabel?.text = "Chiều cao phím: $pct%"
                    listener.onSetKeyboardHeightPercent(pct)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        resizeHeightSeekBar = heightSeek
        heightRow.addView(heightSeek)
        heightRow.addView(makeSmallButton("+", cKeyBg) {
            listener.onSetKeyboardHeightPercent((currentSettings.keyboardHeightPercent + 5).coerceIn(85, 135))
        }.apply {
            setTextColor(cTextPrimary)
            layoutParams = LayoutParams(dp(34), dp(28))
            setPadding(0, 0, 0, 0)
        })
        aiPanelContainer.addView(heightRow)

        // Bottom lift dp control row (0..56dp)
        val liftLabel = TextView(context).apply {
            text = "Nâng đáy: ${currentSettings.keyboardBottomLiftDp} dp"
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(2)
            }
        }
        resizeLiftLabel = liftLabel
        aiPanelContainer.addView(liftLabel)

        val liftRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(32))
        }
        liftRow.addView(makeSmallButton("−", cKeyBg) {
            listener.onSetKeyboardBottomLiftDp((currentSettings.keyboardBottomLiftDp - 4).coerceIn(0, 56))
        }.apply {
            setTextColor(cTextPrimary)
            layoutParams = LayoutParams(dp(34), dp(28))
            setPadding(0, 0, 0, 0)
        })
        val liftSeek = SeekBar(context).apply {
            max = 56
            progress = currentSettings.keyboardBottomLiftDp.coerceIn(0, 56)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(6)
                rightMargin = dp(6)
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser || isUpdatingResizeControls) return
                    val lift = progress.coerceIn(0, 56)
                    resizeLiftLabel?.text = "Nâng đáy: $lift dp"
                    listener.onSetKeyboardBottomLiftDp(lift)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        resizeLiftSeekBar = liftSeek
        liftRow.addView(liftSeek)
        liftRow.addView(makeSmallButton("+", cKeyBg) {
            listener.onSetKeyboardBottomLiftDp((currentSettings.keyboardBottomLiftDp + 4).coerceIn(0, 56))
        }.apply {
            setTextColor(cTextPrimary)
            layoutParams = LayoutParams(dp(34), dp(28))
            setPadding(0, 0, 0, 0)
        })
        aiPanelContainer.addView(liftRow)
    }

    private fun syncResizeControlsInPlace() {
        isUpdatingResizeControls = true
        try {
            resizeHeightLabel?.text = "Chiều cao phím: ${currentSettings.keyboardHeightPercent}%"
            resizeHeightSeekBar?.progress = (currentSettings.keyboardHeightPercent - 85).coerceIn(0, 50)
            resizeLiftLabel?.text = "Nâng đáy: ${currentSettings.keyboardBottomLiftDp} dp"
            resizeLiftSeekBar?.progress = currentSettings.keyboardBottomLiftDp.coerceIn(0, 56)
        } finally {
            isUpdatingResizeControls = false
        }
    }

    // ---- Quick Theme Switcher panel ----

    private fun renderThemeQuickPanel() {
        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(28)).apply {
                bottomMargin = dp(6)
            }
        }
        headerRow.addView(TextView(context).apply {
            text = "Giao diện nhanh"
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(TextView(context).apply {
            text = "✕"
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            isClickable = true
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setOnClickListener {
                performKeyHaptic(this)
                setPanelMode(AiPanelMode.NONE)
                listener.onAiPanelChanged(AiPanelMode.NONE)
            }
        })
        aiPanelContainer.addView(headerRow)

        val stripScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val stripRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Auto System theme card
        stripRow.addView(
            makeThemeSwatchCard(
                id = KeyboardThemePresets.AUTO_SYSTEM_ID,
                title = "Tự động",
                bgStart = if (isSystemDarkMode()) 0xFF0F172A.toInt() else 0xFFE2E8F0.toInt(),
                bgEnd = if (isSystemDarkMode()) 0xFF1E293B.toInt() else 0xFFF8FAFC.toInt(),
                keyColor = if (isSystemDarkMode()) 0xFF334155.toInt() else 0xFFFFFFFF.toInt(),
                accentColor = cAccent,
            ),
        )

        // User saved custom themes (if any)
        for (custom in currentSettings.customThemes) {
            stripRow.addView(
                makeThemeSwatchCard(
                    id = custom.id,
                    title = custom.name,
                    bgStart = custom.bgStartColor,
                    bgEnd = custom.bgEndColor,
                    keyColor = custom.keyColor,
                    accentColor = custom.accentColor,
                ),
            )
        }

        // Built-in theme presets
        for (preset in KeyboardThemePresets.ALL) {
            stripRow.addView(
                makeThemeSwatchCard(
                    id = preset.id,
                    title = preset.nameVi,
                    bgStart = preset.bgStartColor,
                    bgEnd = preset.bgEndColor,
                    keyColor = preset.keyColor,
                    accentColor = preset.accentColor,
                ),
            )
        }

        stripScroll.addView(stripRow)
        aiPanelContainer.addView(stripScroll)

        val detailBtn = TextView(context).apply {
            text = "Tùy chỉnh giao diện chi tiết"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            isClickable = true
            isFocusable = false
            background = roundedDrawable(color = cAccent, radiusDp = 10f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(32))
            setOnClickListener {
                performKeyHaptic(this)
                listener.onOpenSettings()
            }
        }
        aiPanelContainer.addView(detailBtn)
    }

    private fun makeThemeSwatchCard(
        id: String,
        title: String,
        bgStart: Int,
        bgEnd: Int,
        keyColor: Int,
        accentColor: Int,
    ): View {
        val selected = currentSettings.themePresetId == id
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = roundedDrawable(
                color = if (selected) cAccentSoft else cKeyBg,
                radiusDp = 12f,
                strokeColor = if (selected) cAccent else ColorUtils.setAlphaComponent(cKeyBorder, 90),
                strokeWidthDp = if (selected) 2 else 1,
            )
            setPadding(dp(6), dp(6), dp(6), dp(5))
            layoutParams = LayoutParams(dp(74), LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(6)
            }
            isClickable = true
            isFocusable = false
            setOnClickListener {
                performKeyHaptic(this)
                listener.onApplyThemePresetId(id)
            }
        }

        val preview = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(bgStart, bgEnd),
            ).apply {
                cornerRadius = dpF(8f)
                setStroke(dp(1), ColorUtils.setAlphaComponent(Color.WHITE, 45))
            }
            setPadding(dp(5), dp(5), dp(5), dp(5))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(32)).apply {
                bottomMargin = dp(4)
            }
        }
        repeat(2) {
            preview.addView(View(context).apply {
                background = roundedDrawable(color = keyColor, radiusDp = 3f)
                layoutParams = LayoutParams(dp(13), dp(12)).apply { rightMargin = dp(3) }
            })
        }
        preview.addView(View(context).apply {
            background = roundedDrawable(color = accentColor, radiusDp = 3f)
            layoutParams = LayoutParams(dp(13), dp(12))
        })

        val label = TextView(context).apply {
            text = if (selected) "✓ $title" else title
            setTextColor(if (selected) cAccentText else cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }

        card.addView(preview)
        card.addView(label)
        return card
    }

    private fun updateQuickMenuRamBadge() {
        val badge = quickMenuRamBadgeView ?: return
        val hasModel = currentSettings.hasOfflineModel()
        val compact = ToolbarAndCommaPolicy.formatCompactRamStatus(offlineLoadState, hasModel)
        val (bgCol, textCol) = when (offlineLoadState) {
            ModelLoadState.READY -> ColorUtils.setAlphaComponent(cGreen, 44) to cGreen
            ModelLoadState.LOADING -> ColorUtils.setAlphaComponent(cAmber, 44) to cAmber
            ModelLoadState.ERROR -> if (hasModel) ColorUtils.setAlphaComponent(cRed, 44) to Color.parseColor("#FCA5A5") else cKeyBg to cTextSecondary
            ModelLoadState.UNLOADED -> cKeyBg to cTextSecondary
        }
        badge.text = "RAM: $compact"
        badge.contentDescription = offlineStatusText.ifBlank { compact }
        badge.setTextColor(textCol)
        badge.background = roundedDrawable(
            color = bgCol,
            radiusDp = 8f,
            strokeColor = if (offlineLoadState == ModelLoadState.READY || offlineLoadState == ModelLoadState.LOADING) textCol else null,
        )
    }

    // ---- Clipboard panel (max 10 text + screenshots, 10-min TTL, toggleable) ----

    private fun renderClipboardPanel() {
        val headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(32)).apply {
                bottomMargin = dp(6)
            }
        }

        clipboardHeaderCountView = TextView(context).apply {
            text = "📋 Nhớ tạm (${clipboardEntries.size}/10 • 10p)"
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }

        clipboardTogglePill = TextView(context).apply {
            text = if (clipboardEnabledState) "Đang bật" else "Đã tắt"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (clipboardEnabledState) Color.WHITE else cTextSecondary)
            background = roundedDrawable(color = if (clipboardEnabledState) cGreen else cKeyBg, radiusDp = 12f)
            setPadding(dp(9), dp(4), dp(9), dp(4))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(26)).apply { rightMargin = dp(6) }
            setOnClickListener {
                performKeyHaptic(this)
                listener.onToggleClipboardEnabled()
            }
        }

        clipboardClearBtn = TextView(context).apply {
            text = "Xóa hết"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(Color.parseColor("#FCA5A5"))
            setTypeface(null, Typeface.BOLD)
            background = roundedDrawable(color = cKeyBg, radiusDp = 12f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(26)).apply { rightMargin = dp(4) }
            setOnClickListener {
                performKeyHaptic(this)
                listener.onClearClipboard()
            }
        }

        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(4), dp(4))
            setOnClickListener {
                performKeyHaptic(this)
                setPanelMode(AiPanelMode.NONE)
                listener.onAiPanelChanged(AiPanelMode.NONE)
            }
        }

        headerRow.addView(clipboardHeaderCountView)
        headerRow.addView(clipboardTogglePill)
        headerRow.addView(clipboardClearBtn)
        headerRow.addView(closeBtn)
        aiPanelContainer.addView(headerRow)

        clipboardBodyContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        aiPanelContainer.addView(clipboardBodyContainer)
        renderClipboardBody()
    }

    private fun renderClipboardBody() {
        if (!::clipboardBodyContainer.isInitialized) return
        clipboardBodyContainer.removeAllViews()
        if (::clipboardHeaderCountView.isInitialized) {
            clipboardHeaderCountView.text = "📋 Nhớ tạm (${clipboardEntries.size}/10 • 10p)"
        }
        if (::clipboardTogglePill.isInitialized) {
            clipboardTogglePill.text = if (clipboardEnabledState) "Đang bật" else "Đã tắt"
            clipboardTogglePill.setTextColor(if (clipboardEnabledState) Color.WHITE else cTextSecondary)
            clipboardTogglePill.background = roundedDrawable(
                color = if (clipboardEnabledState) cGreen else cKeyBg,
                radiusDp = 12f,
            )
        }
        if (::clipboardClearBtn.isInitialized) {
            clipboardClearBtn.visibility = if (clipboardEnabledState && clipboardEntries.isNotEmpty()) View.VISIBLE else View.GONE
        }

        if (!clipboardEnabledState) {
            val disabledCard = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                background = roundedDrawable(color = cKeyBg, radiusDp = 12f)
                setPadding(dp(12), dp(14), dp(12), dp(14))
            }
            disabledCard.addView(TextView(context).apply {
                text = "Bảng nhớ tạm đang tắt."
                setTextColor(cTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
            })
            disabledCard.addView(TextView(context).apply {
                text = "Bật lại để lưu tối đa 10 văn bản & ảnh chụp màn hình (tự xóa sau 10 phút)."
                setTextColor(cTextSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                gravity = Gravity.CENTER
                setPadding(0, dp(3), 0, dp(8))
            })
            disabledCard.addView(makeSmallButton("Bật bảng nhớ tạm", cAccent) {
                listener.onToggleClipboardEnabled()
            })
            clipboardBodyContainer.addView(disabledCard)
            return
        }

        if (!clipboardHasMediaPerm) {
            val permBar = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedDrawable(color = cKeyBg, radiusDp = 10f, strokeColor = cAmber)
                setPadding(dp(8), dp(6), dp(8), dp(6))
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }
            permBar.addView(TextView(context).apply {
                text = "📸 Bật quyền Ảnh để tự lưu ảnh chụp màn hình"
                setTextColor(cTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            })
            permBar.addView(makeSmallButton("Cấp quyền", cAccent) {
                listener.onRequestMediaPermission()
            }.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)).apply { leftMargin = dp(6) }
                setPadding(dp(8), dp(2), dp(8), dp(2))
            })
            clipboardBodyContainer.addView(permBar)
        }

        if (clipboardEntries.isEmpty()) {
            clipboardBodyContainer.addView(createMutedText(
                "Chưa có mục nào. Hãy sao chép chữ hoặc chụp màn hình — hệ thống sẽ giữ tối đa 10 mục và tự xóa sau 10 phút.",
            ))
            return
        }

        val nowMs = System.currentTimeMillis()
        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(if (isLandscape()) 105 else 178))
        }
        val grid = LinearLayout(context).apply { orientation = VERTICAL }

        clipboardEntries.chunked(2).forEach { pair ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                }
            }
            for (idx in 0..1) {
                val entry = pair.getOrNull(idx)
                if (entry == null) {
                    row.addView(View(context).apply {
                        layoutParams = LayoutParams(0, 1, 1f).apply {
                            if (idx == 1) leftMargin = dp(6)
                        }
                    })
                    continue
                }
                val remainMin = ((ClipboardHistoryManager.TTL_MS - (nowMs - entry.createdAtMs)).coerceAtLeast(0L) / 60_000L) + 1L
                val card = createClipboardCard(entry, remainMin).apply {
                    layoutParams = LayoutParams(0, dp(if (isLandscape()) 74 else 88), 1f).apply {
                        if (idx == 1) leftMargin = dp(6)
                    }
                }
                row.addView(card)
            }
            grid.addView(row)
        }
        scroll.addView(grid)
        clipboardBodyContainer.addView(scroll)
    }

    private fun createClipboardCard(entry: ClipboardEntry, remainMin: Long): View {
        val card = FrameLayout(context).apply {
            background = roundedDrawable(
                color = cKeyBg,
                radiusDp = 10f,
                strokeColor = if (entry.type == ClipboardEntryType.IMAGE) cAccent else Color.parseColor("#334155"),
            )
            isClickable = true
            setOnClickListener {
                performKeyHaptic(this)
                listener.onPasteClipboardEntry(entry)
            }
        }

        if (entry.type == ClipboardEntryType.IMAGE && !entry.imageFilePath.isNullOrBlank()) {
            val imgView = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                }
            }
            val filePath = entry.imageFilePath
            imgView.tag = filePath
            thumbExecutor.execute {
                val bmp = decodeThumb(filePath, maxPx = 320)
                if (bmp != null) {
                    handler.post {
                        if (imgView.tag == filePath) {
                            imgView.setImageBitmap(bmp)
                        } else {
                            bmp.recycle()
                        }
                    }
                }
            }
            card.addView(imgView)

            val badge = TextView(context).apply {
                val icon = if (entry.sourceLabel.contains("chụp", ignoreCase = true)) "📸" else "🖼"
                text = "$icon ${remainMin}p"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(5), dp(2), dp(5), dp(2))
                background = roundedDrawable(Color.parseColor("#B30F172A"), radiusDp = 6f)
            }
            card.addView(badge, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START,
            ).apply {
                leftMargin = dp(4)
                bottomMargin = dp(4)
            })
        } else {
            val body = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(dp(8), dp(7), dp(22), dp(6))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            }
            body.addView(TextView(context).apply {
                text = entry.text.orEmpty()
                setTextColor(cTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            })
            body.addView(TextView(context).apply {
                text = "còn ${remainMin}p"
                setTextColor(cTextSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            })
            card.addView(body)
        }

        val delBtn = TextView(context).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            gravity = Gravity.CENTER
            background = roundedDrawable(Color.parseColor("#AA0F172A"), radiusDp = 10f)
            setOnClickListener {
                performKeyHaptic(this)
                listener.onDeleteClipboardEntry(entry.id)
            }
        }
        card.addView(delBtn, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(3)
            rightMargin = dp(3)
        })
        return card
    }

    private fun decodeThumb(path: String, maxPx: Int): android.graphics.Bitmap? {
        return runCatching {
            val f = File(path)
            if (!f.exists()) return null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sample = 1
            while (opts.outWidth / sample > maxPx || opts.outHeight / sample > maxPx) {
                sample *= 2
            }
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }

    private fun updateInternalBoxDisplay(
        tv: CursorTextView,
        text: String,
        cursorPos: Int,
        placeholder: String,
        focused: Boolean,
    ) {
        if (text.isEmpty()) {
            tv.isShowingPlaceholder = true
            tv.text = placeholder
            tv.setTextColor(cTextSecondary)
            tv.cursorIndex = 0
        } else {
            tv.isShowingPlaceholder = false
            tv.text = text
            tv.setTextColor(cTextPrimary)
            tv.cursorIndex = cursorPos.coerceIn(0, text.length)
        }
        tv.showCursor = focused
        tv.ensureCursorVisible()
    }

    private fun makeSmallButton(label: String, bgColor: Int, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedDrawable(color = bgColor, radiusDp = 9f)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(32))
            setOnClickListener {
                performKeyHaptic(this)
                onClick()
            }
        }
    }

    private fun createMutedText(msg: String): TextView {
        return TextView(context).apply {
            text = msg
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
    }

    // ---- Higher ergonomic keyboard key grid ----

    private fun scaledRowHeightDp(baseDp: Int): Int {
        if (isLandscape()) {
            // Compact Gboard-like landscape height so games/chat remain visible above the keyboard
            return (baseDp * 72 / 100).coerceIn(33, 38)
        }
        val pct = currentSettings.keyboardHeightPercent.coerceIn(85, 135)
        return (baseDp * pct) / 100
    }

    private fun scaledKeyFontSp(): Float {
        val scale = KbtrSettingsBounds.clampKeyFontSizePercent(currentSettings.keyFontSizePercent) / 100f
        val baseSp = if (isLandscape()) {
            16.5f
        } else {
            val pct = currentSettings.keyboardHeightPercent.coerceIn(85, 135)
            (19.5f + ((pct - 100) * 0.06f)).coerceIn(17.5f, 23f)
        }
        return (baseSp * scale).coerceIn(12f, 32f)
    }

    private fun resolveKeyTypeface(): Typeface {
        return when (currentSettings.keyFontStyle) {
            KeyFontStyle.DEFAULT -> Typeface.DEFAULT
            KeyFontStyle.BOLD -> Typeface.DEFAULT_BOLD
            KeyFontStyle.SERIF -> Typeface.SERIF
            KeyFontStyle.MONOSPACE -> Typeface.MONOSPACE
        }
    }

    private fun resolveKeyBoldTypeface(): Typeface {
        return Typeface.create(resolveKeyTypeface(), Typeface.BOLD)
    }

    private fun shouldShowSeparateNumberRow(): Boolean {
        return (currentSettings.showNumberRow || (currentSettings.numberRowForPassword && isPasswordFieldFocused)) &&
            !isLandscape()
    }

    private fun keyGapHorizontalDp(): Int = effectiveTheme.keyGapDp.coerceIn(0, 6)
    private fun keyGapVerticalDp(): Int = (effectiveTheme.keyGapDp.coerceIn(0, 6) / 2).coerceAtLeast(if (effectiveTheme.keyGapDp == 0) 0 else 1)
    private fun keyVerticalInsetPx(): Int = dp(keyGapVerticalDp()) + dp(rowVerticalGapDp()) / 2
    private fun keyCornerRadiusF(): Float = effectiveTheme.keyCornerRadiusDp.coerceIn(0, 16).toFloat()
    private fun keyBorderColorOrNull(): Int? = if (effectiveTheme.showKeyBorders) cKeyBorder else null

    private fun rowVerticalGapDp(): Int {
        val gap = effectiveTheme.keyGapDp.coerceIn(0, 6)
        return if (isLandscape()) gap.coerceIn(0, 4) else (gap * 2).coerceIn(0, 8)
    }

    private fun buildKeyGridContainer() {
        oneHandedWrapper = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.BOTTOM
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
                val h = bottom - top
                if (visibility == View.VISIBLE && h > dp(120)) {
                    lastKeyGridHeightPx = h
                }
            }
        }
        keyGridContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        addView(oneHandedWrapper)
        layoutOneHandedWrapper()
    }

    private fun layoutOneHandedWrapper() {
        if (!::oneHandedWrapper.isInitialized || !::keyGridContainer.isInitialized) return
        oneHandedWrapper.removeAllViews()
        val mode = if (isLandscape()) OneHandedMode.OFF else currentSettings.oneHandedMode
        if (mode == OneHandedMode.OFF) {
            keyGridContainer.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            oneHandedWrapper.addView(keyGridContainer)
        } else {
            keyGridContainer.layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.80f)
            val gutter = buildOneHandedGutter(mode).apply {
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 0.20f)
            }
            if (mode == OneHandedMode.LEFT) {
                oneHandedWrapper.addView(keyGridContainer)
                oneHandedWrapper.addView(gutter)
            } else {
                oneHandedWrapper.addView(gutter)
                oneHandedWrapper.addView(keyGridContainer)
            }
        }
    }

    private fun buildOneHandedGutter(mode: OneHandedMode): LinearLayout {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), dp(8))

            val expandBtn = TextView(context).apply {
                text = "⤢"
                setTextColor(cTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = roundedDrawable(color = cKeyAlt, radiusDp = 12f, strokeColor = keyBorderColorOrNull())
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(48)).apply {
                    bottomMargin = dp(12)
                }
                isClickable = true
                isFocusable = false
                setOnClickListener {
                    performKeyFeedback(this)
                    listener.onSetOneHandedMode(OneHandedMode.OFF)
                }
            }

            val flipBtn = TextView(context).apply {
                text = if (mode == OneHandedMode.LEFT) "▶" else "◀"
                setTextColor(cAccentText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = roundedDrawable(color = cKeyAlt, radiusDp = 12f, strokeColor = keyBorderColorOrNull())
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(48))
                isClickable = true
                isFocusable = false
                setOnClickListener {
                    performKeyFeedback(this)
                    val flipped = if (mode == OneHandedMode.LEFT) OneHandedMode.RIGHT else OneHandedMode.LEFT
                    listener.onSetOneHandedMode(flipped)
                }
            }

            addView(expandBtn)
            addView(flipBtn)
        }
    }

    private fun rebuildKeys() {
        cancelDigitLongPress()
        dismissAllPopups()
        alphaKeyViews.clear()
        shiftKeyView = null
        shiftKeyBg = null
        lastEnterView = null
        lastEnterBg = null
        lastEnterRestingColor = cAccent
        keyGridContainer.removeAllViews()
        layoutOneHandedWrapper()
        when (currentLayer) {
            KeyboardLayer.ALPHA -> buildAlphaLayer()
            KeyboardLayer.SYMBOLS_1 -> buildSymbolsLayer(secondary = false)
            KeyboardLayer.SYMBOLS_2 -> buildSymbolsLayer(secondary = true)
            KeyboardLayer.EMOJI -> buildEmojiLayer()
        }
        updatePinyinCandidateBarVisibility()
        updateEnterKeyVisual()
    }

    private fun makeAlphaLongPressMenuProvider(
        baseChar: Char,
        showSeparateNumRow: Boolean,
    ): (() -> LongPressMenuSpec)? {
        if (!currentSettings.longPressForSymbols) return null
        val candidates = KeyGestureLogic.longPressCandidatesForKey(baseChar, showSeparateNumRow)
        if (candidates.isEmpty()) return null
        return {
            LongPressMenuSpec(
                rows = listOf(candidates.map { PopupCell(id = it, label = it) }),
                initialRow = 0,
                initialCol = 0,
                onSelected = { cell ->
                    if (cell.label.length == 1) {
                        emitCharAndMaybeReturnToAlpha(cell.label[0])
                    } else if (cell.label.isNotEmpty()) {
                        listener.onTextInsert(cell.label)
                    }
                },
            )
        }
    }

    private fun buildAlphaLayer() {
        val land = isLandscape()
        val showSeparateNumRow = shouldShowSeparateNumberRow()
        val showHints = currentSettings.swipeDownForSymbols || currentSettings.longPressForSymbols
        val letterH = scaledRowHeightDp(48)
        val numH = scaledRowHeightDp(38)
        if (showSeparateNumRow) {
            keyGridContainer.addView(makeKeyRow("1234567890", rowHeightDp = numH))
        }

        val topLetters = "qwertyuiop"
        val row1 = makeRowContainer(letterH)
        for (ch in topLetters) {
            val hint = if (showHints) KeyGestureLogic.symbolHintForKey(ch, showSeparateNumRow) else null
            row1.addView(
                makeCharKey(
                    baseChar = ch,
                    isAlpha = true,
                    longPressHint = hint,
                    longPressMenuProvider = makeAlphaLongPressMenuProvider(ch, showSeparateNumRow),
                ),
            )
        }
        keyGridContainer.addView(row1)

        // Row 2: zero side-padding dead zones — extra edge inset folded into 'a' and 'l' keys
        val midLetters = "asdfghjkl"
        val edgeInsetPx = dp(if (land) 22 else 14)
        val row2 = makeRowContainer(letterH)
        for ((idx, ch) in midLetters.withIndex()) {
            val hint = if (showHints) KeyGestureLogic.symbolHintForKey(ch, showSeparateNumRow) else null
            val isFirst = idx == 0
            val isLast = idx == midLetters.lastIndex
            row2.addView(
                makeCharKey(
                    baseChar = ch,
                    isAlpha = true,
                    longPressHint = hint,
                    weight = if (isFirst || isLast) 1.42f else 1f,
                    extraLeftInsetPx = if (isFirst) edgeInsetPx else 0,
                    extraRightInsetPx = if (isLast) edgeInsetPx else 0,
                    longPressMenuProvider = makeAlphaLongPressMenuProvider(ch, showSeparateNumRow),
                ),
            )
        }
        keyGridContainer.addView(row2)

        val row3 = makeRowContainer(letterH)
        val shiftLabel = when (currentShift) {
            ShiftState.OFF -> "⇧"
            ShiftState.ONCE -> "⬆"
            ShiftState.LOCK -> "⇪"
        }
        val shiftNormalBg = if (currentShift == ShiftState.OFF) cKeyAlt else cAccent
        val (shiftView, shiftBg) = makeSpecialKeyWithBg(shiftLabel, weight = 1.45f, bgColor = shiftNormalBg) {
            val next = when (currentShift) {
                ShiftState.OFF -> ShiftState.ONCE
                ShiftState.ONCE -> ShiftState.LOCK
                ShiftState.LOCK -> ShiftState.OFF
            }
            setShiftState(next)
            listener.onShiftStateChanged(next)
        }
        shiftKeyView = shiftView
        shiftKeyBg = shiftBg
        row3.addView(shiftView)

        val botLetters = "zxcvbnm"
        for (ch in botLetters) {
            val hint = if (showHints) KeyGestureLogic.symbolHintForKey(ch, showSeparateNumRow) else null
            row3.addView(
                makeCharKey(
                    baseChar = ch,
                    isAlpha = true,
                    longPressHint = hint,
                    longPressMenuProvider = makeAlphaLongPressMenuProvider(ch, showSeparateNumRow),
                ),
            )
        }
        row3.addView(makeBackspaceKey(weight = 1.45f))
        keyGridContainer.addView(row3)

        keyGridContainer.addView(makeBottomRow(isSymbols = false, rowHeightDp = letterH))
    }

    private fun buildSymbolsLayer(secondary: Boolean) {
        val h = scaledRowHeightDp(48)
        val r1 = if (!secondary) "1234567890" else "~`|•√π÷×¶∆"
        val r2 = if (!secondary) "@#\$_&-+()/" else "£¢€¥^°={}\\"
        val r3 = if (!secondary) "*\"':;!?" else "%©®™✓[]"

        keyGridContainer.addView(makeKeyRow(r1, rowHeightDp = h))
        keyGridContainer.addView(makeKeyRow(r2, rowHeightDp = h))

        val row3 = makeRowContainer(h)
        row3.addView(makeSpecialKey(if (!secondary) "=\\<" else "?123", weight = 1.45f, bgColor = cKeyAlt) {
            currentLayer = if (!secondary) KeyboardLayer.SYMBOLS_2 else KeyboardLayer.SYMBOLS_1
            rebuildKeys()
        })
        for (ch in r3) {
            row3.addView(makeCharKey(ch))
        }
        row3.addView(makeBackspaceKey(weight = 1.45f))
        keyGridContainer.addView(row3)

        keyGridContainer.addView(makeBottomRow(isSymbols = true, rowHeightDp = h))
    }

    private fun buildEmojiLayer() {
        val land = isLandscape()
        val metrics = EmojiSizingConfig.forLevel(currentSettings.emojiSizeLevel)
        val cellH = scaledRowHeightDp(metrics.cellHeightDp)
        val tabBarH = dp(if (land) 28 else 34)
        val scrollH = dp(if (land) 110 else 174)

        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, tabBarH).apply {
                bottomMargin = dp(4)
            }
        }
        val tabRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for (cat in EmojiCatalog.CATEGORIES) {
            val active = cat.id == selectedEmojiCategoryId
            val tabBtn = TextView(context).apply {
                text = cat.icon
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (cat.isKaomoji) 11.5f else 15.5f)
                setTextColor(if (active) Color.WHITE else cTextSecondary)
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                background = roundedDrawable(
                    color = if (active) cAccent else cKeyAlt,
                    radiusDp = 8f,
                )
                setPadding(dp(10), 0, dp(10), 0)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, tabBarH - dp(2)).apply {
                    rightMargin = dp(4)
                }
                setOnClickListener {
                    performKeyFeedback(this)
                    selectedEmojiCategoryId = cat.id
                    rebuildKeys()
                }
            }
            tabRow.addView(tabBtn)
        }
        tabScroll.addView(tabRow)
        keyGridContainer.addView(tabScroll)

        val activeCat = EmojiCatalog.CATEGORIES.firstOrNull { it.id == selectedEmojiCategoryId }
            ?: EmojiCatalog.CATEGORIES.first()
        val items = EmojiCatalog.resolveItems(activeCat.id, currentSettings.recentEmojis)
        val columns = if (activeCat.isKaomoji) 4 else metrics.columns
        val emojiTextSp = if (activeCat.isKaomoji) 11.5f else metrics.emojiTextSp

        val scroll = ScrollView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, scrollH).apply {
                bottomMargin = dp(4)
            }
        }
        val grid = LinearLayout(context).apply { orientation = VERTICAL }
        items.chunked(columns).forEach { chunk ->
            val row = makeRowContainer(if (activeCat.isKaomoji) scaledRowHeightDp(38) else cellH)
            for (i in 0 until columns) {
                val emoji = chunk.getOrNull(i)
                if (emoji == null) {
                    row.addView(View(context).apply { layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f) })
                    continue
                }
                val tv = TextView(context).apply {
                    text = emoji
                    setTextColor(cTextPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, emojiTextSp)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    background = roundedDrawable(cKeyBg, radiusDp = 8f)
                    layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                        leftMargin = dp(2)
                        rightMargin = dp(2)
                    }
                    setOnClickListener {
                        performKeyFeedback(this)
                        listener.onTextInsert(emoji)
                        listener.onEmojiUsed(emoji)
                    }
                }
                row.addView(tv)
            }
            grid.addView(row)
        }
        scroll.addView(grid)
        keyGridContainer.addView(scroll)

        val bottom = makeRowContainer(scaledRowHeightDp(46))
        bottom.addView(makeSpecialKey("ABC", weight = 1.8f, bgColor = cKeyAlt) {
            currentLayer = KeyboardLayer.ALPHA
            rebuildKeys()
        })
        bottom.addView(makeSpaceKey(weight = 4.2f))
        bottom.addView(makeBackspaceKey(weight = 1.6f))
        val (enterBtn, enterBg) = makeSpecialKeyWithBg(
            label = currentImeActionLabel,
            weight = 1.8f,
            bgColor = cAccent,
            soundFxType = AudioManager.FX_KEYPRESS_RETURN,
        ) {
            listener.onEnter()
        }
        lastEnterView = enterBtn
        lastEnterBg = enterBg
        bottom.addView(enterBtn)
        keyGridContainer.addView(bottom)
    }

    private fun makeBottomRow(isSymbols: Boolean, rowHeightDp: Int): LinearLayout {
        val row = makeRowContainer(rowHeightDp)
        val switchLabel = if (isSymbols) "ABC" else "?123"
        val showComma = currentSettings.showCommaKey
        val showPeriod = currentSettings.showPeriodKey
        val isPinyinAlpha = !isSymbols &&
            currentSettings.typingLayoutMode == TypingLayoutMode.CHINESE_PINYIN &&
            !isPasswordFieldFocused
        val extraSpaceWeight = (if (!showComma) 0.85f else 0f) + (if (!showPeriod) 0.85f else 0f)

        row.addView(makeSpecialKey(switchLabel, weight = 1.35f, bgColor = cKeyAlt) {
            currentLayer = if (isSymbols) KeyboardLayer.ALPHA else KeyboardLayer.SYMBOLS_1
            rebuildKeys()
        })
        if (showComma) {
            val commaChar = if (isPinyinAlpha) '，' else ','
            row.addView(
                makeCharKey(
                    baseChar = commaChar,
                    longPressHint = ToolbarAndCommaPolicy.longPressHintForBottomKey(commaChar, showCommaKey = true),
                    weight = 0.85f,
                    allowSwipeDown = false,
                    longPressMenuProvider = {
                        LongPressMenuSpec(
                            rows = listOf(
                                listOf(
                                    PopupCell(
                                        id = CommaPopupOption.OPEN_SETTINGS.name,
                                        label = "Cài đặt",
                                        iconKind = KeyboardVectorIcons.IconKind.SETTINGS,
                                    ),
                                    PopupCell(
                                        id = CommaPopupOption.TOGGLE_ONE_HANDED.name,
                                        label = "Một tay",
                                        iconKind = KeyboardVectorIcons.IconKind.ONE_HANDED,
                                    ),
                                ),
                            ),
                            initialRow = 0,
                            initialCol = 0,
                            onSelected = { cell ->
                                when (cell.id) {
                                    CommaPopupOption.OPEN_SETTINGS.name -> listener.onOpenSettings()
                                    CommaPopupOption.TOGGLE_ONE_HANDED.name -> {
                                        val nextMode = if (currentSettings.oneHandedMode == OneHandedMode.OFF) {
                                            OneHandedMode.RIGHT
                                        } else {
                                            OneHandedMode.OFF
                                        }
                                        listener.onSetOneHandedMode(nextMode)
                                    }
                                }
                            },
                        )
                    },
                ),
            )
        }
        row.addView(makeSpecialKey("😊", weight = 0.95f, bgColor = cKeyAlt) {
            currentLayer = KeyboardLayer.EMOJI
            rebuildKeys()
            updateToolbarState()
        })

        val spaceBtn = makeSpaceKey(weight = 4.45f + extraSpaceWeight)
        lastSpaceView = spaceBtn
        row.addView(spaceBtn)

        if (showPeriod) {
            val periodChar = if (isPinyinAlpha) '。' else '.'
            row.addView(
                makeCharKey(
                    baseChar = periodChar,
                    weight = 0.85f,
                    allowSwipeDown = false,
                    longPressMenuProvider = {
                        LongPressMenuSpec(
                            rows = KeyGestureLogic.PERIOD_QUICK_PUNCTUATION_ROWS.map { symRow ->
                                symRow.map { sym -> PopupCell(id = sym, label = sym) }
                            },
                            initialRow = 1,
                            initialCol = 6,
                            onSelected = { cell ->
                                if (cell.label.length == 1) {
                                    emitCharAndMaybeReturnToAlpha(cell.label[0])
                                } else if (cell.label.isNotEmpty()) {
                                    listener.onTextInsert(cell.label)
                                }
                            },
                        )
                    },
                ),
            )
        }
        val (enterBtn, enterBg) = makeSpecialKeyWithBg(
            label = currentImeActionLabel,
            weight = 1.55f,
            bgColor = cAccent,
            soundFxType = AudioManager.FX_KEYPRESS_RETURN,
        ) {
            listener.onEnter()
        }
        lastEnterView = enterBtn
        lastEnterBg = enterBg
        row.addView(enterBtn)
        return row
    }

    private fun makeSpaceKey(weight: Float): TextView {
        val bgDrawable = roundedDrawable(cKeyBg, radiusDp = keyCornerRadiusF(), strokeColor = keyBorderColorOrNull())
        val hGap = dp(keyGapHorizontalDp())
        val vGap = keyVerticalInsetPx()
        val insetBg = InsetDrawable(bgDrawable, hGap, vGap, hGap, vGap)
        val label = currentSettings.typingLayoutMode.spacebarLabel
        var downX = 0f
        var scrubAccum = 0f
        var scrubbing = false
        val scrubStartPx = dpF(18f)
        val scrubStepPx = dpF(14f)

        return TextView(context).apply {
            text = label
            setTextColor(cTextSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLandscape()) 11.5f else 12.5f)
            typeface = resolveKeyBoldTypeface()
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = insetBg
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
            isClickable = true
            isFocusable = false
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        flushPendingCharKey()
                        downX = event.x
                        scrubAccum = 0f
                        scrubbing = false
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        bgDrawable.setColor(cKeyPressed)
                        v.invalidate()
                        performKeyFeedback(v, AudioManager.FX_KEYPRESS_SPACEBAR)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (currentSettings.spacebarCursorControl) {
                            val dx = event.x - downX
                            if (!scrubbing && abs(dx) >= scrubStartPx) {
                                scrubbing = true
                                downX = event.x
                                scrubAccum = 0f
                            }
                            if (scrubbing) {
                                val deltaX = event.x - downX
                                downX = event.x
                                scrubAccum += deltaX
                                while (scrubAccum >= scrubStepPx) {
                                    scrubAccum -= scrubStepPx
                                    listener.onMoveCursorBy(1)
                                    performKeyHaptic(v)
                                }
                                while (scrubAccum <= -scrubStepPx) {
                                    scrubAccum += scrubStepPx
                                    listener.onMoveCursorBy(-1)
                                    performKeyHaptic(v)
                                }
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        bgDrawable.setColor(cKeyBg)
                        v.invalidate()
                        if (!scrubbing) {
                            listener.onSpace()
                        }
                        scrubbing = false
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        bgDrawable.setColor(cKeyBg)
                        v.invalidate()
                        scrubbing = false
                        true
                    }
                    else -> true
                }
            }
        }
    }

    private fun updateSpaceAndTelexLabels() {
        lastSpaceView?.text = currentSettings.typingLayoutMode.spacebarLabel
        updateToolbarState()
        updatePinyinCandidateBarVisibility()
    }

    private fun updateEnterKeyVisual() {
        val enterBtn = lastEnterView ?: return
        val bg = lastEnterBg
        if (activeInternalTarget == InternalInputTarget.DRAFT_TRANSLATE) {
            when (liveSyncState) {
                LiveSyncVisualState.TYPING_WAIT, LiveSyncVisualState.DIRTY_MANUAL, LiveSyncVisualState.ERROR -> {
                    enterBtn.text = "Dịch"
                    lastEnterRestingColor = cAccent
                    bg?.setColor(cAccent)
                }
                LiveSyncVisualState.SYNCED -> {
                    enterBtn.text = "Gửi"
                    lastEnterRestingColor = cGreen
                    bg?.setColor(cGreen)
                }
                else -> {
                    enterBtn.text = currentImeActionLabel
                    lastEnterRestingColor = cAccent
                    bg?.setColor(cAccent)
                }
            }
        } else {
            enterBtn.text = currentImeActionLabel
            lastEnterRestingColor = cAccent
            bg?.setColor(cAccent)
        }
        enterBtn.invalidate()
    }

    private fun makeRowContainer(heightDp: Int): LinearLayout {
        // Zero bottomMargin & zero side padding — spacing is folded into per-key InsetDrawable insets
        // so 100% of the key grid surface is live touch hitbox without dead trenches.
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(heightDp + rowVerticalGapDp()))
        }
    }

    private fun makeKeyRow(chars: String, rowHeightDp: Int): LinearLayout {
        val row = makeRowContainer(rowHeightDp)
        for (ch in chars) {
            row.addView(makeCharKey(ch, isAlpha = false))
        }
        return row
    }

    private fun makeCharKey(
        baseChar: Char,
        isAlpha: Boolean = false,
        longPressHint: Char? = null,
        weight: Float = 1f,
        extraLeftInsetPx: Int = 0,
        extraRightInsetPx: Int = 0,
        allowSwipeDown: Boolean = true,
        longPressMenuProvider: (() -> LongPressMenuSpec)? = null,
    ): View {
        val bgDrawable = roundedDrawable(cKeyBg, radiusDp = keyCornerRadiusF(), strokeColor = keyBorderColorOrNull())
        val hGap = dp(keyGapHorizontalDp())
        val vGap = keyVerticalInsetPx()
        val insetBg = InsetDrawable(bgDrawable, hGap + extraLeftInsetPx, vGap, hGap + extraRightInsetPx, vGap)
        val initialDisplay = if (isAlpha && currentShift != ShiftState.OFF) {
            baseChar.uppercaseChar()
        } else {
            baseChar
        }

        val labelTv = TextView(context).apply {
            text = initialDisplay.toString()
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, scaledKeyFontSp())
            typeface = resolveKeyTypeface()
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        if (isAlpha) {
            alphaKeyViews.add(labelTv to baseChar.lowercaseChar())
        }

        var hintTv: TextView? = null
        val container: View = if (longPressHint != null) {
            FrameLayout(context).apply {
                background = insetBg
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
                isClickable = true
                isFocusable = false
                addView(
                    labelTv,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
                hintTv = TextView(context).apply {
                    text = longPressHint.toString()
                    setTextColor(cTextSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLandscape()) 8.5f else 9.5f)
                    includeFontPadding = false
                    gravity = Gravity.TOP or Gravity.END
                    setPadding(0, dp(2), dp(5), 0)
                }
                addView(
                    hintTv,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        } else {
            labelTv.apply {
                background = insetBg
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
                isClickable = true
                isFocusable = false
            }
        }

        var keyCommitted = false
        var longPressMenuActive = false
        var activeMenuSpec: LongPressMenuSpec? = null
        var swipeDownTriggered = false
        var downX = 0f
        var downY = 0f
        var myLongPressRunnable: Runnable? = null
        val swipeThresholdPx = dpF(32f)

        container.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    flushPendingCharKey(exceptOwner = v)
                    keyCommitted = false
                    longPressMenuActive = false
                    activeMenuSpec = null
                    swipeDownTriggered = false
                    downX = event.x
                    downY = event.y
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    bgDrawable.setColor(cKeyPressed)
                    v.invalidate()
                    performKeyFeedback(v)

                    val displayChar = if (isAlpha && currentShift != ShiftState.OFF) {
                        baseChar.uppercaseChar()
                    } else {
                        baseChar
                    }
                    if (currentSettings.keyPopupEnabled) {
                        val rect = keyAnchorRect(v, extraLeftInsetPx, extraRightInsetPx)
                        popupRenderer.showTapPreview(
                            owner = v,
                            anchorLeft = rect.left,
                            anchorTop = rect.top,
                            anchorWidth = rect.width(),
                            anchorHeight = rect.height(),
                            label = displayChar.toString(),
                        )
                        invalidate()
                    }

                    // Register multi-touch rollover flush so rapid second-finger presses commit this key cleanly
                    pendingCharKeyOwner = v
                    pendingCharKeyFlush = {
                        if (!keyCommitted && !longPressMenuActive && !swipeDownTriggered) {
                            keyCommitted = true
                            myLongPressRunnable?.let {
                                handler.removeCallbacks(it)
                                if (activeLongPressRunnable === it) activeLongPressRunnable = null
                            }
                            myLongPressRunnable = null
                            popupRenderer.dismissTapPreview(v)
                            hintTv?.setTextColor(cTextSecondary)
                            bgDrawable.setColor(cKeyBg)
                            v.invalidate()
                            invalidate()
                            val emitChar = if (isAlpha && currentShift != ShiftState.OFF) {
                                baseChar.uppercaseChar()
                            } else {
                                baseChar
                            }
                            emitCharAndMaybeReturnToAlpha(emitChar)
                        }
                    }

                    if (longPressMenuProvider != null) {
                        cancelDigitLongPress()
                        val delayMs = KbtrSettingsBounds.clampLongPressDelayMs(currentSettings.longPressDelayMs).toLong()
                        val r = Runnable {
                            if (keyCommitted || swipeDownTriggered) return@Runnable
                            if (pendingCharKeyOwner === v) clearPendingCharKey()
                            val spec = longPressMenuProvider()
                            activeMenuSpec = spec
                            longPressMenuActive = true
                            performKeyHaptic(v)
                            hintTv?.setTextColor(cAccentText)
                            val rect = keyAnchorRect(v, extraLeftInsetPx, extraRightInsetPx)
                            popupRenderer.showLongPressMenu(
                                owner = v,
                                anchorLeft = rect.left,
                                anchorTop = rect.top,
                                anchorWidth = rect.width(),
                                anchorHeight = rect.height(),
                                containerWidth = width.toFloat(),
                                rows = spec.rows,
                                initialRow = spec.initialRow,
                                initialCol = spec.initialCol,
                            )
                            invalidate()
                        }
                        myLongPressRunnable = r
                        activeLongPressRunnable = r
                        handler.postDelayed(r, delayMs)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (longPressMenuActive) {
                        val origin = originInSelf(v)
                        popupRenderer.updateLongPressFinger(origin.x + event.x, origin.y + event.y)
                        if (popupRenderer.selectionChangedOnLastMove) {
                            performKeyHaptic(v)
                        }
                        invalidate()
                    } else if (!keyCommitted &&
                        allowSwipeDown &&
                        currentSettings.swipeDownForSymbols &&
                        longPressHint != null &&
                        !swipeDownTriggered
                    ) {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        if (KeyGestureLogic.isSwipeDownTriggered(dx, dy, swipeThresholdPx)) {
                            swipeDownTriggered = true
                            if (pendingCharKeyOwner === v) clearPendingCharKey()
                            myLongPressRunnable?.let {
                                handler.removeCallbacks(it)
                                if (activeLongPressRunnable === it) activeLongPressRunnable = null
                            }
                            myLongPressRunnable = null
                            hintTv?.setTextColor(cAccentText)
                            if (currentSettings.keyPopupEnabled) {
                                popupRenderer.updateTapPreviewLabel(v, longPressHint.toString())
                                invalidate()
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    myLongPressRunnable?.let {
                        handler.removeCallbacks(it)
                        if (activeLongPressRunnable === it) activeLongPressRunnable = null
                    }
                    myLongPressRunnable = null
                    if (pendingCharKeyOwner === v) clearPendingCharKey()
                    hintTv?.setTextColor(cTextSecondary)
                    bgDrawable.setColor(cKeyBg)
                    v.invalidate()
                    if (longPressMenuActive) {
                        val selected = popupRenderer.finishLongPressMenu()
                        val spec = activeMenuSpec
                        longPressMenuActive = false
                        activeMenuSpec = null
                        keyCommitted = true
                        invalidate()
                        if (selected != null && spec != null) {
                            spec.onSelected(selected)
                        }
                    } else {
                        popupRenderer.dismissTapPreview(v)
                        invalidate()
                        if (!keyCommitted) {
                            keyCommitted = true
                            if (swipeDownTriggered && allowSwipeDown && longPressHint != null) {
                                emitCharAndMaybeReturnToAlpha(longPressHint)
                            } else {
                                val emitChar = if (isAlpha && currentShift != ShiftState.OFF) {
                                    baseChar.uppercaseChar()
                                } else {
                                    baseChar
                                }
                                emitCharAndMaybeReturnToAlpha(emitChar)
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    myLongPressRunnable?.let {
                        handler.removeCallbacks(it)
                        if (activeLongPressRunnable === it) activeLongPressRunnable = null
                    }
                    myLongPressRunnable = null
                    if (pendingCharKeyOwner === v) clearPendingCharKey()
                    if (longPressMenuActive) {
                        popupRenderer.finishLongPressMenu()
                        longPressMenuActive = false
                        activeMenuSpec = null
                    } else {
                        popupRenderer.dismissTapPreview(v)
                    }
                    keyCommitted = true
                    hintTv?.setTextColor(cTextSecondary)
                    bgDrawable.setColor(cKeyBg)
                    v.invalidate()
                    invalidate()
                    true
                }
                else -> true
            }
        }
        return container
    }

    private fun emitCharAndMaybeReturnToAlpha(emitChar: Char) {
        listener.onCharKey(emitChar)
        val isSymbolsLayer = currentLayer == KeyboardLayer.SYMBOLS_1 || currentLayer == KeyboardLayer.SYMBOLS_2
        if (InputShortcutHelper.shouldAutoReturnToAlphaAfterChar(
                ch = emitChar,
                isSymbolsLayer = isSymbolsLayer,
                enabled = currentSettings.autoReturnAfterApostrophe,
            )
        ) {
            currentLayer = KeyboardLayer.ALPHA
            rebuildKeys()
        }
    }

    private fun makeSpecialKey(
        label: String,
        weight: Float,
        bgColor: Int,
        textSizeSp: Float = 14.5f,
        textColor: Int = cTextPrimary,
        soundFxType: Int = AudioManager.FX_KEYPRESS_STANDARD,
        onClick: () -> Unit,
    ): TextView {
        return makeSpecialKeyWithBg(label, weight, bgColor, textSizeSp, textColor, soundFxType, onClick).first
    }

    private fun makeSpecialKeyWithBg(
        label: String,
        weight: Float,
        bgColor: Int,
        textSizeSp: Float = 14.5f,
        textColor: Int = cTextPrimary,
        soundFxType: Int = AudioManager.FX_KEYPRESS_STANDARD,
        onClick: () -> Unit,
    ): Pair<TextView, GradientDrawable> {
        val isAccentKey = bgColor == cAccent
        val bgDrawable = roundedDrawable(
            color = bgColor,
            radiusDp = keyCornerRadiusF(),
            strokeColor = if (isAccentKey) null else keyBorderColorOrNull(),
        )
        val hGap = dp(keyGapHorizontalDp())
        val vGap = keyVerticalInsetPx()
        val insetBg = InsetDrawable(bgDrawable, hGap, vGap, hGap, vGap)
        val tv = TextView(context).apply {
            text = label
            setTextColor(if (isAccentKey) Color.WHITE else textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLandscape()) (textSizeSp - 1.5f).coerceAtLeast(11f) else textSizeSp)
            typeface = resolveKeyBoldTypeface()
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = insetBg
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
            isClickable = true
            isFocusable = false
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        flushPendingCharKey()
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        bgDrawable.setColor(cKeyPressed)
                        v.invalidate()
                        performKeyFeedback(v, soundFxType)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> true
                    MotionEvent.ACTION_UP -> {
                        val restBg = when {
                            v === shiftKeyView -> if (currentShift != ShiftState.OFF) cAccent else cKeyAlt
                            v === lastEnterView -> lastEnterRestingColor
                            else -> bgColor
                        }
                        bgDrawable.setColor(restBg)
                        v.invalidate()
                        onClick()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        val restBg = when {
                            v === shiftKeyView -> if (currentShift != ShiftState.OFF) cAccent else cKeyAlt
                            v === lastEnterView -> lastEnterRestingColor
                            else -> bgColor
                        }
                        bgDrawable.setColor(restBg)
                        v.invalidate()
                        true
                    }
                    else -> true
                }
            }
        }
        return tv to bgDrawable
    }

    private fun makeBackspaceKey(weight: Float): TextView {
        val bgDrawable = roundedDrawable(cKeyAlt, radiusDp = keyCornerRadiusF(), strokeColor = keyBorderColorOrNull())
        val hGap = dp(keyGapHorizontalDp())
        val vGap = keyVerticalInsetPx()
        val insetBg = InsetDrawable(bgDrawable, hGap, vGap, hGap, vGap)
        var downX = 0f
        var lastWordDeleteX = 0f
        var wordSwipeDeleting = false
        val startThresholdPx = dpF(24f)
        val repeatStepPx = dpF(28f)

        return TextView(context).apply {
            text = "⌫"
            setTextColor(cTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLandscape()) 15.5f else 18f)
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = insetBg
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
            isClickable = true
            isFocusable = false
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        flushPendingCharKey()
                        downX = event.x
                        lastWordDeleteX = event.x
                        wordSwipeDeleting = false
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        bgDrawable.setColor(cKeyPressed)
                        v.invalidate()
                        performKeyFeedback(v, AudioManager.FX_KEYPRESS_DELETE)
                        listener.onBackspace()
                        startBackspaceRepeat()
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (currentSettings.swipeBackspaceDeleteWord) {
                            if (!wordSwipeDeleting) {
                                val dx = event.x - downX
                                if (dx <= -startThresholdPx) {
                                    wordSwipeDeleting = true
                                    lastWordDeleteX = event.x
                                    stopBackspaceRepeat()
                                    listener.onDeleteWord()
                                    performKeyHaptic(v)
                                }
                            } else {
                                while (lastWordDeleteX - event.x >= repeatStepPx) {
                                    lastWordDeleteX -= repeatStepPx
                                    listener.onDeleteWord()
                                    performKeyHaptic(v)
                                }
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        bgDrawable.setColor(cKeyAlt)
                        v.invalidate()
                        stopBackspaceRepeat()
                        wordSwipeDeleting = false
                        true
                    }
                    else -> true
                }
            }
        }
    }

    // ---- Zero-IPC In-Window Canvas Popups & Drag Overlay ----

    private fun originInSelf(view: View): PointF {
        val rect = Rect(0, 0, view.width, view.height)
        return try {
            offsetDescendantRectToMyCoords(view, rect)
            PointF(rect.left.toFloat(), rect.top.toFloat())
        } catch (_: IllegalArgumentException) {
            var x = 0f
            var y = 0f
            var curr: View? = view
            while (curr != null && curr !== this) {
                x += curr.left - curr.scrollX
                y += curr.top - curr.scrollY
                curr = curr.parent as? View
            }
            PointF(x, y)
        }
    }

    private fun keyAnchorRect(
        view: View,
        extraLeftInsetPx: Int = 0,
        extraRightInsetPx: Int = 0,
    ): RectF {
        val origin = originInSelf(view)
        val hGap = dp(keyGapHorizontalDp()).toFloat()
        val vGap = keyVerticalInsetPx().toFloat()
        val left = origin.x + hGap + extraLeftInsetPx
        val top = origin.y + vGap
        val right = (origin.x + view.width - hGap - extraRightInsetPx).coerceAtLeast(left + 1f)
        val bottom = (origin.y + view.height - vGap).coerceAtLeast(top + 1f)
        return RectF(left, top, right, bottom)
    }

    private fun flushPendingCharKey(exceptOwner: View? = null) {
        val owner = pendingCharKeyOwner
        val flush = pendingCharKeyFlush
        if (owner == null || flush == null || owner === exceptOwner) return
        clearPendingCharKey()
        flush()
    }

    private fun clearPendingCharKey() {
        pendingCharKeyOwner = null
        pendingCharKeyFlush = null
    }

    private fun dismissAllPopups() {
        clearPendingCharKey()
        popupRenderer.dismissAll()
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        popupRenderer.draw(
            canvas = canvas,
            cardBgColor = ColorUtils.setAlphaComponent(cKeyPressed, 255),
            borderColor = cKeyBorder,
            accentColor = cAccent,
            textColor = cTextPrimary,
            typeface = resolveKeyBoldTypeface(),
        )
        drawToolDragOverlay(canvas)
    }

    private fun drawToolDragOverlay(canvas: Canvas) {
        if (!toolDragActive) return
        val barBottom = if (::toolbarBar.isInitialized) originInSelf(toolbarBar).y + toolbarBar.height else 0f

        for ((idx, slot) in toolbarSlotViews.withIndex()) {
            val o = originInSelf(slot.container)
            val rect = RectF(o.x, o.y, o.x + slot.container.width, o.y + slot.container.height)
            val hovered = idx == toolDragHoverSlot
            dragPaint.style = Paint.Style.FILL
            dragPaint.pathEffect = null
            dragPaint.color = ColorUtils.setAlphaComponent(cAccent, if (hovered) 140 else 44)
            canvas.drawRoundRect(rect, dpF(16f), dpF(16f), dragPaint)
            dragPaint.style = Paint.Style.STROKE
            dragPaint.strokeWidth = dpF(1.5f)
            dragPaint.pathEffect = dragDashEffect
            dragPaint.color = if (hovered) cAccent else cAccentText
            canvas.drawRoundRect(rect, dpF(16f), dpF(16f), dragPaint)
        }
        dragPaint.pathEffect = null

        if (toolDragFromSlot >= 0) {
            val zone = RectF(dpF(10f), barBottom + dpF(4f), width - dpF(10f), barBottom + dpF(32f))
            val hot = toolDragY > barBottom + dpF(10f)
            dragPaint.style = Paint.Style.FILL
            dragPaint.color = ColorUtils.setAlphaComponent(cRed, if (hot) 195 else 95)
            canvas.drawRoundRect(zone, dpF(10f), dpF(10f), dragPaint)
            dragTextPaint.color = Color.WHITE
            dragTextPaint.textSize = dpF(12f)
            canvas.drawText("Kéo xuống đây để bỏ ghim", zone.centerX(), zone.centerY() + dpF(4f), dragTextPaint)
        }

        val gx = toolDragX.coerceIn(dpF(24f), (width - dpF(24f)).coerceAtLeast(dpF(24f)))
        val gy = (toolDragY - dpF(34f)).coerceAtLeast(dpF(24f))
        dragPaint.style = Paint.Style.FILL
        dragPaint.color = ColorUtils.setAlphaComponent(cAccent, 238)
        canvas.drawCircle(gx, gy, dpF(24f), dragPaint)
        val icon = toolDragIcon
        if (icon != null) {
            val half = dp(12)
            icon.setBounds((gx - half).toInt(), (gy - half).toInt(), (gx + half).toInt(), (gy + half).toInt())
            icon.draw(canvas)
        }
    }

    private fun cancelDigitLongPress() {
        activeLongPressRunnable?.let { handler.removeCallbacks(it) }
        activeLongPressRunnable = null
    }

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        val r = object : Runnable {
            override fun run() {
                listener.onBackspace()
                handler.postDelayed(this, 55L)
            }
        }
        repeatRunnable = r
        handler.postDelayed(r, 340L)
    }

    private fun stopBackspaceRepeat() {
        repeatRunnable?.let { handler.removeCallbacks(it) }
        repeatRunnable = null
    }

    private fun performKeyFeedback(view: View, fxType: Int = AudioManager.FX_KEYPRESS_STANDARD) {
        performKeyHaptic(view)
        performKeySound(fxType)
    }

    private fun performKeySound(fxType: Int = AudioManager.FX_KEYPRESS_STANDARD) {
        if (!currentSettings.keypressSoundEnabled) return
        val am = audioManager ?: return
        val volPct = currentSettings.keypressSoundVolumePercent
        if (volPct < 0) {
            am.playSoundEffect(fxType)
        } else {
            val vol = volPct.coerceIn(0, 100) / 100f
            if (vol > 0f) {
                am.playSoundEffect(fxType, vol)
            }
        }
    }

    private fun performKeyHaptic(view: View) {
        if (!currentSettings.hapticEnabled) return
        val strength = currentSettings.hapticStrengthPercent
        if (strength == 0) return
        if (strength < 0) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            return
        }
        val vib = vibrator
        if (vib != null && vib.hasVibrator()) {
            if (vib.hasAmplitudeControl()) {
                val clamped = strength.coerceIn(1, 100)
                val amplitude = ((clamped * 255) / 100).coerceIn(1, 255)
                val durationMs = 8L + (clamped * 18L) / 100L
                vib.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
            } else {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    private fun roundedDrawable(
        color: Int,
        radiusDp: Float,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1,
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dpF(radiusDp)
            if (strokeColor != null) {
                setStroke(dp(strokeWidthDp), strokeColor)
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun dpF(value: Float): Float = value * resources.displayMetrics.density

    override fun onDetachedFromWindow() {
        cancelDigitLongPress()
        cancelToolDrag()
        stopTextEditRepeat()
        dismissAllPopups()
        globeLongPressRunnable?.let { handler.removeCallbacks(it) }
        globeLongPressRunnable = null
        stopBackspaceRepeat()
        super.onDetachedFromWindow()
    }
}
