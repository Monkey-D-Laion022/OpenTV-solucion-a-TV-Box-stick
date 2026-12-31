package com.opentv.homenova.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class M3uParserTest {
    @Test
    fun leeNombresGruposYSoloHttp() {
        val t = "#EXTM3U\n#EXTINF:-1 group-title=\"Noticias\",Canal Uno\nhttp://x/1.m3u8\n#EXTINF:-1,Dos\nhttps://x/2.ts\n" +
            "#EXTINF:-1,Rtmp\nrtmp://x/3\nhttp://x/sin-nombre.m3u8\n"
        val r = M3uParser.parse(t)
        assertEquals(3, r.size)
        assertEquals("Canal Uno", r[0].name)
        assertEquals("Noticias", r[0].group)
        assertNull(r[1].group)
        assertEquals("http://x/sin-nombre.m3u8", r[2].name)
    }
}
