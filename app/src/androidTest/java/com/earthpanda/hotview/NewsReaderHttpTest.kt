package com.earthpanda.hotview

import android.webkit.WebView
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NewsReaderHttpTest {
    @Test fun httpDocumentsFinishAndTransportFailuresRemainActionable() {
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val workers = Executors.newCachedThreadPool()
        workers.execute {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                workers.execute {
                    socket.use {
                        val input = it.getInputStream().bufferedReader()
                        val path = input.readLine()?.split(' ')?.getOrNull(1) ?: return@use
                        while (!input.readLine().isNullOrEmpty()) { }
                        if (path == "/disconnect") return@use
                        if (path == "/slow") {
                            try { Thread.sleep(20_000) } catch (_: InterruptedException) { }
                            return@use
                        }
                        val status = when (path) {
                            "/403" -> 403
                            "/503" -> 503
                            "/404" -> 404
                            else -> 200
                        }
                        val body = if (status == 403 || status == 503) {
                            "<html><body>Checking browser<script>" +
                                "setTimeout(()=>location.replace('/ok'),250)</script></body></html>"
                        } else if (status == 404) {
                            "<html><body>404: Article not found</body></html>"
                        } else {
                            "<html><body>Article loaded</body></html>"
                        }
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        val header = "HTTP/1.1 $status Response\r\nContent-Type: text/html; charset=utf-8\r\n" +
                            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        runCatching {
                            it.getOutputStream().apply {
                                write(header.toByteArray(Charsets.US_ASCII))
                                write(bytes)
                                flush()
                            }
                        }
                    }
                }
            }
        }
        try {
            ActivityScenario.launch(NewsReaderActivity::class.java).use { scenario ->
                // Let the initial cached feed settle before requesting independent fixture pages.
                awaitCondition(scenario) { model(it).state.value is NewsFeedState.Ready }
                val base = "http://127.0.0.1:${server.localPort}"
                for (status in listOf(403, 503)) {
                    scenario.onActivity { model(it).openArticle("$base/$status", reload = true) }
                    awaitCondition(scenario) { browser(it).url == "$base/ok" }
                    awaitBody(scenario, "\"Article loaded\"")
                }
                scenario.onActivity { model(it).openArticle("$base/404", reload = true) }
                awaitCondition(scenario) { model(it).page.value is NewsPageState.Ready }
                awaitBody(scenario, "\"404: Article not found\"")

                scenario.onActivity { model(it).openArticle("$base/disconnect", reload = true) }
                awaitCondition(scenario) { model(it).page.value is NewsPageState.Failed }
                scenario.onActivity {
                    assertEquals("暂时无法打开此页面", (model(it).page.value as NewsPageState.Failed).message)
                }
                scenario.onActivity { model(it).openArticle("$base/slow", reload = true) }
                awaitCondition(scenario, 18_000) { model(it).page.value is NewsPageState.Failed }
                scenario.onActivity {
                    assertEquals("来源网页加载超时", (model(it).page.value as NewsPageState.Failed).message)
                }
            }
        } finally {
            server.close()
            workers.shutdownNow()
        }
    }

    private fun model(activity: NewsReaderActivity) =
        ViewModelProvider(activity)[NewsFeedViewModel::class.java]

    private fun browser(activity: NewsReaderActivity) = NewsReaderActivity::class.java
        .getDeclaredField("webView").apply { isAccessible = true }.get(activity) as WebView

    private fun body(scenario: ActivityScenario<NewsReaderActivity>): String? {
        val result = AtomicReference<String>()
        val ready = CountDownLatch(1)
        scenario.onActivity {
            browser(it).evaluateJavascript("document.body.innerText.trim()") { text ->
                result.set(text)
                ready.countDown()
            }
        }
        assertTrue("Web document did not respond", ready.await(5, TimeUnit.SECONDS))
        return result.get()
    }

    private fun awaitBody(scenario: ActivityScenario<NewsReaderActivity>, expected: String) {
        val deadline = android.os.SystemClock.elapsedRealtime() + 10_000
        do {
            if (body(scenario) == expected) return
            Thread.sleep(100)
        } while (android.os.SystemClock.elapsedRealtime() < deadline)
        assertEquals(expected, body(scenario))
    }

    private fun awaitCondition(
        scenario: ActivityScenario<NewsReaderActivity>,
        timeout: Long = 10_000,
        condition: (NewsReaderActivity) -> Boolean,
    ) {
        val deadline = android.os.SystemClock.elapsedRealtime() + timeout
        do {
            var done = false
            scenario.onActivity { done = condition(it) }
            if (done) return
            Thread.sleep(100)
        } while (android.os.SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("Reader state did not settle within $timeout ms")
    }
}
