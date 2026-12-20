package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

/**
 * A column whose buttons stop growing at a set width, so a wide screen such as a tablet does not
 * stretch them right across. A button on its own is at most that wide; a row of buttons that share
 * the row at most that wide each, so they stay side by side. Narrower than that, nothing changes.
 */
final class ButtonColumn extends LinearLayout {
    private final int maxButton;

    /** {@code maxButton} pixels at most for a button; 0 for no limit. */
    ButtonColumn(Context ctx, int maxButton) {
        super(ctx);
        setOrientation(VERTICAL);
        this.maxButton = maxButton;
    }

    @Override
    protected void measureChildWithMargins(View child, int widthSpec, int widthUsed, int heightSpec, int heightUsed) {
        int cap = cap(child);
        if (cap > 0 && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
            MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
            int room = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight() - lp.leftMargin - lp.rightMargin - widthUsed;
            if (room > cap) {
                int h = getChildMeasureSpec(heightSpec, getPaddingTop() + getPaddingBottom() + lp.topMargin + lp.bottomMargin + heightUsed, lp.height);
                child.measure(MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY), h);
                return;
            }
        }
        super.measureChildWithMargins(child, widthSpec, widthUsed, heightSpec, heightUsed);
    }

    /** The most a child may be wide, or 0 when it is not a full-width button or row of buttons. */
    private int cap(View v) {
        if (maxButton <= 0) return 0;
        if (v.getLayoutParams() == null || v.getLayoutParams().width != LayoutParams.MATCH_PARENT) return 0;
        if (v instanceof Button) return isButton(v) ? maxButton : 0;
        if (!(v instanceof LinearLayout) || ((LinearLayout) v).getOrientation() != HORIZONTAL) return 0;
        LinearLayout row = (LinearLayout) v;
        int buttons = 0, gaps = 0;
        for (int i = 0; i < row.getChildCount(); i++) {
            View c = row.getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            LayoutParams lp = (LayoutParams) c.getLayoutParams();
            if (lp.weight <= 0 || !isButton(c)) return 0;
            buttons++;
            gaps += lp.leftMargin + lp.rightMargin;
        }
        return buttons == 0 ? 0 : buttons * maxButton + gaps;
    }

    private static boolean isButton(View v) {
        return v instanceof Button && !(v instanceof CompoundButton);
    }
}
