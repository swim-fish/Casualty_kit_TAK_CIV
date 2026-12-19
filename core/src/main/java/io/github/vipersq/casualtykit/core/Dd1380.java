package io.github.vipersq.casualtykit.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a DD Form 1380 (TCCC Card, JUN 2014) filled from one casualty card says, field by field.
 * Plain values only: drawing it on a page is the app's job. What the card does not hold stays
 * empty, for a hand entry. See docs/plans/dd1380-export.md (R2) for the rules.
 */
public final class Dd1380 {
    private Dd1380() {}

    public enum Evac { URGENT, PRIORITY, ROUTINE }
    public enum Limb { R_ARM, L_ARM, R_LEG, L_LEG }

    /** How the form is filled; the defaults suit a test. */
    /** Measures text as the form draws NOTES, in points. */
    public interface Measure { float width(String s); }

    /** Usable width of the back's NOTES box at 8.5 pt, in points (the box is 356 pt wide). */
    public static final float NOTES_PT = 348f;

    public static final class Options {
        /** Times are written in this zone; UTC is written with Z, any other zone with L. */
        public TimeZone zone = TimeZone.getTimeZone("UTC");
        /** Last 4 typed at export, used once and never stored; empty to take it from the Battle Roster #. */
        public String last4 = "";
        /** Last 4 of the first responder, from the device setting; may be empty. */
        public String responderLast4 = "";
        /** The card is withdrawn. */
        public boolean withdrawn;
        /** The card was written by a newer plugin version (shown, never merged). */
        public boolean newer;
        /** Plugin version for the footer. */
        public String version = "";
        /** When the file is made, for the footer. */
        public long now;
        /** NOTES box size: lines of about this many characters (a CJK character counts as two). */
        public int notesLines = 8, notesWidth = 70;
        /**
         * The width of a NOTES line as it will be drawn (8.5 pt). When set, notes wrap by this
         * measure to {@link #NOTES_PT} instead of counting characters, so lines fill the box.
         */
        public Measure measure;
        /** Form language, {@link Dd1380Text#EN} or {@link Dd1380Text#ZH_TW}: the printed labels and the words CasualtyKit adds. */
        public String lang = Dd1380Text.EN;
    }

    /** One tourniquet box on the front: TYPE and TIME. */
    public static final class Tq {
        public final String type, time;
        Tq(String type, String time) { this.type = type; this.time = time; }
    }

    /** An X on the body figure, at a point normalised 0..1 within that view as the card stores it. */
    public static final class Mark {
        /** {@link BodyMap#FRONT} or {@link BodyMap#BACK}. */
        public final String view;
        public final float x, y;
        /** Written beside the X, e.g. "7%" for a burn; empty for none. */
        public final String label;
        Mark(String view, float x, float y, String label) { this.view = view; this.x = x; this.y = y; this.label = label; }
    }

    /** One column of Signs &amp; Symptoms; empty strings for readings not taken. */
    public static final class VitalsColumn {
        public final String time, pulse, bp, rr, spo2, avpu, pain;
        VitalsColumn(String time, String pulse, String bp, String rr, String spo2, String avpu, String pain) {
            this.time = time; this.pulse = pulse; this.bp = bp; this.rr = rr; this.spo2 = spo2; this.avpu = avpu; this.pain = pain;
        }
    }

    /** One row of the Fluid, Blood Product or MEDS tables: name, volume or dose, route, time. */
    public static final class Row {
        public final String name, amount, route, time;
        Row(String name, String amount, String route, String time) { this.name = name; this.amount = amount; this.route = route; this.time = time; }
    }

    /** Rows on the form for each table; more go to the continuation. */
    public static final int VITALS_COLUMNS = 4, FLUID_ROWS = 2, BLOOD_ROWS = 2, ANALGESIC_ROWS = 3, ANTIBIOTIC_ROWS = 2, OTHER_MED_ROWS = 2;

