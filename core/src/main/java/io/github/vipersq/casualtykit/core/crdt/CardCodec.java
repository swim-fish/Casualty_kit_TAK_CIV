package io.github.vipersq.casualtykit.core.crdt;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import io.github.vipersq.casualtykit.core.CotCodec;

/**
 * XML form of a {@link Card}: one detail element holding the whole card.
 *
 * <pre>
 * &lt;__tw_ems v='2' uid='...'&gt;
 *   &lt;vv&gt;&lt;d id='a1b2' n='14'/&gt;...&lt;/vv&gt;
 *   &lt;f n='blood' d='a1b2:4' t='1765332960000' v='O+'/&gt;      a field value; the same n twice is a conflict
 *   &lt;vitals d='a1b2:5' t='...' hr='118' .../&gt;                a record; the element name is its kind
 *   &lt;ext id='x9c41...' kind='pos' t='...' lat='..' lon='..'/&gt; a change seen from a device without the plugin
 * &lt;/__tw_ems&gt;
 * </pre>
 *
 * Decoding does not depend on the order of elements or attributes: stock ATAK reorders attributes
 * when it sends an event on. Encoding writes everything sorted, so equal cards give equal text.
 */
public final class CardCodec {
    private CardCodec() {}

    /** Name of the detail element. Kept in one place: it changes if the format moves to another plugin. */
    public static final String DETAIL = "__tw_ems";
    public static final int SCHEMA = 2;

    public static String encode(Card c) {
        try {
            Document d = CotCodec.newDocument();
            Element root = d.createElement(DETAIL);
            d.appendChild(root);
            root.setAttribute("v", String.valueOf(SCHEMA));
            root.setAttribute("uid", c.uid);
            Element vv = d.createElement("vv");
            root.appendChild(vv);
            for (Map.Entry<String, Long> e : c.vv.entrySet()) {
                Element x = d.createElement("d");
                x.setAttribute("id", e.getKey()); x.setAttribute("n", String.valueOf(e.getValue()));
                vv.appendChild(x);
            }
            for (Map.Entry<String, TreeMap<Dot, FieldValue>> f : c.fields.entrySet()) for (FieldValue v : f.getValue().values()) {
                Element x = d.createElement("f");
                x.setAttribute("n", f.getKey()); x.setAttribute("d", v.dot.toString());
                x.setAttribute("t", String.valueOf(v.time)); x.setAttribute("v", v.value);
                if (!v.over.isEmpty()) x.setAttribute("over", v.over);
                root.appendChild(x);
            }
            for (Entry e : c.entries.values()) {
                Element x = d.createElement(e.kind);
                x.setAttribute("d", e.dot.toString()); x.setAttribute("t", String.valueOf(e.time));
                for (Map.Entry<String, String> a : e.attrs.entrySet()) x.setAttribute(a.getKey(), a.getValue());
                root.appendChild(x);
            }
            for (Map.Entry<String, Entry> o : c.ext.entrySet()) {
                Element x = d.createElement("ext");
                x.setAttribute("id", o.getKey()); x.setAttribute("kind", o.getValue().kind);
                x.setAttribute("t", String.valueOf(o.getValue().time));
                for (Map.Entry<String, String> a : o.getValue().attrs.entrySet()) x.setAttribute(a.getKey(), a.getValue());
                root.appendChild(x);
            }
            return CotCodec.writeXml(d);
        } catch (Exception e) {
            throw new IllegalStateException("card encode failed", e);
        }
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
            if (version(root) > SCHEMA || root.getAttribute("uid").isEmpty()) return null;
            Card c = new Card(root.getAttribute("uid"));
            for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (!(n instanceof Element)) continue;
                Element x = (Element) n;
                String name = x.getNodeName();
                if (name.equals("vv")) {
                    for (Node m = x.getFirstChild(); m != null; m = m.getNextSibling()) {
                        if (!(m instanceof Element)) continue;
                        Element v = (Element) m;
                        long count = lng(v, "n");
                        if (!v.getAttribute("id").isEmpty() && count > 0) c.vv.merge(v.getAttribute("id"), count, Math::max);
                    }
                } else if (name.equals("f")) {
                    Dot dot = Dot.parse(x.getAttribute("d"));
                    if (dot == null || x.getAttribute("n").isEmpty()) continue;
                    FieldValue v = new FieldValue(dot, lng(x, "t"), x.getAttribute("v"), x.getAttribute("over"));
                    TreeMap<Dot, FieldValue> m = c.fields.get(x.getAttribute("n"));
                    if (m == null) c.fields.put(x.getAttribute("n"), m = new TreeMap<>());
                    m.merge(dot, v, FieldValue::pick);
                } else if (name.equals("ext")) {
                    Entry e = new Entry(null, x.getAttribute("kind"), lng(x, "t"), attrs(x, "id", "kind", "t"));
                    // The id is recomputed, so an observation cannot be planted under another one's id.
                    c.ext.merge(e.contentId(), e, Entry::pick);
                } else {
                    Dot dot = Dot.parse(x.getAttribute("d"));
                    if (dot == null) continue;
                    c.entries.merge(dot, new Entry(dot, name, lng(x, "t"), attrs(x, "d", "t")), Entry::pick);
                }
            }
            // A card always has seen its own content, whatever the vector it arrived with says.
            for (Dot d : c.entries.keySet()) c.vv.merge(d.device, d.n, Math::max);
            for (TreeMap<Dot, FieldValue> m : c.fields.values()) for (Dot d : m.keySet()) c.vv.merge(d.device, d.n, Math::max);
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
