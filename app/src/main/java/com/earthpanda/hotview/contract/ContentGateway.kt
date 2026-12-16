package com.earthpanda.hotview.contract

import com.earthpanda.hotview.data.ResolvedEpisodeSource
import com.earthpanda.hotview.model.CollectionPage
import com.earthpanda.hotview.model.CommentPage
import com.earthpanda.hotview.model.DanmakuMessage
import com.earthpanda.hotview.model.LivePlayback
import com.earthpanda.hotview.model.LiveRoom
import com.earthpanda.hotview.model.PlaybackProgress
import com.earthpanda.hotview.model.RankingBoard
import com.earthpanda.hotview.model.SearchPage
import com.earthpanda.hotview.model.SeriesDetail
import com.earthpanda.hotview.model.SeriesPage
import com.earthpanda.hotview.model.SeriesSummary
import com.earthpanda.hotview.model.SeriesType
import com.earthpanda.hotview.model.ShortVideo
import com.earthpanda.hotview.model.UserProfile
import com.earthpanda.hotview.model.VideoPage

/** UI-facing data contract. Reads do not mutate account data; writes require an explicit call. */
interface ContentGateway {
    suspend fun recommendations(page: Int): SeriesPage
    suspend fun series(type: SeriesType, cursor: Long = 0): SeriesPage
    suspend fun ranking(cursor: Long = 0, board: RankingBoard = RankingBoard.HOT): SeriesPage
    suspend fun search(keyword: String, cursor: Long = 0, searchId: String = "", backtrace: String = ""): SearchPage
    suspend fun seriesDetail(seriesId: String): SeriesDetail
    suspend fun relatedSeries(detail: SeriesDetail): List<SeriesSummary> = emptyList()
    suspend fun nextSeason(detail: SeriesDetail): SeriesSummary? = null
    fun knownSeriesType(seriesId: String): SeriesType? = null
    suspend fun seriesAuthorWorks(detail: SeriesDetail): List<SeriesSummary> = emptyList()
    suspend fun episodePlayback(seriesId: String, episodeId: String): List<String>
    val preferredEpisodeSourceId: String? get() = null
    suspend fun episodePlaybackSource(
        seriesId: String, episodeId: String, previousSource: ResolvedEpisodeSource? = null,
        prefetch: Boolean = false,
    ): ResolvedEpisodeSource? =
        if (previousSource == null) {
            episodePlayback(seriesId, episodeId).takeIf { it.isNotEmpty() }
                ?.let { ResolvedEpisodeSource("episode", it) }
        } else {
            null
        }
    suspend fun authorProfile(authorSecUid: String): UserProfile
    suspend fun authorVideos(authorSecUid: String, cursor: Long = 0): VideoPage
    suspend fun authorLikedVideos(authorSecUid: String, cursor: Long = 0): VideoPage =
        throw UnsupportedOperationException("喜欢列表暂不可用")
    suspend fun authorCollections(authorSecUid: String, cursor: Long = 0): CollectionPage
    suspend fun collectionVideos(collectionId: String, cursor: Long = 0): VideoPage
    fun supportsEpisodeSocial(video: ShortVideo): Boolean = true
    suspend fun comments(videoId: String, cursor: Long = 0): CommentPage
    suspend fun danmaku(videoId: String, durationMs: Long): List<DanmakuMessage>
    suspend fun resolveLive(room: LiveRoom): LivePlayback
    suspend fun localProgress(videoId: String): PlaybackProgress?
    suspend fun localProgress(videoIds: Collection<String>): Map<String, PlaybackProgress>
    suspend fun saveLocalProgress(video: ShortVideo, positionMs: Long, durationMs: Long)
}

internal class FeedRequestTimeoutException : Exception("列表请求超时，请稍后重试")
