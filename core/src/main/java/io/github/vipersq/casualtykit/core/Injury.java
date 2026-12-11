package io.github.vipersq.casualtykit.core;

/** A wound marked on the DD1380 body diagram. */
public class Injury {
    /** Body region, e.g. "L thigh", "R chest anterior". */
    public String location = "";
    /** e.g. "GSW", "amputation", "burn 9%", "fracture". */
    public String type = "";
    /** Position on the body diagram, normalised 0..1 within the view; negative when not placed on the diagram. */
    public float x = -1f, y = -1f;
    /** {@link BodyMap#FRONT} or {@link BodyMap#BACK}; empty when not placed on the diagram. */
    public String view = "";
    /** For a burn: share of the whole body surface in percent; negative when not given. */
    public double burnPct = -1;
    /** For a burn: depth, or null when not recorded. */
    public Tccc.BurnDepth burnDepth;

    public Injury() {}
    public Injury(String location, String type) { this.location = location; this.type = type; }
    public Injury at(String view, float x, float y) { this.view = view; this.x = x; this.y = y; return this; }
    public boolean onDiagram() { return x >= 0f && y >= 0f && !view.isEmpty(); }
    public boolean isBurn() { return Burns.TYPE.equalsIgnoreCase(type.trim()); }
    public String summary() {
        if (!isBurn() || burnPct < 0) return (type + " " + location).trim();
        return (type + " " + Burns.fmt(burnPct) + "%" + (burnDepth == null ? "" : " " + burnDepth.abbr) + " " + location).trim();
    }
}
