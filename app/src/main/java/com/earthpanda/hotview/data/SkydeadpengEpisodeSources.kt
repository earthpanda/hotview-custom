package com.earthpanda.hotview.data

import com.earthpanda.hotview.hotview.HotViewAppApi
import com.earthpanda.hotview.hotview.VendorConstants

internal fun skydeadpengEpisodeSources(api: HotViewAppApi): List<EpisodeSource> = listOf(
    AppModelEpisodeSource("skydeadpeng-player") { vid ->
        api.resolveMultiVideo(
            vid = vid,
            endpoint = "https://api5-normal-sinfonlinea.fqnovel.com/novel/player/multi_video_model/player/v1",
            scene = "player",
            userAgent = userAgent,
            deviceLevel = 1,
        )
    },
    AppModelEpisodeSource("skydeadpeng-preload-backup") { vid ->
        api.resolveMultiVideo(
            vid = vid,
            endpoint = "https://api5-normal-sinfonlineb.fqnovel.com/novel/player/multi_video_model/preload/v1",
            scene = "preload",
            userAgent = userAgent,
            deviceLevel = 4,
        )
    },
    AppModelEpisodeSource("skydeadpeng-video-tab") { vid ->
        api.resolveVideoTab(vid, "api5-normal-sinfonlineb.fqnovel.com", userAgent)
    },
    AppModelEpisodeSource("skydeadpeng-video-tab-alt") { vid ->
        api.resolveVideoTab(vid, "api5-normal-hl.fqnovel.com", userAgent)
    },
)

private val userAgent = VendorConstants.VIDEO_UA.replace("/71332", "/74532")
