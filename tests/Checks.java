package ru.sapphire.sms;

import java.time.*;

public final class Checks {
    static int checks;
    static void check(boolean yes) {
        ++checks;
        if(!yes) throw new AssertionError("Check "+checks);
    }
    static void wrong(String s) {
        try { Rules.number(s); throw new AssertionError("Bad number accepted"); }
        catch(IllegalArgumentException ex) { checks++; }
    }
    public static void main(String[] args) {
        ZoneId z=ZoneId.of("Europe/Moscow");
        LocalDateTime t=LocalDateTime.of(2026,12,30,9,0);
        long now=Rules.millis(t,z);
        check(Rules.due(t,0,now-1,z)==null);
        check(!Rules.due(t,0,now,z).expired);
        check(Rules.due(t,0,now,z).next==null);
        check(!Rules.due(t,0,now+899999,z).expired);
        check(!Rules.due(t,0,now+900000,z).expired);
        check(Rules.due(t,0,now+900001,z).expired);
        for(int m:new int[]{5,15,30,60,120}){
            long limit=m*60000L;
            check(!Rules.due(t,127,now+limit,z,limit).expired);
            check(Rules.due(t,127,now+limit+1,z,limit).expired);
        }
        check(Rules.due(t,127,now,z).next.equals(t.plusDays(1)));
        check(Rules.due(t,4,now,z).next.equals(t.plusDays(7)));
        check(Rules.first(t,96).equals(t.plusDays(3)));
        check(Rules.first(t,1).equals(t.plusDays(5)));
        check(Rules.due(t,31,Rules.millis(t.plusDays(2),z),z).next.equals(t.plusDays(5)));
        Rules.Step afterBoot=Rules.due(t,127,Rules.millis(t.plusDays(3).plusMinutes(5),z),z);
        check(!afterBoot.expired);
        check(afterBoot.due.equals(t.plusDays(3)));
        check(afterBoot.next.equals(t.plusDays(4)));
        check(Rules.due(afterBoot.next,127,Rules.millis(t.plusDays(3).plusMinutes(6),z),z)==null);
        check(Rules.due(t,0,now,ZoneId.of("Asia/Yekaterinburg")).expired);
        ZoneId berlin=ZoneId.of("Europe/Berlin");
        LocalDateTime spring=LocalDateTime.of(2026,3,29,2,30);
        LocalDateTime autumn=LocalDateTime.of(2026,10,25,2,30);
        check(Instant.ofEpochMilli(Rules.millis(spring,berlin)).atZone(berlin).getHour()==3);
        check(Rules.due(spring,127,Rules.millis(spring,berlin),berlin).expired);
        check(Rules.due(spring,127,Rules.millis(spring,berlin),berlin).next.equals(spring.plusDays(1)));
        check(Rules.due(autumn,127,Rules.millis(autumn,berlin),berlin).next.equals(autumn.plusDays(1)));
        check(Rules.due(autumn.plusDays(1),127,Rules.millis(autumn,berlin)+3600000,berlin)==null);
        check(Rules.first(LocalDateTime.of(2028,2,28,7,30),2).getDayOfMonth()==29);
        check(Rules.number("+7 (900) 000-00-00").equals("+79000000000"));
        wrong("112");wrong("*101#");wrong("1234567;9876543");wrong("+1+2345678");
        wrong("1234567890123456");wrong("абв");wrong("");
        check(Rules.result(1,1,0).equals("sent"));
        check(Rules.result(3,2,0).equals("pending"));
        check(Rules.result(3,1,1).equals("failed"));
        check(Rules.result(3,3,0).equals("sent"));
        check(!Rules.same(null,null));
        check(!Rules.same("first","stale"));
        check(Rules.same("first","first"));
        for(int mask=1;mask<=127;mask++) {
            for(int i=0;i<14;i++){
                LocalDateTime d=t.plusDays(i);
                LocalDateTime first=Rules.first(d,mask);
                check(Rules.accepts(first.toLocalDate(),mask) && !first.isBefore(d) && first.isBefore(d.plusDays(7)));
                Rules.Step step=Rules.due(first,mask,Rules.millis(first, z),z);
                check(step!=null && step.next.isAfter(first) && !step.next.isAfter(first.plusDays(7)));
                check(Rules.accepts(step.next.toLocalDate(),mask));
                check(Rules.due(step.next,mask,Rules.millis(first,z),z)==null);
            }
        }
        System.out.println("PASS: "+checks+" checks. No telephony calls.");
    }
}
