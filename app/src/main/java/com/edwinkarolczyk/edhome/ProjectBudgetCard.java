package com.edwinkarolczyk.edhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.edhome.shared.ProjectBudgetSummary;
import java.util.function.Consumer;

/** Compact, expandable budget view. Its bar is decorative: amounts are always written out. */
final class ProjectBudgetCard extends LinearLayout {
    private final TextView limit, current, planned, breakdown, note;
    private final Button toggle;
    private final BudgetBar bar;
    private final int red;
    private boolean expanded;
    private ProjectBudgetSummary latest;

    ProjectBudgetCard(Context ctx, int ink, int subdued, int track, int green, int yellow,
            int red, boolean expanded, Consumer<Boolean> onToggle) {
        super(ctx);
        this.expanded=expanded;
        this.red=red;
        setOrientation(VERTICAL);
        limit=label(13,subdued,true);
        limit.setText("Budżet");
        current=label(18,ink,true);
        current.setText("Przeliczam koszty projektu…");
        bar=new BudgetBar(ctx,track,green,yellow);
        LayoutParams barSize=new LayoutParams(LayoutParams.MATCH_PARENT,dp(8));
        barSize.setMargins(0,dp(5),0,dp(3));
        addView(bar,barSize);
        bar.setVisibility(GONE);
        planned=label(13,ink,false);
        toggle=new Button(ctx, null, android.R.attr.borderlessButtonStyle);
        toggle.setAllCaps(false);
        toggle.setMinHeight(dp(44));
        toggle.setMinimumHeight(dp(44));
        toggle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        toggle.setTextColor(ink);
        toggle.setPadding(0,0,dp(12),0);
        addView(toggle,new LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT));
        breakdown=label(13,ink,false);
        note=label(12,subdued,false);
        note.setText(ProjectBudgetSummary.FORECAST_NOTE);
        toggle.setOnClickListener(v->{
            this.expanded=!this.expanded;
            onToggle.accept(this.expanded);
            updateDisclosure();
        });
        updateDisclosure();
    }

    void setBudget(ProjectBudgetSummary budget) {
        latest=budget;
        bar.setBudget(budget);
        if(budget==null) {
            limit.setText("Budżet");
            current.setText("Koszt jest chwilowo niedostępny.");
            planned.setText("");
            planned.setVisibility(GONE);
        } else {
            limit.setText(budget.limitLine(MoneyRules::format));
            current.setText(compose(budget.currentLine(MoneyRules::format),
                budget.currentBalanceLine(MoneyRules::format),budget.remainingNow));
            String after=budget.plannedPurchases>0L?budget.plannedBalanceLine(MoneyRules::format):"";
            planned.setText(compose(budget.plannedLine(MoneyRules::format),after,
                budget.remainingWithPurchases));
            planned.setVisibility(VISIBLE);
            breakdown.setText(budget.breakdown(MoneyRules::format));
        }
        updateDisclosure();
    }

    private CharSequence compose(String amount,String balance,Long remaining) {
        String text=amount+(balance.isEmpty()?"":"  ·  "+balance);
        if(balance.isEmpty()||remaining==null||remaining>=0L)return text;
        SpannableString marked=new SpannableString(text);
        int start=text.lastIndexOf(": ")+2;
        marked.setSpan(new ForegroundColorSpan(red),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return marked;
    }

    private void updateDisclosure() {
        toggle.setText(expanded?"▴ Ukryj rozbicie kosztów":"▾ Pokaż rozbicie kosztów");
        toggle.setVisibility(latest==null?GONE:VISIBLE);
        int state=expanded&&latest!=null?VISIBLE:GONE;
        breakdown.setVisibility(state);
        note.setVisibility(state);
    }

    private TextView label(int size,int color,boolean bold) {
        TextView row=new TextView(getContext());
        row.setTextSize(size);
        row.setTextColor(color);
        if(bold)row.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        addView(row,new LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT));
        return row;
    }

    private int dp(int value) {
        return Math.round(value*getResources().getDisplayMetrics().density);
    }

    private static final class BudgetBar extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip=new Path();
        private final RectF bounds=new RectF();
        private final int track,green,yellow;
        private ProjectBudgetSummary budget;

        BudgetBar(Context ctx,int track,int green,int yellow) {
            super(ctx);
            this.track=track;
            this.green=green;
            this.yellow=yellow;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setBudget(ProjectBudgetSummary budget) {
            this.budget=budget;
            setVisibility(budget!=null&&budget.hasBar()?VISIBLE:GONE);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if(budget==null||!budget.hasBar())return;
            float w=getWidth(),h=getHeight(),r=h/2f;
            bounds.set(0,0,w,h);
            clip.reset();
            clip.addRoundRect(bounds,r,r,Path.Direction.CW);
            int save=canvas.save();
            canvas.clipPath(clip);
            canvas.drawColor(track);
            paint.setColor(yellow);
            canvas.drawRect(0,0,(float)(w*budget.withPurchasesFraction()),h,paint);
            paint.setColor(green);
            canvas.drawRect(0,0,(float)(w*budget.usedFraction()),h,paint);
            canvas.restoreToCount(save);
        }
    }
}
