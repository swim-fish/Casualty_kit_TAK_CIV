package io.github.vipersq.casualtykit.core.crdt;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import io.github.vipersq.casualtykit.core.CotCodec;

/**
 * XML form of a {@link Card}: one detail element holding the whole card.
 *
 * <pre>
 * &lt;__casualtykit_crdt v='2' uid='...'&gt;
 *   &lt;vv&gt;&lt;d id='a1b2' n='14'/&gt;...&lt;/vv&gt;
 *   &lt;f n='blood' d='a1b2:4' t='1765332960000' v='O+'/&gt;      a field value; the same n twice is a conflict
 *   &lt;vitals d='a1b2:5' t='...' hr='118' .../&gt;                a record; the element name is its kind
 *   &lt;fobs t='...' n='pos' v='25.03,121.56'/&gt;               a record without a dot, taken over from elsewhere
 * &lt;/__casualtykit_crdt&gt;
 * </pre>
 *
 * Decoding does not depend on the order of elements or attributes: stock ATAK reorders attributes
 * when it sends an event on. Encoding writes everything sorted, so equal cards give equal text.
 */
public final class CardCodec {
    private CardCodec() {}

    /** Name of the detail element. Kept in one place: it changes if the format moves to another plugin. */
    public static final String DETAIL = "__casualtykit_crdt";
    public static final int SCHEMA = 2;
    /**
     * Attributes of the detail element that name what another program may drop: WinTAK leaves out an
     * element with a character outside the BMP in an attribute when it sends an event on. {@code held}
     * lists such values as {@code field=dot}, {@code saw} such devices of the version vector as
     * {@code device:n}. Plain ASCII, only written when needed, and unknown to versions before 0.8.1,
     * which ignore them.
     */
    static final String HELD = "held", SAW = "saw";

    public static String encode(Card c) {
        try {
            Document d = CotCodec.newDocument();
            d.appendChild(element(d, c));
            return CotCodec.writeXml(d);
        } catch (Exception e) {
            throw new IllegalStateException("card encode failed", e);
        }
    }

    /** The detail element of {@code c}, created in {@code d} and not yet attached. */
    public static Element element(Document d, Card c) {
            Element root = d.createElement(DETAIL);
            root.setAttribute("v", String.valueOf(SCHEMA));
            root.setAttribute("uid", c.uid);
            if (c.revFloor > 0) root.setAttribute("rev0", String.valueOf(c.revFloor));
            Set<String> held = new TreeSet<>(), saw = new TreeSet<>();
            Element vv = d.createElement("vv");
            root.appendChild(vv);
            for (Map.Entry<String, Long> e : c.vv.entrySet()) {
                Element x = d.createElement("d");
                x.setAttribute("id", e.getKey()); x.setAttribute("n", String.valueOf(e.getValue()));
                if (c.names.containsKey(e.getKey())) x.setAttribute("cs", c.names.get(e.getKey()));
                if (mayGetLost(x)) saw.add(e.getKey() + ":" + e.getValue());
                vv.appendChild(x);
            }
            for (Map.Entry<String, TreeMap<Dot, FieldValue>> f : c.fields.entrySet()) for (FieldValue v : f.getValue().values()) {
                Element x = d.createElement("f");
                x.setAttribute("n", f.getKey()); x.setAttribute("d", v.dot.toString());
                x.setAttribute("t", String.valueOf(v.time)); x.setAttribute("v", v.value);
                if (!v.over.isEmpty()) x.setAttribute("over", v.over);
                if (mayGetLost(x)) held.add(f.getKey() + "=" + v.dot);
                root.appendChild(x);
            }
            for (Map.Entry<String, TreeSet<Dot>> f : c.lost.entrySet()) for (Dot l : f.getValue()) held.add(f.getKey() + "=" + l);
            if (!held.isEmpty()) root.setAttribute(HELD, Card.join(held));
            if (!saw.isEmpty()) root.setAttribute(SAW, Card.join(saw));
            for (Entry e : c.entries.values()) {
                Element x = d.createElement(e.kind);
                if (e.dot != null) x.setAttribute("d", e.dot.toString());
                x.setAttribute("t", String.valueOf(e.time));
                for (Map.Entry<String, String> a : e.attrs.entrySet()) x.setAttribute(a.getKey(), a.getValue());
                root.appendChild(x);
            }
            return root;
    }

