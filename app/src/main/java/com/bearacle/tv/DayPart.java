package com.bearacle.tv;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** The part of the day by the sun: morning, day, evening or night, and which day it belongs to. A "day" runs from one morning to the next, so a night keeps its photo past midnight. */
class DayPart {
    static final String[] NAMES = {"morning", "day", "evening", "night"};
    static final int MORNING = 0, DAY = 1, EVENING = 2, NIGHT = 3;

    final int part;
    final long day;

    DayPart(int part, long day) { this.part = part; this.day = day; }

    /** Counts up by one with every new part. */
    long slot() { return day * 4 + part; }

    DayPart plus(int n) { return new DayPart((int) Math.floorMod(slot() + n, 4L), Math.floorDiv(slot() + n, 4L)); }

    /** This part if it is the wanted one, else the next time that one comes round. */
    DayPart next(int wanted) { return plus(Math.floorMod(wanted - part, 4)); }

    boolean dark() { return dark(part); }

    static boolean dark(int part) { return part == EVENING || part == NIGHT; }

    /** Morning from 30 min before sunrise, day from 90 min after it, evening from 60 min before sunset, night from 45 min after it.
     *  Without usable sun times: 07:00, 09:00, 18:00 and 20:00.
     *  now, rise and set in epoch ms (the sun times may be some days old), offset = the TV's time zone in ms. */
    static DayPart at(long now, long offset, long rise, long set) {
        long start = 420; // minute of the day the morning starts; the other three count from there
        int day = 120, evening = 660, night = 780;
        if (usable(rise, set)) {
            int light = (int) ((set - rise) / 60_000);
            start = Math.floorMod(Math.floorDiv(rise + offset, 60_000L), 1440L) - 30;
            evening = light - 30;
            night = light + 75;
        }
        long m = Math.floorDiv(now + offset, 60_000L) - start;
        long t = Math.floorMod(m, 1440L);
        return new DayPart(t >= night ? NIGHT : t >= evening ? EVENING : t >= day ? DAY : MORNING, Math.floorDiv(m, 1440L));
    }

    /** False where the sun does not rise or set that day (far north and south), and for missing times. */
    static boolean usable(long rise, long set) { return rise > 0 && set - rise >= 60 * 60_000L && set - rise <= 23 * 60 * 60_000L; }

    /** Open-Meteo gives local times without a zone ("2026-12-26T08:16"); the zone is its utc_offset_seconds. */
    static long epoch(String local, int offsetSeconds) { return LocalDateTime.parse(local).toEpochSecond(ZoneOffset.ofTotalSeconds(offsetSeconds)) * 1000; }
}
