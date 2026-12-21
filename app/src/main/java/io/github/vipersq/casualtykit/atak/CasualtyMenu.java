package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.util.Log;

import com.atakmap.android.maps.MapView;
import com.atakmap.android.menu.MapMenuReceiver;
import com.atakmap.android.menu.PluginMenuParser;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.RadialMenuXml;

/**
 * The radial menu of a casualty marker: ATAK's own menu for the marker type, read from ATAK at
 * run time so it matches the installed version, with one more button that opens the card.
 * The button broadcasts {@link #OPEN} inside ATAK with the marker's uid.
 */
final class CasualtyMenu {
    private static final String TAG = "CasualtyKit";
    /** In-process (AtakBroadcast) action the button sends, with the extra "uid". */
    static final String OPEN = "io.github.vipersq.casualtykit.OPEN_CARD";
    private static final String STOCK = "menus/b-m-p-s-m.xml";
    private static final String ICON = "icons/casualtykit_menu.png";
    private static final String ACTION = "actions/open_card.xml";

    private static volatile String xml;

    private CasualtyMenu() { }

    /** The menu to set on casualty markers, or null to leave them ATAK's own (also before {@link #build}). */
    static String xml() { return xml; }

    /** Builds the menu once the plugin starts; on any failure the markers keep ATAK's menu. */
    static void build(Context pluginContext) {
        xml = null;
        String path = null;
        try {
            MapMenuReceiver r = MapMenuReceiver.getInstance();
            if (r != null) path = r.lookupMenu(CotCodec.TYPE_CASUALTY);
        } catch (Exception ignored) { }
        if (path == null || path.trim().startsWith("<")) path = STOCK;
        try (InputStream in = MapView.getMapView().getContext().getAssets().open(path)) {
            // Edited as text (RadialMenuXml), not parsed: no XML parser, nothing resolved or expanded.
            String stock = read(in, RadialMenuXml.MAX_LENGTH);
            String icon = PluginMenuParser.getItem(pluginContext, ICON);
            String action = PluginMenuParser.getItem(pluginContext, ACTION);
            String menu = stock == null ? null : RadialMenuXml.withButton(stock, icon, action);
            if (menu == null) {
                Log.w(TAG, "casualty marker menu left as ATAK's: " + path + " not as expected");
                return;
            }
            xml = menu;
        } catch (Exception e) {
            Log.w(TAG, "casualty marker menu left as ATAK's", e);
        }
    }

    /** The stream as UTF-8 text, or null if it is longer than {@code max} bytes. */
    private static String read(InputStream in, int max) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) {
            out.write(buf, 0, n);
            if (out.size() > max) return null;
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    static void clear() { xml = null; }
}