    /** The filled form. Every string is non-null; empty means left blank. */
    public static final class Form {
        // both sides
        public String battleRoster = "";
        public Evac evac;
        /** The language the form is drawn in. */
        public Dd1380Text text = Dd1380Text.ENGLISH;
        // front
        public String name = "", last4 = "", sex = "", date = "", time = "", service = "", unit = "", allergies = "";
        public final Set<Tccc.Mechanism> mechanisms = EnumSet.noneOf(Tccc.Mechanism.class);
        public String mechanismOther = "";
        public final List<Mark> marks = new ArrayList<>();
        public final Map<Limb, Tq> tourniquets = new EnumMap<>(Limb.class);
        public final List<VitalsColumn> vitals = new ArrayList<>();
        // back
        public boolean tqExtremity, tqJunctional, tqTruncal;
        public String tqType = "";
        public boolean dressingHemostatic, dressingPressure, dressingOther;
        public String dressingType = "";
        public boolean airwayIntact, npa, cric, etTube, sga;
        public String airwayType = "";
        public boolean o2, needleD, chestTube, chestSeal;
        public String breathingType = "";
        public final List<Row> fluids = new ArrayList<>(), blood = new ArrayList<>();
        public final List<Row> analgesics = new ArrayList<>(), antibiotics = new ArrayList<>(), otherMeds = new ArrayList<>();
        public boolean combatPillPack, eyeShieldR, eyeShieldL, splint, hypothermia;
        public String otherType = "";
        /** NOTES as lines that fit the box. */
        public final List<String> notes = new ArrayList<>();
        public String responderName = "", responderLast4 = "";
        // beyond the card
        /** Lines for the continuation page; empty when everything fits. */
        public final List<String> continuation = new ArrayList<>();
        /** Where the form was cut: "vitals", "fluids", "blood", "analgesics", "antibiotics", "otherMeds", "notes". */
        public final List<String> cut = new ArrayList<>();
        public String footer = "";

        public boolean needsContinuation() { return !continuation.isEmpty(); }
    }

    private static final Pattern ROSTER = Pattern.compile("^[A-Za-z]{2}(\\d{4})$");
    private static final Pattern LAST4 = Pattern.compile("^\\d{4}$");
    private static final Pattern AMOUNT = Pattern.compile("(?i)(\\d+(?:[.,]\\d+)?\\s*(?:ml|l|mg|mcg|µg|ug|g|iu|units?|u|gtt))\\b");
    /** Upper case only, so words such as "in" or "po" in a name are not taken for a route. */
    private static final Pattern ROUTE = Pattern.compile("\\b(IV|IO|IM|PO|IN|SC|SQ|SL|PR|TOP|NEB|ET|OTFC|BUCCAL)\\b");
    private static final Pattern SITE = Pattern.compile("(?i)^\\s*(junctional|truncal)\\b[\\s,;:-]*");
    private static final Pattern LIMB = Pattern.compile("(?i)^\\s*([RL])\\s*(arm|leg)\\b[\\s,;:-]*");

