package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Tccc;

/** The key of a marker icon stands for one picture: the same key where, and only where, the picture is the same. */
public class MarkerIconsKeyTest {
    /** What the drawing depends on: the status, and the precedence's colour while the casualty is on scene. */
    private static String picture(Tccc.Status s, Tccc.Precedence p) {
        return s + (s == Tccc.Status.ACTIVE || s == Tccc.Status.EVAC_REQUESTED ? " " + Integer.toHexString(p.argb) : "");
    }

    @Test public void oneKeyPerPicture() {
        Map<String, String> keyOf = new HashMap<>(), pictureOf = new HashMap<>();
        for (Tccc.Status s : Tccc.Status.values()) {
            for (Tccc.Precedence p : Tccc.Precedence.values()) {
                Casualty c = new Casualty();
                c.status = s; c.precedence = p;
                String key = MarkerIcons.key(c), picture = picture(s, p);
                String k = keyOf.put(picture, key), q = pictureOf.put(key, picture);
                if (k != null) assertEquals("two keys for " + picture, k, key);
                if (q != null) assertEquals("one key for two pictures: " + key, q, picture);
            }
        }
        // Two open statuses in three colours, and four closed ones: what the cache can grow to.
        assertEquals(2 * 3 + 4, keyOf.size());
    }
}
