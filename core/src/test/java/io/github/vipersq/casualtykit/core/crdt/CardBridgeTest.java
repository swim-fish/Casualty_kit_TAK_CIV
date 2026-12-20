package io.github.vipersq.casualtykit.core.crdt;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.Burns;
import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.Injury;
import io.github.vipersq.casualtykit.core.Nationalities;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Treatment;
import io.github.vipersq.casualtykit.core.Vitals;

/** Screens edit a casualty; the card underneath has to keep what both sides did. */
class CardBridgeTest {
    static final String A = "devA", B = "devB";
    static final long T = 1765332900000L;
    static final long STALE = 86_400_000L;

    /** A casualty as an older version of the plugin would hold and send it. */
    static Casualty legacy() {
        Casualty c = new Casualty();
        c.uid = "CASKIT-11111111-2222-3333-4444-555555555555";
        c.rev = 4; c.updated = T; c.editor = "OLD-1";
        c.lat = 25.033964; c.lon = 121.564468; c.hae = 62.4;
        c.rosterId = "LM1234"; c.name = "LIN"; c.unit = "2-BN"; c.allergies = "penicillin"; c.bloodType = "O+";
        c.nationality = Tccc.Nationality.NONUS_MILITARY; c.country = "TW";
        c.precedence = Tccc.Precedence.PRIORITY; c.patientType = Tccc.PatientType.LITTER;
        c.timeOfInjury = T - 600_000; c.mechanisms.add(Tccc.Mechanism.GSW); c.mechanisms.add(Tccc.Mechanism.FALL); c.mechanismOther = "frag";
        c.injuries.add(new Injury("L thigh", "GSW").at("FRONT", 0.412f, 0.633f));
        Injury burn = new Injury("R forearm", Burns.TYPE); burn.burnPct = 1.5; burn.burnDepth = Tccc.BurnDepth.PARTIAL;
        c.injuries.add(burn);
        c.vitals.add(new Vitals(T - 300_000).pulse(118).bp(92, 60).rr(24).spo2(93).avpu(Tccc.Avpu.VERBAL));
        c.treatments.add(new Treatment(T - 240_000, Tccc.March.M, Treatment.TQ_EXTREMITY, "L leg"));
        c.notes = "found prone"; c.firstResponder = "MEDIC-1"; c.incident = "EX-2026";
        return c;
    }

    static Casualty copy(Casualty c) { return CotCodec.casualtyFromCot(CotCodec.toCot(c, T, STALE)); }
    /** What the screens compare: the old-format event without its revision bookkeeping. */
    static String content(Casualty c) {
        Casualty x = copy(c);
        x.rev = 0; x.updated = 0; x.editor = "";
        return CotCodec.toCot(x, T, STALE);
    }
    /** Open the card on a screen, change it, save: as the plugin does. */
    interface Change { void to(Casualty c); }
    static Card edit(Card stored, Card seen, String dev, long now, Change change) {
        Casualty c = copy(CardBridge.project(seen));
        change.to(c);
        Card out = stored.copy();
        CardBridge.applyEdit(out, seen, c, dev, dev + "-CS", now);
        return out;
    }

    /** As {@link #edit}, with the user having picked {@code value} for {@code what} on the screen. */
    static Card pick(Card stored, Card seen, String dev, long now, String what, String value, Change change) {
        Casualty c = copy(CardBridge.project(seen));
        change.to(c);
        Card out = stored.copy();
        CardBridge.applyEdit(out, seen, c, dev, dev + "-CS", now, java.util.Collections.singletonMap(what, value));
        return out;
    }

    @Test void aCardWithoutNationalityShowsTheDefaultSet() {
        Card card = new Card("CASKIT-NAT");
        card.set(A, T, CardBridge.NAME, "NONAT");
        try {
            assertEquals(Tccc.Nationality.US_MILITARY, CardBridge.project(card).nationality);
            Nationalities.setMissing(1);
            Casualty c = CardBridge.project(card);
            assertEquals(Tccc.Nationality.NONUS_CIVILIAN, c.nationality);
            assertEquals("TW", c.country);
            // Showing the default writes nothing: a save of the unchanged screen adds no nationality.
            Card edited = card.copy();
            CardBridge.applyEdit(edited, card, c, B, "B", T + 1000);
            assertFalse(edited.has(CardBridge.NATIONALITY));
            // A nationality on the card wins over the default.
            card.set(A, T + 2000, CardBridge.NATIONALITY, "US_CIVILIAN|");
            assertEquals(Tccc.Nationality.US_CIVILIAN, CardBridge.project(card).nationality);
            // An older version's event without one gets the default too.
            String xml = CotCodec.toCot(legacy(), T, STALE).replaceAll(" nationality=\"[A-Z_]+\"", "").replaceAll(" country=\"[A-Z]*\"", "");
            assertEquals(Tccc.Nationality.NONUS_CIVILIAN, CotCodec.casualtyFromCot(xml).nationality);
        } finally {
            Nationalities.setMissing(Nationalities.plain(Tccc.Nationality.US_MILITARY));
        }
    }

