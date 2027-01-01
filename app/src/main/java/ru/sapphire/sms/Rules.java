package ru.sapphire.sms;

import java.time.*;
import java.util.Objects;

/** A schedule is a phone-local date and time, at minute precision. Bit 0 = Mon. */
final class Rules {
    static final long GRACE = 15 * 60_000L;
    static final String[] DAYS = {"Пн","Вт","Ср","Чт","Пт","Сб","Вс"};

    static String number(String input) {
        String n = input.replaceAll("[\\s\\p{Zs}().\\-–‑]", "");
        if (!n.matches("\\+?[0-9]{7,15}"))
            throw new IllegalArgumentException("Введите один номер от 7 до 15 цифр");
        return n;
    }

    static String repeat(int mask) {
        if (mask == 0) return "Один раз";
        if (mask == 127) return "Каждый день";
        if (mask == 31) return "По будням";
        if (mask == 96) return "По выходным";
        StringBuilder s = new StringBuilder();
        for (int i=0; i<7; i++) if ((mask & (1<<i)) != 0) {
            if (s.length()>0) s.append(", ");
            s.append(DAYS[i]);
        }
        return s.toString();
    }

    static boolean accepts(LocalDate d, int mask) {
        return mask == 0 || (mask & (1 << (d.getDayOfWeek().getValue()-1))) != 0;
    }

    static LocalDateTime first(LocalDateTime start, int mask) {
        if (mask < 0 || mask > 127) throw new IllegalArgumentException("Недопустимый повтор");
        LocalDateTime t = start.withSecond(0).withNano(0);
        while (!accepts(t.toLocalDate(), mask)) t = t.plusDays(1);
        return t;
    }

    static long millis(LocalDateTime t, ZoneId zone) {
        return t.atZone(zone).toInstant().toEpochMilli();
    }

    static final class Step {
        final LocalDateTime due, next;
        final boolean expired;
        Step(LocalDateTime due, LocalDateTime next, boolean expired) {
            this.due=due;
            this.next=next;
            this.expired=expired;
        }
    }

    /** At most one occurrence per check. Never backfill multiple missed days. */
    static Step due(LocalDateTime start, int mask, long now, ZoneId zone) {
        return due(start,mask,now,zone,GRACE);
    }
    static Step due(LocalDateTime start,int mask,long now,ZoneId zone,long grace) {
        LocalDateTime t = first(start, mask);
        if (millis(t, zone) > now) return null;
        LocalDateTime next = null;
        if (mask != 0) {
            LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
            LocalDateTime last = today.atTime(t.toLocalTime());
            while (!last.isBefore(t) && (!accepts(last.toLocalDate(),mask)
                    || millis(last,zone)>now)) last = last.minusDays(1);
            if (last.isAfter(t)) t = last;
            next = first(t.plusDays(1),mask);
            while (millis(next,zone) <= now) next=first(next.plusDays(1),mask);
        }
        return new Step(t,next,now-millis(t,zone)>grace || zone.getRules().getValidOffsets(t).isEmpty());
    }

    static boolean same(String expected, String current) {
        return expected != null && Objects.equals(expected,current);
    }

    static String result(int total, int seen, int failed) {
        if (total < 1 || seen < 0 || seen > total || failed < 0 || failed > seen)
            throw new IllegalArgumentException("Некорректный результат SMS");
        if (failed > 0) return "failed";
        return seen == total ? "sent" : "pending";
    }

    private Rules() {}
}
