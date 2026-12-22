package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.TimeZone;

import io.github.vipersq.casualtykit.core.Casualty;

/** Names of exported DD1380 files: the last four of the uid and the time, nothing about the person. */
public class Dd1380FileNameTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    /** 2026-12-22 12:09:13 UTC. */
    private static final long NOW = 1797941353000L;

    private static Casualty casualty(String uid) {
        Casualty c = new Casualty();
        c.uid = uid;
        return c;
    }

    @Test public void holdsTheLastFourOfTheUidAndTheTime() {
        assertEquals("DD1380-CAS-AB12-20261222-120913Z", Dd1380Export.baseName(casualty("CASKIT-00000000-0000-0000-0000-00000000ab12"), NOW));
    }

    @Test public void holdsNothingAboutThePerson() {
        Casualty c = casualty("CASKIT-00000000-0000-0000-0000-00000000ab12");
        String plain = Dd1380Export.baseName(c, NOW);
        c.name = "TESTNAME"; c.rosterId = "ZZ9876"; c.unit = "TESTUNIT"; c.firstResponder = "TESTMEDIC";
        assertEquals(plain, Dd1380Export.baseName(c, NOW));
        assertFalse("the whole uid is not in the name", plain.contains("00000000"));
    }

    @Test public void theTimeIsUtcWhateverTheDeviceIsSetTo() {
        TimeZone was = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Taipei"));
            String taipei = Dd1380Export.baseName(casualty("ab12"), NOW);
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            assertEquals(taipei, Dd1380Export.baseName(casualty("ab12"), NOW));
            assertTrue(taipei, taipei.endsWith("-20261222-120913Z"));
        } finally {
            TimeZone.setDefault(was);
        }
    }

    @Test public void anOddUidStillMakesAFileName() {
        assertEquals("DD1380-CAS--20261222-120913Z", Dd1380Export.baseName(casualty(null), NOW));
        assertEquals("DD1380-CAS-A1-20261222-120913Z", Dd1380Export.baseName(casualty("a1"), NOW));
        String made = Dd1380Export.baseName(casualty("../..\\x:*?/\u5c0f9"), NOW);
        assertTrue(made, made.matches("[A-Z0-9-]+"));
    }

    @Test public void aNameInUseGetsANumber() throws Exception {
        File dir = folder.getRoot();
        assertEquals("a", Dd1380Export.freeName(dir, "a"));
        folder.newFile("a.pdf");
        assertEquals("a-2", Dd1380Export.freeName(dir, "a"));
        folder.newFile("a-2-front.png");
        assertEquals("a-3", Dd1380Export.freeName(dir, "a"));
        folder.newFile("a-3-back.jpg");
        assertEquals("a-4", Dd1380Export.freeName(dir, "a"));
    }

    @Test public void anotherNameThatStartsTheSameIsNotInUse() throws Exception {
        folder.newFile("ab.pdf");
        folder.newFile("a.txt");
        assertEquals("a", Dd1380Export.freeName(folder.getRoot(), "a"));
        assertEquals("a", Dd1380Export.freeName(new File(folder.getRoot(), "not-there"), "a"));
    }
}
