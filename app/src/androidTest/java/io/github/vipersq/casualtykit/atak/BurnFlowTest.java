package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.widget.Button;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.TreeMap;

import io.github.vipersq.casualtykit.core.BodyMap;
import io.github.vipersq.casualtykit.core.Burns;
import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Injury;
import io.github.vipersq.casualtykit.core.Tccc.BurnDepth;

/** Burns marked on the diagram with the depth tools and with the burn menu, and the burned area. */
@RunWith(InPlugin.class)
public class BurnFlowTest {
    private static final String UID = Live.PREFIX + "BURN-0001", ROSTER = "TSTB001";
    /** Places in R.array.burn_brush_labels. */
    private static final int PARTIAL = 0, FULL = 1, SUPERFICIAL = 2, NONE = 3, MENU = 4;

    @Before public void card() throws Exception {
        Live.begin();
        Live.newCard(UID, ROSTER, null);
        Live.openCard(UID, ROSTER);
        Live.burnsOnly();
        Live.waitText(InAtak.texts(R.string.no_burns));
        brush(PARTIAL);
        Live.tap(R.string.burn_scope_region);
    }

    @After public void clean() throws Exception { Live.end(); }

    private static void brush(int i) throws Exception {
        String[] t = InAtak.item(R.array.burn_brush_labels, i);
        Live.tap(Button.class, Live.is(t), t[0]);
    }

    /** The line above the diagram after a tap that marked {@code region}. */
    private static void waitMarked(String region, String pct, BurnDepth d) throws Exception {
        String[] depth = d == null ? InAtak.texts(R.string.depth_unknown_short) : InAtak.item(R.array.burn_depth_short, d.ordinal());
        // The region's name is given in the language of the plugin; the area and depth are enough.
        Live.waitFor(TextView.class, Live.has(": " + pct + "% " + depth[0], "\uff1a" + pct + "% " + depth[1], ": " + pct + "% " + depth[1], pct + "% " + depth[1]), region + " " + pct);
    }

    /** What the screen holds: the draft, or the card when nothing is changed. */
    private static Casualty now() throws Exception { return Live.draft(UID) == null ? Live.casualty(UID) : Live.draft(UID).casualty(); }

    private static void waitBurns(String want) throws Exception {
        String[] got = { "" };
        try {
            InAtak.waitFor("burns " + want, 8, () -> (got[0] = burns(now())).equals(want));
        } catch (AssertionError e) { throw new AssertionError(e.getMessage() + "; has " + got[0], e); }
    }

    private static String burns(Casualty c) {
        TreeMap<String, String> out = new TreeMap<>();
        for (Injury i : c.injuries) if (i.isBurn()) out.put(i.location, Burns.fmt(i.burnPct) + (i.burnDepth == null ? "" : i.burnDepth.abbr));
        return out.toString();
    }

    private static void save() throws Exception {
        String want = burns(now());
        Live.tap(R.string.save_only);
        InAtak.waitFor("the burns in the database", 15, () -> burns(io.github.vipersq.casualtykit.core.crdt.CardBridge.project(Live.stored(UID))).equals(want));
        assertEquals(want, burns(Live.casualty(UID)));
    }

    private static void waitTotal(double pct) throws Exception { Live.waitFor(TextView.class, Live.has(" " + Burns.fmt(pct) + "% TBSA"), pct + "% TBSA"); }

    @Test public void eachDepthMarksHalvesAndRemoves() throws Exception {
        int[] brushes = { PARTIAL, FULL, SUPERFICIAL, NONE };
        BurnDepth[] depths = { BurnDepth.PARTIAL, BurnDepth.FULL, BurnDepth.SUPERFICIAL, null };
        for (int i = 0; i < brushes.length; i++) {
            brush(brushes[i]);
            String d = depths[i] == null ? "" : depths[i].abbr;
            Live.touch(BodyMap.FRONT, "Chest", false);
            waitBurns("{Chest=7" + d + "}");
            waitMarked("Chest", "7", depths[i]);
            Live.touch(BodyMap.FRONT, "Chest", false);
            waitBurns("{Chest=3.5" + d + "}");
            waitMarked("Chest", "3.5", depths[i]);
            Live.touch(BodyMap.FRONT, "Chest", false);
            waitBurns("{}");
            Live.waitPart(R.string.brush_removed);
        }
    }

    @Test public void aBrushRaisesADepthAndNeverLowersIt() throws Exception {
        Live.touch(BodyMap.FRONT, "Abdomen", false);
        Live.touch(BodyMap.FRONT, "Abdomen", false);
        waitBurns("{Abdomen=3PT}");
        brush(FULL);
        Live.touch(BodyMap.FRONT, "Abdomen", false);
        waitBurns("{Abdomen=3FT}");
        brush(SUPERFICIAL);
        Live.touch(BodyMap.FRONT, "Abdomen", false);
        Live.waitPart(R.string.brush_kept);
        waitBurns("{Abdomen=3FT}");
        save();
    }

