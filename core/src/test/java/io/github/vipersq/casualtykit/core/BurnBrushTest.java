package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.vipersq.casualtykit.core.BurnBrush.Brush;
import io.github.vipersq.casualtykit.core.BurnBrush.Scope;
import io.github.vipersq.casualtykit.core.Tccc.BurnDepth;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;

class BurnBrushTest {
    static final Brush PT = Brush.of(BurnDepth.PARTIAL), FT = Brush.of(BurnDepth.FULL),
            SF = Brush.of(BurnDepth.SUPERFICIAL), NR = Brush.of(null);
    static final String F = BodyMap.FRONT, B = BodyMap.BACK;

    static BodyMap.Region region(String view, String name) {
        for (BodyMap.Region r : BodyMap.regions(view)) if (r.name.equals(name)) return r;
        throw new AssertionError("no region " + name);
    }

    static BurnBrush.Result tap(Casualty c, String view, String name, Brush brush, Scope scope) {
        BodyMap.Region r = region(view, name);
        float[] at = r.centre();
        return BurnBrush.tap(c, view, r, at[0] / BodyMap.WIDTH, at[1] / BodyMap.HEIGHT, brush, scope);
    }

    static Injury burnOn(Casualty c, String name) { return Burns.find(c, name); }

    @Test void aTapMarksTheWholeRegionAtTheBrushDepth() {
        Casualty c = new Casualty();
        BurnBrush.Result r = tap(c, F, "Chest", PT, Scope.REGION);
        assertTrue(r.changed());
        assertEquals("Chest", r.changes.get(0).region);
        Injury i = burnOn(c, "Chest");
        assertEquals(7, i.burnPct, 1e-9);
        assertEquals(BurnDepth.PARTIAL, i.burnDepth);
        assertTrue(i.isBurn());
        assertEquals(F, i.view);
        assertTrue(BodyMap.regionAt(F, i.x * BodyMap.WIDTH, i.y * BodyMap.HEIGHT) == region(F, "Chest"));
    }

    @Test void tappingAgainWithTheSameDepthHalvesThenRemoves() {
        Casualty c = new Casualty();
        tap(c, B, "R hand (back)", FT, Scope.REGION);
        assertEquals(1.25, burnOn(c, "R hand (back)").burnPct, 1e-9);
        tap(c, B, "R hand (back)", FT, Scope.REGION);
        assertEquals(0.625, burnOn(c, "R hand (back)").burnPct, 1e-9);
        BurnBrush.Result r = tap(c, B, "R hand (back)", FT, Scope.REGION);
        assertNull(burnOn(c, "R hand (back)"));
        assertNull(r.changes.get(0).burn);
        assertTrue(c.injuries.isEmpty());
    }

    @Test void stepsFollowTheStoredRoundedArea() {
        // A card read back from CoT has its areas rounded to two decimals: 1/2 of 1.25 is 0.63.
        Casualty c = new Casualty();
        Injury i = CoreTest.burn("L hand", 0.63, BurnDepth.PARTIAL);
        c.injuries.add(i);
        tap(c, F, "L hand", PT, Scope.REGION);
        assertNull(burnOn(c, "L hand"));
        // A quarter marked with 0.7.4 or earlier is below the last step, so the next tap removes it.
        c.injuries.add(CoreTest.burn("Chest", 1.75, BurnDepth.PARTIAL));
        tap(c, F, "Chest", PT, Scope.REGION);
        assertNull(burnOn(c, "Chest"));
        // An area typed in the dialog goes to the next step below it.
        Injury f = CoreTest.burn("R forearm", 0.8, BurnDepth.PARTIAL);
        c.injuries.add(f);
        tap(c, F, "R forearm", PT, Scope.REGION);
        assertEquals(0.75, f.burnPct, 1e-9);
        // A burn with no area counts as whole.
        Injury n = CoreTest.burn("Abdomen", -1, BurnDepth.PARTIAL);
        c.injuries.add(n);
        tap(c, F, "Abdomen", PT, Scope.REGION);
        assertEquals(3, n.burnPct, 1e-9);
    }

