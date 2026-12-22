package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import com.atak.plugins.impl.AtakPluginRegistry;
import com.atakmap.android.cot.CotMapComponent;
import com.atakmap.android.dropdown.DropDownManager;
import com.atakmap.android.importexport.CotEventFactory;
import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;
import com.atakmap.coremap.cot.event.CotEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.NineLine;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.CardCot;
import io.github.vipersq.casualtykit.core.store.Draft;

/**
 * The plugin as ATAK runs it, for tests of whole flows: its screens worked by the texts on them, the
 * cards and drafts it holds, and what other devices send, given to ATAK as received events.
 *
 * <p>The running plugin's classes are not those of the test (see {@link InPlugin}), so its state is
 * read as text and parsed here. Everything a test makes has {@link #PREFIX} or {@link #TITLE}.
 */
final class Live {
    static final String PREFIX = "CASKIT-TEST-", TITLE = "TEST-9L-";

    interface Change { void on(Casualty c); }
    interface Match { boolean ok(TextView v); }

    private Live() {}

    // ------------------------------------------------------------------ before and after a test

    static void begin() throws Exception {
        InAtak.start();
        Context atak = InAtak.instrumentation().getTargetContext();
        assertTrue("only for an emulator", android.os.Build.HARDWARE.matches("ranchu|goldfish"));
        // Sending is a part of what is tested, and ATAK's mesh would carry it to every device around.
        assertEquals("turn on airplane mode: these tests send cards and requests", 1,
                Settings.Global.getInt(atak.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0));
        InAtak.waitFor("the stored cards", 60, () -> (Boolean) call(repo(), "loaded"));
        end();
    }

    /** Closes what is open and removes what the tests made; the other cards on the device stay. */
    static void end() throws Exception {
        for (int i = 0; i < 4 && InAtak.onUi(Live::cancelDialog); i++) Thread.sleep(300);
        closePane();
        final Object repo = repo();
        InAtak.onUi(() -> {
            for (Object d : (List<?>) call(repo, "drafts")) {
                String uid = (String) get(d, "uid");
                if (uid.startsWith(PREFIX)) call(repo, "dropDraft", uid);
            }
            call(repo, "deletePrefix", PREFIX);
            for (MapItem mi : requestMarkers()) if (mi.getTitle() != null && mi.getTitle().startsWith(TITLE)) mi.removeFromGroup();
            return null;
        });
        InAtak.waitFor("the test cards are gone", 10, () -> InAtak.onUi(() -> {
            for (MapItem mi : MapView.getMapView().getRootGroup().deepFindItems("type", CotCodec.TYPE_CASUALTY))
                if (mi.getUID().startsWith(PREFIX)) return false;
            return true;
        }));
    }

    /** Presses Cancel, or whatever the dialog on top has in its place. */
    private static boolean cancelDialog() throws Exception {
        for (View w : InAtak.windows()) {
            View no = w.findViewById(android.R.id.button2);
            if (no != null && no.isShown()) return no.performClick();
        }
        return false;
    }

    static void closePane() throws Exception {
        final Object plugin = plugin();
        InAtak.onUi(() -> { DropDownManager.getInstance().closeAllDropDowns(); return null; });
        InAtak.waitFor("the pane is closed", 10, () -> {
            View root = (View) get(plugin, "root");
            return root == null || !root.isAttachedToWindow();
        });
    }

    // ------------------------------------------------------------------ the running plugin

    private static Object repo() throws Exception { return get(plugin(), "repo"); }

    private static Object plugin() throws Exception {
        for (Field f : AtakPluginRegistry.class.getDeclaredFields()) {
            if (!Map.class.isAssignableFrom(f.getType())) continue;
            f.setAccessible(true);
            Map<?, ?> all = (Map<?, ?>) f.get(AtakPluginRegistry.get());
            if (all == null) continue;
            for (Object o : all.values())
                if (o != null && o.getClass().getName().equals(CasualtyKitPlugin.class.getName())) return o;
        }
        throw new AssertionError("ATAK's plugin list does not give the running plugin");
    }

