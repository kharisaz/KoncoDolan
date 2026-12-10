package com.koncodalan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.koncodalan.util.RoomCodeUtil;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class RoomCodeUtilTest {

    @Test
    public void generateCode_returnsValidUnique6CharCodes() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String code = RoomCodeUtil.generateCode();
            assertTrue("Invalid code: " + code, RoomCodeUtil.isValid(code));
            assertEquals(6, code.length());
            codes.add(code);
        }
        assertEquals("Expected all 200 generated codes to be unique", 200, codes.size());
    }

    @Test
    public void normalizeAndValidate_handlesLowercaseSpacesAndInvalid() {
        assertEquals("KNC482", RoomCodeUtil.normalize("  knc-482 "));
        assertTrue(RoomCodeUtil.isValid("ab12cd"));
        assertFalse(RoomCodeUtil.isValid("ABC"));
        assertFalse(RoomCodeUtil.isValid("TOOLONG123"));
        assertFalse(RoomCodeUtil.isValid(null));
    }

    @Test
    public void validGpsHopMeters_filtersBadAccuracyAndTeleports() {
        // Akurasi jelek (> 50m) ditolak
        assertEquals(0f, RoomCodeUtil.validGpsHopMeters(-7.2823, 112.7949, -7.2828, 112.7949, 80f), 0.01f);
        // Hop normal ~55m diterima
        float hop = RoomCodeUtil.validGpsHopMeters(-7.2823, 112.7949, -7.2828, 112.7949, 10f);
        assertTrue("Expected ~55m hop, got " + hop, hop > 45f && hop < 65f);
        // Teleport > 250m ditolak
        assertEquals(0f, RoomCodeUtil.validGpsHopMeters(-7.2823, 112.7949, -7.2950, 112.7949, 10f), 0.01f);
        // Noise diam < 3m ditolak
        assertEquals(0f, RoomCodeUtil.validGpsHopMeters(-7.2823, 112.7949, -7.28231, 112.7949, 10f), 0.01f);
    }

    @Test
    public void extractInviteCode_parsesRawCodeUrlAndFullInviteMessage() {
        assertEquals("KNC482", RoomCodeUtil.extractInviteCode("knc-482"));
        assertEquals("KNC482", RoomCodeUtil.extractInviteCode("https://koncodalan.app/join?code=KNC482"));
        String fullInvite = "Gabung konvoi KoncoDalan ke Gunung Bromo!\nKode Room: KNC482\nKlik tautan: https://koncodalan.app/join?code=KNC482";
        assertEquals("KNC482", RoomCodeUtil.extractInviteCode(fullInvite));
        String labelOnly = "Yuk gabung konvoi, Kode Room: AB92XZ sekarang!";
        assertEquals("AB92XZ", RoomCodeUtil.extractInviteCode(labelOnly));
        assertEquals("KNC482", RoomCodeUtil.extractInviteCode("https://koncodalan.app/join/KNC482"));
        assertEquals("KNC482", RoomCodeUtil.extractInviteCode("koncodalan://join?code=KNC482"));
        assertEquals("", RoomCodeUtil.extractInviteCode("   "));
    }

    @Test
    public void formatDistance_switchesCleanlyBetweenMetersAndKilometers() {
        assertEquals("0 m", RoomCodeUtil.formatDistance(0f));
        assertEquals("450 m", RoomCodeUtil.formatDistance(450.2f));
        assertTrue(RoomCodeUtil.formatDistance(1500f).contains("1") && RoomCodeUtil.formatDistance(1500f).contains("km"));
    }
}
