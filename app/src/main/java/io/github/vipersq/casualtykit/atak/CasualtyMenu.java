package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.util.Log;

import com.atakmap.android.maps.MapView;
import com.atakmap.android.menu.MapMenuReceiver;
import com.atakmap.android.menu.PluginMenuParser;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.InputStream;
import java.io.StringWriter;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import io.github.vipersq.casualtykit.core.CotCodec;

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
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setExpandEntityReferences(false);
            Document doc = f.newDocumentBuilder().parse(in);
            Element menu = doc.getDocumentElement();
            String icon = PluginMenuParser.getItem(pluginContext, ICON);
            String action = PluginMenuParser.getItem(pluginContext, ACTION);
            if (!"menu".equals(menu.getNodeName()) || icon.isEmpty() || action.isEmpty()) {
                Log.w(TAG, "casualty marker menu left as ATAK's: " + path + " not as expected");
                return;
            }
            Element open = doc.createElement("button");
            open.setAttribute("icon", icon);
            open.setAttribute("onClick", action);
            menu.appendChild(open);
            // Each button spans buttonSpan degrees; with one more they would no longer fit the ring.
            int buttons = menu.getElementsByTagName("button").getLength();
            float span = 40f;
            try { span = Float.parseFloat(menu.getAttribute("buttonSpan")); } catch (NumberFormatException ignored) { }
            if (buttons * span > 360f) menu.setAttribute("buttonSpan", String.valueOf(360f / buttons));
            StringWriter out = new StringWriter();
            Transformer t = TransformerFactory.newInstance().newTransformer();
            t.transform(new DOMSource(doc), new StreamResult(out));
            xml = out.toString();
        } catch (Exception e) {
            Log.w(TAG, "casualty marker menu left as ATAK's", e);
        }
    }

    static void clear() { xml = null; }
}