    private static Object get(Object o, String field) throws Exception {
        Field f = o.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return f.get(o);
    }

    private static Object call(Object o, String method, Object... args) throws Exception {
        for (Method m : o.getClass().getDeclaredMethods())
            if (m.getName().equals(method) && m.getParameterTypes().length == args.length) {
                m.setAccessible(true);
                return m.invoke(o, args);
            }
        throw new NoSuchMethodException(method);
    }

    /** The card as the plugin holds it now, withdrawn or not; null when it holds none. */
    static Card card(String uid) throws Exception {
        Object repo = repo(), card = call(repo, "snapshot", uid);
        Class<?> codec = repo.getClass().getClassLoader().loadClass(CardCot.class.getName());
        String xml = (String) codec.getMethod("toCot", card.getClass(), long.class, long.class).invoke(null, card, 0L, 0L);
        Card c = xml == null ? null : CardCot.fromCot(xml);
        return c == null || c.versionVector().isEmpty() ? null : c;
    }

    static Casualty casualty(String uid) throws Exception { return CardBridge.project(card(uid)); }

    /** The event of the card in the database, which is written off the UI thread. */
    static Card stored(String uid) throws Exception {
        String xml = (String) call(get(repo(), "storage"), "event", uid);
        return xml == null ? null : CardCot.fromCot(xml);
    }

    static Draft draft(String uid) throws Exception { return copy(call(repo(), "draft", uid)); }

    static List<Draft> drafts() throws Exception {
        List<Draft> out = new ArrayList<>();
        for (Object d : (List<?>) call(repo(), "drafts")) out.add(copy(d));
        return out;
    }

