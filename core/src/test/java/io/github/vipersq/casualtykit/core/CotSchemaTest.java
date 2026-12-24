package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.xml.XMLConstants;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.CardCot;
import io.github.vipersq.casualtykit.core.crdt.Entry;

/**
 * Keeps docs/cot-schema in step with the codecs: what they write must validate against the
 * schemas, and the examples there must be what they write today.
 *
 * After an intended format change, regenerate the examples with
 * {@code CASUALTYKIT_WRITE_EXAMPLES=1 gradlew -p core test}, then review the diff.
 */
class CotSchemaTest {
    static final File DIR = new File("../docs/cot-schema");
    static final long T0 = 1797161304949L; // 2026-12-13T11:28:24.949Z
    static final long DAY = 86400000L;
    static final String SHA = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08";
    static final String D1 = "a1b2c3d4e5", D2 = "0f9e8d7c6b";

    static Schema schema(String name) throws Exception {
        SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
        return sf.newSchema(new File(DIR, "xsd/CasualtyKit - " + name + ".xsd"));
    }

    static void valid(String schema, String xml) throws Exception {
        schema(schema).newValidator().validate(new StreamSource(new StringReader(xml)));
    }

    /** Compares with the example of that name, or writes it when asked to. */
    static void example(String name, String xml) throws Exception {
        File f = new File(DIR, "examples/" + name);
        // The JDK's transformer writes the platform line separator inside text; Android writes LF.
        xml = xml.replace("\r\n", "\n");
        if ("1".equals(System.getenv("CASUALTYKIT_WRITE_EXAMPLES"))) {
            Files.write(f.toPath(), xml.getBytes(StandardCharsets.UTF_8));
            return;
        }
        String saved = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertEquals(saved, xml, name + " no longer matches what the codec writes; regenerate the examples");
    }

    static Casualty legacyCard() {
        Casualty c = new Casualty();
        c.uid = "CASKIT-EXAMPLE-0001"; c.rev = 4; c.updated = T0 + 600000; c.editor = "MEDIC-1"; c.firstResponder = "MEDIC-1";
        c.incident = "EXERCISE-01"; c.lat = 25.0341200; c.lon = 121.5650100;
        c.rosterId = "A1234"; c.name = "DOE, J"; c.unit = "1st PLT"; c.bloodType = "O+"; c.allergies = "NKDA"; c.sex = Casualty.MALE;
        c.nationality = Tccc.Nationality.NONUS_MILITARY; c.country = "TW";
        c.precedence = Tccc.Precedence.URGENT; c.patientType = Tccc.PatientType.LITTER; c.status = Tccc.Status.EVAC_REQUESTED;
        c.timeOfInjury = T0; c.mechanisms.add(Tccc.Mechanism.IED); c.mechanisms.add(Tccc.Mechanism.BURN);
        c.injuries.add(new Injury("L thigh", "GSW").at("FRONT", 0.62f, 0.55f));
        Injury b = new Injury("Chest", "Burn"); b.burnPct = 7; b.burnDepth = Tccc.BurnDepth.PARTIAL; c.injuries.add(b);
        Vitals v = new Vitals(T0 + 120000);
        v.pulse = 118; v.systolic = 92; v.diastolic = 60; v.respRate = 24; v.spo2 = 94; v.pain = 7; v.avpu = Tccc.Avpu.VERBAL; v.source = "manual";
        c.vitals.add(v);
        c.treatments.add(new Treatment(T0 + 60000, Tccc.March.M, "TQ-EXTREMITY", "L leg"));
        c.notes = "Example card. Not a real casualty.";
        return c;
    }

