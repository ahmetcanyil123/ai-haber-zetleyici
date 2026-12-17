package com.acyil.aiweeklydigest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

object GeminiAnalyzer {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun callGeminiJson(apiKey: String, preferredModel: String, prompt: String): Pair<Any, String> {
        val candidates = listOf(preferredModel, "gemini-3.1-flash-lite", "gemini-3.5-flash-lite").distinct()
        var lastError = "Bilinmeyen Gemini hatası"

        for (model in candidates) {
            for (attempt in 0..1) {
                val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
                val bodyJson = JSONObject().apply {
                    put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
                    put("generationConfig", JSONObject().apply {
                        put("responseMimeType", "application/json")
                        put("temperature", 0.25)
                    })
                }
                val req = Request.Builder()
                    .url(url)
                    .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()

                  try {
                    val resp = client.newCall(req).execute()
                    val code: Int
                    val raw: String
                    val isSuccessful: Boolean
                    try {
                        code = resp.code
                        isSuccessful = resp.isSuccessful
                        raw = resp.body?.string().orEmpty()
                    } finally {
                        resp.close()
                    }
                    if (isSuccessful) {
                        val root = JSONObject(raw)
                        val text = root.getJSONArray("candidates")
                            .getJSONObject(0)
                            .getJSONObject("content")
                            .getJSONArray("parts")
                            .getJSONObject(0)
                            .getString("text")
                            .trim()
                        val cleaned = text
                            .removePrefix("```json")
                            .removePrefix("```")
                            .removeSuffix("```")
                            .trim()
                        val parsed: Any = if (cleaned.startsWith("[")) JSONArray(cleaned) else JSONObject(cleaned)
                        return parsed to model
                    }
                    lastError = "HTTP $code: $raw"
                    if (code == 503 || code == 429) {
                        Thread.sleep(1500L * (attempt + 1))
                        continue
                    }
                    if (code == 404) break
                    throw IllegalStateException(lastError)
                } catch (e: Exception) {
                    lastError = e.message ?: lastError
                    if ("503" in lastError || "429" in lastError) {
                        Thread.sleep(1500L * (attempt + 1))
                        continue
                    }
                    break
                }
            }
        }
        throw IllegalStateException(lastError)
    }

    private fun normalizeTopicTag(raw: String): String {
        return AppSources.TOPIC_TAGS.firstOrNull {
            it.equals(raw, ignoreCase = true) || it.trim('[', ']').lowercase() in raw.lowercase()
        } ?: "[Model Güncellemesi]"
    }

    private fun formatTrDate(epochMs: Long): String {
        val months = arrayOf("Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık")
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Europe/Istanbul")).apply { timeInMillis = epochMs }
        return "${cal.get(Calendar.DAY_OF_MONTH)} ${months[cal.get(Calendar.MONTH)]} ${cal.get(Calendar.YEAR)}"
    }

    fun currentWeekInfo(): Pair<String, String> {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Europe/Istanbul"))
        val year = cal.get(Calendar.YEAR)
        val week = cal.get(Calendar.WEEK_OF_YEAR)
        val weekKey = "%d-W%02d".format(year, week)
        val months = arrayOf("Oca", "Şub", "Mar", "Nis", "May", "Haz", "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara")
        val endDay = cal.get(Calendar.DAY_OF_MONTH)
        val endMonth = months[cal.get(Calendar.MONTH)]
        cal.add(Calendar.DAY_OF_YEAR, -7)
        val startDay = cal.get(Calendar.DAY_OF_MONTH)
        val startMonth = months[cal.get(Calendar.MONTH)]
        return weekKey to "$startDay $startMonth – $endDay $endMonth $year ($weekKey)"
    }

    private fun fallbackClusters(records: List<Pair<RawNewsItem, JSONObject>>): List<List<Int>> {
        val stop = setOf("ve", "ile", "bir", "için", "the", "and", "for", "with", "new", "ai", "yapay", "zeka")
        val sets = records.map { (_, p) ->
            Regex("[a-zA-ZçğıöşüÇĞİÖŞÜ0-9]{3,}").findAll(p.optString("title_tr").lowercase())
                .map { it.value }.filter { it !in stop }.toSet()
        }
        val used = HashSet<Int>()
        val out = mutableListOf<List<Int>>()
        for (i in records.indices) {
            if (i in used) continue
            val grp = mutableListOf(i)
            used.add(i)
            for (j in i + 1 until records.size) {
                if (j in used) continue
                val a = sets[i]
                val b = sets[j]
                if (a.isEmpty() || b.isEmpty()) continue
                val jaccard = a.intersect(b).size.toDouble() / a.union(b).size.toDouble()
                if (jaccard >= 0.42) {
                    grp.add(j)
                    used.add(j)
                }
            }
            out.add(grp)
        }
        return out
    }

