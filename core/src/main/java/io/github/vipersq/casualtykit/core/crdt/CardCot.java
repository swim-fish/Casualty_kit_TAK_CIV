package io.github.vipersq.casualtykit.core.crdt;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import io.github.vipersq.casualtykit.core.CotCodec;

/**
 * A card as a CoT event: the marker {@link CotCodec#markerCot} writes for the casualty the card
 * shows, so a device without the plugin sees it, with the card added as a detail element. From
 * 0.7 the event carries no {@code __casualtykit} element: 0.6.1 devices do not read these cards.
 */
public final class CardCot {
    private CardCot() {}

    public static String toCot(Card card, long now, long staleMs) {
        try {
            Element ev = CotCodec.parseXml(CotCodec.markerCot(CardBridge.project(card), now, staleMs));
            Document d = ev.getOwnerDocument();
            Node detail = ev.getElementsByTagName("detail").item(0);
            detail.appendChild(CardCodec.element(d, card));
            return CotCodec.writeXml(d);
        } catch (Exception e) {
            throw new IllegalStateException("card encode failed", e);
        }
    }

    /** The card an event carries, or null when it carries none this version can read. */
    public static Card fromCot(String xml) {
        try {
            Element ev = CotCodec.parseXml(xml);
            Node n = ev.getElementsByTagName(CardCodec.DETAIL).item(0);
            if (!(n instanceof Element)) return null;
            Card card = CardCodec.decode((Element) n);
            return card == null || !card.uid.equals(ev.getAttribute("uid")) ? null : card;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Where the event places the marker, as {lat, lon}, or null. When that is not where its card
     * says, a device without the plugin moved the marker; see {@link CardBridge#observeMove}.
     */
    public static double[] point(String xml) {
        try {
            Node p = CotCodec.parseXml(xml).getElementsByTagName("point").item(0);
            if (!(p instanceof Element)) return null;
            return new double[] { Double.parseDouble(((Element) p).getAttribute("lat")), Double.parseDouble(((Element) p).getAttribute("lon")) };
        } catch (Exception e) {
            return null;
        }
    }

    /** True when the event carries a card, readable by this version or not. */
    public static boolean hasCard(String xml) { return xml != null && xml.contains("<" + CardCodec.DETAIL); }
}
