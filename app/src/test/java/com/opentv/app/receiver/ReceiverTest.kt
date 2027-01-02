package com.opentv.app.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiverTest {

    private class FakePlayback : ReceiverPlayback {
        val calls = mutableListOf<String>()
        override fun load(uri: String, metadata: String) { calls += "load:$uri" }
        override fun play() { calls += "play" }
        override fun pause() { calls += "pause" }
        override fun stop() { calls += "stop" }
        override fun seekMs(ms: Long) { calls += "seek:$ms" }
        override fun setVolume(percent: Int) { calls += "vol:$percent" }
        override fun setMute(mute: Boolean) { calls += "mute:$mute" }
        override fun positionMs() = 65_000L
        override fun durationMs() = 3_600_000L
    }

    private fun soap(action: String, svc: String, vararg args: Pair<String, String>): String =
        "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body><u:$action xmlns:u=\"$svc\">" +
            args.joinToString("") { "<${it.first}>${it.second}</${it.first}>" } + "</u:$action></s:Body></s:Envelope>"

    @Test fun parsesSetUriWithEscapedAndCdataMetadata() {
        val a = ReceiverXml.parseSoap(soap("SetAVTransportURI", ReceiverIds.AVT, "InstanceID" to "0", "CurrentURI" to "http://192.168.1.5:8080/a.mkv?x=1&amp;y=2", "CurrentURIMetaData" to "&lt;DIDL-Lite&gt;&lt;dc:title&gt;Peli&lt;/dc:title&gt;&lt;/DIDL-Lite&gt;"))!!
        assertEquals("SetAVTransportURI", a.action)
        assertEquals("http://192.168.1.5:8080/a.mkv?x=1&y=2", a.args["CurrentURI"])
        assertEquals("Peli", ReceiverXml.didlTitle(a.args["CurrentURIMetaData"]!!))
        val b = ReceiverXml.parseSoap(soap("SetAVTransportURI", ReceiverIds.AVT, "InstanceID" to "0", "CurrentURI" to "http://192.168.1.5/v.mp4", "CurrentURIMetaData" to "<![CDATA[<DIDL-Lite><dc:title>X</dc:title></DIDL-Lite>]]>"))!!
        assertEquals("X", ReceiverXml.didlTitle(b.args["CurrentURIMetaData"]!!))
    }

    @Test fun emptyArgsAndSelfClosing() {
        val a = ReceiverXml.parseSoap("<s:Envelope><s:Body><u:Play xmlns:u=\"x\"><InstanceID>0</InstanceID><Speed>1</Speed></u:Play></s:Body></s:Envelope>")!!
        assertEquals("1", a.args["Speed"])
        val b = ReceiverXml.parseSoap("<s:Envelope><s:Body><u:Stop xmlns:u=\"x\"/></s:Body></s:Envelope>")!!
        assertEquals("Stop", b.action)
        assertNull(ReceiverXml.parseSoap("basura"))
    }

    @Test fun transportFlow() {
        val p = FakePlayback()
        val changes = mutableListOf<String>()
        val core = ReceiverCore(p) { changes += it }
        assertEquals(TransportState.NO_MEDIA, core.state)
        assertTrue(core.handle("avt", "Play", emptyMap()) is ActionResult.Fault)
        assertTrue(core.handle("avt", "SetAVTransportURI", mapOf("CurrentURI" to "http://192.168.1.5/v.mp4", "CurrentURIMetaData" to "")) is ActionResult.Ok)
        assertEquals(TransportState.STOPPED, core.state)
        core.handle("avt", "Play", mapOf("Speed" to "1"))
        assertEquals(TransportState.PLAYING, core.state)
        core.handle("avt", "Seek", mapOf("Unit" to "REL_TIME", "Target" to "0:01:30"))
        core.handle("avt", "Pause", emptyMap())
        assertEquals(TransportState.PAUSED, core.state)
        core.handle("avt", "Stop", emptyMap())
        assertEquals(listOf("load:http://192.168.1.5/v.mp4", "play", "seek:90000", "pause", "stop"), p.calls)
        assertTrue(changes.contains("avt"))
    }

    @Test fun rejectsNonHttpUriAndBadSeek() {
        val core = ReceiverCore(FakePlayback())
        val r = core.handle("avt", "SetAVTransportURI", mapOf("CurrentURI" to "file:///sdcard/x.mp4"))
        assertEquals(714, (r as ActionResult.Fault).code)
        core.handle("avt", "SetAVTransportURI", mapOf("CurrentURI" to "https://192.168.1.5/x.mp4"))
        assertEquals(711, (core.handle("avt", "Seek", mapOf("Unit" to "REL_TIME", "Target" to "NOT_IMPLEMENTED")) as ActionResult.Fault).code)
        assertEquals(710, (core.handle("avt", "Seek", mapOf("Unit" to "FRAME", "Target" to "1")) as ActionResult.Fault).code)
    }

    @Test fun positionAndVolume() {
        val core = ReceiverCore(FakePlayback())
        core.handle("avt", "SetAVTransportURI", mapOf("CurrentURI" to "http://192.168.1.5/v.mp4"))
        val pos = core.handle("avt", "GetPositionInfo", mapOf("InstanceID" to "0")) as ActionResult.Ok
        assertEquals("0:01:05", pos.outs.first { it.first == "RelTime" }.second)
        assertEquals("1:00:00", pos.outs.first { it.first == "TrackDuration" }.second)
        core.handle("rc", "SetVolume", mapOf("DesiredVolume" to "140"))
        assertEquals(100, core.volume)
        core.handle("rc", "SetMute", mapOf("DesiredMute" to "1"))
        assertTrue(core.muted)
    }

    @Test fun timeConversion() {
        assertEquals("1:02:03", ReceiverXml.formatTime(3_723_000))
        assertEquals(3_723_500L, ReceiverXml.parseTime("01:02:03.5"))
        assertNull(ReceiverXml.parseTime("NOT_IMPLEMENTED"))
        assertNull(ReceiverXml.parseTime("0:75:00"))
    }

    @Test fun descriptionAndScpdListServices() {
        val d = ReceiverXml.deviceDescription("uuid:abc", "OpenTV <Test>", "M")
        assertTrue(d.contains(ReceiverIds.DEVICE_TYPE) && d.contains("/ctl/avt") && d.contains("OpenTV &lt;Test&gt;"))
        val s = ReceiverXml.scpd(ReceiverXml.avTransport)
        assertTrue(s.contains("<name>SetAVTransportURI</name>") && s.contains("<name>LastChange</name>"))
        assertNotNull(ReceiverXml.serviceByKey("rc"))
    }

    @Test fun ssdpSearchAndAnswers() {
        val req = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n").toByteArray()
        val s = SsdpMessages.parseSearch(req, req.size)!!
        assertEquals(2, s.mxSeconds)
        assertEquals(1, SsdpMessages.answers(s.st, "uuid:abc").size)
        assertEquals(6, SsdpMessages.answers("ssdp:all", "uuid:abc").size)
        assertNull(SsdpMessages.parseSearch("NOTIFY * HTTP/1.1\r\n\r\n".toByteArray(), 22))
    }

    @Test fun enginePolicy() {
        assertEquals(ReceiverEngine.DIRECT, EnginePolicy.decide(ReceiverEngine.AUTO, false, true, true))
        assertEquals(ReceiverEngine.REENCODE, EnginePolicy.decide(ReceiverEngine.REENCODE, false, false, true))
        assertEquals(ReceiverEngine.PHONE_SCREEN, EnginePolicy.decide(ReceiverEngine.AUTO, true, true, true))
        assertEquals(ReceiverEngine.EXTERNAL_DISPLAY, EnginePolicy.decide(ReceiverEngine.AUTO, false, true, false))
        assertEquals(ReceiverEngine.PHONE_SCREEN, EnginePolicy.decide(ReceiverEngine.REENCODE, false, false, false))
    }

    @Test fun fitSizeKeepsAspectAndEven() {
        assertEquals(1280 to 720, ReceiverSizing.fitSize(3840, 2160, 1280, 720))
        assertEquals(960 to 720, ReceiverSizing.fitSize(1440, 1080, 1280, 720))
        assertEquals(640 to 480, ReceiverSizing.fitSize(640, 480, 1280, 720))
        assertEquals(1280 to 544, ReceiverSizing.fitSize(1920, 817, 1280, 720))
    }
}