    @Test void theLastEditIsTheNewestDeviceRecord() {
        Card card = new Card("CASKIT-EDIT");
        card.set(A, T, CardBridge.NAME, "X");
        card.set(B, T + 5000, CardBridge.UNIT, "Y");
        card.callsign(A, "ALPHA"); card.callsign(B, "BRAVO");
        card.observeField(CardBridge.NOTES, T + 9000, "seen");
        assertEquals("BRAVO", card.lastEditor());
        assertEquals(T + 5000, card.lastEditTime());
        assertEquals(0, new Card("CASKIT-EMPTY").lastEditTime());
    }

    @Test void aCasualtyFromAnOlderVersionIsTakenOverWhole() {
        Casualty old = legacy();
        Card card = CardBridge.fromLegacy(old);
        assertEquals(content(old), content(CardBridge.project(card)));
        assertTrue(card.versionVector().isEmpty(), "taking over is not an edit");
        assertTrue(CardBridge.project(card).rev > old.rev, "older versions accept what is sent back");
        assertTrue(card.conflictingFields().isEmpty());
    }

    @Test void twoDevicesTakingOverTheSameCasualtyGetTheSameCard() {
        assertEquals(CardBridge.fromLegacy(legacy()), CardBridge.fromLegacy(copy(legacy())));
        Card card = CardBridge.fromLegacy(legacy());
        assertFalse(CardBridge.absorb(card, copy(legacy())), "taking over the same casualty again changes nothing");
    }

    @Test void theEventCarriesTheCardAndStillReadsAsACasualty() {
        Card card = edit(CardBridge.fromLegacy(legacy()), CardBridge.fromLegacy(legacy()), A, T + 60_000, c -> c.vitals.add(new Vitals(T + 60_000).pulse(110)));
        String xml = CardCot.toCot(card, T + 61_000, STALE);
        assertTrue(CardCot.hasCard(xml));
        assertEquals(card, CardCot.fromCot(xml));
        Casualty asOld = CotCodec.casualtyFromCot(xml);
        assertEquals(2, asOld.vitals.size(), "an older version reads the card's records, not the card's own elements too");
        assertEquals(content(CardBridge.project(card)), content(asOld));
        assertEquals("devA-CS", asOld.editor);
        assertNull(CardCot.fromCot(xml.replaceFirst(java.util.regex.Pattern.quote(card.uid), "CASKIT-OTHER")), "a card under another event's uid is refused");
    }

    @Test void aSaveKeepsWhatArrivedWhileTheScreenWasOpen() {
        Card opened = CardBridge.fromLegacy(legacy());
        // B adds vitals and a treatment and sends; A's screen is still open on the old card.
        Card stored = edit(opened, opened, B, T + 60_000, c -> {
            c.vitals.add(new Vitals(T + 60_000).pulse(130));
            c.treatments.add(new Treatment(T + 61_000, Tccc.March.C, Treatment.TXA, "1 g IV"));
        });
        Card saved = edit(stored, opened, A, T + 90_000, c -> { c.allergies = "penicillin, latex"; c.vitals.add(new Vitals(T + 85_000).pulse(125)); });
        Casualty out = CardBridge.project(saved);
        assertEquals(3, out.vitals.size());
        assertEquals(2, out.treatments.size());
        assertEquals("penicillin, latex", out.allergies);
        assertTrue(saved.conflictingFields().isEmpty());
    }

    @Test void theSameFieldChangedOnBothSidesIsAConflictUntilSomeoneSaves() {
        Card opened = CardBridge.fromLegacy(legacy());
        Card stored = edit(opened, opened, B, T + 60_000, c -> c.bloodType = "A+");
        Card saved = edit(stored, opened, A, T + 90_000, c -> c.bloodType = "B+");
        assertEquals(java.util.Arrays.asList("B+", "A+"), saved.fieldValues(CardBridge.BLOOD));
        assertEquals(java.util.Collections.singletonList(CardBridge.BLOOD), saved.conflictingFields());
        // A opens the card again, sees both, and saves something else: the conflict stays open.
        Card other = edit(saved, saved, A, T + 120_000, c -> c.unit = "U3");
        assertEquals(java.util.Collections.singletonList(CardBridge.BLOOD), other.conflictingFields());
        assertEquals("U3", CardBridge.project(other).unit);
        // A picks one of the values: that settles it.
        Card settled = pick(saved, saved, A, T + 130_000, CardBridge.BLOOD, "A+", c -> { });
        assertTrue(settled.conflictingFields().isEmpty());
        assertEquals("A+", CardBridge.project(settled).bloodType);
        assertEquals(settled, Card.merge(settled, stored), "the older state does not bring the other value back");
    }