    /** True when WinTAK drops {@code x} as it sends the event on: an attribute has a character outside the BMP. */
    private static boolean mayGetLost(Element x) {
        NamedNodeMap all = x.getAttributes();
        for (int i = 0; i < all.getLength(); i++) {
            String s = all.item(i).getNodeValue();
            for (int k = 0; k < s.length(); k++) if (Character.isSurrogate(s.charAt(k))) return true;
        }
        return false;
    }

    /**
     * Reads a card from its detail element, or from an event that contains one. Null when there is
     * none, when it cannot be read, or when it was written by a newer version: such a card must be
     * neither merged nor sent on, because this version would drop what it does not know.
     */
    public static Card decode(String xml) {
        try {
            Element root = CotCodec.parseXml(xml);
            if (!DETAIL.equals(root.getNodeName())) {
                Node n = root.getElementsByTagName(DETAIL).item(0);
                if (!(n instanceof Element)) return null;
                root = (Element) n;
            }
            return decode(root);
        } catch (Exception e) {
            return null;
        }
    }

    /** As {@link #decode(String)}, from the detail element itself. */
    public static Card decode(Element root) {
        try {
            if (version(root) > SCHEMA || root.getAttribute("uid").isEmpty()) return null;
            Card c = new Card(root.getAttribute("uid"));
            c.revFloor = Math.max(0, lng(root, "rev0"));
            for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (!(n instanceof Element)) continue;
                Element x = (Element) n;
                String name = x.getNodeName();
                if (name.equals("vv")) {
                    for (Node m = x.getFirstChild(); m != null; m = m.getNextSibling()) {
                        if (!(m instanceof Element)) continue;
                        Element v = (Element) m;
                        long count = lng(v, "n");
                        if (v.getAttribute("id").isEmpty() || count <= 0) continue;
                        c.sawUpTo(v.getAttribute("id"), count);
                        c.name(v.getAttribute("id"), v.getAttribute("cs"));
                    }
                } else if (name.equals("f")) {
                    Dot dot = Dot.parse(x.getAttribute("d"));
                    if (dot == null || x.getAttribute("n").isEmpty()) continue;
                    FieldValue v = new FieldValue(dot, lng(x, "t"), x.getAttribute("v"), x.getAttribute("over"));
                    c.put(x.getAttribute("n"), v);
                } else {
                    // A record without a dot is keyed by its content, which is recomputed here, so
                    // it cannot be planted under the id of another record.
                    Dot dot = x.hasAttribute("d") ? Dot.parse(x.getAttribute("d")) : null;
                    if (x.hasAttribute("d") && dot == null) continue;
                    c.put(new Entry(dot, name, lng(x, "t"), attrs(x, "d", "t")));
                }
            }
            for (String s : root.getAttribute(SAW).split(" ")) {
                Dot d = Dot.parse(s);
                if (d != null) c.sawUpTo(d.device, d.n);
            }
            for (String s : root.getAttribute(HELD).split(" ")) {
                int eq = s.indexOf('=');
                Dot d = eq < 1 ? null : Dot.parse(s.substring(eq + 1));
                if (d == null) continue;
                c.lose(s.substring(0, eq), d);
                c.sawUpTo(d.device, d.n);
            }
            // A card always has seen its own content, whatever the vector it arrived with says.
            for (Entry e : c.entries.values()) if (e.dot != null) c.sawUpTo(e.dot.device, e.dot.n);
            for (TreeMap<Dot, FieldValue> m : c.fields.values()) for (Dot d : m.keySet()) c.sawUpTo(d.device, d.n);
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    private static int version(Element root) {
        try { return Integer.parseInt(root.getAttribute("v").trim()); } catch (NumberFormatException e) { return Integer.MAX_VALUE; }
    }

    private static long lng(Element e, String a) {
        try { return Long.parseLong(e.getAttribute(a).trim()); } catch (NumberFormatException x) { return 0; }
    }

    private static Map<String, String> attrs(Element x, String... skip) {
        Map<String, String> out = new LinkedHashMap<>();
        NamedNodeMap all = x.getAttributes();
        outer:
        for (int i = 0; i < all.getLength(); i++) {
            String name = all.item(i).getNodeName();
            for (String s : skip) if (s.equals(name)) continue outer;
            out.put(name, all.item(i).getNodeValue());
        }
        return out;
    }
}
