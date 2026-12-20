package io.github.vipersq.casualtykit.atak;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import java.util.HashSet;
import java.util.Set;

/**
 * The casualty card's sections as boxes: two columns side by side where there is room for both,
 * one under another where there is not. Each section keeps the column it was given, so a section
 * that grows while it is edited does not move the others to the other column. In two columns a
 * section can be stretched down to where the other column ends, so the two end together.
 */
final class SectionGrid extends ViewGroup {
    private final int twoColumnsFrom, gap;
    private final Set<View> second = new HashSet<>();
    private View stretch;

    /** Two columns from {@code twoColumnsFrom} pixels wide; {@code gap} pixels between boxes. */
    SectionGrid(Context ctx, int twoColumnsFrom, int gap) {
        super(ctx);
        this.twoColumnsFrom = twoColumnsFrom;
        this.gap = gap;
    }

    /** Adds a section; in two columns it goes in the second when {@code secondColumn}. */
    void add(View section, boolean secondColumn) {
        if (secondColumn) second.add(section);
        addView(section);
    }

    /** In two columns, the section that grows when its column is the shorter one, if it is last there. */
    void stretch(View section) {
        stretch = section;
    }

    private int columnOf(View v, boolean two) {
        return two && second.contains(v) ? 1 : 0;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        boolean two = width >= twoColumnsFrom;
        int columnWidth = two ? (width - gap) / 2 : width;
        int[] height = new int[2];
        int childWidth = MeasureSpec.makeMeasureSpec(columnWidth, MeasureSpec.EXACTLY);
        int childHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            v.measure(childWidth, childHeight);
            int c = columnOf(v, two);
            if (height[c] > 0) height[c] += gap;
            height[c] += v.getMeasuredHeight();
        }
        if (two && stretch != null && stretch.getVisibility() != GONE && lastIn(columnOf(stretch, true)) == stretch) {
            int c = columnOf(stretch, true), more = height[1 - c] - height[c];
            if (more > 0) {
                stretch.measure(childWidth, MeasureSpec.makeMeasureSpec(stretch.getMeasuredHeight() + more, MeasureSpec.EXACTLY));
                height[c] += more;
            }
        }
        setMeasuredDimension(width, resolveSize(Math.max(height[0], height[1]), heightSpec));
    }

    private View lastIn(int column) {
        View last = null;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() != GONE && columnOf(v, true) == column) last = v;
        }
        return last;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int width = r - l;
        boolean two = width >= twoColumnsFrom;
        int columnWidth = two ? (width - gap) / 2 : width;
        int[] top = new int[2];
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            int c = columnOf(v, two);
            int left = c == 0 ? 0 : columnWidth + gap;
            v.layout(left, top[c], left + v.getMeasuredWidth(), top[c] + v.getMeasuredHeight());
            top[c] += v.getMeasuredHeight() + gap;
        }
    }
}
