package com.koncodalan.voice;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LocalVoiceRouterTest {

    @Test
    public void clearShortCommands_routeLocally() {
        LocalVoiceRouter.Decision d1 = LocalVoiceRouter.route("Cari SPBU terdekat");
        assertEquals(LocalVoiceRouter.Action.FIND_POI, d1.action);
        assertEquals("SPBU", d1.category);

        LocalVoiceRouter.Decision d2 = LocalVoiceRouter.route("Bensin mepet nih");
        assertEquals(LocalVoiceRouter.Action.FIND_POI, d2.action);
        assertEquals("SPBU", d2.category);

        LocalVoiceRouter.Decision d3 = LocalVoiceRouter.route("Mau sholat dulu");
        assertEquals(LocalVoiceRouter.Action.FIND_POI, d3.action);
        assertEquals("MASJID", d3.category);

        LocalVoiceRouter.Decision d4 = LocalVoiceRouter.route("Lapar, cari makan");
        assertEquals(LocalVoiceRouter.Action.FIND_POI, d4.action);
        assertEquals("REST_AREA", d4.category);

        LocalVoiceRouter.Decision d5 = LocalVoiceRouter.route("Ban bocor butuh bengkel");
        assertEquals(LocalVoiceRouter.Action.FIND_POI, d5.action);
        assertEquals("BENGKEL", d5.category);

        LocalVoiceRouter.Decision d6 = LocalVoiceRouter.route("Di depan ada macet");
        assertEquals(LocalVoiceRouter.Action.REPORT_HAZARD, d6.action);
        assertEquals("MACET", d6.category);

        LocalVoiceRouter.Decision d7 = LocalVoiceRouter.route("Hati-hati jalan berlubang");
        assertEquals(LocalVoiceRouter.Action.REPORT_HAZARD, d7.action);
        assertEquals("LUBANG", d7.category);

        LocalVoiceRouter.Decision d8 = LocalVoiceRouter.route("Berapa menit lagi sampai?");
        assertEquals(LocalVoiceRouter.Action.STATUS_BRIEFING, d8.action);
    }

    @Test
    public void negationPastTenseAndLongQueries_routeToAi() {
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI,
                LocalVoiceRouter.route("Untung tadi udah isi bensin").action);
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI,
                LocalVoiceRouter.route("Jangan berhenti dulu ya").action);
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI,
                LocalVoiceRouter.route("Budi aman nggak dari tadi nggak kelihatan?").action);
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI,
                LocalVoiceRouter.route("Kalau kita mampir makan dulu kira-kira telat jauh nggak?").action);
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI,
                LocalVoiceRouter.route("Mesin motor agak panas di tanjakan baiknya gimana?").action);
        // Pertanyaan cuaca/hujan tidak boleh memicu laporan bahaya HUJAN palsu
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI,
                LocalVoiceRouter.route("Apakah di depan hujan?").action);
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI,
                LocalVoiceRouter.route("Cuaca tujuan hujan?").action);
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI,
                LocalVoiceRouter.route("Bagaimana cuaca di Bromo?").action);
    }

    @Test
    public void nullEmptyPunctuationAndRainHazard_handledSafely() {
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI, LocalVoiceRouter.route(null).action);
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI, LocalVoiceRouter.route("   ").action);
        assertEquals(LocalVoiceRouter.Action.ROUTE_TO_AI, LocalVoiceRouter.route("!!! ???").action);

        LocalVoiceRouter.Decision rain = LocalVoiceRouter.route("Awas depan hujan deras");
        assertEquals(LocalVoiceRouter.Action.REPORT_HAZARD, rain.action);
        assertEquals("HUJAN", rain.category);

        LocalVoiceRouter.Decision flood = LocalVoiceRouter.route("Jalan banjir");
        assertEquals(LocalVoiceRouter.Action.REPORT_HAZARD, flood.action);
        assertEquals("HUJAN", flood.category);
    }
}
