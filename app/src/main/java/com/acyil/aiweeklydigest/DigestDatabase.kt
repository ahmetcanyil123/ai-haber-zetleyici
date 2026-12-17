package com.acyil.aiweeklydigest

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

class DigestDatabase(context: Context) : SQLiteOpenHelper(context, "ai_digest.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS item_cache (
                item_key TEXT PRIMARY KEY,
                item_type TEXT NOT NULL,
                ai_payload_json TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS weekly_reports (
                week_key TEXT PRIMARY KEY,
                week_label TEXT NOT NULL,
                report_json TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS app_settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun getSetting(key: String): String? {
        readableDatabase.rawQuery("SELECT value FROM app_settings WHERE key = ?", arrayOf(key)).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun setSetting(key: String, value: String) {
        val cv = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        writableDatabase.insertWithOnConflict("app_settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getCachedItems(keys: List<String>): MutableMap<String, JSONObject> {
        val result = HashMap<String, JSONObject>()
        if (keys.isEmpty()) return result
        val placeholders = keys.joinToString(",") { "?" }
        readableDatabase.rawQuery(
            "SELECT item_key, ai_payload_json FROM item_cache WHERE item_key IN ($placeholders)",
            keys.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                try {
                    result[c.getString(0)] = JSONObject(c.getString(1))
                } catch (_: Exception) {
                }
            }
        }
        return result
    }

    fun upsertCachedItem(itemKey: String, itemType: String, payload: JSONObject) {
        val cv = ContentValues().apply {
            put("item_key", itemKey)
            put("item_type", itemType)
            put("ai_payload_json", payload.toString())
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("item_cache", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun saveWeeklyReport(report: WeeklyReport) {
        val cv = ContentValues().apply {
            put("week_key", report.weekKey)
            put("week_label", report.weekLabel)
            put("report_json", ReportJson.toJson(report).toString())
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("weekly_reports", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getLatestReport(): WeeklyReport? {
        readableDatabase.rawQuery(
            "SELECT report_json FROM weekly_reports ORDER BY week_key DESC, created_at DESC LIMIT 1",
            null
        ).use { c ->
            if (c.moveToFirst()) {
                return ReportJson.fromJson(JSONObject(c.getString(0)))
            }
        }
        return null
    }

    fun getReport(weekKey: String): WeeklyReport? {
        readableDatabase.rawQuery(
            "SELECT report_json FROM weekly_reports WHERE week_key = ?",
            arrayOf(weekKey)
        ).use { c ->
            if (c.moveToFirst()) {
                return ReportJson.fromJson(JSONObject(c.getString(0)))
            }
        }
        return null
    }

    fun listWeeks(): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        readableDatabase.rawQuery(
            "SELECT week_key, week_label FROM weekly_reports ORDER BY week_key DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(c.getString(0) to c.getString(1))
            }
        }
        return list
    }
}

object ReportJson {
    fun toJson(r: WeeklyReport): JSONObject {
        return JSONObject().apply {
            put("week_key", r.weekKey)
            put("week_label", r.weekLabel)
            put("generated_at", r.generatedAt)
            put("executive_summary", r.executiveSummary)
            put("news_items", JSONArray().apply {
                r.newsItems.forEach { n ->
                    put(JSONObject().apply {
                        put("cluster_id", n.clusterId)
                        put("title_tr", n.titleTr)
                        put("impact_score", n.impactScore)
                        put("topic_tag", n.topicTag)
                        put("published_at", n.publishedAt)
                        put("summary_bullets", JSONArray(n.summaryBullets))
                        put("why_important", n.whyImportant)
                        put("region", n.region)
                        put("sources", JSONArray().apply {
                            n.sources.forEach { s ->
                                put(JSONObject().apply {
                                    put("source_id", s.sourceId)
                                    put("source_name", s.sourceName)
                                    put("url", s.url)
                                    put("region", s.region)
                                })
                            }
                        })
                    })
                }
            })
            put("video_items", JSONArray().apply {
                r.videoItems.forEach { v ->
                    put(JSONObject().apply {
                        put("video_id", v.videoId)
                        put("channel_name", v.channelName)
                        put("title_tr", v.titleTr)
                        put("original_title", v.originalTitle)
                        put("duration_text", v.durationText)
                        put("published_at", v.publishedAt)
                        put("summary_bullets", JSONArray(v.summaryBullets))
                        put("watch_url", v.watchUrl)
                    })
                }
            })
            put("new_tools", JSONArray().apply {
                r.newTools.forEach { t ->
                    put(JSONObject().apply {
                        put("name", t.name)
                        put("description", t.description)
                        put("source", t.source)
                    })
                }
            })
            put("stats", JSONObject().apply {
                put("total_raw_news", r.stats.totalRawNews)
                put("deduplicated_news", r.stats.deduplicatedNews)
                put("total_videos", r.stats.totalVideos)
                put("total_tools", r.stats.totalTools)
                put("cache_hits", r.stats.cacheHits)
                put("api_calls_saved_pct", r.stats.apiCallsSavedPct)
                put("model_used", r.stats.modelUsed)
            })
        }
    }

    fun fromJson(obj: JSONObject): WeeklyReport {
        val newsArr = obj.optJSONArray("news_items") ?: JSONArray()
        val news = (0 until newsArr.length()).map { i ->
            val n = newsArr.getJSONObject(i)
            val bArr = n.optJSONArray("summary_bullets") ?: JSONArray()
            val sArr = n.optJSONArray("sources") ?: JSONArray()
            NewsCluster(
                clusterId = n.optString("cluster_id"),
                titleTr = n.optString("title_tr"),
                impactScore = n.optInt("impact_score", 5),
                topicTag = n.optString("topic_tag"),
                publishedAt = n.optString("published_at"),
                summaryBullets = (0 until bArr.length()).map { bArr.optString(it) },
                whyImportant = n.optString("why_important"),
                sources = (0 until sArr.length()).map { j ->
                    val s = sArr.getJSONObject(j)
                    SourceLink(
                        sourceId = s.optString("source_id"),
                        sourceName = s.optString("source_name"),
                        url = s.optString("url"),
                        region = s.optString("region")
                    )
                },
                region = n.optString("region", "global")
            )
        }
        val vidArr = obj.optJSONArray("video_items") ?: JSONArray()
        val videos = (0 until vidArr.length()).map { i ->
            val v = vidArr.getJSONObject(i)
            val bArr = v.optJSONArray("summary_bullets") ?: JSONArray()
            VideoSummary(
                videoId = v.optString("video_id"),
                channelName = v.optString("channel_name"),
                titleTr = v.optString("title_tr"),
                originalTitle = v.optString("original_title"),
                durationText = v.optString("duration_text"),
                publishedAt = v.optString("published_at"),
                summaryBullets = (0 until bArr.length()).map { bArr.optString(it) },
                watchUrl = v.optString("watch_url")
            )
        }
        val toolArr = obj.optJSONArray("new_tools") ?: JSONArray()
        val tools = (0 until toolArr.length()).map { i ->
            val t = toolArr.getJSONObject(i)
            AIToolEntry(t.optString("name"), t.optString("description"), t.optString("source"))
        }
        val st = obj.optJSONObject("stats") ?: JSONObject()
        return WeeklyReport(
            weekKey = obj.optString("week_key"),
            weekLabel = obj.optString("week_label"),
            generatedAt = obj.optString("generated_at"),
            executiveSummary = obj.optString("executive_summary"),
            newsItems = news,
            videoItems = videos,
            newTools = tools,
            stats = ReportStats(
                totalRawNews = st.optInt("total_raw_news"),
                deduplicatedNews = st.optInt("deduplicated_news"),
                totalVideos = st.optInt("total_videos"),
                totalTools = st.optInt("total_tools"),
                cacheHits = st.optInt("cache_hits"),
                apiCallsSavedPct = st.optInt("api_calls_saved_pct"),
                modelUsed = st.optString("model_used", "gemini-3.5-flash-lite")
            )
        )
    }
}
