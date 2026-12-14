package com.ygoleague.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A season's weeks: week 1 begins at the first week start ({@link WeekBoundary}) on or after the
 * start date, and each week runs to the same local moment a week later. Week 0 is the pre-season
 * (setup and draft). Spring-free.
 *
 * <p><b>Off weeks (YGO-180)</b> take up a week of the calendar without matches and without a number
 * of their own: the calendar is a run of slots, each a numbered week or an off week, so week numbers
 * always count rounds of matches (week 4, an off week, week 5). During an off week the season's week
 * number is the next week's, as in week 0, which shares week 1's: claims, trades and rule changes made
 * then count towards the week that follows.
 *
 * @param slots the calendar's weeks in order: {@code true} for an off week, {@code false} for a numbered one
 */
public record SeasonCalendar(WeekBoundary boundary, LocalDate startDate, List<Boolean> slots) {

    public SeasonCalendar {
        slots = List.copyOf(slots);
        if (!slots.contains(false)) throw new IllegalArgumentException("A calendar needs at least one week");
    }

    /** Numbered weeks only. */
    public SeasonCalendar(WeekBoundary boundary, LocalDate startDate, int weekCount) {
        this(boundary, startDate, Collections.nCopies(Math.max(weekCount, 0), false));
    }

    /**
     * {@code weekCount} numbered weeks, with an off week before each week listed in {@code offBefore}
     * (a week listed twice has two off weeks before it). Entries outside 2..weekCount are ignored: an off
     * week sits between two weeks of matches.
     */
    public static SeasonCalendar of(WeekBoundary boundary, LocalDate startDate, int weekCount, List<Integer> offBefore) {
        List<Boolean> slots = new ArrayList<>();
        for (int week = 1; week <= weekCount; week++) {
            for (Integer before : offBefore) if (before != null && before == week && week >= 2) slots.add(true);
            slots.add(false);
        }
        return new SeasonCalendar(boundary, startDate, slots);
    }

    /** A numbered week of the season. */
    public record SeasonWeek(int number, ZonedDateTime start, ZonedDateTime end) {}

    /** An off week, just before week {@code beforeWeek}. */
    public record OffWeek(int beforeWeek, ZonedDateTime start, ZonedDateTime end) {}

    public int weekCount() {
        return (int) slots.stream().filter(off -> !off).count();
    }

    public ZonedDateTime firstWeekStart() {
        ZonedDateTime midnight = startDate.atStartOfDay(boundary.zone());
        WeekBoundary.Week containing = boundary.weekContaining(midnight.toInstant());
        return containing.start().toInstant().equals(midnight.toInstant()) ? containing.start() : containing.end();
    }

    public List<SeasonWeek> weeks() {
        ZonedDateTime first = firstWeekStart();
        List<SeasonWeek> weeks = new ArrayList<>(weekCount());
        int number = 0;
        for (int s = 1; s <= slots.size(); s++) {
            if (!slots.get(s - 1)) weeks.add(new SeasonWeek(++number, startOfSlot(first, s), startOfSlot(first, s + 1)));
        }
        return weeks;
    }

    public List<OffWeek> offWeeks() {
        ZonedDateTime first = firstWeekStart();
        List<OffWeek> off = new ArrayList<>();
        int number = 0;
        for (int s = 1; s <= slots.size(); s++) {
            if (slots.get(s - 1)) off.add(new OffWeek(number + 1, startOfSlot(first, s), startOfSlot(first, s + 1)));
            else number++;
        }
        return off;
    }

    /**
     * 0 before week 1 (pre-season), 1..weekCount during the season, weekCount + 1 once it's over. In an
     * off week, the number of the week after it.
     */
    public int weekNumberAt(Instant instant) {
        int slot = slotAt(instant);
        if (slot == 0) return 0;
        int number = 0;
        for (int s = 1; s <= Math.min(slot, slots.size()); s++) if (!slots.get(s - 1)) number++;
        if (slot > slots.size()) return number + 1;
        return slots.get(slot - 1) ? number + 1 : number;
    }

    /** Whether the instant falls in an off week. */
    public boolean offAt(Instant instant) {
        int slot = slotAt(instant);
        return slot >= 1 && slot <= slots.size() && slots.get(slot - 1);
    }

    /**
     * Which slot of the calendar the instant falls in, counting on past the last one as if the weeks went
     * on: 0 before week 1, 1 for the first slot, and so on.
     */
    public int slotAt(Instant instant) {
        ZonedDateTime first = firstWeekStart();
        if (instant.isBefore(first.toInstant())) return 0;
        // A first guess from whole days (an Instant has no weeks), then exact against the local week starts.
        int slot = (int) Math.max(1, java.time.temporal.ChronoUnit.DAYS.between(first.toInstant(), instant) / 7);
        while (!instant.isBefore(startOfSlot(first, slot + 1).toInstant())) slot++;
        while (slot > 1 && instant.isBefore(startOfSlot(first, slot).toInstant())) slot--;
        return slot;
    }

    /** When slot {@code s} (1-based) begins. Anchored to local wall-clock time, like WeekBoundary, so weeks follow daylight saving. */
    public ZonedDateTime slotStart(int s) {
        return startOfSlot(firstWeekStart(), s);
    }

    private ZonedDateTime startOfSlot(ZonedDateTime first, int s) {
        return ZonedDateTime.of(first.toLocalDate().plusWeeks(s - 1L), boundary.startTime(), boundary.zone());
    }
}