    @Test void aValueTypedOnTheScreenSettlesAConflict() {
        Card opened = CardBridge.fromLegacy(legacy());
        Card stored = edit(opened, opened, B, T + 60_000, c -> c.bloodType = "A+");
        Card saved = edit(stored, opened, A, T + 90_000, c -> c.bloodType = "B+");
        Card typed = pick(saved, saved, A, T + 120_000, CardBridge.BLOOD, "A+", c -> c.bloodType = "O-");
        assertTrue(typed.conflictingFields().isEmpty());
        assertEquals("O-", CardBridge.project(typed).bloodType, "what was typed wins over a pick");
    }

    @Test void aPickOfAValueTheScreenDidNotShowIsIgnored() {
        Card opened = CardBridge.fromLegacy(legacy());
        Card stored = edit(opened, opened, B, T + 60_000, c -> c.bloodType = "A+");
        Card saved = edit(stored, opened, A, T + 90_000, c -> c.bloodType = "B+");
        Card odd = pick(saved, saved, A, T + 120_000, CardBridge.BLOOD, "AB-", c -> { });
        assertEquals(java.util.Collections.singletonList(CardBridge.BLOOD), odd.conflictingFields());
        Card noConflict = pick(opened, opened, A, T + 120_000, CardBridge.UNIT, "X", c -> { });
        assertEquals(CardBridge.project(opened).unit, CardBridge.project(noConflict).unit);
    }

    @Test void aStatusConflictIsSettledByAPickOnly() {
        Card opened = CardBridge.fromLegacy(legacy());
        Card stored = edit(opened, opened, B, T + 60_000, c -> c.status = Tccc.Status.EVACUATED);
        Card saved = edit(stored, opened, A, T + 50_000, c -> c.status = Tccc.Status.RETURNED_TO_DUTY);
        Card untouched = edit(saved, saved, A, T + 120_000, c -> c.unit = "U3");
        assertTrue(untouched.conflict(Card.WHAT_STATUS));
        Card settled = pick(saved, saved, A, T + 130_000, Card.WHAT_STATUS, Tccc.Status.RETURNED_TO_DUTY.name(), c -> { });
        assertFalse(settled.conflict(Card.WHAT_STATUS));
        assertEquals(Tccc.Status.RETURNED_TO_DUTY, settled.status());
    }

    @Test void statusChangedOnBothSidesIsAConflict() {
        Card opened = CardBridge.fromLegacy(legacy());
        Card stored = edit(opened, opened, B, T + 60_000, c -> c.status = Tccc.Status.EVACUATED);
        Card saved = edit(stored, opened, A, T + 50_000, c -> c.status = Tccc.Status.RETURNED_TO_DUTY);
        assertTrue(saved.conflict(Card.WHAT_STATUS));
        assertEquals(Tccc.Status.EVACUATED, saved.status(), "the later assessment is shown meanwhile");
    }

    @Test void removingARecordVoidsItAndItDoesNotComeBack() {
        Card opened = CardBridge.fromLegacy(legacy());
        Card saved = edit(opened, opened, A, T + 60_000, c -> { c.vitals.clear(); c.injuries.remove(0); });
        Casualty out = CardBridge.project(saved);
        assertEquals(0, out.vitals.size());
        assertEquals(1, out.injuries.size());
        assertEquals(2, saved.voidedEntries().size());
        Card merged = Card.merge(saved, CardBridge.fromLegacy(legacy()));
        assertEquals(0, CardBridge.project(merged).vitals.size(), "another device's older copy does not restore it");
    }

    @Test void burnsAreReassessedPerRegionAndRemovedWithTheRegion() {
        Card opened = CardBridge.fromLegacy(legacy());
        Card saved = edit(opened, opened, A, T + 60_000, c -> { c.injuries.get(1).burnPct = 0.75; c.injuries.get(1).burnDepth = Tccc.BurnDepth.FULL; c.tbsaEstimate = 12; });
        assertEquals(1, saved.burns().get("R forearm").size(), saved.toString());
        assertEquals(0.75, CardBridge.project(saved).injuries.get(1).burnPct, 1e-9);
        assertEquals(12, CardBridge.project(saved).tbsaEstimate, 1e-9);
        Card other = edit(opened, opened, B, T + 70_000, c -> c.injuries.get(1).burnPct = 3);
        assertEquals(2, Card.merge(saved, other).burns().get("R forearm").size(), "two people assessed the same region");
        Card gone = edit(saved, saved, A, T + 90_000, c -> c.injuries.remove(1));
        assertTrue(gone.burns().isEmpty());
    }

    @Test void aNewCasualtyBecomesACard() {
        Casualty c = legacy();
        c.rev = 0; c.updated = 0; c.editor = "";
        Card card = new Card(c.uid);
        CardBridge.applyEdit(card, new Card(c.uid), c, A, "MEDIC-1", T);
        assertEquals(content(c), content(CardBridge.project(card)));
        assertEquals("MEDIC-1", CardBridge.project(card).editor);
        assertFalse(card.versionVector().isEmpty());
    }

