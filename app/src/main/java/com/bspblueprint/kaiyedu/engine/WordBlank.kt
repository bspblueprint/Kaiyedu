package com.bspblueprint.kaiyedu.engine

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object WordBlank {
    /** An empty document with the usual styles. */
    fun write(target: File) {
        fun style(id: String, name: String, run: String, para: String = "") =
            "<w:style w:type=\"paragraph\" w:styleId=\"$id\"><w:name w:val=\"$name\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/><w:pPr>$para</w:pPr><w:rPr>$run</w:rPr></w:style>"
        fun heading(level: Int, size: Int) = style("Heading$level", "heading $level", "<w:b/><w:bCs/><w:color w:val=\"1F3864\"/><w:sz w:val=\"$size\"/><w:szCs w:val=\"$size\"/>",
            "<w:keepNext/><w:spacing w:before=\"240\" w:after=\"80\"/><w:outlineLvl w:val=\"${level - 1}\"/>")
        val w = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        val office = "application/vnd.openxmlformats-officedocument.wordprocessingml"
        val relations = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val parts = listOf(
            "[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/word/document.xml\" ContentType=\"$office.document.main+xml\"/><Override PartName=\"/word/styles.xml\" ContentType=\"$office.styles+xml\"/></Types>",
            "_rels/.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"$relations/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
            "word/_rels/document.xml.rels" to "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"$relations/styles\" Target=\"styles.xml\"/></Relationships>",
            "word/styles.xml" to "<w:styles $w><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:cs=\"Nirmala UI\"/><w:sz w:val=\"22\"/><w:szCs w:val=\"22\"/></w:rPr></w:rPrDefault>" +
                "<w:pPrDefault><w:pPr><w:spacing w:after=\"120\" w:line=\"264\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>" +
                "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>" +
                style("Title", "Title", "<w:color w:val=\"1F3864\"/><w:sz w:val=\"52\"/><w:szCs w:val=\"52\"/>", "<w:spacing w:after=\"200\"/>") + heading(1, 32) + heading(2, 28) + heading(3, 24) + "</w:styles>",
            "word/document.xml" to "<w:document $w><w:body><w:p/><w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>"
        )
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            for ((name, xml) in parts) { zip.putNextEntry(ZipEntry(name)); zip.write((head + xml).toByteArray()); zip.closeEntry() }
        }
    }
}
