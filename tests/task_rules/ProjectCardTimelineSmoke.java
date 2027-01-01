package com.edwinkarolczyk.edhome;

import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

public final class ProjectCardTimelineSmoke {
    private static final ZoneId WARSAW=ZoneId.of("Europe/Warsaw");
    private static final long HOUR=3_600_000L;

    private static void require(boolean good,String failure) {
        if(!good) throw new AssertionError(failure);
    }
    private static long at(String time) {
        return ZonedDateTime.parse(time+"[Europe/Warsaw]").toInstant().toEpochMilli();
    }
    public static void main(String[] args) {
        List<String> pref=ProjectCardOrder.decode("budget,broken,budget,search");
        require(pref.equals(Arrays.asList("budget","search","progress")),"repair old/unknown keys");
        require(ProjectCardOrder.move(pref,"progress","budget"),"move upward");
        require(ProjectCardOrder.move(pref,"progress","search"),"move downward");
        require(!ProjectCardOrder.move(pref,"missing","search"),"reject unknown source");
        require(ProjectCardOrder.decode(String.join(",",pref)).equals(pref),"persist round trip");
        require(!ProjectCardOrder.key(1).equals(ProjectCardOrder.key(2)),"separate project preferences");

        long now=at("2027-03-29T04:00+02:00");
        ProjectWorkTimeline week=new ProjectWorkTimeline(now,WARSAW,7);
        require(week.days.size()==7,"calendar week");
        require(week.days.get(0).date.equals(LocalDate.parse("2027-03-23")),"7-day boundary");
        week.add(1,"same name",at("2027-03-27T23:00+01:00"),at("2027-03-28T04:00+02:00"));
        week.add(2,"same name",at("2027-03-28T08:00+02:00"),at("2027-03-28T10:00+02:00"));
        week.add(2,"same name",at("2027-03-28T12:00+02:00"),at("2027-03-28T13:00+02:00"));
        week.add(3,"running",at("2027-03-29T02:00+02:00"),null);
        week.add(4,"future",now+HOUR,null);
        week.add(5,"bad interval",now,now-HOUR);
        week.add(6,"outside",week.start()-3*HOUR,week.start()-HOUR);
        week.add(7,"enters range",week.start()-HOUR,week.start()+HOUR);
        require(week.days.get(0).millis==HOUR,"clip to requested period");
        require(week.days.get(4).millis==HOUR,"split at local midnight");
        require(week.days.get(5).millis==6*HOUR,"spring DST actually skips an hour");
        require(week.days.get(5).tasks.size()==2,"same title on different tasks stays separate");
        require(week.days.get(5).tasks.get(2L).millis==3*HOUR,"combine sessions on one task");
        require(week.days.get(6).millis==2*HOUR,"active session capped at now");
        require(week.days.get(6).tasks.size()==1,"invalid and future intervals excluded");
        require(week.days.get(2).tasks.isEmpty(),"no fake planned work");
        require(new ProjectWorkTimeline(now,WARSAW,30).days.size()==30,"calendar month range");
        System.out.println("Project cards and work timeline: PASS");
    }
}
