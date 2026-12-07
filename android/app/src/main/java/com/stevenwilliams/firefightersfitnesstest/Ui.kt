package com.stevenwilliams.firefightersfitnesstest

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Colours for light and dark mode. */
data class Palette(
    val bg: Int, val card: Int, val text: Int, val secondary: Int, val line: Int,
    val accent: Int, val green: Int, val orange: Int, val grid: Int
) {
    companion object {
        fun of(context: Context): Palette {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            return if (night) Palette(
                bg = Color.parseColor("#000000"), card = Color.parseColor("#1C1C1E"),
                text = Color.parseColor("#F2F2F4"), secondary = Color.parseColor("#9A9AA2"),
                line = Color.parseColor("#38383A"), accent = Color.parseColor("#FF453A"),
                green = Color.parseColor("#30D158"), orange = Color.parseColor("#FF9F0A"),
                grid = Color.parseColor("#2C2C2E")
            ) else Palette(
                bg = Color.parseColor("#F2F2F7"), card = Color.WHITE,
                text = Color.parseColor("#111111"), secondary = Color.parseColor("#6B6B72"),
                line = Color.parseColor("#DCDCE0"), accent = Color.parseColor("#D7262D"),
                green = Color.parseColor("#1F9D45"), orange = Color.parseColor("#C96A00"),
                grid = Color.parseColor("#E6E6EA")
            )
        }
    }
}

/** Small helpers for building the grouped-list screens in code. */
class Ui(private val context: Context, val p: Palette) {
    private val d = context.resources.displayMetrics.density
    fun dp(v: Float): Int = (v * d + 0.5f).toInt()
    fun dp(v: Int): Int = dp(v.toFloat())

    fun text(s: CharSequence = "", size: Float = 16f, color: Int = p.text, bold: Boolean = false): TextView =
        TextView(context).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

    fun vertical(): LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun header(s: String): TextView = text(s.uppercase(), 13f, p.secondary, bold = true).apply {
        letterSpacing = 0.03f
        setPadding(dp(32), dp(22), dp(32), dp(8))
    }

    fun footer(s: CharSequence = ""): TextView = text(s, 13f, p.secondary).apply {
        setPadding(dp(32), dp(8), dp(32), 0)
        setLineSpacing(0f, 1.15f)
    }

    /** A white rounded card that holds rows, with hairlines between them. */
    fun card(): LinearLayout = vertical().apply {
        background = GradientDrawable().apply { setColor(p.card); cornerRadius = dp(20).toFloat() }
        clipToOutline = true
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(dp(14), 0, dp(14), 0) }
    }

    fun add(card: LinearLayout, row: View) {
        if (card.childCount > 0) {
            card.addView(View(context).apply { setBackgroundColor(p.line) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(0.5f)))
                    .apply { marginStart = dp(18) })
        }
        card.addView(row)
    }

    /** A row with a label on the left and something on the right. */
    fun row(label: CharSequence, right: View? = null, labelColor: Int = p.text): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(54)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            addView(text(label, 16f, labelColor), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (right != null) addView(right)
        }

    fun value(s: String): TextView = text(s, 16f, p.secondary)

    fun tappable(v: View, onClick: () -> Unit) {
        v.isClickable = true
        v.isFocusable = true
        v.background = RippleDrawable(ColorStateList.valueOf(p.line), null, GradientDrawable().apply { setColor(Color.WHITE) })
        v.setOnClickListener { onClick() }
    }

    fun button(label: String, color: Int = p.accent, onClick: () -> Unit): LinearLayout =
        row(label, labelColor = color).also { tappable(it, onClick) }

    /** A number box for the right-hand side of a row. */
    fun numberField(hint: String, decimal: Boolean = false, maxLen: Int = 3, widthDp: Int = 76, size: Float = 17f): EditText =
        EditText(context).apply {
            this.hint = hint
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(p.accent)
            setHintTextColor(p.secondary)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            inputType = if (decimal) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(maxLen))
            isSingleLine = true
            background = null
            setPadding(dp(4), dp(6), 0, dp(6))
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), ViewGroup.LayoutParams.WRAP_CONTENT)
        }

    fun onText(e: EditText, f: (String) -> Unit) {
        e.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { f(s?.toString() ?: "") }
        })
    }

    fun gap(h: Int = 8): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(h))
    }
}