    @Test void anEditOnAnOlderVersionIsTakenOverWithoutLosingOurs() {
        Card card = edit(CardBridge.fromLegacy(legacy()), CardBridge.fromLegacy(legacy()), A, T + 60_000, c -> c.vitals.add(new Vitals(T + 60_000).pulse(110)));
        // An older version received our event, edited its whole-card copy and sent it back.
        Casualty old = CotCodec.casualtyFromCot(CardCot.toCot(card, T + 61_000, STALE));
        old.vitals.add(new Vitals(T + 120_000).pulse(99)); old.name = "LIN M";
        old.touch(T + 121_000, "OLD-1");
        assertTrue(CardBridge.project(card).isSupersededBy(old));
        assertTrue(CardBridge.absorb(card, old));
        Casualty out = CardBridge.project(card);
        assertEquals(3, out.vitals.size());
        assertEquals("LIN M", out.name);
        assertTrue(out.rev > old.rev);
        // The older version dropped a record before sending; nothing is removed here for that.
        old.treatments.clear(); old.touch(T + 130_000, "OLD-1");
        CardBridge.absorb(card, old);
        assertEquals(1, CardBridge.project(card).treatments.size());
    }

    @Test void handoversFollowOneAnotherAndConcurrentOnesAreBothShown() {
        Card a = CardBridge.fromLegacy(legacy());
        a.handOver(A, T + 10_000, "TRIAGE", "CCP", a);
        Card b = a.copy();
        a.handOver(A, T + 60_000, "EVAC-1", "LZ", a);
        assertEquals(1, a.handovers().size());
        b.handOver(B, T + 70_000, "AID-STN", "ROLE1", b);
        Card m = Card.merge(a, b);
        assertEquals(2, m.handovers().size(), "two teams took the casualty over at the same time");
        assertEquals("AID-STN", Card.latest(m.handovers()).get("to"));
    }

    @Test void aMovedMarkerAndAnOlderVersionsEditAskNobodyToConfirm() {
        Card card = new Card("CASKIT-X");
        card.set("devA", 1000, CardBridge.NAME, "LIN");
        card.setPosition("devA", 1000, 25.0, 121.5);
        CardBridge.observeMove(card, 25.05, 121.6);
        assertTrue(card.conflictingFields().isEmpty(), String.valueOf(card.conflictingFields()));
        assertTrue(card.position().startsWith("25.0500000,121.6000000"));

        Casualty old = CardBridge.project(card);
        old.name = "LIN 2";
        old.touch(card.latestTime() + 1000, "OLD-1");
        CardBridge.absorb(card, old);
        assertEquals("LIN 2", CardBridge.project(card).name);
        assertTrue(card.conflictingFields().isEmpty(), String.valueOf(card.conflictingFields()));
    }

    @Test void anOlderVersionsEditIsNotLostToItsSlowClock() {
        Card card = new Card("CASKIT-X");
        card.set("devA", 100_000, CardBridge.NAME, "LIN");
        card.assess("devA", 100_000, Card.WHAT_STATUS, "EVACUATED");
        Casualty old = CardBridge.project(card);
        old.name = "LIN 2";
        old.status = Tccc.Status.DECEASED;
        old.touch(50_000, "OLD-1");   // its clock is behind
        assertTrue(CardBridge.project(card).isSupersededBy(old));
        CardBridge.absorb(card, old);
        assertEquals("LIN 2", CardBridge.project(card).name);
        assertEquals(Tccc.Status.DECEASED, CardBridge.project(card).status);
        assertTrue(old.isSupersededBy(CardBridge.project(card)), "the older version accepts the card back");
    }

    // ------------------------------------------------ who wrote a row, and voided rows

    @Test void aRowSaysWhoWroteItOnceItIsSaved() {
        Card card = CardBridge.fromLegacy(legacy());
        Casualty shown = CardBridge.project(card);
        // Taken over from an older version: a record, but nobody to name.
        Entry old = CardBridge.entryOf(card, shown.vitals.get(0));
        assertNotNull(old);
        assertEquals("", CardBridge.author(card, old));
        // Added on the screen, not saved: no record yet.
        Vitals fresh = new Vitals(T + 1000).pulse(101);
        shown.vitals.add(fresh);
        assertNull(CardBridge.entryOf(card, fresh));
        assertEquals("", CardBridge.author(card, null));
        Card saved = card.copy();
        CardBridge.applyEdit(saved, card, shown, A, "MEDIC-A", T + 2000);
        Casualty after = CardBridge.project(saved);
        assertEquals("MEDIC-A", CardBridge.author(saved, CardBridge.entryOf(saved, after.vitals.get(1))));
        assertEquals("", CardBridge.author(saved, CardBridge.entryOf(saved, after.vitals.get(0))));
        Treatment tx = new Treatment(T + 3000, Tccc.March.C, Treatment.TXA, "1 g");
        Injury wound = new Injury("R arm", "LAC");
        after.treatments.add(tx); after.injuries.add(wound);
        Card again = saved.copy();
        CardBridge.applyEdit(again, saved, after, B, "MEDIC-B", T + 4000);
        assertEquals("MEDIC-B", CardBridge.author(again, CardBridge.entryOf(again, tx)));
        assertEquals("MEDIC-B", CardBridge.author(again, CardBridge.entryOf(again, wound)));
    }

