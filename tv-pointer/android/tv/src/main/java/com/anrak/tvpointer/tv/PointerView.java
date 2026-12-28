package com.anrak.tvpointer.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** 화살표 포인터. 화살표 끝이 (HOT, HOT) 비율 자리에 온다. */
final class PointerView extends View {
    static final float HOT = 0.12f;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow = new Path();

    PointerView(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(Color.WHITE);
        fill.setColor(0xFFE0245E);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float o = w * HOT, s = w * 0.78f;
        arrow.reset();
        arrow.moveTo(o, o);
        arrow.lineTo(o + s * 0.30f, o + s);
        arrow.lineTo(o + s * 0.47f, o + s * 0.47f);
        arrow.lineTo(o + s, o + s * 0.30f);
        arrow.close();
        line.setStrokeWidth(w * 0.07f);
    }

    @Override protected void onDraw(Canvas c) {
        c.drawPath(arrow, fill);
        c.drawPath(arrow, line);
    }

    void press() {
        animate().cancel();
        setScaleX(0.75f);
        setScaleY(0.75f);
        animate().scaleX(1).scaleY(1).setDuration(180).start();
    }
}
