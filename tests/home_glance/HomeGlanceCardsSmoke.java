package com.edwinkarolczyk.edhome;

import java.util.Arrays;
import java.util.List;

public final class HomeGlanceCardsSmoke {
    private static void equal(Object expected,Object actual) {
        if(!expected.equals(actual))
            throw new AssertionError("Expected "+expected+", got "+actual);
    }

    public static void main(String[] args) {
        List<String> defaults=HomeGlanceCards.decode(null);
        equal(Arrays.asList("projects","today","overdue"),defaults);
        equal(Arrays.asList(),HomeGlanceCards.decode(""));
        List<String> cards=HomeGlanceCards.decode("shopping,today,wrong,today,waste");
        equal(Arrays.asList("shopping","today","waste"),cards);
        equal(Arrays.asList("today","waste"),HomeGlanceCards.select(cards,"shopping",false));
        equal(Arrays.asList("shopping","today","waste","projects"),
            HomeGlanceCards.select(cards,"projects",true));
        equal(cards,HomeGlanceCards.select(cards,"today",true));
        equal(Arrays.asList("today","shopping","waste"),HomeGlanceCards.move(cards,"today",-1));
        equal(Arrays.asList("shopping","waste","today"),HomeGlanceCards.move(cards,"today",1));
        equal(cards,HomeGlanceCards.move(cards,"shopping",-1));
        equal(cards,HomeGlanceCards.move(cards,"waste",1));
        equal(cards,HomeGlanceCards.move(cards,"unknown",1));
        equal(cards,HomeGlanceCards.decode(String.join(",",cards)));
        equal(0,HomeGlanceCards.step(2,1,3));
        equal(2,HomeGlanceCards.step(0,-1,3));
        equal(0,HomeGlanceCards.step(0,1,1));
        equal(0,HomeGlanceCards.step(0,1,0));
        System.out.println("Home glance card selection and navigation: PASS");
    }
}
