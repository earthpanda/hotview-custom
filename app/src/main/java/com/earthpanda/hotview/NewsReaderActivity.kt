package com.earthpanda.hotview

import android.graphics.Color
import android.app.Dialog
import android.content.Intent

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.leanback.widget.BaseGridView
import androidx.leanback.widget.HorizontalGridView
import androidx.leanback.widget.VerticalGridView
import androidx.leanback.widget.ViewHolderTask
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.appupdater.AppUpdater
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class NewsReaderActivity : DesignPointsActivity() {
    private var stories: List<NewsStory> = emptyList()
    private var sourceGroups: List<List<NewsStory>> = emptyList()
    private var sourceTitles: List<String> = emptyList()
    private var sourceTabIds: List<Int> = emptyList()
    private var selectedSource = 0
    private lateinit var sourceTabs: HorizontalGridView
    private lateinit var storyList: VerticalGridView
    private lateinit var storyAdapter: StoryAdapter
    private lateinit var settingsButton: View
    private lateinit var model: NewsFeedViewModel
    private lateinit var snapshotLabel: TextView
    private var snapshotTime: String = ""
    private var snapshotId: String? = null
    private var pendingHomeTarget: NewsHomeTarget? = null

    private fun formatTime(value: String, formatter: DateTimeFormatter): String = runCatching {
        ZonedDateTime.parse(value, formatter).withZoneSameInstant(ZoneId.of("Asia/Shanghai"))
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }.getOrDefault(value)

    private val ink = NewsReaderPalette.ink
    private val muted = NewsReaderPalette.muted
    private val accent = NewsReaderPalette.accent
    private val line = NewsReaderPalette.line
    private val paper = NewsReaderPalette.paper
    private val surfaceColor = NewsReaderPalette.surface
    private val highlight = NewsReaderPalette.highlight
    private var selected = 0
    private val focusHandler = Handler(Looper.getMainLooper())
    private var pendingSourcePosition: Int? = null
    private var pendingStoryPosition: Int? = null
    private val commitSourceFocus = Runnable { applyPendingSource() }
    private val commitStoryFocus = object : Runnable {
        override fun run() {
            if (storyList.scrollState == RecyclerView.SCROLL_STATE_IDLE) applyPendingStory()
            else focusHandler.postDelayed(this, 80L)
        }
    }
    private var repeatingReaderKey: Int? = null
    private var readerScrollInFlight = false
    private var pendingReaderScroll = 0
    private var readerScrollGeneration = 0
    private val repeatReaderScroll = object : Runnable {
        override fun run() {
            val key = repeatingReaderKey ?: return
            val browser = webView
            if (browser?.hasFocus() != true || !isZhihuPage(browser) || model.page.value !is NewsPageState.Ready) {
                stopReaderScroll()
                return
            }
            scrollReader(if (key == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1)
            focusHandler.postDelayed(this, 120L)
        }
    }
    private lateinit var root: LinearLayout
    private lateinit var readerPanel: LinearLayout
    private val updateReaderFocus = ViewTreeObserver.OnGlobalFocusChangeListener { _, _ ->
        val focused = readerPanel.hasFocus()
        if (focused == (readerPanel.foreground != null)) return@OnGlobalFocusChangeListener
        readerPanel.foreground = if (focused) surface(Color.TRANSPARENT, accent, 3, 20) else null
    }
    private lateinit var sourceLabel: TextView
    private lateinit var detailTitle: TextView
    private lateinit var readerStatus: NewsLoadingView
    private lateinit var feedStatus: NewsLoadingView
    private lateinit var cover: ImageView
    private var currentCoverUrl: String? = null
    private var webView: WebView? = null
    private var loadTimeout: Runnable? = null
    private var readerRequest: NewsPageState.Loading? = null
    private var activeDocument: String? = null
    private var articleRootUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selected = savedInstanceState?.getInt("selected") ?: 0
        selectedSource = savedInstanceState?.getInt("selectedSource") ?: 0
        showFullscreen()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val browser = webView
                if (browser?.hasFocus() == true) {
                    goBackInReader(browser)
                } else if (!readerHasFocus() || !focusStory()) {
                    finish()
                }
            }
        })
        model = ViewModelProvider(this)[NewsFeedViewModel::class.java]
        showHome()
        handleHomeIntent(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.refresh()
                launch { model.state.collect(::renderFeed) }
                launch { model.page.collect(::renderPage) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleHomeIntent(intent)
    }

    private fun handleHomeIntent(intent: Intent?) {
        val action = intent?.getStringExtra(NewsHomeContent.ACTION_EXTRA) ?: return
        intent.removeExtra(NewsHomeContent.ACTION_EXTRA)
        val target = NewsHomeContent.target(this, action) ?: return
        pendingHomeTarget = target
        target.story?.let { story ->
            stories = listOf(story)
            sourceGroups = listOf(stories)
            sourceTitles = listOf(if (target.sourceId == "all") "全部" else story.source)
            sourceTabIds = listOf(View.generateViewId())
            selectedSource = 0
            selected = 0
            snapshotId = null
            sourceTabs.adapter?.notifyDataSetChanged()
            feedStatus.visibility = View.GONE
            renderStoryRows()
            focusStory()
        }
        (model.state.value as? NewsFeedState.Ready)?.let { state ->
            snapshotId = null
            renderFeed(state)
        }
    }

    private fun renderFeed(state: NewsFeedState) {
        when (state) {
            NewsFeedState.Loading -> showFeedStatus("正在加载榜单", loading = true)
            NewsFeedState.Unavailable -> showFeedStatus("榜单暂不可用 · 按确定重试", loading = false)
            is NewsFeedState.Ready -> if (snapshotId != state.generatedAt) {
                clearPendingFocus()
                val hadStories = stories.isNotEmpty()
                val target = pendingHomeTarget
                val oldSource = when (target?.sourceId) {
                    null -> sourceTitles.getOrNull(selectedSource)
                    "all" -> "全部"
                    else -> state.stories.firstOrNull { it.sourceId == target.sourceId }?.source ?: target.story?.source
                }
                val oldUrl = target?.story?.url ?: if (target == null) stories.getOrNull(selected)?.url else null
                val snapshot = target?.story?.takeIf { wanted -> state.stories.none { it.url == wanted.url } }
                    ?.let { listOf(it) + state.stories } ?: state.stories
                updateSourceGroups(snapshot, oldSource)
                snapshotTime = formatTime(state.generatedAt, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                selected = stories.indexOfFirst { it.url == oldUrl }.takeIf { it >= 0 }
                    ?: if (target != null) 0 else selected.coerceIn(stories.indices)
                pendingHomeTarget = null
                snapshotId = state.generatedAt
                sourceTabs.adapter?.notifyDataSetChanged()
                sourceTabs.setSelectedPosition(selectedSource)
                feedStatus.visibility = View.GONE
                renderStoryRows()
                if (!hadStories || storyList.hasFocus()) focusStory()
            }
        }
    }

    private fun showFeedStatus(text: String, loading: Boolean) {
        if (pendingHomeTarget?.story != null && stories.isNotEmpty()) return
        if (stories.isNotEmpty()) {
            clearPendingFocus()
            stories = emptyList()
            sourceGroups = emptyList()
            sourceTitles = emptyList()
            sourceTabIds = emptyList()
            snapshotId = null
            snapshotTime = ""
            snapshotLabel.text = ""
            sourceTabs.adapter?.notifyDataSetChanged()
            storyAdapter.notifyDataSetChanged()
            webView?.let { browser ->
                cancelPageLoad(browser)
                browser.loadUrl("about:blank")
            }
            model.clearArticle()
        }
        val retry = if (loading) null else ({ model.refresh(force = true) })
        feedStatus.show(text, loading, retry)
        if (retry != null) feedStatus.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == repeatingReaderKey) {
            stopReaderScroll()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && stories.isNotEmpty() && webView != null) {
            val browser = webView
            if ((event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) &&
                browser?.hasFocus() == true && isZhihuPage(browser) && model.page.value is NewsPageState.Ready
            ) {
                if (repeatingReaderKey != event.keyCode || event.repeatCount == 0) {
                    stopReaderScroll()
                    repeatingReaderKey = event.keyCode
                    scrollReader(if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1)
                    focusHandler.postDelayed(repeatReaderScroll, 250L)
                }
                return true
            }
            val handled = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> when {
                    readerHasFocus() -> focusStory()
                    storyList.hasFocus() -> {
                        clearPendingStory()
                        focusSource()
                    }
                    else -> false
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (storyList.hasFocus()) {
                    applyPendingStory()
                    focusReader()
                } else false
                KeyEvent.KEYCODE_DPAD_DOWN -> when {
                    settingsButton.hasFocus() -> focusSource()
                    sourceTabs.hasFocus() -> {
                        applyPendingSource()
                        focusStory()
                    }
                    else -> readerHasFocus() && scrollReader(1)
                }
                KeyEvent.KEYCODE_DPAD_UP -> when {
                    sourceTabs.hasFocus() -> {
                        applyPendingSource()
                        settingsButton.requestFocus()
                    }
                    storyList.hasFocus() && storyList.selectedPosition == 0 -> {
                        clearPendingStory()
                        focusSource()
                    }
                    else -> readerHasFocus() && scrollReader(-1)
                }
                else -> false
            }
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun focusStory() = focusItem(storyList, selected)

    private fun focusSource() = focusItem(sourceTabs, selectedSource)

    private fun focusItem(list: BaseGridView, position: Int): Boolean {
        val view = list.findViewHolderForAdapterPosition(position)?.itemView
        if (view?.requestFocus() == true) return true
        if (position !in 0 until (list.adapter?.itemCount ?: 0)) return false
        list.setSelectedPosition(position, object : ViewHolderTask {
            override fun run(holder: RecyclerView.ViewHolder) {
                holder.itemView.requestFocus()
            }
        })
        return true
    }

    private fun BaseGridView.configureFocusScroll() {
        setWindowAlignment(BaseGridView.WINDOW_ALIGN_BOTH_EDGE)
        setWindowAlignmentOffsetPercent(50f)
        setItemAlignmentOffsetPercent(50f)
        setFocusScrollStrategy(BaseGridView.FOCUS_SCROLL_ALIGNED)
        setSmoothScrollMaxPendingMoves(3)
        itemAnimator = null
    }

    private fun scheduleSource(position: Int) {
        clearPendingStory()
        focusHandler.removeCallbacks(commitSourceFocus)
        pendingSourcePosition = position
        focusHandler.postDelayed(commitSourceFocus, 230L)
    }

    private fun scheduleStory(position: Int) {
        clearPendingStory()
        pendingStoryPosition = position
        focusHandler.postDelayed(commitStoryFocus, 280L)
    }

    private fun applyPendingSource() {
        focusHandler.removeCallbacks(commitSourceFocus)
        val position = pendingSourcePosition ?: return
        pendingSourcePosition = null
        selectSource(position)
    }

    private fun applyPendingStory() {
        val position = pendingStoryPosition ?: return
        clearPendingStory()
        if (position in stories.indices) select(position)
    }

    private fun clearPendingStory() {
        focusHandler.removeCallbacks(commitStoryFocus)
        pendingStoryPosition = null
    }

    private fun clearPendingFocus() {
        focusHandler.removeCallbacks(commitSourceFocus)
        pendingSourcePosition = null
        clearPendingStory()
    }

    private fun readerHasFocus() = webView?.hasFocus() == true ||
        (::readerStatus.isInitialized && readerStatus.hasFocus())

    private fun goBackInReader(browser: WebView) {
        val rootUrl = articleRootUrl?.let { JSONObject.quote(it) } ?: "null"
        browser.evaluateJavascript("""
            (() => {
                if (window.todayNewsWebFocus?.closeZhihuLogin()) return true;
                if (window.scrollY > 0) {
                    window.scrollTo({ top: 0, behavior: 'instant' });
                    return true;
                }
                if (window.todayNewsWebFocus?.closeReadingOverlay()) return true;
                const root = $rootUrl;
                if (!root || location.href === root || history.length < 2) return false;
                history.back();
                return true;
            })();
        """.trimIndent()) { handled ->
            if (handled != "true" && browser === webView && browser.hasFocus()) focusStory()
        }
    }

    private fun focusReader() = when (model.page.value) {
        is NewsPageState.Failed -> readerStatus.requestFocus()
        else -> webView?.requestFocus() == true
    }

    private fun isZhihuPage(browser: WebView) = browser.url?.let { Uri.parse(it).host } == "www.zhihu.com"

    private fun stopReaderScroll() {
        repeatingReaderKey = null
        focusHandler.removeCallbacks(repeatReaderScroll)
    }

    private fun resetReaderScroll() {
        stopReaderScroll()
        readerScrollGeneration++
        readerScrollInFlight = false
        pendingReaderScroll = 0
    }

    private fun scrollReader(direction: Int): Boolean {
        val browser = webView
        if (browser?.hasFocus() == true && model.page.value is NewsPageState.Ready) {
            if (isZhihuPage(browser)) {
                scrollZhihu(browser, direction)
            } else {
                browser.scrollBy(0, direction * points(150))
            }
        }
        return true
    }

    private fun scrollZhihu(browser: WebView, direction: Int) {
        if (readerScrollInFlight) {
            pendingReaderScroll = direction
            return
        }
        readerScrollInFlight = true
        val generation = readerScrollGeneration
        val distance = direction * points(220)
        browser.evaluateJavascript(
            "if (!window.todayNewsWebFocus?.scrollReader($distance / devicePixelRatio)) " +
                "window.scrollBy({top: $distance / devicePixelRatio, behavior: 'instant'});"
        ) {
            if (generation != readerScrollGeneration) return@evaluateJavascript
            readerScrollInFlight = false
            val pending = pendingReaderScroll
            pendingReaderScroll = 0
            if (pending != 0 && browser === webView && browser.hasFocus() && model.page.value is NewsPageState.Ready) {
                scrollZhihu(browser, pending)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("selected", selected)
        outState.putInt("selectedSource", selectedSource)
        super.onSaveInstanceState(outState)
    }

    private fun showHome() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(paper)
            setPadding(points(32), points(24), points(32), points(24))
        }
        val columns = LinearLayout(this)
        val navigation = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(label(getString(R.string.app_name), 23f, ink, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        snapshotLabel = label("", 15f, muted)
        header.addView(snapshotLabel)
        settingsButton = headerButton(getString(R.string.library_settings), ::showSettings)
        header.addView(settingsButton, LinearLayout.LayoutParams(WRAP_CONTENT, points(38)).apply {
            marginStart = points(12)
        })
        navigation.addView(header, block(bottom = 14))
        sourceTabs = HorizontalGridView(this).apply {
            setNumRows(1)
            setHorizontalSpacing(points(10))
            configureFocusScroll()
            adapter = SourceTabsAdapter()
        }
        navigation.addView(sourceTabs, LinearLayout.LayoutParams(MATCH_PARENT, points(56)).apply {
            bottomMargin = points(12)
        })
        storyAdapter = StoryAdapter()
        storyList = VerticalGridView(this).apply {
            setNumColumns(1)
            setVerticalSpacing(points(16))
            configureFocusScroll()
            setHasFixedSize(true)
            adapter = storyAdapter
        }
        feedStatus = NewsLoadingView(this, paper)
        val listPane = FrameLayout(this).apply {
            addView(storyList, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(feedStatus, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        navigation.addView(listPane, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        columns.addView(navigation, LinearLayout.LayoutParams(0, MATCH_PARENT, 0.60f).apply {
            marginEnd = points(26)
        })

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = surface(surfaceColor, line, 1, 20)
            clipToOutline = true
        }
        readerPanel = panel
        columns.addView(panel, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.63f))
        root.addView(columns, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(points(24), points(12), points(24), points(14))
        }
        sourceLabel = label("", 14f, muted, bold = true)
        detailTitle = label("", 25f, ink, bold = true).apply {
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        info.addView(sourceLabel, block(bottom = 4))
        info.addView(detailTitle)
        val masthead = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        cover = ImageView(this).apply {
            visibility = View.GONE
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "新闻配图"
        }
        masthead.addView(cover, LinearLayout.LayoutParams(points(112), points(63)).apply {
            marginStart = points(16)
        })
        masthead.addView(info, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        panel.addView(masthead)
        divider(panel, 0)

        val browser = createReader()
        webView = browser
        readerStatus = NewsLoadingView(this, surfaceColor)
        val readerPane = FrameLayout(this).apply {
            addView(browser, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(readerStatus, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        panel.addView(readerPane, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        showReaderPlaceholder()
        feedStatus.show("正在加载榜单", loading = true)
        setContentView(root)
        root.viewTreeObserver.addOnGlobalFocusChangeListener(updateReaderFocus)
    }

    private fun renderStoryRows() {
        snapshotLabel.text = "$snapshotTime  ·  ${stories.size} 条"
        storyAdapter.notifyDataSetChanged()
        storyList.setSelectedPosition(selected)
        select(selected)
    }

    private fun select(index: Int, reopen: Boolean = false) {
        storyList.findViewHolderForAdapterPosition(selected)?.itemView?.isActivated = false
        selected = index
        storyList.findViewHolderForAdapterPosition(index)?.itemView?.isActivated = true
        val story = stories[index]
        sourceLabel.text = story.source
        detailTitle.text = story.title
        if (story.imageUrl != currentCoverUrl) {
            currentCoverUrl = story.imageUrl
            cover.visibility = if (currentCoverUrl == null) View.GONE else View.VISIBLE
            CardImageLoader.loadCover(cover, currentCoverUrl)
        }
        model.openArticle(story.url, reload = reopen)
    }

    private fun headerButton(text: String, action: () -> Unit) =
        label(text, 17f, accent, bold = true).apply {
            id = View.generateViewId()
            gravity = Gravity.CENTER
            setPadding(points(14), 0, points(14), 0)
            isFocusable = true
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), surface(surfaceColor, accent, 2, 10))
                addState(intArrayOf(android.R.attr.state_selected), surface(highlight, accent, 1, 10))
                addState(intArrayOf(), surface(NewsReaderPalette.panel, line, 1, 10))
            }
            setOnClickListener { action() }
        }

    private fun showSettings() {
        val dialog = Dialog(this)
        val check = headerButton(getString(R.string.check_update)) {
            dialog.dismiss()
            AppUpdater.checkAndPrompt(this, lifecycleScope, AppUpdateSettings.REPOSITORY)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(points(26), points(22), points(26), points(22))
            background = surface(surfaceColor, line, 1, 16)
            addView(label(getString(R.string.library_settings), 23f, ink, bold = true), block(bottom = 10))
            addView(label(getString(R.string.library_current_version, BuildConfig.VERSION_NAME), 17f, muted), block(bottom = 18))
            addView(check, LinearLayout.LayoutParams(MATCH_PARENT, points(50)))
        }
        dialog.setContentView(content)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
        dialog.window?.setLayout(points(440), WRAP_CONTENT)
        check.requestFocus()
    }

    private fun updateSourceGroups(snapshot: List<NewsStory>, oldSource: String?) {
        val groups = snapshot.groupBy(NewsStory::sourceId)
        val orderedGroups = newsSourceOrder.mapNotNull(groups::get)
        sourceTitles = listOf("全部") + orderedGroups.map { it.first().source }
        sourceGroups = listOf(snapshot) + orderedGroups
        selectedSource = sourceTitles.indexOf(oldSource).takeIf { it >= 0 }
            ?: selectedSource.coerceIn(sourceGroups.indices)
        sourceTabIds = sourceGroups.map { View.generateViewId() }
        stories = sourceGroups[selectedSource]
    }

    private fun selectSource(index: Int) {
        focusHandler.removeCallbacks(commitSourceFocus)
        pendingSourcePosition = null
        if (index !in sourceGroups.indices || index == selectedSource) return
        clearPendingStory()
        val previous = selectedSource
        selectedSource = index
        selected = 0
        stories = sourceGroups[index]
        sourceTabs.findViewHolderForAdapterPosition(previous)?.itemView?.isSelected = false
        sourceTabs.findViewHolderForAdapterPosition(index)?.itemView?.isSelected = true
        renderStoryRows()
    }

    private class StoryHolder(val row: NewsStoryRow) : RecyclerView.ViewHolder(row)

    private inner class StoryAdapter : RecyclerView.Adapter<StoryHolder>() {
        override fun getItemCount() = stories.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StoryHolder {
            val row = NewsStoryRow(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            }
            val holder = StoryHolder(row)
            row.setOnFocusChangeListener { _, focused ->
                val index = holder.bindingAdapterPosition
                if (focused && index != RecyclerView.NO_POSITION) scheduleStory(index)
            }
            row.setOnClickListener {
                val index = holder.bindingAdapterPosition
                if (index != RecyclerView.NO_POSITION) {
                    clearPendingStory()
                    val url = stories[index].url
                    select(index, reopen = model.page.value is NewsPageState.Failed && model.page.value.url == url)
                    row.requestFocus()
                }
            }
            return holder
        }

        override fun onBindViewHolder(holder: StoryHolder, position: Int) {
            holder.row.bind(stories[position])
            holder.row.isActivated = position == selected
        }
    }

    private class SourceTabHolder(val label: TextView) : RecyclerView.ViewHolder(label)

    private inner class SourceTabsAdapter : RecyclerView.Adapter<SourceTabHolder>() {
        override fun getItemCount(): Int = sourceGroups.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SourceTabHolder {
            lateinit var holder: SourceTabHolder
            val button = headerButton("") {
                val index = holder.bindingAdapterPosition
                if (index != RecyclerView.NO_POSITION) selectSource(index)
            }.apply {
                layoutParams = RecyclerView.LayoutParams(WRAP_CONTENT, MATCH_PARENT)
                isFocusableInTouchMode = true
                setOnFocusChangeListener { _, focused ->
                    val index = holder.bindingAdapterPosition
                    if (focused && index != RecyclerView.NO_POSITION) scheduleSource(index)
                }
            }
            holder = SourceTabHolder(button)
            return holder
        }

        override fun onBindViewHolder(holder: SourceTabHolder, position: Int) {
            holder.label.apply {
                id = sourceTabIds[position]
                text = sourceTitles[position]
                isSelected = position == selectedSource
            }
        }
    }

    private val webFocusScript by lazy {
        assets.open("news-reader-web-focus.js").bufferedReader().use { it.readText() }
    }
    private val articlePresentationScript by lazy {
        assets.open("news-reader-presentation.js").bufferedReader().use { it.readText() }
    }
    private val zhihuPrefetchScript by lazy {
        assets.open("news-reader-zhihu-prefetch.js").bufferedReader().use { it.readText() }
    }

    private fun installWebFocus(browser: WebView, url: String) {
        if (Uri.parse(url).scheme !in listOf("http", "https")) return
        browser.evaluateJavascript(webFocusScript + "\n" + zhihuPrefetchScript +
            "\nwindow.todayNewsWebFocus?.setActive(${browser.hasFocus()});", null)
    }

    private fun createReader() = WebView(this).apply {
        id = View.generateViewId()
        isFocusable = false
        setBackgroundColor(surfaceColor)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, true)
        }
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mediaPlaybackRequiresUserGesture = true
        settings.textZoom = 100
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                this, articlePresentationScript, setOf("*")
            )
        }
        setOnFocusChangeListener { _, focused ->
            if (!focused) resetReaderScroll()
            evaluateJavascript("window.todayNewsWebFocus?.setActive($focused);", null)
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.scheme !in listOf("https", "http")

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                if (view === webView && readerRequest != null) activeDocument = url
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                if (view !== webView) return
                installWebFocus(view, url)
                revealArticle(view, url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (view !== webView) return
                installWebFocus(view, url)
                revealArticle(view, url)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (view === webView && request.isForMainFrame && request.url.toString() == activeDocument) {
                    completePage("暂时无法打开此页面")
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, error: WebResourceResponse) {
                if (view === webView && request.isForMainFrame && request.url.toString() == activeDocument) {
                    completePage("来源网页暂不可用（HTTP ${error.statusCode}）")
                }
            }
        }
    }

    private fun revealArticle(browser: WebView, url: String) {
        val request = readerRequest?.takeIf {
            activeDocument == url || (browser.originalUrl == it.url && browser.url == url)
        }
        if (Uri.parse(url).scheme !in listOf("http", "https")) {
            if (request != null) completePage()
            return
        }
        val applyPresentation = articlePresentationScript.trim().removeSuffix(";")
        browser.evaluateJavascript("($applyPresentation) ? location.href : null") { result ->
            if (result == null || result == "null" || request == null || browser !== webView ||
                readerRequest !== request) {
                return@evaluateJavascript
            }
            val presentedUrl = JSONTokener(result).nextValue() as? String ?: return@evaluateJavascript
            browser.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    if (browser === webView && readerRequest === request &&
                        (activeDocument == url || browser.url == presentedUrl)) {
                        completePage(rootUrl = presentedUrl)
                    }
                }
            })
        }
    }

    private fun showReaderPlaceholder() {
        sourceLabel.text = ""
        detailTitle.text = ""
        if (currentCoverUrl != null) CardImageLoader.clear(cover)
        cover.visibility = View.GONE
        currentCoverUrl = null
        webView?.isFocusable = false
        readerStatus.show("", loading = false)
    }

    private fun renderPage(state: NewsPageState) {
        val browser = webView ?: return
        when (state) {
            NewsPageState.Idle -> showReaderPlaceholder()
            is NewsPageState.Loading -> {
                if (readerRequest == state) return
                cancelPageLoad(browser)
                readerRequest = state
                browser.isFocusableInTouchMode = true
                if (readerStatus.hasFocus()) browser.requestFocus()
                readerStatus.show("正在加载网页", loading = true)
                activeDocument = state.url
                val timeout = Runnable { completePage("来源网页加载超时") }
                loadTimeout = timeout
                browser.postDelayed(timeout, 14_000L)
                browser.loadUrl(state.url)
            }
            is NewsPageState.Ready -> readerStatus.visibility = View.GONE
            is NewsPageState.Failed -> {
                readerStatus.show("${state.message} · 按确定重试", loading = false) {
                    model.openArticle(state.url, reload = true)
                }
                if (browser.hasFocus()) readerStatus.requestFocus()
            }
        }
    }

    private fun completePage(error: String? = null, rootUrl: String? = null) {
        val request = readerRequest ?: return
        readerRequest = null
        activeDocument = null
        val browser = webView ?: return
        loadTimeout?.let(browser::removeCallbacks)
        loadTimeout = null
        if (error != null) browser.stopLoading()
        if (rootUrl != null) {
            articleRootUrl = rootUrl
            browser.clearHistory()
        }
        model.finishArticle(request, error)
    }

    private fun cancelPageLoad(browser: WebView) {
        resetReaderScroll()
        loadTimeout?.let(browser::removeCallbacks)
        loadTimeout = null
        readerRequest = null
        activeDocument = null
        articleRootUrl = null
        browser.stopLoading()
    }

    private fun releaseReader() {
        webView?.let { browser ->
            cancelPageLoad(browser)
            (browser.parent as? ViewGroup)?.removeView(browser)
            browser.destroy()
        }
        webView = null
    }

    override fun onDestroy() {
        if (::root.isInitialized && root.viewTreeObserver.isAlive) {
            root.viewTreeObserver.removeOnGlobalFocusChangeListener(updateReaderFocus)
        }
        clearPendingFocus()
        releaseReader()
        super.onDestroy()
    }

    override fun onPause() {
        resetReaderScroll()
        super.onPause()
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) =
        newsReaderLabel(value, size, color, bold)

    private fun block(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        topMargin = points(top)
        bottomMargin = points(bottom)
    }

    private fun divider(parent: LinearLayout, top: Int) {
        parent.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(MATCH_PARENT, points(1)).apply {
            topMargin = points(top)
        })
    }

    private fun surface(fill: Int, border: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(points(stroke), border)
        cornerRadius = points(radius).toFloat()
    }

    private fun points(value: Int) = resources.designPoints(value.toFloat())
}