    public static Form of(Casualty c, Options o) {
        Form f = new Form();
        final Dd1380Text w = Dd1380Text.of(o.lang);
        f.text = w;
        f.battleRoster = c.rosterId.trim();
        f.evac = evac(c.precedence);
        f.name = c.name.trim();
        f.last4 = last4(c.rosterId, o.last4);
        f.sex = Casualty.sexOf(c.sex);
        if (c.timeOfInjury > 0) {
            f.date = date(c.timeOfInjury, w, o);
            f.time = time(c.timeOfInjury, w, o);
        }
        f.service = service(c);
        f.unit = c.unit.trim();
        f.allergies = c.allergies.trim();
        f.mechanisms.addAll(c.mechanisms);
        f.mechanismOther = c.mechanismOther.trim();
        if (!f.mechanismOther.isEmpty()) f.mechanisms.add(Tccc.Mechanism.OTHER);

        List<String> notes = new ArrayList<>();
        // Blood type first (R2.11); status and withdrawn next, so they never go to the continuation.
        if (!c.bloodType.trim().isEmpty()) notes.add(w.bloodType + c.bloodType.trim());
        if (c.status.isDead()) notes.add(w.status + w.status(c.status));
        if (o.withdrawn) notes.add(w.withdrawn);
        if (!c.notes.trim().isEmpty()) for (String l : c.notes.trim().split("\\r?\\n")) notes.add(l);

        for (Injury i : c.injuries) {
            String label = i.isBurn() && i.burnPct >= 0 ? Burns.fmt(i.burnPct) + "%" : "";
            if (i.onDiagram()) f.marks.add(new Mark(i.view, i.x, i.y, label));
            else notes.add(w.injury + i.summary());
        }
        if (c.tbsaEstimate >= 0) notes.add(String.format(Locale.US, w.burnedArea, Burns.fmt(Math.min(100, c.tbsaEstimate))));

        vitals(f, c, o);
        List<Treatment> tx = new ArrayList<>(c.treatments);
        Collections.sort(tx, new Comparator<Treatment>() {
            @Override public int compare(Treatment a, Treatment b) { return Long.compare(a.time, b.time); }
        });
        List<Row> fluids = new ArrayList<>(), blood = new ArrayList<>(), analgesics = new ArrayList<>(), antibiotics = new ArrayList<>(), otherMeds = new ArrayList<>();
        List<String> tqTypes = new ArrayList<>(), dressing = new ArrayList<>(), airway = new ArrayList<>(), breathing = new ArrayList<>(), other = new ArrayList<>();
        for (Treatment t : tx) {
            String code = t.code.trim().toUpperCase(Locale.US), detail = t.detail.trim(), time = t.time > 0 ? hm(t.time, w, o) : "";
            switch (code) {
                case Treatment.TQ_EXTREMITY: case Treatment.TQ_JUNCTIONAL: case Treatment.TQ_TRUNCAL: {
                    if (code.equals(Treatment.TQ_EXTREMITY)) f.tqExtremity = true;
                    else if (code.equals(Treatment.TQ_JUNCTIONAL)) f.tqJunctional = true;
                    else f.tqTruncal = true;
                    Matcher m = LIMB.matcher(detail);
                    boolean onLimb = m.find();
                    String type = onLimb ? detail.substring(m.end()).trim() : detail;
                    if (onLimb) {
                        Limb limb = Limb.valueOf(m.group(1).toUpperCase(Locale.US) + "_" + m.group(2).toUpperCase(Locale.US));
                        if (f.tourniquets.containsKey(limb)) notes.add(w.tq + " " + w.limb(limb) + w.colon + type + " " + time);
                        else f.tourniquets.put(limb, new Tq(type, time));
                    } else {
                        // No limb box: the time goes in NOTES. The quick-add site word is the box, not a type.
                        Matcher site = SITE.matcher(detail);
                        if (site.find()) type = detail.substring(site.end()).trim();
                        String kind = code.equals(Treatment.TQ_JUNCTIONAL) ? w.tqJunctional : code.equals(Treatment.TQ_TRUNCAL) ? w.tqTruncal : "";
                        if (!kind.isEmpty() || !type.isEmpty())
                            notes.add(w.tq + kind + (type.isEmpty() ? "" : w.colon + type) + (time.isEmpty() ? "" : " " + time));
                    }
                    add(tqTypes, type);
                    break;
                }
                case Treatment.DRESSING_HEMOSTATIC: f.dressingHemostatic = true; add(dressing, detail); break;
                case Treatment.DRESSING_PRESSURE: f.dressingPressure = true; add(dressing, detail); break;
                case "INTACT": f.airwayIntact = true; add(airway, detail); break;
                case Treatment.NPA: f.npa = true; add(airway, detail); break;
                case Treatment.CRIC: f.cric = true; add(airway, detail); break;
                case Treatment.ET_TUBE: f.etTube = true; add(airway, detail); break;
                case Treatment.SGA: f.sga = true; add(airway, detail); break;
                case Treatment.O2: f.o2 = true; add(breathing, detail); break;
                case Treatment.NEEDLE_D: f.needleD = true; add(breathing, detail); break;
                case Treatment.CHEST_TUBE: f.chestTube = true; add(breathing, detail); break;
                case Treatment.CHEST_SEAL: f.chestSeal = true; add(breathing, detail); break;
                case Treatment.FLUID: fluids.add(row(detail, "", time)); break;
                case Treatment.BLOOD: blood.add(row(detail, "", time)); break;
                case Treatment.ANALGESIC: analgesics.add(row(detail, "", time)); break;
                case Treatment.ANTIBIOTIC: antibiotics.add(row(detail, "", time)); break;
                case Treatment.TXA: otherMeds.add(row(detail, "TXA", time)); break;
                case Treatment.COMBAT_PILL_PACK: f.combatPillPack = true; add(other, detail); break;
                case Treatment.SPLINT: f.splint = true; add(other, detail); break;
                case Treatment.HYPOTHERMIA_PREVENTION: f.hypothermia = true; add(other, detail); break;
                case Treatment.EYE_SHIELD: {
                    String d = detail.toUpperCase(Locale.US);
                    boolean both = d.contains("BOTH") || d.contains("BILAT");
                    boolean r = both || d.startsWith("R") || d.contains("RIGHT"), l = both || d.startsWith("L") || d.contains("LEFT");
                    if (!r && !l) add(other, w.eyeShield + detail);
                    f.eyeShieldR |= r; f.eyeShieldL |= l;
                    break;
                }
                default: {
                    // A code typed under "Other..." goes where its MARCH group has room on the form.
                    String what = (t.code.trim() + (detail.isEmpty() ? "" : " " + detail)).trim();
                    switch (t.group) {
                        case M: f.dressingOther = true; add(dressing, what); break;
                        case A: add(airway, what); break;
                        case R: add(breathing, what); break;
                        case C: fluids.add(row(what, "", time)); break;
                        case MEDS: otherMeds.add(row(what, "", time)); break;
                        default: notes.add(w.treatment + what + (time.isEmpty() ? "" : " " + time));
                    }
                }
            }
        }
        f.tqType = join(tqTypes); f.dressingType = join(dressing); f.airwayType = join(airway);
        f.breathingType = join(breathing); f.otherType = join(other);
        rows(f, fluids, f.fluids, FLUID_ROWS, "fluids", "Fluid");
        rows(f, blood, f.blood, BLOOD_ROWS, "blood", "Blood product");
        rows(f, analgesics, f.analgesics, ANALGESIC_ROWS, "analgesics", "Analgesic");
        rows(f, antibiotics, f.antibiotics, ANTIBIOTIC_ROWS, "antibiotics", "Antibiotic");
        rows(f, otherMeds, f.otherMeds, OTHER_MED_ROWS, "otherMeds", "Other medication");

        f.responderName = c.firstResponder.trim();
        f.responderLast4 = LAST4.matcher(o.responderLast4.trim()).matches() ? o.responderLast4.trim() : "";
        fitNotes(f, notes, o);
        f.footer = String.format(Locale.US, w.footer, o.version, c.label(), c.uid,
                fmt("yyyy-MM-dd HH:mm", o.now, w.chinese() ? TAIPEI : TimeZone.getTimeZone("UTC"))) + (o.newer ? w.footerNewer : "");
        return f;
    }