    /** The drafts in the database. */
    static List<Draft> storedDrafts() throws Exception {
        List<Draft> out = new ArrayList<>();
        for (Object d : (List<?>) call(get(repo(), "storage"), "drafts")) out.add(copy(d));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Draft copy(Object d) throws Exception {
        return d == null ? null : new Draft((String) get(d, "uid"), (String) get(d, "base"), (String) get(d, "form"),
                (Map<String, String>) get(d, "picks"), (Boolean) get(d, "isNew"), (Long) get(d, "created"), (Long) get(d, "updated"));
    }

    static void forget(final String uid) throws Exception {
        final Object repo = repo();
        InAtak.onUi(() -> { call(repo, "dropDraft", uid); call(repo, "delete", uid); return null; });
    }

    // ------------------------------------------------------------------ other devices

    /** A card another device made, received here. */
    static void newCard(String uid, String roster, Change more) throws Exception {
        Casualty c = new Casualty();
        c.uid = uid;
        c.rosterId = roster;
        c.name = "TESTNAME";
        c.unit = "OLD-UNIT";
        c.lat = 0.5; c.lon = 0.5; // at sea
        // Given, as each device shows its own default for a card without one.
        c.nationality = Tccc.Nationality.NONUS_CIVILIAN;
        c.timeOfInjury = System.currentTimeMillis() - 600000;
        if (more != null) more.on(c);
        Card card = new Card(uid);
        CardBridge.applyEdit(card, new Card(uid), c, "TEST-DEVICE-A", "MEDIC-A", System.currentTimeMillis());
        receive(card);
        assertNotNull(card(uid));
    }

    /** {@code base} as another device has it after an edit there, not received here yet. */
    static Card edited(Card base, String device, String callsign, Change change) {
        Card card = base.copy();
        Casualty c = CardBridge.project(card);
        change.on(c);
        CardBridge.applyEdit(card, base, c, device, callsign, System.currentTimeMillis());
        return card;
    }

    /** Received from the team, and taken in by the plugin. */
    static void receive(final Card card) throws Exception {
        receive(CardCot.toCot(card, System.currentTimeMillis(), Repo.STALE_MS));
        InAtak.waitFor("the plugin took in " + card.uid, 20, () -> {
            Card now = card(card.uid);
            return now != null && Card.merge(now, card).canonical().equals(now.canonical());
        });
    }

    static void receive(String xml) {
        CotEvent ev = CotEvent.parse(xml);
        assertNotNull(ev);
        CotMapComponent.getInternalDispatcher().dispatch(ev);
    }

    // ------------------------------------------------------------------ 9-line requests on the map

    private static List<MapItem> requestMarkers() {
        return MapView.getMapView().getRootGroup().deepFindItems("type", CotCodec.TYPE_NINE_LINE);
    }

    /** The request with this title as ATAK would send it; null when it is not on the map. */
    static NineLine request(final String title) throws Exception {
        return InAtak.onUi(() -> {
            for (MapItem mi : requestMarkers()) {
                CotEvent ev = title.equals(mi.getTitle()) ? CotEventFactory.createCotEvent(mi) : null;
                if (ev != null) return CotCodec.nineLineFromCot(ev.toString());
            }
            return null;
        });
    }

    // ------------------------------------------------------------------ the screens

    static void open(String uid) { open(CasualtyMenu.OPEN, uid); }

    /** Opens the pane as the marker's radial menu does. */
    static void open(String action, String uid) {
        AtakBroadcast.getInstance().sendBroadcast(new Intent(action).putExtra("uid", uid));
    }

    /** Opens the card and waits until its form is there. The pane is closed first, so an earlier form is not taken for it. */
    static void openCard(String uid, String roster) throws Exception {
        closePane();
        open(uid);
        waitText(InAtak.texts(R.string.tccc_card, roster));
    }

    static TextView find(Class<? extends TextView> type, Match m) throws Exception {
        for (View w : InAtak.windows()) {
            TextView v = in(w, type, m);
            if (v != null) return v;
        }
        return null;
    }

    private static TextView in(View v, Class<? extends TextView> type, Match m) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (type.isInstance(v) && m.ok((TextView) v)) return (TextView) v;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                TextView t = in(((ViewGroup) v).getChildAt(i), type, m);
                if (t != null) return t;
            }
        return null;
    }

    static List<TextView> all(Class<? extends TextView> type) throws Exception {
        final List<TextView> out = new ArrayList<>();
        find(type, v -> { out.add(v); return false; });
        return out;
    }

    static Match is(final String... texts) {
        return v -> { for (String t : texts) if (t.contentEquals(v.getText())) return true; return false; };
    }

    static Match has(final String... parts) {
        return v -> { for (String t : parts) if (v.getText().toString().contains(t)) return true; return false; };
    }

    /** The longest piece of a text with values in it, in each language, for a text whose values are not known. */
    static String[] part(int id) throws Exception {
        String[] out = InAtak.texts(id);
        for (int i = 0; i < out.length; i++) {
            String best = "";
            for (String p : out[i].split("%\\d\\$[sd]")) if (p.trim().length() > best.length()) best = p.trim();
            out[i] = best;
        }
        return out;
    }

    static void waitText(String... texts) throws Exception { waitFor(TextView.class, is(texts), texts[0]); }
    static void waitPart(int id) throws Exception { waitFor(TextView.class, has(part(id)), part(id)[0]); }
    static boolean shows(final Match m) throws Exception { return InAtak.onUi(() -> find(TextView.class, m) != null); }

    static void waitFor(final Class<? extends TextView> type, final Match m, String what) throws Exception {
        InAtak.waitFor("on screen: " + what, 15, () -> InAtak.onUi(() -> find(type, m) != null));
    }

    static void tap(int id) throws Exception { String[] t = InAtak.texts(id); tap(TextView.class, is(t), t[0]); }

    /** Presses the button, radio button, check box or row once it is there: the text itself, or what it is on. */
    static void tap(final Class<? extends TextView> type, final Match m, String what) throws Exception {
        InAtak.waitFor("to press: " + what, 15, () -> InAtak.onUi(() -> {
            TextView v = find(type, w -> m.ok(w) && w.isEnabled() && !(w instanceof EditText) && target(w) != null);
            if (v == null) return false;
            View on = target(v);
            if (!(on.getParent() instanceof ListView) || on.hasOnClickListeners()) { on.performClick(); return true; }
            ListView list = (ListView) on.getParent();
            int at = list.getPositionForView(on);
            return list.performItemClick(on, at, list.getItemIdAtPosition(at));
        }));
        InAtak.instrumentation().waitForIdleSync();
        Thread.sleep(200);
    }

    /** Presses the row of a casualty in the plugin's list, which may be below what is on screen. */
    static void tapRow(final String roster) throws Exception {
        final int[] at = { 0 };
        InAtak.waitFor("the row of " + roster, 30, () -> InAtak.onUi(() -> {
            TextView v = find(TextView.class, w -> w.getText().toString().startsWith(roster) && InAtak.listOf(w) != null);
            if (v != null) return target(v).performClick();
            for (View w : InAtak.windows()) {
                ListView l = list(w);
                if (l != null && l.getCount() > 0) l.setSelection(at[0]++ % l.getCount());
            }
            return false;
        }));
        InAtak.instrumentation().waitForIdleSync();
    }

    private static ListView list(View v) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof ListView) return (ListView) v;
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) {
            ListView l = list(((ViewGroup) v).getChildAt(i));
            if (l != null) return l;
        }
        return null;
    }

    /** What a tap on {@code v} goes to: the nearest view that takes one, or the row of a list; null when nothing does. */
    private static View target(View v) {
        while (true) {
            if (v.isClickable() || v.getParent() instanceof ListView) return v;
            if (!(v.getParent() instanceof View)) return null;
            v = (View) v.getParent();
        }
    }

    /** Opens the list of a button that shows "label: value", and takes one of its texts. */
    static void pick(int label, int array, int index) throws Exception {
        tap(Button.class, has(InAtak.texts(label)), InAtak.texts(label)[0]);
        pick(InAtak.item(array, index));
    }

    static void pickPrecedence(Tccc.Precedence p) throws Exception {
        tap(Button.class, has(InAtak.texts(R.string.label_precedence)), "precedence");
        String[] name = InAtak.item(R.array.precedence_labels, p.ordinal());
        pick(p.letter + "  " + name[0], p.letter + "  " + name[1]);
    }

    /** Takes one of the texts of the list dialog on show. */
    static void pick(final String... item) throws Exception {
        tap(TextView.class, v -> is(item).ok(v) && v.getParent() instanceof ListView, item[0]);
    }

    private static EditText field(int hint) throws Exception {
        final String[] hints = InAtak.texts(hint);
        return (EditText) find(EditText.class, v -> v.getHint() != null
                && (hints[0].contentEquals(v.getHint()) || hints[1].contentEquals(v.getHint())));
    }

    static void type(final int hint, final String text) throws Exception {
        InAtak.waitFor("the field " + InAtak.texts(hint)[0], 15, () -> InAtak.onUi(() -> field(hint) != null));
        InAtak.onUi(() -> { field(hint).setText(text); return null; });
    }

    static String typed(final int hint) throws Exception { return InAtak.onUi(() -> field(hint).getText().toString()); }

    /** The message of the dialog on top. */
    static String message() throws Exception {
        return InAtak.onUi(() -> {
            for (View w : InAtak.windows()) {
                TextView t = w.findViewById(android.R.id.message);
                if (t != null && t.isShown()) return t.getText().toString();
            }
            return "";
        });
    }

    /** A button of the pane or of a dialog that holds {@code text}, such as a value of a conflict. */
    static void choose(String text) throws Exception { tap(Button.class, has(text), text); }
}
