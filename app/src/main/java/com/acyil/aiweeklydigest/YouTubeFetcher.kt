package com.acyil.aiweeklydigest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.util.concurrent.TimeUnit

object YouTubeFetcher {
    private fun formatDuration(seconds: Long?): String {
        if (seconds == null || seconds <= 0) return "Bilinmiyor"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    private fun resolveChannelId(channel: YouTubeChannelConfig, cacheDb: DigestDatabase): String? {
        val key = "yt_channel_id:${channel.id}"
        cacheDb.getSetting(key)?.let { return it }

        val html = RssScraper.httpGet(channel.url)
        if (html != null) {
            val patterns = listOf(
                Regex("\"channelId\":\"(UC[a-zA-Z0-9_-]{22})\""),
                Regex("itemprop=\"channelId\"\\s+content=\"(UC[a-zA-Z0-9_-]{22})\""),
                Regex("\"externalId\":\"(UC[a-zA-Z0-9_-]{22})\"")
            )
            for (pat in patterns) {
                val cid = pat.find(html)?.groupValues?.getOrNull(1)
                if (!cid.isNullOrBlank()) {
                    cacheDb.setSetting(key, cid)
                    return cid
                }
            }
        }
        return channel.fallbackChannelId
    }

    private fun extractVideoMetaAndTranscript(videoId: String): Pair<String, String> {
        val html = RssScraper.httpGet("https://www.youtube.com/watch?v=$videoId") ?: return "Bilinmiyor" to ""
        val durSec = Regex("\"lengthSeconds\":\"(\\d+)\"").find(html)?.groupValues?.getOrNull(1)?.toLongOrNull()
        val durationText = formatDuration(durSec)

        // Extract captionTracks JSON from YouTube player response
        var transcript = ""
        try {
            val tracksMatch = Regex("\"captionTracks\":(\\[.*?\\])").find(html)?.groupValues?.getOrNull(1)
            if (tracksMatch != null) {
                val arr = JSONArray(tracksMatch)
                var chosenUrl: String? = null
                for (lang in listOf("tr", "en")) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        if (obj.optString("languageCode").startsWith(lang)) {
                            chosenUrl = obj.optString("baseUrl")
                            break
                        }
                    }
                    if (chosenUrl != null) break
                }
                if (chosenUrl == null && arr.length() > 0) {
                    chosenUrl = arr.optJSONObject(0)?.optString("baseUrl")
                }
                if (!chosenUrl.isNullOrBlank()) {
                    val xml = RssScraper.httpGet(chosenUrl)
                    if (xml != null) {
                        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
                        val text = doc.select("text").joinToString(" ") { it.text() }
                            .replace(Regex("\\s+"), " ").trim()
                        transcript = if (text.length > 35000) text.take(35000) + "..." else text
                    }
                }
            }
        } catch (_: Exception) {
        }
        return durationText to transcript
    }

    suspend fun fetchAllVideos(cacheDb: DigestDatabase, days: Int = 7): List<RawVideoItem> =
        withContext(Dispatchers.IO) {
            val cutoffMs = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days.toLong())
            val all = AppSources.YOUTUBE_CHANNELS.map { ch ->
                async {
                    val cid = resolveChannelId(ch, cacheDb) ?: return@async emptyList<RawVideoItem>()
                    val xml = RssScraper.httpGet("https://www.youtube.com/feeds/videos.xml?channel_id=$cid")
                        ?: return@async emptyList<RawVideoItem>()
                    val doc = Jsoup.parse(xml, "", Parser.xmlParser())
                    val list = mutableListOf<RawVideoItem>()
                    for (entry in doc.select("entry")) {
                        val pubMs = RssScraper.parseDateMs(entry.selectFirst("published, updated")?.text()) ?: continue
                        if (pubMs < cutoffMs) continue

                        val videoId = entry.selectFirst("yt|videoId, videoId")?.text()?.trim().orEmpty()
                        val link = entry.selectFirst("link")?.attr("href")?.trim()
                            ?: "https://www.youtube.com/watch?v=$videoId"
                        if (videoId.isBlank()) continue

                        val title = entry.selectFirst("title")?.text()?.trim().orEmpty()
                        val desc = entry.selectFirst("media|description, description")?.text()?.trim()?.take(800).orEmpty()
                        val (durationText, transcript) = extractVideoMetaAndTranscript(videoId)

                        list.add(
                            RawVideoItem(
                                itemKey = "yt:$videoId",
                                videoId = videoId,
                                channelId = ch.id,
                                channelName = ch.name,
                                title = title,
                                url = link,
                                publishedEpochMs = pubMs,
                                durationText = durationText,
                                transcriptText = transcript,
                                description = desc
                            )
                        )
                    }
                    list
                }
            }.awaitAll().flatten()

            all.sortedByDescending { it.publishedEpochMs }.take(5)
        }
}