    // The zh-TW form: dates as yyyy-MM-dd and every time in Taiwan time, without a zone letter.
    private static String date(long t, Dd1380Text w, Options o) {
        return w.chinese() ? fmt("yyyy-MM-dd", t, TAIPEI) : fmt("dd-MMM-yy", t, o.zone).toUpperCase(Locale.US);
    }

    private static String time(long t, Dd1380Text w, Options o) { return w.chinese() ? hm(t, w, o) : hm(t, w, o) + zoneLetter(o.zone); }

    /** The time of injury as the form writes DATE and TIME, joined by a space; empty when not known. */
    static String injuryTime(Casualty c, Options o) {
        if (c.timeOfInjury <= 0) return "";
        Dd1380Text w = Dd1380Text.of(o.lang);
        return date(c.timeOfInjury, w, o) + " " + time(c.timeOfInjury, w, o);
    }

    static Evac evac(Tccc.Precedence p) {
        switch (p) {
            case URGENT: case URGENT_SURGICAL: return Evac.URGENT;
            case PRIORITY: return Evac.PRIORITY;
            default: return Evac.ROUTINE;
        }
    }

    /** Typed at export when 4 digits; else the digits of a Battle Roster # that follows the form's rule; else empty. */
    static String last4(String roster, String typed) {
        String t = typed == null ? "" : typed.trim();
        if (LAST4.matcher(t).matches()) return t;
        Matcher m = ROSTER.matcher(roster == null ? "" : roster.trim());
        return m.matches() ? m.group(1) : "";
    }

    /** SERVICE as the form's instructions ask, from nationality and country (plan R2.13). */
    static String service(Casualty c) {
        String cc = c.country == null ? "" : c.country.trim().toUpperCase(Locale.US);
        switch (c.nationality) {
            case US_CIVILIAN: return "US CIV";
            case NONUS_MILITARY: return cc.isEmpty() ? "NON US" : cc + " MIL";
            case NONUS_CIVILIAN: return cc.isEmpty() ? "NON US" : cc + " CIV";
            case EPW: return "EPW";
            case CHILD: return cc.isEmpty() ? "" : cc + " CIV";
            default: return "";
        }
    }

