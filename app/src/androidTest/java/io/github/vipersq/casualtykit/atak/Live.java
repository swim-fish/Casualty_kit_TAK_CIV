package io.github.vipersq.casualtykit.atak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.NumberPicker;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.github.vipersq.casualtykit.core.BodyMap;
import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.NineLine;
import io.github.vipersq.casualtykit.core.Photo;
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

    /** Of the card a test makes with the form of a new casualty. */
    static final String NEW_ROSTER = "TSTNEW1", NEW_NAME = "TEST, NEW";

    static void begin() throws Exception {
        InAtak.start();
        Context atak = InAtak.instrumentation().getTargetContext();
        assertTrue("only for an emulator", android.os.Build.HARDWARE.matches("ranchu|goldfish"));
        // Sending is a part of what is tested, and ATAK's mesh would carry it to every device around.
        assertEquals("turn on airplane mode: these tests send cards and requests", 1,
                Settings.Global.getInt(atak.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0));
        InAtak.waitFor("the stored cards", 60, () -> (Boolean) call(repo(), "loaded"));
        end();
        listen();
    }

    /** Closes what is open and removes what the tests made; the other cards on the device stay. */
    static void end() throws Exception {
        for (int i = 0; i < 4 && InAtak.onUi(Live::cancelDialog); i++) Thread.sleep(300);
        closePane();
        final Object repo = repo();
        InAtak.onUi(() -> {
            for (Object d : (List<?>) call(repo, "drafts")) {
                String uid = (String) get(d, "uid");
                // A card made on the screen has a uid of its own; one is left when a run is cut short.
                if (uid.startsWith(PREFIX) || (Boolean) get(d, "isNew") && madeHere(call(d, "casualty"))) call(repo, "dropDraft", uid);
            }
            call(repo, "deletePrefix", PREFIX);
            for (Object c : new ArrayList<>((List<?>) call(get(repo, "store"), "sorted")))
                if (madeHere(c)) call(repo, "delete", get(c, "uid"));
            for (MapItem mi : requestMarkers()) if (mi.getTitle() != null && mi.getTitle().startsWith(TITLE)) mi.removeFromGroup();
            return null;
        });
        InAtak.waitFor("the test cards are gone", 10, () -> InAtak.onUi(() -> {
            for (MapItem mi : MapView.getMapView().getRootGroup().deepFindItems("type", CotCodec.TYPE_CASUALTY))
                if (mi.getUID().startsWith(PREFIX)) return false;
            return true;
        }));
    }

    /** Whether a test made this casualty on the screen. */
    private static boolean madeHere(Object casualty) throws Exception {
        Object roster = get(casualty, "rosterId"), name = get(casualty, "name");
        return NEW_ROSTER.equals(roster) && NEW_NAME.equals(name) || "".equals(roster) && "TEST NEW CARD".equals(name);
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

    /** The uid of the card on the form that is open, saved or not. */
    static String openUid() throws Exception { return (String) get(get(get(get(plugin(), "ui"), "editing"), "c"), "uid"); }

    // ------------------------------------------------------------------ photos

    /** A photo of the picture in {@code in}, for the open form of {@code uid}. */
    static Photo addPhoto(String uid, java.io.File in) throws Exception {
        Object p = call(repo(), "addPhoto", uid, in, System.currentTimeMillis());
        return new Photo((Long) get(p, "time"), (String) get(p, "sha"), (Long) get(p, "size"), (Integer) get(p, "width"), (Integer) get(p, "height"), "");
    }

    static void releasePhotos(String uid) throws Exception { call(repo(), "releasePhotos", uid); }
    static boolean hasPhoto(String sha) throws Exception { return (Boolean) call(repo(), "hasPhoto", sha); }

    /** Whether the file is still there once everything asked of the storage thread is done. */
    static boolean keepsPhoto(String sha) throws Exception {
        java.util.concurrent.ExecutorService io = (java.util.concurrent.ExecutorService) get(repo(), "ioExecutor");
        io.submit(() -> { }).get(20, java.util.concurrent.TimeUnit.SECONDS);
        // Deletions let others in between.
        InAtak.waitFor("the photos are deleted", 60, () -> !deletingPhotos());
        io.submit(() -> { }).get(20, java.util.concurrent.TimeUnit.SECONDS);
        return hasPhoto(sha);
    }

    static boolean deletingPhotos() throws Exception { return (Boolean) call(get(repo(), "photos"), "deleting"); }

    /** Cards of another device with made-up photo files of {@code size} bytes, {@code each} on a card; returns the hashes by card. */
    static Map<String, List<String>> bulk(String prefix, int photos, int each, int size) throws Exception {
        java.util.Random random = new java.util.Random();
        Map<String, List<String>> out = new java.util.LinkedHashMap<>();
        // Makes the folder.
        call(repo(), "newPhotoTemp");
        byte[] file = new byte[size];
        for (int n = 0; n < photos; ) {
            final List<Photo> of = new ArrayList<>();
            List<String> shas = new ArrayList<>();
            for (int i = 0; i < each && n < photos; i++, n++) {
                random.nextBytes(file);
                String sha = String.format("%016x%016x%016x%016x", random.nextLong(), random.nextLong(), random.nextLong(), random.nextLong());
                try (java.io.OutputStream os = new java.io.FileOutputStream(photoFolder(sha + ".jpg"))) { os.write(file); }
                of.add(new Photo(System.currentTimeMillis(), sha, size, 1600, 1200, ""));
                shas.add(sha);
            }
            newCard(prefix + n, "TB" + n, c -> c.photos.addAll(of));
            out.put(prefix + n, shas);
        }
        photosTake(-1);
        return out;
    }

    /** While it is set, no camera or picker opens: ATAK waits for {@link #cameraGives} or {@link #pickerGives}. */
    static List<android.app.Instrumentation.ActivityMonitor> noCamera() throws Exception {
        List<android.app.Instrumentation.ActivityMonitor> out = new ArrayList<>();
        android.content.IntentFilter pick = new android.content.IntentFilter(Intent.ACTION_GET_CONTENT, "image/*");
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        for (android.content.IntentFilter f : new android.content.IntentFilter[] { new android.content.IntentFilter(android.provider.MediaStore.ACTION_IMAGE_CAPTURE), pick })
            out.add(InAtak.instrumentation().addMonitor(f, null, true));
        return out;
    }

    private static Object taker() throws Exception { return get(get(plugin(), "ui"), "taker"); }
    static boolean asked() throws Exception { return get(taker(), "pending") != null; }
    static int askedCode() throws Exception { return (Integer) get(get(taker(), "pending"), "code"); }

    /** The camera wrote {@code picture} where it was asked to; null when the user went back without one. */
    static void cameraGives(byte[] picture) throws Exception {
        InAtak.waitFor("the camera was asked for", 10, Live::asked);
        Object job = get(taker(), "pending");
        if (picture != null) try (java.io.OutputStream os = new java.io.FileOutputStream((java.io.File) get(job, "in"))) { os.write(picture); }
        finished((Integer) get(job, "code"), picture != null, null);
    }

    static void pickerGives(java.io.File picture) throws Exception {
        InAtak.waitFor("the picker was asked for", 10, Live::asked);
        finished(askedCode(), true, new Intent().setData(android.net.Uri.fromFile(picture)));
    }

    /** As ATAK tells its tools that an app they started is done. */
    static void finished(int code, boolean ok, Intent data) {
        AtakBroadcast.getInstance().sendBroadcast(new Intent(com.atakmap.app.ATAKActivity.ACTIVITY_FINISHED)
                .putExtra("requestCode", code).putExtra("resultCode", ok ? android.app.Activity.RESULT_OK : android.app.Activity.RESULT_CANCELED).putExtra("data", data));
    }

    /** How many images of photos the pane holds. */
    static int photoImages() throws Exception {
        Object photos = get(get(plugin(), "ui"), "photos");
        return photos == null ? 0 : ((Map<?, ?>) get(get(photos, "tiles"), "images")).size() + ((Map<?, ?>) get(get(photos, "large"), "images")).size();
    }

    /** The reminder before the first photo: whether it was shown, and its setting. */
    static void reminder(boolean on, boolean seen) {
        android.content.SharedPreferences p = android.preference.PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
        p.edit().putString("casualtykit.photo_reminder", on ? "first" : "off").commit();
        // The plugin follows a change of the setting by forgetting that it was seen.
        InAtak.instrumentation().waitForIdleSync();
        p.edit().putBoolean("casualtykit_device.photo_reminder_seen", seen).commit();
    }

    /** A time as the pane writes it. */
    static String shownTime(final long t) throws Exception { return (String) call(get(plugin(), "ui"), "shownTime", t); }

    static boolean canPress(int id) throws Exception {
        final String[] t = InAtak.texts(id);
        return InAtak.onUi(() -> { TextView v = find(Button.class, is(t)); return v != null && v.isEnabled(); });
    }

    static void photosKnown(boolean yes) throws Exception {
        Object repo = repo();
        Field f = repo.getClass().getDeclaredField("photosKnown");
        f.setAccessible(true);
        f.set(repo, yes);
    }

    static void deleteIncident(final String incident) throws Exception {
        final Object repo = repo();
        InAtak.onUi(() -> call(repo, "deleteIncident", incident));
    }

    static void deletePrefix(final String prefix) throws Exception {
        final Object repo = repo();
        InAtak.onUi(() -> call(repo, "deletePrefix", prefix));
    }

    /** The full removal of Settings, of whatever is on the device. The plugin keeps cards in files until {@link #restart}. */
    static void removeEverything() throws Exception {
        final Object repo = repo();
        InAtak.onUi(() -> call(repo, "removeEverything", (Object) null));
    }

    /** Sends as the pane does once contacts were picked. */
    static void sendPhotos(String uid, List<String> shas, String... to) throws Exception {
        Object transfer = get(repo(), "transfer");
        call(transfer, "send", uid, "TEST", shas, to);
    }

    /** A made-up package among those being sent. */
    static java.io.File packedPhotos(String name) throws Exception {
        java.io.File f = new java.io.File(photoFolder("outgoing"), name);
        assertTrue(f.getParentFile().isDirectory() || f.getParentFile().mkdirs());
        try (java.io.OutputStream os = new java.io.FileOutputStream(f)) { os.write(1); }
        return f;
    }

    /** What the plugin gives ATAK to hear how the sending goes. */
    static com.atakmap.comms.missionpackage.MPSendListener sending(java.io.File zip, String id, int photos, String label, String... to) throws Exception {
        Object transfer = get(repo(), "transfer");
        Class<?> delivery = Class.forName(io.github.vipersq.casualtykit.core.PhotoDelivery.class.getName(), true, transfer.getClass().getClassLoader());
        Object of = delivery.getConstructor(String.class, int.class, java.util.Collection.class, long.class).newInstance(id, photos, java.util.Arrays.asList(to), android.os.SystemClock.elapsedRealtime());
        for (Class<?> c : transfer.getClass().getDeclaredClasses()) if (c.getSimpleName().equals("Progress")) {
            java.lang.reflect.Constructor<?> k = c.getDeclaredConstructor(transfer.getClass(), java.io.File.class, String.class, delivery);
            k.setAccessible(true);
            return (com.atakmap.comms.missionpackage.MPSendListener) k.newInstance(transfer, zip, label, of);
        }
        throw new NoSuchFieldException("Progress");
    }

    /** A file that cannot be read for want of memory while {@code during} is there. */
    static java.io.File noMemory(java.io.File f, final java.io.File during) {
        return new java.io.File(f.getPath()) {
            @Override public String getPath() {
                if (during.exists()) throw new OutOfMemoryError("made up");
                return super.getPath();
            }
        };
    }

    /** A list that cannot be gone through for want of memory while {@code during} is there, or a file in it when it is a folder. */
    static List<String> noMemory(List<String> of, final java.io.File during) {
        return new ArrayList<String>(of) {
            @Override public java.util.Iterator<String> iterator() {
                String[] in = during.list();
                if (during.isFile() || in != null && in.length > 0) throw new OutOfMemoryError("made up");
                return super.iterator();
            }
        };
    }

    /** Hands files to the plugin as those of a received package; returns what became of them. */
    static Object takeIn(String card, java.io.File... files) throws Exception {
        final java.util.concurrent.BlockingQueue<Object> out = new java.util.concurrent.LinkedBlockingQueue<>();
        Class<?> then = Class.forName(Repo.class.getName() + "$Taken", false, repo().getClass().getClassLoader());
        Object heard = java.lang.reflect.Proxy.newProxyInstance(then.getClassLoader(), new Class<?>[] { then }, (p, m, a) -> { if (m.getName().equals("done")) out.add(a[0]); return null; });
        call(repo(), "takeInPhotos", card, java.util.Arrays.asList(files), heard);
        Object t = out.poll(10, java.util.concurrent.TimeUnit.SECONDS);
        assertNotNull("the storage thread answered", t);
        return t;
    }

    static int count(Object taken, String what) throws Exception { return (Integer) get(taken, what); }

    /** Makes the plugin believe its photos take this much; counted anew with -1. */
    static void photosTake(long bytes) throws Exception {
        Object store = get(repo(), "photos");
        Field f = store.getClass().getDeclaredField("used");
        f.setAccessible(true);
        f.set(store, bytes);
        if (bytes < 0) call(repo(), "photoStats");
    }

    static java.io.File photoFolder(String name) throws Exception { return new java.io.File((java.io.File) get(get(repo(), "photos"), "dir"), name); }

    /** The files in a folder of the photo store. */
    static List<String> inPhotoFolder(String name) throws Exception {
        String[] in = photoFolder(name).list();
        return in == null ? new ArrayList<String>() : java.util.Arrays.asList(in);
    }

    /** Every stored card with the hash of its event, once what was asked of the storage thread is done. */
    @SuppressWarnings("unchecked")
    static List<String> storedHashes() throws Exception {
        keepsPhoto(String.format("%064x", 0));
        return (List<String>) call(repo(), "storedHashes");
    }

    /** Bytes the plugin counts its photos as. */
    static long photosUsed() throws Exception { return (Long) call(repo(), "photosUsed"); }

    // ------------------------------------------------------------------ the settings

    /** The texts of the pane from the top down, a column at a time. */
    static List<String> paneTexts() throws Exception {
        final View root = (View) get(plugin(), "root");
        return InAtak.onUi(() -> { List<String> out = new ArrayList<>(); texts(root, out); return out; });
    }

    private static void texts(View v, List<String> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof TextView) out.add(((TextView) v).getText().toString());
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) texts(((ViewGroup) v).getChildAt(i), out);
    }

    /** Where the screen beside or over the list is scrolled to. */
    static int scrolled() throws Exception { final Object ui = get(plugin(), "ui"); return InAtak.onUi(() -> (Integer) call(ui, "detailScrollY")); }

    static int scrollTo(final int y) throws Exception {
        final ViewGroup host = (ViewGroup) get(get(plugin(), "ui"), "detailHost");
        InAtak.onUi(() -> { host.getChildAt(0).scrollTo(0, y); return null; });
        return scrolled();
    }

    static void dropSummaries() throws Exception { call(repo(), "dropSummaries"); }

    /** The draft as an object of the running plugin. */
    private static Object theirs(Draft d) throws Exception {
        return repo().getClass().getClassLoader().loadClass(Draft.class.getName())
                .getConstructor(String.class, String.class, String.class, Map.class, boolean.class, long.class, long.class)
                .newInstance(d.uid, d.base, d.form, d.picks, d.isNew, d.created, d.updated);
    }

    static void keepDraft(Draft d) throws Exception { call(repo(), "keepDraft", theirs(d)); }
    static void dropDraft(String uid) throws Exception { call(repo(), "dropDraft", uid); }

    /** Straight into the database, also what cannot be read. */
    static void storeDraft(Draft d) throws Exception { call(get(repo(), "storage"), "putDraft", theirs(d)); }
    static void removeStoredDraft(String uid) throws Exception { call(get(repo(), "storage"), "removeDraft", uid); }

    /** Stops the plugin and starts it again, and waits for its cards. */
    static void restart() throws Exception {
        assertTrue(InAtak.onUi(() -> AtakPluginRegistry.get().unloadPlugin(InAtak.PLUGIN)));
        assertTrue(InAtak.onUi(() -> AtakPluginRegistry.get().loadPlugin(InAtak.PLUGIN)));
        InAtak.waitFor("the stored cards", 60, () -> (Boolean) call(repo(), "loaded"));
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

    /** Shows the last rows of the plugin's list. On the UI thread. */
    static void toTheEnd() throws Exception {
        for (View w : InAtak.windows()) {
            ListView l = list(w);
            if (l != null && l.getCount() > 0) l.setSelection(l.getCount() - 1);
        }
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
        // A long list has only the rows that fit; the others are brought in first.
        InAtak.waitFor("in a list: " + item[0], 15, () -> InAtak.onUi(() -> {
            for (View w : InAtak.windows()) {
                ListView l = list(w);
                for (int i = 0; l != null && l.getAdapter() != null && i < l.getCount(); i++)
                    if (Arrays.asList(item).contains(String.valueOf(l.getItemAtPosition(i)))) {
                        if (i < l.getFirstVisiblePosition() || i > l.getLastVisiblePosition()) l.setSelection(i);
                        return true;
                    }
            }
            return false;
        }));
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

    /** The form of a new casualty, from the list. Its uid does not have the prefix: give it to {@link #forget}. */
    static String newForm() throws Exception {
        closePane();
        open("");
        tap(R.string.add_at_map_centre);
        waitText(InAtak.texts(R.string.new_casualty));
        return openUid();
    }

    /** A picker's button shows this choice. */
    static void waitPicked(int label, String[] item) throws Exception {
        String[] l = InAtak.texts(label);
        waitText(InAtak.texts(R.string.picker_value, l[0], item[0])[0], InAtak.texts(R.string.picker_value, l[1], item[1])[1]);
    }

    /** A text of the plugin whose values are texts of it too, each in its own language. */
    static String[] both(int id, String[]... values) throws Exception {
        Object[] en = new Object[values.length], zh = new Object[values.length];
        for (int i = 0; i < values.length; i++) { en[i] = values[i][0]; zh[i] = values[i][1]; }
        return new String[] { InAtak.texts(id, en)[0], InAtak.texts(id, zh)[1] };
    }

    static String[] same(Object value) { return new String[] { String.valueOf(value), String.valueOf(value) }; }

    // ------------------------------------------------------------------ the body diagram

    /** Shows only burns on the diagram. In Chinese a mechanism's check box has the same name as this button. */
    static void burnsOnly() throws Exception {
        final String[] t = InAtak.texts(R.string.mode_burns);
        tap(Button.class, v -> is(t).ok(v) && !(v instanceof android.widget.CompoundButton), t[0]);
    }

    /**
     * A tap on the middle of a region of the diagram, or a long press there. It goes in at the top
     * of the window, as a finger's does: the screens keep the edits when a touch has passed through.
     */
    static void touch(final String view, final String region, boolean hold) throws Exception {
        final View[] window = new View[1];
        final float[] at = new float[2];
        InAtak.onUi(() -> {
            View body = null;
            for (View w : InAtak.windows()) if (body == null) { body = named(w, BodyMapView.class.getName()); window[0] = w; }
            assertNotNull("the body diagram is on screen", body);
            BodyMap.Region r = null;
            for (BodyMap.Region x : BodyMap.regions(view)) if (x.name.equals(region)) r = x;
            assertNotNull(region, r);
            float s = (Float) call(body, "scale");
            assertTrue("the diagram is laid out", s > 0);
            at[0] = (Float) call(body, "originX", BodyMap.BACK.equals(view) ? 1 : 0) + r.centre()[0] * s;
            at[1] = (Float) call(body, "originY") + r.centre()[1] * s;
            int x = Math.round(at[0]), y = Math.round(at[1]);
            body.requestRectangleOnScreen(new android.graphics.Rect(x - 40, y - 80, x + 40, y + 80), true);
            return null;
        });
        InAtak.instrumentation().waitForIdleSync();
        final long now = InAtak.onUi(() -> {
            View body = named(window[0], BodyMapView.class.getName());
            int[] b = new int[2], w = new int[2];
            body.getLocationOnScreen(b);
            window[0].getLocationOnScreen(w);
            at[0] += b[0] - w[0];
            at[1] += b[1] - w[1];
            long t = android.os.SystemClock.uptimeMillis();
            window[0].dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, at[0], at[1], 0));
            return t;
        });
        if (hold) Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout() + 400);
        InAtak.onUi(() -> window[0].dispatchTouchEvent(MotionEvent.obtain(now, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, at[0], at[1], 0)));
        InAtak.instrumentation().waitForIdleSync();
    }

    private static View named(View v, String type) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v.getClass().getName().equals(type)) return v;
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) {
            View found = named(((ViewGroup) v).getChildAt(i), type);
            if (found != null) return found;
        }
        return null;
    }

    // ------------------------------------------------------------------ the time dialog

    /** Steps the day (0), hour (1) or minute (2) wheel of the time dialog as its arrows do, and gives its new value. */
    static int step(final int wheel, final boolean up) throws Exception {
        final NumberPicker p = InAtak.onUi(() -> {
            List<NumberPicker> all = new ArrayList<>();
            wheels(InAtak.windows().get(0), all);
            assertEquals("the wheels of the time dialog", 3, all.size());
            return all.get(wheel);
        });
        final int was = InAtak.onUi(p::getValue);
        // The ids NumberPicker gives its increment and decrement buttons.
        InAtak.onUi(() -> p.getAccessibilityNodeProvider().performAction(up ? 1 : 3, android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
        InAtak.waitFor("the wheel turned", 5, () -> InAtak.onUi(p::getValue) != was);
        Thread.sleep(400);
        return InAtak.onUi(p::getValue);
    }

    private static void wheels(View v, List<NumberPicker> out) {
        if (v instanceof NumberPicker) { out.add((NumberPicker) v); return; }
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) wheels(((ViewGroup) v).getChildAt(i), out);
    }

    /** The OK button of the dialog on top can be pressed. */
    static boolean canConfirm() throws Exception {
        return InAtak.onUi(() -> InAtak.windows().get(0).findViewById(android.R.id.button1).isEnabled());
    }

    // ------------------------------------------------------------------ the focus

    interface Step { void run() throws Exception; }

    /** Whether any window of ATAK has the focus. */
    static boolean focused() throws Exception {
        return InAtak.onUi(() -> { for (View w : InAtak.windows()) if (w.hasWindowFocus()) return true; return false; });
    }

    /**
     * Runs {@code then} with the notification shade down, which takes the focus from ATAK. A notice
     * that an app does not respond may have had it before, and then has it after too.
     */
    static void withoutFocus(Step then) throws Exception {
        boolean had = focused();
        statusBar("expand-notifications");
        try {
            InAtak.waitFor("ATAK without the focus", 15, () -> !focused());
            then.run();
            assertFalse("ATAK got the focus back too early", focused());
        } finally { statusBar("collapse"); }
        if (had) InAtak.waitFor("ATAK with the focus again", 15, Live::focused);
    }

    private static void statusBar(String what) throws Exception {
        InAtak.instrumentation().getUiAutomation().executeShellCommand("cmd statusbar " + what).close();
    }

    // ------------------------------------------------------------------ short messages

    /** Toasts are drawn by the system, so they are heard as an accessibility service hears them. */
    private static final List<String> SAID = Collections.synchronizedList(new ArrayList<String>());

    /** When a toast was last heard, or waited for (uptime). */
    private static volatile long heardAt;

    private static void listen() {
        SAID.clear();
        InAtak.instrumentation().getUiAutomation().setOnAccessibilityEventListener(e -> {
            if (e.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED)
                for (CharSequence t : e.getText()) { SAID.add(String.valueOf(t)); heardAt = android.os.SystemClock.uptimeMillis(); }
        });
    }

    /** Waits until no toast is left waiting: Android drops the sixth one of an app. */
    static void quiet() throws Exception {
        final long start = heardAt = android.os.SystemClock.uptimeMillis();
        while (android.os.SystemClock.uptimeMillis() - heardAt < 5_000 && android.os.SystemClock.uptimeMillis() - start < 60_000) Thread.sleep(100);
    }

    /**
     * Waits for a toast with one of these texts. Android shows one at a time, 3.5 s each, and those of
     * the tests before may still be waiting: given up when none was heard for 25 s, or after 90 s.
     */
    static void said(final String... texts) throws Exception {
        final long start = heardAt = android.os.SystemClock.uptimeMillis();
        while (true) {
            List<String> heard = new ArrayList<>(SAID);
            // Those after it stay, for the next call.
            for (int i = 0; i < heard.size(); i++) for (String t : texts) if (heard.get(i).contains(t)) { SAID.subList(0, i + 1).clear(); return; }
            long now = android.os.SystemClock.uptimeMillis();
            if (now - heardAt > 25_000 || now - start > 90_000)
                throw new AssertionError("no message \"" + texts[0] + "\" in " + (now - start) / 1000 + " s; heard " + SAID);
            Thread.sleep(100);
        }
    }

    /** Whether a message with this text came since the last one asked for. */
    static boolean hasSaid(String text) {
        for (String s : new ArrayList<>(SAID)) if (s.contains(text)) return true;
        return false;
    }

    static void said(int id) throws Exception { said(InAtak.texts(id)); }
}
