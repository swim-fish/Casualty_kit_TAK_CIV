package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.widget.FrameLayout;

import com.atak.plugins.impl.PluginContextProvider;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.maps.MapItem;
import com.atakmap.app.preferences.ToolsPreferenceFragment;

import gov.tak.api.plugin.IPlugin;
import gov.tak.api.plugin.IServiceController;
import gov.tak.api.ui.IHostUIService;
import gov.tak.api.ui.Pane;
import gov.tak.api.ui.PaneBuilder;
import gov.tak.api.ui.ToolbarItem;
import gov.tak.api.ui.ToolbarItemAdapter;
import gov.tak.platform.marshal.MarshalManager;
import io.github.vipersq.casualtykit.core.Casualty;
import io.github.vipersq.casualtykit.core.Tccc;

/** Plugin entry point: a toolbar button that opens the casualty pane. */
public class CasualtyKitPlugin implements IPlugin {

    private final Context pluginContext;
    private final IHostUIService uiService;
    /**
     * Opens the card of a casualty marker, or the request of a 9-line marker, from the marker's
     * radial menu; see {@link CasualtyMenu}.
     */
    private final android.content.BroadcastReceiver openFromMenu = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, android.content.Intent intent) {
            final String uid = intent.getStringExtra("uid");
            if (uid == null || uiService == null) return;
            final boolean request = CasualtyMenu.OPEN_REQUEST.equals(intent.getAction());
            MapView mv = MapView.getMapView();
            if (mv == null) return;
            mv.post(() -> {
                if (!showPane(uid, request))
                    android.util.Log.w("CasualtyKit", "no " + (request ? "request " : "card ") + uid + " to open from the map");
            });
        }
    };
    private final ToolbarItem toolbarItem;
    /**
     * Tool icon. ATAK tints only layer 0 (the cross) with the user's icon colour. Layers 1 and 2,
     * a dark ring and a dot, keep their own colours and show the most urgent open precedence.
     */
    private final LayerDrawable toolIcon;
    private final Drawable iconRing, iconDot;
    private final Repo repo = new Repo();
    /** The pane on show or last shown: {@link #halfPane} or {@link #fullPane}, both around {@link #root}. */
    private Pane pane, halfPane, fullPane;
    private FrameLayout root;
    private Ui ui;
    /** Whether the pane covers the whole screen. Kept on this device only, not in the shared settings. */
    private static final String KEY_FULL_SCREEN = "casualtykit_device.full_screen";
    /**
     * Cards that give no nationality show the default nationality; follow its setting and the
     * language, whose default it is when unset. Held here because Android keeps only a weak
     * reference to it.
     */
    private final SharedPreferences.OnSharedPreferenceChangeListener nationalityListener = (p, key) -> {
        if (CardDefaults.KEY_NATIONALITY.equals(key) || "casualtykit.language".equals(key)) applyDefaultNationality();
    };

    public CasualtyKitPlugin(IServiceController serviceController) {
        PluginContextProvider ctxProvider = serviceController.getService(PluginContextProvider.class);
        pluginContext = ctxProvider.getPluginContext();
        pluginContext.setTheme(R.style.ATAKPluginTheme);
        Dd1380Export.plugin = pluginContext;
        uiService = serviceController.getService(IHostUIService.class);

        toolIcon = (LayerDrawable) pluginContext.getResources().getDrawable(R.drawable.ic_tool).mutate();
        iconRing = toolIcon.findDrawableByLayerId(R.id.icon_ring);
        iconDot = toolIcon.findDrawableByLayerId(R.id.icon_dot);
        iconRing.setAlpha(0);
        iconDot.setAlpha(0);
        repo.onAnyChange = this::updateIcon;

        // A Drawable keeps the layers; a Bitmap would flatten them and ATAK would tint the dot too.
        toolbarItem = new ToolbarItem.Builder(
                pluginContext.getString(R.string.app_name),
                MarshalManager.marshal(
                        toolIcon,
                        android.graphics.drawable.Drawable.class,
                        gov.tak.api.commons.graphics.Drawable.class))
                .setListener(new ToolbarItemAdapter() {
                    @Override
                    public void onClick(ToolbarItem item) {
                        showPane();
                    }
                })
                .setIdentifier(pluginContext.getPackageName())
                .build();
    }

    /**
     * Shows a dot in the colour of the most urgent precedence among casualties still on scene
     * (red A/B, amber C, green D/E) and hides it when there are none.
     */
    private void updateIcon() {
        Tccc.Precedence top = repo.store.mostUrgentOpen();
        int alpha = top == null ? 0 : 255;
        if (top != null) iconDot.setColorFilter(top.argb, PorterDuff.Mode.SRC_IN);
        iconRing.setAlpha(alpha);
        iconDot.setAlpha(alpha);
        // Only the button that registered last gets this callback; others update on their next redraw.
        toolIcon.invalidateSelf();
    }

    @Override
    public void onStart() {
        Dd1380Export.plugin = pluginContext;
        repo.onAnyChange = this::updateIcon;
        applyDefaultNationality();
        PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext())
                .registerOnSharedPreferenceChangeListener(nationalityListener);
        // Before the markers are put back, so they get the radial menu with "open card".
        CasualtyMenu.build(pluginContext);
        AtakBroadcast.DocumentedIntentFilter open = new AtakBroadcast.DocumentedIntentFilter();
        open.addAction(CasualtyMenu.OPEN, "Open a casualty card from its marker's radial menu");
        open.addAction(CasualtyMenu.OPEN_REQUEST, "Open a 9-line request from its marker's radial menu");
        AtakBroadcast.getInstance().registerReceiver(openFromMenu, open);
        repo.start();
        repo.transfer = new PhotoTransfer(repo, pluginContext);
        if (uiService != null)
            uiService.addToolbarItem(toolbarItem);
        ToolsPreferenceFragment.register(new ToolsPreferenceFragment.ToolPreference(
                pluginContext.getString(R.string.app_name),
                pluginContext.getString(R.string.prefs_summary),
                CasualtyKitPreferences.KEY,
                pluginContext.getResources().getDrawable(R.drawable.ic_launcher, null),
                new CasualtyKitPreferences(pluginContext, repo)));
    }

    @Override
    public void onStop() {
        PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext())
                .unregisterOnSharedPreferenceChangeListener(nationalityListener);
        AtakBroadcast.getInstance().unregisterReceiver(openFromMenu);
        // Markers left on the map go back to ATAK's own menu, whose buttons still work.
        for (java.util.Map.Entry<String, String> menu : CasualtyMenu.clear().entrySet()) {
            for (MapItem mi : MapView.getMapView().getRootGroup().deepFindItems("type", menu.getKey()))
                if (menu.getValue().equals(mi.getMetaString("menu", null))) mi.removeMetaData("menu");
        }
        // Edits not saved yet, while the storage is still open.
        // Whatever goes wrong there, the rest still has to be stopped.
        try {
            if (ui != null) ui.keepEdits();
        } catch (RuntimeException e) {
            android.util.Log.e("CasualtyKit", "could not keep the open card's edits", e);
        }
        if (repo.transfer != null) repo.transfer.dispose();
        repo.transfer = null;
        repo.stop();
        if (ui != null) ui.dispose();
        // Close the pane so its views and the Ui behind them are not left on screen by an unloaded plugin.
        if (uiService != null && pane != null && uiService.isPaneVisible(pane))
            uiService.closePane(pane);
        if (uiService != null)
            uiService.removeToolbarItem(toolbarItem);
        ToolsPreferenceFragment.unregister(CasualtyKitPreferences.KEY);
        CasualtyKitPreferences.stopped();
        Dd1380Export.clearCache();
        Dd1380Export.plugin = null;
        ui = null;
        root = null;
        pane = null;
        halfPane = null;
        fullPane = null;
    }

    private void applyDefaultNationality() {
        repo.setMissingNationality(CardDefaults.nationality(
                Lang.resources(pluginContext).getString(R.string.nationality_default_key)));
    }

    private void showPane() { showPane(null, false); }

    /** Shows the pane with the list, or with the card of {@code uid} when given. False when there is no such card. */
    /** Opens the pane on the list, or on the card (or, with {@code request}, the 9-line request) of {@code uid}. */
    private boolean showPane(String uid, boolean request) {
        if (root == null) {
            root = new FrameLayout(pluginContext);
            ui = new Ui(pluginContext, root, repo);
            ui.fullScreen = new Ui.FullScreen() {
                @Override public boolean on() { return fullScreen(); }
                @Override public void set(boolean on) { setFullScreen(on); }
            };
        }
        boolean opening = pane == null || !uiService.isPaneVisible(pane);
        if (opening) {
            pane = paneFor(fullScreen());
            ui.resetBurnBrush();
        }
        boolean found = true;
        if (uid == null) ui.showList();
        else {
            // A pane just opened starts on the list, so Back from the card leads there.
            if (opening) ui.showList();
            found = request ? ui.openRequest(uid) : ui.openCard(uid);
        }
        if (!uiService.isPaneVisible(pane))
            uiService.showPane(pane, null);
        return found;
    }

    private static SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext());
    }

    private boolean fullScreen() { return prefs().getBoolean(KEY_FULL_SCREEN, false); }

    /** A pane's size is fixed when it is built, so each size has its own pane around the same views. */
    private Pane paneFor(boolean full) {
        if (full && fullPane == null) fullPane = buildPane(1.0D);
        if (!full && halfPane == null) halfPane = buildPane(0.5D);
        return full ? fullPane : halfPane;
    }

    private Pane buildPane(double ratio) {
        return new PaneBuilder(root)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, ratio)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, ratio)
                .build();
    }

    /** Shows the pane in the other size, keeping what is on it. */
    private void setFullScreen(boolean on) {
        prefs().edit().putBoolean(KEY_FULL_SCREEN, on).apply();
        Pane next = paneFor(on);
        if (next == pane) return;
        Pane old = pane;
        pane = next;
        if (old == null || !uiService.isPaneVisible(old)) return;
        uiService.closePane(old);
        // The views go to the new pane at once: take them off the old one if closing left them there.
        if (root.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) root.getParent()).removeView(root);
        uiService.showPane(next, null);
        ui.paneMoved();
    }
}
