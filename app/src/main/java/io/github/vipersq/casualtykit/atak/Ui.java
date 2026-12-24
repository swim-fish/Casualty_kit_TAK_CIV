package io.github.vipersq.casualtykit.atak;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.content.res.Resources;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.BaseInputConnection;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.util.ATAKUtilities;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.vipersq.casualtykit.core.BodyMap;
import io.github.vipersq.casualtykit.core.BurnBrush;
import io.github.vipersq.casualtykit.core.Burns;
import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.CasualtyStore;
import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.Dd1380Text;
import io.github.vipersq.casualtykit.core.Injury;
import io.github.vipersq.casualtykit.core.Nationalities;
import io.github.vipersq.casualtykit.core.NineLine;
import io.github.vipersq.casualtykit.core.Photo;
import io.github.vipersq.casualtykit.core.SettingsFile;
import io.github.vipersq.casualtykit.core.crdt.Digest;
import io.github.vipersq.casualtykit.core.Readout;
import io.github.vipersq.casualtykit.core.Tccc;
import io.github.vipersq.casualtykit.core.Treatment;
import io.github.vipersq.casualtykit.core.Vitals;
import io.github.vipersq.casualtykit.core.Zhuyin;
import io.github.vipersq.casualtykit.core.crdt.Card;
import io.github.vipersq.casualtykit.core.crdt.CardBridge;
import io.github.vipersq.casualtykit.core.crdt.CardCot;
import io.github.vipersq.casualtykit.core.crdt.Entry;
import io.github.vipersq.casualtykit.core.crdt.HandoverTeams;
import io.github.vipersq.casualtykit.core.crdt.Rebase;
import io.github.vipersq.casualtykit.core.store.Draft;

/** All screens of the pane, built in code: triage board, TCCC card editor and 9-line form. */
class Ui {
    private static final String TAG = "CasualtyKit";
    interface Pick { void on(int index); }
    interface Form { void on(String[] values); }

    private static final int TEXT = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
    private static final int CAPS = InputType.TYPE_CLASS_TEXT;
    private static final int NUM = InputType.TYPE_CLASS_NUMBER;
    private static final int DECIMAL = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
    private static final long TICK_MS = 30_000L;
    private static final String[] INJURY_TYPES = { "GSW", "Blast / fragmentation", "Penetrating", "Burn", "Amputation",
            "Fracture", "Laceration", "Blunt trauma", "Other..." };
    /** Values of the sex picker, in the order of R.array.sex_labels. */
    private static final String[] SEX_VALUES = { "", Casualty.MALE, Casualty.FEMALE };
    private static final String[] TQ_SITES = { "R arm", "L arm", "R leg", "L leg", "Junctional", "Truncal" };
    /** Treatment codes in the order of R.array.tx_code_labels. */
    private static final String[] TX_CODES = { Treatment.TQ_EXTREMITY, Treatment.TQ_JUNCTIONAL, Treatment.TQ_TRUNCAL,
            Treatment.DRESSING_HEMOSTATIC, Treatment.DRESSING_PRESSURE, Treatment.NPA, Treatment.CRIC, Treatment.ET_TUBE,
            Treatment.SGA, Treatment.O2, Treatment.NEEDLE_D, Treatment.CHEST_TUBE, Treatment.CHEST_SEAL, Treatment.FLUID,
            Treatment.BLOOD, Treatment.TXA, Treatment.HYPOTHERMIA_PREVENTION, Treatment.EYE_SHIELD, Treatment.SPLINT,
            Treatment.ANALGESIC, Treatment.ANTIBIOTIC, Treatment.COMBAT_PILL_PACK };
    /** English body-part words as BodyMap builds region names, with the matching label. */
    private static final String[] BODY_WORDS = { "Head", "Neck", "Chest", "Upper back", "Abdomen", "Lower back", "Pelvis",
            "Buttocks", "upper arm", "forearm", "hand", "thigh", "lower leg", "foot" };
    private static final int[] BODY_LABELS = { R.string.body_head, R.string.body_neck, R.string.body_chest,
            R.string.body_upper_back, R.string.body_abdomen, R.string.body_lower_back, R.string.body_pelvis,
            R.string.body_buttocks, R.string.body_upper_arm, R.string.body_forearm, R.string.body_hand,
            R.string.body_thigh, R.string.body_lower_leg, R.string.body_foot };

    private final Context ctx;
    /** The pane. It holds {@link #frame}; every screen is drawn into one of its two hosts. */
    private final FrameLayout root;
    /** The list column and the column for every other screen, side by side in {@link #frame}. */
    private final LinearLayout frame;
    private final FrameLayout listHost, detailHost;
    private final View divider;
    /**
     * Whether both columns are on screen. When false, one host fills the pane at a time, as on a
     * phone: opening any other screen replaces the list, and going back builds it again.
     */
    private boolean split;
    /** The card's sections go in two columns from this width (dp): each about as wide as a phone. */
    private static final int SECTIONS_TWO_COLUMNS_DP = 720;
    /** The gap between the card's section boxes (dp). */
    private static final int SECTIONS_GAP_DP = 10;
    /** The pane width from which the list and the other screens are shown side by side. */
    private static final int SPLIT_MIN_WIDTH_DP = 840;
    /** ...and the height, so the list keeps room for rows below its pinned header. */
    private static final int SPLIT_MIN_HEIGHT_DP = 480;
    /** The pane as a whole: half the screen or all of it. Set by the plugin; null leaves no toggle. */
    interface FullScreen { boolean on(); void set(boolean on); }
    FullScreen fullScreen;
    /** The saved card open in the detail column, or null. */
    private String detailUid;
    /** The open card's edits; null when no card is open or it cannot change. */
    private Editing editing;
    /** The photos of the card on screen, which may be read-only; null when no card is open. */
    private Photos photos;
    private final PhotoTaker taker;
    /** Set while the fields are read for a draft: symbols the keyboard is still composing are left out. */
    private boolean leaveOutComposing;
    /** How long after the last key the text is kept in the draft. */
    private static final long TEXT_SETTLE_MS = 500;
    private final Runnable checkEdits = this::keepEdits;
    /** How often the edits are checked while another window has the focus. */
    private static final long UNFOCUSED_CHECK_MS = 1000;
    /** Whether {@link #detailHost} holds a screen; in one column it is then the host on screen. */
    private boolean detailShown;
    private final Repo repo;
    private final float dp;
    /** Strings in the language chosen in the settings; see {@link Lang}. */
    private Resources res;
    /** Language tag {@link #res} was loaded for. */
    private String resTag = "";
    private boolean listVisible;
    private boolean overviewVisible;
    /** Settings shows card counts on its delete buttons, so it is redrawn when cards arrive. */
    private boolean settingsVisible;
    /** Set while a saved card is on screen: shows the "card updated" bar when the card changes. */
    private Runnable cardChanged;
    /** Injury diagram shows burns only; kept while the pane is open so it survives redraws. */
    private boolean burnMode;
    /** Burn view brush: a depth to mark with, or null for the burn menu. Reset when the pane opens, see {@link BurnMarking}. */
    private BurnBrush.Brush burnBrush = DEFAULT_BRUSH;
    private BurnBrush.Scope burnScope = BurnBrush.Scope.REGION;
    private static final BurnBrush.Brush DEFAULT_BRUSH = BurnBrush.Brush.of(Tccc.BurnDepth.PARTIAL);
    /** Brushes in the order of their buttons, null for the burn menu; labels in {@code burn_brush_labels}. */
    private static final BurnBrush.Brush[] BRUSHES = { DEFAULT_BRUSH, BurnBrush.Brush.of(Tccc.BurnDepth.FULL),
            BurnBrush.Brush.of(Tccc.BurnDepth.SUPERFICIAL), BurnBrush.Brush.of(null), null };

    /** Restyles the burn buttons of the card on screen; null when no card is open. */
    private Runnable burnBarChanged;

