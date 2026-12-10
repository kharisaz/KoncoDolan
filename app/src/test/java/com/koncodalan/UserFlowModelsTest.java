package com.koncodalan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.koncodalan.model.AiResponse;
import com.koncodalan.model.Hazard;
import com.koncodalan.model.PlaceResult;
import com.koncodalan.model.RoomMeta;
import com.koncodalan.model.TransitPoint;
import com.koncodalan.sensor.ConvoyServiceBus;
import com.koncodalan.util.Constants;
import org.junit.Test;

/**
 * Pengujian kontrak model & state alur pengguna lintas fitur:
 * Favorit/Riwayat pencarian (PlaceResult), Konvoi (RoomMeta/Transit/Hazard),
 * AI Co-Pilot (AiResponse), dan sesi background (ConvoyServiceBus).
 */
public class UserFlowModelsTest {

    @Test
    public void placeResult_nullDefaultsAndStableKeyDedup() {
        PlaceResult p1 = new PlaceResult(null, null, null, -7.28231, 112.79491, 120f);
        assertEquals("Lokasi", p1.getName());
        assertEquals("", p1.getAddress());
        assertEquals("PLACE", p1.getCategory());
        assertEquals("", p1.getDescription());
        assertTrue(p1.getFacilities().isEmpty());

        // Dua hasil tempat sama dengan casing berbeda & jitter 1 meter -> stableKey harus identik (favorit/recent tidak dobel)
        PlaceResult spbuA = new PlaceResult("SPBU Pertamina Darmo", "Jl. Darmo", "SPBU", -7.28231, 112.79491, 100f);
        PlaceResult spbuB = new PlaceResult("  spbu pertamina darmo ", "Jl. Raya Darmo", "SPBU", -7.28232, 112.79492, 105f);
        PlaceResult spbuOther = new PlaceResult("SPBU Shell", "Jl. Ahmad Yani", "SPBU", -7.31000, 112.73000, 3000f);

        assertEquals(spbuA.getStableKey(), spbuB.getStableKey());
        assertNotEquals(spbuA.getStableKey(), spbuOther.getStableKey());
    }

    @Test
    public void convoyModels_preserveFieldsForLobbyTransitAndHazardFlows() {
        RoomMeta meta = new RoomMeta("KNC482", "host-uid", "Gunung Bromo", -7.9425, 112.9530,
                Constants.ROOM_WAITING, 1_750_000_000_000L);
        meta.setSeparationThresholdMeters(500f);
        assertEquals("KNC482", meta.getRoomCode());
        assertEquals("WAITING", meta.getStatus());
        assertEquals(500f, meta.getSeparationThresholdMeters(), 0.01f);

        TransitPoint tp = new TransitPoint("tr-1", "Masjid Al-Akbar", "MASJID",
                -7.3364, 112.7151, "u-2", "Budi", "PENDING", 123456L);
        assertEquals("PENDING", tp.getStatus());
        tp.setStatus("APPROVED");
        assertEquals("APPROVED", tp.getStatus());

        Hazard hz = new Hazard("hz-1", "LUBANG", -7.2900, 112.7400, "Raka", "u-3", 123456L);
        assertEquals("LUBANG", hz.getType());
        assertEquals("u-3", hz.getReportedByUid());
    }

    @Test
    public void aiResponse_andServiceBusActiveSession_handleStateCleanly() {
        AiResponse ai = new AiResponse();
        ai.setReplyText("SPBU terdekat 400 meter.");
        ai.setActionType("SUGGEST_TRANSIT");
        ai.setCategory("SPBU");
        ai.setSuggestedName("SPBU Pertamina");
        ai.setSuggestedLat(-7.2850);
        ai.setSuggestedLng(112.7900);
        assertEquals("SUGGEST_TRANSIT", ai.getActionType());
        assertEquals("SPBU Pertamina", ai.getSuggestedName());

        ConvoyServiceBus.ActiveSession session = new ConvoyServiceBus.ActiveSession("KNC482", true, false);
        ConvoyServiceBus.setActiveSession(session);
        assertEquals("KNC482", ConvoyServiceBus.getActiveSession().roomCode);
        assertTrue(ConvoyServiceBus.getActiveSession().isHost);
        assertFalse(ConvoyServiceBus.getActiveSession().isSimulation);

        ConvoyServiceBus.setActiveSession(null);
        assertNull(ConvoyServiceBus.getActiveSession());
    }
}
