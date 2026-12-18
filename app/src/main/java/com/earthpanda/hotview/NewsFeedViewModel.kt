package com.earthpanda.hotview

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.util.AtomicFile
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal val newsSourceOrder = listOf(
    "ifeng",
    "zhihu",
    "baidu",
    "toutiao",
    "tieba",
    "wallstreetcn-hot",
    "cls-hot",
    "thepaper",
)

internal data class NewsStory(
    val sourceId: String,
    val source: String,
    val title: String,
    val url: String,
    val sortTime: Instant,
    val imageUrl: String?,
)

internal sealed interface NewsFeedState {
    data object Loading : NewsFeedState
    data object Unavailable : NewsFeedState
    data class Ready(val generatedAt: String, val stories: List<NewsStory>) : NewsFeedState {
        fun isToday() = Instant.parse(generatedAt).atZone(NEWS_ZONE).toLocalDate() == LocalDate.now(NEWS_ZONE)
    }
}

internal sealed interface NewsPageState {
    val url: String?
    data object Idle : NewsPageState { override val url: String? = null }
    data class Loading(override val url: String, val request: Long) : NewsPageState
    data class Ready(override val url: String) : NewsPageState
    data class Failed(override val url: String, val message: String) : NewsPageState
}

internal class NewsFeedViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as HotViewApplication).newsFeedRepository
    private val mutableState = MutableStateFlow<NewsFeedState>(NewsFeedState.Loading)
    val state = mutableState.asStateFlow()
    private val mutablePage = MutableStateFlow<NewsPageState>(NewsPageState.Idle)
    val page = mutablePage.asStateFlow()
    private var pageRequest = 0L
    private var refreshJob: Job? = null
    private var lastAttempt: Long? = null

    fun refresh(force: Boolean = false) {
        if (refreshJob?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        if (!force && lastAttempt?.let { now - it < TimeUnit.MINUTES.toMillis(5) } == true) return
        refreshJob = viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) { repository.cachedToday() }
            if (cached != null) {
                mutableState.value = cached.state
                if (!force && System.currentTimeMillis() < cached.checkedAt + NEWS_REFRESH_INTERVAL) return@launch
            } else {
                mutableState.value = NewsFeedState.Loading
            }
            lastAttempt = now
            val refreshed = withContext(Dispatchers.IO) { repository.refresh(cached) }
            mutableState.value = refreshed ?: cached?.state?.takeIf { it.isToday() } ?: NewsFeedState.Unavailable
        }
    }

    fun openArticle(url: String, reload: Boolean = false) {
        if (!reload && url == mutablePage.value.url) return
        mutablePage.value = NewsPageState.Loading(url, ++pageRequest)
    }

    fun finishArticle(request: NewsPageState.Loading, error: String? = null) {
        if (mutablePage.value != request) return
        mutablePage.value = if (error == null) NewsPageState.Ready(request.url)
        else NewsPageState.Failed(request.url, error)
    }

    fun clearArticle() {
        mutablePage.value = NewsPageState.Idle
    }
}

private val NEWS_ZONE = ZoneId.of("Asia/Shanghai")
internal val NEWS_REFRESH_INTERVAL = TimeUnit.HOURS.toMillis(1)
private const val FEED_URL = "https://earthpanda.github.io/hotview-custom/client.json"

internal class NewsFeedRepository(file: File) {
    private val cache = AtomicFile(file)
    private val refreshLock = Any()
    private val rejectedArticleHost = "governor.mo.gov"

    data class Cached(
        val payload: JSONObject,
        val state: NewsFeedState.Ready,
        val checkedAt: Long,
        val etag: String?,
    )

    @Synchronized
    fun cachedToday(): Cached? = decodeSafely {
        val wrapper = JSONObject(cache.readFully().toString(Charsets.UTF_8))
        val payload = wrapper.getJSONObject("feed")
        val state = decode(payload) ?: return@decodeSafely null
        Cached(payload, state, wrapper.getLong("checkedAt"), wrapper.optString("etag").ifEmpty { null })
    }

