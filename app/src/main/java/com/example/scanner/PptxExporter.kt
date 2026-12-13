package com.example.scanner

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class PptxSlideInput(
    val imageFile: File,
    val widthPx: Int,
    val heightPx: Int,
    val caption: String = ""
)

/**
 * Pure Kotlin OOXML PowerPoint (.pptx) writer creating valid widescreen 16:9 presentations
 * with one scanned page per slide, streaming slide media directly without loading full files
 * into RAM.
 */
@Singleton
class PptxExporter @Inject constructor() {

    fun writePptx(
        documentTitle: String,
        slides: List<PptxSlideInput>,
        outputFile: File
    ): Boolean {
        val validSlides = slides.filter { it.imageFile.exists() && it.imageFile.length() > 0L }
        if (validSlides.isEmpty()) return false

        outputFile.parentFile?.mkdirs()
        val tempFile = File(outputFile.parentFile, "${outputFile.name}.${System.nanoTime()}.tmp")
        return try {
            ZipOutputStream(FileOutputStream(tempFile)).use { zip ->
                writeTextEntry(zip, "[Content_Types].xml", buildContentTypesXml(validSlides.size))
                writeTextEntry(zip, "_rels/.rels", ROOT_RELS)
                writeTextEntry(zip, "ppt/presentation.xml", buildPresentationXml(validSlides.size))
                writeTextEntry(zip, "ppt/_rels/presentation.xml.rels", buildPresentationRelsXml(validSlides.size))
                writeTextEntry(zip, "ppt/slideMasters/slideMaster1.xml", SLIDE_MASTER_XML)
                writeTextEntry(zip, "ppt/slideMasters/_rels/slideMaster1.xml.rels", SLIDE_MASTER_RELS)
                writeTextEntry(zip, "ppt/slideLayouts/slideLayout1.xml", SLIDE_LAYOUT_XML)
                writeTextEntry(zip, "ppt/slideLayouts/_rels/slideLayout1.xml.rels", SLIDE_LAYOUT_RELS)
                writeTextEntry(zip, "ppt/theme/theme1.xml", THEME_XML)

                validSlides.forEachIndexed { idx, slide ->
                    val n = idx + 1
                    writeFileEntry(zip, "ppt/media/image$n.jpg", slide.imageFile)
                    val (offX, offY, extX, extY) = fitImageToSlideEmu(slide.widthPx, slide.heightPx)
                    writeTextEntry(
                        zip,
                        "ppt/slides/slide$n.xml",
                        buildSlideXml(
                            slideNumber = n,
                            title = documentTitle,
                            offX = offX,
                            offY = offY,
                            extX = extX,
                            extY = extY
                        )
                    )
                    writeTextEntry(
                        zip,
                        "ppt/slides/_rels/slide$n.xml.rels",
                        buildSlideRelsXml(n)
                    )
                }
            }
            ImageProcessor.replaceFileAtomically(tempFile, outputFile)
        } catch (_: OutOfMemoryError) {
            tempFile.delete()
            false
        } catch (_: Exception) {
            tempFile.delete()
            false
        }
    }

    internal fun fitImageToSlideEmu(widthPx: Int, heightPx: Int): SlidePlacementEmu {
        val safeW = if (widthPx > 0) widthPx.toDouble() else 1600.0
        val safeH = if (heightPx > 0) heightPx.toDouble() else 900.0
        val maxW = (SLIDE_WIDTH_EMU - MARGIN_EMU * 2).toDouble()
        val maxH = (SLIDE_HEIGHT_EMU - MARGIN_EMU * 2).toDouble()
        val scale = minOf(maxW / safeW, maxH / safeH)
        val extX = (safeW * scale).toLong().coerceAtLeast(1L)
        val extY = (safeH * scale).toLong().coerceAtLeast(1L)
        val offX = ((SLIDE_WIDTH_EMU - extX) / 2L).coerceAtLeast(0L)
        val offY = ((SLIDE_HEIGHT_EMU - extY) / 2L).coerceAtLeast(0L)
        return SlidePlacementEmu(offX = offX, offY = offY, extX = extX, extY = extY)
    }

