package com.earthpanda.hotview

import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class NewsHomeContentService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val messenger = Messenger(Handler(Looper.getMainLooper(), ::reply))
    private val refreshing = AtomicBoolean(false)

    override fun onBind(intent: Intent) = messenger.binder

    private fun reply(request: Message): Boolean {
        val caller = request.replyTo ?: return true
        val launcher = ComponentName(this, NewsReaderActivity::class.java)
        if (request.what != 1 || request.data.getInt("protocolMajor") != 1 ||
            request.data.getString("component")?.let(ComponentName::unflattenFromString) != launcher
        ) return true
        val token = request.arg1
        val grid = request.data.getBoolean("mediaGrid")
        scope.launch {
            val repository = (application as HotViewApplication).newsFeedRepository
            val cached = repository.cachedToday()
            val snapshot = NewsHomeContent.snapshot(applicationContext, cached?.state?.stories.orEmpty(), grid)
            try {
                caller.send(Message.obtain(null, 2).apply {
                    arg1 = token
                    data = Bundle().apply { putString("snapshot", snapshot) }
                })
            } catch (_: RemoteException) {
                return@launch
            }
            if ((cached == null || System.currentTimeMillis() >= cached.checkedAt + NEWS_REFRESH_INTERVAL) &&
                refreshing.compareAndSet(false, true)
            ) {
                try {
                    repository.refresh(cached)
                } finally {
                    refreshing.set(false)
                }
            }
        }
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
