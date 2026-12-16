package com.earthpanda.hotview

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.example.appupdater.AppUpdater
import com.earthpanda.hotview.homecontent.HomeDesk
import com.earthpanda.hotview.contract.ContentGateway
import com.earthpanda.hotview.data.DemoContentGateway
import com.earthpanda.hotview.data.AppCatalogSource
import com.earthpanda.hotview.data.AppRankSource
import com.earthpanda.hotview.data.AppSearchSource
import com.earthpanda.hotview.data.EpisodeSourceResolver
import com.earthpanda.hotview.data.HotViewAppEpisodeSource
import com.earthpanda.hotview.data.HotViewContentGateway
import com.earthpanda.hotview.data.HotViewHomeCatalog
import com.earthpanda.hotview.data.LocalLibrary
import com.earthpanda.hotview.data.LibraryDatabase
import com.earthpanda.hotview.data.PlaybackProgressStore
import com.earthpanda.hotview.data.SeriesEpisodeService
import com.earthpanda.hotview.data.SeriesPlaybackRepository
import com.earthpanda.hotview.data.SeriesServiceEpisodeSource
import com.earthpanda.hotview.data.SkydeadpengWebEpisodeSource
import com.earthpanda.hotview.data.aston314EpisodeSources
import com.earthpanda.hotview.data.skydeadpengEpisodeSources
import com.earthpanda.hotview.data.xycvip.XycvipEpisodeSource
import com.earthpanda.hotview.data.xycvip.XycvipCatalogSource
import com.earthpanda.hotview.hotview.HotViewAppApi
import com.earthpanda.hotview.hotview.HotViewAppApi.PlaybackRoute
import com.earthpanda.hotview.model.SeriesType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

class HotViewApplication : Application() {
    internal val container by lazy { AppContainer(this) }
    internal val desk by lazy { HomeDesk(this) }

    override fun onCreate() {
        super.onCreate()
        AppUpdater.cleanupInstalled(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) {
                    desk.markUsed()
                    (activity as? ComponentActivity)?.let { page ->
                        page.lifecycleScope.launch {
                            page.lifecycle.withResumed {
                                AppUpdater.checkAndPrompt(page, page.lifecycleScope, AppUpdateSettings.REPOSITORY, interactive = false)
                            }
                        }
                    }
                }
            }
            override fun onActivityStopped(activity: Activity) {
                if (--started == 0 && !activity.isChangingConfigurations) desk.refresh()
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { container.preloadCatalogScript() }
            catch (problem: Exception) { Log.w("CatalogSource", "script preload failed: ${problem.javaClass.simpleName}") }
        }
    }
}

internal class AppContainer(application: Application) {
    private val database = LibraryDatabase(application)
    private val progress = PlaybackProgressStore(database)
    private val demo = DemoContentGateway(progress)
    private val appApi = HotViewAppApi(application)
    private val xycvip = XycvipEpisodeSource(application)
    // Catalogue probes must not hold the playback source's JavaScript runtime lock.
    private val catalogRuntime = XycvipEpisodeSource(application)
    private val xycvipCatalog = XycvipCatalogSource(catalogRuntime)
    private val catalog = HotViewHomeCatalog(xycvipCatalog, AppCatalogSource(appApi), AppRankSource(appApi), AppSearchSource(appApi))
    suspend fun preloadCatalogScript() {
        catalogRuntime.preload()
        delay(2_000)
        val page = withTimeout(12_000) { xycvipCatalog.category(SeriesType.SHORT, 1) }
        if (page.series.isEmpty()) throw java.io.IOException("备用列表为空")
        Log.i("CatalogSource", "startup check=xycvip count=${page.series.size}")
    }
    private val currentService = SeriesEpisodeService.configured()
    private val primaryService = SeriesEpisodeService.from(BuildConfig.PRIMARY_EPISODE_SERVICE_URL)
    private val aston314Sources = aston314EpisodeSources(appApi)
    private val resolver = EpisodeSourceResolver(listOfNotNull(
        aston314Sources.first(),
        HotViewAppEpisodeSource(appApi, PlaybackRoute.LVGUO),
        SeriesEpisodeService.from(BuildConfig.XYCVIP_EPISODE_SERVICE_URL)
            ?.let { SeriesServiceEpisodeSource("xycvip", it) } ?: xycvip,
        SkydeadpengWebEpisodeSource(catalog),
        primaryService?.let { SeriesServiceEpisodeSource("primary", it) },
        currentService?.let { SeriesServiceEpisodeSource("current", it) },
        *aston314Sources.drop(1).toTypedArray(),
        *skydeadpengEpisodeSources(appApi).toTypedArray(),
        HotViewAppEpisodeSource(appApi, PlaybackRoute.PRELOAD),
        HotViewAppEpisodeSource(appApi, PlaybackRoute.VIDEO_TAB),
        HotViewAppEpisodeSource(appApi, PlaybackRoute.SINGLE),
    ))
    val content: ContentGateway = HotViewContentGateway(
        catalog, demo, progress, currentService, appApi, resolver,
    )
    val seriesPlayback = SeriesPlaybackRepository(content)
    val library = LocalLibrary(database, progress, demo::historySeries)
}