    fun refresh(previous: Cached?): NewsFeedState.Ready? = synchronized(refreshLock) {
        val current = cachedToday()
        if (current != null && (previous == null || current.checkedAt > previous.checkedAt)) {
            return@synchronized current.state
        }
        decodeSafely {
            val connection = URL(FEED_URL).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            val checkedAt = System.currentTimeMillis()
            try {
                connection.connectTimeout = 8_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/json")
                previous?.etag?.let { connection.setRequestProperty("If-None-Match", it) }
                val status = connection.responseCode
                val cached = when (status) {
                    HttpURLConnection.HTTP_NOT_MODIFIED -> previous?.copy(checkedAt = checkedAt)
                    HttpURLConnection.HTTP_OK -> {
                        val payload = connection.inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
                        decode(payload)?.let { Cached(payload, it, checkedAt, connection.getHeaderField("ETag")) }
                    }
                    else -> {
                        Log.w("NewsFeed", "Pages request returned HTTP $status")
                        null
                    }
                } ?: return@decodeSafely null
                if (!cached.state.isToday()) return@decodeSafely null
                try {
                    save(cached)
                } catch (_: IOException) {
                    // Reading stays available if local storage is full or unavailable.
                }
                cached.state
            } finally {
                connection.disconnect()
            }
        }
    }

    @Synchronized
    private fun save(cached: Cached) {
        val wrapper = JSONObject().put("feed", cached.payload)
            .put("checkedAt", cached.checkedAt).put("etag", cached.etag)
        val output = cache.startWrite()
        try {
            output.write(wrapper.toString().toByteArray(Charsets.UTF_8))
        } catch (error: IOException) {
            cache.failWrite(output)
            throw error
        }
        cache.finishWrite(output)
    }

    private fun decode(feed: JSONObject): NewsFeedState.Ready? {
        if (feed.optInt("schemaVersion") != 1) return null
        val generated = OffsetDateTime.parse(feed.getString("generatedAt")).toInstant()
        if (generated.atZone(NEWS_ZONE).toLocalDate() != LocalDate.now(NEWS_ZONE)) return null
        val sources = feed.getJSONArray("sources")
        val stories = buildList {
            for (sourceIndex in 0 until sources.length()) {
                val source = sources.getJSONObject(sourceIndex)
                val id = source.getString("id")
                if (id !in newsSourceOrder) continue
                val name = source.getString("name")
                val items = source.getJSONArray("items")
                for (itemIndex in 0 until items.length()) {
                    val item = items.getJSONObject(itemIndex)
                    val url = item.getString("url")
                    if (!isWebUrl(url) || Uri.parse(url).host == rejectedArticleHost) continue
                    val publishedAt = item.optString("publishedAt").takeIf { it.isNotBlank() && it != "null" }
                    val sourceTime = source.optLong("updatedTime")
                        .takeIf { it > 0 }?.let(Instant::ofEpochMilli) ?: generated
                    add(NewsStory(
                        sourceId = id,
                        source = name,
                        title = item.getString("title"),
                        url = url,
                        sortTime = parseSortTime(item.optString("firstSeenAt"), publishedAt) ?: sourceTime,
                        imageUrl = item.optString("imageUrl").takeIf(::isWebUrl),
                    ))
                }
            }
        }
        return if (stories.isEmpty()) null
        else NewsFeedState.Ready(generated.toString(), stories.sortedByDescending(NewsStory::sortTime))
    }

    private fun parseSortTime(firstSeenAt: String, publishedAt: String?): Instant? =
        runCatching { OffsetDateTime.parse(firstSeenAt).toInstant() }.getOrNull()
            ?: publishedAt?.let {
                runCatching { Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(it)) }.getOrNull()
            }

    private fun isWebUrl(value: String): Boolean {
        val uri = Uri.parse(value)
        return (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
    }

    private inline fun <T> decodeSafely(block: () -> T?): T? = try {
        block()
    } catch (error: IOException) {
        if (error !is java.io.FileNotFoundException) Log.w("NewsFeed", "Feed I/O: ${error.javaClass.simpleName}")
        null
    } catch (error: JSONException) {
        Log.w("NewsFeed", "Invalid feed JSON: ${error.message}")
        null
    } catch (error: DateTimeParseException) {
        Log.w("NewsFeed", "Invalid feed timestamp: ${error.message}")
        null
    }
}
