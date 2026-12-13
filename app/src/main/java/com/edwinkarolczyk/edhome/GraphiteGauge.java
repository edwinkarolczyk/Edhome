package com.edwinkarolczyk.edhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

final class GraphiteGauge extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip=new Path();
    private final RectF rect=new RectF();
    private final int highlight,track,plan;
    private double actual,planned;
    GraphiteGauge(Context ctx,UiSkin skin) {
        super(ctx);
        this.highlight=skin.accent;
        this.track=skin.projectTrack();
        this.plan=skin.projectPlanned();
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void fraction(double actual,double planned) {
        this.actual=Math.max(0,Math.min(actual,1));
        this.planned=Math.max(this.actual,Math.min(planned,1));
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        int width=getWidth(),height=getHeight();
        if(width<=0||height<=0)return;
        float radius=height/2f;
        rect.set(0,0,width,height);
        clip.reset();
        clip.addRoundRect(rect,radius,radius,Path.Direction.CW);
        int state=canvas.save();
        canvas.clipPath(clip);
        canvas.drawColor(track);
        paint.setColor(plan);
        canvas.drawRect(0,0,(float)(width*planned),height,paint);
        paint.setColor(highlight);
        canvas.drawRect(0,0,(float)(width*actual),height,paint);
        canvas.restoreToCount(state);
    }
}
