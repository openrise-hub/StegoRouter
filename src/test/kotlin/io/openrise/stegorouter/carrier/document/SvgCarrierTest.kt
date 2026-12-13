package io.openrise.stegorouter.carrier.document

import io.openrise.stegorouter.carrier.FileType
import io.openrise.stegorouter.config.SvgStegoConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

class SvgCarrierTest {
    @Test
    fun `embed and extract with comments`() {
        val carrier = createMinimalSvg()
        val payload = "Hello, SVG!".toByteArray()
        val config = SvgStegoConfig(useComments = true, useWhitespace = false, useAttributes = false)
        val svgCarrier = SvgCarrier(config)

        val embedded = svgCarrier.embed(carrier, payload)
        val extracted = svgCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `embed and extract with whitespace`() {
        val carrier = createMinimalSvg()
        val payload = "Test".toByteArray()
        val config = SvgStegoConfig(useComments = false, useWhitespace = true, useAttributes = false)
        val svgCarrier = SvgCarrier(config)

        val embedded = svgCarrier.embed(carrier, payload)
        val extracted = svgCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `embed and extract with attributes`() {
        val carrier = createMinimalSvg()
        val payload = "Attr".toByteArray()
        val config = SvgStegoConfig(useComments = false, useWhitespace = false, useAttributes = true)
        val svgCarrier = SvgCarrier(config)

        val embedded = svgCarrier.embed(carrier, payload)
        val extracted = svgCarrier.extract(embedded)

        assertThat(extracted).isEqualTo(payload)
    }

    @Test
    fun `calculate capacity returns positive value`() {
        val carrier = createMinimalSvg()
        val svgCarrier = SvgCarrier()

        val capacity = svgCarrier.calculateCapacity(carrier)

        assertThat(capacity).isGreaterThan(0)
    }

    @Test
    fun `embed throws exception for invalid SVG`() {
        val invalidCarrier = "not an svg".toByteArray()
        val payload = "Test".toByteArray()
        val svgCarrier = SvgCarrier()

        assertThatThrownBy { svgCarrier.embed(invalidCarrier, payload) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `supported type returns SVG`() {
        val svgCarrier = SvgCarrier()

        assertThat(svgCarrier.supportedType()).isEqualTo(FileType.SVG)
    }

    @Test
    fun `default config round trip preserves XML declaration and DOM validity`() {
        val carrier = createMinimalSvg()
        val payload = "Default SVG config payload!".toByteArray()
        val svgCarrier = SvgCarrier()

        val embedded = svgCarrier.embed(carrier, payload)
        val embeddedText = String(embedded, Charsets.UTF_8)
        assertThat(embeddedText).startsWith("""<?xml version="1.0"?>""")

        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(embedded))
        assertThat(document.documentElement.tagName).isEqualTo("svg")

        assertThat(svgCarrier.extract(embedded)).isEqualTo(payload)
    }

    @Test
    fun `self-closing svg embeds and extracts cleanly`() {
        val carrier = """<?xml version="1.0"?><svg xmlns="http://www.w3.org/2000/svg" width="100" height="100"/>""".toByteArray()
        val payload = "Self closing!".toByteArray()
        val svgCarrier = SvgCarrier()

        val embedded = svgCarrier.embed(carrier, payload)
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(embedded))
        assertThat(document.documentElement.tagName).isEqualTo("svg")
        assertThat(svgCarrier.extract(embedded)).isEqualTo(payload)
    }

    @Test
    fun `extract returns empty on unmodified SVG and rejects malformed comment hex`() {
        val svgCarrier = SvgCarrier()
        assertThat(svgCarrier.extract(createMinimalSvg())).isEmpty()

        val malformed = """<svg xmlns="http://www.w3.org/2000/svg"><!-- SR:ZZZ --></svg>""".toByteArray()
        assertThatThrownBy { svgCarrier.extract(malformed) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }

    private fun createMinimalSvg(): ByteArray {
        val elements =
            (1..120).joinToString("\n") { i ->
                """  <rect x="${i * 2}" y="${i * 3}" width="10" height="10" fill="blue"/>"""
            }
        return """<?xml version="1.0"?>
<svg xmlns="http://www.w3.org/2000/svg" width="100" height="100">
$elements
</svg>""".toByteArray()
    }
}
