package com.acyil.aiweeklydigest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

object RssScraper {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

    private val dateFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd HH:mm:ss",
        "dd.MM.yyyy",
        "dd/MM/yyyy"
    )

    fun httpGet(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun canonicalizeUrl(rawUrl: String): String {
        return try {
            val uri = URI(rawUrl.trim())
            val scheme = uri.scheme ?: "https"
            val host = (uri.host ?: "").lowercase(Locale.ROOT)
            val path = (uri.path ?: "/").trimEnd('/').ifEmpty { "/" }
            val query = uri.rawQuery?.split("&")
                ?.filter { param ->
                    val k = param.substringBefore("=").lowercase(Locale.ROOT)
                    !k.startsWith("utm_") && k !in setOf("fbclid", "gclid", "ref")
                }
                ?.joinToString("&")
                ?.takeIf { it.isNotEmpty() }
            if (query != null) "$scheme://$host$path?$query" else "$scheme://$host$path"
        } catch (_: Exception) {
            rawUrl.trim()
        }
    }

    fun cleanText(rawHtml: String, maxLen: Int = 450): String {
        if (rawHtml.isBlank()) return ""
        val text = Jsoup.parse(rawHtml).text().replace(Regex("\\s+"), " ").trim()
        return if (text.length > maxLen) text.take(maxLen - 3).trimEnd() + "..." else text
    }

    fun parseDateMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        for (pattern in dateFormats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.ENGLISH)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                val dt = sdf.parse(trimmed)
                if (dt != null) return dt.time
            } catch (_: Exception) {
            }
        }
        val lower = trimmed.lowercase(Locale("tr", "TR"))
        val now = System.currentTimeMillis()
        if ("bugün" in lower) return now
        if ("dün" in lower) return now - TimeUnit.DAYS.toMillis(1)
        val rel = Regex("(\\d+)\\s*(saat|gün|gun|dakika)\\s*önce").find(lower)
        if (rel != null) {
            val valNum = rel.groupValues[1].toLongOrNull() ?: 1L
            val unit = rel.groupValues[2]
            return when {
                "saat" in unit -> now - TimeUnit.HOURS.toMillis(valNum)
                "dakika" in unit -> now - TimeUnit.MINUTES.toMillis(valNum)
                else -> now - TimeUnit.DAYS.toMillis(valNum)
            }
        }
        return null
    }

    private fun matchesAiFilter(
        source: NewsSourceConfig,
        title: String,
        desc: String,
        url: String,
        categories: List<String>
    ): Boolean {
        if (source.filterKeywords.isEmpty()) return true
        val lowerUrl = url.lowercase(Locale.ROOT)
        if ("/yapay-zeka" in lowerUrl || "artificial-intelligence" in lowerUrl) return true
        val hay = "$title $desc $url ${categories.joinToString(" ")}".lowercase(Locale("tr", "TR"))
        return source.filterKeywords.any { it.lowercase(Locale("tr", "TR")) in hay }
    }

    private fun fetchRssSource(source: NewsSourceConfig, cutoffMs: Long): List<RawNewsItem> {
        for (rssUrl in source.rssUrls) {
            val xml = httpGet(rssUrl) ?: continue
            val doc = Jsoup.parse(xml, rssUrl, Parser.xmlParser())
            val entries = doc.select("item, entry")
            if (entries.isEmpty()) continue

            val feedIsAiScoped = listOf(
                "yapay-zeka", "artificial-intelligence", "category/ai", "the-decoder", "yapayzekagelismeleri"
            ).any { it in rssUrl.lowercase(Locale.ROOT) }

            val items = mutableListOf<RawNewsItem>()
            for (el in entries) {
                val pubRaw = el.selectFirst("pubDate, published, updated")?.text()
                val pubMs = parseDateMs(pubRaw) ?: continue
                if (pubMs < cutoffMs) continue

                val title = cleanText(el.selectFirst("title")?.text().orEmpty(), 220)
                val linkEl = el.selectFirst("link")
                val link = (linkEl?.attr("href")?.takeIf { it.isNotBlank() } ?: linkEl?.text()).orEmpty().trim()
                if (title.isBlank() || link.isBlank()) continue

                val rawDesc = el.selectFirst("description, summary, content")?.text().orEmpty()
                val desc = cleanText(rawDesc, 450).ifBlank { title }
                val cats = el.select("category").map { it.text() }

                if (!feedIsAiScoped && !matchesAiFilter(source, title, desc, link, cats)) continue

                items.add(
                    RawNewsItem(
                        itemKey = canonicalizeUrl(link),
                        sourceId = source.id,
                        sourceName = source.name,
                        region = source.region,
                        language = source.language,
                        title = title,
                        description = desc,
                        url = link,
                        publishedEpochMs = pubMs
                    )
                )
            }
            if (items.isNotEmpty()) return items
        }
        return emptyList()
    }

    private fun scrapeHtmlSource(source: NewsSourceConfig, cutoffMs: Long): List<RawNewsItem> {
        val targetUrl = source.scrapeUrl ?: return emptyList()
        val html = httpGet(targetUrl) ?: return emptyList()
        val doc = Jsoup.parse(html, targetUrl)
        val candidates = doc.select("article, .timeline-item, .post, .news-card, .card, li")
        val items = mutableListOf<RawNewsItem>()
        val seen = HashSet<String>()
        val now = System.currentTimeMillis()

        for (block in candidates) {
            val linkTag = block.selectFirst("a[href]") ?: continue
            val fullUrl = linkTag.absUrl("href").trim()
            if (fullUrl.isBlank() || fullUrl.startsWith("javascript:")) continue
            val canonical = canonicalizeUrl(fullUrl)
            if (canonical in seen) continue

            val heading = block.selectFirst("h1, h2, h3, h4")
            val title = cleanText(heading?.text() ?: linkTag.text(), 220)
            if (title.length < 15) continue

            val desc = cleanText(block.selectFirst("p")?.text().orEmpty(), 450).ifBlank { title }
            val timeEl = block.selectFirst("time")
            val dateStr = timeEl?.attr("datetime")?.takeIf { it.isNotBlank() }
                ?: timeEl?.text()
                ?: block.selectFirst("[class*=date], [class*=time], [class*=tarih]")?.text()
            val pubMs = parseDateMs(dateStr)
            if (pubMs != null && pubMs < cutoffMs) continue
            val finalMs = pubMs ?: run {
                if (items.size >= 12) return@run null
                now
            } ?: continue

            if (!matchesAiFilter(source, title, desc, fullUrl, emptyList())) continue

            seen.add(canonical)
            items.add(
                RawNewsItem(
                    itemKey = canonical,
                    sourceId = source.id,
                    sourceName = source.name,
                    region = source.region,
                    language = source.language,
                    title = title,
                    description = desc,
                    url = fullUrl,
                    publishedEpochMs = finalMs
                )
            )
        }
        return items
    }

    suspend fun fetchAllNews(days: Int = 7): List<RawNewsItem> = withContext(Dispatchers.IO) {
        val cutoffMs = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days.toLong())
        val all = AppSources.NEWS_SOURCES.map { src ->
            async {
                var list = if (src.strategy == "rss_first" && src.rssUrls.isNotEmpty()) {
                    fetchRssSource(src, cutoffMs)
                } else emptyList()
                if (list.isEmpty() && src.scrapeUrl != null) {
                    list = scrapeHtmlSource(src, cutoffMs)
                }
                list
            }
        }.awaitAll().flatten()

        val unique = LinkedHashMap<String, RawNewsItem>()
        for (item in all.sortedByDescending { it.publishedEpochMs }) {
            unique.putIfAbsent(item.itemKey, item)
        }
        unique.values.toList()
    }
}
