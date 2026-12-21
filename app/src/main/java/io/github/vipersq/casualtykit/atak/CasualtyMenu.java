package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.util.Log;

import com.atakmap.android.maps.MapView;
import com.atakmap.android.menu.MapMenuReceiver;
import com.atakmap.android.menu.PluginMenuParser;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.github.vipersq.casualtykit.core.CotCodec;
import io.github.vipersq.casualtykit.core.RadialMenuXml;

/**
 * The radial menus of casualty markers and 9-line request markers: ATAK's own menu for the marker
 * type, read from ATAK at run time so it matches the installed version, with one more button
 * (the white cross) that opens the card or the request in CasualtyKit. The button broadcasts
 * {@link #OPEN} or {@link #OPEN_REQUEST} inside ATAK with the marker's uid.
 */
final class CasualtyMenu {
    private static final String TAG = "CasualtyKit";
    /** In-process (AtakBroadcast) actions the buttons send, with the extra "uid". */
    static final String OPEN = "io.github.vipersq.casualtykit.OPEN_CARD";
    static final String OPEN_REQUEST = "io.github.vipersq.casualtykit.OPEN_REQUEST";
    private static final String ICON = "icons/casualtykit_menu.png";

    /** The marker types that get the button, with ATAK's menu file for when ATAK cannot say, and our action. */
    static final String[] TYPES = { CotCodec.TYPE_CASUALTY, CotCodec.TYPE_NINE_LINE };
    private static final String[] STOCK = { "menus/b-m-p-s-m.xml", "menus/damaged_friendly.xml" };
    private static final String[] ACTION = { "actions/open_card.xml", "actions/open_request.xml" };

    private static final Map<String, String> menus = new ConcurrentHashMap<>();

    private CasualtyMenu() { }

    /** The menu to set on markers of {@code type}, or null to leave them ATAK's own (also before {@link #build}). */
    static String xml(String type) { return type == null ? null : menus.get(type); }

    /** Builds the menus once the plugin starts; a menu that fails leaves those markers on ATAK's menu. */
    static void build(Context pluginContext) {
        menus.clear();
        for (int i = 0; i < TYPES.length; i++) {
            String menu = build(pluginContext, TYPES[i], STOCK[i], ACTION[i]);
            if (menu != null) menus.put(TYPES[i], menu);
        }
    }

    private static String build(Context pluginContext, String type, String stock, String actionPath) {
        String path = null;
        try {
            MapMenuReceiver r = MapMenuReceiver.getInstance();
            if (r != null) path = r.lookupMenu(type);
        } catch (Exception ignored) { }
        if (path == null || path.trim().startsWith("<")) path = stock;
        try (InputStream in = MapView.getMapView().getContext().getAssets().open(path)) {
            // Edited as text (RadialMenuXml), not parsed: no XML parser, nothing resolved or expanded.
            String text = read(in, RadialMenuXml.MAX_LENGTH);
            String icon = PluginMenuParser.getItem(pluginContext, ICON);
            String action = PluginMenuParser.getItem(pluginContext, actionPath);
            String menu = text == null ? null : RadialMenuXml.withButton(text, icon, action);
            if (menu == null) Log.w(TAG, type + " marker menu left as ATAK's: " + path + " not as expected");
            return menu;
        } catch (Exception e) {
            Log.w(TAG, type + " marker menu left as ATAK's", e);
            return null;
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

    /** Forgets the menus and gives back what they were, by type, so the caller can take them off markers. */
    static Map<String, String> clear() {
        Map<String, String> was = new HashMap<>(menus);
        menus.clear();
        return was;
    }
}
