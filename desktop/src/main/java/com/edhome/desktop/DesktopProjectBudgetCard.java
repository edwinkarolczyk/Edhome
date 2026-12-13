package com.edhome.desktop;

import com.edhome.shared.ProjectBudgetSummary;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.util.function.Consumer;
import java.util.function.LongFunction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;

final class DesktopProjectBudgetCard extends JPanel {
    private final JLabel limit=new JLabel("Budżet");
    private final JLabel current=new JLabel("Przeliczam koszty projektu…");
    private final JLabel planned=new JLabel();
    private final JLabel breakdown=new JLabel();
    private final JButton toggle=new JButton();
    private final BudgetBar bar=new BudgetBar();
    private final LongFunction<String> money;
    private boolean expanded;
    private ProjectBudgetSummary latest;

    DesktopProjectBudgetCard(Color surface,Color ink,Color muted,boolean expanded,
            Consumer<Boolean> onToggle,LongFunction<String> money) {
        this.money=money;
        this.expanded=expanded;
        setLayout(new BoxLayout(this,BoxLayout.Y_AXIS));
        setBackground(surface);
        setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(new Color(55,67,82),1,true),
            BorderFactory.createEmptyBorder(8,12,8,12)));
        JPanel title=new JPanel(new BorderLayout(8,0));
        title.setAlignmentX(LEFT_ALIGNMENT);
        title.setOpaque(false);
        limit.setForeground(muted);
        limit.setFont(limit.getFont().deriveFont(Font.BOLD));
        title.add(limit,BorderLayout.CENTER);
        toggle.setFocusable(true);
        title.add(toggle,BorderLayout.EAST);
        title.setMaximumSize(new Dimension(Integer.MAX_VALUE,title.getPreferredSize().height));
        add(title);
        current.setForeground(ink);
        current.setFont(current.getFont().deriveFont(Font.BOLD,16f));
        add(current);
        add(Box.createVerticalStrut(3));
        add(bar);
        add(Box.createVerticalStrut(3));
        planned.setForeground(ink);
        add(planned);
        breakdown.setForeground(muted);
        add(breakdown);
        bar.setVisible(false);
        toggle.addActionListener(event->{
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
            planned.setVisible(false);
        } else {
            limit.setText(budget.limitLine(money));
            current.setText(combine(budget.currentLine(money),budget.currentBalanceLine(money),
                budget.remainingNow));
            String after=budget.plannedPurchases>0L?budget.plannedBalanceLine(money):"";
            planned.setText(combine(budget.plannedLine(money),after,budget.remainingWithPurchases));
            planned.setVisible(true);
            breakdown.setText("<html>"+escape(budget.breakdown(money)).replace("\n","<br>")
                +"<br><small>"+escape(ProjectBudgetSummary.FORECAST_NOTE)+"</small></html>");
        }
        updateDisclosure();
    }

    private void updateDisclosure() {
        toggle.setText(expanded?"▴ Ukryj rozbicie kosztów":"▾ Pokaż rozbicie kosztów");
        toggle.setVisible(latest!=null);
        breakdown.setVisible(expanded&&latest!=null);
        revalidate();
        repaint();
    }

    private static String combine(String amount,String balance,Long remaining) {
        String result=escape(amount);
        if(!balance.isEmpty()) {
            int afterColon=balance.indexOf(": ")+2;
            result+=" &nbsp;·&nbsp; ";
            if(remaining!=null&&remaining<0L&&afterColon>1)
                result+=escape(balance.substring(0,afterColon))
                    +"<font color='#ff9191'>"+escape(balance.substring(afterColon))+"</font>";
            else result+=escape(balance);
        }
        return "<html>"+result+"</html>";
    }

    private static String escape(String text) {
        return text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
    }

    private static final class BudgetBar extends JComponent {
        private ProjectBudgetSummary budget;

        BudgetBar() {
            setAlignmentX(LEFT_ALIGNMENT);
            setPreferredSize(new Dimension(160,8));
            setMaximumSize(new Dimension(Integer.MAX_VALUE,8));
        }

        void setBudget(ProjectBudgetSummary budget) {
            this.budget=budget;
            setVisible(budget!=null&&budget.hasBar());
            repaint();
        }

        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if(budget==null||!budget.hasBar())return;
            Graphics2D g=(Graphics2D)graphics.create();
            try {
                int w=getWidth(),h=getHeight();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                RoundRectangle2D shape=new RoundRectangle2D.Float(0,0,w,h,h,h);
                g.clip(shape);
                g.setColor(new Color(65,75,87));
                g.fillRect(0,0,w,h);
                g.setColor(new Color(252,201,82));
                g.fillRect(0,0,(int)Math.round(w*budget.withPurchasesFraction()),h);
                g.setColor(new Color(107,201,132));
                g.fillRect(0,0,(int)Math.round(w*budget.usedFraction()),h);
            } finally { g.dispose(); }
        }
    }
}
