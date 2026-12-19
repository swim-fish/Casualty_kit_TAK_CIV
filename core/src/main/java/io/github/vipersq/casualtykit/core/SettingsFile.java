package io.github.vipersq.casualtykit.core;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * CasualtyKit settings as an ATAK preference file (.pref), so a team can share one set of
 * handover lists and the current incident. Only the keys in {@link #KEYS} are written or read;
 * anything else in a file, such as server or ATAK settings, is ignored.
 */
public final class SettingsFile {
    private SettingsFile() {}

    public static final String LANGUAGE = "casualtykit.language", TIME = "casualtykit.time",
            NATIONALITY = "casualtykit.nationality", INCIDENT = "casualtykit.incident",
            TEAMS = "casualtykit.handover_teams", PLACES = "casualtykit.handover_places",
            /** DD1380 export page size, "letter" or "a4". "My last 4" is personal and never in a file. */
            DD1380_PAGE = "casualtykit.dd1380_page",
            /** DD1380 form language, "en" or "zh-TW". */
            DD1380_LANG = "casualtykit.dd1380_lang",
            /** How often to catch up on missed cards while a link is up: "5", "15", "60" (minutes) or "off" (ADR 0002). */
            CATCH_UP = "casualtykit.catch_up";

    /** The settings a file can carry, in the order they are shown. */
    public static final List<String> KEYS = Collections.unmodifiableList(Arrays.asList(
            INCIDENT, TEAMS, PLACES, NATIONALITY, TIME, DD1380_PAGE, DD1380_LANG, CATCH_UP, LANGUAGE));

    /** ATAK applies this block to its default preferences, whatever the app's package. */
    static final String DEFAULT_BLOCK = "com.atakmap.app_preferences";

    /** A .pref file holding {@code values}; keys not in {@link #KEYS} are left out. */
    public static String write(Map<String, String> values) {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<preferences>\n");
        sb.append("  <preference version=\"1\" name=\"").append(DEFAULT_BLOCK).append("\">\n");
        for (String k : KEYS) {
            if (!values.containsKey(k)) continue;
            String v = values.get(k);
            sb.append("    <entry key=\"").append(k).append("\" class=\"class java.lang.String\">")
                    .append(escape(v == null ? "" : v)).append("</entry>\n");
        }
        return sb.append("  </preference>\n</preferences>\n").toString();
    }

    /**
     * The CasualtyKit settings in a .pref file, in {@link #KEYS} order. A file without any of
     * them gives an empty map; one that is not a preference file throws.
     */
    public static Map<String, String> read(InputStream in) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        // The file may come from anyone: no DTDs, no external entities.
        trySet(f, "http://apache.org/xml/features/disallow-doctype-decl", true);
        trySet(f, "http://xml.org/sax/features/external-general-entities", false);
        trySet(f, "http://xml.org/sax/features/external-parameter-entities", false);
        f.setExpandEntityReferences(false);
        DocumentBuilder b = f.newDocumentBuilder();
        Document d = b.parse(in);
        Element root = d.getDocumentElement();
        if (root == null || !"preferences".equals(root.getNodeName())) throw new IllegalArgumentException("not a preference file");
        Map<String, String> found = new LinkedHashMap<>();
        NodeList entries = root.getElementsByTagName("entry");
        for (int i = 0; i < entries.getLength(); i++) {
            Element e = (Element) entries.item(i);
            String k = e.getAttribute("key");
            if (KEYS.contains(k)) found.put(k, e.getTextContent() == null ? "" : e.getTextContent());
        }
        Map<String, String> ordered = new LinkedHashMap<>();
        for (String k : KEYS) if (found.containsKey(k)) ordered.put(k, found.get(k));
        return ordered;
    }

    private static void trySet(DocumentBuilderFactory f, String feature, boolean on) {
        try { f.setFeature(feature, on); } catch (Exception ignored) { }
    }

    private static String escape(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }
}
