package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

/** The English and zh-TW texts hold the same keys, and take the same arguments. */
public class StringsResourceTest {
    /** A format specifier: %1$s, %2$d, %1$.1f, %s and %%. */
    private static final Pattern SPEC = Pattern.compile("%(?:(\\d+)\\$)?([-#+0,(]*\\d*(?:\\.\\d+)?)([sdfcxX%])");

    /** One resource file: "type/name" to its texts by item ("" for a string, the index or the quantity). */
    private static final class Texts {
        final Map<String, Map<String, String>> all = new TreeMap<>();
        final TreeSet<String> translatable = new TreeSet<>();
        final List<String> twice = new ArrayList<>();
    }

    private static Texts en, zh;

    @BeforeClass public static void read() throws Exception {
        en = read("src/main/res/values/strings.xml");
        zh = read("src/main/res/values-zh-rTW/strings.xml");
        assertTrue("strings.xml was not read", en.all.size() > 100);
    }

    private static Texts read(String path) throws Exception {
        File f = new File(path);
        if (!f.isFile()) f = new File("app", path);
        Texts out = new Texts();
        NodeList nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getDocumentElement().getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            if (nodes.item(i).getNodeType() != Node.ELEMENT_NODE) continue;
            Element e = (Element) nodes.item(i);
            Map<String, String> items = new TreeMap<>();
            if (e.getTagName().equals("string")) items.put("", e.getTextContent());
            else {
                NodeList li = e.getElementsByTagName("item");
                for (int k = 0; k < li.getLength(); k++) {
                    String q = ((Element) li.item(k)).getAttribute("quantity");
                    items.put(q.isEmpty() ? String.format(Locale.US, "%03d", k) : q, li.item(k).getTextContent());
                }
            }
            String key = e.getTagName() + "/" + e.getAttribute("name");
            if (out.all.put(key, items) != null) out.twice.add(key);
            if (!"false".equals(e.getAttribute("translatable"))) out.translatable.add(key);
        }
        return out;
    }

    /** Which argument is read as what: "1:s", "2:d". An unnumbered specifier takes the next argument. */
    private static TreeSet<String> args(String text) {
        TreeSet<String> out = new TreeSet<>();
        int next = 1;
        Matcher m = SPEC.matcher(text);
        while (m.find()) {
            if (m.group(3).equals("%")) continue;
            out.add((m.group(1) != null ? m.group(1) : String.valueOf(next++)) + ":" + m.group(3).toLowerCase(Locale.US));
        }
        return out;
    }

    @Test public void noKeyIsGivenTwice() {
        assertEquals(new ArrayList<String>(), en.twice);
        assertEquals(new ArrayList<String>(), zh.twice);
    }

    @Test public void everyTextToTranslateIsInBothLanguages() {
        TreeSet<String> missing = new TreeSet<>(en.translatable);
        missing.removeAll(zh.all.keySet());
        assertEquals("not translated", new TreeSet<String>(), missing);
        TreeSet<String> orphans = new TreeSet<>(zh.all.keySet());
        orphans.removeAll(en.translatable);
        assertEquals("in zh-TW, but not to be translated or not in English", new TreeSet<String>(), orphans);
    }

    @Test public void noTextIsEmptyInOneLanguageOnly() {
        List<String> bad = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> e : zh.all.entrySet()) {
            if (e.getKey().startsWith("plurals/") || !en.all.containsKey(e.getKey())) continue;
            for (Map.Entry<String, String> t : e.getValue().entrySet()) {
                String other = en.all.get(e.getKey()).get(t.getKey());
                if (other != null && other.trim().isEmpty() != t.getValue().trim().isEmpty()) bad.add(e.getKey() + " " + t.getKey());
            }
        }
        assertEquals(new ArrayList<String>(), bad);
    }

    @Test public void arraysHaveTheSameLength() {
        for (Map.Entry<String, Map<String, String>> e : zh.all.entrySet())
            if (e.getKey().startsWith("string-array/") && en.all.containsKey(e.getKey()))
                assertEquals(e.getKey(), en.all.get(e.getKey()).size(), e.getValue().size());
    }

    /** A list preference shows entry n for value n. */
    @Test public void everyEntriesArrayHasAsManyValues() {
        int pairs = 0;
        for (String key : en.all.keySet()) {
            if (!key.startsWith("string-array/") || !key.endsWith("_entries")) continue;
            Map<String, String> values = en.all.get(key.substring(0, key.length() - "entries".length()) + "values");
            assertTrue(key + " has no values", values != null);
            assertEquals(key, values.size(), en.all.get(key).size());
            pairs++;
        }
        assertTrue(pairs > 0);
    }

    @Test public void pluralsHaveTheOtherForm() {
        for (Texts t : new Texts[] { en, zh })
            for (Map.Entry<String, Map<String, String>> e : t.all.entrySet())
                if (e.getKey().startsWith("plurals/")) assertTrue(e.getKey(), e.getValue().containsKey("other"));
    }

    @Test public void bothLanguagesTakeTheSameArguments() {
        List<String> bad = new ArrayList<>();
        for (Map.Entry<String, Map<String, String>> e : zh.all.entrySet()) {
            Map<String, String> base = en.all.get(e.getKey());
            if (base == null) continue;
            for (Map.Entry<String, String> t : e.getValue().entrySet()) {
                String same = base.containsKey(t.getKey()) ? base.get(t.getKey()) : base.get("other");
                if (same != null && !args(same).equals(args(t.getValue()))) bad.add(e.getKey() + " " + args(same) + " / " + args(t.getValue()));
            }
        }
        assertEquals(new ArrayList<String>(), bad);
    }

    @Test public void everyTextWithArgumentsFormats() {
        int tried = 0;
        for (Texts t : new Texts[] { en, zh }) {
            for (Map.Entry<String, Map<String, String>> e : t.all.entrySet()) {
                for (String text : e.getValue().values()) {
                    TreeSet<String> args = args(text);
                    if (args.isEmpty()) continue;
                    int most = 0;
                    for (String a : args) most = Math.max(most, Integer.parseInt(a.substring(0, a.indexOf(':'))));
                    Object[] values = new Object[most];
                    java.util.Arrays.fill(values, "x");
                    for (String a : args) {
                        int at = Integer.parseInt(a.substring(0, a.indexOf(':'))) - 1;
                        char type = a.charAt(a.length() - 1);
                        values[at] = type == 's' ? "text" : type == 'f' ? (Object) 1.5 : type == 'c' ? (Object) 'c' : (Object) 7;
                    }
                    String made;
                    try { made = String.format(Locale.US, text, values); }
                    catch (RuntimeException x) { throw new AssertionError(e.getKey() + " does not format: " + text, x); }
                    assertFalse(e.getKey() + " still holds a placeholder: " + made, made.matches("(?s).*%\\d+\\$.*"));
                    // An argument no text shows would be one the code passes for nothing.
                    for (int n = 1; n <= most; n++) {
                        boolean used = false;
                        for (String a : args) used |= a.startsWith(n + ":");
                        assertTrue(e.getKey() + " skips argument " + n, used);
                    }
                    tried++;
                }
            }
        }
        assertTrue(tried > 100);
    }
}
