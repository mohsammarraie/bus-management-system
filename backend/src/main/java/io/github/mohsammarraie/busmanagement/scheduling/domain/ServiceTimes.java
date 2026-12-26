package io.github.mohsammarraie.busmanagement.scheduling.domain;

import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.StopTime;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

public final class ServiceTimes {
    public static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final int MINUTES_PER_DAY = 1440;

    private ServiceTimes() {}

    public static List<Integer> minutes(List<StopTime> times) {
        return times.stream().map(time ->
                time.dayOffset() * MINUTES_PER_DAY + LocalTime.parse(time.time()).toSecondOfDay() / 60).toList();
    }

    public static boolean valid(List<Integer> minutes) {
        if (minutes.size() < 2 || dayOffset(minutes.getFirst()) != 0
                || minutes.getLast() - minutes.getFirst() >= MINUTES_PER_DAY) return false;
        for (int i = 1; i < minutes.size(); i++) {
            if (minutes.get(i) <= minutes.get(i - 1)) return false;
        }
        return true;
    }

    public static String clock(int minute) {
        return localTime(minute).format(CLOCK);
    }

    public static int dayOffset(int minute) {
        return minute / MINUTES_PER_DAY;
    }

    public static OffsetDateTime onDate(LocalDate date, int minute) {
        return date.plusDays(dayOffset(minute)).atTime(localTime(minute)).atZone(ZONE).toOffsetDateTime();
    }

    public static boolean unambiguous(LocalDate date, List<Integer> minutes) {
        return minutes.stream().allMatch(minute -> ZONE.getRules().getValidOffsets(
                date.plusDays(dayOffset(minute)).atTime(localTime(minute))).size() == 1);
    }

    private static LocalTime localTime(int minute) {
        return LocalTime.ofSecondOfDay((minute % MINUTES_PER_DAY) * 60L);
    }
}
