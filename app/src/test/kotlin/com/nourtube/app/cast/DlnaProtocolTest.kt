package com.nourtube.app.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The DLNA/UPnP protocol logic behind **Cast to TV**, tested as pure functions.
 *
 * ## Why DLNA and not Google Cast
 *
 * The Cast SDK is a Google Play Services library and **the owner's Huawei has no Play Services** —
 * the same trap recorded for ML Kit during the QR work: the obvious choice would work on every phone
 * except the one that matters. DLNA is plain network protocol (SSDP over UDP multicast, then SOAP
 * over HTTP), so it needs nothing from Google and is spoken natively by most smart TVs.
 *
 * ## Why these are pure functions
 *
 * Sockets cannot be stood up in a unit test, but almost none of the difficulty lives in the sockets
 * — it lives in parsing vendor-specific XML and building envelopes exactly as renderers expect. The
 * same split the codebase already uses for `shouldPrefetchNext` and `externalIdOutcome`.
 */
class DlnaProtocolTest {

    // --- SSDP discovery --------------------------------------------------------------------------

    private val ssdpResponse = """
        HTTP/1.1 200 OK
        CACHE-CONTROL: max-age=1800
        EXT:
        LOCATION: http://192.168.1.42:9197/dmr/SamsungMRDesc.xml
        SERVER: Linux/9.0 UPnP/1.0 Samsung/1.0
        ST: urn:schemas-upnp-org:device:MediaRenderer:1
        USN: uuid:0d8dab1e::urn:schemas-upnp-org:device:MediaRenderer:1
    """.trimIndent()

    @Test
    fun `the LOCATION header is read from an ssdp response`() {
        assertEquals("http://192.168.1.42:9197/dmr/SamsungMRDesc.xml", parseSsdpLocation(ssdpResponse))
    }

    /** Header names are case-insensitive on the wire, and renderers genuinely differ. */
    @Test
    fun `a lowercase location header is still read`() {
        assertEquals("http://10.0.0.5:8200/desc.xml", parseSsdpLocation("HTTP/1.1 200 OK\r\nlocation: http://10.0.0.5:8200/desc.xml\r\n"))
    }

    @Test
    fun `a response with no location yields nothing`() {
        assertNull(parseSsdpLocation("HTTP/1.1 200 OK\r\nST: upnp:rootdevice\r\n"))
    }

    /** Only media renderers can play video — printers and routers answer SSDP too. */
    @Test
    fun `only MediaRenderer responses are accepted`() {
        assertTrue(isMediaRendererResponse(ssdpResponse))
        assertFalse(isMediaRendererResponse("HTTP/1.1 200 OK\r\nST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n"))
        assertFalse(isMediaRendererResponse("HTTP/1.1 200 OK\r\nST: upnp:rootdevice\r\n"))
    }

    // --- device description ----------------------------------------------------------------------

    private val deviceXml = """
        <?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <device>
            <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
            <friendlyName>Living Room TV</friendlyName>
            <serviceList>
              <service>
                <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                <controlURL>/upnp/control/RenderingControl1</controlURL>
              </service>
              <service>
                <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                <controlURL>/upnp/control/AVTransport1</controlURL>
              </service>
            </serviceList>
          </device>
        </root>
    """.trimIndent()

    @Test
    fun `the device name and AVTransport control url are read`() {
        val device = parseDeviceDescription(deviceXml, "http://192.168.1.42:9197/dmr/desc.xml")
        assertEquals("Living Room TV", device?.friendlyName)
        // Relative controlURL resolved against the description URL -- the common vendor form.
        assertEquals("http://192.168.1.42:9197/upnp/control/AVTransport1", device?.controlUrl)
    }

    /** RenderingControl comes first in the list; picking it would make Play do nothing. */
    @Test
    fun `the AVTransport service is chosen, not merely the first service`() {
        val device = parseDeviceDescription(deviceXml, "http://192.168.1.42:9197/dmr/desc.xml")
        assertTrue(device?.controlUrl.orEmpty(), device!!.controlUrl.contains("AVTransport"))
    }

    @Test
    fun `an absolute control url is left alone`() {
        val xml = deviceXml.replace("/upnp/control/AVTransport1", "http://192.168.1.42:8080/AVTransport")
        val device = parseDeviceDescription(xml, "http://192.168.1.42:9197/dmr/desc.xml")
        assertEquals("http://192.168.1.42:8080/AVTransport", device?.controlUrl)
    }

    /** A renderer with no AVTransport cannot play anything, so it must not be offered. */
    @Test
    fun `a device without AVTransport is rejected`() {
        val xml = deviceXml.replace("urn:schemas-upnp-org:service:AVTransport:1", "urn:schemas-upnp-org:service:ConnectionManager:1")
        assertNull(parseDeviceDescription(xml, "http://192.168.1.42:9197/dmr/desc.xml"))
    }

