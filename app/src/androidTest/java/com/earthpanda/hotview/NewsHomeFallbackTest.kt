package com.earthpanda.hotview

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.earthpanda.hotview.homecontent.DeskArtProvider
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NewsHomeFallbackTest {
    @Test fun defaultsRemainUsableAndArtworkReplacesOnlyItsSlot() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefsName = "news-home-test-${UUID.randomUUID()}"
        val context = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences(prefsName, mode)
        }
        val url = "https://example.invalid/question/${UUID.randomUUID()}"
        val story = NewsStory("zhihu", "知乎", "示例新闻", url, Instant.parse("2026-01-01T00:00:00Z"), null)
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
            .take(10).joinToString("") { "%02x".format(it) }
        val artwork = File(DeskArtProvider.artDir(app.cacheDir), "news-$hash.jpg")
        var createdArtwork = false
        try {
            val defaults = JSONObject(NewsHomeContent.snapshot(context, emptyList(), grid = true)).getJSONArray("items")
            assertEquals(9, defaults.length())
            assertEquals("source:baidu", defaults.getJSONObject(0).getString("actionId"))
            assertEquals("source:zhihu", defaults.getJSONObject(1).getString("actionId"))
            assertEquals("source:toutiao", defaults.getJSONObject(2).getString("actionId"))
            for (index in 0..2) {
                val uri = Uri.parse(defaults.getJSONObject(index).getString("image"))
                assertEquals("android.resource", uri.scheme)
                app.contentResolver.openInputStream(uri).use { assertTrue(it != null && it.read() >= 0) }
            }

            val missing = JSONObject(NewsHomeContent.snapshot(context, listOf(story), grid = true))
                .getJSONArray("items").getJSONObject(1)
            assertEquals("android.resource", Uri.parse(missing.getString("image")).scheme)
            artwork.parentFile!!.mkdirs()
            assertTrue(artwork.createNewFile())
            createdArtwork = true
            val bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            try {
                artwork.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it)) }
            } finally {
                bitmap.recycle()
            }
            val ready = JSONObject(NewsHomeContent.snapshot(context, listOf(story), grid = true))
                .getJSONArray("items").getJSONObject(1)
            assertEquals(missing.getString("id"), ready.getString("id"))
            assertEquals(missing.getString("actionId"), ready.getString("actionId"))
            assertEquals(missing.getString("title"), ready.getString("title"))
            val readyUri = Uri.parse(ready.getString("image"))
            assertEquals("content", readyUri.scheme)
            app.contentResolver.openInputStream(readyUri).use { assertTrue(it != null && it.read() >= 0) }
        } finally {
            if (createdArtwork) artwork.delete()
            app.deleteSharedPreferences(prefsName)
        }
    }
}