    /** A merged card that uses every record kind, a field conflict and a corrected time. */
    static Card mergedCard() {
        Card k = new Card("CASKIT-EXAMPLE-0002");
        k.setPosition(D1, T0, 25.0341200, 121.5650100);
        k.set(D1, T0, CardBridge.ROSTER, "A1235");
        k.set(D1, T0, CardBridge.NATIONALITY, "NONUS_CIVILIAN|TW");
        k.set(D1, T0, CardBridge.TIME_OF_INJURY, String.valueOf(T0));
        k.set(D1, T0, CardBridge.MECHANISM, "FALL,OTHER|scaffold");
        k.set(D1, T0, CardBridge.INCIDENT, "EXERCISE-01");
        k.set(D1, T0, CardBridge.RESPONDER, "MEDIC-1");
        Card other = k.copy();
        k.set(D1, T0 + 1000, CardBridge.BLOOD, "O+");
        other.set(D2, T0 + 2000, CardBridge.BLOOD, "A+");
        k = Card.merge(k, other);
        Entry v1 = k.add(D1, T0 + 120000, Entry.VITALS, Card.attrs("pulse", "118", "sys", "92", "dia", "60", "avpu", "ALERT"));
        k.add(D1, T0 + 125000, Entry.VITALS, Card.attrs("pulse", "118", "sys", "92", "dia", "60", "avpu", "ALERT", Entry.OVER, v1.id()));
        k.voidEntry(D1, T0 + 125000, v1.id(), Entry.RETIME);
        k.add(D2, T0 + 60000, Entry.TX, Card.attrs("group", "M", "code", "TQ-EXTREMITY", "detail", "L leg"));
        k.add(D2, T0 + 30000, Entry.WOUND, Card.attrs("loc", "L thigh", "kind", "GSW", "view", "FRONT", "x", "0.620", "y", "0.550"));
        k.burn(D2, T0 + 40000, "Chest", "7", "PARTIAL");
        k.assess(D1, T0 + 50000, Card.WHAT_PRECEDENCE, "URGENT");
        k.assessAuto(D1, T0 + 300000, Tccc.Status.EVAC_REQUESTED);
        k.handOver(D2, T0 + 900000, "Evac-1", "LZ North", "ANDROID-0000000000000000", k);
        k.callsign(D1, "MEDIC-1"); k.callsign(D2, "MEDIC-2");
        k.observeField(Card.POS, T0 + 950000, "25.0342000,121.5651000");
        k.set(D2, T0 + 960000, CardBridge.SEX, Casualty.FEMALE);
        Card seen = k.copy();
        Casualty form = CardBridge.project(seen);
        form.photos.add(new Photo(T0 + 970000, SHA, 284113, 1600, 1200, "L thigh"));
        CardBridge.applyEdit(k, seen, form, D1, "MEDIC-1", T0 + 970000);
        seen = k.copy();
        form = CardBridge.project(seen);
        form.photos.set(0, form.photos.get(0).withCaption("L thigh, after TQ"));
        CardBridge.applyEdit(k, seen, form, D2, "MEDIC-2", T0 + 980000);
        return k;
    }

    @Test
    void legacyCardMatchesTheSchema() throws Exception {
        String xml = CotCodec.toCot(legacyCard(), T0 + 600000, DAY);
        valid("Casualty Card", xml);
        example("casualty-card-v1.cot", xml);
    }

    /** A form with photos: kept on the device as this text, so no example of an event has it. */
    @Test
    void aFormWithPhotosMatchesTheSchema() throws Exception {
        Casualty c = legacyCard();
        c.photos.add(new Photo(T0 + 70000, SHA, 284113, 1600, 1200, "L thigh"));
        c.photos.add(new Photo(T0 + 80000, SHA.replace('9', 'a'), 0, 0, 0, ""));
        String xml = CotCodec.toCot(c, T0 + 600000, DAY);
        assertTrue(xml.contains("<att "), xml);
        valid("Casualty Card", xml);
        assertThrows(org.xml.sax.SAXException.class, () -> valid("Casualty Card", xml.replace(SHA, "../" + SHA.substring(3))));
    }

    @Test
    void mergedCardMatchesTheSchema() throws Exception {
        String xml = CardCot.toCot(mergedCard(), T0 + 950000, DAY);
        valid("Casualty Card", xml);
        example("casualty-card-v2.cot", xml);
        // What the schema cannot say: the merged card's uid, its revision, and that no
        // __casualtykit element is written beside it (from 0.7, 0.6.1 does not read cards).
        Element ev = CotCodec.parseXml(xml);
        Element crdt = (Element) ev.getElementsByTagName("__casualtykit_crdt").item(0);
        assertEquals(ev.getAttribute("uid"), crdt.getAttribute("uid"));
        long rev = crdt.hasAttribute("rev0") ? Long.parseLong(crdt.getAttribute("rev0")) : 0;
        NodeList ds = crdt.getElementsByTagName("d");
        for (int i = 0; i < ds.getLength(); i++) rev += Long.parseLong(((Element) ds.item(i)).getAttribute("n"));
        assertTrue(rev > 0);
        assertEquals(0, ev.getElementsByTagName("__casualtykit").getLength());
    }