    @Test void aMoreSevereBrushRaisesTheDepthAndKeepsTheArea() {
        Casualty c = new Casualty();
        tap(c, F, "Chest", PT, Scope.REGION);
        tap(c, F, "Chest", PT, Scope.REGION);
        tap(c, F, "Chest", FT, Scope.REGION);
        assertEquals(3.5, burnOn(c, "Chest").burnPct, 1e-9);
        assertEquals(BurnDepth.FULL, burnOn(c, "Chest").burnDepth);
        // Not recorded and superficial are raised too.
        tap(c, F, "Neck", NR, Scope.REGION);
        assertNull(burnOn(c, "Neck").burnDepth);
        tap(c, F, "Neck", SF, Scope.REGION);
        assertEquals(BurnDepth.SUPERFICIAL, burnOn(c, "Neck").burnDepth);
        assertEquals(1, burnOn(c, "Neck").burnPct, 1e-9);
    }

    @Test void aLessSevereBrushChangesNothing() {
        Casualty c = new Casualty();
        tap(c, F, "Chest", FT, Scope.REGION);
        BurnBrush.Result r = tap(c, F, "Chest", PT, Scope.REGION);
        assertFalse(r.changed());
        assertNotNull(r.kept);
        assertEquals(BurnDepth.FULL, r.kept.burnDepth);
        assertEquals(7, burnOn(c, "Chest").burnPct, 1e-9);
        assertFalse(tap(c, F, "Chest", NR, Scope.REGION).changed());
    }

    @Test void removingABurnLeavesAWoundInTheSameRegion() {
        Casualty c = new Casualty();
        tap(c, F, "Chest", FT, Scope.REGION);
        c.injuries.add(new Injury("Chest", "GSW"));
        tap(c, F, "Chest", FT, Scope.REGION);
        assertTrue(tap(c, F, "Chest", FT, Scope.REGION).changed());
        assertNull(burnOn(c, "Chest"));
        assertEquals(1, c.injuries.size());
    }

    @Test void wholeLimbMarksTheThreePartsOfThatSideAndView() {
        Casualty c = new Casualty();
        BurnBrush.Result r = tap(c, F, "R forearm", PT, Scope.LIMB);
        assertEquals(3, r.changes.size());
        assertEquals("R forearm", r.changes.get(0).region, "the tapped part comes first");
        assertEquals(2, burnOn(c, "R upper arm").burnPct, 1e-9);
        assertEquals(1.5, burnOn(c, "R forearm").burnPct, 1e-9);
        assertEquals(1.25, burnOn(c, "R hand").burnPct, 1e-9);
        assertNull(burnOn(c, "L forearm"));
        assertNull(burnOn(c, "R forearm (back)"));
        // A part not tapped sits at its own centre.
        Injury hand = burnOn(c, "R hand");
        assertSame(region(F, "R hand"), BodyMap.regionAt(F, hand.x * BodyMap.WIDTH, hand.y * BodyMap.HEIGHT));
        // The back view and the legs work the same way.
        tap(c, B, "L foot (back)", PT, Scope.LIMB);
        assertEquals(4.75, burnOn(c, "L thigh (back)").burnPct, 1e-9);
        assertEquals(3.5, burnOn(c, "L lower leg (back)").burnPct, 1e-9);
        assertEquals(1.75, burnOn(c, "L foot (back)").burnPct, 1e-9);
    }

    @Test void wholeLimbFollowsTheTappedPartAndStepsTogether() {
        Casualty c = new Casualty();
        tap(c, F, "R upper arm", PT, Scope.LIMB);
        tap(c, F, "R upper arm", PT, Scope.LIMB);
        assertEquals(1, burnOn(c, "R upper arm").burnPct, 1e-9);
        assertEquals(0.75, burnOn(c, "R forearm").burnPct, 1e-9);
        assertEquals(0.625, burnOn(c, "R hand").burnPct, 1e-9);
        tap(c, F, "R hand", PT, Scope.LIMB);
        assertNull(burnOn(c, "R upper arm"));
        assertNull(burnOn(c, "R forearm"));
        assertNull(burnOn(c, "R hand"));
    }

    @Test void wholeLimbLeavesAMoreSeverePartAlone() {
        Casualty c = new Casualty();
        tap(c, F, "R hand", FT, Scope.REGION);
        tap(c, F, "R forearm", PT, Scope.LIMB);
        assertEquals(BurnDepth.FULL, burnOn(c, "R hand").burnDepth);
        assertEquals(BurnDepth.PARTIAL, burnOn(c, "R forearm").burnDepth);
        // Tapping the more severe part with a less severe brush changes nothing on the limb.
        Casualty d = new Casualty();
        tap(d, F, "R hand", FT, Scope.REGION);
        assertFalse(tap(d, F, "R hand", PT, Scope.LIMB).changed());
        assertNull(burnOn(d, "R forearm"));
        // Stepping the limb down to removed leaves it too.
        tap(c, F, "R upper arm", PT, Scope.LIMB);
        tap(c, F, "R upper arm", PT, Scope.LIMB);
        assertNull(burnOn(c, "R upper arm"));
        assertEquals(1.25, burnOn(c, "R hand").burnPct, 1e-9);
    }

