package com.edhome.desktop;

import com.edhome.shared.ProjectBudgetSummary;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class DesktopProjectBudgetCardTest {
    private static <T> List<T> components(Container root,Class<T> cls) {
        List<T> list=new ArrayList<>();
        for(Component child:root.getComponents()) {
            if(cls.isInstance(child))list.add(cls.cast(child));
            if(child instanceof Container)list.addAll(components((Container)child,cls));
        }
        return list;
    }

    @Test void cardDisclosesDetailsAndDisplaysOnlyDeficitInRed() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            List<Boolean> state=new ArrayList<>();
            var card=new DesktopProjectBudgetCard(Color.BLACK,Color.WHITE,Color.LIGHT_GRAY,
                false,state::add,Long::toString);
            var button=components(card,JButton.class).get(0);
            card.setBudget(new ProjectBudgetSummary(20000L,5000,9000,7500));
            assertTrue(button.getText().contains("Pokaż"));
            var details=components(card,JLabel.class).get(3);
            int compact=card.getPreferredSize().height;
            assertFalse(details.isVisible());
            assertTrue(components(card,JLabel.class).get(2).getText().contains(
                "Po zakupach zabraknie: <font color='#ff9191'>1500</font>"));
            button.doClick(0);
            assertEquals(List.of(true),state);
            assertTrue(details.isVisible());
            assertTrue(details.getText().contains("Materiały kupione"));
            assertTrue(card.getPreferredSize().height>compact);
            card.setBudget(new ProjectBudgetSummary(20000L,12500,9000,0));
            assertTrue(details.isVisible());
            assertTrue(components(card,JLabel.class).get(1).getText().contains("Przekroczono o"));
            button.doClick(0);
            assertEquals(List.of(true,false),state);
            assertFalse(details.isVisible());
        });
    }

    @Test void renderedBarShowsActualPurchasesAndRoomAtCorrectPositions() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var card=new DesktopProjectBudgetCard(Color.BLACK,Color.WHITE,Color.GRAY,
                false,ignored->{},Long::toString);
            card.setBudget(new ProjectBudgetSummary(20000L,4000,2000,3000));
            Component bar=card.getComponent(3);
            assertTrue(bar.isVisible());
            bar.setSize(100,8);
            BufferedImage image=new BufferedImage(100,8,BufferedImage.TYPE_INT_ARGB);
            var g=image.createGraphics();
            try {bar.paint(g);} finally {g.dispose();}
            assertEquals(new Color(107,201,132).getRGB(),image.getRGB(15,4));
            assertEquals(new Color(252,201,82).getRGB(),image.getRGB(37,4));
            assertEquals(new Color(65,75,87).getRGB(),image.getRGB(62,4));
            card.setBudget(new ProjectBudgetSummary(null,4000,2000,3000));
            assertFalse(bar.isVisible());
            card.setBudget(new ProjectBudgetSummary(0L,4000,2000,3000));
            assertFalse(bar.isVisible());
        });
    }
}
