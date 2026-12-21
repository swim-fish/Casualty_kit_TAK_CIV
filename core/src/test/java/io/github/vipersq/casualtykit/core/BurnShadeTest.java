package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BurnShadeTest {
    @Test
    void wholeRegionHasNoBand() {
        BodyMap.Region r = BodyMap.regions(BodyMap.FRONT).get(0);
        assertNull(BurnShade.band(r, 1, r.centre()[1]));
        assertNull(BurnShade.band(r, Double.NaN, r.centre()[1]));
    }

    @Test
    void bandCoversItsShareOfEveryRegion() {
        for (String view : new String[] { BodyMap.FRONT, BodyMap.BACK })
            for (BodyMap.Region r : BodyMap.regions(view)) {
                double whole = BurnShade.area(r.outline, r.y0, r.y1);
                for (double share : new double[] { 0.5, 0.25 })
                    for (float y : new float[] { r.y0, r.centre()[1], r.y1 }) {
                        float[] b = BurnShade.band(r, share, y);
                        assertTrue(b[0] >= r.y0 - 1e-3 && b[1] <= r.y1 + 1e-3 && b[0] < b[1], r.name);
                        assertEquals(share, BurnShade.area(r.outline, b[0], b[1]) / whole, 0.01, r.name + " " + share);
                    }
            }
    }

    @Test
    void bandIsCentredOnTheBurnWhereItFits() {
        // A 10 x 40 box: a quarter is 10 high, centred on y = 20.
        BodyMap.Region box = new BodyMap.Region("box", new float[] { 0, 0, 10, 0, 10, 40, 0, 40 });
        float[] b = BurnShade.band(box, 0.25, 20);
        assertEquals(15, b[0], 0.01);
        assertEquals(25, b[1], 0.01);
        // Near the top it moves down to stay inside.
        b = BurnShade.band(box, 0.25, 1);
        assertEquals(0, b[0], 0.01);
        assertEquals(10, b[1], 0.01);
    }
}