    @Test
    fun `unparseable xml is rejected rather than throwing`() {
        assertNull(parseDeviceDescription("<not-xml", "http://x/desc.xml"))
    }

    // --- time formats -----------------------------------------------------------------------------

    @Test
    fun `upnp times parse to milliseconds`() {
        assertEquals(83_000L, parseUpnpTime("0:01:23"))
        assertEquals(83_000L, parseUpnpTime("0:01:23.000"))
        assertEquals(3_723_000L, parseUpnpTime("1:02:03"))
        assertEquals(0L, parseUpnpTime("0:00:00"))
    }

    /** Renderers report this for live streams; it must not become a bogus duration. */
    @Test
    fun `NOT_IMPLEMENTED and rubbish parse to null`() {
        assertNull(parseUpnpTime("NOT_IMPLEMENTED"))
        assertNull(parseUpnpTime(""))
        assertNull(parseUpnpTime("abc"))
    }

    @Test
    fun `milliseconds format back to the upnp clock format`() {
        assertEquals("0:01:23.000", formatUpnpTime(83_000L))
        assertEquals("1:02:03.000", formatUpnpTime(3_723_000L))
        assertEquals("0:00:00.000", formatUpnpTime(0L))
        // Never negative: a seek to before the start is a seek to the start.
        assertEquals("0:00:00.000", formatUpnpTime(-5_000L))
    }

    // --- SOAP ------------------------------------------------------------------------------------

    @Test
    fun `the soap action header names the AVTransport service`() {
        assertEquals("\"urn:schemas-upnp-org:service:AVTransport:1#Play\"", soapActionHeader("Play"))
    }

