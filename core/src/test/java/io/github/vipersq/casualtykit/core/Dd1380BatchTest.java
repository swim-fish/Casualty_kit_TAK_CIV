package io.github.vipersq.casualtykit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class Dd1380BatchTest {
    static final long SNAP = Dd1380Test.T + 7_200_000L; // 2026-12-13T13:28:24Z

    static List<Casualty> cards(int n) {
        List<Casualty> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Casualty c = new Casualty();
            c.uid = String.format("CASKIT-E2E-LD%05d", i);
            out.add(c);
        }
        return out;
    }

    static Dd1380Batch.Plan plan(List<Casualty> cards, int pages, Dd1380Batch.Limits l) {
        return Dd1380Batch.plan(cards, c -> pages, null, l, SNAP);
    }

    /** Every card in exactly one part, in order, and parts of at most {@code max} that differ by at most one. */
    static void checkParts(Dd1380Batch.Plan p, int n, int max) {
        int at = 0, min = Integer.MAX_VALUE, most = 0;
        for (Dd1380Batch.Part part : p.parts) {
            assertEquals(at, part.from);
            assertTrue(part.cards() > 0 && part.cards() <= max);
            assertEquals(p.parts.size(), part.of);
            min = Math.min(min, part.cards()); most = Math.max(most, part.cards());
            at = part.to;
        }
        assertEquals(n, at);
        assertTrue(most - min <= 1, "equal parts");
        assertEquals((n + max - 1) / max, p.parts.size(), "fewest parts");
    }

    @Test void partsOfAtMost500AreEqualAndKeepTheOrder() {
        Dd1380Batch.Limits l = new Dd1380Batch.Limits();
        for (int n : new int[] { 1, 499, 500, 501, 1_200, 10_000 }) checkParts(plan(cards(n), 2, l), n, 500);
        Dd1380Batch.Plan p = plan(cards(1_200), 2, l);
        assertEquals(3, p.parts.size());
        for (Dd1380Batch.Part part : p.parts) assertEquals(400, part.cards());
        assertEquals(20, plan(cards(10_000), 2, l).parts.size());
        List<Casualty> in = cards(501);
        p = plan(in, 2, l);
        for (int i = 0; i < in.size(); i++) assertSame(in.get(i), p.cards.get(i));
        assertTrue(plan(new ArrayList<Casualty>(), 2, l).parts.isEmpty());
    }

    @Test void theSnapshotDoesNotFollowTheList() {
        List<Casualty> in = cards(3);
        Dd1380Batch.Plan p = plan(in, 2, new Dd1380Batch.Limits());
        in.remove(0);
        in.add(new Casualty());
        assertEquals(3, p.size());
        assertEquals("CASKIT-E2E-LD00000", p.cards.get(0).uid);
    }

    @Test void firstPagesCountTheIndexAndContinuationPages() {
        List<Casualty> in = cards(3);
        int[] pages = { 2, 3, 2 };
        Dd1380Batch.Plan p = Dd1380Batch.plan(in, c -> pages[in.indexOf(c)], null, new Dd1380Batch.Limits(), SNAP);
        Dd1380Batch.Part part = p.parts.get(0);
        assertEquals(1, part.indexPages);
        assertEquals(1 + 7, part.pages);
        assertEquals(2, p.firstPage(0));
        assertEquals(4, p.firstPage(1));
        assertEquals(7, p.firstPage(2));
        assertEquals(3, p.pages(1));

        Dd1380Batch.Plan big = plan(cards(1_200), 2, new Dd1380Batch.Limits());
        assertEquals(10, big.parts.get(1).indexPages, "400 rows at 43 a page");
        assertEquals(11, big.firstPage(400), "first card of part 2 after its own index");
        assertSame(big.parts.get(1), big.partOf(400));
        assertEquals(401, big.number(400));
        assertEquals(1, Dd1380Batch.indexPages(0));
        assertEquals(43, Dd1380Batch.INDEX_ROWS);
        assertEquals(1, Dd1380Batch.indexPages(43));
        assertEquals(2, Dd1380Batch.indexPages(44));
    }

    @Test void aByteBudgetSplitsIntoPartsThatFit() {
        Dd1380Batch.Limits l = new Dd1380Batch.Limits();
        l.fixedBytes = 528_000; l.bytesPerPage = 290_000; l.budget = (long) (20_000_000 * 0.9);
        Dd1380Batch.Plan p = plan(cards(500), 2, l);
        assertTrue(p.fits());
        int at = 0;
        for (Dd1380Batch.Part part : p.parts) {
            assertTrue(part.bytes <= l.budget, part.bytes + " over the budget");
            assertEquals(at, part.from);
            at = part.to;
        }
        assertEquals(500, at);
        assertEquals(18, p.parts.size(), "at most 29 cards of 2 JPEG pages in 18 MB");

        // Uneven cards: equal parts would not fit, so parts are filled in order.
        List<Casualty> in = cards(10);
        int[] pages = { 2, 2, 2, 2, 2, 2, 2, 2, 20, 20 };
        l.fixedBytes = 0; l.bytesPerPage = 100; l.budget = 2_300;
        p = Dd1380Batch.plan(in, c -> pages[in.indexOf(c)], null, l, SNAP);
        assertTrue(p.fits());
        for (Dd1380Batch.Part part : p.parts) assertTrue(part.bytes <= l.budget);

        // One card larger than the budget gets a part of its own and the plan says it does not fit.
        pages[9] = 40;
        p = Dd1380Batch.plan(in, c -> pages[in.indexOf(c)], null, l, SNAP);
        assertFalse(p.fits());
        Dd1380Batch.Part last = p.parts.get(p.parts.size() - 1);
        assertEquals(1, last.cards());
        assertEquals(9, last.from);
    }

    @Test void namesHoldNoNameOrRosterAndDoNotCollide() {
        List<Casualty> in = new ArrayList<>();
        for (int i = 0; i < 10_000; i++) {
            Casualty c = new Casualty();
            c.uid = String.format("CASKIT-%05d-abcd", i); // all share the last 4
            c.name = "DOE, JOHN"; c.rosterId = "JD1234";
            in.add(c);
        }
        Dd1380Batch.Plan p = plan(in, 3, new Dd1380Batch.Limits());
        assertEquals(5, p.width());
        Set<String> names = new HashSet<>();
        for (int i = 0; i < p.size(); i++)
            for (int k = 0; k < p.pages(i); k++) {
                String e = Dd1380Batch.entryName(p, i, k, "png");
                assertTrue(names.add(e), "unique: " + e);
                assertFalse(e.contains("DOE") || e.contains("JD1234"), e);
            }
        assertEquals("00001-DD1380-CAS-ABCD-front.png", Dd1380Batch.entryName(p, 0, 0, "png"));
        assertEquals("10000-DD1380-CAS-ABCD-cont1.png", Dd1380Batch.entryName(p, 9_999, 2, "png"));

        assertEquals("DD1380-BATCH-10000-20261213-132824Z", Dd1380Batch.baseName(p));
        assertEquals("DD1380-BATCH-10000-20261213-132824Z-part3of20.pdf", Dd1380Batch.fileName(p, "", p.parts.get(2), "pdf"));
        Dd1380Batch.Plan one = plan(cards(7), 2, new Dd1380Batch.Limits());
        assertEquals("DD1380-BATCH-7-20261213-132824Z.zip", Dd1380Batch.fileName(one, "", one.parts.get(0), "zip"));

        assertEquals("", Dd1380Batch.freeSuffix(Arrays.asList("DD1380-CAS-ABCD-20261213-132824Z.pdf", "DD1380-BATCH-70-20261213-132824Z.pdf"), one));
        assertEquals("-2", Dd1380Batch.freeSuffix(Arrays.asList("DD1380-BATCH-7-20261213-132824Z.zip"), one));
        assertEquals("-2", Dd1380Batch.freeSuffix(Arrays.asList("DD1380-BATCH-7-20261213-132824Z-part1of2.pdf.partial"), one));
        assertEquals("-3", Dd1380Batch.freeSuffix(Arrays.asList("DD1380-BATCH-7-20261213-132824Z.pdf",
                "DD1380-BATCH-7-20261213-132824Z-2.pdf"), one));
        assertEquals("CDEF", Dd1380Batch.uidTail("CASKIT-ab-cd-ef"));
    }

    static Casualty quoted() {
        Casualty c = Dd1380Test.typical();
        c.name = "林小明, \"阿明\"";
        c.unit = "1st PLT\nB Co";
        c.incident = "=HYPERLINK(\"x\")";
        c.status = Tccc.Status.EVAC_REQUESTED;
        return c;
    }

    @Test void theCsvIsUtf8WithBomCrlfAndQuoting() {
        List<Casualty> in = new ArrayList<>(Arrays.asList(quoted(), Dd1380Test.typical()));
        in.get(1).uid = "CASKIT-11111111-2222-3333-4444-55555555ef01";
        Dd1380Batch.Plan p = Dd1380Batch.plan(in, c -> c == in.get(0) ? 3 : 2, c -> c == in.get(1), new Dd1380Batch.Limits(), SNAP);
        String csv = Dd1380Batch.csv(p, p.parts.get(0), Dd1380Test.opts(), null);
        assertTrue(csv.startsWith("\uFEFFNo.,Label,Name,Unit,Incident,EVAC,Status,Time of injury,Battle Roster #,UID,Pages,Newer version\r\n"), csv);
        String[] rows = csv.substring(1).split("\r\n", -1);
        assertEquals(4, rows.length, "heading, 2 rows, then the end");
        assertEquals("", rows[3]);
        assertTrue(rows[1].startsWith("1,JD1234,\"林小明, \"\"阿明\"\"\",\"1st PLT\nB Co\",\"'=HYPERLINK(\"\"x\"\")\",URGENT,EVAC requested,13-DEC-26 1128Z,JD1234,"), rows[1]);
        assertTrue(rows[1].endsWith(",2-4,"), rows[1]);
        assertTrue(rows[2].endsWith(",5-6,newer"), rows[2]);
        assertEquals(csv, new String(csv.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8), "Chinese text round trip");

        Dd1380.Options zh = Dd1380Test.opts();
        zh.lang = Dd1380Text.ZH_TW;
        String z = Dd1380Batch.csv(p, p.parts.get(0), zh, "jpg");
        assertTrue(z.startsWith("\uFEFF編號,卡片代號,姓名,單位,事故,後送順序,狀態,受傷時間,戰鬥名冊編號,UID,檔案,較新版外掛套件\r\n"), z);
        assertTrue(z.contains(",緊急,已請求後送,2026-12-13 19:28,"), z);
        assertTrue(z.contains(",1-DD1380-CAS-ABCD-front.jpg 1-DD1380-CAS-ABCD-back.jpg 1-DD1380-CAS-ABCD-cont1.jpg,"), z);
        assertTrue(z.endsWith(",2-DD1380-CAS-EF01-front.jpg 2-DD1380-CAS-EF01-back.jpg,較新版\r\n"), z);
        assertEquals("-1", Dd1380Batch.cell("-1").substring(1), "a leading minus is guarded too");
        assertEquals("plain", Dd1380Batch.cell("plain"));
    }

    @Test void batchFormsNeverTakeATypedLast4() {
        Dd1380.Options base = Dd1380Test.opts();
        base.last4 = "9999";
        Casualty mine = Dd1380Test.typical();
        mine.firstResponder = " medic-1 ";
        Casualty theirs = Dd1380Test.typical();
        theirs.firstResponder = "OTHER";
        theirs.rosterId = "no rule";

        Dd1380.Form f = Dd1380.of(mine, Dd1380Batch.options(base, mine, "MEDIC-1", "4321", false));
        assertEquals("1234", f.last4, "from the Battle Roster #");
        assertEquals("4321", f.responderLast4);
        Dd1380.Form g = Dd1380.of(theirs, Dd1380Batch.options(base, theirs, "MEDIC-1", "4321", true));
        assertEquals("", g.last4, "blank, for a hand entry");
        assertEquals("", g.responderLast4);
        assertTrue(g.footer.contains("newer plugin version"), g.footer);
        assertEquals("", Dd1380.of(mine, Dd1380Batch.options(base, mine, "", "4321", false)).responderLast4, "no callsign, no match");
    }

    /** Pass 1 for 10,000 cards with the real layout: time on this JVM, and only the page counts kept. */
    @Test void passOneFor10000CardsIsQuickAndKeepsLittle() {
        List<Casualty> in = new ArrayList<>();
        for (int i = 0; i < 10_000; i++) {
            Casualty c = i % 5 == 0 ? Dd1380SheetTest.full() : Dd1380Test.typical();
            c.uid = String.format("CASKIT-E2E-LD%05d", i);
            if (i % 5 == 2) c.notes = Dd1380SheetTest.full().notes;
            in.add(c);
        }
        Dd1380.Options o = Dd1380Test.opts();
        Dd1380SheetTest.AwtPainter metrics = new Dd1380SheetTest.AwtPainter(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics());
        long before = used();
        long t0 = System.nanoTime();
        Dd1380Batch.Plan p = Dd1380Batch.plan(in, c -> new Dd1380Sheet(Dd1380.of(c, o), metrics).pageCount(), null, new Dd1380Batch.Limits(), SNAP);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        long kept = used() - before;
        System.out.println("pass 1, 10,000 cards: " + ms + " ms, kept about " + kept / 1024 + " KB");
        assertEquals(20, p.parts.size());
        int cont = 0;
        for (int i = 0; i < p.size(); i++) if (p.pages(i) > 2) cont++;
        assertTrue(cont >= 2_000, "the heavy cards have continuation pages: " + cont);
        assertTrue(ms < 120_000, ms + " ms");
        assertTrue(kept < 8L * 1024 * 1024, "page counts and a list, not forms: " + kept);
        assertNotNull(p.cards);
    }

    static long used() {
        Runtime r = Runtime.getRuntime();
        for (int i = 0; i < 4; i++) { System.gc(); try { Thread.sleep(50); } catch (InterruptedException e) { break; } }
        return r.totalMemory() - r.freeMemory();
    }
}
