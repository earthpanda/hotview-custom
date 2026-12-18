package com.earthpanda.hotview

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NewsHomeServiceTest {
    @Test fun newsScreenStarts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, NewsReaderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        try {
            assertTrue(activity is NewsReaderActivity)
            assertTrue(!activity.isFinishing)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun serviceReturnsUsableNewsGrid() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val launcher = ComponentName(context, NewsReaderActivity::class.java)
        val info = context.packageManager.getActivityInfo(launcher, PackageManager.GET_META_DATA)
        assertEquals(1, info.metaData.getInt("com.gentv.tv.home.PROTOCOL_MAJOR"))
        assertEquals(NewsHomeContentService::class.java.name, info.metaData.getString("com.gentv.tv.home.CONTENT_SERVICE"))
        assertTrue(info.metaData.getInt("com.gentv.tv.home.DEFAULT_GRID") != 0)

        val handlerThread = HandlerThread("news-home-test").apply { start() }
        val responses = ArrayBlockingQueue<Message>(1)
        val reply = Messenger(Handler(handlerThread.looper) { message ->
            responses.offer(Message.obtain(message))
            true
        })
        val connected = CountDownLatch(1)
        val binder = AtomicReference<IBinder>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                binder.set(service)
                connected.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        assertTrue(context.bindService(Intent(context, NewsHomeContentService::class.java), connection, Context.BIND_AUTO_CREATE))
        try {
            assertTrue(connected.await(10, TimeUnit.SECONDS))
            val request = Message.obtain(null, 1).apply {
                arg1 = 42
                replyTo = reply
                data = Bundle().apply {
                    putInt("protocolMajor", 1)
                    putString("component", launcher.flattenToShortString())
                    putBoolean("mediaGrid", true)
                }
            }
            Messenger(binder.get()).send(request)
            val response = responses.poll(10, TimeUnit.SECONDS)
            assertNotNull(response)
            assertEquals(2, response.what)
            assertEquals(42, response.arg1)
            val grid = JSONObject(response.data.getString("snapshot")!!)
            assertEquals(1, grid.getInt("protocolMajor"))
            val items = grid.getJSONArray("items")
            assertEquals(9, items.length())
            for (index in 0 until items.length()) {
                val item = items.getJSONObject(index)
                assertEquals(launcher.flattenToShortString(), item.getString("activity"))
                assertTrue(item.getString("actionId").isNotBlank())
                assertTrue(item.getString("image").isNotBlank())
            }
        } finally {
            context.unbindService(connection)
            handlerThread.quitSafely()
        }
    }
}
