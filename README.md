# AI Haber Özetleyici (Android)

Haftalık Yapay Zeka Haber ve Video Özetleyici uygulamasının yerel Android sürümüdür.

## Özellikler
- 7 web kaynağından ve 2 YouTube kanalından (`@PaulJLipsky`, `@mreflow`) son 7 günün içeriklerini çeker.
- Maksimum **20** haber, **5** kapsamlı YouTube video özeti ve **20** yeni AI aracı listeler.
- SQLite ile yerel önbellekleme yapar ve `gemini-3.5-flash-lite` / `gemini-3.1-flash-lite` modelleriyle otomatik yedeklemeli çalışır.
- Raporları **HTML**, **PDF** ve **Word (.docx)** olarak dışa aktarır.

## GitHub Üzerinden APK İndirme
1. Bu klasördeki tüm dosyaları (`.github` klasörü dahil) GitHub'da yeni bir depoya (`main` dalına) yükleyin.
2. GitHub Actions otomatik olarak APK dosyasını derleyecektir (~2 dakika).
3. Depo sayfasının sağındaki **Releases** bölümünden (veya **Actions** sekmesindeki `AI-Haber-Ozetleyici-APK` çıktısından) `AI-Haber-Ozetleyici.apk` dosyasını telefonunuza indirip kurabilirsiniz.
