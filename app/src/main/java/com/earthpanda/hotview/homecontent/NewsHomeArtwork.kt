package com.earthpanda.hotview.homecontent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.text.Html
import android.util.LruCache
import com.earthpanda.hotview.NewsStory
import java.io.File
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

@OptIn(ExperimentalCoroutinesApi::class)
internal object NewsHomeArtwork {
    private const val MAX_HTML_BYTES = 1024L * 1024
    private const val MAX_IMAGE_BYTES = 2L * 1024 * 1024
    private const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36"
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).callTimeout(8, TimeUnit.SECONDS).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(3))
    private val inFlight = mutableSetOf<String>()
    private val retryAfter = LruCache<String, Long>(96)
    private val tags = Regex("<meta\\s+[^>]*>", RegexOption.IGNORE_CASE)
    private val attributes = Regex("([\\w:-]+)\\s*=\\s*(['\"])(.*?)\\2", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val boardData = Regex("<!--s-data:(.*?)-->", RegexOption.DOT_MATCHES_ALL)
    private val sourceImages: Map<String, (NewsStory) -> String?> = mapOf(
        "baidu" to ::baiduImage,
        "zhihu" to ::zhihuImage,
        "toutiao" to ::toutiaoImage,
    )

    fun uri(context: Context, story: NewsStory): String? {
        val name = fileName(story.url)
        val file = File(DeskArtProvider.artDir(context.cacheDir), name)
        if (!file.isFile) return null
        file.setLastModified(System.currentTimeMillis())
        return DeskArtProvider.uri(context.packageName, name).toString()
    }

    @Synchronized
    fun prepare(context: Context, story: NewsStory): Boolean {
        if (uri(context, story) != null) return false
        if (story.url in inFlight) return true
        if ((retryAfter.get(story.url) ?: 0) > SystemClock.elapsedRealtime()) return false
        inFlight.add(story.url)
        val app = context.applicationContext
        scope.launch {
            val ready = runCatching { download(app, story) }.getOrDefault(false)
            synchronized(this@NewsHomeArtwork) {
                inFlight.remove(story.url)
                if (!ready) retryAfter.put(story.url, SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(5))
            }
        }
        return true
    }

    private fun download(context: Context, story: NewsStory): Boolean {
        val sourceImage = sourceImages[story.sourceId]
        val imageUrl = story.imageUrl
            ?: sourceImage?.let { runCatching { it(story) }.getOrNull() }
            ?: articleImage(story.url)
            ?: return false
        if (!isWebUrl(imageUrl)) return false
        val request = request(imageUrl)
        val bytes = client.newCall(request).execute().use { response ->
            val body = response.body ?: return false
            if (!response.isSuccessful || body.contentLength() > MAX_IMAGE_BYTES) return false
            val source = body.source()
            if (source.request(MAX_IMAGE_BYTES + 1)) return false
            source.readByteArray()
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..12000 || options.outHeight !in 1..12000) return false
        var sample = 1
        while (options.outWidth / sample > 1200 || options.outHeight / sample > 1200) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return false
        val directory = DeskArtProvider.artDir(context.cacheDir).apply { mkdirs() }
        val temp = File.createTempFile("news-", ".tmp", directory)
        try {
            temp.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 84, it)) return false }
            if (!temp.renameTo(File(directory, fileName(story.url)))) return false
        } finally {
            bitmap.recycle()
            temp.delete()
        }
        synchronized(this) {
            directory.listFiles { file -> file.name.startsWith("news-") && file.extension == "jpg" }
                ?.sortedByDescending(File::lastModified)?.drop(64)?.forEach(File::delete)
        }
        return true
    }

    private fun baiduImage(story: NewsStory): String? {
        val html = sourceText("https://top.baidu.com/board?tab=realtime", desktop = true) ?: return null
        val data = boardData.find(html)?.groupValues?.get(1) ?: return null
        val cards = JSONObject(data).optJSONObject("data")?.optJSONArray("cards") ?: return null
        for (cardIndex in 0 until cards.length()) {
            val items = cards.optJSONObject(cardIndex)?.optJSONArray("content") ?: continue
            for (itemIndex in 0 until items.length()) {
                val item = items.optJSONObject(itemIndex) ?: continue
                if (item.optString("rawUrl") == story.url) return item.optString("img").takeIf(::isWebUrl)
            }
        }
        return null
    }

    private fun zhihuImage(story: NewsStory): String? {
        val id = sourceItemId(story.url, "www.zhihu.com", "question") ?: return null
        val json = sourceText("https://www.zhihu.com/api/v3/feed/topstory/hot-list-web?limit=50&desktop=true")
            ?: return null
        val items = JSONObject(json).optJSONArray("data") ?: return null
        for (index in 0 until items.length()) {
            val target = items.optJSONObject(index)?.optJSONObject("target") ?: continue
            val url = target.optJSONObject("link")?.optString("url") ?: continue
            if (sourceItemId(url, "www.zhihu.com", "question") == id) {
                return target.optJSONObject("image_area")?.optString("url")?.takeIf(::isWebUrl)
            }
        }
        return null
    }

    private fun toutiaoImage(story: NewsStory): String? {
        val id = sourceItemId(story.url, "www.toutiao.com", "trending") ?: return null
        val json = sourceText("https://www.toutiao.com/hot-event/hot-board/?origin=toutiao_pc") ?: return null
        val items = JSONObject(json).optJSONArray("data") ?: return null
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (item.optString("ClusterIdStr") == id) {
                return item.optJSONObject("Image")?.optString("url")?.takeIf(::isWebUrl)
            }
        }
        return null
    }

    private fun sourceItemId(url: String, host: String, path: String): String? {
        val uri = Uri.parse(url)
        val segments = uri.pathSegments
        return segments.getOrNull(1)?.takeIf {
            uri.host == host && segments.size == 2 && segments[0] == path && it.isNotEmpty() && it.all(Char::isDigit)
        }
    }

    private fun sourceText(url: String, desktop: Boolean = false): String? {
        val builder = request(url).newBuilder()
        if (desktop) builder.header("User-Agent", DESKTOP_USER_AGENT)
        return client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) return null
            val source = response.body?.source() ?: return null
            source.request(MAX_HTML_BYTES)
            source.readUtf8(minOf(source.buffer.size, MAX_HTML_BYTES))
        }
    }

    private fun articleImage(url: String): String? {
        if (!isWebUrl(url)) return null
        val html = client.newCall(request(url)).execute().use { response ->
            if (!response.isSuccessful) return null
            val source = response.body?.source() ?: return null
            source.request(MAX_HTML_BYTES)
            source.readUtf8(minOf(source.buffer.size, MAX_HTML_BYTES))
        }
        for (tag in tags.findAll(html)) {
            val values = attributes.findAll(tag.value).associate { it.groupValues[1].lowercase() to it.groupValues[3] }
            val property = (values["property"] ?: values["name"])?.lowercase()
            if (property != "og:image" && property != "twitter:image") continue
            val value = values["content"] ?: continue
            val decoded = Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim()
            val resolved = runCatching { URL(URL(url), decoded).toString() }.getOrNull()
            if (resolved != null && isWebUrl(resolved)) return resolved
        }
        return null
    }

    private fun request(url: String) = Request.Builder().url(url)
        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
        .build()

    private fun isWebUrl(value: String): Boolean {
        val uri = Uri.parse(value)
        return uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank()
    }

    private fun fileName(url: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
            .take(10).joinToString("") { "%02x".format(it) }
        return "news-$hash.jpg"
    }
}