    @Test void theSameRowFromTwoDevicesNamesTheSameAuthorEverywhere() {
        Card base = CardBridge.fromLegacy(legacy());
        Casualty shown = CardBridge.project(base);
        shown.vitals.add(new Vitals(T + 1000).pulse(99));
        Card a = base.copy(), b = base.copy();
        CardBridge.applyEdit(a, base, shown, A, "MEDIC-A", T + 2000);
        CardBridge.applyEdit(b, base, shown, B, "MEDIC-B", T + 2000);
        Card ab = Card.merge(a, b), ba = Card.merge(b, a);
        Vitals row = shown.vitals.get(1);
        assertEquals(CardBridge.author(ab, CardBridge.entryOf(ab, row)), CardBridge.author(ba, CardBridge.entryOf(ba, row)));
        assertFalse(CardBridge.author(ab, CardBridge.entryOf(ab, row)).isEmpty());
    }

    @Test void aVoidedRecordIsListedWithWhoVoidedItAndStaysOutOfTheCasualty() {
        Card card = CardBridge.fromLegacy(legacy());
        Casualty shown = CardBridge.project(card);
        shown.vitals.clear(); shown.treatments.clear();
        Card saved = card.copy();
        CardBridge.applyEdit(saved, card, shown, A, "MEDIC-A", T + 5000);
        assertEquals(1, saved.voided(Entry.VITALS).size());
        assertEquals(1, saved.voided(Entry.TX).size());
        assertTrue(saved.voided(Entry.WOUND).isEmpty());
        Entry gone = saved.voided(Entry.VITALS).get(0);
        assertEquals(Integer.valueOf(118), CardBridge.vitalsOf(gone).pulse);
        assertEquals(Treatment.TQ_EXTREMITY, CardBridge.treatmentOf(saved.voided(Entry.TX).get(0)).code);
        Entry by = saved.voidOf(gone);
        assertEquals("MEDIC-A", CardBridge.author(saved, by));
        assertEquals(T + 5000, by.time);
        assertNull(saved.voidOf(saved.live(Entry.WOUND).get(0)));
        Casualty after = CardBridge.project(saved);
        assertTrue(after.vitals.isEmpty());
        assertTrue(after.treatments.isEmpty());
        // Neither the older element nor the reports carry it.
        Casualty older = CotCodec.casualtyFromCot(CardCot.toCot(saved, T + 6000, STALE));
        assertTrue(older.vitals.isEmpty());
        assertTrue(older.treatments.isEmpty());
        assertFalse(io.github.vipersq.casualtykit.core.Readout.mist(after).contains("118"));
    }

    @Test void aHandoverTravelsWithTheCardAndStaysOutOfTheOlderElement() {
        Card a = CardBridge.fromLegacy(legacy());
        a.handOver(A, T + 10_000, "AID-STN", null, a);
        a.callsign(A, "MEDIC-A");   // a callsign is kept only for a device that has edited the card
        Card b = a.copy();
        a.handOver(A, T + 20_000, "EVAC-1", "LZ", a);
        b.handOver(B, T + 21_000, "EVAC-2", null, b);
        Card both = Card.merge(a, b);
        String xml = CardCot.toCot(both, T + 30_000, STALE);
        Card back = CardCot.fromCot(xml);
        assertEquals(both, back);
        assertEquals(2, back.handovers().size());
        assertEquals(3, back.live(Entry.HANDOVER).size());
        assertEquals("", back.live(Entry.HANDOVER).get(0).get("at"));
        assertEquals("MEDIC-A", CardBridge.author(back, back.live(Entry.HANDOVER).get(0)));
        // An earlier version reads the same casualty with or without handovers.
        Casualty older = CotCodec.casualtyFromCot(xml), plain = CotCodec.casualtyFromCot(CardCot.toCot(CardBridge.fromLegacy(legacy()), T + 30_000, STALE));
        assertEquals(plain.notes, older.notes);
        assertEquals(plain.status, older.status);
        back.handOver(B, T + 40_000, "ROLE2", "", back);
        assertEquals(1, back.handovers().size());
        assertEquals("ROLE2", back.handovers().get(0).get("to"));
    }

    static Casualty another(String uid) { Casualty c = copy(legacy()); c.uid = uid; return c; }

