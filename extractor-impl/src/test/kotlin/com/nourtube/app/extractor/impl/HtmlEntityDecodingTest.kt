package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Test

class HtmlEntityDecodingTest {

    @Test
    fun `decodes decimal numeric references`() {
        assertEquals("A", decodeHtmlEntities("&#65;"))
        assertEquals("hello", decodeHtmlEntities("&#104;&#101;&#108;&#108;&#111;"))
    }

    @Test
    fun `decodes hex numeric references, upper and lower case digits and x`() {
        assertEquals("A", decodeHtmlEntities("&#x41;")) // lowercase x, uppercase hex digit
        assertEquals("A", decodeHtmlEntities("&#X41;")) // uppercase X
        assertEquals("J", decodeHtmlEntities("&#x4a;")) // lowercase hex digit
        assertEquals("é", decodeHtmlEntities("&#xE9;")) // é, mixed-case hex digit
    }

    @Test
    fun `decodes the common named entities`() {
        assertEquals("&", decodeHtmlEntities("&amp;"))
        assertEquals("<", decodeHtmlEntities("&lt;"))
        assertEquals(">", decodeHtmlEntities("&gt;"))
        assertEquals("\"", decodeHtmlEntities("&quot;"))
        assertEquals("'", decodeHtmlEntities("&apos;"))
        assertEquals("\u00A0", decodeHtmlEntities("&nbsp;")) // non-breaking space (U+00A0), not a plain ASCII space
        // &#39; is the numeric form of an apostrophe -- goes through the decimal path, not the named table.
        assertEquals("'", decodeHtmlEntities("&#39;"))
    }

    @Test
    fun `decodes a mixed string of plain text, named entities, and numeric references`() {
        assertEquals(
            "Tom & Jerry: \"Cat's\" <best> friend",
            decodeHtmlEntities("Tom &amp; Jerry: &quot;Cat&#39;s&quot; &lt;best&gt; friend"),
        )
    }

    @Test
    fun `leaves an unterminated entity-like sequence untouched`() {
        assertEquals("AT&T", decodeHtmlEntities("AT&T"))
        assertEquals("Fish & Chips", decodeHtmlEntities("Fish & Chips"))
    }

    @Test
    fun `leaves an unknown named entity untouched`() {
        assertEquals("&foo;", decodeHtmlEntities("&foo;"))
    }

    @Test
    fun `leaves a numeric reference outside the valid unicode range untouched instead of crashing`() {
        assertEquals("&#99999999999;", decodeHtmlEntities("&#99999999999;"))
        assertEquals("&#x110000;", decodeHtmlEntities("&#x110000;")) // one past U+10FFFF, the max valid code point
    }

    @Test
    fun `decodes only one level of a double-escaped entity, leaving the produced text as literal`() {
        // &amp; decodes to '&' in a single pass; the '#39;' that follows it is NOT re-scanned as
        // part of that same pass, so it stays as literal text rather than also becoming an apostrophe.
        assertEquals("&#39;", decodeHtmlEntities("&amp;#39;"))
    }

    @Test
    fun `a string with no ampersand is returned as-is`() {
        val plain = "no entities here"
        assertEquals(plain, decodeHtmlEntities(plain))
    }

    @Test
    fun `decodes a real Arabic search-suggestion sample, decimal numeric references`() {
        // مرحبا (marhaban, "hello"): م=1605 ر=1585 ح=1581 ب=1576 ا=1575
        val escaped = "&#1605;&#1585;&#1581;&#1576;&#1575;"
        assertEquals("مرحبا", decodeHtmlEntities(escaped))
    }

    @Test
    fun `decodes a real Arabic sample embedded in a longer suggestion string`() {
        val escaped = "&#1575;&#1604;&#1587;&#1604;&#1575;&#1605; عليكم"
        assertEquals("السلام عليكم", decodeHtmlEntities(escaped))
    }
}
