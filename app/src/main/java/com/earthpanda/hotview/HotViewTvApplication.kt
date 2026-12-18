package com.earthpanda.hotview

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.example.appupdater.AppUpdater
import java.io.File
import kotlinx.coroutines.launch

class HotViewApplication : Application() {
    internal val newsFeedRepository by lazy { NewsFeedRepository(File(filesDir, "today-news.json")) }

    override fun onCreate() {
        super.onCreate()
        AppUpdater.cleanupInstalled(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0

            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) {
                    (activity as? ComponentActivity)?.let { page ->
                        page.lifecycleScope.launch {
                            page.lifecycle.withResumed {
                                AppUpdater.checkAndPrompt(page, page.lifecycleScope, AppUpdateSettings.REPOSITORY, interactive = false)
                            }
                        }
                    }
                }
            }

            override fun onActivityStopped(activity: Activity) { started-- }
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