    @Test
    void withdrawnCardMatchesTheSchema() throws Exception {
        Card w = new Card("CASKIT-EXAMPLE-0003");
        w.setPosition(D1, T0, 25.0341200, 121.5650100);
        w.callsign(D1, "MEDIC-1");
        w.voidCard(D1, T0 + 1000, "withdrawn");
        String xml = CardCot.toCot(w, T0 + 1000, DAY);
        valid("Casualty Card", xml);
        example("casualty-card-v2-withdrawn.cot", xml);
    }

    @Test
    void cardDigestMatchesTheSchema() throws Exception {
        java.util.Map<String, Integer> states = new java.util.TreeMap<>();
        states.put("CASKIT-EXAMPLE-0002", io.github.vipersq.casualtykit.core.crdt.Digest.state(mergedCard()));
        io.github.vipersq.casualtykit.core.crdt.Digest d = io.github.vipersq.casualtykit.core.crdt.Digest.of(states, 16);
        String xml = d.toCot("ANDROID-0000000000000001", T0 + 960000, 60000);
        valid("Card Digest", xml);
        example("card-digest.cot", xml);
        assertThrows(org.xml.sax.SAXException.class, () -> valid("Card Digest", xml.replace("n=\"16\"", "n=\"24\"")));
    }

    @Test
    void photoReceiptMatchesTheSchema() throws Exception {
        String xml = new PhotoReceipt("0f8fad5b-d9cb-469f-a165-70867728950e", "ANDROID-0000000000000002", 2, 0, 1, 0, 0, 0).toCot(T0 + 960000, 60000);
        valid("Photo Receipt", xml);
        example("photo-receipt.cot", xml);
        for (String[] bad : new String[][] { { "kept=\"2\"", "kept=\"51\"" }, { "full=\"1\"", "" }, { "v=\"1\"", "v=\"2\"" }, { "package=\"0", "package=\"X" } })
            assertThrows(org.xml.sax.SAXException.class, () -> valid("Photo Receipt", xml.replace(bad[0], bad[1])), bad[1]);
    }

    @Test
    void nineLineMatchesTheSchema() throws Exception {
        NineLine n = NineLine.fromCasualties("MED.13.113000", Arrays.asList(legacyCard()), 25.0341200, 121.5650100);
        n.uid = "CASKIT-9L-EXAMPLE-0001"; n.updated = T0 + 300000; n.callsign = "MEDIC-1"; n.freq = "38.90";
        n.locationText = "51R TG 63647 72575";
        n.security = Tccc.Security.POSSIBLE_ENEMY; n.marking = Tccc.Marking.SMOKE; n.hoist = true;
        n.terrainSlope = true; n.terrainSlopeDir = "NE"; n.remarks = "Example request.";
        String xml = CotCodec.toCot(n, T0 + 300000, DAY);
        valid("9-Line Request", xml);
        example("nine-line.cot", xml);
    }

    @Test
    void settingsFileMatchesTheSchema() throws Exception {
        Map<String, String> s = new LinkedHashMap<>();
        s.put(SettingsFile.INCIDENT, "EXERCISE-01");
        s.put(SettingsFile.TEAMS, "Evac-1\nRole 2");
        s.put(SettingsFile.PLACES, "LZ North");
        s.put(SettingsFile.NATIONALITY, "NONUS_CIVILIAN:TW");
        s.put(SettingsFile.TIME, "local");
        String xml = SettingsFile.write(s);
        valid("Settings Preferences", xml);
        example("casualtykit-settings.pref", xml);
        s.put(SettingsFile.LANGUAGE, "zh-TW");
        s.put(SettingsFile.DD1380_PAGE, "a4");
        s.put(SettingsFile.DD1380_LANG, "zh-TW");
        s.put(SettingsFile.CATCH_UP, "60");
        valid("Settings Preferences", SettingsFile.write(s));
    }

    @Test
    void manifestExampleMatchesTheSchema() throws Exception {
        // The manifest is written by the app module (PrefShare), so only the example is checked here.
        File f = new File(DIR, "examples/casualtykit-settings-manifest.xml");
        valid("Settings Data Package Manifest", new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    void schemaRejectsAMisspeltAttribute() throws Exception {
        String xml = CotCodec.toCot(legacyCard(), T0, DAY).replace("precedence=\"URGENT\"", "precedance=\"URGENT\"");
        assertThrows(org.xml.sax.SAXException.class, () -> valid("Casualty Card", xml));
    }
}
