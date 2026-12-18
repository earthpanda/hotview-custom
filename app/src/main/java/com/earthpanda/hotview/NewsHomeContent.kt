package com.earthpanda.hotview

import android.content.ComponentName
import android.content.Context
import com.earthpanda.hotview.homecontent.NewsHomeArtwork
import java.security.MessageDigest
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

internal data class NewsHomeTarget(val sourceId: String, val story: NewsStory? = null)

internal object NewsHomeContent {
    const val ACTION_EXTRA = "com.gentv.tv.home.ACTION_ID"
    private const val PREFS = "news_home_articles"
    private const val ARTICLES = "articles"
    private val sourceNames = mapOf(
        "all" to "总榜",
        "baidu" to "百度热搜",
        "zhihu" to "知乎",
        "toutiao" to "今日头条",
        "ifeng" to "凤凰网",
        "thepaper" to "澎湃新闻",
    )

    private data class Slot(val id: String, val sourceId: String, val title: String, val artwork: Int, val group: String? = null)

    private val slots = listOf(
        Slot("baidu", "baidu", "百度热搜", R.drawable.news_home_baidu),
        Slot("zhihu", "zhihu", "知乎", R.drawable.news_home_zhihu),
        Slot("toutiao", "toutiao", "今日头条", R.drawable.news_home_toutiao),
        Slot("ifeng-1", "ifeng", "凤凰网", R.drawable.news_home_ifeng, "凤凰网"),
        Slot("ifeng-2", "ifeng", "凤凰网", R.drawable.news_home_ifeng, "凤凰网"),
        Slot("ifeng-3", "ifeng", "凤凰网", R.drawable.news_home_ifeng, "凤凰网"),
        Slot("thepaper-1", "thepaper", "澎湃新闻", R.drawable.news_home_thepaper, "澎湃新闻"),
        Slot("thepaper-2", "thepaper", "澎湃新闻", R.drawable.news_home_thepaper, "澎湃新闻"),
        Slot("thepaper-3", "thepaper", "澎湃新闻", R.drawable.news_home_thepaper, "澎湃新闻"),
    )

    @Synchronized
    fun target(context: Context, action: String?): NewsHomeTarget? {
        val parts = action?.split(':') ?: return null
        val source = parts.getOrNull(1)?.takeIf(sourceNames::containsKey) ?: return null
        if (parts.size == 2 && parts[0] == "source") return NewsHomeTarget(source)
        if (parts.size != 3 || parts[0] != "article" || !parts[2].matches(Regex("[0-9a-f]{32}"))) return null
        val item = storedStories(context).firstOrNull {
            digest(it.url) == parts[2] && (source == "all" || it.sourceId == source)
        }
        return NewsHomeTarget(source, item)
    }

    @Synchronized
    fun snapshot(context: Context, stories: List<NewsStory>, grid: Boolean): String {
        val selected = listOf(
            stories.firstOrNull { it.sourceId == "baidu" },
            stories.firstOrNull { it.sourceId == "zhihu" },
            stories.firstOrNull { it.sourceId == "toutiao" },
        ) + listOf("ifeng", "thepaper").flatMap { source ->
            val group = stories.filter { it.sourceId == source }.take(3)
            List(3) { group.getOrNull(it) }
        }
        saveStories(context, selected.filterNotNull())
        val launcher = ComponentName(context, NewsReaderActivity::class.java).flattenToShortString()
        var waitingForArtwork = false
        val items = JSONArray()
        slots.forEachIndexed { index, slot ->
            if (!grid && index >= 6) return@forEachIndexed
            val story = selected[index]
            val artwork = story?.let { NewsHomeArtwork.uri(context, it) }
            if (story != null && artwork == null && NewsHomeArtwork.prepare(context, story)) waitingForArtwork = true
            val action = if (story == null) "source:${slot.sourceId}" else "article:${slot.sourceId}:${digest(story.url)}"
            val item = JSONObject()
                .put("id", slot.id)
                .put("title", (story?.title ?: slot.title).safeTitle())
                .put("activity", launcher)
                .put("actionId", action)
                .put("image", artwork ?: "android.resource://${context.packageName}/${slot.artwork}")
            if (index < 3 && story != null) item.put("subtitle", slot.title)
            if (index in 1..2) item.put("showCaption", true)
            slot.group?.let { item.put("group", it).put("imageAsBackground", true) }
            items.put(item)
        }
        return JSONObject()
            .put("protocolMajor", 1)
            .put("snapshotId", digest(items.toString()))
            .put("template", if (grid) "media_grid" else "media_row")
            .put("title", context.getString(R.string.app_name))
            .put("privacy", "public")
            .put("ttlSeconds", if (stories.isEmpty() || waitingForArtwork) 8 else 30)
            .put("items", items)
            .toString()
    }

    private fun saveStories(context: Context, recent: List<NewsStory>) {
        val stories = linkedMapOf<String, NewsStory>()
        for (story in storedStories(context) + recent) {
            val key = digest(story.url)
            stories.remove(key)
            stories[key] = story
        }
        val saved = JSONArray()
        stories.values.toList().takeLast(80).forEach { story ->
            saved.put(JSONObject().put("sourceId", story.sourceId).put("source", story.source)
                .put("title", story.title).put("url", story.url).put("time", story.sortTime.toString())
                .put("image", story.imageUrl ?: ""))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(ARTICLES, saved.toString()).apply()
    }

    private fun storedStories(context: Context): List<NewsStory> {
        val data = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ARTICLES, "[]")
        val array = runCatching { JSONArray(data) }.getOrElse { JSONArray() }
        return (0 until array.length()).mapNotNull { index ->
            runCatching {
                val item = array.getJSONObject(index)
                NewsStory(item.getString("sourceId"), item.getString("source"), item.getString("title"),
                    item.getString("url"), Instant.parse(item.getString("time")), item.optString("image").ifBlank { null })
            }.getOrNull()
        }
    }

    private fun digest(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private fun String.safeTitle(): String = filter {
        !it.isISOControl() && it !in '\u202a'..'\u202e' && it !in '\u2066'..'\u2069'
    }.trim().take(80).ifBlank { "今日热搜" }
}
