package com.earthpanda.hotview

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

internal object NewsReaderPalette {
    val ink = Color.rgb(240, 231, 225)
    val muted = Color.rgb(176, 164, 163)
    val accent = Color.rgb(230, 118, 126)
    val line = Color.rgb(58, 51, 55)
    val paper = Color.rgb(26, 24, 25)
    val panel = Color.rgb(39, 36, 39)
    val surface = Color.rgb(35, 32, 33)
    val highlight = Color.rgb(61, 43, 48)
    val selectedFill = Color.rgb(56, 41, 45)
}

private const val NEWS_READER_TEXT_ZOOM = 110

internal fun Context.newsReaderLabel(value: String, size: Float, color: Int, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_PT, size * NEWS_READER_TEXT_ZOOM / 100f)
        setTextColor(color)
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

internal class NewsStoryRow(context: Context) : LinearLayout(context) {
    private val headline = context.newsReaderLabel("", 19f, NewsReaderPalette.ink, bold = true).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }

    init {
        orientation = VERTICAL
        isFocusableInTouchMode = true
        val horizontal = resources.designPoints(15f)
        val vertical = resources.designPoints(10f)
        setPadding(horizontal, vertical, horizontal, vertical)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), panel(NewsReaderPalette.highlight, NewsReaderPalette.accent, 2f))
            addState(intArrayOf(android.R.attr.state_activated), panel(NewsReaderPalette.selectedFill, NewsReaderPalette.line, 1f))
            addState(intArrayOf(), panel(NewsReaderPalette.panel, NewsReaderPalette.line, 1f))
        }
        addView(headline, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun bind(story: NewsStory) {
        headline.text = story.title
    }

    private fun panel(fill: Int, border: Int, stroke: Float) = GradientDrawable().apply {
        setColor(fill)
        setStroke(resources.designPoints(stroke), border)
        cornerRadius = resources.designPoints(11f).toFloat()
    }
}

internal class NewsLoadingView(context: Context, fill: Int) : FrameLayout(context) {
    private val progress = ProgressBar(context).apply {
        indeterminateTintList = ColorStateList.valueOf(NewsReaderPalette.accent)
    }
    private val status = context.newsReaderLabel("", 20f, NewsReaderPalette.muted).apply {
        gravity = Gravity.CENTER
    }

    init {
        id = View.generateViewId()
        setBackgroundColor(fill)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val size = resources.designPoints(38f)
            addView(progress, LinearLayout.LayoutParams(size, size))
            addView(status, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                topMargin = resources.designPoints(12f)
            })
        }
        addView(content, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
    }

    fun show(text: String, loading: Boolean, retry: (() -> Unit)? = null) {
        status.text = text
        progress.visibility = if (loading) View.VISIBLE else View.GONE
        visibility = View.VISIBLE
        setOnClickListener(if (retry == null) null else View.OnClickListener { retry() })
        isClickable = retry != null
        isFocusableInTouchMode = retry != null
        isFocusable = retry != null
    }
}
