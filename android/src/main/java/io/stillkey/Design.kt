package io.stillkey

import android.app.Activity
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.*
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import kotlin.math.roundToInt

open class Design : Activity() {
    val prefs by lazy { getSharedPreferences("appearance", MODE_PRIVATE) }
    val dark get() = when (prefs.getString("theme","Dark")) {
        "Light" -> false
        "System" -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        else -> true
    }
    fun tone(night: String, day: String) = Color.parseColor(if (dark) night else day)
    val bg get() = tone("#101a1d", "#ffffff")
    val ink get() = tone("#edf6f3", "#132e2b")
    val muted get() = tone("#aac0bb", "#526c67")
    val accent get() = tone("#81e6c1", "#096855")
    val onAccent get() = tone("#0b3028", "#ffffff")
    val surface get() = tone("#1b292d", "#f4f8f6")
    val border get() = tone("#465d60", "#cddbd6")
    val line get() = tone("#304143", "#dce6e3")
    fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
    val full = ViewGroup.LayoutParams.MATCH_PARENT
    val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    lateinit var root: LinearLayout
    lateinit var page: LinearLayout
    var back: (() -> Unit)? = null
    var revision = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        window.setDecorFitsSystemWindows(false)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        window.decorView.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        if (android.os.Build.VERSION.SDK_INT >= 33)
            onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { navigateBack() }
    }

    open fun navigateBack() { back?.invoke() ?: moveTaskToBack(true) }
    // API 33+ uses the dispatcher registered in onCreate. Older devices need this callback.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Deprecated("Compatibility with Android 11–12")
    override fun onBackPressed() = navigateBack()

    fun shape(fill: Int, stroke: Int = 0, radius: Int = 7) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    fun <T : View> LinearLayout.add(v: T, w: Int = full, h: Int = wrap, weight: Float = 0f): T {
        addView(v, LinearLayout.LayoutParams(w, h, weight))
        return v
    }
    fun LinearLayout.flex(v: View) = add(v, 0, wrap, 1f)
    fun LinearLayout.space(size: Int = 12) { add(Space(context), dp(size), dp(size)) }
    fun LinearLayout.rule() { space(14); add(View(context).apply { setBackgroundColor(line) }, full, dp(1)); space(14) }

    fun label(value: String, size: Int = 15, color: Int = ink, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(dp(2).toFloat(), 1f)
            isSaveEnabled = false
        }

    fun button(value: String, primary: Boolean = false, flat: Boolean = false, action: () -> Unit) =
        label(value, 15, if (primary) onAccent else if (flat) accent else ink, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(13), dp(8), dp(13), dp(8))
            val fill = if (primary) accent else if (flat) bg else surface
            background = RippleDrawable(android.content.res.ColorStateList.valueOf(0x305cccac),
                shape(fill, if (flat || primary) 0 else border), null)
            isFocusable = true
            setOnClickListener { action() }
        }

    fun input(hintText: String, secret: Boolean = false, value: String = "", multi: Boolean = false) =
        EditText(this).apply {
            hint = hintText
            setSingleLine(!multi)
            if (multi) { minLines = 3; gravity = Gravity.TOP }
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                (if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else if (multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            isSaveEnabled = false
            setText(value)
            setTextColor(ink)
            setHintTextColor(muted)
            textSize = 16f
            minHeight = dp(48)
            setPadding(dp(13), dp(10), dp(13), dp(10))
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), shape(surface, accent))
                addState(intArrayOf(), shape(surface, border))
            }
        }

    fun field(title: String, secret: Boolean = false, value: String = "", hint: String = "",
              multi: Boolean = false): EditText = with(page) {
        space(13)
        add(label(title, 14, bold = true))
        space(6)
        add(input(hint, secret, value, multi))
    }

    fun screen(scroll: Boolean = true, onBack: (() -> Unit)? = null, gate: Boolean = false): LinearLayout {
        revision++
        back = onBack
        window.insetsController?.hide(WindowInsets.Type.ime())
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        val barsStyle = if (dark) 0 else if (gate) WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS else light
        window.insetsController?.setSystemBarsAppearance(barsStyle, light)
        root = column()
        root.setBackgroundColor(bg)
        root.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            if (gate) {
                view.setPadding(bars.left, 0, bars.right, bars.bottom)
                view.findViewWithTag<View>("hero")?.setPadding(dp(20), bars.top + dp(8), dp(20), dp(14))
            } else view.setPadding(bars.left + dp(20), bars.top + dp(8), bars.right + dp(20), bars.bottom)
            WindowInsets.CONSUMED
        }
        page = column()
        page.setPadding(0, 0, 0, dp(14))
        if (scroll) root.add(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(page, full, wrap)
        }) else root.add(page, full, full)
        setContentView(root)
        root.requestApplyInsets()
        return page
    }

    fun header(title: String? = null): LinearLayout = page.add(row()).apply {
        if (title == null) {
            add(Mark(context as Activity), dp(34), dp(34))
            space(10)
            flex(label("Stillkey", 21, bold = true))
        } else {
            add(button("←", flat = true) { navigateBack() }.apply {
                textSize = 26f
                contentDescription = "Back"
            }, dp(48))
            flex(label(title, 20, bold = true))
        }
    }

    fun avatar(title: String, icon: Bitmap?): View {
        val n = (title.firstOrNull()?.code ?: 0) % 5
        val colors = if (dark) listOf("#214c40","#3a3455","#513b29","#293f59","#50343e")
            else listOf("#d9f5eb","#ebe7fa","#fde9d7","#dfedff","#fce2e7")
        val letters = if (dark) listOf("#96f1c8","#cbbfff","#ffc68f","#a4d5ff","#ffb5c5")
            else listOf("#12634a","#55478b","#8d4818","#274c83","#8a3c50")
        val v = if (icon == null) label(title.take(1).uppercase(), 22, Color.parseColor(letters[n]), true)
            .apply { gravity = Gravity.CENTER }
        else ImageView(this).apply { setImageBitmap(icon); setPadding(dp(5), dp(5), dp(5), dp(5)) }
        v.background = shape(Color.parseColor(colors[n]), radius = 13)
        return v
    }

    fun single(value: String, size: Int, color: Int, bold: Boolean = false) = label(value, size, color, bold).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
}
