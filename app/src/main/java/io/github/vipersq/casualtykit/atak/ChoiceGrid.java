package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.content.res.Configuration;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * The values to choose from for one item: two side by side where there is room, one under another
 * where there is not. A last one without a neighbour is as wide as both. Landscape settles for
 * narrower buttons than portrait, because there the height is what runs short. When side by side
 * would cut a text off, such as long notes, they stay one under another.
 */
final class ChoiceGrid extends ViewGroup {
    private static final int LANDSCAPE_DP = 150, PORTRAIT_DP = 240;

    private final Context activity;
    private final float dp;
    private final int gap;
    private boolean two;

    /** {@code activity} is the context whose configuration follows the screen when it is turned. */
    ChoiceGrid(Context ctx, Context activity, int gap) {
        super(ctx);
        this.activity = activity;
        this.gap = gap;
        dp = ctx.getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), column = (width - gap) / 2;
        boolean landscape = activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        two = getChildCount() > 1 && column >= (landscape ? LANDSCAPE_DP : PORTRAIT_DP) * dp;
        int height = measureRows(width, column);
        if (two && cutOff()) {
            two = false;
            height = measureRows(width, column);
        }
        setMeasuredDimension(width, resolveSize(height, heightSpec));
    }

    /** Whether the child has a row to itself. */
    private boolean alone(int i) {
        return !two || i % 2 == 0 && i == getChildCount() - 1;
    }

    private int measureRows(int width, int column) {
        int any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), total = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            boolean alone = alone(i);
            int w = MeasureSpec.makeMeasureSpec(alone ? width : column, MeasureSpec.EXACTLY);
            v.measure(w, any);
            int h = v.getMeasuredHeight();
            if (!alone) {
                View next = getChildAt(++i);
                next.measure(w, any);
                h = Math.max(h, next.getMeasuredHeight());
                // Both as high as the higher one.
                int same = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
                v.measure(w, same);
                next.measure(w, same);
            }
            total += (total > 0 ? gap : 0) + h;
        }
        return total;
    }

    private boolean cutOff() {
        for (int i = 0; i < getChildCount(); i++) {
            Layout text = getChildAt(i) instanceof TextView ? ((TextView) getChildAt(i)).getLayout() : null;
            if (text != null && text.getLineCount() > 0 && !alone(i) && text.getEllipsisCount(text.getLineCount() - 1) > 0) return true;
        }
        return false;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int top = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            v.layout(0, top, v.getMeasuredWidth(), top + v.getMeasuredHeight());
            if (!alone(i)) {
                View next = getChildAt(++i);
                next.layout(v.getMeasuredWidth() + gap, top, v.getMeasuredWidth() + gap + next.getMeasuredWidth(), top + next.getMeasuredHeight());
            }
            top += v.getMeasuredHeight() + gap;
        }
    }
}
