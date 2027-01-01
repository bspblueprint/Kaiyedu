# Kaiyedu (கையேடு)

An Android app for PDF and Office files. Files stay on the phone. Kotlin, Jetpack Compose, PdfBox-Android and Google ML Kit. Android 9 or newer.

## What it does
- **Open** PDF, .docx, .xlsx, .pptx and text files. Office files are shown as text, without pictures or layout.
- **Sign a PDF**: draw once, then tap the spot on the page. The page keeps everything it had.
- **Add text to a PDF page**, in any language the phone can show.
- **Scan** paper into a PDF, and read the text from it (Latin letters only; ML Kit can't read Tamil pages).
- **Listen**, in the language of the text, if that voice is installed on the phone.
- **Translate** between 12 languages, Tamil included. Each language downloads once.
- **Compress** PDFs, turn **pictures into a PDF**, and save any text as a PDF.

## Not there yet
Saving as Word, Excel or PowerPoint; changing words already printed in a PDF; listening with lock-screen controls; PDFs locked with a password; the old .doc, .xls and .ppt formats.

## Build
Put these files at the top of a GitHub repository. Each push to `main` runs `.github/workflows/build.yml`: it builds the APK, tests it on virtual phones with Android 11 and 15, and adds it under Releases.
Add a repository secret `KEYSTORE_PASSWORD` (16 or more characters) before the first build, so that new versions install over old ones.
