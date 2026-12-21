package com.videosearch.android;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * 自动换行布局：按行排布子视图，一行放不下就换到下一行。
 * 用于「直播频道」里把几十个频道按钮横排满一行后自动换行，
 * 手机、平板、电视（遥控器方向键）都能正常浏览。
 * 只用系统自带能力实现，不引入任何第三方库。
 */
public class FlowLayout extends ViewGroup {

    private int hGap = 0;
    private int vGap = 0;

    public FlowLayout(Context context) {
        super(context);
    }

    public FlowLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public FlowLayout(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
    }

    /** 设置子视图之间的水平与垂直间距（单位 dp） */
    public void setGaps(int hDp, int vDp) {
        float d = getResources().getDisplayMetrics().density;
        hGap = (int) (hDp * d + 0.5f);
        vGap = (int) (vDp * d + 0.5f);
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        int widthSize = MeasureSpec.getSize(widthMeasureSpec);
        int useWidth = widthSize - getPaddingLeft() - getPaddingRight();
        if (widthMode != MeasureSpec.EXACTLY && widthMode != MeasureSpec.AT_MOST) {
            useWidth = Integer.MAX_VALUE / 4;
        }
        if (useWidth <= 0) useWidth = Integer.MAX_VALUE / 4;

        int lineWidth = 0;
        int lineHeight = 0;
        int totalHeight = 0;
        int maxLineWidth = 0;

        final int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int cwSpec = MeasureSpec.makeMeasureSpec(useWidth, MeasureSpec.AT_MOST);
            int chSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            child.measure(cwSpec, chSpec);
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();

            if (lineWidth > 0 && lineWidth + hGap + cw > useWidth) {
                if (lineWidth > maxLineWidth) maxLineWidth = lineWidth;
                totalHeight += lineHeight + vGap;
                lineWidth = cw;
                lineHeight = ch;
            } else {
                lineWidth += (lineWidth > 0 ? hGap : 0) + cw;
                if (ch > lineHeight) lineHeight = ch;
            }
        }
        if (lineWidth > maxLineWidth) maxLineWidth = lineWidth;
        totalHeight += lineHeight;

        int w = getPaddingLeft() + getPaddingRight() + maxLineWidth;
        if (widthMode == MeasureSpec.EXACTLY) w = widthSize;
        else if (widthMode == MeasureSpec.AT_MOST && w > widthSize) w = widthSize;

        int h = getPaddingTop() + getPaddingBottom() + totalHeight;
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int pl = getPaddingLeft();
        int pt = getPaddingTop();
        int avail = getMeasuredWidth() - pl - getPaddingRight();
        int x = pl;
        int y = pt;
        int lineHeight = 0;

        final int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            if (x > pl && x + cw > pl + avail) {
                x = pl;
                y += lineHeight + vGap;
                lineHeight = 0;
            }
            child.layout(x, y, x + cw, y + ch);
            x += cw + hGap;
            if (ch > lineHeight) lineHeight = ch;
        }
    }
}
