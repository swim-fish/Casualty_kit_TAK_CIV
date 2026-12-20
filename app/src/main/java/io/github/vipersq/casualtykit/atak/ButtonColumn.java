package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

/**
 * A column whose buttons can be kept as narrow as one column of the card's sections. Where the
 * sections sit in two columns ({@link SectionGrid}), a button on its own, or a row of buttons that
 * share the row, is at most as wide as one section, so a wide screen does not stretch it right
 * across. Where the sections are one under another, buttons are as wide as they are. Without
 * {@link #capToSectionColumn} it is a plain vertical LinearLayout.
 */
final class ButtonColumn extends LinearLayout {
    private int twoColumnsFrom, gap;

    ButtonColumn(Context ctx) {
        super(ctx);
        setOrientation(VERTICAL);
    }

    /** Caps buttons to one section column; the arguments are those of the {@link SectionGrid}. */
    void capToSectionColumn(int twoColumnsFrom, int gap) {
        this.twoColumnsFrom = twoColumnsFrom;
        this.gap = gap;
        requestLayout();
    }

    @Override
    protected void measureChildWithMargins(View child, int widthSpec, int widthUsed, int heightSpec, int heightUsed) {
        if (twoColumnsFrom > 0 && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED && wide(child)) {
            MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            int inner = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
            int cap = (inner - gap) / 2 - lp.leftMargin - lp.rightMargin;
            if (inner >= twoColumnsFrom && cap > 0) {
                int h = getChildMeasureSpec(heightSpec, getPaddingTop() + getPaddingBottom() + lp.topMargin + lp.bottomMargin + heightUsed, lp.height);
                child.measure(MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY), h);
                return;
            }
        }
        super.measureChildWithMargins(child, widthSpec, widthUsed, heightSpec, heightUsed);
    }

    /** Whether the child is a full-width button, or a full-width row of buttons that share it. */
    private static boolean wide(View v) {
        if (v.getLayoutParams() == null || v.getLayoutParams().width != LayoutParams.MATCH_PARENT) return false;
        if (v instanceof Button) return isButton(v);
        if (!(v instanceof LinearLayout) || ((LinearLayout) v).getOrientation() != HORIZONTAL) return false;
        LinearLayout row = (LinearLayout) v;
        int buttons = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            View c = row.getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            if (((LayoutParams) c.getLayoutParams()).weight <= 0 || !isButton(c)) return false;
            buttons++;
        }
        return buttons > 0;
    }

    private static boolean isButton(View v) {
        return v instanceof Button && !(v instanceof CompoundButton);
    }
}
