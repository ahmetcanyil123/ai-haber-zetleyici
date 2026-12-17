package com.acyil.aiweeklydigest

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var db: DigestDatabase
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var printWebView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = DigestDatabase(this)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        return true
                    }
                    return false
                }
            }
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
            loadUrl("file:///android_asset/index.html")
        }
        setContentView(webView)
    }

    private fun printHtmlToPdf(report: WeeklyReport) {
        val pwv = WebView(this)
        pwv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                val pm = getSystemService(Context.PRINT_SERVICE) as PrintManager
                val jobName = "AI-Bulten-${report.weekKey}"
                val adapter = view.createPrintDocumentAdapter(jobName)
                pm.print(jobName, adapter, PrintAttributes.Builder().build())
                printWebView = null
            }
        }
        pwv.loadDataWithBaseURL(null, Exporters.renderHtml(report), "text/html", "UTF-8", null)
        printWebView = pwv
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun getInitialState(): String {
            val apiKey = db.getSetting("gemini_api_key").orEmpty()
            val model = db.getSetting("gemini_model") ?: "gemini-3.5-flash-lite"
            val masked = if (apiKey.length > 10) "${apiKey.take(6)}...${apiKey.takeLast(4)}" else ""
            val latest = db.getLatestReport()
            val weeks = JSONArray().apply {
                db.listWeeks().forEach { (k, lbl) ->
                    put(JSONObject().apply {
                        put("week_key", k)
                        put("week_label", lbl)
                    })
                }
            }
            return JSONObject().apply {
                put("api_key_set", apiKey.isNotBlank())
                put("api_key_masked", masked)
                put("model", model)
                put("weeks", weeks)
                if (latest != null) put("report", ReportJson.toJson(latest))
            }.toString()
        }

        @JavascriptInterface
        fun saveConfig(apiKey: String, model: String) {
            if (apiKey.isNotBlank()) db.setSetting("gemini_api_key", apiKey.trim())
            if (model.isNotBlank()) db.setSetting("gemini_model", model.trim())
        }

        @JavascriptInterface
        fun generateReport(apiKeyInput: String, modelInput: String) {
            if (apiKeyInput.isNotBlank()) db.setSetting("gemini_api_key", apiKeyInput.trim())
            if (modelInput.isNotBlank()) db.setSetting("gemini_model", modelInput.trim())

            val activeKey = db.getSetting("gemini_api_key").orEmpty()
            val activeModel = db.getSetting("gemini_model") ?: "gemini-3.5-flash-lite"

            scope.launch {
                try {
                    val report = GeminiAnalyzer.generateReport(db, activeKey, activeModel)
                    val jsonStr = ReportJson.toJson(report).toString()
                    val weeks = JSONArray().apply {
                        db.listWeeks().forEach { (k, lbl) ->
                            put(JSONObject().apply {
                                put("week_key", k)
                                put("week_label", lbl)
                            })
                        }
                    }
                    val payload = JSONObject().apply {
                        put("report", JSONObject(jsonStr))
                        put("weeks", weeks)
                    }.toString()
                    webView.evaluateJavascript("window.onReportReady($payload)", null)
                } catch (e: Exception) {
                    val err = JSONObject.quote(e.message ?: "Bilinmeyen hata")
                    webView.evaluateJavascript("window.onReportError($err)", null)
                }
            }
        }

        @JavascriptInterface
        fun loadWeek(weekKey: String): String {
            val r = db.getReport(weekKey) ?: return "{}"
            return ReportJson.toJson(r).toString()
        }

        @JavascriptInterface
        fun exportReport(weekKey: String, fmt: String) {
            val report = db.getReport(weekKey) ?: db.getLatestReport() ?: return
            runOnUiThread {
                when (fmt) {
                    "html" -> Exporters.shareFile(
                        this@MainActivity,
                        "ai-bulten-${report.weekKey}.html",
                        "text/html",
                        Exporters.renderHtml(report).toByteArray(Charsets.UTF_8)
                    )
                    "docx" -> Exporters.shareFile(
                        this@MainActivity,
                        "ai-bulten-${report.weekKey}.docx",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        Exporters.buildDocxBytes(report)
                    )
                    "pdf" -> printHtmlToPdf(report)
                }
            }
        }
    }
}
