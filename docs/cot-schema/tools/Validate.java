/*
 * Validates CasualtyKit files against the schemas in ../xsd, then checks the rules XSD 1.0
 * cannot express. Needs only a JDK 11 or later:
 *
 *   java tools/Validate.java examples/*.cot examples/*.pref examples/*.xml
 *
 * The schema is chosen by the root element and the event type. Exit code 0 when every file
 * passes, 1 otherwise.
 */
import java.io.File;
import java.util.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.validation.*;
import org.w3c.dom.*;

public class Validate {
    static final String[] PREF_KEYS = { "casualtykit.incident", "casualtykit.handover_teams", "casualtykit.handover_places",
            "casualtykit.nationality", "casualtykit.time", "casualtykit.language" };

    public static void main(String[] args) throws Exception {
        // The xsd folder next to tools/, found from the working directory.
        File xsd = new File("xsd");
        if (!xsd.isDirectory()) xsd = new File("../xsd");
        if (!xsd.isDirectory()) { System.err.println("run from the folder that holds xsd/"); System.exit(2); }
        SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
        sf.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        sf.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "file");
        Map<String, Schema> schemas = new HashMap<>();
        for (String n : new String[] { "Casualty Card", "9-Line Request", "Card Digest", "Photo Receipt", "Settings Preferences", "Settings Data Package Manifest" })
            schemas.put(n, sf.newSchema(new File(xsd, "CasualtyKit - " + n + ".xsd")));
        int failed = 0;
        for (String a : args) {
            List<String> errors = new ArrayList<>();
            try {
                Document d = parse(new File(a));
                Element root = d.getDocumentElement();
                String kind = kind(root);
                if (kind == null) errors.add("not a CasualtyKit file: root " + root.getTagName() + " type " + root.getAttribute("type"));
                else {
                    Validator v = schemas.get(kind).newValidator();
                    try { v.validate(new DOMSource(d)); } catch (org.xml.sax.SAXException e) { errors.add("xsd: " + e.getMessage()); }
                    rules(kind, root, errors);
                }
                System.out.println((errors.isEmpty() ? "PASS " : "FAIL ") + a + (kind == null ? "" : "  [" + kind + "]"));
            } catch (Exception e) {
                errors.add("cannot read: " + e.getMessage());
                System.out.println("FAIL " + a);
            }
            for (String e : errors) System.out.println("     " + e);
            if (!errors.isEmpty()) failed++;
        }
        System.out.println(args.length - failed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }

    static String kind(Element root) {
        switch (root.getTagName()) {
            case "preferences": return "Settings Preferences";
            case "MissionPackageManifest": return "Settings Data Package Manifest";
            case "event":
                if ("b-m-p-s-m".equals(root.getAttribute("type"))) return "Casualty Card";
                if ("b-r-f-h-c".equals(root.getAttribute("type"))) return "9-Line Request";
                if ("t-x-caskit-digest".equals(root.getAttribute("type"))) return "Card Digest";
                if ("t-x-caskit-photos".equals(root.getAttribute("type"))) return "Photo Receipt";
            default: return null;
        }
    }