    @Test
    fun `a soap envelope carries the action and its arguments`() {
        val body = soapEnvelope("Seek", listOf("InstanceID" to "0", "Unit" to "REL_TIME", "Target" to "0:01:23.000"))
        assertTrue(body, body.contains("<u:Seek xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">"))
        assertTrue(body, body.contains("<InstanceID>0</InstanceID>"))
        assertTrue(body, body.contains("<Target>0:01:23.000</Target>"))
        assertTrue(body, body.contains("</s:Envelope>"))
    }

    /** A title with `&` or `<` must not break the envelope -- video titles routinely contain both. */
    @Test
    fun `arguments are xml-escaped`() {
        val body = soapEnvelope("SetAVTransportURI", listOf("CurrentURI" to "http://x/v.mp4?a=1&b=2"))
        assertTrue(body, body.contains("a=1&amp;b=2"))
        assertFalse(body, body.contains("a=1&b=2"))
    }

    // --- DIDL-Lite metadata ------------------------------------------------------------------------

    @Test
    fun `didl metadata carries the title and the resource url`() {
        val didl = didlLiteMetadata("My clip", "http://192.168.1.9:8080/media.mp4", "video/mp4", null)
        assertTrue(didl, didl.contains("<dc:title>My clip</dc:title>"))
        assertTrue(didl, didl.contains("http://192.168.1.9:8080/media.mp4"))
        assertTrue(didl, didl.contains("object.item.videoItem"))
    }

    @Test
    fun `didl metadata escapes a title containing markup characters`() {
        val didl = didlLiteMetadata("Tom & Jerry <1>", "http://x/v.mp4", "video/mp4", null)
        assertTrue(didl, didl.contains("Tom &amp; Jerry &lt;1&gt;"))
    }

    /**
     * Subtitles: the `res` entry plus Samsung/LG's `sec:CaptionInfoEx`, which is what those TVs
     * actually read. Support is patchy across vendors, so both forms are sent.
     */
    @Test
    fun `a subtitle url is advertised in both the standard and the samsung form`() {
        val didl = didlLiteMetadata("Clip", "http://x/v.mp4", "video/mp4", "http://x/subs.srt")
        assertTrue(didl, didl.contains("http://x/subs.srt"))
        assertTrue(didl, didl.contains("sec:CaptionInfoEx"))
    }

    @Test
    fun `no subtitle means no caption element at all`() {
        val didl = didlLiteMetadata("Clip", "http://x/v.mp4", "video/mp4", null)
        assertFalse(didl, didl.contains("CaptionInfo"))
    }

    // --- responses ---------------------------------------------------------------------------------

    @Test
    fun `position info yields elapsed and total`() {
        val xml = """
            <s:Envelope><s:Body><u:GetPositionInfoResponse>
              <TrackDuration>0:03:20</TrackDuration>
              <RelTime>0:01:23</RelTime>
            </u:GetPositionInfoResponse></s:Body></s:Envelope>
        """.trimIndent()
        val position = parsePositionInfo(xml)
        assertEquals(83_000L, position?.positionMs)
        assertEquals(200_000L, position?.durationMs)
    }

    /** A live stream reports no duration; that must read as "unknown", not as zero-length. */
    @Test
    fun `a live stream reports a null duration rather than zero`() {
        val xml = "<RelTime>0:00:05</RelTime><TrackDuration>NOT_IMPLEMENTED</TrackDuration>"
        val position = parsePositionInfo(xml)
        assertEquals(5_000L, position?.positionMs)
        assertNull(position?.durationMs)
    }

    @Test
    fun `the transport state is read`() {
        assertEquals("PLAYING", parseTransportState("<CurrentTransportState>PLAYING</CurrentTransportState>"))
        assertEquals("STOPPED", parseTransportState("<CurrentTransportState>STOPPED</CurrentTransportState>"))
        assertNull(parseTransportState("<something-else/>"))
    }

    // --- queue mirroring ----------------------------------------------------------------------------

    /**
     * The TV reaching the end of a track is what advances the queue. `STOPPED` alone is not enough:
     * it is also what a renderer reports before the first track starts and right after the user
     * presses stop, and advancing on either would skip a video the user never watched.
     */
    @Test
    fun `the queue advances when the tv stops at the end of a track`() {
        assertTrue(shouldAdvanceCastQueue("STOPPED", positionMs = 199_000L, durationMs = 200_000L, hasStarted = true))
    }

    @Test
    fun `the queue does not advance before playback has started`() {
        assertFalse(shouldAdvanceCastQueue("STOPPED", positionMs = 0L, durationMs = 200_000L, hasStarted = false))
    }

    @Test
    fun `the queue does not advance when the user stops mid-video`() {
        assertFalse(shouldAdvanceCastQueue("STOPPED", positionMs = 20_000L, durationMs = 200_000L, hasStarted = true))
    }

    @Test
    fun `the queue does not advance while still playing`() {
        assertFalse(shouldAdvanceCastQueue("PLAYING", positionMs = 199_000L, durationMs = 200_000L, hasStarted = true))
    }

    /** A live stream has no end, so it can never trigger an advance. */
    @Test
    fun `a live stream never advances the queue`() {
        assertFalse(shouldAdvanceCastQueue("STOPPED", positionMs = 60_000L, durationMs = null, hasStarted = true))
    }

    // --- the local media server (casting a DOWNLOADED file) -------------------------------------------

    /**
     * A TV fetches the file over HTTP and seeks with `Range`, so serving downloads means answering
     * byte ranges. Without this, seeking on the TV either fails or restarts the video.
     */
    @Test
    fun `a range header is parsed to a byte range`() {
        assertEquals(0L..99L, parseRangeHeader("bytes=0-99", 1_000L))
        assertEquals(500L..999L, parseRangeHeader("bytes=500-", 1_000L))
    }

    @Test
    fun `a range beyond the file is clamped to the file`() {
        assertEquals(900L..999L, parseRangeHeader("bytes=900-5000", 1_000L))
    }

    @Test
    fun `no range header means the whole file`() {
        assertNull(parseRangeHeader(null, 1_000L))
        assertNull(parseRangeHeader("", 1_000L))
    }

    @Test
    fun `a malformed range is ignored rather than throwing`() {
        assertNull(parseRangeHeader("bytes=abc-def", 1_000L))
        assertNull(parseRangeHeader("items=0-10", 1_000L))
    }

    // --- mime guessing --------------------------------------------------------------------------------

    /** Renderers are fussy: the wrong MIME type is a common cause of "unsupported format" on a TV. */
    @Test
    fun `mime types are guessed from the url path`() {
        assertEquals("video/mp4", castMimeTypeFor("https://cdn/x/clip.mp4?token=1"))
        assertEquals("video/mp4", castMimeTypeFor("https://cdn/x/clip.m4v"))
        assertEquals("video/x-matroska", castMimeTypeFor("https://cdn/x/clip.mkv"))
        assertEquals("video/mp2t", castMimeTypeFor("http://portal/live/1.ts"))
        assertEquals("application/vnd.apple.mpegurl", castMimeTypeFor("http://portal/live/1.m3u8"))
    }

    /** An extensionless CDN URL is the common case for resolved links; mp4 is the safe default. */
    @Test
    fun `an unknown extension defaults to mp4`() {
        assertEquals("video/mp4", castMimeTypeFor("https://v19.tiktokcdn.com/abc123?a=1"))
    }
}