    private fun buildContentTypesXml(slideCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Default Extension="jpg" ContentType="image/jpeg"/>""")
        append("""<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""")
        append("""<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>""")
        append("""<Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>""")
        append("""<Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>""")
        for (i in 1..slideCount) {
            append("""<Override PartName="/ppt/slides/slide$i.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""")
        }
        append("</Types>")
    }

    private fun buildPresentationXml(slideCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">""")
        append("""<p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst>""")
        append("<p:sldIdLst>")
        for (i in 1..slideCount) {
            val sldId = 255 + i
            val relId = i + 1
            append("""<p:sldId id="$sldId" r:id="rId$relId"/>""")
        }
        append("</p:sldIdLst>")
        append("""<p:sldSz cx="$SLIDE_WIDTH_EMU" cy="$SLIDE_HEIGHT_EMU"/>""")
        append("""<p:notesSz cx="6858000" cy="9144000"/>""")
        append("</p:presentation>")
    }

    private fun buildPresentationRelsXml(slideCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        append("""<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>""")
        for (i in 1..slideCount) {
            val relId = i + 1
            append("""<Relationship Id="rId$relId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide$i.xml"/>""")
        }
        append("</Relationships>")
    }

    private fun buildSlideXml(
        slideNumber: Int,
        title: String,
        offX: Long,
        offY: Long,
        extX: Long,
        extY: Long
    ): String {
        val safeTitle = OoxmlExporter.escapeXml("$title - Page $slideNumber")
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>
      <p:pic>
        <p:nvPicPr>
          <p:cNvPr id="2" name="$safeTitle"/>
          <p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr>
          <p:nvPr/>
        </p:nvPicPr>
        <p:blipFill>
          <a:blip r:embed="rId2"/>
          <a:stretch><a:fillRect/></a:stretch>
        </p:blipFill>
        <p:spPr>
          <a:xfrm><a:off x="$offX" y="$offY"/><a:ext cx="$extX" cy="$extY"/></a:xfrm>
          <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
        </p:spPr>
      </p:pic>
    </p:spTree>
  </p:cSld>
</p:sld>"""
    }

    private fun buildSlideRelsXml(slideNumber: Int): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image$slideNumber.jpg"/>
</Relationships>"""

    private fun writeTextEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun writeFileEntry(zip: ZipOutputStream, name: String, file: File) {
        zip.putNextEntry(ZipEntry(name))
        FileInputStream(file).use { input ->
            input.copyTo(zip, bufferSize = 16 * 1024)
        }
        zip.closeEntry()
    }

    data class SlidePlacementEmu(
        val offX: Long,
        val offY: Long,
        val extX: Long,
        val extY: Long
    )

    companion object {
        const val MIME_PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        const val SLIDE_WIDTH_EMU = 12192000L  // 13.333 in (16:9 widescreen)
        const val SLIDE_HEIGHT_EMU = 6858000L  // 7.5 in
        const val MARGIN_EMU = 228600L         // 0.25 in

        private const val ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

        private const val SLIDE_MASTER_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val="FFFFFF"/></a:solidFill><a:effectLst/></p:bgPr></p:bg><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
  <p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>
  <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>
</p:sldMaster>"""

        private const val SLIDE_MASTER_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="../theme/theme1.xml"/>
</Relationships>"""

        private const val SLIDE_LAYOUT_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="blank">
  <p:cSld name="Blank"><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
</p:sldLayout>"""

        private const val SLIDE_LAYOUT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
</Relationships>"""

        private const val THEME_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="ScanKaro">
  <a:themeElements>
    <a:clrScheme name="ScanKaro">
      <a:dk1><a:srgbClr val="141619"/></a:dk1><a:lt1><a:srgbClr val="FFFFFF"/></a:lt1>
      <a:dk2><a:srgbClr val="1E2227"/></a:dk2><a:lt2><a:srgbClr val="F6F8FA"/></a:lt2>
      <a:accent1><a:srgbClr val="20C997"/></a:accent1><a:accent2><a:srgbClr val="4C9AFF"/></a:accent2>
      <a:accent3><a:srgbClr val="F5A623"/></a:accent3><a:accent4><a:srgbClr val="FF6B6B"/></a:accent4>
      <a:accent5><a:srgbClr val="38BDF8"/></a:accent5><a:accent6><a:srgbClr val="34D399"/></a:accent6>
      <a:hlink><a:srgbClr val="20C997"/></a:hlink><a:folHlink><a:srgbClr val="0D9488"/></a:folHlink>
    </a:clrScheme>
    <a:fontScheme name="ScanKaro">
      <a:majorFont><a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/></a:majorFont>
      <a:minorFont><a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/></a:minorFont>
    </a:fontScheme>
    <a:fmtScheme name="ScanKaro">
      <a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:fillStyleLst>
      <a:lnStyleLst><a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln></a:lnStyleLst>
      <a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>
      <a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:bgFillStyleLst>
    </a:fmtScheme>
  </a:themeElements>
</a:theme>"""
    }
}