    private static void vitals(Form f, Casualty c, Options o) {
        List<Vitals> all = new ArrayList<>(c.vitals);
        Collections.sort(all, new Comparator<Vitals>() {
            @Override public int compare(Vitals a, Vitals b) { return Long.compare(a.time, b.time); }
        });
        List<Vitals> shown = all;
        if (all.size() > VITALS_COLUMNS) {
            // The first set, then the latest three.
            shown = new ArrayList<>();
            shown.add(all.get(0));
            shown.addAll(all.subList(all.size() - (VITALS_COLUMNS - 1), all.size()));
            f.cut.add("vitals");
            f.continuation.add(String.format(Locale.US, f.text.vitalsAll, all.size()));
            for (Vitals v : all) f.continuation.add("  " + (v.time > 0 ? hm(v.time, f.text, o) : "----") + "  " + v.summary());
        }
        for (Vitals v : shown) {
            f.vitals.add(new VitalsColumn(v.time > 0 ? hm(v.time, f.text, o) : "",
                    str(v.pulse), v.systolic == null && v.diastolic == null ? "" : str(v.systolic) + "/" + str(v.diastolic),
                    str(v.respRate), str(v.spo2), v.avpu == null ? "" : v.avpu.name().substring(0, 1), str(v.pain)));
        }
    }

    /** Splits a treatment detail into name, amount and route; what cannot be read stays in the name. */
    static Row row(String detail, String defaultName, String time) {
        String rest = detail;
        String amount = "", route = "";
        Matcher a = AMOUNT.matcher(rest);
        if (a.find()) { amount = a.group(1).replaceAll("\\s+", " "); rest = rest.substring(0, a.start()) + rest.substring(a.end()); }
        Matcher r = ROUTE.matcher(rest);
        if (r.find()) { route = r.group(1).toUpperCase(Locale.US); rest = rest.substring(0, r.start()) + rest.substring(r.end()); }
        String name = rest.replaceAll("[\\s,;]+", " ").trim();
        if (name.isEmpty()) name = defaultName;
        else if (!defaultName.isEmpty() && !name.toUpperCase(Locale.US).contains(defaultName)) name = defaultName + " " + name;
        return new Row(name, amount, route, time);
    }

    private static void rows(Form f, List<Row> all, List<Row> into, int max, String key, String title) {
        for (int i = 0; i < all.size() && i < max; i++) into.add(all.get(i));
        if (all.size() <= max) return;
        f.cut.add(key);
        f.continuation.add(String.format(Locale.US, f.text.rowsAll, f.text.field(title), all.size()));
        for (Row r : all) f.continuation.add("  " + (r.time.isEmpty() ? "----" : r.time) + "  " + (r.name + " " + r.amount + " " + r.route).replaceAll("\\s+", " ").trim());
    }

    /** Wraps the notes to the box; what does not fit goes to the continuation. */
    private static void fitNotes(Form f, List<String> notes, Options o) {
        List<String> lines = new ArrayList<>();
        for (String n : notes) lines.addAll(o.measure != null ? wrap(n, o.measure, NOTES_PT) : wrap(n, o.notesWidth));
        if (lines.size() <= o.notesLines) { f.notes.addAll(lines); return; }
        f.notes.addAll(lines.subList(0, o.notesLines - 1));
        f.notes.add(f.text.seeContinuation);
        f.cut.add("notes");
        f.continuation.add(f.text.notesAll);
        for (String l : lines) f.continuation.add("  " + l);
    }