    /** The rules the schemas state in their annotations but XSD 1.0 cannot check. */
    static void rules(String kind, Element root, List<String> errors) {
        if (kind.equals("Casualty Card")) {
            Element detail = child(root, "detail");
            Element v1 = child(detail, "__casualtykit"), v2 = child(detail, "__casualtykit_crdt");
            if (v1 == null && v2 == null) errors.add("detail has neither __casualtykit nor __casualtykit_crdt");
            if (v1 != null) {
                if (children(v1, "patient").size() != 1) errors.add("__casualtykit needs exactly one patient");
                if (children(v1, "injury").size() != 1) errors.add("__casualtykit needs exactly one injury");
            }
            if (children(detail, "__casualtykit_crdt").size() > 1) errors.add("more than one __casualtykit_crdt");
            if (v2 != null) {
                if (!v2.getAttribute("uid").equals(root.getAttribute("uid"))) errors.add("__casualtykit_crdt uid differs from the event uid");
                List<Element> vv = children(v2, "vv");
                if (vv.size() != 1) errors.add("__casualtykit_crdt needs exactly one vv");
                else if (v1 != null) {
                    long rev = v2.hasAttribute("rev0") ? Long.parseLong(v2.getAttribute("rev0")) : 0;
                    for (Element d : children(vv.get(0), "d")) rev += Long.parseLong(d.getAttribute("n"));
                    if (!String.valueOf(rev).equals(v1.getAttribute("rev")))
                        errors.add("__casualtykit rev " + v1.getAttribute("rev") + " is not rev0 + sum of vv n = " + rev);
                }
                for (Element f : children(v2, "f")) fieldValue(f.getAttribute("n"), f.getAttribute("v"), errors);
            }
        } else if (kind.equals("9-Line Request")) {
            if (child(child(root, "detail"), "_medevac_") == null) errors.add("detail has no _medevac_");
        } else if (kind.equals("Card Digest")) {
            Element g = child(child(root, "detail"), "__casualtykit_digest");
            if (g == null) errors.add("detail has no __casualtykit_digest");
            else if (g.getAttribute("h").length() != 4 * Integer.parseInt(g.getAttribute("n"))) errors.add("h does not hold 4 hex digits for each of the n buckets");
        } else if (kind.equals("Photo Receipt")) {
            Element r = child(child(root, "detail"), "__casualtykit_photos");
            if (r == null) errors.add("detail has no __casualtykit_photos");
            else {
                int all = 0;
                for (String n : new String[] { "kept", "waiting", "full", "nospace", "toomany", "unusable" }) all += Integer.parseInt(r.getAttribute(n));
                if (all > 50) errors.add("speaks of more than 50 photos");
                if (!root.getAttribute("uid").equals("CASKIT-PHOTOS-" + r.getAttribute("package") + "-" + r.getAttribute("from").replaceAll("[^A-Za-z0-9._-]", "_")))
                    errors.add("the event uid is not made from package and from");
            }
        } else if (kind.equals("Settings Preferences")) {
            Set<String> seen = new HashSet<>();
            for (Element p : children(root, "preference")) for (Element e : children(p, "entry")) {
                String k = e.getAttribute("key"), v = e.getTextContent();
                if (!seen.add(k)) errors.add("key " + k + " appears twice");
                if (k.equals("casualtykit.time") && !v.matches("local|zulu")) errors.add(k + " must be local or zulu: " + v);
                if (k.equals("casualtykit.language") && !v.matches("|en|zh-TW")) errors.add(k + " must be empty, en or zh-TW: " + v);
                if (k.equals("casualtykit.nationality") && !v.matches("(US_MILITARY|US_CIVILIAN|NONUS_MILITARY|NONUS_CIVILIAN|EPW|CHILD)(:[A-Z]{2})?"))
                    errors.add(k + " is not NATIONALITY[:CC]: " + v);
            }
        } else {
            Map<String, String> conf = new HashMap<>();
            for (Element p : children(child(root, "Configuration"), "Parameter")) conf.put(p.getAttribute("name"), p.getAttribute("value"));
            for (String n : new String[] { "uid", "name" }) if (conf.getOrDefault(n, "").isEmpty()) errors.add("Configuration has no " + n);
            boolean prefs = false;
            for (Element c : children(child(root, "Contents"), "Content")) {
                for (Element p : children(c, "Parameter"))
                    if (p.getAttribute("name").equals("contentType") && p.getAttribute("value").equals("ATAK Preferences")
                            && c.getAttribute("zipEntry").endsWith(".pref")) prefs = true;
            }
            if (!prefs) errors.add("no Content with a .pref zipEntry and contentType ATAK Preferences");
        }
    }

    static void fieldValue(String n, String v, List<String> errors) {
        String re;
        switch (n) {
            case "pos": re = "-?[0-9]+(\\.[0-9]+)?,-?[0-9]+(\\.[0-9]+)?(,-?[0-9]+(\\.[0-9]+)?)?"; break;
            case "nat": re = "(US_MILITARY|US_CIVILIAN|NONUS_MILITARY|NONUS_CIVILIAN|EPW|CHILD)\\|([A-Z]{2})?"; break;
            case "ptype": re = "LITTER|AMBULATORY"; break;
            case "toi": re = "[0-9]+"; break;
            case "moi": re = "((ARTILLERY|BLUNT|BURN|FALL|GRENADE|GSW|IED|LANDMINE|MVC|RPG|OTHER)(,(ARTILLERY|BLUNT|BURN|FALL|GRENADE|GSW|IED|LANDMINE|MVC|RPG|OTHER))*)?\\|.*"; break;
            default: return;
        }
        if (!v.matches("(?s)" + re)) errors.add("f n=" + n + " has a bad value: " + v);
    }

    static Document parse(File f) throws Exception {
        DocumentBuilderFactory b = DocumentBuilderFactory.newInstance();
        b.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        b.setFeature("http://xml.org/sax/features/external-general-entities", false);
        b.setExpandEntityReferences(false);
        return b.newDocumentBuilder().parse(f);
    }

    static Element child(Element parent, String name) { List<Element> l = children(parent, name); return l.isEmpty() ? null : l.get(0); }

    static List<Element> children(Element parent, String name) {
        List<Element> out = new ArrayList<>();
        if (parent == null) return out;
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element && ((Element) n).getTagName().equals(name)) out.add((Element) n);
        return out;
    }
}