    /** The pane was opened or the setting changed: start again on the burn menu or on 2nd degree, one region at a time. */
    void resetBurnBrush() {
        burnBrush = BurnMarking.menu() ? null : DEFAULT_BRUSH;
        burnScope = BurnBrush.Scope.REGION;
        if (burnBarChanged != null) burnBarChanged.run();
    }
    /** True while the 9-line request list is on screen, so it can follow changes on the map. */
    private boolean requestsVisible;
    /** Whether a 9-line request shows its lines spelled out rather than as the 9-line itself; kept while ATAK runs. */
    private boolean requestDetail;
    /** Updaters for the elapsed-time labels on the detail screen; run every {@link #TICK_MS}. */
    private final List<Runnable> clocks = new ArrayList<>();
    /** The same for the list's visible rows. */
    private final List<Runnable> listClocks = new ArrayList<>();
    /** What is typed in the list's search; kept while the panel is open. */
    private String listQuery = "";
    /** The precedence picked on the A to E board, or null for all; kept while the panel is open. */
    private Tccc.Precedence boardPick;
    private boolean ticking;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if ((clocks.isEmpty() && listClocks.isEmpty()) || !root.isAttachedToWindow()) { ticking = false; return; }
            for (Runnable r : listClocks) r.run();
            for (Runnable r : clocks) r.run();
            root.postDelayed(this, TICK_MS);
        }
    };

    /** Shortest wait between two redraws for changed cards. */
    private static final long CARD_REDRAW_MS = 300;
    /** A redraw for changed cards is waiting; more changes meanwhile join it. */
    private boolean cardRedrawPending;
    /** Uptime before which the next redraw for changed cards does not start. */
    private long nextCardRedraw;

    /**
     * Redraws the list, the overview or the settings after cards changed, here or on other devices.
     * The list is built again in full, which takes a while with hundreds of cards, so while cards
     * stream in it is redrawn at most every {@link #CARD_REDRAW_MS}, and at least twice as long
     * apart as the last redraw took: the screen keeps up without the UI thread falling behind.
     */
    private void cardsChanged() {
        if (cardRedrawPending) return;
        cardRedrawPending = true;
        root.postDelayed(redrawForCards, Math.max(CARD_REDRAW_MS, nextCardRedraw - SystemClock.uptimeMillis()));
    }

    private final Runnable redrawForCards = new Runnable() {
        @Override public void run() {
            cardRedrawPending = false;
            if (!root.isAttachedToWindow()) return;
            final int y = detailScrollY();
            long start = SystemClock.uptimeMillis();
            // The list keeps its place and its search field: only its contents are redrawn.
            if (listVisible) refreshList();
            // An open card is not redrawn, so edits not saved yet stay: it says that it changed.
            if (cardChanged != null) cardChanged.run();
            if (overviewVisible) showOverview();
            else if (settingsVisible) showSettings();
            else if (!listVisible) return;
            long end = SystemClock.uptimeMillis();
            nextCardRedraw = end + 2 * (end - start);
            if (BuildConfig.DEBUG) Log.d(TAG, "redrew for cards in " + (end - start) + " ms");
            if (overviewVisible || settingsVisible) restoreDetailScroll(y);
        }
    };

    /** One redraw for several keys changed together. */
    private final Runnable redrawForSettings = new Runnable() {
        @Override public void run() {
            if (!root.isAttachedToWindow()) return;
            // Keep the place the user scrolled to: the screen is built again from the top.
            final int y = detailScrollY();
            if (listVisible) {
                // A setting can change how every row looks: build the list again in the same place.
                int first = listView == null ? 0 : listView.getFirstVisiblePosition();
                int top = listView == null || listView.getChildCount() == 0 ? 0 : listView.getChildAt(0).getTop();
                buildList();
                listView.setSelectionFromTop(first, top);
            }
            if (settingsVisible) showSettings();
            else if (overviewVisible) showOverview();
            else return;
            restoreDetailScroll(y);
        }
    };

    /** How far the detail screen is scrolled, when it is a scrolled column. */
    private int detailScrollY() {
        return detailHost.getChildCount() > 0 && detailHost.getChildAt(0) instanceof ScrollView ? detailHost.getChildAt(0).getScrollY() : 0;
    }

    private void restoreDetailScroll(final int y) {
        if (y > 0 && detailHost.getChildCount() > 0 && detailHost.getChildAt(0) instanceof ScrollView) {
            final View sv = detailHost.getChildAt(0);
            sv.post(() -> sv.scrollTo(0, y));
        }
    }

    /**
     * Redraws the visible screen when a CasualtyKit setting changes from outside it: received from
     * a team member, imported, or changed under ATAK Settings. Held here because Android keeps
     * only a weak reference to it.
     */
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
        @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
            if (key == null || !key.startsWith("casualtykit.")) return;
            if (BurnMarking.KEY.equals(key)) resetBurnBrush();
            if (PhotoReminder.KEY.equals(key)) PhotoReminder.changed();
            root.removeCallbacks(redrawForSettings);
            root.postDelayed(redrawForSettings, 300);
        }
    };

    /** Stop following the settings; the pane is going away. */
    void dispose() {
        PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext())
                .unregisterOnSharedPreferenceChangeListener(prefListener);
        repo.onCardsChange = null;
        repo.onRemoteChange = null;
        repo.onRequestsChange = null;
        repo.onPhotos = null;
        // The search and the open card go with the pane; the map keeps only the list filter.
        repo.setMapNarrow(null);
        repo.setOpenCard(null);
        editing = null;
        if (photos != null) photos.release();
        photos = null;
        taker.dispose();
        root.removeCallbacks(checkEdits);
        root.removeCallbacks(redrawForCards);
        root.removeCallbacks(redrawForSettings);
        root.removeCallbacks(tick);
        ticking = false;
        cardRedrawPending = false;
    }

    Ui(Context pluginContext, FrameLayout root, Repo repo) {
        this.ctx = pluginContext;
        this.root = root;
        this.repo = repo;
        this.dp = pluginContext.getResources().getDisplayMetrics().density;
        taker = new PhotoTaker(repo, new PhotoTaker.Listener() {
            @Override public void making(String card) { if (photos != null && photos.c.uid.equals(card)) photos.draw(); }
            @Override public void done(PhotoTaker.Job job, Photo p, PhotoTaker.Problem problem) { photoDone(job, p, problem); }
        });
        frame = new Watched(pluginContext);
        frame.setOrientation(LinearLayout.HORIZONTAL);
        frame.setBackgroundColor(Style.BG);
        listHost = new FrameLayout(pluginContext);
        detailHost = new FrameLayout(pluginContext);
        divider = new View(pluginContext);
        divider.setBackgroundColor(Style.STROKE);
        frame.addView(listHost);
        frame.addView(divider);
        frame.addView(detailHost);
        root.addView(frame, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // Two columns once the pane is wide enough, decided again when it is resized or turned.
        frame.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l == or - ol && b - t == ob - ot) return;
            final boolean wide = (r - l) / dp >= SPLIT_MIN_WIDTH_DP && (b - t) / dp >= SPLIT_MIN_HEIGHT_DP;
            frame.post(() -> { if (wide != split) setSplit(wide); else if (split) applyLayout(); });
        });
        this.res = Lang.resources(pluginContext);
        this.resTag = Lang.tag();
        repo.onRemoteChange = () -> {
            if (listVisible || overviewVisible || settingsVisible || cardChanged != null) cardsChanged();
        };
        repo.onRequestsChange = () -> { if (requestsVisible) showRequests(); if (listVisible) refreshList(); };
        repo.onCardsChange = this::cardsChanged;
        repo.onPhotos = () -> { if (photos != null) photos.draw(); };
        PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext())
                .registerOnSharedPreferenceChangeListener(prefListener);
        // The pane is kept and shown again; when it closes, the map keeps only the list filter.
        // Opening it again draws the list, which hands its search and board pick back to the map.
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { if (photos != null) photos.draw(); }
            @Override public void onViewDetachedFromWindow(View v) {
                keepEdits();
                // Posted to the map, as the pane may not come back: not while its views are being
                // detached, and not when it only moves to its other size.
                final Photos was = photos;
                if (was != null) MapView.getMapView().post(() -> { if (!root.isAttachedToWindow()) was.release(); });
                repo.setMapNarrow(null);
                repo.setOpenCard(null);
            }
        });
    }

    // ------------------------------------------------------------------ triage board

    /** The list screen while it is shown: a recycled list with the board and search above it. */
    private ListView listView;
    private ListAdapter listAdapter;
    /** Holds the title and the counts above the board; redrawn on every refresh. */
    private LinearLayout listTop;
    private LinearLayout listBoard;
    private Button listRequests;
    /** Holds the status lines below the rows; redrawn on every refresh. */
    private LinearLayout listFoot;
    /** Holds the line that counts the cards being edited; redrawn on every refresh. */
    private LinearLayout listDrafts;
    /** The list shows only the cards being edited. */
    private boolean draftsOnly;
    /** Where the list was scrolled to when a card was opened from it; the list opens there again. */
    private int[] listPlace;

    private void rememberListPlace() {
        if (listView == null) return;
        int top = listView.getChildCount() == 0 ? 0 : listView.getChildAt(0).getTop();
        listPlace = new int[] { listView.getFirstVisiblePosition(), top };
    }

    /** Whether the list was empty when its screen was built: the search shows only when it is not. */
    private boolean listWasEmpty;
    /** Whether the cards were still loading when the list screen was built: it shows a line saying so. */
    private boolean listWasLoading;

    /**
     * Shows the list. In one column it replaces the screen on show; in two it closes the screen in
     * the other column, and the list, which stays, shows what changed.
     */
    void showList() {
        repo.setOpenCard(null);
        if (split && listView != null) {
            closeDetail();
            refreshList();
            return;
        }
        if (split) closeDetail();
        buildList();
    }

    /** Builds the list again after its filter changed; in two columns the other column stays. */
    private void relist() {
        if (split) buildList(); else showList();
    }

    /** Two columns: empties the other column and says what goes there. */
    private void closeDetail() {
        resetDetail();
        detailShown = false;
        showPlaceholder();
        applyLayout();
        if (listAdapter != null) listAdapter.notifyDataSetChanged();
    }

    /** What the empty detail column says. */
    private void showPlaceholder() {
        detailHost.removeAllViews();
        TextView t = text(s(R.string.select_casualty), 15, false, Style.MUTED);
        t.setGravity(Gravity.CENTER);
        detailHost.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** The open screen's button back to the list, relabelled when the columns change. */
    private Button detailBack;
    private int detailBackRes;

    private Button backButton(int back) {
        detailBack = secondary(backLabel(back), this::showList);
        detailBackRes = back;
        return detailBack;
    }

    /** "Back" in one column; in two, the list stays, so the other column is closed instead. */
    private String backLabel(int back) { return s(split ? R.string.close_detail : back); }

    /**
     * Runs {@code then}, which replaces the open screen. Edits of the open card that are not saved
     * are kept as its draft, and a short message says so.
     */
    private void leaveDetail(final Runnable then) {
        if (editing == null) { then.run(); return; }
        Casualty c = editing.c;
        keepEdits();
        boolean kept = repo.draft(c.uid) != null;
        then.run();
        // Opening the same card again takes its draft up at once.
        if (kept && (editing == null || !editing.c.uid.equals(c.uid)))
            toast(s(repo.draftsStored() ? R.string.draft_kept : R.string.draft_kept_memory, c.label()));
    }

    // ------------------------------------------------------------------ edits not saved yet

    /**
     * The pane's content. It sees every touch and every dialog that closes over it, after which the
     * open card is compared with its draft: the form is changed in dozens of places, and a call in
     * each would be easy to forget in the next one.
     */
    private final class Watched extends LinearLayout {
        /**
         * What a dialog saves is on the form, but the focus does not come back when a window of the
         * system has it: a notice over ATAK, the notification shade. So the edits are looked at
         * meanwhile. Not once ATAK is out of sight: no dialog of it can be used then.
         */
        private final Runnable whileUnfocused = new Runnable() {
            @Override public void run() {
                if (hasWindowFocus() || getWindowVisibility() != VISIBLE) return;
                keepEdits();
                watchUnfocused();
            }
        };
        Watched(Context c) { super(c); }
        private void watchUnfocused() {
            removeCallbacks(whileUnfocused);
            postDelayed(whileUnfocused, UNFOCUSED_CHECK_MS);
        }
        /** Also when the pane opens. */
        @Override protected void onWindowVisibilityChanged(int to) {
            super.onWindowVisibilityChanged(to);
            if (to == VISIBLE) watchUnfocused();
        }
        @Override protected void onDetachedFromWindow() {
            removeCallbacks(whileUnfocused);
            super.onDetachedFromWindow();
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            boolean taken = super.dispatchTouchEvent(e);
            // Posted, so that it runs after the click this touch makes, which is posted too.
            if (editing != null && e.getActionMasked() == MotionEvent.ACTION_UP) root.post(checkEdits);
            return taken;
        }
        @Override public void onWindowFocusChanged(boolean has) {
            super.onWindowFocusChanged(has);
            // Got back: a dialog closed. Lost: a dialog opened, or ATAK went to the background.
            if (editing != null) root.post(checkEdits);
            if (has) removeCallbacks(whileUnfocused); else watchUnfocused();
        }
    }

    /** Keeps the open card's edits as its draft when something changed since the last time. */
    void keepEdits() { if (editing != null) editing.keep(true); }

    /**
     * The edits of the open card. They are kept as a {@link Draft} whenever they changed, and the
     * draft goes when the form is as saved again. Only reads the fields: setting their text, moving
     * the focus or drawing the card again would end what the keyboard is composing.
     */
    private final class Editing {
        final Casualty c;
        private final boolean isNew;
        private final Card seen;
        private final Map<String, String> picks;
        private final Rebase moved;
        /** The form of the card as saved; empty when it never was. */
        final String saved;
        /** Puts the text of the fields on {@link #c}. */
        private final Runnable read;
        /** Shows on the screen whether there are edits and which conflicts are settled. */
        private final Runnable show;
        private final long created;
        private String last;
        boolean dirty;
        /** The card the edits started from, as text; made again when a clash is settled. */
        private String base;
        private java.util.Set<String> baseOpen;

        /** {@code saved} is null when the form holds the card as saved. */
        Editing(Casualty c, boolean isNew, Card seen, Map<String, String> picks, Rebase moved, String saved, Runnable read, Runnable show) {
            this.c = c; this.isNew = isNew; this.seen = seen; this.picks = picks; this.moved = moved; this.read = read; this.show = show;
            Draft kept = repo.draft(c.uid);
            created = kept == null ? System.currentTimeMillis() : kept.created;
            read.run();
            String text = CardBridge.held(c);
            this.saved = saved == null ? text : saved;
            last = state(text);
            dirty = dirty(text);
        }

        /** The card to save against, and the picks to save with. */
        Card seen() { return moved == null ? seen : moved.seen(c); }
        Map<String, String> picks() { return moved == null ? Rebase.picksOn(c, picks) : moved.picks(c, picks); }

        private boolean dirty(String text) { return !text.equals(saved) || !picks.isEmpty() || moved != null && moved.answersConflict(c); }
        private String state(String text) { return text + Draft.encode(picks()) + (moved == null ? "" : moved.openOn(c)); }

        void readFields() {
            leaveOutComposing = true;
            try { read.run(); } finally { leaveOutComposing = false; }
        }

        /** {@code fields}: read the fields first; false when the form was changed and the fields do not show it yet. */
        void keep(boolean fields) {
            root.removeCallbacks(checkEdits);
            long start = SystemClock.uptimeMillis();
            if (fields) readFields();
            String text = CardBridge.held(c), now = state(text);
            if (!now.equals(last)) {
                last = now;
                dirty = dirty(text);
                boolean had = repo.draft(c.uid) != null;
                if (dirty) repo.keepDraft(new Draft(c.uid, base(), Draft.textOf(c), picks(), isNew, created, System.currentTimeMillis()));
                else repo.dropDraft(c.uid);
                show.run();
                if (had != dirty && listVisible) refreshList();
                if (BuildConfig.DEBUG) Log.d(TAG, "draft of " + c.uid + (dirty ? " kept" : " removed") + " in " + (SystemClock.uptimeMillis() - start) + " ms");
            } else if (BuildConfig.DEBUG) Log.d(TAG, "draft check, nothing changed, " + (SystemClock.uptimeMillis() - start) + " ms");
        }

        private String base() {
            if (isNew) return "";
            java.util.Set<String> open = moved == null ? java.util.Collections.<String>emptySet() : moved.openOn(c);
            if (base == null || !open.equals(baseOpen)) { base = CardCot.toCot(seen(), 0L, 0L); baseOpen = open; }
            return base;
        }

        /** The edits were saved or given up: there is no draft any more, and leaving makes none. */
        void end() {
            if (editing == this) editing = null;
            repo.dropDraft(c.uid);
            releasePhotos(c.uid);
        }
    }

    /** Asks, then gives up every edit of the card since it was last saved, and goes back to the list. */
    private void confirmDiscard(final Casualty c, boolean isNew) {
        keepEdits();
        Draft kept = repo.draft(c.uid);
        new AlertDialog.Builder(dialogContext())
                .setTitle(s(R.string.discard_title))
                .setMessage(s(isNew ? R.string.discard_message_new : R.string.discard_message)
                        + (kept == null ? "" : photosGoToo(Collections.singletonList(kept))))
                .setNegativeButton(s(R.string.keep_editing), null)
                .setPositiveButton(s(R.string.discard), (d, w) -> {
                    taker.drop(c.uid);
                    if (editing != null) editing.end(); else repo.dropDraft(c.uid);
                    toast(s(R.string.discarded, c.label()));
                    showList();
                })
                .show();
    }

    // ------------------------------------------------------------------ photos

    /** Edge of a photo's tile on the card (dp). */
    private static final int PHOTO_TILE_DP = 96;
    /** In a pane lower than this (dp) an open photo has its caption and buttons beside it. */
    private static final int PHOTO_LOW_DP = 420;

    /** The photos of the card on screen: the section, and the one open over the pane. */
    private final class Photos {
        final Casualty c;
        private final boolean isNew, readOnly;
        private final Card seen;
        /** Captions as saved, by photo. */
        private final Map<String, String> saved = new HashMap<>();
        private final PhotoImages tiles = new PhotoImages(repo, taker), large = new PhotoImages(repo, taker);
        private final LinearLayout strip = new LinearLayout(ctx);
        private final TextView note = text("", 13, false, Style.MUTED), stay = text(s(R.string.photo_stay), 12, false, Style.MUTED);
        private Button take, pick;
        /** Null for a card that was never saved or is no longer here. */
        private Button send;
        /** The buttons that save the card, which wait for a photo being made. */
        private final List<Button> saves = new ArrayList<>();
        /** The photo open over the pane, or null. */
        private View open;

        Photos(Casualty c, boolean isNew, Card seen, boolean readOnly) {
            this.c = c; this.isNew = isNew; this.seen = seen; this.readOnly = readOnly;
            for (Photo p : CardBridge.project(seen).photos) saved.put(p.sha, p.caption);
        }

        View section() {
            LinearLayout box = card(s(R.string.section_photos));
            android.widget.HorizontalScrollView across = new android.widget.HorizontalScrollView(ctx);
            across.addView(strip);
            box.addView(across);
            box.addView(note);
            box.addView(stay);
            if (!readOnly) {
                take = secondary(s(R.string.photo_take), () -> add(true));
                pick = secondary(s(R.string.photo_pick), () -> add(false));
                box.addView(row(take, pick), margins(0, 4, 0, 0));
            }
            if (!isNew && repo.store.get(c.uid) != null) {
                send = secondary(s(R.string.photo_send), this::send);
                send.setTag(VIEW_ONLY);
                box.addView(send, margins(0, 6, 0, 0));
            }
            draw();
            return box;
        }

        private boolean unsaved(Photo p) { return !p.caption.equals(saved.get(p.sha)); }

        private String author(Photo p) {
            for (Entry e : seen.live(Entry.ATT)) if (p.sha.equals(e.get("sha"))) return CardBridge.author(seen, seen.original(e));
            return "";
        }

        /** Brings the section up to date with the form and with the photos being made. */
        void draw() {
            strip.removeAllViews();
            for (final Photo p : c.photos) strip.addView(tile(p));
            boolean busy = taker.making(c.uid) > 0, full = c.photos.size() >= Photo.MAX_PER_CARD;
            note.setText(busy ? s(R.string.photo_making)
                    : c.photos.isEmpty() ? s(R.string.photo_none)
                    : s(R.string.photo_count, c.photos.size(), Photo.MAX_PER_CARD) + (full && !readOnly ? "  " + s(R.string.photo_full) : ""));
            stay.setVisibility(c.photos.isEmpty() ? View.GONE : View.VISIBLE);
            if (take != null) { usable(take, !busy && !full); usable(pick, !busy && !full); }
            if (send != null) { send.setVisibility(saved.isEmpty() ? View.GONE : View.VISIBLE); usable(send, !sendable().isEmpty()); }
            for (Button b : saves) usable(b, !busy);
        }

        /** The photos others can be sent: saved on the card, as they would not know of another, and on this device. */
        private List<String> sendable() {
            List<String> out = new ArrayList<>();
            for (Photo p : c.photos) if (saved.containsKey(p.sha) && repo.hasPhoto(p.sha)) out.add(p.sha);
            return out;
        }

        private void send() {
            final List<String> shas = sendable();
            if (photos != this || shas.isEmpty()) return;
            int fresh = 0, away = 0;
            for (Photo p : c.photos) if (!saved.containsKey(p.sha)) fresh++; else if (!repo.hasPhoto(p.sha)) away++;
            String text = q(R.plurals.photo_send_message, shas.size());
            if (fresh > 0) text += "\n" + q(R.plurals.photo_send_unsaved, fresh);
            if (away > 0) text += "\n" + q(R.plurals.photo_send_away, away);
            new AlertDialog.Builder(dialogContext()).setTitle(s(R.string.photo_send_title, c.label())).setMessage(text + "\n\n" + s(R.string.photo_send_note))
                    .setNegativeButton(s(R.string.cancel), null)
                    .setPositiveButton(s(R.string.photo_send_choose), (d, w) -> {
                        if (repo.transfer != null) repo.transfer.choose(c.uid, c.label(), shas);
                    }).show();
        }

        private void usable(Button b, boolean yes) { b.setEnabled(yes); b.setAlpha(yes ? 1 : 0.45f); }

        private View tile(final Photo p) {
            LinearLayout l = column();
            int edge = px(PHOTO_TILE_DP);
            FrameLayout frame = new FrameLayout(ctx);
            frame.setPadding(px(2), px(2), px(2), px(2));
            frame.setBackground(Style.round(Style.FIELD, unsaved(p) ? Style.DRAFT : Style.STROKE, px(6), px(2)));
            if (repo.hasPhoto(p.sha)) {
                android.widget.ImageView image = new android.widget.ImageView(ctx);
                image.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                frame.addView(image, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                // Drawn again when the pane is shown.
                if (root.isAttachedToWindow()) tiles.show(p.sha, image, edge);
            } else {
                String who = author(p);
                TextView none = text(s(R.string.photo_not_here) + (who.isEmpty() ? "" : "\n" + who), 12, false, Style.MUTED);
                none.setGravity(Gravity.CENTER);
                frame.addView(none, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            if (unsaved(p)) frame.addView(chip(s(R.string.photo_unsaved), Style.DRAFT), new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START));
            l.addView(frame, new LinearLayout.LayoutParams(edge, edge));
            TextView under = text(p.caption.isEmpty() ? shownTime(p.time) : p.caption, 11, false, Style.MUTED);
            oneLine(under, under.getText().toString(), false);
            l.addView(under, new LinearLayout.LayoutParams(edge, ViewGroup.LayoutParams.WRAP_CONTENT));
            l.setContentDescription(s(R.string.photo_one, p.caption.isEmpty() ? shownTime(p.time) : p.caption));
            l.setTag(VIEW_ONLY);
            l.setOnClickListener(v -> show(p.sha));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(edge, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, px(6), 0);
            l.setLayoutParams(lp);
            return l;
        }

        private void add(final boolean camera) {
            if (PhotoReminder.due()) {
                new AlertDialog.Builder(dialogContext()).setTitle(s(R.string.photo_reminder)).setMessage(s(R.string.photo_reminder_text))
                        .setNegativeButton(s(R.string.cancel), null)
                        .setPositiveButton(s(R.string.ok), (d, w) -> { PhotoReminder.seen(); add(camera); })
                        .show();
                return;
            }
            if (photos != this || c.photos.size() >= Photo.MAX_PER_CARD) return;
            // Said before the camera opens, not after the photo was taken.
            if (repo.photosFull()) { toast(problem(PhotoTaker.Problem.FULL)); return; }
            // Android may stop ATAK while the other app is open.
            keepEdits();
            String form = isNew ? Draft.textOf(c) : null;
            PhotoTaker.Problem p = camera ? taker.camera(c.uid, form) : taker.pick(c.uid, form);
            if (p != null) toast(problem(p));
        }

        private int indexOf(String sha) {
            for (int i = 0; i < c.photos.size(); i++) if (c.photos.get(i).sha.equals(sha)) return i;
            return -1;
        }

        /** Puts a photo on the form; false when the card has it already. */
        boolean put(Photo p) {
            boolean fresh = indexOf(p.sha) < 0;
            if (fresh) c.photos.add(p);
            changed();
            return fresh;
        }

        private void changed() { draw(); keepEdits(); }

        /** Opens one photo over the whole pane. */
        private void show(final String sha) {
            close();
            final int at = indexOf(sha);
            if (at < 0) return;
            final Photo p = c.photos.get(at);
            LinearLayout l = column();
            l.setBackgroundColor(Style.BG);
            l.setPadding(px(10), px(10), px(10), px(10));
            // Taps between the buttons do not go to the card under it.
            l.setClickable(true);
            // On a phone held sideways the pane is low: the photo goes beside the rest, not between it.
            boolean low = root.getHeight() > 0 && root.getHeight() < px(PHOTO_LOW_DP);
            LinearLayout rest = low ? column() : l;
            rest.addView(secondary(s(R.string.photo_close), this::close), margins(0, 0, 0, 6));
            if (low) l.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams most = low ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3)
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
            if (repo.hasPhoto(sha)) {
                android.widget.ImageView image = new android.widget.ImageView(ctx);
                image.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
                image.setContentDescription(s(R.string.photo_one, p.caption.isEmpty() ? shownTime(p.time) : p.caption));
                l.addView(image, most);
                large.show(sha, image, Math.max(root.getWidth(), root.getHeight()));
            } else {
                TextView none = text(s(R.string.photo_not_here), 15, false, Style.MUTED);
                none.setGravity(Gravity.CENTER);
                l.addView(none, most);
            }
            if (low) {
                android.widget.ScrollView beside = new android.widget.ScrollView(ctx);
                beside.setPadding(px(10), 0, 0, 0);
                beside.addView(rest);
                l.addView(beside, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2));
            }
            if (!p.caption.isEmpty()) rest.addView(text(p.caption, 16, true, Style.TEXT));
            String who = author(p);
            rest.addView(text(who.isEmpty() ? shownTime(p.time) : who + "   " + shownTime(p.time), 13, false, Style.MUTED));
            if (unsaved(p)) rest.addView(text(s(R.string.photo_unsaved_note), 13, true, Style.DRAFT));
            if (!readOnly) {
                Button caption = secondary(s(R.string.photo_caption_edit), () -> captionDialog(sha));
                Button remove = danger(s(R.string.photo_remove), () -> new AlertDialog.Builder(dialogContext())
                            .setTitle(s(R.string.photo_remove_title)).setMessage(s(R.string.photo_remove_message))
                            .setNegativeButton(s(R.string.cancel), null)
                            .setPositiveButton(s(R.string.remove), (d, w) -> {
                                int i = indexOf(sha);
                                if (photos != this || i < 0) return;
                                close();
                                c.photos.remove(i);
                                changed();
                            }).show());
                if (low) { rest.addView(caption, margins(0, 6, 0, 0)); rest.addView(remove, margins(0, 6, 0, 0)); }
                else rest.addView(row(caption, remove), margins(0, 6, 0, 0));
            }
            open = l;
            root.addView(l, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        private void captionDialog(final String sha) {
            Context dc = dialogContext();
            final EditText e = new EditText(dc);
            e.setInputType(TEXT);
            e.setHint(s(R.string.photo_caption_hint));
            e.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(Photo.MAX_CAPTION) });
            e.setText(c.photos.get(indexOf(sha)).caption);
            e.setSelection(e.length());
            AlertDialog dlg = new AlertDialog.Builder(dc).setTitle(s(R.string.photo_caption_edit)).setView(e)
                    .setNegativeButton(s(R.string.cancel), null)
                    .setPositiveButton(s(R.string.ok), (d, w) -> {
                        int i = indexOf(sha);
                        if (photos != this || i < 0) return;
                        c.photos.set(i, c.photos.get(i).withCaption(e.getText().toString()));
                        changed();
                        show(sha);
                    }).create();
            doneIsOk(dlg, e);
            dlg.show();
        }

        void close() {
            if (open == null) return;
            root.removeView(open);
            open = null;
            large.clear();
        }

        /** The card or the pane closes: gives the images back. */
        void release() { close(); tiles.clear(); }
    }

    /** A photo was made, or not. It goes on the form it was asked for on, or in the draft of that card when another is open now. */
    private void photoDone(PhotoTaker.Job job, Photo p, PhotoTaker.Problem problem) {
        String uid = job.card;
        boolean here = photos != null && editing != null && editing.c == photos.c && editing.c.uid.equals(uid);
        // The form of a closed pane is still there, but nothing on it was edited and its card was withdrawn.
        boolean hidden = !root.isAttachedToWindow();
        if (here && hidden && !photos.isNew && repo.store.get(uid) == null && repo.draft(uid) == null) here = false;
        if (p == null) {
            if (here) photos.draw();
            if (!job.dropped) toast(problem == null ? s(R.string.photo_cancelled) : problem(problem));
        } else if (here && !job.dropped) {
            if (!photos.put(p)) toast(s(R.string.photo_twice));
            else if (hidden) toast(s(R.string.photo_in_draft, photos.c.label()));
        } else if (!job.dropped) {
            String label = null;
            try { label = putInDraft(job, p); } catch (IllegalStateException e) { Log.e(TAG, "could not keep a photo for " + uid, e); }
            toast(label == null ? s(R.string.photo_no_card) : s(R.string.photo_in_draft, label));
            if (label != null && listVisible) refreshList();
        }
        releasePhotos(uid);
    }

    /** Keeps a photo in the draft of a card that is not open, made when there is none; gives the card's name, or null when the card is gone. */
    private String putInDraft(PhotoTaker.Job job, Photo p) {
        String uid = job.card;
        Draft d = repo.draft(uid);
        Casualty saved = repo.store.get(uid), form;
        long now = System.currentTimeMillis();
        if (d == null) {
            if (saved != null && !repo.isReadOnly(uid)) d = new Draft(uid, CardCot.toCot(repo.snapshot(uid), 0L, 0L), Draft.textOf(copy(saved)), new HashMap<>(), false, now, now);
            // Left before anything else was entered, so that nothing was kept.
            else if (saved == null && job.newForm != null) d = new Draft(uid, "", job.newForm, new HashMap<>(), true, now, now);
            else return null;
        }
        form = d.casualty();
        for (Photo o : form.photos) if (o.sha.equals(p.sha)) return form.label();
        form.photos.add(p);
        repo.keepDraft(new Draft(uid, d.base, Draft.textOf(form), d.picks, d.isNew, d.created, now));
        return form.label();
    }

    /** The form of this card is closed: photos only noted for it go, unless its card or draft has them, or more are on their way. */
    private void releasePhotos(String uid) {
        if (editing != null && editing.c.uid.equals(uid) || taker.making(uid) > 0) return;
        repo.releasePhotos(uid);
    }

    private String problem(PhotoTaker.Problem p) {
        switch (p) {
            case NO_PERMISSION: return s(R.string.photo_no_permission);
            case NO_CAMERA: return s(R.string.photo_no_camera);
            case NO_PICKER: return s(R.string.photo_no_picker);
            case UNREADABLE: return s(R.string.photo_unreadable);
            case NO_SPACE: return s(R.string.photo_no_space);
            case FULL: return s(R.string.photo_limit_full, PhotoLimit.text(PhotoLimit.bytes()));
            default: return s(R.string.photo_failed);
        }
    }

    /** What a question about giving up drafts adds when photos only they have go too. */
    private String photosGoToo(List<Draft> drafts) {
        java.util.Set<String> all = new java.util.HashSet<>();
        for (Draft d : drafts) all.addAll(d.photos());
        return all.isEmpty() ? "" : "\n\n" + q(R.plurals.photos_go_too, all.size());
    }

    /** Opens a card with the edits kept for it, moved onto the card as it is now. */
    private void openDraft(Draft d) {
        try {
            Casualty form = d.casualty();
            if (d.isNew) { showCard(form, true, new Card(d.uid), new HashMap<>(d.picks), null, "", d); return; }
            Card now = repo.snapshot(d.uid);
            // Withdrawn meanwhile: what was edited can still be read.
            if (repo.store.get(d.uid) == null) { showCard(form, false, now, new HashMap<>(d.picks), null, null, d); return; }
            Card base = d.baseCard();
            // The screens do not edit the position.
            Casualty at = CardBridge.project(base);
            form.lat = at.lat; form.lon = at.lon; form.hae = at.hae;
            reopen(new Rebase(base, form, d.picks, now, System.currentTimeMillis()), d);
        } catch (IllegalStateException e) {
            Log.e(TAG, "could not open the draft of " + d.uid, e);
            toast(s(R.string.card_unreadable, d.shown().label()));
        }
    }

    /** The card screen for edits moved onto the card as it is now; {@code from} is the draft they came from, if any. */
    private void reopen(Rebase r, Draft from) {
        String saved = null;
        if (r.edited) {
            Casualty was = CardBridge.project(r.fresh);
            // As the fields give them back.
            was.rosterId = was.rosterId.trim(); was.name = was.name.trim(); was.unit = was.unit.trim();
            was.allergies = was.allergies.trim(); was.bloodType = was.bloodType.trim(); was.notes = was.notes.trim();
            was.mechanismOther = was.mechanismOther.trim(); was.firstResponder = was.firstResponder.trim();
            saved = CardBridge.held(was);
        }
        showCard(r.form, false, r.fresh, r.keptPicks(), r, saved, r.edited ? from : null);
    }

    /** Changes between one column and two, keeping the screen on show and the list's place. */
    private void setSplit(boolean on) {
        split = on;
        if (detailBack != null) detailBack.setText(backLabel(detailBackRes));
        if (on && !detailShown) showPlaceholder();
        if (on || !detailShown) {
            // The list is on screen in either case, with a pinned header only in two columns.
            rememberListPlace();
            buildList();
        } else {
            // One column with another screen open: that screen stays and the list goes.
            listVisible = false;
            listView = null;
            listClocks.clear();
            listHost.removeAllViews();
            applyLayout();
        }
    }

    /** Builds the list screen again; in two columns the other column is left as it is. */
    private void buildList() {
        long start = SystemClock.uptimeMillis();
        listScreen();
        listVisible = true;
        listWasLoading = !repo.loaded();
        // While the stored cards load, counts and rows would be partial: none are shown until then.
        List<Casualty> all = listWasLoading ? new ArrayList<Casualty>() : repo.store.sorted();
        listWasEmpty = nothingToList(all);

        LinearLayout head = column();
        head.setPadding(px(10), px(10), px(10), 0);
        // Title on the left, the list filter at the far right.
        listTop = new LinearLayout(ctx);
        listTop.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(listTop);

        // Count per evacuation precedence, the way a triage board is read. It counts what the
        // filter and the search let through, and a tap on a letter shows only that precedence.
        listBoard = new LinearLayout(ctx);
        listBoard.setOrientation(LinearLayout.HORIZONTAL);
        head.addView(listBoard, margins(0, 0, 0, 10));

        listRequests = secondary(s(R.string.requests_button, repo.requestCount()), () -> leaveDetail(this::showRequests));
        Button atSelf = primary(s(R.string.add_at_my_position), () -> leaveDetail(() -> newCasualty(true)));
        Button atCentre = secondary(s(R.string.add_at_map_centre), () -> leaveDetail(() -> newCasualty(false)));
        Button nineLine = secondary(s(R.string.nine_line_request), () -> leaveDetail(() -> showNineLine(null)));
        if (split) {
            // Two columns: the buttons share one row so the pinned header leaves room for rows.
            for (Button b : new Button[] { atSelf, atCentre, nineLine, listRequests }) {
                b.setTextSize(12);
                b.setMinHeight(px(40)); b.setMinimumHeight(px(40));
                b.setPadding(px(4), px(2), px(4), px(2));
            }
            head.addView(row(atSelf, atCentre, nineLine, listRequests), margins(0, 0, 0, 8));
        } else {
            head.addView(row(atSelf, atCentre));
            head.addView(row(nineLine, listRequests), margins(0, 6, 0, 10));
        }

        if (listWasLoading) head.addView(text(s(R.string.loading_cards), 15, true, Style.TEXT), margins(2, 0, 0, 8));
        if (listWasLoading) {
            // Nothing to say yet: the list is built again once the cards are loaded.
        } else if (listWasEmpty) {
            LinearLayout empty = card();
            empty.addView(text(s(R.string.no_casualties), 15, true, Style.TEXT));
            empty.addView(text(s(R.string.no_casualties_hint), 13, false, Style.MUTED));
            head.addView(empty);
        } else {
            // Search narrows the list as it is typed. Only the rows and the counts are redrawn,
            // so the field keeps the keyboard. The text stays while the panel is open.
            final EditText search = edit(s(R.string.search_hint), listQuery, InputType.TYPE_CLASS_TEXT);
            search.setSingleLine(true);
            head.addView(search);
            search.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence t, int a, int b, int n) { }
                @Override public void onTextChanged(CharSequence t, int a, int b, int n) { }
                @Override public void afterTextChanged(android.text.Editable t) {
                    if (t.toString().equals(listQuery)) return;
                    listQuery = t.toString();
                    refreshList();
                }
            });
        }
        listDrafts = column();
        head.addView(listDrafts);
        if (split) {
            // The board, the filter and the search stay at the top; only the rows scroll.
            listHost.removeView(listView);
            LinearLayout box = column();
            box.setBackgroundColor(Style.BG);
            box.addView(head);
            box.addView(listView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            listHost.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            listView.addHeaderView(head, null, false);
        }

        LinearLayout foot = column();
        foot.setPadding(px(10), 0, px(10), px(28));
        listFoot = column();
        foot.addView(listFoot);
        foot.addView(row(
                secondary(s(R.string.overview), () -> leaveDetail(this::showOverview)),
                secondary(s(R.string.settings), () -> leaveDetail(this::showSettings))), margins(0, 6, 0, 6));
        foot.addView(text(s(R.string.disclaimer), 11, false, Style.MUTED));
        listView.addFooterView(foot, null, false);

        listAdapter = new ListAdapter();
        listView.setAdapter(listAdapter);
        fillList(all);
        if (listPlace != null) { listView.setSelectionFromTop(listPlace[0], listPlace[1]); listPlace = null; }
        // The visible rows' clocks; rows scrolled away are not ticked.
        listClocks.add(() -> {
            if (listView == null) return;
            for (int i = 0; i < listView.getChildCount(); i++) {
                Object tag = listView.getChildAt(i).getTag();
                if (tag instanceof Runnable) ((Runnable) tag).run();
            }
        });
        startClocks();
        if (BuildConfig.DEBUG) Log.d(TAG, "list built in " + (SystemClock.uptimeMillis() - start) + " ms for " + all.size() + " cards");
    }

    /**
     * The list screen: a {@link ListView} filling the pane, so only the rows on screen are built.
     * Other screens are a column in a scroll view ({@link #screen()}).
     */
    private void listScreen() {
        if (!split) {
            // One column: the list replaces the screen on show.
            resetDetail();
            detailShown = false;
        }
        if (!Lang.tag().equals(resTag)) { resTag = Lang.tag(); res = Lang.resources(ctx); }
        listClocks.clear();
        listHost.removeAllViews();
        listView = new ListView(ctx);
        listView.setBackgroundColor(Style.BG);
        listView.setDivider(null);
        listView.setItemsCanFocus(true);
        listView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        listHost.addView(listView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        applyLayout();
    }

    /** Lays the two hosts out for one column or two. */
    private void applyLayout() {
        boolean list = split || !detailShown, detail = split || detailShown;
        listHost.setVisibility(list ? View.VISIBLE : View.GONE);
        detailHost.setVisibility(detail ? View.VISIBLE : View.GONE);
        divider.setVisibility(split ? View.VISIBLE : View.GONE);
        float width = frame.getWidth() / dp;
        int listW = split ? px(Math.max(360, Math.round(width * 0.4f))) : 0;
        listHost.setLayoutParams(split ? new LinearLayout.LayoutParams(listW, ViewGroup.LayoutParams.MATCH_PARENT)
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        divider.setLayoutParams(new LinearLayout.LayoutParams(px(1), ViewGroup.LayoutParams.MATCH_PARENT));
        detailHost.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
    }

    /**
     * Shows the cards as they are now on the list screen without building it again, so the place
     * it is scrolled to and the search field stay. Builds it again when it changes between empty
     * and not empty.
     */
    private void refreshList() {
        if (listView == null || !listVisible) return;
        if (listWasLoading) { if (repo.loaded()) buildList(); return; }
        List<Casualty> all = repo.store.sorted();
        if (nothingToList(all) != listWasEmpty) { buildList(); return; }
        long start = SystemClock.uptimeMillis();
        listRequests.setText(s(R.string.requests_button, repo.requestCount()));
        fillList(all);
        if (BuildConfig.DEBUG) Log.d(TAG, "list refreshed in " + (SystemClock.uptimeMillis() - start) + " ms for " + all.size() + " cards");
    }

    /** Drafts with no card on the list: cards never saved, and cards withdrawn since. */
    private List<Draft> draftsAlone() {
        List<Draft> out = new ArrayList<>();
        if (repo.loaded()) for (Draft d : repo.drafts()) if (repo.store.get(d.uid) == null) out.add(d);
        return out;
    }

    private boolean nothingToList(List<Casualty> all) { return all.isEmpty() && draftsAlone().isEmpty(); }

    /** The line above the rows that counts the cards being edited, whatever the filter hides; a tap lists only those. */
    private void drawDraftLine() {
        listDrafts.removeAllViews();
        int n = listWasLoading ? 0 : repo.drafts().size();
        if (n == 0) { draftsOnly = false; return; }
        Button b = button(q(R.plurals.drafts_editing, n) + "  \u00B7  " + s(draftsOnly ? R.string.drafts_show_all : R.string.drafts_show_only),
                draftsOnly ? Style.DRAFT : Style.FIELD, draftsOnly ? 0 : Style.DRAFT, draftsOnly ? Style.on(Style.DRAFT) : Style.DRAFT,
                () -> { draftsOnly = !draftsOnly; refreshList(); });
        b.setTextSize(13);
        b.setMinHeight(px(40)); b.setMinimumHeight(px(40));
        listDrafts.addView(b, margins(0, 2, 0, 8));
    }

    /** One card as the list sees it: whether the filter and the search let it through. */
    private static final class ListEntry {
        final Casualty c;
        final boolean handed, mine, match;
        ListEntry(Casualty c, boolean handed, boolean mine, boolean match) { this.c = c; this.handed = handed; this.mine = mine; this.match = match; }
    }

    /**
     * What the list needs to know of each casualty beyond the casualty itself: its handover and the
     * text the search looks in. A changed card is a new {@link Casualty}, so this is kept per object
     * and worked out again only for the ones that changed.
     */
    private static final class ListFacts {
        final boolean handed, mine;
        final String hay;
        ListFacts(boolean handed, boolean mine, String hay) { this.handed = handed; this.mine = mine; this.hay = hay; }
    }
    private java.util.IdentityHashMap<Casualty, ListFacts> listFacts = new java.util.IdentityHashMap<>();

    /** The title, the board, the rows that the filter and the search let through, and what was hidden. */
    private void fillList(List<Casualty> all) {
        long start = SystemClock.uptimeMillis();
        List<ListEntry> entries = new ArrayList<>(all.size());
        String[] words = searchWords();
        final ListFilter.Snapshot lf = new ListFilter.Snapshot();
        java.util.IdentityHashMap<Casualty, ListFacts> facts = new java.util.IdentityHashMap<>();
        for (Casualty c : all) {
            ListFacts f = listFacts.get(c);
            if (f == null) {
                String handedTo = repo.handedTo(c.uid);
                f = new ListFacts(!handedTo.isEmpty(), repo.handedOverByMe(c.uid), haystack(c, handedTo));
            }
            facts.put(c, f);
            entries.add(new ListEntry(c, f.handed, f.mine, matches(f.hay, words)));
        }
        drawDraftLine();
        // Cards there is only a draft of are rows in their place, but in no count but that of the drafts.
        List<ListEntry> rows = entries;
        java.util.Set<Casualty> alone = Collections.newSetFromMap(new java.util.IdentityHashMap<Casualty, Boolean>());
        for (Draft d : draftsAlone()) alone.add(d.shown());
        if (!alone.isEmpty()) {
            rows = new ArrayList<>(entries);
            for (Casualty c : alone) rows.add(new ListEntry(c, false, false, matches(haystack(c, ""), words)));
            Collections.sort(rows, (a, b) -> CasualtyStore.ORDER.compare(a.c, b.c));
        }
        listFacts = facts;
        long scanned = SystemClock.uptimeMillis();

        listTop.removeAllViews();
        int dead = 0;
        for (Casualty c : all) if (c.status.isDead()) dead++;
        String sub = listWasLoading ? "" : dead == 0 ? s(R.string.recorded, all.size()) : s(R.string.recorded_with_dead, all.size(), dead);
        listTop.addView(header(s(R.string.casualties), sub),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        // The current incident sits beside the filter and is changed with one tap.
        LinearLayout.LayoutParams incLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        incLp.setMargins(0, 0, px(6), 0);
        listTop.addView(incidentButton(), incLp);
        LinearLayout.LayoutParams mapLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mapLp.setMargins(0, 0, px(6), 0);
        if (!all.isEmpty()) listTop.addView(mapButton(), mapLp);
        if (!all.isEmpty()) listTop.addView(filterButton(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Button full = fullScreenButton();
        if (full != null) {
            LinearLayout.LayoutParams fullLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            fullLp.setMargins(px(6), 0, 0, 0);
            listTop.addView(full, fullLp);
        }

        if (listWasLoading) listBoard.removeAllViews();
        else drawBoard(listBoard, entries, lf, all.isEmpty() ? null : this::refreshList);

        List<Object> items = new ArrayList<>();
        int shown = 0, found = 0;
        boolean deadHeading = false;
        boolean searching = words.length > 0;
        // The store sorts the dead last; they get their own heading so they are not mistaken for open casualties.
        for (ListEntry e : rows) {
            Casualty c = e.c;
            if (draftsOnly) {
                if (repo.draft(c.uid) == null) continue;
            } else {
                if (!lf.shows(c, e.handed, e.mine)) continue;
                if (!e.match) continue;
                if (boardPick != null && (!isOpen(c) || c.precedence != boardPick)) continue;
            }
            found++;
            if (c.status.isDead() && !deadHeading) {
                items.add(s(R.string.deceased_heading));
                deadHeading = true;
            }
            items.add(c);
            if (!alone.contains(c)) shown++;
        }
        listAdapter.set(items);
        // The map, when it follows the list, also takes the search and the board pick.
        final Tccc.Precedence pick = boardPick;
        final java.util.IdentityHashMap<Casualty, ListFacts> known = facts;
        repo.setMapNarrow(words.length == 0 && pick == null ? null : (c, to) -> {
            if (pick != null && (!isOpen(c) || c.precedence != pick)) return false;
            ListFacts f = known.get(c);
            return matches(f != null ? f.hay : haystack(c, to), words);
        });
        if (BuildConfig.DEBUG) Log.d(TAG, "list scan " + (scanned - start) + " ms, rows and board " + (SystemClock.uptimeMillis() - scanned) + " ms");

        listFoot.removeAllViews();
        if (all.isEmpty() || draftsOnly) return;
        if (boardPick != null) listFoot.addView(text(s(R.string.board_pick_showing, shown, boardPick.letter + "  " + precedenceLabel(boardPick)),
                13, false, Style.MUTED), margins(2, 0, 0, 6));
        else if (searching) listFoot.addView(text(found == 0 ? s(R.string.search_none, listQuery.trim()) : s(R.string.search_found, found),
                13, false, Style.MUTED), margins(2, 0, 0, 6));
        else if (ListFilter.active() || shown < all.size()) listFoot.addView(text(shown == 0 ? q(R.plurals.filter_none_match, all.size())
                : s(R.string.filter_showing, shown, all.size()), 13, false, Style.MUTED), margins(2, 0, 0, 6));
        // Hidden dead are always counted on screen, and one tap shows them again.
        int hiddenDead = 0;
        if (ListFilter.hideDeceased())
            for (ListEntry e : entries) if (e.c.status.isDead() && e.match && lf.shows(e.c, e.handed, e.mine, false, true)) hiddenDead++;
        if (hiddenDead > 0) listFoot.addView(quick(s(R.string.deceased_hidden, hiddenDead),
                () -> { ListFilter.setHideDeceased(false); relist(); }), margins(0, 0, 0, 6));
        // So are casualties hidden for being handed over: they may still need following up.
        int hiddenHanded = 0;
        if (ListFilter.hideHanded() || ListFilter.hideMineHanded())
            for (ListEntry e : entries)
                if (e.match && !lf.shows(e.c, e.handed, e.mine) && lf.shows(e.c, e.handed, e.mine, lf.hideDeceased, false)) hiddenHanded++;
        if (hiddenHanded > 0) listFoot.addView(quick(s(ListFilter.hideHanded() ? R.string.handed_all_hidden : R.string.handed_hidden, hiddenHanded),
                () -> { ListFilter.setHideHanded(false); ListFilter.setHideMineHanded(false); relist(); }), margins(0, 0, 0, 6));
    }

    /** Rows of the list: a casualty, or the heading above the dead. Rows are built when they come on screen. */
    private final class ListAdapter extends BaseAdapter {
        private List<Object> items = new ArrayList<>();

        void set(List<Object> items) { this.items = items; notifyDataSetChanged(); }

        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) { return items.get(position) instanceof Casualty ? 0 : 1; }
        @Override public boolean isEnabled(int position) { return false; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            Object item = items.get(position);
            if (item instanceof Casualty) return listRow((Casualty) item);
            TextView t = text((String) item, 13, true, Style.MUTED);
            t.setPadding(px(12), px(8), px(10), px(4));
            return t;
        }
    }

    /**
     * The A to E counts of open casualties that the filter and the search let through. Tapping a
     * letter shows only that precedence and tapping it again shows all; {@code refill} redraws
     * the list, or is null when there is nothing to list.
     */
    private void drawBoard(LinearLayout board, List<ListEntry> entries, ListFilter.Snapshot lf, final Runnable refill) {
        board.removeAllViews();
        int[] counts = new int[Tccc.Precedence.values().length];
        for (ListEntry e : entries)
            if (isOpen(e.c) && lf.shows(e.c, e.handed, e.mine) && e.match) counts[e.c.precedence.ordinal()]++;
        for (final Tccc.Precedence p : Tccc.Precedence.values()) {
            boolean picked = p == boardPick;
            int n = counts[p.ordinal()];
            TextView t = chip(p.letter + "  " + n, picked || (boardPick == null && n > 0) ? p.argb : Style.GREY);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(15);
            if (picked) t.setBackground(Style.round(p.argb, Style.TEXT, px(8), px(3)));
            if (refill != null) t.setOnClickListener(v -> { boardPick = boardPick == p ? null : p; refill.run(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(40), 1);
            lp.setMargins(px(2), 0, px(2), 0);
            board.addView(t, lp);
        }
    }

    /** The words typed in the search, lower case; none when nothing is typed. */
    private String[] searchWords() {
        String q = listQuery.trim().toLowerCase(java.util.Locale.ROOT);
        return q.isEmpty() ? new String[0] : q.split("\\s+");
    }

    /**
     * Whether a casualty fits what is typed in the search: every word, in any case, has to appear
     * in its label, name, unit, incident, the team it was handed over to, or the end of its uid.
     */
    private static boolean matches(String hay, String[] words) {
        for (String w : words) if (!hay.contains(w)) return false;
        return true;
    }

    /** The text the search looks in, lower case. */
    private static String haystack(Casualty c, String handedTo) {
        return (c.label() + " " + c.rosterId + " " + c.name + " " + c.unit + " " + c.incident + " "
                + handedTo + " " + c.uid).toLowerCase(java.util.Locale.ROOT);
    }


    // ------------------------------------------------------------------ overview

    /**
     * Counts per incident: cards, open casualties by precedence A to E, and casualties by status.
     * The current incident comes first, then the others by size, then cards with no incident.
     */
    void showOverview() {
        LinearLayout col = screen();
        overviewVisible = true;
        col.addView(backButton(R.string.back), margins(0, 0, 0, 8));
        List<Casualty> all = repo.store.sorted();
        List<String[]> known = knownIncidents();
        int named = 0;
        for (String[] k : known) if (!"0".equals(k[1])) named++;
        col.addView(header(s(R.string.overview_title), s(R.string.overview_sub, named, all.size())));
        if (all.isEmpty()) {
            col.addView(text(s(R.string.no_casualties), 15, true, Style.TEXT));
            return;
        }
        if (known.size() > 1 || (known.size() == 1 && hasNoIncident(all)))
            col.addView(overviewCard(s(R.string.overview_all), all, null));
        String cur = ListFilter.incident();
        for (String[] k : known) {
            List<Casualty> in = new ArrayList<>();
            for (Casualty c : all) if (k[0].equals(c.incident)) in.add(c);
            if (in.isEmpty() && !k[0].equals(cur)) continue;
            col.addView(overviewCard(k[0].equals(cur) ? s(R.string.overview_current, k[0]) : k[0], in, k[0]));
        }
        if (hasNoIncident(all)) {
            List<Casualty> in = new ArrayList<>();
            for (Casualty c : all) if (c.incident.isEmpty()) in.add(c);
            col.addView(overviewCard(s(R.string.incident_none), in, null));
        }
        col.addView(text(s(R.string.overview_note), 12, false, Style.MUTED));
    }

    private static boolean hasNoIncident(List<Casualty> all) {
        for (Casualty c : all) if (c.incident.isEmpty()) return true;
        return false;
    }

    /** One incident: total, open casualties per precedence, and a count per status. */
    private LinearLayout overviewCard(String title, List<Casualty> cards, final String incident) {
        LinearLayout card = card(title);
        int open = 0;
        int[] prec = new int[Tccc.Precedence.values().length];
        int[] status = new int[Tccc.Status.values().length];
        for (Casualty c : cards) {
            status[c.status.ordinal()]++;
            if (c.status.isOpen()) { open++; prec[c.precedence.ordinal()]++; }
        }
        card.addView(text(s(R.string.overview_total, cards.size(), open), 15, true, Style.TEXT));
        LinearLayout board = new LinearLayout(ctx);
        for (Tccc.Precedence p : Tccc.Precedence.values()) {
            int n = prec[p.ordinal()];
            TextView t = chip(p.letter + "  " + n, n > 0 ? p.argb : Style.GREY);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(14);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(34), 1);
            lp.setMargins(px(2), 0, px(2), 0);
            board.addView(t, lp);
        }
        card.addView(board, margins(0, 4, 0, 6));
        String[] names = arr(R.array.status_labels);
        for (Tccc.Status st : Tccc.Status.values()) {
            LinearLayout line = new LinearLayout(ctx);
            TextView name = text(names[st.ordinal()], 13, false, status[st.ordinal()] > 0 ? Style.TEXT : Style.MUTED);
            TextView n = text(String.valueOf(status[st.ordinal()]), 13, true, status[st.ordinal()] > 0 ? Style.TEXT : Style.MUTED);
            line.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            line.addView(n);
            card.addView(line);
        }
        if (incident != null) card.addView(quick(s(R.string.overview_open_list), () -> {
            if (!incident.equals(ListFilter.incident())) setIncident(incident);
            ListFilter.setAllIncidents(false);
            showList();
        }), margins(0, 6, 0, 0));
        return card;
    }

    private static boolean isOpen(Casualty c) { return c.status.isOpen(); }

    /** Filter button for the list header; blue while a filter is on. */
    /** Which markers the map shows; highlighted when it does not show every card. */
    private Button mapButton() {
        boolean on = MapShow.mode() != MapShow.ALL;
        Button b = button(s(on ? R.string.map_button_on : R.string.map_button),
                on ? Style.BLUE : Style.CARD, on ? 0 : Style.GREY, on ? Style.on(Style.BLUE) : Style.TEXT, this::mapDialog);
        b.setTextSize(13);
        return b;
    }

    private void mapDialog() {
        String[] names = { s(R.string.map_show_all), s(R.string.map_show_list), s(R.string.map_show_open) };
        new AlertDialog.Builder(dialogContext()).setTitle(s(R.string.map_show_title))
                .setSingleChoiceItems(names, MapShow.mode(), (d, which) -> {
                    MapShow.setMode(which);
                    d.dismiss();
                    repo.mapRuleChanged();
                    refreshList();
                })
                .setNegativeButton(s(R.string.cancel), null).show();
    }

    private Button filterButton() {
        boolean on = ListFilter.active();
        Button b = button(s(on ? R.string.filter_button_on : R.string.filter_button),
                on ? Style.BLUE : Style.CARD, on ? 0 : Style.GREY, on ? Style.on(Style.BLUE) : Style.TEXT, this::filterDialog);
        b.setTextSize(13);
        return b;
    }

    /**
     * Switches the pane between half the screen and all of it; shown on tablets only, where two
     * columns fit. Null on a phone.
     */
    private Button fullScreenButton() {
        if (fullScreen == null || MapView.getMapView().getContext().getResources().getConfiguration().smallestScreenWidthDp < 600) return null;
        final boolean on = fullScreen.on();
        Button b = button(s(on ? R.string.full_screen_exit : R.string.full_screen),
                on ? Style.BLUE : Style.CARD, on ? 0 : Style.GREY, on ? Style.on(Style.BLUE) : Style.TEXT, () -> fullScreen.set(!on));
        b.setTextSize(13);
        return b;
    }

    /** Shows {@code mi} on the map, leaving full screen first, which would cover it. */
    private void focusOnMap(MapItem mi) {
        if (fullScreen != null && fullScreen.on()) fullScreen.set(false);
        ATAKUtilities.scaleToFit(mi);
    }

    /**
     * The pane was shown again in another size. Its views were detached meanwhile, which hands the
     * map back its own choice and stops the clocks: take them up again.
     */
    void paneMoved() {
        root.post(() -> {
            if (detailUid != null) repo.setOpenCard(detailUid);
            if (listVisible) buildList();
            startClocks();
        });
    }

    /** Current incident for the list header; says when the list shows every incident. */
    private Button incidentButton() {
        String cur = ListFilter.incident();
        String label = cur.isEmpty() ? s(R.string.incident_button_unset)
                : ListFilter.allIncidents() ? s(R.string.incident_button_all, cur) : cur;
        Button b = button(label, Style.CARD, cur.isEmpty() ? Style.GREY : Style.BLUE, cur.isEmpty() ? Style.MUTED : Style.TEXT,
                () -> incidentDialog(this::relist));
        b.setTextSize(13);
        b.setMaxWidth(px(160));
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return b;
    }

    /**
     * Incidents named on the cards this device holds, its own and received ones, most cards first.
     * The current incident is listed even when no card carries it yet.
     */
    private List<String[]> knownIncidents() {
        java.util.Map<String, Integer> n = new java.util.HashMap<>();
        for (Casualty c : repo.store.sorted()) {
            if (c.incident.isEmpty()) continue;
            Integer was = n.get(c.incident);
            n.put(c.incident, was == null ? 1 : was + 1);
        }
        String cur = ListFilter.incident();
        if (!cur.isEmpty() && !n.containsKey(cur)) n.put(cur, 0);
        List<String[]> out = new ArrayList<>();
        for (java.util.Map.Entry<String, Integer> x : n.entrySet()) out.add(new String[] { x.getKey(), String.valueOf(x.getValue()) });
        java.util.Collections.sort(out, (p, q) -> {
            int d = Integer.parseInt(q[1]) - Integer.parseInt(p[1]);
            return d != 0 ? d : p[0].compareTo(q[0]);
        });
        return out;
    }

    /** Sets the current incident: typed, or picked from the incidents on cards already shared. */
    private void incidentDialog(final Runnable after) {
        Context dc = dialogContext();
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        final String cur = ListFilter.incident();
        final EditText typed = new EditText(dc);
        typed.setHint(s(R.string.hint_incident));
        typed.setText(cur);
        typed.setSingleLine(true);
        typed.setInputType(InputType.TYPE_CLASS_TEXT);
        l.addView(typed);
        TextView knownLabel = new TextView(dc);
        knownLabel.setText(s(R.string.incident_known));
        knownLabel.setPadding(0, px(10), 0, 0);
        l.addView(knownLabel);
        List<String[]> known = knownIncidents();
        if (known.isEmpty()) {
            TextView none = new TextView(dc);
            none.setText(s(R.string.incident_known_none));
            l.addView(none);
        } else {
            RadioGroup g = new RadioGroup(dc);
            for (final String[] k : known) {
                RadioButton rb = new RadioButton(dc);
                rb.setId(View.generateViewId());
                rb.setText(s(R.string.incident_count, k[0], Integer.parseInt(k[1])));
                rb.setChecked(k[0].equals(cur));
                // Picking fills the field, so the choice can still be edited before OK.
                rb.setOnClickListener(v -> { typed.setText(k[0]); typed.setSelection(k[0].length()); });
                g.addView(rb);
            }
            l.addView(g);
        }
        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        new AlertDialog.Builder(dc).setTitle(s(R.string.incident_current)).setView(sv)
                .setNegativeButton(s(R.string.cancel), null)
                .setNeutralButton(s(R.string.incident_clear), (d, w) -> { setIncident(""); after.run(); })
                .setPositiveButton(s(R.string.ok), (d, w) -> { setIncident(typed.getText().toString()); after.run(); })
                .show();
    }

    interface HandoverChoice { void on(String team, String at, String toUid); }

    /** A choice in a chooser: what is shown, what fills the field, and the device it names (or null). */
    private static final class Choice {
        final String shown, fill, uid;
        Choice(String shown, String fill, String uid) { this.shown = shown; this.fill = fill; this.uid = uid; }
    }

    /** What a chooser does with the choice made. */
    private interface Chosen { void on(Choice c); }

    /**
     * The receiving team and place for a handover, typed or chosen. Each field has its own
     * Choose button, which lists the teams (or places) from the settings, those used recently
     * and, for the team, the devices online; the choice fills that field and can still be edited.
     * The device is named only while the field still holds its callsign.
     */
    private void handoverDialog(String label, final HandoverChoice cb) { handoverDialog(label, null, cb); }

    /**
     * As {@link #handoverDialog(String, HandoverChoice)}; {@code replaces} lists the handovers in
     * force that the new one replaces, shown above the fields, or is null.
     */
    private void handoverDialog(String label, List<Entry> replaces, final HandoverChoice cb) {
        final Context dc = dialogContext();
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        if (replaces != null && !replaces.isEmpty()) {
            List<String> teams = new ArrayList<>();
            for (Entry e : replaces) teams.add(e.get("at").isEmpty() ? e.get("to") : e.get("to") + " @ " + e.get("at"));
            TextView now = new TextView(dc);
            now.setText(s(R.string.handover_replaces, join(teams, "  /  ")));
            now.setPadding(0, 0, 0, px(6));
            l.addView(now);
        }
        final EditText team = new EditText(dc);
        team.setHint(s(R.string.hint_handover_to));
        team.setSingleLine(true);
        team.setInputType(CAPS);
        final EditText at = new EditText(dc);
        at.setHint(s(R.string.hint_handover_at));
        at.setSingleLine(true);
        at.setInputType(TEXT);
        // The callsign and uid of the device last chosen.
        final String[] picked = { null, null };
        l.addView(fieldWithChooser(dc, team, () -> chooser(s(R.string.handover_pick_title_team), teamSections(), s(R.string.handover_pick_none), c -> {
            fill(team, c.fill);
            picked[0] = c.fill;
            picked[1] = c.uid;
        })));
        l.addView(fieldWithChooser(dc, at, () -> chooser(s(R.string.handover_pick_title_place), placeSections(), s(R.string.handover_pick_place_none),
                c -> fill(at, c.fill))));
        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        new AlertDialog.Builder(dc).setTitle(s(R.string.handover_title, label)).setView(sv)
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.add), (d, w) -> {
                    String t = str(team);
                    String uid = picked[1] != null && HandoverTeams.same(t, picked[0]) ? picked[1] : null;
                    cb.on(t, str(at), uid);
                }).show();
    }

    /** The team sections: from the settings, used recently, devices online. A team online is offered once, under the devices. */
    private List<Object[]> teamSections() {
        List<String> listed = HandoverList.teams();
        List<HandoverList.Peer> peers = HandoverList.peers();
        List<String> notRecent = new ArrayList<>(listed);
        for (HandoverList.Peer p : peers) notRecent.add(p.callsign);
        List<Object[]> out = new ArrayList<>();
        out.add(new Object[] { s(R.string.handover_pick_list), plain(listed) });
        out.add(new Object[] { s(R.string.handover_pick_recent), plain(repo.recentHandoverTeams(5, notRecent)) });
        List<Choice> online = new ArrayList<>();
        for (HandoverList.Peer p : peers)
            online.add(new Choice(p.current ? p.callsign : s(R.string.handover_peer_stale, p.callsign), p.callsign, p.uid));
        out.add(new Object[] { s(R.string.handover_pick_online), online });
        return out;
    }

    private List<Object[]> placeSections() {
        List<String> listed = HandoverList.places();
        List<Object[]> out = new ArrayList<>();
        out.add(new Object[] { s(R.string.handover_pick_places), plain(listed) });
        out.add(new Object[] { s(R.string.handover_pick_recent), plain(repo.recentHandoverPlaces(5, listed)) });
        return out;
    }

    private static List<Choice> plain(List<String> names) {
        List<Choice> out = new ArrayList<>();
        for (String n : names) out.add(new Choice(n, n, null));
        return out;
    }

    private static void fill(EditText field, String text) {
        field.setText(text);
        field.setSelection(text.length());
    }

    /** A field and, beside it, the button that opens its chooser. */
    private LinearLayout fieldWithChooser(Context dc, EditText field, final Runnable choose) {
        LinearLayout r = new LinearLayout(dc);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(field, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button b = new Button(dc);
        b.setText(s(R.string.handover_choose));
        b.setAllCaps(false);
        b.setOnClickListener(v -> choose.run());
        r.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    /**
     * A list of choices under section headings, each heading over a line; empty sections are left
     * out. Choosing one closes the list and hands the choice back. A search field above the list
     * narrows it as it is typed; it stays in view while the list scrolls.
     */
    @SuppressWarnings("unchecked")
    private void chooser(String title, final List<Object[]> sections, final String none, final Chosen chosen) {
        final Context dc = dialogContext();
        LinearLayout outer = new LinearLayout(dc);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(px(16), px(4), px(16), 0);
        final LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, 0, 0, px(8));
        final AlertDialog[] dlg = new AlertDialog[1];
        int total = 0;
        for (Object[] sec : sections) total += ((List<Choice>) sec[1]).size();
        final String[] query = { "" };
        final Runnable fill = () -> {
            l.removeAllViews();
            String q = query[0].trim().toLowerCase(java.util.Locale.ROOT);
            for (Object[] sec : sections) {
                List<Choice> items = new ArrayList<>();
                for (Choice c : (List<Choice>) sec[1]) if (q.isEmpty() || choiceMatches(c, q)) items.add(c);
                if (items.isEmpty()) continue;
                TextView h = new TextView(dc);
                h.setText(s(R.string.section_count, (String) sec[0], items.size()));
                h.setTextSize(13);
                h.setTypeface(null, android.graphics.Typeface.BOLD);
                h.setTextColor(Style.BLUE);
                h.setPadding(0, px(14), 0, px(4));
                l.addView(h);
                View line = new View(dc);
                line.setBackgroundColor(Style.BLUE);
                l.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(1)));
                for (final Choice c : items) {
                    TextView row = new TextView(dc);
                    row.setText(c.shown);
                    row.setTextSize(16);
                    oneLine(row, c.shown, false);
                    row.setPadding(px(8), px(9), px(8), px(9));
                    android.util.TypedValue tv = new android.util.TypedValue();
                    if (dc.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) row.setBackgroundResource(tv.resourceId);
                    row.setOnClickListener(v -> { chosen.on(c); if (dlg[0] != null) dlg[0].dismiss(); });
                    l.addView(row);
                }
            }
            if (l.getChildCount() == 0) {
                TextView v = new TextView(dc);
                v.setText(q.isEmpty() ? none : s(R.string.chooser_search_none, query[0].trim()));
                v.setPadding(0, px(12), 0, px(12));
                l.addView(v);
            }
        };
        if (total > 0) {
            EditText search = new EditText(dc);
            search.setHint(s(R.string.chooser_search_hint));
            search.setSingleLine(true);
            search.setInputType(InputType.TYPE_CLASS_TEXT);
            search.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence t, int a, int b, int n) { }
                @Override public void onTextChanged(CharSequence t, int a, int b, int n) { }
                @Override public void afterTextChanged(android.text.Editable t) { query[0] = t.toString(); fill.run(); }
            });
            outer.addView(search);
        }
        fill.run();
        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        outer.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        dlg[0] = new AlertDialog.Builder(dc).setTitle(title).setView(outer).setNegativeButton(s(R.string.cancel), null).show();
    }

    /** Every word typed appears in what the choice shows or fills in, in any case. */
    private static boolean choiceMatches(Choice c, String q) {
        String hay = (c.shown + " " + c.fill).toLowerCase(java.util.Locale.ROOT);
        for (String w : q.split("\\s+")) if (!hay.contains(w)) return false;
        return true;
    }

    /** A setting's name as the settings screen shows it. */
    private String settingName(String key) {
        switch (key) {
            case SettingsFile.INCIDENT: return s(R.string.incident_current);
            case SettingsFile.TEAMS: return s(R.string.handover_teams);
            case SettingsFile.PLACES: return s(R.string.handover_places);
            case SettingsFile.NATIONALITY: return s(R.string.nationality_default);
            case SettingsFile.TIME: return s(R.string.time_display);
            case SettingsFile.DD1380_PAGE: return s(R.string.dd1380_page);
            case SettingsFile.DD1380_LANG: return s(R.string.dd1380_lang);
            case SettingsFile.CATCH_UP: return s(R.string.catch_up_every);
            default: return s(R.string.language);
        }
    }

    /** A setting's value in one line: lists by count and first entries, empty as such. */
    private String settingValue(String key, String v) {
        if (SettingsFile.TEAMS.equals(key) || SettingsFile.PLACES.equals(key)) {
            List<String> l = io.github.vipersq.casualtykit.core.crdt.HandoverTeams.parse(v);
            if (l.isEmpty()) return s(R.string.share_empty);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < l.size() && i < 3; i++) sb.append(i == 0 ? "" : s(R.string.list_sep)).append(l.get(i));
            return s(R.string.share_list_value, l.size(), sb + (l.size() > 3 ? "…" : ""));
        }
        if (SettingsFile.TIME.equals(key)) return "zulu".equals(v) ? s(R.string.time_zulu) : s(R.string.time_local);
        if (SettingsFile.DD1380_PAGE.equals(key)) return "a4".equals(v) ? "A4" : "Letter";
        if (SettingsFile.DD1380_LANG.equals(key)) return dd1380Langs()[Dd1380Text.of(v).chinese() ? 1 : 0];
        if (SettingsFile.CATCH_UP.equals(key)) {
            return arr(R.array.catch_up_entries)[everyIndex(v)];
        }
        if (SettingsFile.LANGUAGE.equals(key)) {
            int i = java.util.Arrays.asList(Lang.TAGS).indexOf(v);
            String[] names = { s(R.string.language_follow), s(R.string.language_en), s(R.string.language_zh_tw) };
            return i < 0 ? v : names[i];
        }
        if (SettingsFile.NATIONALITY.equals(key) && !v.isEmpty()) {
            int i = io.github.vipersq.casualtykit.core.Nationalities.indexOfKey(v);
            String[] labels = arr(R.array.nationality_choice_labels);
            return i >= 0 && i < labels.length ? labels[i] : v;
        }
        return v.isEmpty() ? s(R.string.share_empty) : v;
    }

    /**
     * Picks the settings to export, then writes a .pref or a data package, or sends a data package
     * to people ATAK lets you choose. The language is left out by default: it is a personal choice.
     */
    private void exportDialog(final boolean send) {
        Context dc = dialogContext();
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        final Map<String, String> cur = PrefShare.current();
        final List<CheckBox> boxes = new ArrayList<>();
        // The note goes first: under the boxes the dialog buttons would hide it on a short screen.
        TextView note = new TextView(dc);
        note.setText(s(send ? R.string.share_send_note : R.string.share_export_note));
        note.setTextSize(12);
        note.setPadding(0, 0, 0, px(6));
        l.addView(note);
        for (String k : SettingsFile.KEYS) {
            CheckBox b = new CheckBox(dc);
            b.setText(s(R.string.setting_line, settingName(k), settingValue(k, cur.get(k))));
            b.setChecked(!SettingsFile.LANGUAGE.equals(k));
            b.setTag(k);
            boxes.add(b);
            l.addView(b);
        }
        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        AlertDialog.Builder b = new AlertDialog.Builder(dc).setTitle(s(send ? R.string.share_send : R.string.share_export)).setView(sv)
                .setNegativeButton(s(R.string.cancel), null);
        if (send) {
            b.setPositiveButton(s(R.string.share_pick_receivers), (d, w) -> {
                try { if (!PrefShare.send(MapView.getMapView().getContext(), ticked(boxes, cur))) toast(s(R.string.share_failed, "send")); }
                catch (Exception e) { toast(s(R.string.share_failed, e.getMessage())); }
            });
        } else {
            b.setPositiveButton(s(R.string.share_as_pref), (d, w) -> {
                try { savedDialog(PrefShare.writePref(ticked(boxes, cur))); }
                catch (Exception e) { toast(s(R.string.share_failed, e.getMessage())); }
            });
            b.setNeutralButton(s(R.string.share_as_dpk), (d, w) -> {
                try { savedDialog(PrefShare.writeDpk(ticked(boxes, cur))); }
                catch (Exception e) { toast(s(R.string.share_failed, e.getMessage())); }
            });
        }
        b.show();
    }

    /** Where an export went, in full: a toast would cut the path short. */
    private void savedDialog(File f) {
        new AlertDialog.Builder(dialogContext()).setTitle(s(R.string.share_saved_title))
                .setMessage(f.getAbsolutePath()).setPositiveButton(s(R.string.ok), null).show();
    }

    /** The settings whose boxes are ticked, with their values from {@code values}. */
    private static Map<String, String> ticked(List<CheckBox> boxes, Map<String, String> values) {
        Map<String, String> m = new java.util.LinkedHashMap<>();
        for (CheckBox x : boxes) if (x.isEnabled() && x.isChecked()) m.put((String) x.getTag(), values.get((String) x.getTag()));
        return m;
    }

    /** Lists the files that can be imported, newest first; choosing one shows what would change. */
    /** Export one card as DD Form 1380 (docs/plans/dd1380-export.md R4). Shows the privacy note once. */
    private void dd1380Dialog(final Casualty c) {
        if (!Dd1380Export.noticeSeen()) {
            new AlertDialog.Builder(dialogContext()).setTitle(s(R.string.dd1380_title))
                    .setMessage(s(R.string.dd1380_notice))
                    .setNegativeButton(s(R.string.cancel), null)
                    .setPositiveButton(s(R.string.ok), (d, w) -> { Dd1380Export.setNoticeSeen(); dd1380Dialog(c); })
                    .show();
            return;
        }
        Context dc = dialogContext();
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        TextView note = new TextView(dc);
        note.setText(s(R.string.dd1380_dialog_note));
        note.setTextSize(12);
        l.addView(note);

        final RadioGroup fmt = radios(dc, l, s(R.string.dd1380_format), new String[] { "PDF", "PNG", "JPEG" }, Dd1380Export.lastFormat());
        final RadioGroup page = radios(dc, l, s(R.string.dd1380_page), new String[] { "Letter", "A4" }, Dd1380Export.a4() ? 1 : 0);
        TextView pageNote = new TextView(dc);
        pageNote.setText(s(R.string.dd1380_page_note));
        pageNote.setTextSize(11);
        l.addView(pageNote);
        final RadioGroup lang = radios(dc, l, s(R.string.dd1380_lang), dd1380Langs(), Dd1380Text.ZH_TW.equals(Dd1380Export.lang()) ? 1 : 0);
        final RadioGroup action = radios(dc, l, s(R.string.dd1380_action),
                new String[] { s(R.string.dd1380_save), s(R.string.dd1380_share), s(R.string.dd1380_send) }, Dd1380Export.lastAction());

        TextView l4 = new TextView(dc);
        l4.setText(s(R.string.dd1380_last4));
        l4.setPadding(0, px(8), 0, 0);
        l.addView(l4);
        final EditText last4 = new EditText(dc);
        last4.setInputType(InputType.TYPE_CLASS_NUMBER);
        last4.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(4) });
        last4.setHint(s(R.string.dd1380_last4_hint));
        l.addView(last4);

        // A preview of the front, drawn off the UI thread (R4.3).
        TextView pv = new TextView(dc);
        pv.setText(s(R.string.dd1380_preview));
        pv.setPadding(0, px(8), 0, px(4));
        l.addView(pv);
        final android.widget.ImageView preview = new android.widget.ImageView(dc);
        preview.setAdjustViewBounds(true);
        preview.setBackgroundColor(0xFFFFFFFF);
        l.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final boolean newer = repo.isNewer(c.uid);
        // Drawn again when the language changes; only the latest drawing is shown.
        final int[] shown = { 0 };
        // The one on screen; given back when another takes its place or the dialog closes.
        final android.graphics.Bitmap[] current = new android.graphics.Bitmap[1];
        final AlertDialog[] dlgRef = new AlertDialog[1];
        final Runnable drawPreview = () -> {
            final int n = ++shown[0];
            final String lg = checked(lang) == 1 ? Dd1380Text.ZH_TW : Dd1380Text.EN;
            Dd1380Export.hold();
            new Thread(() -> {
                try {
                    final android.graphics.Bitmap b = Dd1380Export.bitmap(ctx, Dd1380Export.sheet(ctx, Dd1380Export.form(c, "", newer, lg)), 0, 110f);
                    root.post(() -> {
                        AlertDialog d = dlgRef[0];
                        if (n == shown[0] && d != null && d.isShowing() && root.isAttachedToWindow()) {
                            android.graphics.Bitmap was = current[0];
                            current[0] = b;
                            preview.setImageBitmap(b);
                            if (was != null) was.recycle();
                        } else {
                            b.recycle();
                        }
                    });
                } catch (Throwable e) {
                    Log.e("CasualtyKit", "DD1380 preview failed", e);
                } finally {
                    Dd1380Export.release();
                }
            }, "casualtykit-dd1380-preview").start();
        };

        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        final AlertDialog dlg = new AlertDialog.Builder(dc).setTitle(s(R.string.dd1380_title_card, c.label())).setView(sv)
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.dd1380_do), (d, w) -> {
                    final String l4v = last4.getText().toString().trim();
                    if (!l4v.isEmpty() && !l4v.matches("\\d{4}")) { toast(s(R.string.dd1380_last4_invalid)); return; }
                    final int fi = checked(fmt), ai = checked(action);
                    final boolean a4 = checked(page) == 1;
                    final String lg = checked(lang) == 1 ? Dd1380Text.ZH_TW : Dd1380Text.EN;
                    Dd1380Export.setLast(fi, ai);
                    Dd1380Export.setA4(a4);
                    Dd1380Export.setLang(lg);
                    final Dd1380Export.Format f = Dd1380Export.Format.values()[fi];
                    toast(s(R.string.dd1380_working));
                    // Before the dialog closes, so that the backgrounds are still there.
                    Dd1380Export.hold();
                    new Thread(() -> {
                        try {
                            final List<File> files = Dd1380Export.write(ctx, c, Dd1380Export.form(c, l4v, newer, lg), f, a4, Dd1380Export.folder());
                            root.post(() -> dd1380Done(c, files, f, ai));
                        } catch (Throwable e) {
                            Log.e("CasualtyKit", "DD1380 export failed", e);
                            root.post(() -> { if (root.isAttachedToWindow()) toast(s(R.string.dd1380_failed, String.valueOf(e.getMessage()))); });
                        } finally {
                            Dd1380Export.release();
                        }
                    }, "casualtykit-dd1380").start();
                }).create();
        dlgRef[0] = dlg;
        dlg.setOnDismissListener(d -> {
            preview.setImageDrawable(null);
            if (current[0] != null) { current[0].recycle(); current[0] = null; }
            Dd1380Export.release();
        });
        lang.setOnCheckedChangeListener((g, id) -> drawPreview.run());
        // Done only closes the keyboard here: the format and action are still to be checked.
        last4.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        last4.setSingleLine(true);
        dlg.show();
        Dd1380Export.hold();
        drawPreview.run();
    }

    /** The DD1380 form languages in picker order: English, then zh-TW. */
    /** The catch-up choice shown for a setting; an unknown value is the default, as {@link Digest#everyMs} reads it. */
    private static int everyIndex(String v) { int i = java.util.Arrays.asList(Digest.EVERY).indexOf(v); return i < 0 ? 1 : i; }

    private String[] dd1380Langs() { return new String[] { s(R.string.dd1380_lang_en), s(R.string.dd1380_lang_zh) }; }

    /**
     * The keyboard's Done key does what the dialog's OK button does, as the keyboard can cover the
     * buttons. (Shrinking the dialog instead left no room for the field on a phone held sideways.)
     */
    private static void doneIsOk(final AlertDialog d, EditText e) {
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        e.setSingleLine(true);
        e.setOnEditorActionListener((v, id, ev) -> {
            if (id != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            android.widget.Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
            if (ok != null) ok.performClick();
            return true;
        });
    }

    /** After the files are written: say where, then share or send them (R3.2-R3.4). */
    private void dd1380Done(Casualty c, List<File> files, Dd1380Export.Format f, int action) {
        if (!root.isAttachedToWindow()) return;
        Context dc = dialogContext();
        if (dc instanceof android.app.Activity) {
            android.app.Activity act = (android.app.Activity) dc;
            if (act.isFinishing() || act.isDestroyed()) return;
        }
        String subject = "DD1380 " + c.label();
        try {
            if (action == 1) { Dd1380Export.share(files, f, subject); return; }
            if (action == 2) {
                String name = files.get(0).getName().replaceAll("(-front)?\\.[a-z]+$", "");
                if (!Dd1380Export.send(files, name)) toast(s(R.string.dd1380_failed, "Mission Package"));
                return;
            }
        } catch (Exception e) {
            Log.e("CasualtyKit", "DD1380 share failed", e);
            toast(s(R.string.dd1380_failed, String.valueOf(e.getMessage())));
            return;
        }
        StringBuilder names = new StringBuilder();
        for (File x : files) names.append("\n").append(x.getName());
        new AlertDialog.Builder(dc).setTitle(s(R.string.dd1380_saved))
                .setMessage(s(R.string.dd1380_saved_in, files.get(0).getParent()) + names)
                .setNegativeButton(s(R.string.ok), null)
                .setPositiveButton(s(R.string.dd1380_open), (d, w) -> {
                    try { Dd1380Export.open(files.get(0), f); }
                    catch (Exception e) { toast(s(R.string.dd1380_failed, String.valueOf(e.getMessage()))); }
                }).show();
    }

    /** A titled row of radio buttons in a dialog. */
    private RadioGroup radios(Context dc, LinearLayout into, String title, String[] labels, int checked) {
        TextView t = new TextView(dc);
        t.setText(title);
        t.setPadding(0, px(8), 0, 0);
        into.addView(t);
        RadioGroup g = new RadioGroup(dc);
        g.setOrientation(LinearLayout.HORIZONTAL);
        int selected = Math.max(0, Math.min(labels.length - 1, checked));
        int checkId = View.NO_ID;
        for (int i = 0; i < labels.length; i++) {
            RadioButton b = new RadioButton(dc);
            b.setText(labels[i]);
            int id = View.generateViewId();
            b.setId(id);
            g.addView(b);
            if (i == selected) checkId = id;
        }
        if (checkId != View.NO_ID) g.check(checkId);
        into.addView(g);
        return g;
    }

    private static int checked(RadioGroup g) {
        int id = g.getCheckedRadioButtonId();
        View v = id == View.NO_ID ? null : g.findViewById(id);
        return Math.max(0, g.indexOfChild(v));
    }

    private boolean canShowDialog() {
        if (!root.isAttachedToWindow()) return false;
        Context dc = dialogContext();
        if (dc instanceof android.app.Activity) {
            android.app.Activity act = (android.app.Activity) dc;
            if (act.isFinishing() || act.isDestroyed()) return false;
        }
        return true;
    }

    private void importDialog() {
        new Thread(() -> {
            final List<File> files = PrefShare.candidates();
            root.post(() -> {
                if (!canShowDialog()) return;
                if (files.isEmpty()) {
                    new AlertDialog.Builder(dialogContext()).setTitle(s(R.string.share_import)).setMessage(s(R.string.share_no_files))
                            .setPositiveButton(s(R.string.ok), null).show();
                    return;
                }
                String[] names = new String[files.size()];
                File atakRoot = com.atakmap.coremap.filesystem.FileSystemUtils.getRoot();
                for (int i = 0; i < files.size(); i++) {
                    File f = files.get(i);
                    String where = f.getParentFile() == null ? "" : f.getParentFile().getAbsolutePath().replace(atakRoot.getAbsolutePath() + "/", "");
                    names[i] = f.getName() + "\n" + where + "  " + shownTime(f.lastModified());
                }
                new AlertDialog.Builder(dialogContext()).setTitle(s(R.string.share_import_pick))
                        .setItems(names, (d, i) -> importPreview(files.get(i)))
                        .setNegativeButton(s(R.string.cancel), null).show();
            });
        }, "casualtykit-pref-scan").start();
    }

    /**
     * What a file would change, setting by setting; only those ticked are applied. A list in the
     * file replaces the whole list here.
     */
    private void importPreview(final File f) {
        new Thread(() -> {
            Map<String, String> parsed = null;
            Exception err = null;
            try { parsed = PrefShare.read(f); }
            catch (Exception e) { err = e; }
            final Map<String, String> in = parsed;
            final Exception failed = err;
            root.post(() -> {
                if (!canShowDialog()) return;
                if (failed != null || in == null) { toast(s(R.string.share_not_pref, f.getName())); return; }
                if (in.isEmpty()) { toast(s(R.string.share_nothing, f.getName())); return; }
                showImportPreviewDialog(f, in);
            });
        }, "casualtykit-pref-read").start();
    }

    private void showImportPreviewDialog(final File f, final Map<String, String> in) {
        Context dc = dialogContext();
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        final Map<String, String> cur = PrefShare.current();
        final List<CheckBox> boxes = new ArrayList<>();
        int changes = 0;
        for (Map.Entry<String, String> e : in.entrySet()) {
            String k = e.getKey();
            boolean same = e.getValue().equals(cur.get(k));
            CheckBox b = new CheckBox(dc);
            b.setText(same ? s(R.string.share_same, settingName(k), settingValue(k, e.getValue()))
                    : s(R.string.share_change, settingName(k), settingValue(k, cur.get(k)), settingValue(k, e.getValue())));
            b.setChecked(!same);
            b.setEnabled(!same);
            b.setTag(k);
            if (!same) changes++;
            boxes.add(b);
            l.addView(b);
        }
        TextView note = new TextView(dc);
        note.setText(changes == 0 ? s(R.string.share_no_change) : s(R.string.share_import_note));
        note.setTextSize(12);
        note.setPadding(0, px(6), 0, 0);
        l.addView(note);
        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        AlertDialog.Builder b = new AlertDialog.Builder(dc).setTitle(s(R.string.share_import_title, f.getName())).setView(sv)
                .setNegativeButton(s(R.string.cancel), null);
        if (changes > 0) b.setPositiveButton(s(R.string.share_apply), (d, w) -> {
            Map<String, String> m = ticked(boxes, in);
            PrefShare.apply(m);
            if (m.containsKey(SettingsFile.LANGUAGE)) { res = Lang.resources(ctx); resTag = Lang.tag(); }
            toast(q(R.plurals.share_applied, m.size()));
            redrawSettings();
        });
        b.show();
    }

    private void setIncident(String name) {
        String n = name == null ? "" : name.trim();
        if (n.equals(ListFilter.incident())) return;
        ListFilter.setIncident(n);
        // A newly set incident starts with the list limited to it.
        ListFilter.setAllIncidents(false);
        toast(s(R.string.incident_saved));
    }

    /** Colour group (all, red, amber, green) and the two hide switches, applied on OK. */
    private void filterDialog() {
        Context dc = dialogContext();
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        final String cur = ListFilter.incident();
        TextView incLabel = new TextView(dc);
        incLabel.setText(s(R.string.filter_incident));
        l.addView(incLabel);
        final RadioGroup inc = new RadioGroup(dc);
        final RadioButton incThis = new RadioButton(dc), incAll = new RadioButton(dc);
        incThis.setId(View.generateViewId()); incAll.setId(View.generateViewId());
        incThis.setText(cur.isEmpty() ? s(R.string.filter_incident_unset) : s(R.string.filter_incident_this, cur));
        incAll.setText(s(R.string.filter_incident_all));
        incThis.setEnabled(!cur.isEmpty()); incAll.setEnabled(!cur.isEmpty());
        inc.addView(incThis); inc.addView(incAll);
        inc.check(ListFilter.allIncidents() || cur.isEmpty() ? incAll.getId() : incThis.getId());
        l.addView(inc);
        TextView colourLabel = new TextView(dc);
        colourLabel.setText(s(R.string.filter_colour));
        colourLabel.setPadding(0, px(8), 0, 0);
        l.addView(colourLabel);
        final RadioGroup colour = new RadioGroup(dc);
        int[] names = { R.string.filter_all, R.string.filter_red, R.string.filter_amber, R.string.filter_green };
        final int[] ids = new int[names.length];
        for (int g = 0; g < names.length; g++) {
            RadioButton rb = new RadioButton(dc);
            ids[g] = View.generateViewId();
            rb.setId(ids[g]);
            rb.setText(s(names[g]));
            colour.addView(rb);
        }
        colour.check(ids[ListFilter.colour()]);
        l.addView(colour);
        final CheckBox req = new CheckBox(dc);
        req.setText(s(R.string.hide_requested));
        req.setChecked(ListFilter.hideRequested());
        final CheckBox evac = new CheckBox(dc);
        evac.setText(s(R.string.hide_evacuated));
        evac.setChecked(ListFilter.hideEvacuated());
        final CheckBox deadBox = new CheckBox(dc);
        deadBox.setText(s(R.string.hide_deceased));
        deadBox.setChecked(ListFilter.hideDeceased());
        final CheckBox allHandedBox = new CheckBox(dc);
        allHandedBox.setText(s(R.string.hide_handed));
        allHandedBox.setChecked(ListFilter.hideHanded());
        final CheckBox handedBox = new CheckBox(dc);
        handedBox.setText(s(R.string.hide_mine_handed));
        handedBox.setChecked(ListFilter.hideMineHanded());
        l.addView(req);
        l.addView(evac);
        l.addView(deadBox);
        l.addView(allHandedBox);
        l.addView(handedBox);
        // Scrolls so the last switch is not cut off by the buttons on a short landscape screen.
        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        new AlertDialog.Builder(dc).setTitle(s(R.string.filter_title)).setView(sv)
                .setNegativeButton(s(R.string.cancel), null)
                .setNeutralButton(s(R.string.filter_clear), (d, w) -> {
                    ListFilter.setColour(ListFilter.ALL);
                    ListFilter.setHideRequested(false);
                    ListFilter.setHideEvacuated(false);
                    ListFilter.setHideDeceased(false);
                    ListFilter.setHideMineHanded(false);
                    ListFilter.setHideHanded(false);
                    ListFilter.setAllIncidents(true);
                    relist();
                })
                .setPositiveButton(s(R.string.ok), (d, w) -> {
                    for (int g = 0; g < ids.length; g++) if (ids[g] == colour.getCheckedRadioButtonId()) ListFilter.setColour(g);
                    ListFilter.setHideRequested(req.isChecked());
                    ListFilter.setHideEvacuated(evac.isChecked());
                    ListFilter.setHideDeceased(deadBox.isChecked());
                    ListFilter.setHideMineHanded(handedBox.isChecked());
                    ListFilter.setHideHanded(allHandedBox.isChecked());
                    if (!cur.isEmpty()) ListFilter.setAllIncidents(inc.getCheckedRadioButtonId() == incAll.getId());
                    relist();
                })
                .show();
    }

    // ------------------------------------------------------------------ settings

    /** How much of the space for photos is taken. */
    private String photoUse() {
        return s(R.string.photo_limit_use, PhotoLimit.text(repo.photosUsed()), PhotoLimit.text(PhotoLimit.bytes()))
                + (repo.photosFull() ? "\n" + s(R.string.photo_limit_reached) : "");
    }

    /** Builds the settings again where they are scrolled to; not when another screen took their place. */
    private void redrawSettings() {
        if (!settingsVisible) return;
        final int y = detailScrollY();
        showSettings();
        restoreDetailScroll(y);
    }

    /** One setting in the box of its group: its name, with a line above it from the second one on. */
    private void item(LinearLayout group, String title) {
        if (group.getChildCount() > 1) {
            View line = new View(ctx);
            line.setBackgroundColor(Style.STROKE);
            LinearLayout.LayoutParams lp = margins(0, 12, 0, 6);
            lp.height = px(1);
            group.addView(line, lp);
        }
        group.addView(text(title, 14, true, Style.TEXT));
    }

    private void note(LinearLayout group, String text) { group.addView(text(text, 12, false, Style.MUTED)); }

    /**
     * The settings, in groups; the page under ATAK Settings (casualtykit_preferences.xml) has the
     * same ones in the same order. Where there is room the groups sit in two columns, read down the
     * first and then the second, with what removes cards at the end.
     */
    void showSettings() {
        LinearLayout col = screen();
        settingsVisible = true;
        ((ButtonColumn) col).capToSectionColumn(px(SECTIONS_TWO_COLUMNS_DP), px(SECTIONS_GAP_DP));
        col.addView(backButton(R.string.back), margins(0, 0, 0, 8));
        col.addView(header(s(R.string.settings_title),
                s(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)));
        SectionGrid groups = new SectionGrid(ctx, px(SECTIONS_TWO_COLUMNS_DP), px(SECTIONS_GAP_DP));
        groups.add(generalSettings(), false);
        groups.add(cardSettings(), false);
        groups.add(photoSettings(), false);
        groups.add(handoverSettings(), true);
        groups.add(dd1380Settings(), true);
        groups.add(syncSettings(), true);
        groups.add(dataSettings(), true);
        col.addView(groups, margins(0, 0, 0, 10));
    }

    private View generalSettings() {
        LinearLayout g = card(s(R.string.settings_general));
        item(g, s(R.string.language));
        String[] names = { s(R.string.language_follow), s(R.string.language_en), s(R.string.language_zh_tw) };
        g.addView(picker(s(R.string.language), names, Lang.index(), i -> {
            Lang.set(Lang.TAGS[i]);
            res = Lang.resources(ctx);
            resTag = Lang.tag();
            toast(s(R.string.language_changed));
            redrawSettings();
        }));
        note(g, s(R.string.language_note));
        item(g, s(R.string.time_display));
        g.addView(picker(s(R.string.time_display), new String[] { s(R.string.time_local), s(R.string.time_zulu) }, TimeDisplay.index(), TimeDisplay::set));
        note(g, s(R.string.time_note));
        return g;
    }

    private View cardSettings() {
        LinearLayout g = card(s(R.string.settings_cards));
        item(g, s(R.string.nationality_default));
        g.addView(picker(s(R.string.nationality_default), arr(R.array.nationality_choice_labels), CardDefaults.nationality(s(R.string.nationality_default_key)), CardDefaults::setNationality));
        note(g, s(R.string.nationality_default_note));
        item(g, s(R.string.incident_current));
        String incident = ListFilter.incident();
        g.addView(text(incident.isEmpty() ? s(R.string.incident_none) : incident, 15, true, Style.TEXT));
        note(g, s(R.string.incident_note));
        g.addView(secondary(s(R.string.incident_change), () -> incidentDialog(this::redrawSettings)), margins(0, 6, 0, 0));
        item(g, s(R.string.burn_marking));
        g.addView(picker(s(R.string.burn_marking), arr(R.array.burn_marking_entries), BurnMarking.index(), BurnMarking::set));
        note(g, s(R.string.burn_marking_note));
        return g;
    }

    private View photoSettings() {
        LinearLayout g = card(s(R.string.section_photos));
        item(g, s(R.string.photo_reminder));
        g.addView(picker(s(R.string.photo_reminder), arr(R.array.photo_reminder_entries), PhotoReminder.index(), PhotoReminder::set));
        note(g, s(R.string.photo_reminder_note));
        item(g, s(R.string.photo_limit));
        final TextView use = text(photoUse(), 15, true, Style.TEXT);
        g.addView(use);
        g.addView(picker(s(R.string.photo_limit), arr(R.array.photo_limit_entries), PhotoLimit.index(), i -> {
            int was = PhotoLimit.index();
            PhotoLimit.set(i);
            use.setText(photoUse());
            photosOver(PhotoLimit.over(res, was, i, repo.photosUsed()));
        }));
        note(g, s(R.string.photo_limit_note));
        item(g, s(R.string.photos_remove));
        g.addView(danger(s(R.string.photos_remove_unneeded), () -> findPhotos(AttachmentStore.Removal.UNNEEDED)), margins(0, 3, 0, 0));
        g.addView(danger(s(R.string.photos_remove_old), this::findOldPhotos), margins(0, 6, 0, 0));
        g.addView(danger(s(R.string.photos_remove_all), () -> findPhotos(AttachmentStore.Removal.ALL)), margins(0, 6, 0, 0));
        note(g, s(R.string.photos_remove_note));
        return g;
    }

    private View handoverSettings() {
        LinearLayout g = card(s(R.string.section_handover));
        item(g, s(R.string.handover_teams));
        listLines(g, HandoverList.teams(), s(R.string.handover_teams_none));
        note(g, s(R.string.handover_teams_note));
        g.addView(secondary(s(R.string.handover_teams_edit), () -> listDialog(s(R.string.handover_teams), s(R.string.hint_handover_teams),
                HandoverList.teams(), HandoverList::setTeams)), margins(0, 6, 0, 0));
        item(g, s(R.string.handover_places));
        listLines(g, HandoverList.places(), s(R.string.handover_places_none));
        note(g, s(R.string.handover_places_note));
        g.addView(secondary(s(R.string.handover_teams_edit), () -> listDialog(s(R.string.handover_places), s(R.string.hint_handover_places),
                HandoverList.places(), HandoverList::setPlaces)), margins(0, 6, 0, 0));
        return g;
    }

    private View dd1380Settings() {
        LinearLayout dd = card(s(R.string.dd1380_title));
        dd.addView(picker(s(R.string.dd1380_page), new String[] { "Letter", "A4" }, Dd1380Export.a4() ? 1 : 0, i -> Dd1380Export.setA4(i == 1)));
        dd.addView(picker(s(R.string.dd1380_lang), dd1380Langs(), Dd1380Text.ZH_TW.equals(Dd1380Export.lang()) ? 1 : 0,
                i -> Dd1380Export.setLang(i == 1 ? Dd1380Text.ZH_TW : Dd1380Text.EN)), margins(0, 6, 0, 0));
        String mine = Dd1380Export.myLast4();
        final TextView mineView = text(s(R.string.dd1380_my_last4_value, mine.isEmpty() ? s(R.string.share_empty) : mine), 15, true, Style.TEXT);
        dd.addView(mineView);
        note(dd, s(R.string.dd1380_settings_note));
        dd.addView(secondary(s(R.string.dd1380_my_last4_edit), () -> {
            Context dc = dialogContext();
            final EditText e = new EditText(dc);
            e.setInputType(InputType.TYPE_CLASS_NUMBER);
            e.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(4) });
            e.setText(Dd1380Export.myLast4());
            AlertDialog dlg = new AlertDialog.Builder(dc).setTitle(s(R.string.dd1380_my_last4)).setView(e)
                    .setNegativeButton(s(R.string.cancel), null)
                    .setPositiveButton(s(R.string.ok), (d, w) -> {
                        String v = e.getText().toString().trim();
                        if (!v.isEmpty() && !v.matches("\\d{4}")) { toast(s(R.string.dd1380_last4_invalid)); return; }
                        Dd1380Export.setMyLast4(v);
                        mineView.setText(s(R.string.dd1380_my_last4_value, v.isEmpty() ? s(R.string.share_empty) : v));
                    }).create();
            doneIsOk(dlg, e);
            dlg.show();
        }), margins(0, 6, 0, 0));
        return dd;
    }

    private View syncSettings() {
        LinearLayout g = card(s(R.string.settings_sync));
        // Ask the devices online to send what this one missed (ADR 0002); also done on its own.
        item(g, s(R.string.catch_up_title));
        g.addView(picker(s(R.string.catch_up_every), arr(R.array.catch_up_entries), everyIndex(Repo.catchUp()), i -> Repo.setCatchUp(Digest.EVERY[i])));
        note(g, s(R.string.catch_up_note));
        g.addView(secondary(s(R.string.catch_up_button),
                () -> toast(s(repo.sendDigest("button") ? R.string.catch_up_sent : R.string.catch_up_no_link))), margins(0, 6, 0, 0));
        // Settings shared as an ATAK preference file or data package, so a team uses one set of lists.
        item(g, s(R.string.share_title));
        note(g, s(R.string.share_note));
        g.addView(row(
                secondary(s(R.string.share_export), () -> exportDialog(false)),
                secondary(s(R.string.share_import), this::importDialog)), margins(0, 6, 0, 0));
        g.addView(secondary(s(R.string.share_send), () -> exportDialog(true)), margins(0, 6, 0, 0));
        return g;
    }

    private View dataSettings() {
        LinearLayout g = card(s(R.string.settings_data));
        // Cards an earlier version left here, which merge only once they are updated.
        final int old = repo.oldFormatCount();
        if (old > 0) {
            item(g, s(R.string.old_format_title));
            note(g, s(R.string.old_format_note));
            g.addView(secondary(s(R.string.old_format_button, old), () -> new AlertDialog.Builder(dialogContext())
                    .setTitle(s(R.string.old_format_button, old))
                    .setMessage(s(R.string.old_format_confirm))
                    .setNegativeButton(s(R.string.cancel), null)
                    .setPositiveButton(s(R.string.old_format_do), (d, w) -> { toast(s(R.string.old_format_done, repo.convertOldFormat())); redrawSettings(); })
                    .show()), margins(0, 8, 0, 0));
        }
        // Clearing the device after an incident or an exercise.
        item(g, s(R.string.remove_data));
        final String incident = ListFilter.incident();
        final List<Casualty> here = repo.store.sorted();
        int in = 0;
        for (Casualty c : here) if (!incident.isEmpty() && incident.equals(c.incident)) in++;
        final int nDrafts = repo.drafts().size(), nIncident = in, nAll = here.size();
        Button drafts = danger(s(R.string.remove_drafts, nDrafts), this::confirmRemoveDrafts);
        drafts.setEnabled(nDrafts > 0);
        g.addView(drafts);
        g.addView(text(s(R.string.remove_drafts_note), 12, false, Style.MUTED), margins(0, 6, 0, 10));
        if (!incident.isEmpty()) {
            Button b = danger(s(R.string.remove_incident, incident, nIncident), () -> confirmRemove(incident, nIncident));
            b.setEnabled(nIncident > 0);
            g.addView(b, margins(0, 0, 0, 6));
        }
        Button b = danger(s(R.string.remove_all, nAll), () -> confirmRemove(null, nAll));
        b.setEnabled(nAll > 0);
        g.addView(b);
        g.addView(text(s(R.string.remove_note), 12, false, Style.MUTED), margins(0, 6, 0, 0));
        g.addView(danger(s(R.string.remove_everything), this::confirmRemoveEverything), margins(0, 10, 0, 0));
        g.addView(text(s(R.string.remove_everything_note), 12, false, Style.MUTED), margins(0, 6, 0, 0));
        return g;
    }

    // ------------------------------------------------------------------ removing photos

    /** How old a photo is to be to count as old, in days. */
    private static final int[] PHOTO_DAYS = { 30, 90, 180 };

    /** "12 photos, 5 MB". */
    private String photosFound(AttachmentStore.Found f) { return res.getQuantityString(R.plurals.photos_found, f.shas.size(), f.shas.size(), PhotoLimit.text(f.bytes)); }

    /** Whether what was found can be asked about; says why not. */
    private boolean canAsk(AttachmentStore.Found f) {
        // The user went on to something else while the files were counted.
        if (!settingsVisible || !root.isAttachedToWindow()) return false;
        if (f == null) toast(s(R.string.photos_not_known));
        return f != null;
    }

    /** After a lower limit was chosen: that there are more photos than it allows, and the way to the removals. Removes nothing itself. */
    private void photosOver(String message) {
        if (message == null) return;
        String[] ways = { s(R.string.photos_remove_unneeded), s(R.string.photos_remove_old), s(R.string.photos_remove_all) };
        new AlertDialog.Builder(dialogContext())
                .setTitle(s(R.string.photo_over_title))
                .setMessage(message)
                .setNegativeButton(s(R.string.photo_over_keep), null)
                .setPositiveButton(s(R.string.photo_over_remove), (d, w) -> choose(s(R.string.photos_remove), ways, i -> {
                    if (i == 0) findPhotos(AttachmentStore.Removal.UNNEEDED);
                    else if (i == 1) findOldPhotos();
                    else findPhotos(AttachmentStore.Removal.ALL);
                }))
                .show();
    }

    private void findPhotos(final AttachmentStore.Removal what) {
        repo.findPhotos(what, 0, f -> {
            if (!canAsk(f)) return;
            if (f.shas.isEmpty()) toast(s(what == AttachmentStore.Removal.ALL ? R.string.photos_none : R.string.photos_none_unneeded));
            else confirmPhotos(what, 0, f);
        });
    }

    /** Counts the photos of every age offered, then asks which. */
    private void findOldPhotos() {
        final List<AttachmentStore.Found> found = new ArrayList<>();
        for (final int days : PHOTO_DAYS) repo.findPhotos(AttachmentStore.Removal.OLD, days, f -> {
            found.add(f);
            // They come in the order asked for.
            if (found.size() < PHOTO_DAYS.length || !canAsk(f) || found.contains(null)) return;
            String[] ages = new String[PHOTO_DAYS.length];
            for (int i = 0; i < ages.length; i++) ages[i] = s(R.string.photos_older, PHOTO_DAYS[i], photosFound(found.get(i)));
            choose(s(R.string.photos_remove_old), ages, i -> {
                if (found.get(i).shas.isEmpty()) toast(s(R.string.photos_none_old, PHOTO_DAYS[i]));
                else confirmPhotos(AttachmentStore.Removal.OLD, PHOTO_DAYS[i], found.get(i));
            });
        });
    }

    private void confirmPhotos(final AttachmentStore.Removal what, final int days, final AttachmentStore.Found f) {
        String text = what == AttachmentStore.Removal.UNNEEDED ? s(R.string.photos_unneeded_message)
                : what == AttachmentStore.Removal.OLD ? s(R.string.photos_old_message, days) : s(R.string.photos_all_message);
        if (what == AttachmentStore.Removal.UNNEEDED && f.waiting > 0) text += "\n\n" + q(R.plurals.photos_waiting, f.waiting);
        if (f.drafts > 0) text += "\n\n" + q(R.plurals.photos_of_drafts, f.drafts);
        new AlertDialog.Builder(dialogContext())
                .setTitle(s(R.string.photos_remove_title, photosFound(f)))
                .setMessage(text + "\n\n" + s(R.string.photos_remove_message))
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.remove), (d, w) -> repo.removePhotos(what, days, f, gone -> {
                    if (!root.isAttachedToWindow()) return;
                    toast(gone == null ? s(R.string.photos_not_known) : s(R.string.photos_removed, photosFound(gone)));
                    redrawSettings();
                }))
                .show();
    }

    /** A settings list shown one entry per line, in its order, each cut to one line. */
    private void listLines(LinearLayout card, List<String> list, String none) {
        if (list.isEmpty()) { card.addView(text(none, 15, true, Style.TEXT)); return; }
        for (int i = 0; i < list.size(); i++) {
            TextView t = text((i + 1) + ".  " + list.get(i), 15, true, Style.TEXT);
            oneLine(t, list.get(i), true);
            card.addView(t);
        }
    }

    interface ListSaver { void save(String text); }

    /**
     * Edits a list kept in the settings (handover teams or places), in the order offered: add an
     * entry at the bottom, move one up or down, or remove it. Nothing is kept until OK.
     */
    private void listDialog(String title, String hint, List<String> current, final ListSaver saver) {
        final Context dc = dialogContext();
        final List<String> items = new ArrayList<>(current);
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        final LinearLayout rows = new LinearLayout(dc);
        rows.setOrientation(LinearLayout.VERTICAL);
        l.addView(rows);
        final Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            rows.removeAllViews();
            if (items.isEmpty()) {
                TextView none = new TextView(dc);
                none.setText(s(R.string.list_empty));
                none.setPadding(0, px(8), 0, px(8));
                rows.addView(none);
            }
            for (int i = 0; i < items.size(); i++) {
                final int at = i;
                LinearLayout r = new LinearLayout(dc);
                r.setOrientation(LinearLayout.HORIZONTAL);
                r.setGravity(Gravity.CENTER_VERTICAL);
                TextView name = new TextView(dc);
                name.setText((i + 1) + ".  " + items.get(i));
                name.setTextSize(16);
                oneLine(name, items.get(i), true);
                r.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                r.addView(listButton(dc, "▲", s(R.string.list_up), i > 0, () -> { items.add(at - 1, items.remove(at)); draw[0].run(); }));
                r.addView(listButton(dc, "▼", s(R.string.list_down), i < items.size() - 1, () -> { items.add(at + 1, items.remove(at)); draw[0].run(); }));
                r.addView(listButton(dc, "✕", s(R.string.list_remove), true, () -> { items.remove(at); draw[0].run(); }));
                rows.addView(r);
            }
        };
        draw[0].run();
        LinearLayout add = new LinearLayout(dc);
        add.setOrientation(LinearLayout.HORIZONTAL);
        add.setGravity(Gravity.CENTER_VERTICAL);
        final EditText entry = new EditText(dc);
        entry.setHint(hint);
        entry.setSingleLine(true);
        entry.setInputType(CAPS);
        add.addView(entry, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button addButton = new Button(dc);
        addButton.setText(s(R.string.add));
        addButton.setAllCaps(false);
        addButton.setOnClickListener(v -> {
            String t = str(entry);
            if (t.isEmpty()) return;
            boolean dup = false;
            for (String x : items) if (HandoverTeams.same(x, t)) dup = true;
            // A name already listed, whatever its case, is not added twice; say so and keep the text.
            if (dup) { toast(s(R.string.list_duplicate, t)); return; }
            items.add(t);
            entry.setText("");
            draw[0].run();
        });
        add.addView(addButton);
        l.addView(add, margins(0, 8, 0, 0));
        final ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        // The field to add with is under the list, so a long list opens scrolled to it.
        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
        new AlertDialog.Builder(dc).setTitle(title).setView(sv)
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.ok), (d, w) -> {
                    // A name typed but not added yet is kept too.
                    String pending = str(entry);
                    boolean listed = false;
                    for (String x : items) if (HandoverTeams.same(x, pending)) listed = true;
                    if (!pending.isEmpty() && !listed) items.add(pending);
                    saver.save(HandoverTeams.join(items));
                    toast(s(R.string.handover_teams_saved));
                    redrawSettings();
                }).show();
    }

    private Button listButton(Context dc, String glyph, String description, boolean enabled, final Runnable action) {
        Button b = new Button(dc);
        b.setText(glyph);
        b.setContentDescription(description);
        b.setEnabled(enabled);
        b.setMinWidth(0);
        b.setMinimumWidth(px(48));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void confirmRemoveDrafts() {
        List<Draft> all = repo.drafts();
        int fresh = 0;
        for (Draft d : all) if (d.isNew) fresh++;
        new AlertDialog.Builder(dialogContext())
                .setTitle(s(R.string.remove_drafts_title, all.size()))
                .setMessage(s(R.string.remove_drafts_message) + (fresh == 0 ? "" : "\n\n" + q(R.plurals.remove_drafts_new, fresh)) + photosGoToo(all))
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.remove), (d, w) -> {
                    taker.drop(null);
                    toast(s(R.string.removed_drafts, repo.dropDrafts()));
                    if (listVisible) refreshList();
                    redrawSettings();
                })
                .show();
    }

    /** What a question about removing cards adds when edits not saved go too. */
    private String draftsGoToo(String incident) {
        int n = repo.draftsIn(incident).size();
        return n == 0 ? "" : "\n\n" + q(R.plurals.remove_with_drafts, n);
    }

    private void confirmRemove(final String incident, int n) {
        new AlertDialog.Builder(dialogContext())
                .setTitle(incident == null ? s(R.string.remove_all_title, n) : s(R.string.remove_incident_title, incident, n))
                .setMessage(s(R.string.remove_message) + draftsGoToo(incident))
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.remove), (d, w) -> {
                    toast(s(R.string.removed, repo.deleteIncident(incident)));
                    redrawSettings();
                })
                .show();
    }

    /** Full removal: a dialog that says what goes, then a second one to confirm. */
    private void confirmRemoveEverything() {
        new AlertDialog.Builder(dialogContext())
                .setTitle(s(R.string.remove_everything_title))
                .setMessage(s(R.string.remove_everything_message) + draftsGoToo(null))
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.remove_everything_next), (d, w) ->
                        new AlertDialog.Builder(dialogContext())
                                .setTitle(s(R.string.remove_everything_confirm_title))
                                .setMessage(s(R.string.remove_everything_confirm))
                                .setNegativeButton(s(R.string.cancel), null)
                                .setPositiveButton(s(R.string.remove_everything_do), (d2, w2) -> {
                                    taker.drop(null);
                                    repo.removeEverything(n -> {
                                        if (!root.isAttachedToWindow()) return;
                                        toast(q(R.plurals.removed_everything, n));
                                        redrawSettings();
                                    });
                                    redrawSettings();
                                })
                                .show())
                .show();
    }

    // ------------------------------------------------------------------ labels

    private String s(int id, Object... args) { return args.length == 0 ? res.getString(id) : res.getString(id, args); }
    /** A count in words: {@code n} picks the plural form and fills the first placeholder. */
    private String q(int id, int n) { return res.getQuantityString(id, n, n); }
    private String[] arr(int id) { return res.getStringArray(id); }
    private String label(int arrayId, Enum<?> e) { return arr(arrayId)[e.ordinal()]; }
    /**
     * A time for reading on screen, as chosen in the settings: device-local date and time, e.g.
     * "Dec 11, 14:32" or "12月11日 14:32", or the Zulu date-time group. Reports (MIST, 9-line, CoT)
     * keep the Zulu DTG whatever is chosen.
     */
    private String shownTime(long t) {
        if (t <= 0) return s(R.string.unknown_short);
        if (TimeDisplay.zulu()) return Readout.dtg(t);
        Locale loc = res.getConfiguration().locale;
        String pattern = android.text.format.DateFormat.getBestDateTimePattern(loc, "MMMdHHmm");
        return new SimpleDateFormat(pattern, loc).format(new Date(t));
    }
    private String precedenceLabel(Tccc.Precedence p) { return label(R.array.precedence_labels, p); }
    /** Picker entries with the 9-line letter first, e.g. "A  Urgent", so A to E can be read at a glance. */
    private String[] precedenceOptions() {
        String[] names = arr(R.array.precedence_labels);
        String[] out = new String[names.length];
        for (Tccc.Precedence p : Tccc.Precedence.values()) out[p.ordinal()] = p.letter + "  " + names[p.ordinal()];
        return out;
    }
    private String typeLabel(Tccc.PatientType p) { return label(R.array.patient_type_labels, p); }
    /** Status names as shown to the user; DECEASED is the civilian term, KIA the military one. */
    private String statusLabel(Tccc.Status st) { return label(R.array.status_labels, st); }
    private String elapsed(long from, long now) {
        long min = Math.max(0, (now - from) / 60000L);
        return min < 60 ? s(R.string.elapsed_min, min) : s(R.string.elapsed_h_min, min / 60, min % 60);
    }
    /** Label for a stored English value from a fixed list; values typed by the user are shown as stored. */
    private String fromList(String value, String[] english, int labelsId) {
        String[] labels = arr(labelsId);
        for (int i = 0; i < english.length && i < labels.length; i++) if (english[i].equals(value)) return labels[i];
        return value;
    }
    private String txLabel(String code) { return fromList(code, TX_CODES, R.array.tx_code_labels); }
    /** Translates a BodyMap region name such as "L upper arm (back)"; other text is returned as it is. */
    private String place(String loc) {
        String rest = loc, side = "", back = "";
        if (rest.endsWith(" (back)")) { back = s(R.string.back_suffix); rest = rest.substring(0, rest.length() - 7); }
        if (rest.startsWith("R ")) { side = s(R.string.side_right); rest = rest.substring(2); }
        else if (rest.startsWith("L ")) { side = s(R.string.side_left); rest = rest.substring(2); }
        for (int i = 0; i < BODY_WORDS.length; i++)
            if (BODY_WORDS[i].equals(rest)) return side + s(BODY_LABELS[i]) + back;
        return loc;
    }
    private String injuryLabel(Injury i) {
        String type = fromList(i.type, INJURY_TYPES, R.array.injury_type_labels);
        if (i.isBurn() && i.burnPct >= 0)
            type = s(R.string.burn_type, type, Burns.fmt(i.burnPct), i.burnDepth == null ? "" : label(R.array.burn_depth_labels, i.burnDepth)).trim();
        return s(R.string.injury_summary, type, place(i.location)).trim();
    }
    private String treatmentLabel(Treatment t) {
        String detail = fromList(t.detail, TQ_SITES, R.array.tq_site_labels);
        return detail.isEmpty() ? txLabel(t.code) : txLabel(t.code) + " (" + detail + ")";
    }

    private View listRow(final Casualty c) {
        final boolean dead = c.status.isDead();
        final int colour = dead ? Tccc.DEAD_ARGB : isOpen(c) ? c.precedence.argb : Style.GREY;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBaselineAligned(false);
        // In two columns the row of the card open beside the list is marked.
        boolean open = split && (c.uid.equals(detailUid) || editing != null && c.uid.equals(editing.c.uid));
        final Draft draft = repo.draft(c.uid);
        final boolean alone = draft != null && repo.store.get(c.uid) == null;
        row.setBackground(Style.pressable(Style.CARD, open ? Style.BLUE : draft != null ? Style.DRAFT : Style.STROKE, px(10), px(open ? 3 : draft != null ? 2 : 1)));
        row.setOnClickListener(v -> leaveDetail(() -> {
            rememberListPlace();
            Draft d = repo.draft(c.uid);
            if (d != null && repo.store.get(c.uid) == null) openDraft(d);
            else showCard(copy(c), false);
            if (split && listAdapter != null) listAdapter.notifyDataSetChanged();
        }));

        TextView badge = dead ? text(s(c.status == Tccc.Status.KIA ? R.string.badge_kia : R.string.badge_deceased), 13, true, 0xFFFFFFFF)
                : text(String.valueOf(c.precedence.letter), 22, true, Style.on(colour));
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(Style.round(colour, dead ? Style.MUTED : 0, px(8), dead ? px(1) : 0));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(px(46), ViewGroup.LayoutParams.MATCH_PARENT);
        blp.setMargins(px(8), px(8), px(4), px(8));
        row.addView(badge, blp);

        LinearLayout body = column();
        body.setPadding(px(6), px(8), px(8), px(8));
        body.addView(text(c.label() + (c.name.isEmpty() ? "" : "   " + c.name), 16, true, Style.TEXT));
        body.addView(text(dead ? statusLabel(c.status) : precedenceLabel(c.precedence) + "  ·  " + typeLabel(c.patientType)
                + (c.status == Tccc.Status.ACTIVE ? "" : "  ·  " + statusLabel(c.status)), 12, false, Style.MUTED));
        Vitals v = c.latestVitals();
        body.addView(text(v == null ? s(R.string.no_vitals) : v.summary(), 13, false, v == null ? Style.MUTED : Style.TEXT));

        LinearLayout chips = new LinearLayout(ctx);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        if (draft != null) chips.addView(chip(s(!alone ? R.string.draft_chip : draft.isNew ? R.string.draft_chip_new : R.string.draft_chip_withdrawn), Style.DRAFT), chipParams());
        final TextView age = chip("", Style.GREY);
        chips.addView(age, chipParams());
        final Treatment tq = c.earliestTourniquet();
        final TextView tqChip = tq == null ? null : chip("", Style.AMBER);
        if (tqChip != null) chips.addView(tqChip, chipParams());
        // The injury count before the incident: when the row is too narrow, the last chip is cut short.
        if (!c.injuries.isEmpty()) chips.addView(chip(res.getQuantityString(R.plurals.injury_count, c.injuries.size(), c.injuries.size()), Style.BLUE), chipParams());
        String cur = ListFilter.incident();
        if (!c.incident.isEmpty() && !c.incident.equals(cur)) chips.addView(chip(c.incident, Style.GREY), chipParams());
        else if (c.incident.isEmpty() && !cur.isEmpty()) chips.addView(chip(s(R.string.incident_none), Style.GREY), chipParams());
        body.addView(chips, margins(0, 4, 0, 0));
        Runnable clock = () -> {
            long now = System.currentTimeMillis();
            // Without a time of injury there is no age to show; counting from 1970 gave 499240 h.
            age.setText(c.timeOfInjury > 0 ? s(R.string.injured_ago, elapsed(c.timeOfInjury, now)) : s(R.string.injured_unknown));
            if (tqChip != null) tqChip.setText(s(R.string.tq_on_chip, elapsed(tq.time, now)));
        };
        clock.run();

        List<String> al = repo.alerts.check(v);
        if (!al.isEmpty() && isOpen(c)) body.addView(text(s(R.string.alert_line, join(al)), 13, true, Style.RED));
        String handedTo = repo.handedTo(c.uid);
        if (!handedTo.isEmpty()) body.addView(text(s(R.string.handover_to, handedTo), 12, false, Style.MUTED));
        if (repo.hasConflicts(c.uid)) body.addView(text(s(R.string.sync_conflict_chip), 13, true, Style.AMBER));
        if (repo.isReceivedOld(c.uid)) body.addView(text(s(R.string.received_old_chip), 12, true, Style.MUTED));
        else if (repo.isNewer(c.uid)) body.addView(text(s(R.string.newer_chip), 12, true, Style.MUTED));
        row.addView(body, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        FrameLayout wrap = new FrameLayout(ctx);
        wrap.addView(row);
        wrap.setPadding(px(10), 0, px(10), px(8));
        // The list ticks the clocks of the rows on screen; see showList.
        wrap.setTag(clock);
        return wrap;
    }

    private void newCasualty(boolean atSelf) {
        Casualty c = new Casualty();
        double[] p = repo.here(atSelf);
        c.lat = p[0]; c.lon = p[1];
        c.timeOfInjury = System.currentTimeMillis();
        c.firstResponder = repo.callsign();
        c.incident = ListFilter.incident();
        Nationalities.apply(c, CardDefaults.nationality(s(R.string.nationality_default_key)));
        c.rev = 0;
        showCard(c, true);
    }

    /** After a save: say so when the card now holds values written on two devices at once. */
    private void warnOfConflicts(Casualty c) {
        if (!repo.conflicts(c.uid).isEmpty()) toast(s(R.string.sync_saved_conflict, c.label()));
    }

    /** Whether a conflict still has no answer. */
    private interface Open { boolean yes(); }
    private interface ValuePick { void on(String value); }

    /**
     * One item with several values: its name and whether one was chosen, then a button per value,
     * side by side where there is room ({@link ChoiceGrid}), blue for the one the form now holds by choice. {@code states} gets what
     * brings the block up to date after the form changed.
     */
    private void conflictBlock(LinearLayout box, String name, final List<String> labels, final List<String> values,
                               final Open open, final Holder now, final ValuePick pick, List<Runnable> states) {
        LinearLayout line = new LinearLayout(ctx);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(text(name, 14, true, Style.AMBER), chipParams());
        final TextView state = chip("", Style.AMBER);
        line.addView(state, chipParams());
        box.addView(line, margins(0, 6, 0, 2));
        final Button[] buttons = new Button[values.size()];
        ChoiceGrid choices = new ChoiceGrid(ctx, dialogContext(), px(4));
        for (int i = 0; i < buttons.length; i++) {
            final String v = values.get(i);
            buttons[i] = clashButton(labels.get(i), () -> pick.on(v));
            choices.addView(buttons[i]);
        }
        box.addView(choices, margins(0, 2, 0, 2));
        Runnable show = () -> {
            boolean asks = open.yes();
            int colour = asks ? Style.AMBER : Style.GREEN;
            state.setText(s(asks ? R.string.clash_open : R.string.clash_chosen));
            state.setTextColor(Style.on(colour));
            state.setBackground(Style.round(colour, 0, px(6), 0));
            String held = now.value();
            for (int i = 0; i < buttons.length; i++) {
                boolean on = !asks && values.get(i).equals(held);
                buttons[i].setBackground(Style.pressable(on ? Style.BLUE : Style.CARD, on ? 0 : Style.GREY, px(8), on ? 0 : px(1)));
                buttons[i].setTextColor(on ? Style.on(Style.BLUE) : Style.TEXT);
            }
        };
        show.run();
        states.add(show);
    }

    private interface Holder { String value(); }

    /** "MEDIC-2, 14:31: 2PLT"; only the value when nobody is named, as for one taken over from a marker. */
    private String theirsLabel(String what, Rebase.Theirs t) {
        String v = conflictValue(what, t.value);
        return t.author.isEmpty() ? v : s(R.string.clash_theirs, t.author, shownTime(t.time), v);
    }

    /**
     * What happened to the card while it was being edited: one block per item both sides changed,
     * then what only the others changed. {@code chosen} draws the card again with the value picked
     * for a clash. Null when there is nothing to say.
     */
    private View clashBox(final Rebase r, final Casualty form, final ClashPick chosen, List<Runnable> states) {
        if (r.clashes.isEmpty() && r.updated.isEmpty() && r.otherTbsa.isEmpty()) return null;
        LinearLayout box = r.clashes.isEmpty() ? card() : card(s(R.string.clash_title));
        for (final Rebase.Clash k : r.clashes) {
            List<String> labels = new ArrayList<>(), values = new ArrayList<>();
            labels.add(s(R.string.clash_mine, conflictValue(k.what, k.mine)));
            values.add(k.mine);
            for (Rebase.Theirs t : k.theirs) { labels.add(theirsLabel(k.what, t)); values.add(t.value); }
            if (k.what.equals(CardBridge.NOTES)) { labels.add(s(R.string.clash_both)); values.add(k.both()); }
            conflictBlock(box, conflictLabel(k.what), labels, values, () -> r.open(k, form), () -> Rebase.valueOn(form, k.what), v -> chosen.on(k, v), states);
        }
        if (!r.clashes.isEmpty()) box.addView(text(s(R.string.clash_hint), 12, false, Style.MUTED), margins(2, 6, 0, 0));
        for (Rebase.Theirs t : r.otherTbsa)
            box.addView(text(s(R.string.clash_tbsa, t.author, t.value.isEmpty() ? "-" : t.value), 13, false, Style.TEXT), margins(2, 6, 0, 0));
        if (!r.updated.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (String what : r.updated) names.add(conflictLabel(what));
            box.addView(text(s(R.string.clash_updated, join(names, s(R.string.list_sep))), 13, false, Style.TEXT), margins(2, 6, 0, 0));
        }
        return box;
    }

    interface ClashPick { void on(Rebase.Clash clash, String value); }

    /** A value of a conflict, over the whole width so a long note can be read. */
    private Button clashButton(String label, Runnable r) {
        Button b = secondary(label, r);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setSingleLine(false);
        b.setMaxLines(4);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setTextSize(14);
        return b;
    }

    private String conflictLabel(String field) {
        switch (field) {
            case CardBridge.ROSTER: return s(R.string.sync_f_roster);
            case CardBridge.NAME: return s(R.string.hint_name);
            case CardBridge.UNIT: return s(R.string.hint_unit);
            case CardBridge.ALLERGIES: return s(R.string.hint_allergies);
            case CardBridge.BLOOD: return s(R.string.hint_blood);
            case CardBridge.SEX: return s(R.string.label_sex);
            case CardBridge.NATIONALITY: return s(R.string.sync_f_nat);
            case CardBridge.PATIENT_TYPE: return s(R.string.sync_f_ptype);
            case CardBridge.TIME_OF_INJURY: return s(R.string.sync_f_toi);
            case CardBridge.MECHANISM: return s(R.string.sync_f_moi);
            case CardBridge.NOTES: return s(R.string.sync_f_notes);
            case CardBridge.RESPONDER: return s(R.string.sync_f_responder);
            case CardBridge.INCIDENT: return s(R.string.sync_f_incident);
            case Card.POS: return s(R.string.sync_f_pos);
            case Card.WHAT_STATUS: return s(R.string.sync_f_status);
            case Card.WHAT_PRECEDENCE: return s(R.string.sync_f_precedence);
            case Card.WHAT_TBSA: return s(R.string.tbsa_title);
            case Entry.VITALS: return s(R.string.timeline_vitals);
            case Entry.TX: return s(R.string.timeline_tx);
            case Entry.WOUND: return s(R.string.sync_f_wounds);
            case Entry.BURN: return s(R.string.mode_burns);
            case Entry.ATT: return s(R.string.sync_f_photos);
            default: return field;
        }
    }

    private String conflictValue(String field, String v) {
        try {
            if (field.equals(Card.POS)) { String[] p = v.split(","); return repo.mgrs(Double.parseDouble(p[0]), Double.parseDouble(p[1])); }
            if (field.equals(CardBridge.TIME_OF_INJURY))
                return shownTime(Long.parseLong(v));
            if (field.equals(Card.WHAT_STATUS)) return arr(R.array.status_labels)[Tccc.Status.valueOf(v).ordinal()];
            if (field.equals(Card.WHAT_PRECEDENCE)) return arr(R.array.precedence_labels)[Tccc.Precedence.valueOf(v).ordinal()];
            if (field.equals(CardBridge.PATIENT_TYPE)) return arr(R.array.patient_type_labels)[Tccc.PatientType.valueOf(v).ordinal()];
            if (field.equals(CardBridge.SEX) && !v.isEmpty()) return arr(R.array.sex_labels)[java.util.Arrays.asList(SEX_VALUES).indexOf(v)];
            if (field.equals(CardBridge.MECHANISM)) {
                String[] moi = v.split("\\|", 2);
                List<String> parts = new ArrayList<>();
                for (String m : moi[0].split(",")) if (!m.isEmpty()) parts.add(label(R.array.mechanism_labels, Tccc.Mechanism.valueOf(m)));
                if (moi.length > 1 && !moi[1].isEmpty()) parts.add(moi[1]);
                return parts.isEmpty() ? "-" : join(parts, s(R.string.list_sep));
            }
        } catch (RuntimeException e) { /* shown as stored */ }
        String t = v.replace('|', ' ').trim();
        return t.isEmpty() ? "-" : t;
    }

    private static String join(List<String> parts, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) sb.append(sb.length() == 0 ? "" : sep).append(p);
        return sb.toString();
    }

    private static Casualty copy(Casualty c) {
        return CotCodec.casualtyFromCot(CotCodec.toCot(c, System.currentTimeMillis(), Repo.STALE_MS));
    }

    // ------------------------------------------------------------------ card

    /**
     * The card screen shows a card read-only: record rows, which are drawn again as the screen
     * changes, get no time link and no remove button. Cleared by {@link #screen()}.
     */
    private boolean formLocked;

    /** Tag of a control on the card screen that only changes the view, left usable on a read-only card. */
    private static final Object VIEW_ONLY = new Object();

    /** Makes the fields and buttons under {@code v} unusable, for a card shown read-only; see {@link #VIEW_ONLY}. */
    private static void lock(View v) {
        if (v.getTag() == VIEW_ONLY) return;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) lock(g.getChildAt(i));
        }
        if (v instanceof EditText || v instanceof BodyMapView) {
            // Still read in full: a disabled field greys its text, the diagram keeps its colours.
            v.setEnabled(false);
        } else if (v.isClickable()) {
            v.setEnabled(false);
            v.setAlpha(0.45f);
        }
    }

    /** Opens the card of {@code uid}, keeping what was edited on the open one; false when there is none. */
    boolean openCard(String uid) {
        final Casualty c = repo.store.get(uid);
        if (c == null) return false;
        leaveDetail(() -> {
            rememberListPlace();
            showCard(copy(c), false);
            if (split && listAdapter != null) listAdapter.notifyDataSetChanged();
        });
        return true;
    }

    /**
     * Opens the 9-line request of {@code uid}, whoever made it, keeping what was edited on the open
     * card; false when no such request is on the map.
     */
    boolean openRequest(final String uid) {
        if (repo.request(uid) == null) return false;
        leaveDetail(() -> showRequest(uid));
        return true;
    }

    /** Opens a card: with the edits kept for it when it has a draft, else as saved. */
    void showCard(final Casualty c, final boolean isNew) {
        Draft d = isNew || repo.isReadOnly(c.uid) ? null : repo.draft(c.uid);
        if (d != null && !d.isNew) { openDraft(d); return; }
        // Saved since, just before ATAK was stopped.
        if (d != null) repo.dropDraft(c.uid);
        // The card this screen opens on. A save replaces what it showed and keeps what arrived since.
        long start = SystemClock.uptimeMillis();
        Card shown;
        try {
            shown = isNew ? new Card(c.uid) : repo.snapshot(c.uid);
        } catch (IllegalStateException e) {
            // Its stored card cannot be read: not opened, so nothing can be saved over it.
            Log.e(TAG, "could not open " + c.uid, e);
            toast(s(R.string.card_unreadable, c.label()));
            return;
        }
        showCard(c, isNew, shown, new HashMap<String, String>(), null, null, null);
        if (BuildConfig.DEBUG) Log.d(TAG, "card " + c.uid + " built in " + (SystemClock.uptimeMillis() - start) + " ms");
    }

    /**
     * The card screen for {@code c} as the form, opened on {@code seen}. {@code picks} are conflict
     * values already picked, kept when the screen is reloaded. {@code moved} is how the edits were
     * moved onto a card that had changed meanwhile, with what both sides changed; null when they were not.
     * {@code saved} is the form of the card as saved ({@link CardBridge#held}), or null when {@code c}
     * is that. {@code from} is the draft the edits were kept in, or null.
     */
    private void showCard(final Casualty c, final boolean isNew, final Card seen, final Map<String, String> picks, final Rebase moved,
                          final String saved, final Draft from) {
        final LinearLayout col = screen();
        // Where the sections sit in two columns, the buttons are no wider than one of them.
        ((ButtonColumn) col).capToSectionColumn(px(SECTIONS_TWO_COLUMNS_DP), px(SECTIONS_GAP_DP));
        if (!isNew) { repo.setOpenCard(c.uid); detailUid = c.uid; }
        // The draft's card was withdrawn meanwhile: what was edited can be read and given up.
        final boolean gone = from != null && !isNew && repo.store.get(c.uid) == null;
        // One button while nothing is edited, two once something is; both rows are as high, so nothing moves.
        final Button back = backButton(R.string.back);
        final boolean leftover = !isNew && (gone || repo.isReadOnly(c.uid)) && repo.draft(c.uid) != null;
        final View editedRow = row(danger(s(R.string.discard_edits), () -> confirmDiscard(c, isNew)),
                secondary(s(leftover ? R.string.back : R.string.keep_draft_back), () -> leaveDetail(this::showList)));
        editedRow.setVisibility(leftover ? View.VISIBLE : View.GONE);
        back.setVisibility(leftover ? View.GONE : View.VISIBLE);
        LinearLayout top = column();
        top.addView(back, margins(0, 3, 0, 3));
        top.addView(editedRow);
        col.addView(top, margins(0, 0, 0, 8));
        col.addView(header(isNew ? s(R.string.new_casualty) : s(R.string.tccc_card, c.label()), repo.mgrs(c.lat, c.lon)));
        // A 0.6.1 casualty or a newer version's card: shown as it came, never saved or sent from here.
        final boolean readOnly = gone || !isNew && repo.isReadOnly(c.uid);
        formLocked = readOnly;
        // Hidden, but not taken out, once the form is as saved again: the draft is gone then.
        final TextView draftLine = from == null ? null : text(s(R.string.draft_from, shownTime(from.updated)), 13, true, Style.DRAFT);
        if (draftLine != null) col.addView(draftLine, margins(2, 0, 0, 4));
        if (from != null && !repo.draftsStored()) col.addView(text(s(R.string.draft_memory_note), 12, false, Style.AMBER), margins(2, 0, 0, 4));
        if (gone) col.addView(text(s(R.string.draft_withdrawn_note, seen.lastEditor()), 13, true, Style.AMBER), margins(2, 0, 0, 8));
        else if (readOnly) col.addView(text(s(repo.isReceivedOld(c.uid) ? R.string.received_old_note : R.string.newer_note), 13, true, Style.AMBER),
                margins(2, 0, 0, 8));
        if (!isNew) {
            // Who made the newest edit, from the card's records; an earlier version's card names its last saver.
            String editor = seen != null ? seen.lastEditor() : "";
            long when = seen != null ? seen.lastEditTime() : 0;
            if (editor.isEmpty()) { editor = c.editor; when = c.updated; }
            if (!editor.isEmpty())
                col.addView(text(s(R.string.last_edited, editor, shownTime(when)), 13, false, Style.MUTED), margins(2, 0, 0, 8));
        }
        // Shown when the card changes while this screen is open, e.g. a team member's edit arrives.
        final LinearLayout updated = new LinearLayout(ctx);
        updated.setOrientation(LinearLayout.VERTICAL);
        updated.setVisibility(View.GONE);
        updated.setBackgroundColor(Style.AMBER);
        updated.setPadding(px(10), px(6), px(10), px(6));
        updated.addView(text(s(R.string.card_updated), 14, true, Style.BG));
        final Runnable[] reload = new Runnable[1];
        updated.addView(smallButton(s(R.string.card_reload), () -> reload[0].run()), margins(0, 4, 0, 0));
        col.addView(updated, margins(0, 0, 0, 8));
        if (!isNew && !gone) {
            final int seenState = Digest.state(seen);
            cardChanged = () -> {
                Integer curState = repo.summaryState(c.uid);
                if (curState != null && curState == seenState) return;
                try {
                    Card now = repo.snapshot(c.uid);
                    if (!now.equals(seen)) updated.setVisibility(View.VISIBLE);
                } catch (IllegalStateException e) {
                    Log.w(TAG, "could not check card " + c.uid + " for updates", e);
                }
            };
        }
        // Two small buttons switch between the card and its timeline. The timeline is drawn from
        // what the screen holds, so edits not saved yet are in it too and stay when switching back.
        final Button[] viewBtn = { smallButton(s(R.string.view_card), () -> { }), smallButton(s(R.string.view_timeline), () -> { }) };
        LinearLayout viewRow = new LinearLayout(ctx);
        viewRow.setGravity(Gravity.END);
        LinearLayout.LayoutParams firstLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        firstLp.setMargins(0, 0, px(6), 0);
        viewRow.addView(viewBtn[0], firstLp);
        viewRow.addView(viewBtn[1], new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(viewRow, margins(0, 0, 0, 6));
        final LinearLayout timeline = column();
        timeline.setVisibility(View.GONE);
        col.addView(timeline);
        final int cardFrom = col.getChildCount();
        // Values the user picked to settle a conflict (the picks map); a save settles only those and what was typed.
        // The field or button of each item, outlined in amber while a conflict on it has no answer.
        final Map<String, Mark> marks = new HashMap<>();
        final Map<String, Open> open = new java.util.LinkedHashMap<>();
        // Brings the conflict boxes and the outlines up to date with the form.
        final List<Runnable> states = new ArrayList<>();
        // Draws the card again after a value was picked, which may be for any control on it.
        final Runnable redraw = () -> {
            final int y = detailScrollY();
            Editing e = editing;
            // Kept from the form: the fields do not show the value picked yet.
            e.keep(false);
            editing = null;
            showCard(c, isNew, seen, picks, moved, e.saved, from);
            restoreDetailScroll(y);
            if (cardChanged != null) cardChanged.run();
        };
        if (moved != null) {
            for (final Rebase.Clash k : moved.clashes) open.put(k.what, () -> moved.open(k, c));
            View box = clashBox(moved, c, (clash, value) -> {
                editing.readFields();
                moved.settle(clash, c, value);
                redraw.run();
            }, states);
            if (box != null) col.addView(box);
        }
        // What the clash box asks about is not asked a second time.
        final List<String> torn = seen.conflictingFields();
        for (String what : new String[] { Card.WHAT_STATUS, Card.WHAT_PRECEDENCE }) if (seen.conflict(what)) torn.add(what);
        torn.removeAll(open.keySet());
        if (!torn.isEmpty() || seen.handovers().size() > 1) {
            LinearLayout warn = card(s(R.string.sync_conflict_title));
            // What the card shows while nobody has chosen; another value on the form is an answer too.
            final Casualty shows = CardBridge.project(seen);
            for (final String what : torn) {
                List<String> values = new ArrayList<>(), labels = new ArrayList<>();
                for (Rebase.Theirs t : Rebase.conflict(seen, what)) { values.add(t.value); labels.add(theirsLabel(what, t)); }
                final Open asks = () -> !picks.containsKey(what) && Rebase.valueOn(c, what).equals(Rebase.valueOn(shows, what));
                conflictBlock(warn, conflictLabel(what), labels, values, asks,
                        () -> Rebase.onForm(what) ? Rebase.valueOn(c, what) : picks.get(what), v -> {
                            editing.readFields();
                            picks.put(what, v);
                            Rebase.putOn(c, what, v);
                            redraw.run();
                        }, states);
                open.put(what, asks);
            }
            List<Entry> taken = seen.handovers();
            if (taken.size() > 1) {
                List<String> teams = new ArrayList<>();
                for (Entry e : taken) teams.add(e.get("to"));
                warn.addView(text(s(R.string.sync_conflict_line, s(R.string.sync_f_handover), join(teams, "  /  ")), 14, true, Style.AMBER));
            }
            if (!torn.isEmpty()) warn.addView(text(s(R.string.sync_conflict_hint), 12, false, Style.MUTED), margins(2, 6, 0, 0));
            if (taken.size() > 1) warn.addView(text(s(R.string.handover_conflict_hint), 12, false, Style.MUTED));
            col.addView(warn);
        }

        final int sectionsFrom = col.getChildCount();
        // --- identity
        LinearLayout id = card(s(R.string.section_casualty));
        final EditText roster = edit(s(R.string.hint_roster), c.rosterId, CAPS);
        final EditText name = edit(s(R.string.hint_name), c.name, TEXT);
        final EditText unit = edit(s(R.string.hint_unit), c.unit, TEXT);
        final EditText allergies = edit(s(R.string.hint_allergies), c.allergies, TEXT);
        final EditText blood = edit(s(R.string.hint_blood), c.bloodType, CAPS);
        final Button sex = picker(s(R.string.label_sex), arr(R.array.sex_labels),
                Math.max(0, java.util.Arrays.asList(SEX_VALUES).indexOf(c.sex)), i -> c.sex = SEX_VALUES[i]);
        id.addView(row(roster, sex)); id.addView(row(name, unit)); id.addView(row(allergies, withBloodMenu(blood)));
        marks.put(CardBridge.ROSTER, fieldMark(roster)); marks.put(CardBridge.NAME, fieldMark(name)); marks.put(CardBridge.UNIT, fieldMark(unit));
        marks.put(CardBridge.ALLERGIES, fieldMark(allergies)); marks.put(CardBridge.BLOOD, fieldMark(blood)); marks.put(CardBridge.SEX, buttonMark(sex));
        // The incident is chosen when the card is created and is fixed afterwards.
        final EditText incident = isNew ? edit(s(R.string.hint_incident), c.incident, TEXT) : null;
        if (incident != null) id.addView(incident);
        else {
            TextView line = text(s(R.string.incident_line, c.incident.isEmpty() ? s(R.string.incident_none) : c.incident), 13, false, Style.MUTED);
            id.addView(line, margins(2, 6, 0, 0));
            marks.put(CardBridge.INCIDENT, boxMark(line));
        }
        col.addView(id);

        // --- evacuation
        LinearLayout ev = card(s(R.string.section_evacuation));
        Button precedence = picker(s(R.string.label_precedence), precedenceOptions(), c.precedence.ordinal(), i -> c.precedence = Tccc.Precedence.values()[i]);
        Button type = picker(s(R.string.label_type), arr(R.array.patient_type_labels), c.patientType.ordinal(), i -> c.patientType = Tccc.PatientType.values()[i]);
        Button nationality = picker(s(R.string.label_nationality), arr(R.array.nationality_choice_labels), Nationalities.indexOf(c), i -> Nationalities.apply(c, i));
        Button status = picker(s(R.string.label_status), arr(R.array.status_labels), c.status.ordinal(), i -> c.status = Tccc.Status.values()[i]);
        ev.addView(row(precedence, type));
        ev.addView(row(nationality, status));
        marks.put(Card.WHAT_PRECEDENCE, buttonMark(precedence)); marks.put(CardBridge.PATIENT_TYPE, buttonMark(type));
        marks.put(CardBridge.NATIONALITY, buttonMark(nationality)); marks.put(Card.WHAT_STATUS, buttonMark(status));
        final List<NineLine> inRequests = isNew ? new ArrayList<NineLine>() : repo.requestsFor(c.uid);
        for (final NineLine n : inRequests)
            ev.addView(secondary(s(R.string.in_request, n.title), () -> showRequest(n.uid)), margins(0, 4, 0, 0));
        col.addView(ev);

        // --- mechanism
        LinearLayout moi = card(s(R.string.section_moi));
        final TextView toi = text("", 14, true, Style.TEXT);
        final Runnable showToi = () -> toi.setText(c.timeOfInjury <= 0 ? s(R.string.time_of_injury_unknown)
                : s(R.string.time_of_injury, shownTime(c.timeOfInjury), elapsed(c.timeOfInjury, System.currentTimeMillis())));
        showToi.run();
        clocks.add(showToi);
        moi.addView(toi);
        marks.put(CardBridge.TIME_OF_INJURY, boxMark(toi));
        moi.addView(row(
                secondary(s(R.string.minus_5_min), () -> { c.timeOfInjury = (c.timeOfInjury > 0 ? c.timeOfInjury : System.currentTimeMillis()) - 5 * 60000L; showToi.run(); }),
                secondary(s(R.string.now), () -> { c.timeOfInjury = System.currentTimeMillis(); showToi.run(); }),
                secondary(s(R.string.plus_5_min), () -> { long now = System.currentTimeMillis(); c.timeOfInjury = c.timeOfInjury > 0 ? Math.min(now, c.timeOfInjury + 5 * 60000L) : now; showToi.run(); }),
                secondary(s(R.string.time_button), () -> timeDialog(s(R.string.toi_time_title), c.timeOfInjury, t -> { c.timeOfInjury = t; showToi.run(); })),
                // Not known: no time is better than a guess that the elapsed time and the reports would trust.
                secondary(s(R.string.unknown_short), () -> { c.timeOfInjury = 0; showToi.run(); })));
        LinearLayout moiRow = null, moiBox = column();
        moi.addView(moiBox);
        marks.put(CardBridge.MECHANISM, boxMark(moiBox));
        for (final Tccc.Mechanism m : Tccc.Mechanism.values()) {
            if (moiRow == null || moiRow.getChildCount() == 3) { moiRow = new LinearLayout(ctx); moiBox.addView(moiRow); }
            final CheckBox cb = check(label(R.array.mechanism_labels, m), c.mechanisms.contains(m));
            cb.setOnClickListener(v -> { if (cb.isChecked()) c.mechanisms.add(m); else c.mechanisms.remove(m); });
            moiRow.addView(cb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        final EditText moiOther = edit(s(R.string.hint_moi_other), c.mechanismOther, TEXT);
        moiBox.addView(moiOther);
        col.addView(moi);

        // --- injuries on the body diagram
        LinearLayout inj = card(s(R.string.section_injuries));
        // Two views of the same diagram: all injuries, or burns only with their area.
        LinearLayout modeRow = new LinearLayout(ctx);
        final Button[] modeBtn = new Button[2];
        final Runnable[] setMode = new Runnable[1];
        modeBtn[0] = button(s(R.string.mode_all_injuries), Style.CARD, Style.GREY, Style.TEXT, () -> { burnMode = false; setMode[0].run(); });
        modeBtn[1] = button(s(R.string.mode_burns), Style.CARD, Style.GREY, Style.TEXT, () -> { burnMode = true; setMode[0].run(); });
        modeBtn[0].setTag(VIEW_ONLY); modeBtn[1].setTag(VIEW_ONLY);
        modeRow.addView(modeBtn[0], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        modeRow.addView(modeBtn[1], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        inj.addView(modeRow);
        // Burn view: depth brush and scope, so one tap marks a region or a whole limb; or the burn menu.
        // One framed group with a title and a name for each row, so the buttons read as the tools
        // for the figures under them.
        final LinearLayout brushBar = column();
        brushBar.setBackground(Style.round(Style.FIELD, Style.GREY, px(8), px(1)));
        brushBar.setPadding(px(6), px(6), px(6), px(8));
        final Button[] brushBtn = new Button[BRUSHES.length];
        final Button[] scopeBtn = new Button[2];
        final Runnable[] styleBrush = new Runnable[1];
        final TextView tapHint = text(s(R.string.tap_body), 12, false, Style.MUTED);
        if (!readOnly) {
            String[] brushNames = arr(R.array.burn_brush_labels);
            brushBar.addView(text(s(R.string.burn_tools), 13, true, Style.TEXT));
            LinearLayout depthRow = toolRow(s(R.string.burn_tools_depth));
            for (int k = 0; k < BRUSHES.length; k++) {
                final BurnBrush.Brush b = BRUSHES[k];
                brushBtn[k] = button(brushNames[k], Style.CARD, Style.GREY, Style.TEXT, () -> {
                    burnBrush = b;
                    styleBrush[0].run();
                });
                toolSize(brushBtn[k]);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                // The burn menu is no depth: a wider gap sets it apart.
                lp.setMargins(px(b == null ? 10 : 2), px(2), px(2), px(2));
                depthRow.addView(brushBtn[k], lp);
            }
            brushBar.addView(depthRow);
            LinearLayout scopeRow = toolRow(s(R.string.burn_tools_scope));
            final BurnBrush.Scope[] scopes = { BurnBrush.Scope.REGION, BurnBrush.Scope.LIMB };
            String[] scopeNames = { s(R.string.burn_scope_region), s(R.string.burn_scope_limb) };
            for (int k = 0; k < 2; k++) {
                final BurnBrush.Scope sc = scopes[k];
                scopeBtn[k] = button(scopeNames[k], Style.CARD, Style.GREY, Style.TEXT, () -> { burnScope = sc; styleBrush[0].run(); });
                toolSize(scopeBtn[k]);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                lp.setMargins(px(2), px(2), px(2), px(2));
                scopeRow.addView(scopeBtn[k], lp);
            }
            brushBar.addView(scopeRow);
            inj.addView(brushBar, margins(0, 6, 0, 4));
            inj.addView(tapHint);
        }
        styleBrush[0] = () -> {
            if (readOnly) return;
            for (int k = 0; k < BRUSHES.length; k++) {
                boolean on = java.util.Objects.equals(BRUSHES[k], burnBrush);
                int fill = !on ? Style.CARD : BRUSHES[k] == null ? Style.BLUE : BodyMapView.burnColour(BRUSHES[k].depth);
                brushBtn[k].setBackground(Style.pressable(fill, on ? 0 : Style.GREY, px(8), on ? 0 : px(1)));
                brushBtn[k].setTextColor(on ? Style.on(fill) : Style.TEXT);
            }
            for (int k = 0; k < 2; k++) {
                boolean on = (k == 1) == (burnScope == BurnBrush.Scope.LIMB);
                scopeBtn[k].setBackground(Style.pressable(on ? Style.BLUE : Style.CARD, on ? 0 : Style.GREY, px(8), on ? 0 : px(1)));
                scopeBtn[k].setTextColor(on ? Style.on(Style.BLUE) : Style.TEXT);
                // The burn menu is for one region at a time.
                scopeBtn[k].setEnabled(burnBrush != null);
                scopeBtn[k].setAlpha(burnBrush != null ? 1 : 0.45f);
            }
            brushBar.setVisibility(burnMode ? View.VISIBLE : View.GONE);
            tapHint.setText(burnMode ? brushHint() : s(R.string.tap_body));
        };
        burnBarChanged = styleBrush[0];
        final BodyMapView body = new BodyMapView(ctx);
        body.setInjuries(c.injuries);
        body.setTreatments(c.treatments);
        body.setLabels(s(R.string.diagram_front), s(R.string.diagram_back), s(R.string.diagram_right), s(R.string.diagram_left));
        inj.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final LinearLayout injBox = column();
        inj.addView(injBox);
        final Runnable[] drawInj = new Runnable[1];
        drawInj[0] = () -> {
            injBox.removeAllViews();
            Burns.Total bt = Burns.of(c);
            if (bt.any()) injBox.addView(text(tbsaText(bt), 14, true, Style.TEXT));
            if (burnMode) {
                injBox.addView(burnLegend());
                if (!bt.any()) injBox.addView(text(s(R.string.no_burns), 13, false, Style.MUTED));
            }
            final CardBridge.Records injRecs = CardBridge.records(seen, Entry.WOUND, Entry.BURN);
            for (int n = 0; n < c.injuries.size(); n++) {
                final Injury i = c.injuries.get(n);
                if (burnMode && !i.isBurn()) continue;
                String who = by(seen, injRecs.of(i));
                View row = removable((burnMode ? injuryLabel(i) : (n + 1) + ".  " + injuryLabel(i)) + who, () -> { c.injuries.remove(i); drawInj[0].run(); });
                // In the burn view a row opens the burn menu of its region.
                if (burnMode) row.setOnClickListener(v -> burnDialog(c, i.location, i.view, i.x, i.y, drawInj[0]));
                injBox.addView(row);
            }
            if (!burnMode) addVoided(injBox, seen, Entry.WOUND);
            addVoided(injBox, seen, Entry.BURN);
            body.invalidate();
        };
        drawInj[0].run();
        final String[] injuryChoices = new String[INJURY_TYPES.length];
        System.arraycopy(arr(R.array.injury_type_labels), 0, injuryChoices, 0, INJURY_TYPES.length - 1);
        injuryChoices[INJURY_TYPES.length - 1] = s(R.string.other_ellipsis);
        final BodyMapView.Listener onBody = (view, region, nx, ny) -> {
            if (burnMode) {
                if (burnBrush == null) { burnDialog(c, region.name, view, nx, ny, drawInj[0]); return; }
                BurnBrush.Result r = BurnBrush.tap(c, view, region, nx, ny, burnBrush, burnScope);
                drawInj[0].run();
                tapHint.setText(brushText(r, region.name));
                return;
            }
            choose(place(region.name), injuryChoices, k -> {
            if (Burns.TYPE.equals(INJURY_TYPES[k])) {
                burnDialog(c, region.name, view, nx, ny, drawInj[0]);
            } else if (k < INJURY_TYPES.length - 1) {
                c.injuries.add(new Injury(region.name, INJURY_TYPES[k]).at(view, nx, ny));
                drawInj[0].run();
            } else {
                form(s(R.string.injury_title, place(region.name)), new String[] { s(R.string.hint_injury_type) }, new int[] { TEXT }, v -> {
                    if (v[0].isEmpty()) return;
                    c.injuries.add(new Injury(region.name, v[0]).at(view, nx, ny));
                    drawInj[0].run();
                });
            }
            });
        };
        body.setListener(onBody);
        // A long press in the burn view opens the burn menu whatever the brush; elsewhere it is a tap.
        body.setLongPressListener((view, region, nx, ny) -> {
            if (burnMode) burnDialog(c, region.name, view, nx, ny, drawInj[0]);
            else onBody.onTap(view, region, nx, ny);
        });
        final Button tbsaBtn = secondary(s(R.string.tbsa_button), () -> tbsaDialog(c, drawInj[0]));
        inj.addView(tbsaBtn);
        final Button addFree = secondary(s(R.string.add_injury_without_diagram), () -> form(s(R.string.add_injury),
                new String[] { s(R.string.hint_injury_location), s(R.string.hint_injury_type_example) }, new int[] { TEXT, TEXT }, v -> {
                    if (v[0].isEmpty() && v[1].isEmpty()) return;
                    c.injuries.add(new Injury(v[0], v[1])); drawInj[0].run();
                }));
        inj.addView(addFree);
        setMode[0] = () -> {
            for (int k = 0; k < 2; k++) {
                boolean on = (k == 1) == burnMode;
                modeBtn[k].setBackground(Style.pressable(on ? Style.BLUE : Style.CARD, on ? 0 : Style.GREY, px(8), on ? 0 : px(1)));
                modeBtn[k].setTextColor(on ? Style.on(Style.BLUE) : Style.TEXT);
            }
            styleBrush[0].run();
            body.setBurnMode(burnMode);
            tbsaBtn.setVisibility(burnMode ? View.VISIBLE : View.GONE);
            addFree.setVisibility(burnMode ? View.GONE : View.VISIBLE);
            drawInj[0].run();
        };
        setMode[0].run();
        col.addView(inj);

        // --- photos: edits like any other, so they go on the card when it is saved
        final Photos pics = photos = new Photos(c, isNew, seen, readOnly);
        col.addView(pics.section());

        // --- vitals
        LinearLayout vit = card(s(R.string.section_signs));
        final LinearLayout vitBox = column();
        vit.addView(vitBox);
        final Runnable[] drawVit = new Runnable[1];
        drawVit[0] = () -> {
            vitBox.removeAllViews();
            if (c.vitals.isEmpty()) vitBox.addView(text(s(R.string.no_vitals_dot), 13, false, Style.MUTED));
            final CardBridge.Records vitRecs = CardBridge.records(seen, Entry.VITALS);
            for (final Vitals v : c.vitals) {
                List<String> al = repo.alerts.check(v);
                Entry rec = vitRecs.of(v);
                View line = timedRow(v.time, v.summary() + by(seen, rec),
                        () -> timeDialog(s(R.string.edit_time_title), v.time, t -> { v.time = t; Collections.sort(c.vitals, VITALS_BY_TIME); drawVit[0].run(); }),
                        () -> { c.vitals.remove(v); drawVit[0].run(); });
                vitBox.addView(line);
                addCorrection(vitBox, seen, rec);
                if (!al.isEmpty()) vitBox.addView(text(s(R.string.alert_line, join(al)), 12, true, Style.RED));
            }
            addVoided(vitBox, seen, Entry.VITALS);
        };
        drawVit[0].run();
        if (!readOnly) vit.addView(text(s(R.string.time_tap_hint), 12, false, Style.MUTED));
        vit.addView(primary(s(R.string.add_vitals), () -> vitalsDialog(v -> {
            c.vitals.add(v); drawVit[0].run();
            List<String> al = repo.alerts.check(v);
            if (!al.isEmpty()) toast(s(R.string.alert_toast, join(al)));
        })));
        col.addView(vit);

        // --- treatments
        LinearLayout tx = card(s(R.string.section_treatments));
        final LinearLayout txBox = column();
        final Runnable[] drawTx = new Runnable[1];
        drawTx[0] = () -> {
            txBox.removeAllViews();
            if (c.treatments.isEmpty()) txBox.addView(text(s(R.string.no_treatments), 13, false, Style.MUTED));
            long now = System.currentTimeMillis();
            final CardBridge.Records txRecs = CardBridge.records(seen, Entry.TX);
            for (final Treatment t : c.treatments) {
                Entry rec = txRecs.of(t);
                txBox.addView(timedRow(t.time, t.group + "  " + treatmentLabel(t) + by(seen, rec),
                        () -> timeDialog(s(R.string.edit_time_title), t.time, at -> { t.time = at; Collections.sort(c.treatments, TX_BY_TIME); drawTx[0].run(); }),
                        () -> { c.treatments.remove(t); drawTx[0].run(); }));
                addCorrection(txBox, seen, rec);
                if (t.isTourniquet()) txBox.addView(text(s(R.string.tq_on_for, elapsed(t.time, now)), 12, true, Style.AMBER));
            }
            addVoided(txBox, seen, Entry.TX);
            // Tourniquets are also drawn on the body diagram.
            body.invalidate();
        };
        clocks.add(drawTx[0]);
        // The time new treatments get: now, unless set here to enter ones given earlier.
        nextTxTime = 0;
        final TextView txAt = text("", 13, false, Style.TEXT);
        final Runnable showTxAt = () -> txAt.setText(s(R.string.tx_entry_time, nextTxTime == 0 ? s(R.string.now) : s(R.string.time_with_ago, shownTime(nextTxTime), ago(nextTxTime))));
        showTxAt.run();
        LinearLayout txAtRow = new LinearLayout(ctx);
        txAtRow.setGravity(Gravity.CENTER_VERTICAL);
        txAtRow.addView(txAt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        txAtRow.addView(smallButton(s(R.string.time_button), () -> timeDialog(s(R.string.tx_time_title),
                nextTxTime == 0 ? System.currentTimeMillis() : nextTxTime, t -> {
                    // A time within the last minute counts as now, so later treatments keep following the clock.
                    nextTxTime = System.currentTimeMillis() - t < 60000L ? 0 : t;
                    showTxAt.run();
                })));
        tx.addView(txAtRow);
        tx.addView(text(s(R.string.quick_add), 12, false, Style.MUTED));
        tx.addView(row(
                quick(s(R.string.quick_tourniquet), () -> choose(s(R.string.tq_site), arr(R.array.tq_site_labels), k -> {
                    String code = k < 4 ? Treatment.TQ_EXTREMITY : k == 4 ? Treatment.TQ_JUNCTIONAL : Treatment.TQ_TRUNCAL;
                    addTx(c, Tccc.March.M, code, TQ_SITES[k], drawTx[0]);
                })),
                quick(s(R.string.quick_pressure_dressing), () -> addTx(c, Tccc.March.M, Treatment.DRESSING_PRESSURE, "", drawTx[0])),
                quick(s(R.string.quick_chest_seal), () -> addTx(c, Tccc.March.R, Treatment.CHEST_SEAL, "", drawTx[0]))));
        tx.addView(row(
                quick(s(R.string.quick_npa), () -> addTx(c, Tccc.March.A, Treatment.NPA, "", drawTx[0])),
                quick(s(R.string.quick_txa), () -> addTx(c, Tccc.March.C, Treatment.TXA, "", drawTx[0])),
                quick(s(R.string.quick_hypothermia), () -> addTx(c, Tccc.March.H, Treatment.HYPOTHERMIA_PREVENTION, "", drawTx[0]))));
        tx.addView(txBox, margins(0, 8, 0, 4));
        drawTx[0].run();
        tx.addView(secondary(s(R.string.add_other_treatment), () -> {
            final Tccc.March[] groups = Tccc.March.values();
            final String[] groupLabels = arr(R.array.march_labels);
            String[] labels = new String[groups.length];
            for (int i = 0; i < groups.length; i++) labels[i] = groups[i].name() + " - " + groupLabels[i];
            choose(s(R.string.treatment_group), labels, g -> {
                final Tccc.March group = groups[g];
                final String[] codes = codesFor(group);
                final String[] codeLabels = new String[codes.length];
                for (int i = 0; i < codes.length - 1; i++) codeLabels[i] = txLabel(codes[i]);
                codeLabels[codes.length - 1] = s(R.string.other_ellipsis);
                choose(groupLabels[g], codeLabels, k -> {
                    final boolean other = k == codes.length - 1;
                    form(other ? s(R.string.other_treatment) : codeLabels[k],
                            other ? new String[] { s(R.string.hint_treatment), s(R.string.hint_treatment_detail) } : new String[] { s(R.string.hint_treatment_detail) },
                            other ? new int[] { CAPS, TEXT } : new int[] { TEXT }, v -> {
                                String code = other ? v[0] : codes[k];
                                if (code.isEmpty()) return;
                                addTx(c, group, code, other ? v[1] : v[0], drawTx[0]);
                            });
                });
            });
        }));
        col.addView(tx);

        // --- handover: sent at once, not with the rest of the card, so a card has to exist first
        View handover = null;
        if (!isNew) {
            LinearLayout ho = card(s(R.string.section_handover));
            handover = ho;
            final LinearLayout hoBox = column();
            ho.addView(hoBox);
            final Card[] shown = { seen };
            final Runnable[] drawHo = new Runnable[1];
            drawHo[0] = () -> {
                hoBox.removeAllViews();
                List<Entry> inForce = shown[0].handovers();
                if (inForce.isEmpty()) hoBox.addView(text(s(R.string.handover_none), 13, false, Style.MUTED));
                if (inForce.size() > 1) hoBox.addView(text(s(R.string.handover_conflict), 13, true, Style.AMBER));
                // Every handover in order, so the chain of teams can be read; the ones replaced are dimmed.
                for (Entry e : shown[0].live(Entry.HANDOVER)) {
                    boolean now = inForce.contains(e);
                    String to = e.get("at").isEmpty() ? s(R.string.handover_to, e.get("to")) : s(R.string.handover_to_at, e.get("to"), e.get("at"));
                    to += "  " + s(now ? R.string.handover_in_force : R.string.handover_replaced);
                    hoBox.addView(text(to, now ? 14 : 12, now, now ? Style.TEXT : Style.MUTED), margins(2, 4, 0, 0));
                    hoBox.addView(text(s(R.string.handover_by, CardBridge.author(shown[0], e), shownTime(e.time)), 11, false, Style.MUTED), margins(2, 0, 0, 2));
                }
            };
            drawHo[0].run();
            if (!readOnly) ho.addView(secondary(s(R.string.handover_button), () -> {
                // Take the card as it is now, so a handover that arrived while the screen was open is
                // shown and listed in the dialog, and the new one replaces it too.
                shown[0] = repo.snapshot(c.uid);
                drawHo[0].run();
                handoverDialog(c.label(), shown[0].handovers(), (team, at, toUid) -> {
                    if (team.isEmpty()) { toast(s(R.string.handover_need_team)); return; }
                    boolean ok = repo.handOver(c.uid, team, at, toUid, shown[0]);
                    shown[0] = repo.snapshot(c.uid);
                    drawHo[0].run();
                    toast(ok ? s(R.string.handover_sent, c.label(), team) : s(R.string.saved_rejected));
                });
            }), margins(0, 8, 0, 0));
            ho.addView(text(s(R.string.handover_note), 12, false, Style.MUTED));
            col.addView(ho);
        }

        // --- notes
        LinearLayout nt = card(s(R.string.section_notes));
        final EditText notes = edit(s(R.string.hint_notes), c.notes, TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        notes.setMinLines(2);
        notes.setGravity(Gravity.TOP | Gravity.START);
        final EditText responder = edit(s(R.string.hint_first_responder), c.firstResponder, TEXT);
        // Weighted so that, where the sections sit in two columns, the notes take the room left
        // when the box is stretched down to where the other column ends.
        LinearLayout.LayoutParams notesLp = margins(0, 3, 0, 3);
        notesLp.height = 0;
        notesLp.weight = 1;
        nt.addView(notes, notesLp); nt.addView(responder);
        marks.put(CardBridge.NOTES, fieldMark(notes)); marks.put(CardBridge.RESPONDER, fieldMark(responder));
        col.addView(nt);
        // Where there is room the sections sit as boxes in two columns: who the casualty is,
        // evacuation, injuries and notes on the left; what happened and the care given on the right.
        SectionGrid sections = new SectionGrid(ctx, px(SECTIONS_TWO_COLUMNS_DP), px(SECTIONS_GAP_DP));
        List<View> boxes = new ArrayList<>();
        for (int i = sectionsFrom; i < col.getChildCount(); i++) boxes.add(col.getChildAt(i));
        col.removeViews(sectionsFrom, boxes.size());
        for (View v : boxes) sections.add(v, v == moi || v == vit || v == tx || v == handover);
        sections.stretch(nt);
        col.addView(sections, margins(0, 0, 0, 10));
        // The card's buttons: after the notes in one column, under the handover in two.
        final LinearLayout actions = column();
        if (readOnly) for (int i = cardFrom; i < col.getChildCount(); i++) lock(col.getChildAt(i));

        final Runnable apply = () -> {
            c.rosterId = typed(roster); c.name = typed(name); c.unit = typed(unit); c.allergies = typed(allergies); c.bloodType = typed(blood);
            c.mechanismOther = typed(moiOther); c.notes = typed(notes); c.firstResponder = typed(responder);
            if (incident != null) c.incident = typed(incident);
        };
        for (final Map.Entry<String, Open> x : open.entrySet()) {
            final Mark m = marks.get(x.getKey());
            if (m != null) states.add(() -> m.amber(x.getValue().yes()));
        }
        for (Runnable r : states) r.run();
        // Open the screen again on the card as it is now, with what was changed here and not saved
        // applied on top: what arrived shows in the fields the user did not touch, their edits stay,
        // and what both sides changed is asked about.
        reload[0] = () -> {
            if (editing == null) {
                Casualty now = repo.store.get(c.uid);
                if (now == null) showList(); else showCard(copy(now), false);
                return;
            }
            keepEdits();
            if (repo.store.get(c.uid) == null) {
                // Withdrawn by someone meanwhile: what was edited can still be read.
                Draft d = repo.draft(c.uid);
                if (d != null) openDraft(d); else showList();
                return;
            }
            Editing e = editing;
            Rebase r = new Rebase(e.seen(), c, e.picks(), repo.snapshot(c.uid), System.currentTimeMillis());
            editing = null;
            reopen(r, null);
        };
        // A clash not settled is saved as written without sight of the other value, so both are kept.
        final Saver save = send -> {
            Editing e = editing;
            boolean ok = repo.save(c, e.seen(), send, e.picks());
            // Refused when the card can no longer be changed here: the edits stay in the draft.
            if (!repo.isReadOnly(c.uid)) e.end();
            return ok;
        };
        if (!readOnly) {
            final Editing[] mine = new Editing[1];
            mine[0] = new Editing(c, isNew, seen, picks, moved, saved, apply, () -> {
                editedRow.setVisibility(mine[0].dirty ? View.VISIBLE : View.GONE);
                back.setVisibility(mine[0].dirty ? View.GONE : View.VISIBLE);
                if (draftLine != null) draftLine.setVisibility(mine[0].dirty ? View.VISIBLE : View.INVISIBLE);
                for (Runnable r : states) r.run();
            });
            editing = mine[0];
            mine[0].show.run();
            // What was edited came to the same as the card is now.
            if (!mine[0].dirty) repo.dropDraft(c.uid);
        }
        if (!readOnly) {
            Button send = primary(s(R.string.save_send), () -> {
                apply.run();
                toast(save.on(true) ? s(R.string.saved_sent, c.label()) : s(R.string.saved_rejected));
                remindStillListed(c, inRequests);
                warnOfConflicts(c);
                showList();
            });
            Button only = secondary(s(R.string.save_only), () -> {
                apply.run();
                save.on(false); toast(s(R.string.saved_local, c.label()));
                remindStillListed(c, inRequests);
                warnOfConflicts(c);
                showList();
            });
            actions.addView(row(send, only));
            pics.saves.add(send); pics.saves.add(only);
            pics.draw();
        }
        actions.addView(row(
                secondary(s(R.string.mist_report), () -> { apply.run(); report("MIST", Readout.mist(c)); }),
                secondary(s(R.string.show_on_map), () -> {
                    MapItem mi = MapView.getMapView().getRootGroup().deepFindUID(c.uid);
                    if (mi != null) focusOnMap(mi); else toast(s(R.string.save_first));
                })), margins(0, 6, 0, 0));
        if (!isNew) actions.addView(secondary(s(R.string.dd1380_export), () -> { apply.run(); dd1380Dialog(copy(c)); }), margins(0, 6, 0, 0));
        if (!isNew && !readOnly) {
            actions.addView(danger(s(R.string.delete_card), () -> new AlertDialog.Builder(dialogContext())
                    .setTitle(s(R.string.delete_title, c.label()))
                    .setMessage(s(R.string.delete_message))
                    .setNegativeButton(s(R.string.cancel), null)
                    .setPositiveButton(s(R.string.withdraw), (d, w) -> { editing = null; taker.drop(c.uid); repo.withdraw(c.uid); releasePhotos(c.uid); toast(s(R.string.deleted, c.label())); showList(); })
                    .show()), margins(0, 18, 0, 0));
        }
        sections.add(actions, true);
        final Runnable[] showView = new Runnable[1];
        final boolean[] onTimeline = { false };
        showView[0] = () -> {
            if (onTimeline[0]) { apply.run(); drawTimeline(timeline, c, seen); }
            timeline.setVisibility(onTimeline[0] ? View.VISIBLE : View.GONE);
            for (int i = cardFrom; i < col.getChildCount(); i++) col.getChildAt(i).setVisibility(onTimeline[0] ? View.GONE : View.VISIBLE);
            for (int k = 0; k < 2; k++) {
                boolean on = (k == 1) == onTimeline[0];
                viewBtn[k].setBackground(Style.pressable(on ? Style.BLUE : Style.CARD, on ? 0 : Style.GREY, px(8), on ? 0 : px(1)));
                viewBtn[k].setTextColor(on ? Style.on(Style.BLUE) : Style.TEXT);
            }
        };
        viewBtn[0].setOnClickListener(v -> { onTimeline[0] = false; showView[0].run(); });
        viewBtn[1].setOnClickListener(v -> { onTimeline[0] = true; showView[0].run(); });
        showView[0].run();
        startClocks();
    }

    /** One line of the timeline: when, what kind, what, and who wrote it. */
    private static final class Event {
        final long time; final int colour; final String kind, what, who;
        Event(long time, int colour, String kind, String what, String who) { this.time = time; this.colour = colour; this.kind = kind; this.what = what; this.who = who; }
    }

    /**
     * The casualty's course in time order: injury, vitals, treatments, wounds and burns as
     * recorded, handovers, and changes of status and precedence. Records come from what the screen
     * holds; who wrote them, handovers and assessments from the card it opened on.
     */
    private void drawTimeline(LinearLayout box, Casualty c, Card seen) {
        box.removeAllViews();
        List<Event> ev = new ArrayList<>();
        if (c.timeOfInjury > 0) {
            StringBuilder moi = new StringBuilder();
            for (Tccc.Mechanism m : c.mechanisms) moi.append(moi.length() == 0 ? "" : s(R.string.list_sep)).append(label(R.array.mechanism_labels, m));
            if (!c.mechanismOther.isEmpty()) moi.append(moi.length() == 0 ? "" : s(R.string.list_sep)).append(c.mechanismOther);
            ev.add(new Event(c.timeOfInjury, Style.RED, s(R.string.timeline_injury), moi.toString(), ""));
        }
        CardBridge.Records vitRecs = CardBridge.records(seen, Entry.VITALS), txRecs = CardBridge.records(seen, Entry.TX);
        for (Vitals v : c.vitals) {
            Entry rec = vitRecs.of(v);
            List<String> al = repo.alerts.check(v);
            String what = v.summary() + (al.isEmpty() ? "" : "\n" + s(R.string.alert_line, join(al))) + corrected(seen, rec);
            ev.add(new Event(v.time, Style.GREEN, s(R.string.timeline_vitals), what, author(seen, rec)));
        }
        for (Treatment t : c.treatments) {
            Entry rec = txRecs.of(t);
            ev.add(new Event(t.time, Style.BLUE, s(R.string.timeline_tx), t.group + "  " + treatmentLabel(t) + corrected(seen, rec), author(seen, rec)));
        }
        // Wounds and burns carry no time of their own: they are placed when they were recorded.
        for (Entry e : seen.live(Entry.WOUND)) if (e.time > 0)
            ev.add(new Event(e.time, Style.MUTED, s(R.string.timeline_wound), injuryLabel(CardBridge.injuryOf(e)), CardBridge.author(seen, e)));
        for (Entry e : seen.live(Entry.BURN)) if (e.time > 0)
            ev.add(new Event(e.time, Style.MUTED, s(R.string.timeline_wound), injuryLabel(CardBridge.injuryOf(e)), CardBridge.author(seen, e)));
        for (Entry e : seen.live(Entry.HANDOVER)) {
            String to = e.get("at").isEmpty() ? e.get("to") : s(R.string.timeline_to_at, e.get("to"), e.get("at"));
            ev.add(new Event(e.time, Style.AMBER, s(R.string.timeline_handover), to, CardBridge.author(seen, e)));
        }
        for (Entry e : seen.live(Entry.ASSESS)) {
            String what = e.get("what"), v = e.get("v"), shown;
            boolean auto = "1".equals(e.get("auto"));
            if (Card.WHAT_STATUS.equals(what)) {
                Tccc.Status st = null;
                for (Tccc.Status x : Tccc.Status.values()) if (x.name().equals(v)) st = x;
                if (st == null) continue;
                shown = s(R.string.timeline_status, statusLabel(st));
            } else if (Card.WHAT_PRECEDENCE.equals(what)) {
                Tccc.Precedence p = null;
                for (Tccc.Precedence x : Tccc.Precedence.values()) if (x.name().equals(v)) p = x;
                if (p == null) continue;
                shown = s(R.string.timeline_precedence, p.letter + "  " + precedenceLabel(p));
            } else continue;
            if (e.time <= 0) continue;
            ev.add(new Event(e.time, Style.MUTED, s(R.string.timeline_assess), shown + (auto ? s(R.string.timeline_auto) : ""), CardBridge.author(seen, e)));
        }
        Collections.sort(ev, (a, b) -> Long.compare(a.time, b.time));

        LinearLayout card = card(s(R.string.timeline_title, ev.size()));
        card.addView(text(s(R.string.timeline_note), 12, false, Style.MUTED));
        if (ev.isEmpty()) card.addView(text(s(R.string.timeline_empty), 13, false, Style.MUTED), margins(0, 8, 0, 0));
        long toi = c.timeOfInjury;
        for (Event e : ev) {
            LinearLayout r = new LinearLayout(ctx);
            r.setOrientation(LinearLayout.HORIZONTAL);
            View bar = new View(ctx);
            bar.setBackgroundColor(e.colour);
            r.addView(bar, new LinearLayout.LayoutParams(px(4), ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout body = column();
            body.setPadding(px(10), px(4), 0, px(4));
            String when = shownTime(e.time);
            if (toi > 0 && e.time > toi) when += "   " + s(R.string.timeline_since_injury, elapsed(toi, e.time));
            body.addView(text(when, 12, false, Style.MUTED));
            body.addView(text(e.kind + (e.what.isEmpty() ? "" : "  " + e.what), 14, true, Style.TEXT));
            if (!e.who.isEmpty()) body.addView(text("· " + e.who, 11, false, Style.MUTED));
            r.addView(body, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            card.addView(r, margins(0, 8, 0, 0));
        }
        box.addView(card);
    }

    /** Who first wrote a record; empty when unsaved or from an older version. */
    private static String author(Card seen, Entry rec) { return CardBridge.author(seen, rec == null ? null : seen.original(rec)); }

    /** "(time corrected)" after a record whose time was corrected. */
    private String corrected(Card seen, Entry rec) { return rec != null && seen.correctedFrom(rec) != null ? s(R.string.timeline_corrected) : ""; }

    /** Who wrote a record, to put after its row; empty for a row not saved yet and for one from an older version. */
    private String by(Card seen, Entry e) {
        // A record whose time was corrected is still by whoever first wrote it.
        String who = CardBridge.author(seen, e == null ? null : seen.original(e));
        return who.isEmpty() ? "" : "   \u00b7 " + who;
    }

    /**
     * The voided records of one kind, struck through, each with who voided it and when. They are
     * drawn from the card the screen opened on and are never part of the casualty being edited.
     */
    private void addVoided(LinearLayout box, Card seen, String kind) {
        for (Entry e : seen.voided(kind)) {
            // A record withdrawn only because its time was corrected shows under its correction.
            if (seen.isRetimed(e)) continue;
            String what;
            if (kind.equals(Entry.VITALS)) what = shownTime(e.time) + "   " + CardBridge.vitalsOf(e).summary();
            else if (kind.equals(Entry.TX)) { Treatment t = CardBridge.treatmentOf(e); what = shownTime(t.time) + "   " + t.group + "  " + treatmentLabel(t); }
            else what = injuryLabel(CardBridge.injuryOf(e));
            TextView struck = text(what + by(seen, e), 13, false, Style.MUTED);
            struck.setPaintFlags(struck.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            box.addView(struck, margins(2, 6, 0, 0));
            Entry v = seen.voidOf(e);
            if (v != null) box.addView(text(s(R.string.voided_by, CardBridge.author(seen, v), shownTime(v.time)), 11, false, Style.MUTED), margins(2, 0, 0, 2));
        }
    }

    private void addTx(Casualty c, Tccc.March group, String code, String detail, Runnable redraw) {
        c.treatments.add(new Treatment(nextTxTime == 0 ? System.currentTimeMillis() : nextTxTime, group, code, detail));
        Collections.sort(c.treatments, TX_BY_TIME);
        redraw.run();
    }

    /** Time of the next treatment added on the edit screen; 0 for the time it is added. */
    private long nextTxTime;

    private static final java.util.Comparator<Vitals> VITALS_BY_TIME = (a, b) -> Long.compare(a.time, b.time);
    private static final java.util.Comparator<Treatment> TX_BY_TIME = (a, b) -> Long.compare(a.time, b.time);

    /** "35 min ago", or "just now" within the minute. */
    private String ago(long t) {
        long now = System.currentTimeMillis();
        return now - t < 60000L ? s(R.string.time_just_now) : s(R.string.time_ago, elapsed(t, now));
    }

    /**
     * A record row: its time, which opens the time dialog when tapped, what it says and who wrote
     * it, and the button that removes it.
     */
    private View timedRow(long time, String rest, Runnable onTime, Runnable onRemove) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        TextView tm = text(shownTime(time), 14, true, Style.BLUE);
        if (!formLocked) tm.setPaintFlags(tm.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        tm.setContentDescription(s(R.string.edit_time_title) + " " + shownTime(time));
        tm.setPadding(px(2), px(8), px(10), px(8));
        if (!formLocked) tm.setOnClickListener(v -> onTime.run());
        l.addView(tm);
        l.addView(text(rest, 14, false, Style.TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (formLocked) return l;
        Button x = button("X", Style.CARD, Style.GREY, Style.MUTED, onRemove);
        x.setMinHeight(px(38)); x.setMinimumHeight(px(38)); x.setMinWidth(0); x.setMinimumWidth(0);
        l.addView(x, new LinearLayout.LayoutParams(px(44), px(38)));
        return l;
    }

    /** Under a record whose time was corrected: its first time and who corrected it. */
    private void addCorrection(LinearLayout box, Card seen, Entry rec) {
        if (rec == null || seen.correctedFrom(rec) == null) return;
        box.addView(text(s(R.string.time_corrected, shownTime(seen.original(rec).time), CardBridge.author(seen, rec)), 11, false, Style.MUTED), margins(2, 0, 0, 2));
    }

    private Button smallButton(String label, Runnable r) {
        Button b = secondary(label, r);
        b.setMinHeight(px(36)); b.setMinimumHeight(px(36)); b.setMinWidth(0); b.setMinimumWidth(px(64));
        b.setPadding(px(10), 0, px(10), 0);
        return b;
    }

    interface TimeCb { void on(long t); }
    /** Saves the open card, and sends it when asked; false when it was refused or not sent. */
    interface Saver { boolean on(boolean send); }

    /**
     * A date and time, no later than now, in the time zone the screens show (local, or UTC when
     * Zulu time is chosen). The seconds of {@code initial} are kept, so a record moved by some
     * minutes stays apart from others written at the same minute. Shows how long ago it is.
     */
    private void timeDialog(String title, long initial, final TimeCb cb) {
        final Context dc = dialogContext();
        final java.util.TimeZone tz = TimeDisplay.zulu() ? java.util.TimeZone.getTimeZone("UTC") : java.util.TimeZone.getDefault();
        final long now = System.currentTimeMillis();
        final long start = initial <= 0 ? now : Math.min(initial, now);
        final java.util.Calendar today = java.util.Calendar.getInstance(tz);
        today.setTimeInMillis(now);
        today.set(java.util.Calendar.HOUR_OF_DAY, 0); today.set(java.util.Calendar.MINUTE, 0);
        today.set(java.util.Calendar.SECOND, 0); today.set(java.util.Calendar.MILLISECOND, 0);
        final java.util.Calendar init = java.util.Calendar.getInstance(tz);
        init.setTimeInMillis(start);
        // The last week, and back to the day of the record when it is older.
        int back = 0;
        java.util.Calendar probe = (java.util.Calendar) today.clone();
        while (probe.getTimeInMillis() > start && back < 400) { probe.add(java.util.Calendar.DAY_OF_YEAR, -1); back++; }
        back = Math.max(7, back);
        final int days = back + 1;
        final java.util.Calendar[] day = new java.util.Calendar[days];
        final String[] dayNames = new String[days];
        Locale loc = res.getConfiguration().locale;
        SimpleDateFormat df = new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(loc, "MMMdEEE"), loc);
        df.setTimeZone(tz);
        int initDay = days - 1;
        for (int i = 0; i < days; i++) {
            int off = days - 1 - i;
            day[i] = (java.util.Calendar) today.clone();
            day[i].add(java.util.Calendar.DAY_OF_YEAR, -off);
            String d = df.format(day[i].getTime());
            dayNames[i] = off == 0 ? s(R.string.time_today) + "  " + d : off == 1 ? s(R.string.time_yesterday) + "  " + d : d;
            if (day[i].get(java.util.Calendar.YEAR) == init.get(java.util.Calendar.YEAR)
                    && day[i].get(java.util.Calendar.DAY_OF_YEAR) == init.get(java.util.Calendar.DAY_OF_YEAR)) initDay = i;
        }
        final android.widget.NumberPicker dp = new android.widget.NumberPicker(dc), hp = new android.widget.NumberPicker(dc), mp = new android.widget.NumberPicker(dc);
        dp.setMinValue(0); dp.setMaxValue(days - 1); dp.setDisplayedValues(dayNames); dp.setValue(initDay); dp.setWrapSelectorWheel(false);
        hp.setMinValue(0); hp.setMaxValue(23); hp.setValue(init.get(java.util.Calendar.HOUR_OF_DAY));
        mp.setMinValue(0); mp.setMaxValue(59); mp.setValue(init.get(java.util.Calendar.MINUTE));
        android.widget.NumberPicker.Formatter two = v -> String.format(Locale.US, "%02d", v);
        hp.setFormatter(two); mp.setFormatter(two);
        for (android.widget.NumberPicker p : new android.widget.NumberPicker[] { dp, hp, mp }) p.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        final int[] keep = { init.get(java.util.Calendar.SECOND), init.get(java.util.Calendar.MILLISECOND) };

        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(4));
        // The chosen time and how long ago it is, with the button for now beside them: one row, so
        // the pickers fit under it on a landscape screen.
        LinearLayout head = new LinearLayout(dc);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout headText = new LinearLayout(dc);
        headText.setOrientation(LinearLayout.VERTICAL);
        final TextView shown = new TextView(dc);
        shown.setTextSize(18);
        shown.setTypeface(null, Typeface.BOLD);
        final TextView rel = new TextView(dc);
        rel.setTextSize(14);
        // On a landscape screen the dialog's title bar would push the wheels under the buttons:
        // the title goes in this row instead, and the time and how long ago share one line.
        final boolean landscape = res.getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        if (landscape) {
            TextView t = new TextView(dc);
            t.setText(title);
            t.setTextSize(16);
            t.setTypeface(null, Typeface.BOLD);
            headText.addView(t);
            LinearLayout when = new LinearLayout(dc);
            when.setOrientation(LinearLayout.HORIZONTAL);
            when.setGravity(Gravity.CENTER_VERTICAL);
            shown.setTextSize(16);
            when.addView(shown);
            when.addView(rel, margins(12, 0, 0, 0));
            headText.addView(when);
        } else {
            headText.addView(shown);
            headText.addView(rel);
        }
        head.addView(headText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        l.addView(head);
        LinearLayout pickers = new LinearLayout(dc);
        pickers.setOrientation(LinearLayout.HORIZONTAL);
        pickers.setGravity(Gravity.CENTER);
        pickers.addView(dp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2.2f));
        pickers.addView(hp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView colon = new TextView(dc);
        colon.setText(":");
        colon.setTextSize(20);
        pickers.addView(colon);
        pickers.addView(mp, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        l.addView(pickers, margins(0, 0, 0, 0));
        if (TimeDisplay.zulu()) l.addView(text(s(R.string.time_zulu_note), 12, false, Style.MUTED));

        final long[] chosen = { start };
        final AlertDialog[] dlg = new AlertDialog[1];
        final Runnable update = () -> {
            java.util.Calendar c = (java.util.Calendar) day[dp.getValue()].clone();
            c.set(java.util.Calendar.HOUR_OF_DAY, hp.getValue());
            c.set(java.util.Calendar.MINUTE, mp.getValue());
            c.set(java.util.Calendar.SECOND, keep[0]);
            c.set(java.util.Calendar.MILLISECOND, keep[1]);
            chosen[0] = c.getTimeInMillis();
            long nowNow = System.currentTimeMillis();
            boolean future = chosen[0] > nowNow;
            shown.setText(shownTime(chosen[0]));
            rel.setText(future ? s(R.string.time_future) : ago(chosen[0]));
            rel.setTextColor(future ? Style.RED : Style.AMBER);
            if (dlg[0] != null) dlg[0].getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!future);
        };
        android.widget.NumberPicker.OnValueChangeListener changed = (p, o, n) -> update.run();
        dp.setOnValueChangedListener(changed); hp.setOnValueChangedListener(changed); mp.setOnValueChangedListener(changed);
        Button nowBtn = new Button(dc);
        nowBtn.setText(s(R.string.now));
        nowBtn.setAllCaps(false);
        nowBtn.setOnClickListener(v -> {
            java.util.Calendar n = java.util.Calendar.getInstance(tz);
            n.setTimeInMillis(System.currentTimeMillis());
            dp.setValue(days - 1); hp.setValue(n.get(java.util.Calendar.HOUR_OF_DAY)); mp.setValue(n.get(java.util.Calendar.MINUTE));
            keep[0] = n.get(java.util.Calendar.SECOND); keep[1] = n.get(java.util.Calendar.MILLISECOND);
            update.run();
        });
        head.addView(nowBtn);
        update.run();
        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        AlertDialog.Builder tb = new AlertDialog.Builder(dc);
        if (!landscape) tb.setTitle(title);
        dlg[0] = tb.setView(sv)
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.ok), (d, w) -> cb.on(Math.min(chosen[0], System.currentTimeMillis())))
                .show();
        update.run();
    }

    private static String[] codesFor(Tccc.March g) {
        switch (g) {
            case M: return new String[] { Treatment.TQ_EXTREMITY, Treatment.TQ_JUNCTIONAL, Treatment.TQ_TRUNCAL, Treatment.DRESSING_HEMOSTATIC, Treatment.DRESSING_PRESSURE, "Other..." };
            case A: return new String[] { Treatment.NPA, Treatment.CRIC, Treatment.ET_TUBE, Treatment.SGA, "Other..." };
            case R: return new String[] { Treatment.O2, Treatment.NEEDLE_D, Treatment.CHEST_TUBE, Treatment.CHEST_SEAL, "Other..." };
            case C: return new String[] { Treatment.FLUID, Treatment.BLOOD, Treatment.TXA, "Other..." };
            case H: return new String[] { Treatment.HYPOTHERMIA_PREVENTION, "Other..." };
            case MEDS: return new String[] { Treatment.ANALGESIC, Treatment.ANTIBIOTIC, Treatment.COMBAT_PILL_PACK, "Other..." };
            default: return new String[] { Treatment.SPLINT, Treatment.EYE_SHIELD, "Other..." };
        }
    }

    interface VitalsCb { void on(Vitals v); }

    /** One dialog for a full set of vitals; AVPU is a button that steps through the four levels. */
    /** "Burned area 23% TBSA (adult)" with the depth split, or the direct estimate and the marked sum. */
    private String tbsaText(Burns.Total t) {
        StringBuilder sb = new StringBuilder(s(t.isEstimate() ? R.string.tbsa_estimate : R.string.tbsa_total, Burns.fmt(t.tbsa())));
        StringBuilder parts = new StringBuilder();
        Tccc.BurnDepth[] d = { Tccc.BurnDepth.PARTIAL, Tccc.BurnDepth.FULL, null };
        double[] v = { t.partial, t.full, t.unassessed };
        for (int i = 0; i < d.length; i++) {
            if (v[i] <= 0) continue;
            if (parts.length() > 0) parts.append(s(R.string.tbsa_separator));
            parts.append(s(R.string.tbsa_part, d[i] == null ? s(R.string.depth_unknown_short) : label(R.array.burn_depth_short, d[i]), Burns.fmt(v[i])));
        }
        if (parts.length() > 0) sb.append(s(R.string.tbsa_breakdown, parts.toString()));
        if (t.isEstimate() && t.sum() > 0) sb.append("\n").append(s(R.string.tbsa_marked_sum, Burns.fmt(t.sum())));
        return sb.toString();
    }

    /** A row of tool buttons with its name before them. */
    private LinearLayout toolRow(String name) {
        LinearLayout l = new LinearLayout(ctx);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBaselineAligned(false);
        TextView t = text(name, 12, true, Style.MUTED);
        t.setSingleLine(true);
        l.addView(t, new LinearLayout.LayoutParams(px(40), ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    /** Tool buttons are smaller than the card's own, to leave room for the figures. */
    private void toolSize(Button b) {
        b.setTextSize(12);
        b.setPadding(px(2), px(3), px(2), px(3));
        b.setMinHeight(px(36)); b.setMinimumHeight(px(36));
        b.setMinWidth(0); b.setMinimumWidth(0);
    }

    /** What a tap in the burn view will do with the brush selected. */
    private String brushHint() {
        if (burnBrush == null) return s(R.string.tap_body_burn);
        String mark = arr(R.array.burn_brush_marks)[BurnBrush.severity(burnBrush.depth)];
        return s(burnScope == BurnBrush.Scope.LIMB ? R.string.tap_body_brush_limb : R.string.tap_body_brush, mark);
    }

    /** What a brush tap did, for the line above the diagram. */
    private String brushText(BurnBrush.Result r, String tapped) {
        if (r.kept != null) return s(R.string.brush_kept, place(tapped), depthShort(r.kept.burnDepth));
        if (!r.changed()) return brushHint();
        BurnBrush.Change first = r.changes.get(0);
        int more = r.changes.size() - 1;
        if (first.burn == null)
            return more > 0 ? s(R.string.brush_removed_more, place(first.region), more) : s(R.string.brush_removed, place(first.region));
        String pct = first.burn.burnPct < 0 ? "?" : Burns.fmt(first.burn.burnPct);
        String depth = depthShort(first.burn.burnDepth);
        return more > 0 ? s(R.string.brush_marked_more, place(first.region), pct, depth, more)
                : s(R.string.brush_marked, place(first.region), pct, depth);
    }

    private String depthShort(Tccc.BurnDepth d) {
        return d == null ? s(R.string.depth_unknown_short) : label(R.array.burn_depth_short, d);
    }

    /** Area and optional depth of the burn on one region; tapping a burned region again edits it. */
    private void burnDialog(final Casualty c, final String region, final String view, final float nx, final float ny, final Runnable redraw) {
        Context dc = dialogContext();
        final Injury existing = Burns.find(c, region);
        final double max = Burns.regionMax(region);
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        final EditText pct = new EditText(dc);
        pct.setHint(s(R.string.hint_burn_pct));
        pct.setInputType(DECIMAL);
        if (existing != null && existing.burnPct >= 0) pct.setText(Burns.fmt(existing.burnPct));
        LinearLayout extent = new LinearLayout(dc);
        extent.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = { s(R.string.burn_whole), "1/2" };
        double[] frac = { 1, 0.5 };
        for (int i = 0; i < names.length; i++) {
            final double f = frac[i];
            Button b = new Button(dc);
            b.setText(names[i]);
            b.setEnabled(!Double.isNaN(max));
            b.setOnClickListener(v -> pct.setText(Burns.fmt(max * f)));
            extent.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        l.addView(extent);
        l.addView(pct);
        TextView depthLabel = new TextView(dc);
        depthLabel.setText(s(R.string.burn_depth));
        depthLabel.setPadding(0, px(8), 0, 0);
        l.addView(depthLabel);
        // Depth as buttons, the chosen one filled with its colour on the diagram; the full name is shown under them.
        final String[] depthNames = arr(R.array.burn_depth_choices);
        final Tccc.BurnDepth[] depthValues = { null, Tccc.BurnDepth.SUPERFICIAL, Tccc.BurnDepth.PARTIAL, Tccc.BurnDepth.FULL };
        // Short labels from the brush bar, whose order is 2nd, 3rd, 1st, no depth.
        String[] brushNames = arr(R.array.burn_brush_labels);
        final String[] shortNames = { brushNames[3], brushNames[2], brushNames[0], brushNames[1] };
        final int[] chosen = { existing == null ? BurnBrush.severity(burnBrush == null ? null : burnBrush.depth)
                : BurnBrush.severity(existing.burnDepth) };
        LinearLayout depthRow = new LinearLayout(dc);
        final Button[] depthBtn = new Button[depthValues.length];
        final TextView depthName = new TextView(dc);
        depthName.setTextSize(13);
        depthName.setPadding(0, px(4), 0, 0);
        final Runnable styleDepth = () -> {
            for (int k = 0; k < depthBtn.length; k++) {
                boolean on = k == chosen[0];
                int fill = on ? BodyMapView.burnColour(depthValues[k]) : Style.CARD;
                depthBtn[k].setBackground(Style.pressable(fill, on ? 0 : Style.GREY, px(8), on ? 0 : px(1)));
                depthBtn[k].setTextColor(on ? Style.on(fill) : Style.TEXT);
                depthBtn[k].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
            depthName.setText(depthNames[chosen[0]]);
        };
        for (int i = 0; i < depthValues.length; i++) {
            final int k = i;
            depthBtn[i] = new Button(dc);
            depthBtn[i].setText(shortNames[i]);
            depthBtn[i].setAllCaps(false);
            depthBtn[i].setTextSize(14);
            depthBtn[i].setMinHeight(px(48)); depthBtn[i].setMinimumHeight(px(48));
            depthBtn[i].setPadding(px(2), px(6), px(2), px(6));
            depthBtn[i].setOnClickListener(v -> { chosen[0] = k; styleDepth.run(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.setMargins(px(2), px(4), px(2), 0);
            depthRow.addView(depthBtn[i], lp);
        }
        styleDepth.run();
        l.addView(depthRow);
        l.addView(depthName);
        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        AlertDialog.Builder b = new AlertDialog.Builder(dc)
                .setTitle(Double.isNaN(max) ? s(R.string.burn_title, place(region)) : s(R.string.burn_title_max, place(region), Burns.fmt(max)))
                .setView(sv)
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.save_short), (d, w) -> {
                    double v;
                    try { v = Double.parseDouble(str(pct).replace(',', '.')); } catch (NumberFormatException x) { v = Double.isNaN(max) ? -1 : max; }
                    Injury i = existing;
                    if (i == null) { i = new Injury(region, Burns.TYPE).at(view, nx, ny); c.injuries.add(i); }
                    i.burnPct = v < 0 ? -1 : Burns.clamp(region, v);
                    i.burnDepth = depthValues[chosen[0]];
                    redraw.run();
                });
        if (existing != null) b.setNeutralButton(s(R.string.remove), (d, w) -> { c.injuries.remove(existing); redraw.run(); });
        b.show();
    }

    /** Total burned area entered directly, e.g. by the palm method; empty falls back to the sum of marked burns. */
    private void tbsaDialog(final Casualty c, final Runnable redraw) {
        Context dc = dialogContext();
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        TextView note = new TextView(dc);
        note.setText(s(R.string.tbsa_note, Burns.fmt(Burns.of(c).sum())));
        l.addView(note);
        final EditText pct = new EditText(dc);
        pct.setHint(s(R.string.hint_burn_pct));
        pct.setInputType(DECIMAL);
        if (c.tbsaEstimate >= 0) pct.setText(Burns.fmt(c.tbsaEstimate));
        l.addView(pct);
        new AlertDialog.Builder(dc).setTitle(s(R.string.tbsa_title)).setView(l)
                .setNegativeButton(s(R.string.cancel), null)
                .setNeutralButton(s(R.string.tbsa_use_sum), (d, w) -> { c.tbsaEstimate = -1; redraw.run(); })
                .setPositiveButton(s(R.string.save_short), (d, w) -> {
                    try { c.tbsaEstimate = Math.max(0, Math.min(100, Double.parseDouble(str(pct).replace(',', '.')))); }
                    catch (NumberFormatException x) { c.tbsaEstimate = -1; }
                    redraw.run();
                }).show();
    }

    private void vitalsDialog(final VitalsCb cb) {
        Context dc = dialogContext();
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        final String[] hints = { s(R.string.hint_pulse), s(R.string.hint_resp_rate), s(R.string.hint_systolic),
                s(R.string.hint_diastolic), s(R.string.hint_spo2), s(R.string.hint_pain) };
        // The unit sits after each field, so it still shows once a number is typed.
        final String[] units = { s(R.string.unit_per_min), s(R.string.unit_per_min), s(R.string.unit_mmhg),
                s(R.string.unit_mmhg), "%", "" };
        final EditText[] f = new EditText[hints.length];
        for (int i = 0; i < hints.length; i += 2) {
            LinearLayout r = new LinearLayout(dc);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            for (int j = i; j < i + 2; j++) {
                f[j] = new EditText(dc);
                f[j].setHint(hints[j]); f[j].setInputType(NUM);
                r.addView(f[j], new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                TextView u = new TextView(dc);
                u.setText(units[j]);
                u.setTextSize(13);
                u.setPadding(px(2), 0, px(j == i ? 10 : 0), 0);
                r.addView(u);
            }
            l.addView(r);
        }
        // When the vitals were taken: now, unless set to an earlier time.
        final long[] at = { 0 };
        LinearLayout atRow = new LinearLayout(dc);
        atRow.setGravity(Gravity.CENTER_VERTICAL);
        final TextView atLabel = new TextView(dc);
        atLabel.setTextSize(15);
        final Runnable showAt = () -> atLabel.setText(s(R.string.vitals_entry_time, at[0] == 0 ? s(R.string.now) : s(R.string.time_with_ago, shownTime(at[0]), ago(at[0]))));
        showAt.run();
        atRow.addView(atLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button atBtn = new Button(dc);
        atBtn.setText(s(R.string.time_button));
        atBtn.setAllCaps(false);
        atBtn.setOnClickListener(v -> timeDialog(s(R.string.vitals_time_title), at[0] == 0 ? System.currentTimeMillis() : at[0], t -> {
            at[0] = System.currentTimeMillis() - t < 60000L ? 0 : t;
            showAt.run();
        }));
        atRow.addView(atBtn);
        l.addView(atRow, 0);
        final Tccc.Avpu[] avpu = { null };
        final Button avpuBtn = new Button(dc);
        avpuBtn.setText(s(R.string.avpu_not_assessed));
        avpuBtn.setOnClickListener(v -> {
            Tccc.Avpu[] all = Tccc.Avpu.values();
            avpu[0] = avpu[0] == null ? all[0] : avpu[0].ordinal() == all.length - 1 ? null : all[avpu[0].ordinal() + 1];
            avpuBtn.setText(avpu[0] == null ? s(R.string.avpu_not_assessed) : s(R.string.avpu_value, label(R.array.avpu_labels, avpu[0])));
        });
        l.addView(avpuBtn);
        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        final int[] max = { 300, 99, 300, 250, 100, 10 }; // in the order of the fields
        final AlertDialog dlg = new AlertDialog.Builder(dc).setTitle(s(R.string.vitals_title)).setView(sv)
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.add), null)
                .show();
        // Set on the button itself, so that the dialog stays open while a value cannot be used:
        // one left out without a word would be missing from the card.
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
            Integer[] n = new Integer[f.length];
            EditText wrong = null;
            for (int i = 0; i < f.length; i++) {
                n[i] = num(str(f[i]), 0, max[i]);
                boolean bad = n[i] == null && !str(f[i]).isEmpty();
                f[i].setError(bad ? s(R.string.vitals_range, hints[i], max[i]) : null);
                if (bad && wrong == null) wrong = f[i];
            }
            if (wrong != null) { wrong.requestFocus(); return; }
            Vitals v = new Vitals(at[0] == 0 ? System.currentTimeMillis() : at[0]);
            v.pulse = n[0]; v.respRate = n[1]; v.systolic = n[2]; v.diastolic = n[3]; v.spo2 = n[4]; v.pain = n[5];
            v.avpu = avpu[0];
            v.source = "manual";
            if (v.summary().isEmpty()) { toast(s(R.string.no_valid_values)); return; }
            dlg.dismiss();
            cb.on(v);
        });
    }

    // ------------------------------------------------------------------ 9-line

    /**
     * The 9-line form. With {@code base} null it writes a new request; otherwise it edits that
     * request, as read from the map, and re-sends it under the same UID with a higher revision.
     */
    void showNineLine(final NineLine base) {
        final boolean editing = base != null;
        final LinearLayout col = screen();
        col.addView(secondary(s(R.string.back), editing ? () -> showRequest(base.uid) : this::showList), margins(0, 0, 0, 8));
        col.addView(header(editing ? s(R.string.edit_request_title, base.title) : s(R.string.nine_line_title), s(R.string.nine_line_sub)));

        // Cards still on scene, plus, when editing, the cards the request already lists.
        final List<Casualty> candidates = new ArrayList<>();
        for (Casualty c : repo.store.sorted())
            if (isOpen(c) || (editing && base.casualtyUids.contains(c.uid))) candidates.add(c);
        final List<CheckBox> boxes = new ArrayList<>();
        LinearLayout who = card(s(R.string.section_to_evacuate));
        if (candidates.isEmpty()) who.addView(text(s(R.string.no_active), 14, false, Style.MUTED));
        for (Casualty c : candidates) {
            String rowText = s(R.string.evacuate_row, c.label(), String.valueOf(c.precedence.letter), precedenceLabel(c.precedence), typeLabel(c.patientType));
            if (!isOpen(c)) rowText += "   [" + statusLabel(c.status) + "]";
            CheckBox cb = check(rowText, editing ? base.casualtyUids.contains(c.uid) : c.status == Tccc.Status.ACTIVE);
            boxes.add(cb); who.addView(cb);
        }
        if (editing && !base.fromKit) who.addView(text(s(R.string.stock_request_note), 12, false, Style.MUTED));
        col.addView(who);

        // 0 = my position, 1 = map centre, 2 = keep the request's site (editing only)
        final int[] site = { editing ? 2 : 0 };
        LinearLayout l12 = card(s(R.string.section_line12));
        String[] sites = editing ? new String[] { s(R.string.my_position), s(R.string.map_centre), s(R.string.keep_site) }
                : new String[] { s(R.string.my_position), s(R.string.map_centre) };
        l12.addView(picker(s(R.string.pickup_site), sites, site[0], i -> site[0] = i));
        // Same default title as the stock ATAK CASEVAC tool: MED.<day>.<HHmmss>, device time.
        SimpleDateFormat f = new SimpleDateFormat("dd.HHmmss", Locale.US);
        final EditText titleEt = edit(s(R.string.hint_request_title), editing ? base.title : "MED." + f.format(new Date()), CAPS);
        final EditText freq = edit(s(R.string.hint_frequency), editing ? base.freq : "", TEXT);
        final EditText callsign = edit(s(R.string.hint_callsign), editing ? base.callsign : repo.callsign(), CAPS);
        l12.addView(titleEt); l12.addView(row(freq, callsign));
        col.addView(l12);

        LinearLayout l4 = card(s(R.string.section_line4));
        final CheckBox hoist = check(s(R.string.hoist), editing && base.hoist), extraction = check(s(R.string.extraction), editing && base.extraction),
                ventilator = check(s(R.string.ventilator), editing && base.ventilator);
        l4.addView(row(hoist, extraction, ventilator));
        final EditText equipOther = edit(s(R.string.hint_other_equipment), editing ? base.equipmentOther : "", TEXT);
        l4.addView(equipOther);
        col.addView(l4);

        LinearLayout l67 = card(s(R.string.section_line67));
        final int[] sec = { editing ? base.security.ordinal() : 0 }, mark = { editing ? base.marking.ordinal() : Tccc.Marking.NONE.ordinal() };
        l67.addView(picker(s(R.string.label_security), arr(R.array.security_labels), sec[0], i -> sec[0] = i));
        l67.addView(picker(s(R.string.label_marking), arr(R.array.marking_labels), mark[0], i -> mark[0] = i));
        final EditText markOther = edit(s(R.string.hint_marking_detail), editing ? base.markingOther : "", TEXT);
        l67.addView(markOther);
        col.addView(l67);

        LinearLayout l9 = card(s(R.string.section_line9));
        final EditText nbc = edit(s(R.string.hint_nbc), editing ? base.nbc : "", CAPS);
        final CheckBox slope = check(s(R.string.slope), editing && base.terrainSlope), rough = check(s(R.string.rough), editing && base.terrainRough),
                loose = check(s(R.string.loose), editing && base.terrainLoose);
        l9.addView(nbc); l9.addView(row(slope, rough, loose));
        final EditText terrainOther = edit(s(R.string.hint_terrain_other), editing ? base.terrainOther : "", TEXT);
        final EditText remarks = edit(s(R.string.hint_remarks), editing ? base.remarks : "", TEXT);
        l9.addView(terrainOther); l9.addView(remarks);
        col.addView(l9);

        col.addView(primary(s(R.string.review_send), () -> {
            final List<Casualty> chosen = new ArrayList<>();
            for (int i = 0; i < boxes.size(); i++) if (boxes.get(i).isChecked()) chosen.add(candidates.get(i));
            if (chosen.isEmpty()) { toast(s(R.string.select_one)); return; }
            final NineLine n;
            if (editing && site[0] == 2) {
                n = NineLine.fromCasualties(str(titleEt), chosen, base.lat, base.lon);
                n.locationText = base.locationText.isEmpty() ? repo.mgrs(n.lat, n.lon) : base.locationText;
            } else {
                double[] p = repo.here(site[0] == 0);
                n = NineLine.fromCasualties(str(titleEt), chosen, p[0], p[1]);
                n.locationText = repo.mgrs(n.lat, n.lon);
            }
            if (editing) {
                // Same request: same UID, the stock-only fields kept, one revision up.
                n.uid = base.uid; n.rev = base.rev + 1; n.casevac = base.casevac; n.extra = base.extra;
                n.terrainSlopeDir = base.terrainSlopeDir;
            }
            n.freq = str(freq); n.callsign = str(callsign);
            n.hoist = hoist.isChecked(); n.extraction = extraction.isChecked(); n.ventilator = ventilator.isChecked();
            n.equipmentOther = str(equipOther);
            n.security = Tccc.Security.values()[sec[0]]; n.marking = Tccc.Marking.values()[mark[0]]; n.markingOther = str(markOther);
            n.nbc = str(nbc); n.terrainSlope = slope.isChecked(); n.terrainRough = rough.isChecked(); n.terrainLoose = loose.isChecked();
            n.terrainOther = str(terrainOther); n.remarks = str(remarks);
            new AlertDialog.Builder(dialogContext())
                    .setTitle(s(R.string.send_title))
                    .setMessage(Readout.nineLine(n))
                    .setNegativeButton(s(R.string.edit), null)
                    .setPositiveButton(s(R.string.send), (d, w) -> {
                        if (!editing) { sendRequest(n, chosen, null); return; }
                        // Someone may have changed the request on the map, here or on another device, while it was open.
                        NineLine now = repo.request(base.uid);
                        if (now == null || !changedSince(base, now)) { sendRequest(n, chosen, base); return; }
                        final NineLine latest = now;
                        new AlertDialog.Builder(dialogContext())
                                .setTitle(s(R.string.conflict_title))
                                .setMessage(s(R.string.conflict_message, base.title))
                                .setNegativeButton(s(R.string.reload), (d2, w2) -> showNineLine(latest))
                                .setPositiveButton(s(R.string.send_anyway), (d2, w2) -> {
                                    n.rev = Math.max(n.rev, latest.rev + 1);
                                    sendRequest(n, chosen, base);
                                })
                                .show();
                    })
                    .show();
        }));
    }

    /** Send a new or edited request and update the status of the cards it adds or drops. */
    private void sendRequest(NineLine n, List<Casualty> chosen, NineLine base) {
        if (!repo.send(n)) { toast(s(R.string.nine_line_rejected)); return; }
        for (Casualty picked : chosen) {
            // The card as it is now, not as it was when the 9-line screen opened: it may have been
            // updated meanwhile, and saving the older copy would undo that.
            Casualty c = repo.store.get(picked.uid);
            if (c == null || c.status != Tccc.Status.ACTIVE) continue;
            repo.markRequested(c.uid);
        }
        if (base != null) {
            // A card taken out of the request goes back on scene, unless another request still lists it.
            for (String uid : base.casualtyUids) {
                Casualty c = repo.store.get(uid);
                if (c == null || n.casualtyUids.contains(uid) || c.status != Tccc.Status.EVAC_REQUESTED) continue;
                boolean elsewhere = false;
                for (NineLine other : repo.requestsFor(uid)) if (!other.uid.equals(n.uid)) elsewhere = true;
                if (elsewhere) continue;
                repo.markReleased(uid);
            }
        }
        toast(s(base == null ? R.string.nine_line_sent : R.string.nine_line_updated, n.title));
        if (base == null) showList(); else showRequest(n.uid);
    }

    /** True if the request on the map is no longer the one the form was opened with. */
    private static boolean changedSince(NineLine base, NineLine now) {
        return now.rev != base.rev || now.updated != base.updated || !Readout.nineLine(now).equals(Readout.nineLine(base))
                || !now.casualtyUids.equals(base.casualtyUids);
    }

    /** After a card leaves the scene, point out the requests that still list it. */
    private void remindStillListed(Casualty c, List<NineLine> requests) {
        if (isOpen(c) || requests.isEmpty()) return;
        StringBuilder titles = new StringBuilder();
        for (NineLine n : requests) { if (titles.length() > 0) titles.append(", "); titles.append(n.title); }
        toast(s(R.string.still_listed, c.label(), titles));
    }

    // ------------------------------------------------------------------ 9-line requests on the map

    private String line3(NineLine n) {
        StringBuilder sb = new StringBuilder();
        for (Tccc.Precedence p : Tccc.Precedence.values())
            if (n.precedence[p.ordinal()] > 0) sb.append(n.precedence[p.ordinal()]).append(p.letter).append(' ');
        return sb.length() == 0 ? "-" : sb.toString().trim();
    }

    void showRequests() {
        LinearLayout col = screen();
        requestsVisible = true;
        List<NineLine> all = repo.requests();
        col.addView(backButton(R.string.back), margins(0, 0, 0, 8));
        col.addView(header(s(R.string.requests_title), s(R.string.requests_sub, all.size())));
        if (all.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text(s(R.string.no_requests), 14, false, Style.MUTED));
            col.addView(empty);
        }
        long now = System.currentTimeMillis();
        for (final NineLine n : all) {
            LinearLayout c = card();
            LinearLayout top = new LinearLayout(ctx);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(text(n.title, 16, true, Style.TEXT), chipParams());
            // Stock ATAK always writes casevac="false", so only a true value says anything.
            if (n.casevac) top.addView(chip("CASEVAC", Style.GREY), chipParams());
            top.addView(chip(n.fromKit ? "CasualtyKit" : "ATAK", n.fromKit ? Style.GREEN : Style.GREY), chipParams());
            c.addView(top);
            c.addView(text(s(R.string.request_summary, line3(n), n.total(), n.locationText.isEmpty() ? "-" : n.locationText), 13, false, Style.TEXT));
            if (n.updated > 0) c.addView(text(s(R.string.updated_ago, elapsed(n.updated, now)), 12, false, Style.MUTED));
            c.setOnClickListener(v -> showRequest(n.uid));
            col.addView(c);
        }
    }

    /**
     * The lines of a request: number, name (spelled out only) and value. Short values are those of
     * {@link Readout#nineLine}, so the screen and the copied text match what is sent and spoken.
     * Spelled out, each value starts with the letter said on the radio for it (Line 6 "N", Line 4
     * "B" for a hoist), so the details can still be read out as the 9-line.
     */
    private List<String[]> nineLineRows(NineLine n, boolean detail) {
        List<String[]> out = new ArrayList<>();
        if (!detail) {
            for (String l : Readout.nineLine(n).split("\n")) {
                int c = l.indexOf(": ");
                if (l.startsWith("9-LINE ") || c < 0) continue;
                String k = l.substring(0, c);
                out.add(new String[] { k.matches("\\d") ? k : "", k.matches("\\d") ? "" : s(R.string.hint_remarks), l.substring(c + 2) });
            }
            return out;
        }
        String[] names = arr(R.array.nine_line_names);
        List<String> v = new ArrayList<>();
        v.add(n.locationText.isEmpty() ? String.format(Locale.US, "%.5f %.5f", n.lat, n.lon) : n.locationText);
        v.add(join(n.freq.isEmpty() ? "" : s(R.string.nl_value, s(R.string.hint_frequency), n.freq),
                n.callsign.isEmpty() ? "" : s(R.string.nl_value, s(R.string.hint_callsign), n.callsign)));
        List<String> l3 = new ArrayList<>();
        for (Tccc.Precedence p : Tccc.Precedence.values())
            if (n.precedence[p.ordinal()] > 0) l3.add(s(R.string.nl_count_letter, precedenceLabel(p), p.letter, n.precedence[p.ordinal()]));
        v.add(join(l3.toArray(new String[0])));
        List<String> l4 = new ArrayList<>();
        if (n.hoist) l4.add(coded('B', s(R.string.hoist)));
        if (n.extraction) l4.add(coded('C', s(R.string.extraction)));
        if (n.ventilator) l4.add(coded('D', s(R.string.ventilator)));
        if (!n.equipmentOther.isEmpty()) l4.add(n.equipmentOther);
        v.add(l4.isEmpty() ? coded('A', s(R.string.nl_none)) : join(l4.toArray(new String[0])));
        String[] types = arr(R.array.patient_type_labels);
        v.add(join(s(R.string.nl_count_letter, types[0], 'L', n.litter), s(R.string.nl_count_letter, types[1], 'A', n.ambulatory)));
        v.add(coded(n.security.letter, label(R.array.security_labels, n.security)));
        v.add(coded(n.marking.letter, label(R.array.marking_labels, n.marking) + (n.markingOther.isEmpty() ? "" : " " + n.markingOther)));
        String[] nat = arr(R.array.nationality_line8_labels);
        List<String> l8 = new ArrayList<>();
        for (Tccc.Nationality x : Tccc.Nationality.values())
            if (n.nationality[x.ordinal()] > 0) l8.add(s(R.string.nl_count_letter, nat[x.ordinal()], x.letter, n.nationality[x.ordinal()]));
        v.add(join(l8.toArray(new String[0])));
        List<String> l9 = new ArrayList<>();
        if (!n.nbc.isEmpty()) l9.add(s(R.string.nl_value, s(R.string.nl_nbc), n.nbc));
        if (n.terrainSlope) l9.add(s(R.string.nl_slope, s(R.string.slope), n.terrainSlopeDir));
        if (n.terrainRough) l9.add(s(R.string.rough));
        if (n.terrainLoose) l9.add(s(R.string.loose));
        if (!n.terrainOther.isEmpty()) l9.add(n.terrainOther);
        v.add(l9.isEmpty() ? s(R.string.nl_none) : join(l9.toArray(new String[0])));
        for (int i = 0; i < 9; i++) out.add(new String[] { String.valueOf(i + 1), names[i], v.get(i) });
        if (!n.remarks.isEmpty()) out.add(new String[] { "", s(R.string.hint_remarks), n.remarks });
        return out;
    }

    /** A value with the letter said for it on the radio first, e.g. "N No enemy". */
    private static String coded(char letter, String value) { return letter + " " + value; }

    /** The parts that are not empty, one per line. */
    private static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (p != null && !p.isEmpty()) { if (b.length() > 0) b.append('\n'); b.append(p); }
        return b.toString();
    }

    void showRequest(final String uid) {
        final NineLine n = repo.request(uid);
        if (n == null) { toast(s(R.string.request_gone)); showRequests(); return; }
        LinearLayout col = screen();
        col.addView(secondary(s(R.string.back), this::showRequests), margins(0, 0, 0, 8));
        col.addView(header(n.title, (n.casevac ? "CASEVAC   " : "") + (n.fromKit ? "CasualtyKit" : "ATAK")));

        // The request line by line, as the 9-line itself ("3: 1A") or spelled out with each line's
        // name; two small buttons switch, as on the card. Copy takes the text of the view on show.
        final Button[] viewBtn = { smallButton(s(R.string.request_view_short), () -> { }),
                smallButton(s(R.string.request_view_detail), () -> { }) };
        LinearLayout viewRow = new LinearLayout(ctx);
        viewRow.setGravity(Gravity.END);
        LinearLayout.LayoutParams firstLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        firstLp.setMargins(0, 0, px(6), 0);
        viewRow.addView(viewBtn[0], firstLp);
        viewRow.addView(viewBtn[1], new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(viewRow, margins(0, 0, 0, 6));

        LinearLayout body = card();
        LinearLayout top = new LinearLayout(ctx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(s(R.string.section_request), 12, true, Style.GREEN);
        title.setLetterSpacing(0.08f);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        final String[] shownText = { "" };
        top.addView(smallButton(s(R.string.copy), () -> {
            ClipboardManager cm = (ClipboardManager) dialogContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("9-line", shownText[0]));
            toast(s(R.string.copied));
        }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(top, margins(0, 0, 0, 6));
        final LinearLayout lines = column();
        body.addView(lines);
        final Runnable showLines = () -> {
            lines.removeAllViews();
            StringBuilder copy = new StringBuilder(requestDetail ? n.title + "\n" : "9-LINE " + n.title + "\n");
            for (String[] l : nineLineRows(n, requestDetail)) {
                LinearLayout r = new LinearLayout(ctx);
                TextView num = text(l[0], 13, true, Style.GREEN);
                num.setTypeface(Typeface.MONOSPACE);
                r.addView(num, new LinearLayout.LayoutParams(px(30), ViewGroup.LayoutParams.WRAP_CONTENT));
                LinearLayout what = column();
                if (!l[1].isEmpty()) what.addView(text(l[1], 12, false, Style.MUTED));
                TextView v = text(l[2].isEmpty() ? "-" : l[2], 14, false, Style.TEXT);
                if (!requestDetail) v.setTypeface(Typeface.MONOSPACE);
                v.setTextIsSelectable(true);
                what.addView(v);
                r.addView(what, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                lines.addView(r, margins(0, 3, 0, 3));
                copy.append(l[0]).append(l[0].isEmpty() ? "" : ": ").append(l[1].isEmpty() ? "" : l[1] + ": ")
                        .append(l[2].replace("\n", "; ")).append('\n');
            }
            // ATAK writes MGRS with invisible left-to-right marks; they would go along into whatever it is pasted in.
            shownText[0] = copy.toString().trim().replaceAll("[\u200E\u200F\u202A-\u202E]", "");
            for (int k = 0; k < 2; k++) {
                boolean on = (k == 1) == requestDetail;
                viewBtn[k].setBackground(Style.pressable(on ? Style.BLUE : Style.CARD, on ? 0 : Style.GREY, px(8), on ? 0 : px(1)));
                viewBtn[k].setTextColor(on ? Style.on(Style.BLUE) : Style.TEXT);
            }
        };
        viewBtn[0].setOnClickListener(v -> { requestDetail = false; showLines.run(); });
        viewBtn[1].setOnClickListener(v -> { requestDetail = true; showLines.run(); });
        showLines.run();
        col.addView(body);

        LinearLayout linked = card(s(R.string.section_linked));
        if (!n.fromKit) linked.addView(text(s(R.string.stock_request_note), 12, false, Style.MUTED));
        int missing = 0;
        for (String cu : n.casualtyUids) {
            final Casualty c = repo.store.get(cu);
            if (c == null) { missing++; continue; }
            linked.addView(secondary(s(R.string.linked_row, c.label(), String.valueOf(c.precedence.letter), precedenceLabel(c.precedence), statusLabel(c.status)),
                    () -> showCard(copy(c), false)), margins(0, 2, 0, 2));
        }
        if (missing > 0) linked.addView(text(s(R.string.cards_not_here, missing), 12, false, Style.MUTED));
        col.addView(linked);

        col.addView(row(
                primary(s(R.string.edit_resend), () -> showNineLine(n)),
                secondary(s(R.string.open_in_atak), () -> { if (!repo.openNative(uid)) toast(s(R.string.request_gone)); })));
        col.addView(secondary(s(R.string.show_on_map), () -> {
            MapItem mi = MapView.getMapView().getRootGroup().deepFindUID(uid);
            if (mi != null) focusOnMap(mi); else toast(s(R.string.request_gone));
        }), margins(0, 6, 0, 0));
    }

    // ------------------------------------------------------------------ widgets

    private Context dialogContext() { return MapView.getMapView().getContext(); }

    /** Empties the detail column and forgets what its screen followed. */
    private void resetDetail() {
        // Whatever replaces a card, its edits are kept first.
        keepEdits();
        // The language can also be changed under ATAK Settings while the pane is closed.
        if (!Lang.tag().equals(resTag)) { resTag = Lang.tag(); res = Lang.resources(ctx); }
        formLocked = false;
        requestsVisible = false;
        overviewVisible = false;
        settingsVisible = false;
        cardChanged = null;
        String closed = editing == null ? null : editing.c.uid;
        editing = null;
        if (closed != null) releasePhotos(closed);
        if (photos != null) photos.release();
        photos = null;
        burnBarChanged = null;
        detailUid = null;
        detailBack = null;
        clocks.clear();
        detailHost.removeAllViews();
    }

    /** A new screen in the detail column: a column in a scroll view. In one column it replaces the list. */
    private LinearLayout screen() {
        resetDetail();
        if (!split) {
            listVisible = false;
            listView = null;
            listClocks.clear();
            listHost.removeAllViews();
        }
        detailShown = true;
        ScrollView sv = new ScrollView(ctx);
        sv.setBackgroundColor(Style.BG);
        sv.setFillViewport(true);
        LinearLayout col = new ButtonColumn(ctx);
        col.setPadding(px(10), px(10), px(10), px(28));
        sv.addView(col);
        detailHost.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        applyLayout();
        return col;
    }

    private void startClocks() {
        if (ticking || (clocks.isEmpty() && listClocks.isEmpty())) return;
        ticking = true;
        root.postDelayed(tick, TICK_MS);
    }

    private LinearLayout column() { LinearLayout l = new LinearLayout(ctx); l.setOrientation(LinearLayout.VERTICAL); return l; }

    private LinearLayout row(View... views) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setBaselineAligned(false);
        for (int i = 0; i < views.length; i++) {
            // Buttons in a row share one height even when a label wraps onto two lines.
            int h = views[i] instanceof Button && !(views[i] instanceof CheckBox) ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, h, 1);
            lp.setMargins(i == 0 ? 0 : px(3), px(3), i == views.length - 1 ? 0 : px(3), px(3));
            l.addView(views[i], lp);
        }
        return l;
    }

    private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(px(l), px(t), px(r), px(b));
        return lp;
    }

    private LinearLayout.LayoutParams chipParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, px(6), 0);
        return lp;
    }

    private TextView text(String s, int sp, boolean bold, int colour) {
        TextView t = new TextView(ctx);
        t.setText(s); t.setTextSize(sp); t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(px(2), px(2), px(2), px(2));
        return t;
    }

    /** Screen title with a smaller line under it. */
    private View header(String title, String sub) {
        LinearLayout l = column();
        l.setPadding(px(2), 0, 0, px(8));
        l.addView(text(title, 20, true, Style.TEXT));
        if (sub != null && !sub.isEmpty()) l.addView(text(sub, 12, false, Style.MUTED));
        return l;
    }

    private LinearLayout card() {
        LinearLayout l = column();
        l.setBackground(Style.round(Style.CARD, Style.STROKE, px(10), px(1)));
        l.setPadding(px(10), px(10), px(10), px(10));
        l.setLayoutParams(margins(0, 0, 0, 10));
        return l;
    }

    private LinearLayout card(String title) {
        LinearLayout l = card();
        TextView t = text(title, 12, true, Style.GREEN);
        t.setLetterSpacing(0.08f);
        t.setPadding(px(2), 0, 0, px(6));
        l.addView(t);
        return l;
    }

    /** Small rounded label, e.g. "TQ on 23 min". */
    private TextView chip(String s, int colour) {
        TextView t = text(s, 11, true, Style.on(colour));
        // A chip squeezed by its neighbours is cut short, not wrapped into a column.
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setBackground(Style.round(colour, 0, px(6), 0));
        t.setPadding(px(7), px(3), px(7), px(3));
        return t;
    }

    private EditText edit(String hint, String value, int inputType) {
        EditText e = new EditText(ctx);
        e.setHint(hint); e.setText(value == null ? "" : value); e.setInputType(inputType);
        e.setTextColor(Style.TEXT); e.setHintTextColor(Style.MUTED); e.setTextSize(15);
        e.setBackground(Style.round(Style.FIELD, Style.STROKE, px(8), px(1)));
        e.setPadding(px(10), px(9), px(10), px(9));
        LinearLayout.LayoutParams lp = margins(0, 3, 0, 3);
        e.setLayoutParams(lp);
        e.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t, int a, int b, int n) { }
            @Override public void onTextChanged(CharSequence t, int a, int b, int n) { }
            @Override public void afterTextChanged(android.text.Editable t) {
                if (editing == null) return;
                root.removeCallbacks(checkEdits);
                root.postDelayed(checkEdits, TEXT_SETTLE_MS);
            }
        });
        return e;
    }

    /** Outlines a control on the card in amber, or draws it as usual. */
    private interface Mark { void amber(boolean on); }

    private Mark fieldMark(final EditText e) {
        return on -> e.setBackground(Style.round(Style.FIELD, on ? Style.AMBER : Style.STROKE, px(8), px(on ? 2 : 1)));
    }
    private Mark buttonMark(final Button b) {
        return on -> b.setBackground(Style.pressable(Style.CARD, on ? Style.AMBER : Style.GREY, px(8), px(on ? 2 : 1)));
    }
    private Mark boxMark(final View v) {
        return on -> v.setBackground(on ? Style.round(Style.CARD, Style.AMBER, px(8), px(2)) : null);
    }

    private Button button(String label, int fill, int stroke, int textColour, final Runnable r) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(textColour);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(Style.pressable(fill, stroke, px(8), stroke == 0 ? 0 : px(1)));
        b.setMinHeight(px(46));
        b.setMinimumHeight(px(46));
        b.setPadding(px(8), px(6), px(8), px(6));
        b.setOnClickListener(v -> r.run());
        return b;
    }
    private Button primary(String label, Runnable r) { return button(label, Style.GREEN, 0, Style.on(Style.GREEN), r); }
    private Button secondary(String label, Runnable r) { return button(label, Style.CARD, Style.GREY, Style.TEXT, r); }
    private Button danger(String label, Runnable r) { return button(label, Style.BG, Style.RED, Style.RED, r); }
    private Button quick(String label, Runnable r) {
        Button b = button(label, Style.FIELD, Style.BLUE, Style.BLUE, r);
        b.setTextSize(12);
        return b;
    }

    private CheckBox check(String label, boolean on) {
        CheckBox c = new CheckBox(ctx);
        c.setText(label); c.setChecked(on); c.setTextColor(Style.TEXT); c.setTextSize(13);
        return c;
    }

    /** Colour key for burn depths, as shaded on the diagram. */
    private View burnLegend() {
        // Two rows of two so the key fits a narrow pane without breaking words.
        LinearLayout col = column();
        String[] names = arr(R.array.burn_depth_labels);
        Tccc.BurnDepth[] order = { Tccc.BurnDepth.SUPERFICIAL, Tccc.BurnDepth.PARTIAL, Tccc.BurnDepth.FULL, null };
        LinearLayout row = null;
        for (int k = 0; k < order.length; k++) {
            if (k % 2 == 0) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                col.addView(row, margins(0, 2, 0, 2));
            }
            Tccc.BurnDepth d = order[k];
            LinearLayout item = new LinearLayout(ctx);
            item.setGravity(Gravity.CENTER_VERTICAL);
            View sw = new View(ctx);
            sw.setBackground(Style.pressable(BodyMapView.burnColour(d), 0, px(3), 0));
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(px(14), px(14));
            sp.setMargins(0, 0, px(6), 0);
            item.addView(sw, sp);
            item.addView(text(d == null ? s(R.string.depth_unknown_short) : names[d.ordinal()], 12, false, Style.MUTED));
            row.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        return col;
    }

    private View removable(String s, Runnable onRemove) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.addView(text(s, 14, false, Style.TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (formLocked) return l;
        Button x = button("X", Style.CARD, Style.GREY, Style.MUTED, onRemove);
        x.setMinHeight(px(38)); x.setMinimumHeight(px(38)); x.setMinWidth(0); x.setMinimumWidth(0);
        l.addView(x, new LinearLayout.LayoutParams(px(44), px(38)));
        return l;
    }

    /** A button showing "label: value" that opens a single-choice list. */
    private Button picker(final String label, final String[] items, int current, final Pick cb) {
        final Button b = secondary(s(R.string.picker_value, label, items[current]), () -> { });
        b.setOnClickListener(v -> choose(label, items, i -> { b.setText(s(R.string.picker_value, label, items[i])); cb.on(i); }));
        return b;
    }

    /** The blood type field with a button beside it that opens the eight types; the field still takes any text. */
    private View withBloodMenu(final EditText blood) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.addView(blood, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button b = secondary("▼", () -> bloodDialog(blood));
        b.setContentDescription(s(R.string.blood_choose));
        b.setMinWidth(0); b.setMinimumWidth(0);
        // As high as the field, so the field stays level with the one beside it.
        b.setMinHeight(0); b.setMinimumHeight(0);
        b.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(48), ViewGroup.LayoutParams.MATCH_PARENT);
        lp.setMargins(px(4), 0, 0, 0);
        l.addView(b, lp);
        return l;
    }

    /** ABO and Rh in one tap: Rh positive in the first row, negative in the second. */
    private void bloodDialog(final EditText blood) {
        Context dc = dialogContext();
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        final AlertDialog[] dlg = new AlertDialog[1];
        String now = str(blood).trim();
        for (String rh : new String[] { "+", "-" }) {
            LinearLayout r = new LinearLayout(dc);
            for (String abo : new String[] { "A", "B", "AB", "O" }) {
                final String type = abo + rh;
                boolean on = type.equalsIgnoreCase(now);
                Button b = new Button(dc);
                b.setText(type);
                b.setAllCaps(false);
                b.setTextSize(18);
                b.setTypeface(Typeface.DEFAULT_BOLD);
                b.setMinHeight(px(56)); b.setMinimumHeight(px(56));
                b.setMinWidth(0); b.setMinimumWidth(0);
                b.setBackground(Style.pressable(on ? Style.BLUE : Style.CARD, on ? 0 : Style.GREY, px(8), on ? 0 : px(1)));
                b.setTextColor(on ? Style.on(Style.BLUE) : Style.TEXT);
                b.setOnClickListener(v -> { blood.setText(type); dlg[0].dismiss(); });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                lp.setMargins(px(3), px(3), px(3), px(3));
                r.addView(b, lp);
            }
            l.addView(r);
        }
        TextView note = new TextView(dc);
        note.setText(s(R.string.blood_note));
        note.setTextSize(13);
        note.setPadding(px(3), px(6), 0, 0);
        l.addView(note);
        dlg[0] = new AlertDialog.Builder(dc).setTitle(s(R.string.hint_blood)).setView(l)
                .setNegativeButton(s(R.string.cancel), null)
                .setNeutralButton(s(R.string.blood_clear), (d, w) -> blood.setText(""))
                .create();
        dlg[0].show();
    }

    private void choose(String title, String[] items, final Pick cb) {
        new AlertDialog.Builder(dialogContext()).setTitle(title)
                .setItems(items, (d, which) -> cb.on(which))
                .setNegativeButton(s(R.string.cancel), null).show();
    }

    private void form(String title, String[] hints, int[] types, final Form cb) {
        Context dc = dialogContext();
        LinearLayout l = new LinearLayout(dc);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(px(16), px(8), px(16), px(8));
        final EditText[] fields = new EditText[hints.length];
        for (int i = 0; i < hints.length; i++) {
            fields[i] = new EditText(dc);
            fields[i].setHint(hints[i]); fields[i].setInputType(types[i]);
            l.addView(fields[i]);
        }
        ScrollView sv = new ScrollView(dc);
        sv.addView(l);
        new AlertDialog.Builder(dc).setTitle(title).setView(sv)
                .setNegativeButton(s(R.string.cancel), null)
                .setPositiveButton(s(R.string.add), (d, w) -> {
                    String[] out = new String[fields.length];
                    for (int i = 0; i < fields.length; i++) out[i] = str(fields[i]);
                    cb.on(out);
                }).show();
    }

    private void report(String title, final String body) {
        new AlertDialog.Builder(dialogContext()).setTitle(title).setMessage(body)
                .setNegativeButton(s(R.string.close), null)
                .setPositiveButton(s(R.string.copy), (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) dialogContext().getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("MIST", body));
                    toast(s(R.string.copied));
                }).show();
    }

    private void toast(String s) { Toast.makeText(dialogContext(), s, Toast.LENGTH_LONG).show(); }

    /**
     * Keeps a name on one line, cut with an ellipsis when too long; when it is cut, a tap shows
     * the whole name. Only when nothing else handles the tap.
     */
    private void oneLine(final TextView t, final String whole, boolean tapToShow) {
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (!tapToShow) return;
        t.setOnClickListener(v -> {
            android.text.Layout lay = t.getLayout();
            if (lay != null && lay.getEllipsisCount(0) > 0) toast(whole);
        });
    }

    private int px(int dps) { return Math.round(dps * dp); }
    private static String str(EditText e) { return e.getText().toString().trim(); }
    /** The text of a field of the card; see {@link #leaveOutComposing}. */
    private String typed(EditText e) {
        if (!leaveOutComposing) return str(e);
        android.text.Editable t = e.getText();
        return Zhuyin.withoutComposing(t, BaseInputConnection.getComposingSpanStart(t), BaseInputConnection.getComposingSpanEnd(t)).trim();
    }
    private static Integer num(String s, int min, int max) {
        try { int v = Integer.parseInt(s.trim()); return v < min || v > max ? null : v; } catch (Exception e) { return null; }
    }
    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append(", "); sb.append(s); }
        return sb.toString();
    }
}
