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
    private final ToolbarItem toolbarItem;
    /**
     * Tool icon. ATAK tints only layer 0 (the cross) with the user's icon colour. Layers 1 and 2,
     * a dark ring and a dot, keep their own colours and show the most urgent open precedence.
     */
    private final LayerDrawable toolIcon;
    private final Drawable iconRing, iconDot;
    private final Repo repo = new Repo();
    private Pane pane;
    private Ui ui;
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
        Tccc.Precedence top = null;
        for (Casualty c : repo.store.sorted())
            if (c.status.isOpen() && (top == null || c.precedence.ordinal() < top.ordinal())) top = c.precedence;
        int alpha = top == null ? 0 : 255;
        if (top != null) iconDot.setColorFilter(top.argb, PorterDuff.Mode.SRC_IN);
        iconRing.setAlpha(alpha);
        iconDot.setAlpha(alpha);
        // Only the button that registered last gets this callback; others update on their next redraw.
        toolIcon.invalidateSelf();
    }

    @Override
    public void onStart() {
        applyDefaultNationality();
        PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext())
                .registerOnSharedPreferenceChangeListener(nationalityListener);
        repo.start();
        if (uiService != null)
            uiService.addToolbarItem(toolbarItem);
        ToolsPreferenceFragment.register(new ToolsPreferenceFragment.ToolPreference(
                pluginContext.getString(R.string.app_name),
                pluginContext.getString(R.string.prefs_summary),
                CasualtyKitPreferences.KEY,
                pluginContext.getResources().getDrawable(R.drawable.ic_launcher, null),
                new CasualtyKitPreferences(pluginContext)));
    }

    @Override
    public void onStop() {
        PreferenceManager.getDefaultSharedPreferences(MapView.getMapView().getContext())
                .unregisterOnSharedPreferenceChangeListener(nationalityListener);
        repo.stop();
        if (ui != null) ui.dispose();
        // Close the pane so its views and the Ui behind them are not left on screen by an unloaded plugin.
        if (uiService != null && pane != null && uiService.isPaneVisible(pane))
            uiService.closePane(pane);
        if (uiService != null)
            uiService.removeToolbarItem(toolbarItem);
        ToolsPreferenceFragment.unregister(CasualtyKitPreferences.KEY);
    }

    private void applyDefaultNationality() {
        repo.setMissingNationality(CardDefaults.nationality(
                Lang.resources(pluginContext).getString(R.string.nationality_default_key)));
    }

    private void showPane() {
        if (pane == null) {
            FrameLayout root = new FrameLayout(pluginContext);
            ui = new Ui(pluginContext, root, repo);
            pane = new PaneBuilder(root)
                    .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                    .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.5D)
                    .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 0.5D)
                    .build();
        }
        ui.showList();
        if (!uiService.isPaneVisible(pane))
            uiService.showPane(pane, null);
    }
}
