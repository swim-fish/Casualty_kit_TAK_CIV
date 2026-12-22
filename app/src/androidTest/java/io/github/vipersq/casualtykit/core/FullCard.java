package io.github.vipersq.casualtykit.core;

import io.github.vipersq.casualtykit.core.Tccc.March;

/**
 * A card with every field filled and every treatment given, for the tests of :core and the ones
 * that run in ATAK (core/build.gradle takes this folder in too). It fits the form: nothing of it
 * goes to a continuation page.
 */
public final class FullCard {
    private FullCard() {}

    /** Every code the plugin offers, its group and a detail, and the text codes of "Other...". */
    public static final Object[][] TREATMENTS = {
            { March.M, Treatment.TQ_EXTREMITY, "R arm, CAT" }, { March.M, Treatment.TQ_EXTREMITY, "L arm, CAT" },
            { March.M, Treatment.TQ_EXTREMITY, "R leg, CAT" }, { March.M, Treatment.TQ_EXTREMITY, "L leg, CAT" },
            { March.M, Treatment.TQ_JUNCTIONAL, "Junctional" }, { March.M, Treatment.TQ_TRUNCAL, "Truncal" },
            { March.M, Treatment.DRESSING_HEMOSTATIC, "Gauze" }, { March.M, Treatment.DRESSING_PRESSURE, "OLAES" },
            { March.M, "PACKING", "groin" },
            { March.A, "INTACT", "" }, { March.A, Treatment.NPA, "28 Fr" }, { March.A, Treatment.CRIC, "6.0" },
            { March.A, Treatment.ET_TUBE, "7.5" }, { March.A, Treatment.SGA, "i-gel" },
            { March.R, Treatment.O2, "15 L" }, { March.R, Treatment.NEEDLE_D, "14 G" },
            { March.R, Treatment.CHEST_TUBE, "32 Fr" }, { March.R, Treatment.CHEST_SEAL, "vented" },
            { March.C, Treatment.FLUID, "Hextend 500 ml IV" }, { March.C, "SALINE", "250 ml IO" },
            { March.C, Treatment.BLOOD, "Whole blood 1 u IO" }, { March.C, Treatment.TXA, "2 g IV" },
            { March.H, Treatment.HYPOTHERMIA_PREVENTION, "HPMK" }, { March.H, "WARM FLUIDS", "" },
            { March.MEDS, Treatment.ANALGESIC, "Ketamine 50 mg IM" }, { March.MEDS, Treatment.ANTIBIOTIC, "Moxifloxacin 400 mg PO" },
            { March.MEDS, Treatment.COMBAT_PILL_PACK, "" }, { March.MEDS, "ONDANSETRON", "4 mg IV" },
            { March.OTHER, Treatment.SPLINT, "SAM" }, { March.OTHER, Treatment.EYE_SHIELD, "Both" }, { March.OTHER, "RECOVERY POSITION", "" },
    };

    public static Casualty make(String uid, long injured) {
        Casualty c = new Casualty();
        c.uid = uid;
        c.incident = "TEST-EX";
        c.lat = 0.5; c.lon = 0.5; c.hae = 12;
        c.rosterId = "TF1234"; c.name = "TEST, FULL"; c.unit = "2 PLT"; c.allergies = "Latex"; c.bloodType = "AB-"; c.sex = Casualty.FEMALE;
        c.nationality = Tccc.Nationality.NONUS_MILITARY; c.country = "TW";
        c.precedence = Tccc.Precedence.PRIORITY; c.patientType = Tccc.PatientType.LITTER; c.status = Tccc.Status.EVAC_REQUESTED;
        c.timeOfInjury = injured;
        for (Tccc.Mechanism m : Tccc.Mechanism.values()) c.mechanisms.add(m);
        c.mechanismOther = "Crush";
        c.injuries.add(new Injury("L thigh", "GSW").at(BodyMap.FRONT, 0.6f, 0.62f));
        c.injuries.add(burn("Chest", BodyMap.FRONT, 0.5f, 0.24f, 7, Tccc.BurnDepth.SUPERFICIAL));
        c.injuries.add(burn("Abdomen", BodyMap.FRONT, 0.5f, 0.38f, 6, Tccc.BurnDepth.PARTIAL));
        c.injuries.add(burn("Upper back", BodyMap.BACK, 0.5f, 0.24f, 3.5, Tccc.BurnDepth.FULL));
        c.injuries.add(burn("Lower back", BodyMap.BACK, 0.5f, 0.38f, 6, null));
        c.injuries.add(new Injury("Scalp", "Laceration"));
        c.tbsaEstimate = 18;
        for (int i = 0; i < 4; i++) {
            Vitals v = new Vitals(injured + (i + 1) * 60_000L).pulse(121 + i).bp(91 + i, 61 + i).rr(21 + i).spo2(95 + i)
                    .avpu(Tccc.Avpu.values()[i]).pain(3 + i);
            v.source = "manual";
            c.vitals.add(v);
        }
        for (int i = 0; i < TREATMENTS.length; i++)
            c.treatments.add(new Treatment(injured + 60_000L + i * 10_000L, (March) TREATMENTS[i][0], (String) TREATMENTS[i][1], (String) TREATMENTS[i][2]));
        c.notes = "Test notes";
        c.firstResponder = "TEST-MEDIC";
        return c;
    }

    private static Injury burn(String where, String view, float x, float y, double pct, Tccc.BurnDepth depth) {
        Injury i = new Injury(where, Burns.TYPE).at(view, x, y);
        i.burnPct = pct;
        i.burnDepth = depth;
        return i;
    }
}
