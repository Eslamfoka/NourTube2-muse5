package com.nourtube.app.feature.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TakeoutSubscriptionsParserTest {

    @Test
    fun `parses a well-formed Takeout CSV into one subscription per row`() {
        val csv = """
            Channel Id,Channel Url,Channel Title
            UC1,https://www.youtube.com/channel/UC1,First Channel
            UC2,https://www.youtube.com/channel/UC2,Second Channel
        """.trimIndent()

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertEquals(
            listOf(
                ParsedSubscription("https://www.youtube.com/channel/UC1", "First Channel"),
                ParsedSubscription("https://www.youtube.com/channel/UC2", "Second Channel"),
            ),
            result,
        )
    }

    @Test
    fun `matches the header case-insensitively`() {
        val csv = """
            channel id,channel url,CHANNEL TITLE
            UC1,https://www.youtube.com/channel/UC1,First Channel
        """.trimIndent()

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertEquals(listOf(ParsedSubscription("https://www.youtube.com/channel/UC1", "First Channel")), result)
    }

    @Test
    fun `handles a quoted title containing a comma`() {
        val csv = """
            Channel Id,Channel Url,Channel Title
            UC1,https://www.youtube.com/channel/UC1,"Doe, John"
        """.trimIndent()

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertEquals(listOf(ParsedSubscription("https://www.youtube.com/channel/UC1", "Doe, John")), result)
    }

    @Test
    fun `handles an escaped double-quote inside a quoted title`() {
        val csv = """
            Channel Id,Channel Url,Channel Title
            UC1,https://www.youtube.com/channel/UC1,"The ""Best"" Channel"
        """.trimIndent()

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertEquals(listOf(ParsedSubscription("https://www.youtube.com/channel/UC1", "The \"Best\" Channel")), result)
    }

    @Test
    fun `tolerates a leading UTF-8 BOM`() {
        val csv = "﻿" + """
            Channel Id,Channel Url,Channel Title
            UC1,https://www.youtube.com/channel/UC1,First Channel
        """.trimIndent()

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertEquals(listOf(ParsedSubscription("https://www.youtube.com/channel/UC1", "First Channel")), result)
    }

    @Test
    fun `tolerates CRLF line endings`() {
        val csv = "Channel Id,Channel Url,Channel Title\r\n" +
            "UC1,https://www.youtube.com/channel/UC1,First Channel\r\n" +
            "UC2,https://www.youtube.com/channel/UC2,Second Channel\r\n"

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertEquals(2, result.size)
        assertEquals("First Channel", result[0].name)
        assertEquals("Second Channel", result[1].name)
    }

    @Test
    fun `skips malformed rows but keeps well-formed ones`() {
        val csv = """
            Channel Id,Channel Url,Channel Title
            UC1,https://www.youtube.com/channel/UC1,Good Channel
            ,,
            UC3,https://www.youtube.com/channel/UC3,
            UC4,https://www.youtube.com/channel/UC4,Another Good Channel
        """.trimIndent()

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertEquals(
            listOf(
                ParsedSubscription("https://www.youtube.com/channel/UC1", "Good Channel"),
                ParsedSubscription("https://www.youtube.com/channel/UC4", "Another Good Channel"),
            ),
            result,
        )
    }

    @Test
    fun `falls back to a canonical Channel Url when Channel Id is blank`() {
        val csv = """
            Channel Id,Channel Url,Channel Title
            ,https://www.youtube.com/channel/UC9,Fallback Channel
        """.trimIndent()

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertEquals(listOf(ParsedSubscription("https://www.youtube.com/channel/UC9", "Fallback Channel")), result)
    }

    @Test
    fun `ignores a non-canonical Channel Url when Channel Id is blank`() {
        val csv = """
            Channel Id,Channel Url,Channel Title
            ,https://www.youtube.com/@somehandle,Handle Channel
        """.trimIndent()

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertTrue(result.isEmpty())
    }

    @Test
    fun `parses an Arabic-locale Takeout export by content shape`() {
        // Real-world shape from a user's export: translated header + http:// (not https) urls.
        val csv = "معرّف القناة,عنوان Url للقناة,عنوان القناة\n" +
            "UC-4KnPMmZzwAzW7SbVATUZQ,http://www.youtube.com/channel/UC-4KnPMmZzwAzW7SbVATUZQ,AJ+ كبريت\n" +
            "UC1NuE6xeMyyTCHq0sKjJ5IQ,http://www.youtube.com/channel/UC1NuE6xeMyyTCHq0sKjJ5IQ,دروس الشيخ نبيل العوضي\n"

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertEquals(
            listOf(
                ParsedSubscription("https://www.youtube.com/channel/UC-4KnPMmZzwAzW7SbVATUZQ", "AJ+ كبريت"),
                ParsedSubscription("https://www.youtube.com/channel/UC1NuE6xeMyyTCHq0sKjJ5IQ", "دروس الشيخ نبيل العوضي"),
            ),
            result,
        )
    }

    @Test
    fun `content fallback extracts the id from the url column when the id column is blank`() {
        val csv = "معرّف القناة,عنوان Url للقناة,عنوان القناة\n" +
            ",http://www.youtube.com/channel/UC4oW7LDrlfOzK33JSRG0biQ,تاريخ و كورافيا\n"

        val result = TakeoutSubscriptionsParser.parse(csv)

        assertEquals(
            listOf(ParsedSubscription("https://www.youtube.com/channel/UC4oW7LDrlfOzK33JSRG0biQ", "تاريخ و كورافيا")),
            result,
        )
    }

    @Test
    fun `an empty file yields no subscriptions`() {
        assertTrue(TakeoutSubscriptionsParser.parse("").isEmpty())
    }

    @Test
    fun `a header-only file yields no subscriptions`() {
        val csv = "Channel Id,Channel Url,Channel Title"

        assertTrue(TakeoutSubscriptionsParser.parse(csv).isEmpty())
    }

    @Test
    fun `a file with an unrecognizable header yields no subscriptions`() {
        val csv = """
            Foo,Bar,Baz
            1,2,3
        """.trimIndent()

        assertTrue(TakeoutSubscriptionsParser.parse(csv).isEmpty())
    }

    @Test
    fun `parses a NewPipe subscriptions-json export`() {
        val json = """
            {
              "app_version": "0.19.0",
              "app_version_int": 953,
              "subscriptions": [
                { "service_id": 0, "url": "https://www.youtube.com/channel/UC1", "name": "First Channel" },
                { "service_id": 0, "url": "https://www.youtube.com/channel/UC2", "name": "Second Channel" }
              ]
            }
        """.trimIndent()

        val result = TakeoutSubscriptionsParser.parse(json)

        assertEquals(
            listOf(
                ParsedSubscription("https://www.youtube.com/channel/UC1", "First Channel"),
                ParsedSubscription("https://www.youtube.com/channel/UC2", "Second Channel"),
            ),
            result,
        )
    }

    @Test
    fun `skips NewPipe entries missing a url or name`() {
        val json = """
            {
              "subscriptions": [
                { "url": "https://www.youtube.com/channel/UC1", "name": "Has Both" },
                { "url": "https://www.youtube.com/channel/UC2" },
                { "name": "Missing Url" }
              ]
            }
        """.trimIndent()

        val result = TakeoutSubscriptionsParser.parse(json)

        assertEquals(listOf(ParsedSubscription("https://www.youtube.com/channel/UC1", "Has Both")), result)
    }

    @Test
    fun `malformed JSON yields no subscriptions instead of throwing`() {
        val result = TakeoutSubscriptionsParser.parse("{ this is not valid json")

        assertTrue(result.isEmpty())
    }
}
