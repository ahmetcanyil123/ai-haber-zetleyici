package com.acyil.aiweeklydigest

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Exporters {
    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    fun renderHtml(report: WeeklyReport): String {
        val newsHtml = report.newsItems.joinToString("\n") { item ->
            val bullets = item.summaryBullets.joinToString("") { "<li>${esc(it)}</li>" }
            val sources = item.sources.joinToString(" ") {
                """<a class="source-pill" href="${esc(it.url)}">${esc(it.sourceName)}</a>"""
            }
            val scoreCls = when {
                item.impactScore >= 8 -> "score-high"
                item.impactScore >= 6 -> "score-mid"
                else -> "score-low"
            }
            """
            <article class="card">
              <div class="card-meta">
                <span class="badge $scoreCls">Etki: ${item.impactScore}/10</span>
                <span class="badge tag">${esc(item.topicTag)}</span>
                <span class="date">${esc(item.publishedAt)}</span>
              </div>
              <h3>${esc(item.titleTr)}</h3>
              <ul class="bullets">$bullets</ul>
              <div class="why-box"><strong>Neden Önemli?</strong> ${esc(item.whyImportant)}</div>
              <div class="sources-row"><span class="sources-label">Kaynaklar:</span> $sources</div>
            </article>
            """.trimIndent()
        }

        val videosHtml = report.videoItems.joinToString("\n") { v ->
            val bullets = v.summaryBullets.joinToString("") { "<li>${esc(it)}</li>" }
            """
            <article class="card">
              <div class="card-meta">
                <span class="badge tag">${esc(v.channelName)}</span>
                <span class="badge score-low">Süre: ${esc(v.durationText)}</span>
                <span class="date">${esc(v.publishedAt)}</span>
              </div>
              <h3>${esc(v.titleTr)}</h3>
              <ul class="bullets">$bullets</ul>
              <div class="sources-row"><a class="watch-btn" href="${esc(v.watchUrl)}">Videoyu İzle &rarr;</a></div>
            </article>
            """.trimIndent()
        }

        val toolsRows = report.newTools.joinToString("\n") { t ->
            "<tr><td><strong>${esc(t.name)}</strong></td><td>${esc(t.description)}</td><td>${esc(t.source)}</td></tr>"
        }
        val toolsSection = if (report.newTools.isNotEmpty()) {
            """
            <section class="section">
              <h2>Haftanın Yeni AI Araçları</h2>
              <table class="tools-table">
                <thead><tr><th>Araç Adı</th><th>Ne İşe Yarar?</th><th>Kaynak</th></tr></thead>
                <tbody>$toolsRows</tbody>
              </table>
            </section>
            """.trimIndent()
        } else ""

        return """<!DOCTYPE html>
<html lang="tr">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Haftalık Yapay Zeka Bülteni — ${esc(report.weekLabel)}</title>
  <style>
    body { margin:0; padding:24px 14px; font-family:sans-serif; background:#f8fafc; color:#0f172a; line-height:1.6; }
    .container { max-width:900px; margin:0 auto; }
    .header { background:#0f172a; color:#fff; padding:24px; border-radius:14px; margin-bottom:20px; }
    .header h1 { margin:0 0 6px; font-size:22px; }
    .header p { margin:0; color:#cbd5e1; font-size:13px; }
    .exec-box { background:#fff; border-left:5px solid #2563eb; border-radius:10px; padding:16px 20px; margin-bottom:22px; }
    .section { margin-bottom:26px; }
    .section h2 { font-size:18px; border-bottom:2px solid #e2e8f0; padding-bottom:6px; }
    .card { background:#fff; border:1px solid #e2e8f0; border-radius:10px; padding:16px 18px; margin-bottom:14px; }
    .card-meta { display:flex; flex-wrap:wrap; gap:6px; align-items:center; font-size:12px; }
    .badge { padding:2px 9px; border-radius:999px; font-weight:600; }
    .score-high { background:#fee2e2; color:#991b1b; }
    .score-mid { background:#fef3c7; color:#92400e; }
    .score-low { background:#e2e8f0; color:#334155; }
    .tag { background:#eff6ff; color:#1d4ed8; }
    .date { color:#475569; margin-left:auto; }
    .why-box { background:#f8fafc; border:1px solid #e2e8f0; border-radius:8px; padding:8px 12px; font-size:13px; margin:10px 0; }
    .source-pill, .watch-btn { display:inline-block; padding:4px 10px; border-radius:6px; text-decoration:none; font-size:12px; font-weight:600; }
    .source-pill { background:#eff6ff; color:#1d4ed8; }
    .watch-btn { background:#dc2626; color:#fff; }
    .tools-table { width:100%; border-collapse:collapse; background:#fff; border:1px solid #e2e8f0; }
    .tools-table th, .tools-table td { padding:10px 12px; border-bottom:1px solid #e2e8f0; text-align:left; font-size:13px; }
    .tools-table th { background:#f1f5f9; }
  </style>
</head>
<body>
  <div class="container">
    <header class="header">
      <h1>Haftalık Yapay Zeka Haber ve Video Bülteni</h1>
      <p>${esc(report.weekLabel)} &bull; ${report.stats.deduplicatedNews} Haber &bull; ${report.stats.totalVideos} Video</p>
    </header>
    <section class="exec-box">
      <h2>Haftanın Yönetici Özeti (Büyük Resim)</h2>
      <p>${esc(report.executiveSummary)}</p>
    </section>
    <section class="section">
      <h2>Haftanın Öne Çıkan AI Haberleri</h2>
      $newsHtml
    </section>
    <section class="section">
      <h2>YouTube Video Özetleri</h2>
      $videosHtml
    </section>
    $toolsSection
  </div>
</body>
</html>"""
    }

    private fun xmlPara(text: String, bold: Boolean = false, sizeHalfPt: Int = 22): String {
        val bTag = if (bold) "<w:b/>" else ""
        return """<w:p><w:r><w:rPr>$bTag<w:sz w:val="$sizeHalfPt"/></w:rPr><w:t xml:space="preserve">${esc(text)}</w:t></w:r></w:p>"""
    }

    fun buildDocxBytes(report: WeeklyReport): ByteArray {
        val body = StringBuilder()
        body.append(xmlPara("Haftalık Yapay Zeka Haber ve Video Bülteni", bold = true, sizeHalfPt = 32))
        body.append(xmlPara("${report.weekLabel} | ${report.stats.deduplicatedNews} Haber | ${report.stats.totalVideos} Video", sizeHalfPt = 20))
        body.append(xmlPara("Haftanın Yönetici Özeti (Büyük Resim)", bold = true, sizeHalfPt = 26))
        body.append(xmlPara(report.executiveSummary))

        body.append(xmlPara("Haftanın Öne Çıkan AI Haberleri", bold = true, sizeHalfPt = 26))
        report.newsItems.forEachIndexed { idx, item ->
            body.append(xmlPara("${idx + 1}. ${item.titleTr}", bold = true, sizeHalfPt = 24))
            body.append(xmlPara("Etki: ${item.impactScore}/10 | ${item.topicTag} | ${item.publishedAt}", sizeHalfPt = 19))
            item.summaryBullets.forEach { b -> body.append(xmlPara("• $b")) }
            body.append(xmlPara("Neden Önemli? ${item.whyImportant}", bold = true))
            body.append(xmlPara("Kaynaklar: ${item.sources.joinToString(", ") { "${it.sourceName} (${it.url})" }}", sizeHalfPt = 18))
        }

        body.append(xmlPara("YouTube Video Özetleri", bold = true, sizeHalfPt = 26))
        report.videoItems.forEach { v ->
            body.append(xmlPara("${v.channelName} — ${v.titleTr}", bold = true, sizeHalfPt = 24))
            body.append(xmlPara("Süre: ${v.durationText} | ${v.publishedAt}", sizeHalfPt = 19))
            v.summaryBullets.forEach { b -> body.append(xmlPara("• $b")) }
            body.append(xmlPara("Videoyu İzle: ${v.watchUrl}", sizeHalfPt = 18))
        }

        if (report.newTools.isNotEmpty()) {
            body.append(xmlPara("Haftanın Yeni AI Araçları", bold = true, sizeHalfPt = 26))
            report.newTools.forEach { t ->
                body.append(xmlPara("• ${t.name} (${t.source}): ${t.description}"))
            }
        }

        val docXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>$body<w:sectPr/></w:body>
</w:document>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun add(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            add("[Content_Types].xml", contentTypes)
            add("_rels/.rels", rels)
            add("word/document.xml", docXml)
        }
        return baos.toByteArray()
    }

    fun shareFile(context: Context, filename: String, mimeType: String, bytes: ByteArray) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, filename)
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Raporu Paylaş / Kaydet"))
    }
}
