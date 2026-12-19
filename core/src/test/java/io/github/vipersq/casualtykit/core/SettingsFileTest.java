package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class SettingsFileTest {
    static Map<String, String> read(String xml) throws Exception {
        return SettingsFile.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void writtenSettingsReadBackTheSame() throws Exception {
        Map<String, String> v = new LinkedHashMap<>();
        v.put(SettingsFile.TEAMS, "MEDEVAC-1\nAID <North> & \"South\"\n救護站");
        v.put(SettingsFile.INCIDENT, "演習 2026");
        v.put(SettingsFile.PLACES, "");
        Map<String, String> back = read(SettingsFile.write(v));
        assertEquals(3, back.size());
        assertEquals(v.get(SettingsFile.TEAMS), back.get(SettingsFile.TEAMS));
        assertEquals("演習 2026", back.get(SettingsFile.INCIDENT));
        assertEquals("", back.get(SettingsFile.PLACES), "an empty list is carried, so it empties the list on import");
        assertEquals(SettingsFile.INCIDENT, back.keySet().iterator().next(), "shown in the fixed order");
    }

    @Test
    void otherKeysAreNeitherWrittenNorRead() throws Exception {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("locationCallsign", "X");
        assertFalse(SettingsFile.write(v).contains("locationCallsign"));
        String atak = "<?xml version=\"1.0\"?><preferences>"
                + "<preference version=\"1\" name=\"cot_streams\"><entry key=\"connectString0\" class=\"class java.lang.String\">evil:8089:ssl</entry></preference>"
                + "<preference version=\"1\" name=\"com.atakmap.app.civ_preferences\">"
                + "<entry key=\"locationCallsign\" class=\"class java.lang.String\">X</entry>"
                + "<entry key=\"casualtykit.handover_places\" class=\"class java.lang.String\">LZ BLUE</entry>"
                + "</preference></preferences>";
        Map<String, String> back = read(atak);
        assertEquals(1, back.size());
        assertEquals("LZ BLUE", back.get(SettingsFile.PLACES));
    }

    @Test
    void notAPreferenceFileIsRefused() {
        assertThrows(Exception.class, () -> read("<kml></kml>"));
        assertThrows(Exception.class, () -> read("not xml"));
    }

    @Test
    void entitiesFromOutsideAreRefused() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE p [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
                + "<preferences><preference name=\"com.atakmap.app_preferences\">"
                + "<entry key=\"casualtykit.incident\" class=\"class java.lang.String\">&x;</entry></preference></preferences>";
        assertThrows(Exception.class, () -> read(xxe));
    }

    @Test
    void theDd1380PageSizeAndLanguageAreSharedButMyLast4IsNot() {
        assertTrue(SettingsFile.KEYS.contains(SettingsFile.DD1380_PAGE));
        assertTrue(SettingsFile.KEYS.contains(SettingsFile.DD1380_LANG));
        assertTrue(SettingsFile.KEYS.contains(SettingsFile.CATCH_UP));
        assertFalse(SettingsFile.KEYS.contains("casualtykit.my_last4"), "personal, never in a settings file");
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        m.put(SettingsFile.DD1380_PAGE, "a4");
        m.put(SettingsFile.DD1380_LANG, "zh-TW");
        m.put("casualtykit.my_last4", "1234");
        String file = SettingsFile.write(m);
        assertTrue(file.contains("casualtykit.dd1380_page"));
        assertTrue(file.contains("casualtykit.dd1380_lang"));
        assertFalse(file.contains("my_last4"));
        assertFalse(file.contains("1234"));
    }
}