    @Test void trunkRegionsIgnoreTheLimbScope() {
        Casualty c = new Casualty();
        BurnBrush.Result r = tap(c, F, "Chest", PT, Scope.LIMB);
        assertEquals(1, r.changes.size());
        assertNull(BurnBrush.limb(F, region(F, "Head")));
        assertNull(BurnBrush.limb(B, region(B, "Buttocks")));
        assertEquals(3, BurnBrush.limb(B, region(B, "L thigh (back)")).size());
    }

    @Test void markingOrderDoesNotChangeTheResult() {
        Casualty a = new Casualty();
        tap(a, F, "R hand", FT, Scope.REGION);
        tap(a, B, "R hand (back)", FT, Scope.REGION);
        tap(a, F, "R forearm", PT, Scope.LIMB);
        tap(a, B, "R forearm (back)", PT, Scope.LIMB);
        Casualty b = new Casualty();
        tap(b, F, "R forearm", PT, Scope.LIMB);
        tap(b, B, "R forearm (back)", PT, Scope.LIMB);
        tap(b, F, "R hand", FT, Scope.REGION);
        tap(b, B, "R hand (back)", FT, Scope.REGION);
        assertEquals(marks(a), marks(b));
        Burns.Total t = Burns.of(a);
        assertEquals(7, t.partial, 1e-9);
        assertEquals(2.5, t.full, 1e-9);
    }

    static List<String> marks(Casualty c) {
        List<String> out = new ArrayList<>();
        for (Injury i : c.injuries) out.add(i.location + " " + Burns.fmt(i.burnPct) + " " + i.burnDepth);
        java.util.Collections.sort(out);
        return out;
    }

    @Test void theCasesInThePlanAddUp() {
        // Whole right arm, partial thickness: two taps with the whole-limb scope.
        Casualty arm = new Casualty();
        tap(arm, F, "R forearm", PT, Scope.LIMB);
        tap(arm, B, "R forearm (back)", PT, Scope.LIMB);
        assertEquals(9.5, Burns.of(arm).tbsa(), 1e-9);
        assertEquals(6, arm.injuries.size());
        // Front of both arms, both legs and the chest: five taps.
        Casualty front = new Casualty();
        tap(front, F, "R forearm", PT, Scope.LIMB);
        tap(front, F, "L forearm", PT, Scope.LIMB);
        tap(front, F, "R thigh", PT, Scope.LIMB);
        tap(front, F, "L thigh", PT, Scope.LIMB);
        tap(front, F, "Chest", PT, Scope.LIMB);
        assertEquals(36.5, Burns.of(front).tbsa(), 1e-9);
        assertEquals(13, front.injuries.size());
        // Both: one more tap for the back of the right arm.
        tap(front, B, "R forearm (back)", PT, Scope.LIMB);
        assertEquals(41.25, Burns.of(front).tbsa(), 1e-9);
        assertEquals("Burns 41.25% TBSA adult (PT 41.25)", Burns.summary(front));
    }

    @Test void manyTapsBeforeASaveWriteOneBurnPerRegion() {
        Casualty c = new Casualty();
        c.uid = "CASKIT-BRUSH";
        Card seen = new Card(c.uid);
        // Whole, 1/2, removed, whole, 1/2.
        for (int n = 0; n < 5; n++) tap(c, F, "R forearm", PT, Scope.LIMB);
        tap(c, F, "R hand", FT, Scope.REGION);
        Card saved = new Card(c.uid);
        CardBridge.applyEdit(saved, seen, c, "devA", "MEDIC-A", 1765332900000L);
        assertEquals(3, saved.burns().size());
        for (List<io.github.vipersq.casualtykit.core.crdt.Entry> heads : saved.burns().values()) assertEquals(1, heads.size());
        Casualty back = CardBridge.project(saved);
        assertEquals(marks(c), marks(back));
    }
}
