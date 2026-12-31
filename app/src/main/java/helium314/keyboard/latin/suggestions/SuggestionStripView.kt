/*
 * Copyright (C) 2011 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */
package helium314.keyboard.latin.suggestions

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.GestureDetector
import android.view.GestureDetector.SimpleOnGestureListener
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.View.OnLongClickListener
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageButton
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.latin.ai.SuggestionStripArbiter
import helium314.keyboard.latin.utils.getCustomKeyCode
import helium314.keyboard.latin.utils.getCustomLongpressKeyCode
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.R
import helium314.keyboard.latin.SuggestedWords
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.define.DebugFlags
import helium314.keyboard.latin.settings.DebugSettings
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.ToolbarMode
import helium314.keyboard.latin.utils.addPinnedKey
import helium314.keyboard.latin.utils.createToolbarKey
import helium314.keyboard.latin.utils.dpToPx
import helium314.keyboard.latin.utils.getEnabledToolbarKeys
import helium314.keyboard.latin.utils.getPinnedToolbarKeys
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.removeFirst
import helium314.keyboard.latin.utils.removePinnedKey
import helium314.keyboard.latin.utils.setToolbarButtonsActivatedStateOnPrefChange
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.min
import androidx.core.view.isGone
import helium314.keyboard.latin.utils.onClickToolbarKey
import helium314.keyboard.latin.utils.onLongClickToolbarKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SuppressLint("InflateParams")
class SuggestionStripView(context: Context, attrs: AttributeSet?, defStyle: Int) :
    RelativeLayout(context, attrs, defStyle), View.OnClickListener, OnLongClickListener, OnSharedPreferenceChangeListener {

    /** Construct a [SuggestionStripView] for showing suggestions to be picked by the user. */
    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, R.attr.suggestionStripViewStyle)

    interface Listener {
        fun pickSuggestionManually(word: SuggestedWordInfo?)
        fun onCodeInput(primaryCode: Int, x: Int, y: Int, isKeyRepeat: Boolean)
        fun removeSuggestion(word: String?)
        fun removeExternalSuggestions()
        fun onSwipeDownOnToolbar()
        fun onAiAction(action: String)
    }

    private val moreSuggestionsContainer: View
    private val wordViews = ArrayList<TextView>()
    private val debugInfoViews = ArrayList<TextView>()
    private val dividerViews = ArrayList<View>()
    private val stripArbiter = SuggestionStripArbiter()
    private var normalExternal: View? = null
    private var normalExternalClose = false
    private var stickerSlot: TextView? = null
    private var stickerOriginalText: CharSequence? = null
    private var stickerOriginalEnabled = true
    private var stickerOriginalDescription: CharSequence? = null
    private var pendingRtl = false
    val isAiActive get() = stripArbiter.active()

    init {
        val inflater = LayoutInflater.from(context)
        inflater.inflate(R.layout.suggestions_strip, this)
        moreSuggestionsContainer = inflater.inflate(R.layout.more_suggestions, null)

        val colors = Settings.getValues().mColors
        setBackgroundColor(Color.TRANSPARENT)
        repeat(SuggestedWords.MAX_SUGGESTIONS) {
            val word = TextView(context, null, R.attr.suggestionWordStyle)
            word.contentDescription = resources.getString(R.string.spoken_empty_suggestion)
            word.setOnClickListener(this)
            word.setOnLongClickListener(this)
            word.setBackgroundColor(Color.TRANSPARENT)
            wordViews.add(word)
            val divider = inflater.inflate(R.layout.suggestion_divider, null)
            if (divider is android.widget.ImageView) {
                divider.setColorFilter(colors.get(ColorType.TOOL_BAR_KEY))
                divider.alpha = .18f
                divider.scaleY = .74f
            }
            dividerViews.add(divider)
            val info = TextView(context, null, R.attr.suggestionWordStyle)
            info.setTextColor(colors.get(ColorType.KEY_TEXT))
            info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, DEBUG_INFO_TEXT_SIZE_IN_DIP)
            debugInfoViews.add(info)
        }

        DEBUG_SUGGESTIONS = context.prefs().getBoolean(DebugSettings.PREF_SHOW_SUGGESTION_INFOS, Defaults.PREF_SHOW_SUGGESTION_INFOS)
    }

    // toolbar views, drawables and setup
    private val toolbar: ViewGroup = findViewById(R.id.toolbar)
    private val toolbarContainer: View = findViewById(R.id.toolbar_container)
    private val pinnedKeys: ViewGroup = findViewById(R.id.pinned_keys)
    private val suggestionsStrip: ViewGroup = findViewById(R.id.suggestions_strip)
    private val toolbarExpandKey = findViewById<ImageButton>(R.id.suggestions_strip_toolbar_key)
    private val incognitoIcon = KeyboardIconsSet.instance.getNewDrawable(ToolbarKey.INCOGNITO.name, context)
    private val toolbarArrowIcon = KeyboardIconsSet.instance.getNewDrawable(KeyboardIconsSet.NAME_TOOLBAR_KEY, context)
    private val defaultToolbarBackground: Drawable = toolbarExpandKey.background
    private val enabledToolKeyBackground = GradientDrawable()
    private var direction = 1 // 1 if LTR, -1 if RTL

    private val toolbarKeyLayoutParams = LinearLayout.LayoutParams(
        resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_edge_key_width),
        LinearLayout.LayoutParams.MATCH_PARENT
    )

    init {
        val colors = Settings.getValues().mColors

        // expand key
        // weird way of setting size (default is config_suggestions_strip_edge_key_width)
        // but better not change it or people will complain
        val toolbarHeight = min(toolbarExpandKey.layoutParams.height, resources.getDimension(R.dimen.config_suggestions_strip_height).toInt())
        toolbarExpandKey.layoutParams.height = toolbarHeight
        toolbarExpandKey.layoutParams.width = toolbarHeight // we want it square
        colors.setBackground(toolbarExpandKey, ColorType.STRIP_BACKGROUND) // necessary because background is re-used for defaultToolbarBackground
        tintExpandButton(toolbarExpandKey, colors)
        toolbarExpandKey.background.alpha = 0

        // background indicator for pinned keys
        val color = colors.get(ColorType.TOOL_BAR_KEY_ENABLED_BACKGROUND) or -0x1000000 // ignore alpha (in Java this is more readable 0xFF000000)
        enabledToolKeyBackground.colors = intArrayOf(color, Color.TRANSPARENT)
        enabledToolKeyBackground.gradientType = GradientDrawable.RADIAL_GRADIENT
        enabledToolKeyBackground.gradientRadius = resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_height) / 2.1f

        val mToolbarMode = if (isGone) ToolbarMode.HIDDEN else Settings.getValues().mToolbarMode
        if (mToolbarMode == ToolbarMode.TOOLBAR_KEYS) {
            setToolbarVisibility(true)
        }

        // toolbar keys setup (no need to hide them any more when locked, because then suggestion strip is gone anyway
        for (key in getEnabledToolbarKeys(context.prefs())) {
            val button = createToolbarKey(context, key)
            button.layoutParams = toolbarKeyLayoutParams
            setupKey(button, colors)
            toolbar.addView(button)
        }
        // Dedicated media entry; it does not depend on the AI enable switch or alter letter keys.
        val gifButton = TextView(context, null, R.attr.suggestionWordStyle).apply {
            text = "GIF"
            contentDescription = "GIF y stickers"
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(colors.get(ColorType.TOOL_BAR_KEY))
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(toolbarKeyLayoutParams.width,
                LinearLayout.LayoutParams.MATCH_PARENT).apply { weight = 1f }
            setOnClickListener { listener.onAiAction("GIF") }
        }
        toolbar.addView(gifButton)
        for (pinnedKey in getPinnedToolbarKeys(context.prefs())) {
            val button = createToolbarKey(context, pinnedKey)
            button.layoutParams = toolbarKeyLayoutParams
            if (pinnedKey == ToolbarKey.CLIPBOARD && usesAiAccess(true)) {
                button.setImageResource(R.drawable.ic_ai_sparkles)
                button.contentDescription = "Asistente IA (mantener para portapapeles)"
            }
            setupKey(button, colors)
            pinnedKeys.addView(button)
            val pinnedKeyInToolbar = toolbar.findViewWithTag<View>(pinnedKey)
            if (pinnedKeyInToolbar != null && Settings.getValues().mQuickPinToolbarKeys)
                pinnedKeyInToolbar.background = enabledToolKeyBackground
        }
        toolbarContainer.doOnNextLayout {
            // set min with of the toolbar so the weight of the toolbar keys actually does something
            // todo: results in requestLayout() improperly called by android.widget.LinearLayout during layout: running second layout pass
            toolbar.minimumWidth = toolbarContainer.width
        }

        updateKeys()
    }

    private lateinit var listener: Listener
    private var suggestedWords = SuggestedWords.getEmptyInstance()
    private var startIndexOfMoreSuggestions = 0
    private var isExternalSuggestionVisible = false // Required to disable the more suggestions if other suggestions are visible
    private val layoutHelper = SuggestionStripLayoutHelper(context, attrs, defStyle, wordViews, dividerViews, debugInfoViews)
    private val moreSuggestionsView = moreSuggestionsContainer.findViewById<MoreSuggestionsView>(R.id.more_suggestions_view).apply {
        val slidingListener = object : SimpleOnGestureListener() {
            override fun onScroll(down: MotionEvent?, me: MotionEvent, deltaX: Float, deltaY: Float): Boolean {
                if (down == null) return false
                val dy = me.y - down.y
                val dx = me.x - down.x

                if (Settings.getValues().mToolbarSwipeDownToHide && dy > 50.dpToPx(resources) && abs(dy) > abs(dx)) {
                    listener.onSwipeDownOnToolbar()
                    return true
                }

                return if (!isExternalSuggestionVisible && toolbarContainer.visibility != VISIBLE && deltaY > 0 && dy < (-10).dpToPx(resources)) showMoreSuggestions()
                else false
            }
        }
        gestureDetector = GestureDetector(context, slidingListener)
    }

    // public stuff

    val isShowingMoreSuggestionPanel get() = moreSuggestionsView.isShowingInParent

    /** A connection back to the input method. */
    fun setListener(newListener: Listener, inputView: View) {
        listener = newListener
        moreSuggestionsView.listener = newListener
        moreSuggestionsView.mainKeyboardView = inputView.findViewById(R.id.keyboard_view)
    }

    fun setRtl(isRtlLanguage: Boolean) {
        val newLayoutDirection: Int
        if (!Settings.getValues().mVarToolbarDirection)
            newLayoutDirection = LAYOUT_DIRECTION_LOCALE
        else {
            newLayoutDirection = if (isRtlLanguage) LAYOUT_DIRECTION_RTL else LAYOUT_DIRECTION_LTR
            direction = if (isRtlLanguage) -1 else 1
            toolbarExpandKey.scaleX = (if (toolbarContainer.visibility != VISIBLE) 1f else -1f) * direction
        }
        layoutDirection = newLayoutDirection
        suggestionsStrip.layoutDirection = newLayoutDirection
    }

    fun setToolbarVisibility(toolbarVisible: Boolean) {
        if (stripArbiter.active() && toolbarVisible) return
        pinnedKeys.isVisible = !toolbarVisible
        suggestionsStrip.isVisible = !toolbarVisible
        toolbarContainer.isVisible = toolbarVisible

        if (DEBUG_SUGGESTIONS) {
            for (view in debugInfoViews) {
                view.visibility = suggestionsStrip.visibility
            }
        }

        toolbarExpandKey.scaleX = (if (toolbarVisible) -1f else 1f) * direction
    }

    fun setSuggestions(suggestions: SuggestedWords, isRtlLanguage: Boolean) {
        val displaySuggestions = suggestions.withVisibleEmoji()
        stripArbiter.rememberPredictions(displaySuggestions)
        pendingRtl = isRtlLanguage
        normalExternal = null
        if (stripArbiter.active()) return
        clear()
        setRtl(isRtlLanguage)
        suggestedWords = displaySuggestions
        startIndexOfMoreSuggestions = layoutHelper.layoutAndReturnStartIndexOfMoreSuggestions(
            context, suggestedWords, suggestionsStrip, this
        )
        isExternalSuggestionVisible = false
        updateKeys()
    }

    /** Reuses a physical rightmost native word slot; view count, weights and colors stay native. */
    fun canShowTextStickerSuggestion(): Boolean = !stripArbiter.active() && !isExternalSuggestionVisible &&
        !toolbarContainer.isVisible && suggestionsStrip.isVisible && !isShowingMoreSuggestionPanel &&
        textStickerTarget() != null

    private fun textStickerTarget(): TextView? {
        val words = (0 until suggestionsStrip.childCount)
            .map { suggestionsStrip.getChildAt(it) }.filterIsInstance<TextView>()
        if (words.size < 3) return null
        val target = if (suggestionsStrip.layoutDirection == LAYOUT_DIRECTION_RTL) words.first() else words.last()
        // Native emoji suggestions occupy this slot. Keep their original text and tap action.
        val index = target.tag as? Int
        if (index != null && index in 0 until suggestedWords.size() && suggestedWords.getInfo(index).isEmoji)
            return null
        return target
    }

    fun showTextStickerSuggestion(bitmap: android.graphics.Bitmap, send: Runnable, save: Runnable): Boolean {
        if (!canShowTextStickerSuggestion() || bitmap.isRecycled) return false
        clearTextStickerSuggestion()
        val target = textStickerTarget() ?: return false
        stickerSlot = target
        stickerOriginalText = target.text
        stickerOriginalEnabled = target.isEnabled
        target.isEnabled = true
        stickerOriginalDescription = target.contentDescription
        val side = min(28.dpToPx(resources), resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_height) - 4.dpToPx(resources))
        val drawable = android.graphics.drawable.BitmapDrawable(resources, bitmap)
        drawable.setBounds(0, 0, side.coerceAtLeast(1), side.coerceAtLeast(1))
        target.text = android.text.SpannableString("\uFFFC").apply {
            setSpan(android.text.style.ImageSpan(drawable, android.text.style.ImageSpan.ALIGN_BASELINE), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        target.contentDescription = "Enviar sticker de texto; mantener pulsado para guardar"
        target.setOnClickListener { send.run() }
        target.setOnLongClickListener { save.run(); true }
        return true
    }

    fun clearTextStickerSuggestion() {
        stickerSlot?.let { target ->
            target.text = stickerOriginalText
            target.isEnabled = stickerOriginalEnabled
            target.contentDescription = stickerOriginalDescription
            target.setOnClickListener(this)
            target.setOnLongClickListener(this)
        }
        stickerSlot = null
        stickerOriginalText = null
        stickerOriginalDescription = null
    }

    fun setExternalSuggestionView(view: View?, addCloseButton: Boolean) {
        normalExternal = view
        normalExternalClose = addCloseButton
        if (!stripArbiter.active()) renderExternalSuggestionView(view, addCloseButton)
    }

    private fun renderExternalSuggestionView(view: View?, addCloseButton: Boolean) {
        (view?.parent as? ViewGroup)?.removeView(view)
        clear()
        isExternalSuggestionVisible = true

        if (addCloseButton) {
            val wrapper = LinearLayout(context)
            suggestionsStrip.doOnNextLayout {
                wrapper.layoutParams = LinearLayout.LayoutParams(suggestionsStrip.width - 30.dpToPx(resources), LayoutParams.MATCH_PARENT)
            }
            wrapper.addView(view)
            suggestionsStrip.addView(wrapper)

            val closeButton = createToolbarKey(context, ToolbarKey.CLOSE_HISTORY)
            closeButton.layoutParams = toolbarKeyLayoutParams
            setupKey(closeButton, Settings.getValues().mColors)
            closeButton.setOnClickListener {
                listener.removeExternalSuggestions()
            }
            suggestionsStrip.addView(closeButton)
        } else {
            suggestionsStrip.addView(view)
        }

        if (Settings.getValues().mAutoHideToolbar) setToolbarVisibility(false)
    }

    /** AI content reuses the existing suggestion strip without changing keyboard geometry. */
    private class Spectrum(context: Context) : View(context) {
        private val levels = FloatArray(22)
        private val target = FloatArray(22)
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = helium314.keyboard.latin.ai.AiMenuTheme.resolveKeyboard(context).onSurface
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
        fun update(values: FloatArray) {
            values.copyInto(target)
            postInvalidateOnAnimation()
        }
        override fun onDraw(canvas: android.graphics.Canvas) {
            val step = width.toFloat() / levels.size
            paint.strokeWidth = step * .55f
            val mid = height / 2f
            var moving = false
            for (i in levels.indices) {
                val change = target[i] - levels[i]
                levels[i] += change * (if (change > 0) .5f else .22f)
                moving = moving || kotlin.math.abs(change) > .01f
                val x = (i + .5f) * step
                val h = mid * (.03f + .82f * levels[i])
                canvas.drawLine(x, mid - h, x, mid + h, paint)
            }
            if (moving) postInvalidateOnAnimation()
        }
    }
    private var spectrum: Spectrum? = null
    fun updateVoiceSpectrum(levels: FloatArray) { spectrum?.update(levels) }
    fun showVoiceSpectrum() {
        setAiChoices(arrayOf("Escuchando…"))
        val row = (suggestionsStrip.getChildAt(0) as? HorizontalScrollView)?.getChildAt(0) as? LinearLayout ?: return
        spectrum = Spectrum(context).also { row.addView(it, LinearLayout.LayoutParams(
            (128 * resources.displayMetrics.density).toInt(), LinearLayout.LayoutParams.MATCH_PARENT)) }
    }

    fun setAiChoices(choices: Array<String>) {
        spectrum = null
        if (!stripArbiter.active() && stripArbiter.latestPredictions() == null) stripArbiter.rememberPredictions(suggestedWords)
        stripArbiter.enter(toolbarContainer.isVisible)
        val horizontal = HorizontalScrollView(context)
        horizontal.isHorizontalScrollBarEnabled = false
        val container = LinearLayout(context)
        container.orientation = LinearLayout.HORIZONTAL
        val pad = (8 * resources.displayMetrics.density).toInt()
        val aiTheme = helium314.keyboard.latin.ai.AiMenuTheme.resolveKeyboard(context)
        horizontal.setBackgroundColor(aiTheme.surface)
        container.setBackgroundColor(aiTheme.surface)
        for (choice in choices) {
            val item = com.google.android.material.button.MaterialButton(helium314.keyboard.latin.ai.AiMenuTheme.expressiveContext(context))
            item.minHeight = 0
            item.minimumHeight = 0
            item.insetTop = 0
            item.insetBottom = 0
            item.text = choice
            aiTheme.styleChoice(item)
            item.gravity = android.view.Gravity.CENTER
            item.isSingleLine = true
            item.setPadding(pad, 0, pad, 0)
            item.setOnClickListener { listener.onAiAction(choice) }
            container.addView(item, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
        }
        horizontal.addView(container)
        renderExternalSuggestionView(horizontal, false)
        setToolbarVisibility(false)
    }

    fun closeAiChoices() {
        spectrum = null
        if (!stripArbiter.active()) return
        val restoreToolbar = stripArbiter.restoreToolbarVisible()
        val external = normalExternal
        val externalClose = normalExternalClose
        stripArbiter.exit()
        if (external != null) setExternalSuggestionView(external, externalClose)
        else setSuggestions(stripArbiter.latestPredictions() as? SuggestedWords ?: suggestedWords, pendingRtl)
        setToolbarVisibility(restoreToolbar)
    }

    private fun usesAiAccess(pinned: Boolean) = SuggestionStripArbiter.usesAiAccess(
        // Local tools remain accessible independently of Gemini network consent.
        true, pinned,
        getCustomKeyCode(ToolbarKey.CLIPBOARD, context.prefs()) != null,
        getCustomLongpressKeyCode(ToolbarKey.CLIPBOARD, context.prefs()) != null)

    private fun isAiAccess(view: View) = view.tag == ToolbarKey.CLIPBOARD && usesAiAccess(view.parent === pinnedKeys)

    fun refreshAiAccess() {
        for (i in 0 until pinnedKeys.childCount) {
            val button = pinnedKeys.getChildAt(i) as? ImageButton ?: continue
            if (button.tag != ToolbarKey.CLIPBOARD) continue
            if (isAiAccess(button)) {
                button.setImageResource(R.drawable.ic_ai_sparkles)
                button.contentDescription = "Asistente IA (mantener para portapapeles)"
            } else {
                button.setImageDrawable(KeyboardIconsSet.instance.getNewDrawable(ToolbarKey.CLIPBOARD.name, context))
                button.contentDescription = ToolbarKey.CLIPBOARD.name.lowercase().let { context.getString(R.string.clipboard) }
            }
            Settings.getValues().mColors.setColor(button, ColorType.TOOL_BAR_KEY)
        }
    }

    fun setMoreSuggestionsHeight(remainingHeight: Int) {
        layoutHelper.setMoreSuggestionsHeight(remainingHeight)
    }

    fun dismissMoreSuggestionsPanel() {
        moreSuggestionsView.dismissPopupKeysPanel()
    }

    // overrides: necessarily public, but not used from outside

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        setToolbarButtonsActivatedStateOnPrefChange(pinnedKeys, key)
        setToolbarButtonsActivatedStateOnPrefChange(toolbar, key)
        if (key == Settings.PREF_ALWAYS_INCOGNITO_MODE)
            GlobalScope.launch { delay(10); withContext(Dispatchers.Main) { updateKeys() } }
    }

    override fun onVisibilityChanged(view: View, visibility: Int) {
        super.onVisibilityChanged(view, visibility)
        // workaround for a bug with inline suggestions views that just keep showing up otherwise, https://github.com/HeliBorg/HeliBoard/pull/386
        if (view === this)
            suggestionsStrip.visibility = visibility
    }

    override fun onDetachedFromWindow() {
        if (holdingMic) {
            holdingMic = false
            listener.onAiAction("MicCancel")
        }
        clearTextStickerSuggestion()
        super.onDetachedFromWindow()
        if (stripArbiter.active() && ::listener.isInitialized) listener.onAiAction("Cerrar")
        dismissMoreSuggestionsPanel()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Called by the framework when the size is known. Show the important notice if applicable.
        // This may be overridden by showing suggestions later, if applicable.
    }

    override fun dispatchPopulateAccessibilityEvent(event: AccessibilityEvent): Boolean {
        // Don't populate accessibility event with suggested words and voice key.
        return true
    }

    // The mic can disappear when the status strip changes. Keep its gesture on the parent.
    private var holdingMic = false
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && ::listener.isInitialized &&
            helium314.keyboard.latin.ai.AiSettingsActivity.dictationEnabled(context)) {
            val origin = IntArray(2)
            val hit = listOf(pinnedKeys, toolbar).any { row ->
                val mic = row.findViewWithTag<View>(ToolbarKey.VOICE)
                if (mic == null || !mic.isShown) false else {
                    mic.getLocationOnScreen(origin)
                    event.rawX.toInt() - origin[0] in 0 until mic.width &&
                        event.rawY.toInt() - origin[1] in 0 until mic.height
                }
            }
            if (hit) {
                holdingMic = true
                parent?.requestDisallowInterceptTouchEvent(true)
                listener.onAiAction("MicDown")
                return true
            }
        }
        if (!holdingMic) return super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL ||
            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            holdingMic = false
            parent?.requestDisallowInterceptTouchEvent(false)
            listener.onAiAction(if (event.actionMasked == MotionEvent.ACTION_UP &&
                event.eventTime - event.downTime >= 300L) "MicUp" else "MicCancel")
        }
        return true
    }

    override fun onInterceptTouchEvent(motionEvent: MotionEvent): Boolean {
        // Detecting sliding up finger to show MoreSuggestionsView.
        return moreSuggestionsView.shouldInterceptTouchEvent(motionEvent)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(motionEvent: MotionEvent): Boolean {
        moreSuggestionsView.touchEvent(motionEvent)
        return true
    }

    override fun onClick(view: View) {
        val tag = view.tag
        if (isAiAccess(view)) {
            listener.onAiAction("IA")
            return
        }
        if (tag is ToolbarKey) {
            onClickToolbarKey(view) { listener.onCodeInput(it, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, false) }
            return
        }
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS)
        if (view === toolbarExpandKey) {
            if (stripArbiter.active()) { listener.onAiAction("Cerrar"); return }
            setToolbarVisibility(toolbarContainer.visibility != VISIBLE)
        }

        // tag for word views is set in SuggestionStripLayoutHelper (setupWordViewsTextAndColor, layoutPunctuationSuggestions)
        if (tag is Int) {
            if (tag >= suggestedWords.size()) {
                return
            }
            val wordInfo = suggestedWords.getInfo(tag)
            listener.pickSuggestionManually(wordInfo)
        }
    }

    override fun onLongClick(view: View): Boolean {
        if (isAiAccess(view)) {
            listener.onCodeInput(KeyCode.CLIPBOARD, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, false)
            return true
        }
        if (view.tag is ToolbarKey) {
            onLongClickToolbarKey(view)
            return true
        }
        AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(this, HapticEvent.KEY_LONG_PRESS)
        return if (view is TextView && wordViews.contains(view)) {
            onLongClickSuggestion(view)
        } else {
            showMoreSuggestions()
        }
    }

    // actually private stuff

    private fun onLongClickToolbarKey(view: View) {
        val tag = view.tag as? ToolbarKey ?: return
        if (!Settings.getValues().mQuickPinToolbarKeys || view.parent === pinnedKeys) {
            onLongClickToolbarKey(view) { code, isRepeat -> listener.onCodeInput(code, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, isRepeat) }
        } else if (view.parent === toolbar) {
            AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(this, HapticEvent.KEY_LONG_PRESS)
            val pinnedKeyView = pinnedKeys.findViewWithTag<View>(tag)
            if (pinnedKeyView == null) {
                addKeyToPinnedKeys(tag)
                toolbar.findViewWithTag<View>(tag).background = enabledToolKeyBackground
                addPinnedKey(context.prefs(), tag)
            } else {
                removePinnedKey(context.prefs(), tag)
                toolbar.findViewWithTag<View>(tag).background = defaultToolbarBackground.constantState?.newDrawable(resources)
                pinnedKeys.removeView(pinnedKeyView)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility") // no need for View#performClick, we only return false mostly anyway
    private fun onLongClickSuggestion(wordView: TextView): Boolean {
        var showIcon = true
        if (wordView.tag is Int) {
            val index = wordView.tag as Int
            val type = suggestedWords.getInfo(index).mSourceDict
            if (type == Dictionary.DICTIONARY_USER_TYPED || type == Dictionary.DICTIONARY_HARDCODED)
                showIcon = false
        }
        if (showIcon) {
            val icon = KeyboardIconsSet.instance.getNewDrawable(KeyboardIconsSet.NAME_BIN, context)!!
            Settings.getValues().mColors.setColor(icon, ColorType.REMOVE_SUGGESTION_ICON)
            val w = icon.intrinsicWidth
            val h = icon.intrinsicHeight
            wordView.setCompoundDrawablesWithIntrinsicBounds(icon, null, null, null)
            wordView.ellipsize = TextUtils.TruncateAt.END
            val downOk = AtomicBoolean(false)
            wordView.setOnTouchListener { _, motionEvent ->
                if (motionEvent.action == MotionEvent.ACTION_UP && downOk.get()) {
                    val x = motionEvent.x
                    val y = motionEvent.y
                    if (0 < x && x < w && 0 < y && y < h) {
                        removeSuggestion(wordView)
                        wordView.cancelLongPress()
                        wordView.isPressed = false
                        return@setOnTouchListener true
                    }
                } else if (motionEvent.action == MotionEvent.ACTION_DOWN) {
                    val x = motionEvent.x
                    val y = motionEvent.y
                    if (0 < x && x < w && 0 < y && y < h) {
                        downOk.set(true)
                    }
                }
                false
            }
        }
        if (DebugFlags.DEBUG_ENABLED && (isShowingMoreSuggestionPanel || !showMoreSuggestions())) {
            showSourceDict(wordView)
            return true
        }
        return showMoreSuggestions()
    }

    private fun showMoreSuggestions(): Boolean {
        if (suggestedWords.size() <= startIndexOfMoreSuggestions) {
            return false
        }
        if (!moreSuggestionsView.show(
                suggestedWords, startIndexOfMoreSuggestions, moreSuggestionsContainer, layoutHelper, this
        ))
            return false
        for (i in 0..<startIndexOfMoreSuggestions) {
            wordViews[i].isPressed = false
        }
        return true
    }

    private fun showSourceDict(wordView: TextView) {
        val word = wordView.text.toString()
        val index = wordView.tag as? Int ?: return
        if (index >= suggestedWords.size()) return
        val info = suggestedWords.getInfo(index)
        if (info.word != word) return

        val text = info.mSourceDict.mDictType + ":" + info.mSourceDict.mLocale
        if (isShowingMoreSuggestionPanel) {
            moreSuggestionsView.dismissPopupKeysPanel()
        }
        KeyboardSwitcher.getInstance().showToast(text, true)
    }

    private fun removeSuggestion(wordView: TextView) {
        val word = wordView.text.toString()
        listener.removeSuggestion(word)
        moreSuggestionsView.dismissPopupKeysPanel()
        // show suggestions, but without the removed word
        val suggestedWordInfos = ArrayList<SuggestedWordInfo>()
        for (i in 0..<suggestedWords.size()) {
            val info = suggestedWords.getInfo(i)
            if (info.word != word) suggestedWordInfos.add(info)
        }
        suggestedWords.mRawSuggestions?.removeFirst { it.word == word }

        val newSuggestedWords = SuggestedWords(
            suggestedWordInfos, suggestedWords.mRawSuggestions, suggestedWords.typedWordInfo, suggestedWords.mTypedWordValid,
            suggestedWords.mWillAutoCorrect, suggestedWords.mIsObsoleteSuggestions, suggestedWords.mInputStyle, suggestedWords.mSequenceNumber
        )
        setSuggestions(newSuggestedWords, direction != 1)
        suggestionsStrip.isVisible = true

        // Show the toolbar if no suggestions are left and the "Auto show toolbar" setting is enabled
        if (this.suggestedWords.isEmpty && Settings.getValues().mAutoShowToolbar) {
            setToolbarVisibility(true)
        }
    }

    private fun clear() {
        clearTextStickerSuggestion()
        suggestionsStrip.removeAllViews()
        if (DEBUG_SUGGESTIONS) removeAllDebugInfoViews()
        if (!toolbarContainer.isVisible)
            suggestionsStrip.isVisible = true
        dismissMoreSuggestionsPanel()
        for (word in wordViews) {
            word.setOnTouchListener(null)
        }
    }

    private fun removeAllDebugInfoViews() {
        for (debugInfoView in debugInfoViews) {
            val parent = debugInfoView.parent
            if (parent is ViewGroup) {
                parent.removeView(debugInfoView)
            }
        }
    }

    fun updateVoiceKey() {
        val show = Settings.getValues().mShowsVoiceInputKey
        toolbar.findViewWithTag<View>(ToolbarKey.VOICE)?.isVisible = show
        pinnedKeys.findViewWithTag<View>(ToolbarKey.VOICE)?.isVisible = show
    }

    private fun updateKeys() {
        updateVoiceKey()
        val settingsValues = Settings.getValues()

        val toolbarIsExpandable = settingsValues.mToolbarMode == ToolbarMode.EXPANDABLE
        if (settingsValues.mIncognitoModeEnabled) {
            toolbarExpandKey.setImageDrawable(incognitoIcon)
            toolbarExpandKey.isVisible = true
        } else {
            toolbarExpandKey.setImageDrawable(toolbarArrowIcon)
            toolbarExpandKey.isVisible = toolbarIsExpandable
        }

        toolbarExpandKey.setOnClickListener(if (!toolbarIsExpandable) null else this)
        pinnedKeys.visibility = suggestionsStrip.visibility
        isExternalSuggestionVisible = false
    }

    private fun addKeyToPinnedKeys(pinnedKey: ToolbarKey) {
        val original = toolbar.findViewWithTag<ImageButton>(pinnedKey) ?: return
        // copy the original key to a new ImageButton
        val copy = ImageButton(context, null, R.attr.suggestionWordStyle)
        copy.tag = pinnedKey
        copy.scaleType = original.scaleType
        copy.scaleX = original.scaleX
        copy.scaleY = original.scaleY
        copy.contentDescription = original.contentDescription
        copy.setImageDrawable(original.drawable)
        copy.layoutParams = original.layoutParams
        copy.isActivated = original.isActivated
        setupKey(copy, Settings.getValues().mColors)
        pinnedKeys.addView(copy)
    }

    private fun setupKey(view: ImageButton, colors: Colors) {
        view.setOnClickListener(this)
        view.setOnLongClickListener(this)
        (view.layoutParams as LinearLayout.LayoutParams).weight = 1f
        colors.setColor(view, ColorType.TOOL_BAR_KEY)
        view.setBackgroundColor(Color.TRANSPARENT)
        // Scale the icon without shrinking its touch target.
        view.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        val inset = (5 * resources.displayMetrics.density).toInt()
        view.setPadding(inset, inset, inset, inset)
    }

    companion object {
        // The arrow drawable is installed later by updateKeys. Tint the view itself.
        internal fun tintExpandButton(button: ImageButton, colors: Colors) {
            button.setColorFilter(colors.get(ColorType.TOOL_BAR_KEY))
        }
        @JvmField
        var DEBUG_SUGGESTIONS = false
        private const val DEBUG_INFO_TEXT_SIZE_IN_DIP = 6.5f
        private val TAG = SuggestionStripView::class.java.simpleName
    }
}
