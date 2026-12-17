package com.acyil.aiweeklydigest

data class NewsSourceConfig(
    val id: String,
    val name: String,
    val url: String,
    val rssUrls: List<String>,
    val scrapeUrl: String?,
    val region: String, // "local" | "global"
    val language: String, // "tr" | "en"
    val filterKeywords: List<String> = emptyList(),
    val strategy: String = "rss_first" // "rss_first" | "scrape_only"
)

data class YouTubeChannelConfig(
    val id: String,
    val name: String,
    val handle: String,
    val url: String,
    val fallbackChannelId: String? = null
)

data class RawNewsItem(
    val itemKey: String,
    val sourceId: String,
    val sourceName: String,
    val region: String,
    val language: String,
    val title: String,
    val description: String,
    val url: String,
    val publishedEpochMs: Long
)

data class RawVideoItem(
    val itemKey: String,
    val videoId: String,
    val channelId: String,
    val channelName: String,
    val title: String,
    val url: String,
    val publishedEpochMs: Long,
    val durationText: String = "Bilinmiyor",
    val transcriptText: String = "",
    val description: String = ""
)

data class SourceLink(
    val sourceId: String,
    val sourceName: String,
    val url: String,
    val region: String
)

data class NewsCluster(
    val clusterId: String,
    val titleTr: String,
    val impactScore: Int,
    val topicTag: String,
    val publishedAt: String,
    val summaryBullets: List<String>,
    val whyImportant: String,
    val sources: List<SourceLink>,
    val region: String
)

data class VideoSummary(
    val videoId: String,
    val channelName: String,
    val titleTr: String,
    val originalTitle: String,
    val durationText: String,
    val publishedAt: String,
    val summaryBullets: List<String>,
    val watchUrl: String
)

data class AIToolEntry(
    val name: String,
    val description: String,
    val source: String
)

data class ReportStats(
    val totalRawNews: Int,
    val deduplicatedNews: Int,
    val totalVideos: Int,
    val totalTools: Int,
    val cacheHits: Int,
    val apiCallsSavedPct: Int,
    val modelUsed: String
)

data class WeeklyReport(
    val weekKey: String,
    val weekLabel: String,
    val generatedAt: String,
    val executiveSummary: String,
    val newsItems: List<NewsCluster>,
    val videoItems: List<VideoSummary>,
    val newTools: List<AIToolEntry>,
    val stats: ReportStats
)

object AppSources {
    val NEWS_SOURCES = listOf(
        NewsSourceConfig(
            id = "yapayzekagelismeleri",
            name = "Yapay Zeka Gelişmeleri",
            url = "https://yapayzekagelismeleri.com",
            rssUrls = listOf("https://yapayzekagelismeleri.com/feed/", "https://yapayzekagelismeleri.com/rss/"),
            scrapeUrl = "https://yapayzekagelismeleri.com",
            region = "local",
            language = "tr"
        ),
        NewsSourceConfig(
            id = "airehber",
            name = "AI Rehber (Zaman Tüneli)",
            url = "https://airehber.com.tr/timeline",
            rssUrls = emptyList(),
            scrapeUrl = "https://airehber.com.tr/timeline",
            region = "local",
            language = "tr",
            strategy = "scrape_only"
        ),
        NewsSourceConfig(
            id = "shiftdelete",
            name = "ShiftDelete.Net",
            url = "https://shiftdelete.net/yapay-zeka",
            rssUrls = listOf("https://shiftdelete.net/yapay-zeka/feed", "https://shiftdelete.net/tag/yapay-zeka/feed", "https://shiftdelete.net/feed"),
            scrapeUrl = "https://shiftdelete.net/yapay-zeka",
            region = "local",
            language = "tr",
            filterKeywords = listOf("yapay zeka", "ai", "openai", "gemini", "claude", "llm", "chatgpt")
        ),
        NewsSourceConfig(
            id = "webtekno",
            name = "Webtekno",
            url = "https://www.webtekno.com/yapay-zeka",
            rssUrls = listOf("https://www.webtekno.com/rss.xml", "https://webtekno.com/rss.xml"),
            scrapeUrl = "https://www.webtekno.com/yapay-zeka",
            region = "local",
            language = "tr",
            filterKeywords = listOf("yapay zeka", "ai", "openai", "gemini", "claude", "llm", "chatgpt")
        ),
        NewsSourceConfig(
            id = "thedecoder",
            name = "The Decoder",
            url = "https://the-decoder.com",
            rssUrls = listOf("https://the-decoder.com/feed/"),
            scrapeUrl = "https://the-decoder.com",
            region = "global",
            language = "en"
        ),
        NewsSourceConfig(
            id = "venturebeat",
            name = "VentureBeat AI",
            url = "https://venturebeat.com/category/ai/",
            rssUrls = listOf("https://venturebeat.com/category/ai/feed/", "https://venturebeat.com/feed/"),
            scrapeUrl = "https://venturebeat.com/category/ai/",
            region = "global",
            language = "en",
            filterKeywords = listOf("ai", "artificial intelligence", "llm", "model", "openai", "anthropic", "gemini")
        ),
        NewsSourceConfig(
            id = "techcrunch",
            name = "TechCrunch AI",
            url = "https://techcrunch.com/category/artificial-intelligence/",
            rssUrls = listOf("https://techcrunch.com/category/artificial-intelligence/feed/", "https://techcrunch.com/tag/artificial-intelligence/feed/"),
            scrapeUrl = "https://techcrunch.com/category/artificial-intelligence/",
            region = "global",
            language = "en"
        )
    )

    val YOUTUBE_CHANNELS = listOf(
        YouTubeChannelConfig(
            id = "pauljlipsky",
            name = "Paul J Lipsky",
            handle = "@PaulJLipsky",
            url = "https://www.youtube.com/@PaulJLipsky"
        ),
        YouTubeChannelConfig(
            id = "mreflow",
            name = "Matt Wolfe (mreflow)",
            handle = "@mreflow",
            url = "https://www.youtube.com/@mreflow",
            fallbackChannelId = "UChpleBmo18P08aKCIgti38g"
        )
    )

    val TOPIC_TAGS = listOf(
        "[Model Güncellemesi]",
        "[Yeni Araç / Ürün]",
        "[Sektör & Yatırım]",
        "[Açık Kaynak]",
        "[Hukuk & Regülasyon]"
    )
}