    suspend fun generateReport(cacheDb: DigestDatabase, apiKey: String, model: String): WeeklyReport =
        withContext(Dispatchers.IO) {
            val rawNews = RssScraper.fetchAllNews(days = 7)
            val rawVideos = YouTubeFetcher.fetchAllVideos(cacheDb, days = 7)

            val cachedNews = cacheDb.getCachedItems(rawNews.map { it.itemKey })
            val cachedVideos = cacheDb.getCachedItems(rawVideos.map { it.itemKey })
            val cacheHits = cachedNews.size + cachedVideos.size
            val totalItems = rawNews.size + rawVideos.size

            val uncachedNews = rawNews.filter { it.itemKey !in cachedNews }.take(60)
            var activeModel = model

            if (apiKey.isNotBlank() && uncachedNews.isNotEmpty()) {
                for (batch in uncachedNews.chunked(20)) {
                    val arr = JSONArray()
                    batch.forEachIndexed { idx, item ->
                        arr.put(JSONObject().apply {
                            put("idx", idx)
                            put("source", item.sourceName)
                            put("language", item.language)
                            put("title", item.title)
                            put("description", item.description)
                        })
                    }
                    val prompt = """Sen kıdemli bir Yapay Zeka Teknoloji Analistisin.
Aşağıdaki haberlerin YALNIZCA başlık ve kısa açıklamalarına göre her biri için Türkçe analiz üret:
1. "title_tr": Net Türkçe haber başlığı.
2. "impact_score": 1-10 arası tam sayı önem puanı.
3. "topic_tag": [Model Güncellemesi], [Yeni Araç / Ürün], [Sektör & Yatırım], [Açık Kaynak], [Hukuk & Regülasyon] etiketlerinden biri.
4. "summary_bullets": Tam olarak 3 maddelik Türkçe özet dizisi.
5. "why_important": Tek cümlelik pratik kullanım / neden önemli notu.
6. "tools": Tanıtılan yeni AI aracı varsa [{"name": "...", "description": "..."}], yoksa [].
SADECE JSON döndür: {"items": [{"idx": 0, ...}]}
Haberler: $arr"""
                    try {
                        val (parsed, usedModel) = callGeminiJson(apiKey, activeModel, prompt)
                        activeModel = usedModel
                        val items = (parsed as? JSONObject)?.optJSONArray("items") ?: JSONArray()
                        for (k in 0 until items.length()) {
                            val res = items.optJSONObject(k) ?: continue
                            val idx = res.optInt("idx", -1)
                            if (idx !in batch.indices) continue
                            val rawItem = batch[idx]
                            val payload = JSONObject().apply {
                                put("title_tr", res.optString("title_tr").ifBlank { rawItem.title })
                                put("impact_score", min(10, max(1, res.optInt("impact_score", 6))))
                                put("topic_tag", normalizeTopicTag(res.optString("topic_tag")))
                                put("summary_bullets", res.optJSONArray("summary_bullets") ?: JSONArray(listOf(rawItem.description)))
                                put("why_important", res.optString("why_important").ifBlank { "Yapay zeka ekosistemindeki önemli bir gelişme." })
                                put("tools", res.optJSONArray("tools") ?: JSONArray())
                            }
                            cachedNews[rawItem.itemKey] = payload
                            cacheDb.upsertCachedItem(rawItem.itemKey, "news", payload)
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            val newsRecords = rawNews.map { item ->
                val payload = cachedNews[item.itemKey] ?: JSONObject().apply {
                    put("title_tr", item.title)
                    put("impact_score", if (item.region == "global") 6 else 5)
                    put("topic_tag", "[Model Güncellemesi]")
                    put("summary_bullets", JSONArray(listOf(item.description, "Kaynak: ${item.sourceName}")))
                    put("why_important", "Haftalık yapay zeka gündeminde öne çıkan gelişmeler arasında.")
                    put("tools", JSONArray())
                }
                item to payload
            }

            // Videos (max 5, comprehensive summary)
            val videoSummaries = mutableListOf<VideoSummary>()
            val scoredTools = mutableListOf<Pair<Int, AIToolEntry>>()

            for (v in rawVideos) {
                var vp = cachedVideos[v.itemKey]
                if (vp == null && apiKey.isNotBlank()) {
                    val basis = v.transcriptText.ifBlank { v.description.ifBlank { v.title } }
                    val prompt = """Sen kıdemli bir Yapay Zeka Teknoloji Analistisin.
"${v.channelName}" kanalının bu videosunun BAŞINDAN SONUNA KADAR TAMAMINI kapsayan Türkçe özet üret:
1. "title_tr": Türkçe video başlığı.
2. "summary_bullets": Videodaki tüm konuları, bölümleri, örnekleri ve sonuçları kapsayan 6-12 detaylı Türkçe madde.
3. "tools": Videoda geçen yeni AI araçları varsa [{"name": "...", "description": "..."}], yoksa [].
SADECE JSON döndür: {"title_tr": "...", "summary_bullets": ["..."], "tools": []}
Başlık: ${v.title}
Transkript: $basis"""
                    try {
                        val (parsed, usedModel) = callGeminiJson(apiKey, activeModel, prompt)
                        activeModel = usedModel
                        if (parsed is JSONObject) {
                            vp = parsed
                            cacheDb.upsertCachedItem(v.itemKey, "video", parsed)
                        }
                    } catch (_: Exception) {
                    }
                }
                val finalVp = vp ?: JSONObject().apply {
                    put("title_tr", v.title)
                    put("summary_bullets", JSONArray(listOf("${v.channelName} tarafından yayınlanan güncel yapay zeka videosu.")))
                    put("tools", JSONArray())
                }
                val bulletsArr = finalVp.optJSONArray("summary_bullets") ?: JSONArray()
                videoSummaries.add(
                    VideoSummary(
                        videoId = v.videoId,
                        channelName = v.channelName,
                        titleTr = finalVp.optString("title_tr").ifBlank { v.title },
                        originalTitle = v.title,
                        durationText = v.durationText,
                        publishedAt = formatTrDate(v.publishedEpochMs),
                        summaryBullets = (0 until bulletsArr.length()).map { bulletsArr.optString(it) },
                        watchUrl = v.url
                    )
                )
                val toolsArr = finalVp.optJSONArray("tools") ?: JSONArray()
                for (i in 0 until toolsArr.length()) {
                    val t = toolsArr.optJSONObject(i) ?: continue
                    val name = t.optString("name").trim()
                    if (name.isNotBlank()) {
                        scoredTools.add(8 to AIToolEntry(name, t.optString("description").trim(), v.channelName))
                    }
                }
            }

            // Deduplicate & Executive Summary
            var clusterGroups = emptyList<List<Int>>()
            var execSummary = ""
            if (newsRecords.isNotEmpty() && apiKey.isNotBlank()) {
                val compact = JSONArray()
                newsRecords.forEachIndexed { idx, (_, p) ->
                    compact.put(JSONObject().apply {
                        put("idx", idx)
                        put("title", p.optString("title_tr"))
                        put("score", p.optInt("impact_score", 5))
                    })
                }
                val prompt = """1) "clusters": Aynı konuyu/duyuruyu anlatan haber indekslerini aynı alt dizide grupla. Her indeks tam 1 kez geçsin.
2) "executive_summary": Bu hafta AI dünyasındaki ana eğilimleri özetleyen 1 paragraflık (4-6 cümle) Türkçe yönetici özeti yaz.
SADECE JSON: {"clusters": [[0]], "executive_summary": "..."}
Haberler: $compact"""
                try {
                    val (parsed, usedModel) = callGeminiJson(apiKey, activeModel, prompt)
                    activeModel = usedModel
                    if (parsed is JSONObject) {
                        execSummary = parsed.optString("executive_summary")
                        val cArr = parsed.optJSONArray("clusters") ?: JSONArray()
                        val seen = HashSet<Int>()
                        val valid = mutableListOf<List<Int>>()
                        for (i in 0 until cArr.length()) {
                            val sub = cArr.optJSONArray(i) ?: continue
                            val grp = (0 until sub.length()).map { sub.optInt(it, -1) }
                                .filter { it in newsRecords.indices && seen.add(it) }
                            if (grp.isNotEmpty()) valid.add(grp)
                        }
                        for (i in newsRecords.indices) {
                            if (i !in seen) valid.add(listOf(i))
                        }
                        clusterGroups = valid
                    }
                } catch (_: Exception) {
                }
            }
            if (clusterGroups.isEmpty() && newsRecords.isNotEmpty()) {
                clusterGroups = fallbackClusters(newsRecords)
            }

            val clusters = clusterGroups.map { grp ->
                val best = grp.map { newsRecords[it] }.maxBy { it.second.optInt("impact_score", 5) }
                val links = LinkedHashMap<String, SourceLink>()
                val regions = HashSet<String>()
                var latestMs = 0L
                for (idx in grp) {
                    val (rawItem, p) = newsRecords[idx]
                    regions.add(rawItem.region)
                    if (rawItem.publishedEpochMs > latestMs) latestMs = rawItem.publishedEpochMs
                    links.putIfAbsent(rawItem.sourceId, SourceLink(rawItem.sourceId, rawItem.sourceName, rawItem.url, rawItem.region))
                    val tArr = p.optJSONArray("tools") ?: JSONArray()
                    for (k in 0 until tArr.length()) {
                        val t = tArr.optJSONObject(k) ?: continue
                        val tName = t.optString("name").trim()
                        if (tName.isNotBlank()) {
                            scoredTools.add(p.optInt("impact_score", 5) to AIToolEntry(tName, t.optString("description").trim(), rawItem.sourceName))
                        }
                    }
                }
                val bArr = best.second.optJSONArray("summary_bullets") ?: JSONArray()
                NewsCluster(
                    clusterId = "cl-${best.first.itemKey.hashCode()}",
                    titleTr = best.second.optString("title_tr"),
                    impactScore = best.second.optInt("impact_score", 5),
                    topicTag = best.second.optString("topic_tag"),
                    publishedAt = formatTrDate(latestMs),
                    summaryBullets = (0 until bArr.length()).map { bArr.optString(it) },
                    whyImportant = best.second.optString("why_important"),
                    sources = links.values.toList(),
                    region = if (regions.size > 1) "mixed" else regions.firstOrNull() ?: "global"
                )
            }.sortedByDescending { it.impactScore }.take(20)

            // Top 20 most important unique AI tools
            val toolMap = LinkedHashMap<String, Triple<Int, Int, AIToolEntry>>()
            for ((score, tool) in scoredTools) {
                val key = tool.name.lowercase()
                val prev = toolMap[key]
                if (prev == null) {
                    toolMap[key] = Triple(score, 1, tool)
                } else {
                    toolMap[key] = Triple(max(prev.first, score), prev.second + 1, prev.third)
                }
            }
            val topTools = toolMap.values
                .sortedWith(compareByDescending<Triple<Int, Int, AIToolEntry>> { it.first }.thenByDescending { it.second })
                .take(20)
                .map { it.third }

            val (weekKey, weekLabel) = currentWeekInfo()
            val savedPct = if (totalItems > 0) ((cacheHits.toDouble() / totalItems) * 100).toInt() else 0
            val report = WeeklyReport(
                weekKey = weekKey,
                weekLabel = weekLabel,
                generatedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date()),
                executiveSummary = execSummary.ifBlank {
                    "Bu hafta ${rawNews.size} ham haber analiz edilerek en yüksek etkili ${clusters.size} başlıkta derlendi ve ${videoSummaries.size} YouTube videosu kapsamlı biçimde özetlendi."
                },
                newsItems = clusters,
                videoItems = videoSummaries,
                newTools = topTools,
                stats = ReportStats(
                    totalRawNews = rawNews.size,
                    deduplicatedNews = clusters.size,
                    totalVideos = videoSummaries.size,
                    totalTools = topTools.size,
                    cacheHits = cacheHits,
                    apiCallsSavedPct = savedPct,
                    modelUsed = activeModel
                )
            )
            cacheDb.saveWeeklyReport(report)
            report
        }
}