    @Test void onlyCasualtiesWithoutACardAndNotWrittenByANewerVersionAreConverted() {
        java.util.List<Casualty> stored = java.util.Arrays.asList(another("CASKIT-a"), another("CASKIT-b"), another("CASKIT-c"), another("CASKIT-d"));
        java.util.List<Casualty> old = CardBridge.oldFormat(stored, java.util.Collections.singleton("CASKIT-b"), java.util.Collections.singleton("CASKIT-d"));
        assertEquals(2, old.size());
        assertEquals("CASKIT-a", old.get(0).uid);
        assertEquals("CASKIT-c", old.get(1).uid);
        assertTrue(CardBridge.oldFormat(stored, new java.util.HashSet<String>(java.util.Arrays.asList("CASKIT-a", "CASKIT-b", "CASKIT-c")),
                java.util.Collections.singleton("CASKIT-d")).isEmpty(), "converting again finds nothing left");
    }

    @Test void convertingKeepsEverythingButPutsBurnsInRegionOrder() {
        Casualty old = legacy();
        old.injuries.clear();
        old.injuries.add(new Injury("L thigh", "GSW").at("FRONT", 0.412f, 0.633f));
        old.injuries.add(new Injury("Chest", "BLAST"));
        Injury r = new Injury("R forearm", Burns.TYPE); r.burnPct = 1.5; r.burnDepth = Tccc.BurnDepth.PARTIAL;
        Injury h = new Injury("Head", Burns.TYPE); h.burnPct = 3.5; h.burnDepth = Tccc.BurnDepth.FULL;
        old.injuries.add(r); old.injuries.add(h);
        Card card = CardBridge.fromLegacy(old);

        // The two known differences of a conversion: burns follow the region name, and the
        // revision goes up so that an earlier version accepts what is sent back.
        Casualty expected = copy(old);
        Injury rr = expected.injuries.remove(2);
        expected.injuries.add(rr);
        assertEquals(content(expected), content(CardBridge.project(card)));
        assertTrue(CardBridge.project(card).rev > old.rev);
        assertEquals("", CardBridge.project(card).editor, "a conversion is nobody's edit");

        // The same on every device, and stable through the event.
        assertEquals(card, CardBridge.fromLegacy(copy(old)));
        assertEquals(card, CardCot.fromCot(CardCot.toCot(card, T, STALE)));
        assertTrue(card.conflictingFields().isEmpty());
        // An earlier version sending back what the card shows adds nothing; only the revision
        // goes up again, so that the earlier version accepts the card's next event.
        Card echoed = card.copy();
        CardBridge.absorb(echoed, CardBridge.project(card));
        assertEquals(content(CardBridge.project(card)), content(CardBridge.project(echoed)));
        assertTrue(echoed.conflictingFields().isEmpty());
    }