    @Test public void aWholeLimbAndTheTotal() throws Exception {
        Live.tap(R.string.burn_scope_limb);
        Live.touch(BodyMap.FRONT, "L forearm", false);
        waitBurns("{L forearm=1.5PT, L hand=1.25PT, L upper arm=2PT}");
        waitTotal(4.75);
        brush(FULL);
        Live.touch(BodyMap.BACK, "R thigh (back)", false);
        waitBurns("{L forearm=1.5PT, L hand=1.25PT, L upper arm=2PT, R foot (back)=1.75FT, R lower leg (back)=3.5FT, R thigh (back)=4.75FT}");
        waitTotal(14.75);
        // A burn that only reddens the skin is marked and not counted.
        brush(SUPERFICIAL);
        Live.touch(BodyMap.FRONT, "Chest", false);
        waitBurns("{Chest=7SF, L forearm=1.5PT, L hand=1.25PT, L upper arm=2PT, R foot (back)=1.75FT, R lower leg (back)=3.5FT, R thigh (back)=4.75FT}");
        waitTotal(14.75);
        save();
        Live.openCard(UID, ROSTER);
        Live.burnsOnly();
        waitTotal(14.75);
    }

    @Test public void theBurnMenuTakesAreaAndDepth() throws Exception {
        brush(MENU);
        Live.touch(BodyMap.FRONT, "Chest", false);
        Live.tap(R.string.burn_whole);
        assertEquals("7", Live.typed(R.string.hint_burn_pct));
        Live.tap(Button.class, Live.is("1/2"), "1/2");
        assertEquals("3.5", Live.typed(R.string.hint_burn_pct));
        brush(FULL); // the depth buttons of the dialog have the same names
        Live.waitText(InAtak.item(R.array.burn_depth_choices, 3));
        Live.tap(R.string.save_short);
        waitBurns("{Chest=3.5FT}");

        // More than the region has is cut to it, and a comma is a decimal point.
        Live.touch(BodyMap.FRONT, "Chest", false);
        assertEquals("3.5", Live.typed(R.string.hint_burn_pct));
        Live.type(R.string.hint_burn_pct, "50");
        brush(PARTIAL);
        Live.tap(R.string.save_short);
        waitBurns("{Chest=7PT}");
        Live.touch(BodyMap.FRONT, "Chest", false);
        InAtak.onUi(() -> null);
        Live.type(R.string.hint_burn_pct, "2.25");
        brush(NONE);
        Live.waitText(InAtak.item(R.array.burn_depth_choices, 0));
        Live.tap(R.string.save_short);
        waitBurns("{Chest=2.25}");

        // Nothing entered is the whole region.
        Live.touch(BodyMap.BACK, "Buttocks", false);
        Live.type(R.string.hint_burn_pct, "");
        brush(SUPERFICIAL);
        Live.tap(R.string.save_short);
        waitBurns("{Buttocks=5SF, Chest=2.25}");
        Live.touch(BodyMap.FRONT, "Chest", false);
        Live.tap(R.string.remove);
        waitBurns("{Buttocks=5SF}");
        save();
    }

    @Test public void holdingARegionOpensTheMenuWhateverTheBrush() throws Exception {
        brush(FULL);
        Live.touch(BodyMap.FRONT, "Head", false);
        waitBurns("{Head=3.5FT}");
        Live.touch(BodyMap.FRONT, "Head", true);
        brush(PARTIAL);
        Live.tap(R.string.save_short);
        waitBurns("{Head=3.5PT}");
        save();
    }

    @Test public void theAreaEnteredReplacesTheSum() throws Exception {
        Live.touch(BodyMap.FRONT, "Chest", false);
        waitTotal(7);
        Live.tap(R.string.tbsa_button);
        Live.type(R.string.hint_burn_pct, "22.5");
        Live.tap(R.string.save_short);
        waitTotal(22.5);
        InAtak.waitFor("the area entered is in the draft", 8, () -> now().tbsaEstimate == 22.5);
        Live.tap(R.string.tbsa_button);
        assertEquals("22.5", Live.typed(R.string.hint_burn_pct));
        Live.type(R.string.hint_burn_pct, "250");
        Live.tap(R.string.save_short);
        waitTotal(100);
        save();
        assertEquals(100, Live.casualty(UID).tbsaEstimate, 1e-9);
        Live.openCard(UID, ROSTER);
        Live.burnsOnly();
        Live.tap(R.string.tbsa_button);
        Live.tap(R.string.tbsa_use_sum);
        waitTotal(7);
        save();
        assertTrue(Live.casualty(UID).tbsaEstimate < 0);
    }

    /** A notice of the system can have the focus while a dialog closes, and keep it. */
    @Test public void aDialogIsKeptThoughTheFocusDoesNotComeBack() throws Exception {
        brush(MENU);
        Live.touch(BodyMap.FRONT, "Chest", false);
        Live.waitText(InAtak.texts(R.string.save_short));
        Live.withoutFocus(() -> {
            brush(FULL);
            Live.tap(R.string.save_short);
            waitBurns("{Chest=7FT}");
        });
        save();
    }

    @Test public void aBurnOfTheInjuryListIsOneToo() throws Exception {
        Live.tap(R.string.mode_all_injuries);
        Live.touch(BodyMap.FRONT, "Pelvis", false);
        Live.pick(InAtak.item(R.array.injury_type_labels, 3));
        brush(FULL);
        Live.type(R.string.hint_burn_pct, "0.5");
        Live.tap(R.string.save_short);
        waitBurns("{Pelvis=0.5FT}");
        save();
        assertNull(Live.draft(UID));
    }
}