    /** Wraps at spaces where it can; a CJK character counts as two columns. */
    static List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        String rest = text.trim();
        while (columns(rest) > width) {
            int cols = 0, cut = 0;
            while (cut < rest.length() && cols + (wide(rest.charAt(cut)) ? 2 : 1) <= width) cols += wide(rest.charAt(cut++)) ? 2 : 1;
            int at = breakAt(rest, Math.max(1, cut), 0);
            out.add(rest.substring(0, at).trim());
            rest = rest.substring(at).trim();
        }
        if (!rest.isEmpty()) out.add(rest);
        if (out.isEmpty()) out.add("");
        return out;
    }

    /** Wraps by measured width, breaking as {@link #breakAt} does. */
    static List<String> wrap(String text, Measure m, float width) {
        List<String> out = new ArrayList<>();
        String rest = text.trim();
        while (m.width(rest) > width) {
            int lo = 1, hi = rest.length();
            // The longest start that fits; widths grow with length.
            while (lo < hi) { int mid = (lo + hi + 1) / 2; if (m.width(rest.substring(0, mid)) <= width) lo = mid; else hi = mid - 1; }
            int at = breakAt(rest, lo, 0);
            out.add(rest.substring(0, at).trim());
            rest = rest.substring(at).trim();
        }
        if (!rest.isEmpty()) out.add(rest);
        if (out.isEmpty()) out.add("");
        return out;
    }

    /** Closing punctuation that must not start a line, and opening punctuation that must not end one. */
    private static final String NO_START = "\u3002\uff0c\u3001\uff1b\uff1a\uff01\uff1f\uff09\u300d\u300f\u3011\u3015\u300b\u3009\u2026\uff0e,.;:!?)]}%\uff05";
    private static final String NO_END = "\uff08\u300c\u300e\u3010\u3014\u300a\u3008([{";

    /**
     * Where to break {@code s} when the line can hold the characters before {@code cut}. Latin
     * text breaks at the last space; CJK text may break between any two characters, but a closing
     * mark such as "\u3002" is not put at the start of a line (it takes the word before it along)
     * and an opening mark is not left at the end. Never returns {@code min} or less, unless that is
     * {@code cut}.
     */
    static int breakAt(String s, int cut, int min) {
        if (cut <= 0 || cut >= s.length()) return cut;
        char next = s.charAt(cut), prev = s.charAt(cut - 1);
        if (!wide(next) && !wide(prev)) {
            if (next == ' ') return cut;
            // Inside a Latin word: break before it, where a space or a CJK character comes first.
            int w = cut;
            while (w > min && s.charAt(w - 1) != ' ' && !wide(s.charAt(w - 1))) w--;
            if (w <= min) return cut;
            while (w - 1 > min && NO_END.indexOf(s.charAt(w - 1)) >= 0) w--;
            return w;
        }
        int at = cut;
        if (NO_START.indexOf(next) >= 0) {
            // Closing marks stay together ("\uff09\uff1b"), then the word or character before them goes along.
            int b = cut;
            while (b > min && NO_START.indexOf(s.charAt(b - 1)) >= 0) b--;
            int w = b;
            while (w > min && s.charAt(w - 1) != ' ' && !wide(s.charAt(w - 1))) w--;
            at = w < b ? w : b - 1;
        }
        while (at - 1 > min && NO_END.indexOf(s.charAt(at - 1)) >= 0) at--;
        return at > min ? at : cut;
    }

    private static int columns(String s) { int n = 0; for (int i = 0; i < s.length(); i++) n += wide(s.charAt(i)) ? 2 : 1; return n; }

    static boolean wide(char ch) {
        Character.UnicodeBlock b = Character.UnicodeBlock.of(ch);
        return b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS || b == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION
                || b == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS || b == Character.UnicodeBlock.HIRAGANA
                || b == Character.UnicodeBlock.KATAKANA || b == Character.UnicodeBlock.HANGUL_SYLLABLES
                || b == Character.UnicodeBlock.BOPOMOFO || b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A;
    }

    private static void add(List<String> list, String s) { if (s != null && !s.trim().isEmpty() && !list.contains(s.trim())) list.add(s.trim()); }

    private static String join(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) sb.append(sb.length() == 0 ? "" : "; ").append(p);
        return sb.toString();
    }

    private static String str(Integer v) { return v == null ? "" : v.toString(); }

    /** Taiwan time, for the zh-TW form. */
    static final TimeZone TAIPEI = TimeZone.getTimeZone("Asia/Taipei");

    /** A clock time as the form's language writes it: HHmm in the chosen zone, or HH:mm in Taiwan time. */
    private static String hm(long t, Dd1380Text w, Options o) { return w.chinese() ? fmt("HH:mm", t, TAIPEI) : fmt("HHmm", t, o.zone); }

    private static String zoneLetter(TimeZone z) { return z.getRawOffset() == 0 && !z.useDaylightTime() ? "Z" : "L"; }

    static String fmt(String pattern, long t, TimeZone zone) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
        f.setTimeZone(zone);
        return f.format(new Date(t));
    }
}