    /**
     * edit-from-0.6.1.cot is the event the released 0.6.1 sent after its precedence was changed on
     * its screen, in the end-to-end run against TAK Server. The card below is the one it had
     * received, rebuilt as that run built it.
     */
    @Test void anEditTheReleased061SentIsTakenInWithoutLosingAnything() throws Exception {
        String xml;
        try (java.io.InputStream in = CardBridgeTest.class.getResourceAsStream("edit-from-0.6.1.cot")) {
            xml = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        String uid = "CASKIT-E2E-KTNR-S16", me = "probeB";
        long t = 1797164972531L;
        Casualty start = new Casualty();
        start.uid = uid; start.lat = 25.0478; start.lon = 121.5170; start.name = "OLDPEER"; start.unit = "1-BN";
        Card card = new Card(uid);
        CardBridge.applyEdit(card, new Card(uid), start, me, "PROBE-B", t);
        card.add(me, t + 1, Entry.VITALS, Card.attrs("pulse", "101"));
        Entry wrong = card.add(me, t + 2, Entry.VITALS, Card.attrs("pulse", "999"));
        card.voidEntry(me, t + 3, wrong.id(), "removed");
        card.add(me, t + 4, Entry.TX, Card.attrs("group", "M", "code", "TQ_EXTREMITY", "detail", "L leg"));
        card.handOver(me, t + 5, "ROLE2", "LZ BLUE", card);
        Card other = card.copy();
        other.set("probeC", t + 6, CardBridge.BLOOD, "B+");
        card.set(me, t + 6, CardBridge.BLOOD, "A+");
        card = Card.merge(card, other);
        card.add(me, 1797164981864L, Entry.VITALS, Card.attrs("pulse", "102"));

        assertFalse(CardCot.hasCard(xml), "0.6.1 sends the old format only");
        Casualty theirs = CotCodec.casualtyFromCot(xml);
        assertEquals(Tccc.Precedence.PRIORITY, theirs.precedence);
        assertTrue(theirs.rev > CardBridge.project(card).rev);
        java.util.List<String> conflicts = card.conflictingFields();

        Card mine = card.copy();
        assertTrue(CardBridge.absorb(mine, theirs));
        assertEquals(2, mine.live(Entry.VITALS).size());
        assertEquals(1, mine.live(Entry.TX).size());
        assertEquals(1, mine.voided(Entry.VITALS).size());
        assertEquals(1, mine.handovers().size());
        assertEquals(content(theirs), content(CardBridge.project(mine)));
        assertEquals(conflicts, mine.conflictingFields(), "its whole-card copy settles nothing and asks nothing new");
        assertTrue(CardBridge.project(mine).rev > theirs.rev, "0.6.1 accepts what is sent back");
    }

    /** A card written with dots, and what a device that ran 0.6.1 holds of it after updating. */
    static Card dotted() {
        Card card = CardBridge.fromLegacy(legacy());
        card = edit(card, card, A, T + 60_000, c -> {
            c.vitals.add(new Vitals(T + 60_000).pulse(110));
            c.treatments.add(new Treatment(T + 61_000, Tccc.March.C, "TXA", "1 g IV"));
            c.injuries.add(new Injury("R chest", "GSW").at("FRONT", 0.6f, 0.3f));
            Injury burn = new Injury("Head", Burns.TYPE); burn.burnPct = 2; burn.burnDepth = Tccc.BurnDepth.FULL;
            c.injuries.add(burn);
        });
        return card;
    }
    static Card heldByAnUpdated061(Card card) { return CardBridge.fromLegacy(copy(CardBridge.project(card))); }

    @Test void aRecordAnUpdated061DeviceTookOverIsNotDoubled() {
        Card card = dotted(), there = heldByAnUpdated061(card);
        for (Card merged : new Card[] { Card.merge(there, card), Card.merge(card, there) }) {
            for (String kind : new String[] { Entry.VITALS, Entry.TX, Entry.WOUND, Entry.BURN })
                assertEquals(card.live(kind).size(), merged.live(kind).size(), kind);
            assertEquals(content(CardBridge.project(card)), content(CardBridge.project(merged)));
            assertTrue(merged.conflictingFields().isEmpty());
            assertTrue(merged.voidedEntries().isEmpty());
            assertEquals("devA-CS", CardBridge.author(merged, CardBridge.entryOf(merged, new Vitals(T + 60_000).pulse(110))), "shown as the record with its author");
        }
        assertEquals(Card.merge(there, card), Card.merge(card, there));
    }

    @Test void removingTheTakenOverCopyRemovesTheRecordEverywhere() {
        Card card = dotted(), there = heldByAnUpdated061(card);
        // Removed on the updated device before the card with dots ever reached it.
        Card removed = edit(there, there, B, T + 90_000, c -> c.vitals.removeIf(v -> v.pulse != null && v.pulse == 110));
        Card merged = Card.merge(card, removed);
        assertEquals(card.live(Entry.VITALS).size() - 1, merged.live(Entry.VITALS).size());
        Entry original = null;
        for (Entry e : card.live(Entry.VITALS)) if (e.dot != null) original = e;
        assertNotNull(merged.voidOf(original), "the record with the dot is shown voided, by the device that removed its copy");
        assertEquals(1, merged.voided(Entry.VITALS).size());
        // And the other way: removed where it has its dot, the copy does not bring it back.
        Card removedHere = edit(card, card, A, T + 95_000, c -> c.treatments.removeIf(t -> t.code.equals("TXA")));
        Card both = Card.merge(heldByAnUpdated061(card), removedHere);
        assertEquals(1, both.live(Entry.TX).size());
        assertEquals(1, both.voided(Entry.TX).size());
    }

    @Test void aReassessedBurnIsNotBroughtBackByTheCopyOfTheEarlierOne() {
        Card card = dotted(), there = heldByAnUpdated061(card);
        Card later = edit(card, card, A, T + 120_000, c -> { for (Injury i : c.injuries) if (i.isBurn() && i.location.equals("Head")) i.burnPct = 4; });
        Card merged = Card.merge(there, later);
        assertEquals(1, merged.burnHeads("Head").size());
        assertEquals("4", merged.burnHeads("Head").get(0).get("pct"));
    }

    @Test void aCardOfANewerVersionIsNotReadButItsCasualtyIs() {
        String xml = CardCot.toCot(CardBridge.fromLegacy(legacy()), T, STALE);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(<" + CardCodec.DETAIL + "[^>]*\\sv=\")(\\d+)\"").matcher(xml);
        assertTrue(m.find());
        String newer = xml.substring(0, m.start(2)) + (Integer.parseInt(m.group(2)) + 1) + xml.substring(m.end(2));
        assertNull(CardCot.fromCot(newer), "a newer card is not guessed at");
        assertTrue(CardCot.hasCard(newer), "but it is known to be there, so it is not converted");
        assertEquals("LIN", CotCodec.casualtyFromCot(newer).name);
    }

    @Test void sexGoesThroughTheCardAndBothElements() {
        Card opened = CardBridge.fromLegacy(legacy());
        Card saved = edit(opened, opened, A, T + 60_000, c -> c.sex = Casualty.FEMALE);
        assertEquals("F", CardBridge.project(saved).sex);
        String xml = CardCot.toCot(saved, T + 60_000, STALE);
        assertEquals("F", CardBridge.project(CardCot.fromCot(xml)).sex);
        assertEquals("F", CotCodec.casualtyFromCot(xml).sex, "the old-format element says it too");
        Card cleared = edit(saved, saved, B, T + 90_000, c -> c.sex = "");
        assertEquals("", CardBridge.project(cleared).sex, "a version that knows the field can clear it");
        assertFalse(CardCot.toCot(cleared, T + 90_000, STALE).contains(" sex="), "not known: left out of the old-format element");
    }

    @Test void anOlderVersionsEditKeepsTheSex() {
        Card opened = CardBridge.fromLegacy(legacy());
        Card card = edit(opened, opened, A, T + 60_000, c -> c.sex = Casualty.MALE);
        // 0.6.1 opens the card, changes the notes and sends its own element, which has no sex.
        Casualty old = CotCodec.casualtyFromCot(CotCodec.toCot(CardBridge.project(card), T, STALE).replace(" sex=\"M\"", ""));
        assertEquals("", old.sex);
        old.rev = CardBridge.project(card).rev + 1; old.updated = T + 120_000; old.notes = "seen by an old version";
        assertTrue(CardBridge.absorb(card, old));
        Casualty now = CardBridge.project(card);
        assertEquals("seen by an old version", now.notes);
        assertEquals("M", now.sex, "an event without the field says nothing about it");
    }

    @Test void sexIsReadInAnyCaseAndOnlyAsMOrF() {
        assertEquals("M", Casualty.sexOf(" m "));
        assertEquals("F", Casualty.sexOf("F"));
        assertEquals("", Casualty.sexOf("X"));
        assertEquals("", Casualty.sexOf(null));
    }

    @Test void theRecordIndexFindsWhatEntryOfFinds() {
        // A heavy card as in the large-data runs: 100 vitals, 40 treatments, 30 wounds (LD4).
        Casualty c = new Casualty();
        c.uid = "CASKIT-E2E-LD-HEAVY";
        for (int k = 0; k < 100; k++) c.vitals.add(new Vitals(T + k * 60_000L).pulse(80 + k % 40).bp(110, 70).rr(16).spo2(97));
        for (int k = 0; k < 40; k++) c.treatments.add(new Treatment(T + k * 90_000L, Tccc.March.C, Treatment.FLUID, "LR 250 ml " + k));
        for (int k = 0; k < 30; k++) c.injuries.add(new Injury("L thigh", "GSW " + k));
        Card card = CardBridge.fromLegacy(c);
        Casualty shown = CardBridge.project(card);
        long t0 = System.nanoTime();
        CardBridge.Records v = CardBridge.records(card, Entry.VITALS), tx = CardBridge.records(card, Entry.TX),
                inj = CardBridge.records(card, Entry.WOUND, Entry.BURN);
        int found = 0;
        for (Vitals x : shown.vitals) { assertSame(CardBridge.entryOf(card, x), v.of(x)); if (v.of(x) != null) found++; }
        for (Treatment x : shown.treatments) { assertSame(CardBridge.entryOf(card, x), tx.of(x)); if (tx.of(x) != null) found++; }
        for (Injury x : shown.injuries) { assertSame(CardBridge.entryOf(card, x), inj.of(x)); if (inj.of(x) != null) found++; }
        assertEquals(170, found);
        long t1 = System.nanoTime();
        for (Vitals x : shown.vitals) CardBridge.entryOf(card, x);
        long t2 = System.nanoTime();
        CardBridge.Records again = CardBridge.records(card, Entry.VITALS);
        for (Vitals x : shown.vitals) again.of(x);
        long t3 = System.nanoTime();
        System.out.println("LD4 lookups for 100 vitals: entryOf " + (t2 - t1) / 1000 + " us, index " + (t3 - t2) / 1000 + " us (check " + (t1 - t0) / 1000 + " us)");
    }

    @Test void anUnknownTimeOfInjuryIsSentAndReadAsUnknown() {
        Card base = edit(new Card("CASKIT-TOI"), new Card("CASKIT-TOI"), A, T, c -> c.timeOfInjury = T - 600_000);
        assertEquals(T - 600_000, CardBridge.project(base).timeOfInjury);
        Card unknown = edit(base, base, B, T + 1000, c -> c.timeOfInjury = 0);
        assertEquals(0, CardBridge.project(unknown).timeOfInjury);
        String xml = CardCot.toCot(unknown, T + 2000, STALE);
        assertEquals(0, CardBridge.project(CardCot.fromCot(xml)).timeOfInjury);
        assertEquals(0, CotCodec.casualtyFromCot(xml).timeOfInjury, "an older version reads it as unknown too");
        Card known = edit(unknown, unknown, A, T + 3000, c -> c.timeOfInjury = T - 300_000);
        assertEquals(T - 300_000, CardBridge.project(known).timeOfInjury, "a time can be set again");
        assertTrue(known.conflictingFields().isEmpty());
    }
}
