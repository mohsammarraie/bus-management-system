package io.github.mohsammarraie.busmanagement.scheduling.application;

import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.*;
import io.github.mohsammarraie.busmanagement.scheduling.domain.ServiceTimes;
import io.github.mohsammarraie.busmanagement.scheduling.persistence.SchedulingRepository;
import io.github.mohsammarraie.busmanagement.trips.api.TripModels.AssignDriver;
import io.github.mohsammarraie.busmanagement.trips.persistence.TripRepository;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static io.github.mohsammarraie.busmanagement.scheduling.application.SchedulingException.Reason.*;

@Service
@PreAuthorize("hasRole('ADMIN')")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class SchedulingService {
    private final SchedulingRepository repository;
    private final TripRepository trips;

    public SchedulingService(SchedulingRepository repository, TripRepository trips) {
        this.repository = repository;
        this.trips = trips;
    }

    public Page<Schedule> schedules(Long routeId, int page, int size) {
        return repository.schedules(routeId, page, size);
    }

    public Schedule schedule(long id) {
        return requireSchedule(id, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Schedule createSchedule(CreateSchedule command) {
        var route = repository.lockRoute(command.routeId()).orElseThrow(() -> new SchedulingException(ROUTE_NOT_FOUND));
        if (command.active() && !route.active()) throw new SchedulingException(ROUTE_INACTIVE);
        var stops = repository.routeStops(route.id());
        List<Integer> minutes = validateTimes(command.stopTimes(), stops.stream().map(SchedulingRepository.StopSnapshot::id).toList());
        long id = repository.insertSchedule(route, command.active());
        repository.replaceStops(id, stops, minutes);
        return requireSchedule(id, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Schedule updateSchedule(long id, UpdateSchedule command) {
        var current = requireSchedule(id, true);
        checkVersion(current.version(), command.version(), SCHEDULE_VERSION_CONFLICT);
        boolean changedTimes = !command.stopTimes().equals(toStopTimes(current));
        if (!changedTimes && current.active() == command.active()) return current;
        if (changedTimes && repository.hasAssignments(id)) throw new SchedulingException(SCHEDULE_IN_USE);
        var route = repository.lockRoute(current.routeId()).orElseThrow(() -> new SchedulingException(ROUTE_NOT_FOUND));
        if (command.active() && !route.active()) throw new SchedulingException(ROUTE_INACTIVE);
        if (changedTimes) {
            var stops = repository.routeStops(route.id());
            List<Integer> minutes = validateTimes(command.stopTimes(), stops.stream().map(SchedulingRepository.StopSnapshot::id).toList());
            repository.replaceStops(id, stops, minutes);
        }
        repository.updateSchedule(id, changedTimes ? route.code() : current.routeCode(), command.active());
        return requireSchedule(id, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteSchedule(long id, long version) {
        var current = requireSchedule(id, true);
        checkVersion(current.version(), version, SCHEDULE_VERSION_CONFLICT);
        if (repository.hasAssignments(id)) throw new SchedulingException(SCHEDULE_IN_USE);
        repository.deleteSchedule(id);
    }

    public Page<Assignment> assignments(LocalDate date, Long busId, int page, int size) {
        if (date != null) validateDate(date);
        return repository.assignments(date, busId, null, page, size);
    }

    public Assignment assignment(long id) {
        return repository.assignment(id).orElseThrow(() -> new SchedulingException(ASSIGNMENT_NOT_FOUND));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Assignment createAssignment(CreateAssignment command) {
        var schedule = requireSchedule(command.scheduleId(), true);
        Window window = reserve(schedule, command.busId(), command.busId(), command.serviceDate(), 0);
        return assignment(repository.insertAssignment(schedule.id(), command.busId(), command.serviceDate(),
                window.start(), window.end()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Assignment updateAssignment(long id, UpdateAssignment command) {
        var schedule = requireSchedule(assignment(id).scheduleId(), true);
        var current = assignment(id);
        checkVersion(current.version(), command.version(), ASSIGNMENT_VERSION_CONFLICT);
        if (current.busId() == command.busId() && current.serviceDate().equals(command.serviceDate())) return current;
        if (current.tripId() != null) throw new SchedulingException(ASSIGNMENT_IN_USE);
        Window window = reserve(schedule, current.busId(), command.busId(), command.serviceDate(), id);
        repository.updateAssignment(id, command.busId(), command.serviceDate(), window.start(), window.end());
        return assignment(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteAssignment(long id, long version) {
        requireSchedule(assignment(id).scheduleId(), true);
        var current = assignment(id);
        checkVersion(current.version(), version, ASSIGNMENT_VERSION_CONFLICT);
        if (current.tripId() != null) throw new SchedulingException(ASSIGNMENT_IN_USE);
        repository.lockBuses(List.of(current.busId()));
        repository.deleteAssignment(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Assignment assignDriver(long id, AssignDriver command) {
        requireSchedule(assignment(id).scheduleId(), true);
        var current = assignment(id);
        checkVersion(current.version(), command.version(), ASSIGNMENT_VERSION_CONFLICT);
        if (Objects.equals(current.driverId(), command.driverId())) return current;
        if (current.tripId() != null) throw new SchedulingException(ASSIGNMENT_IN_USE);
        if (command.driverId() != null && !trips.driverExists(command.driverId())) {
            throw new SchedulingException(DRIVER_NOT_FOUND);
        }
        repository.assignDriver(id, command.driverId());
        return assignment(id);
    }

    private Window reserve(Schedule schedule, long oldBus, long busId, LocalDate date, long except) {
        validateDate(date);
        if (!schedule.active()) throw new SchedulingException(SCHEDULE_INACTIVE);
        var route = repository.lockRoute(schedule.routeId()).orElseThrow(() -> new SchedulingException(ROUTE_NOT_FOUND));
        if (!route.active()) throw new SchedulingException(ROUTE_INACTIVE);
        // All assignment writes take the schedule lock first, then bus locks in ascending ID order.
        var buses = repository.lockBuses(Stream.of(oldBus, busId).distinct().sorted().toList());
        var bus = buses.stream().filter(row -> row.id() == busId).findFirst()
                .orElseThrow(() -> new SchedulingException(BUS_NOT_FOUND));
        if (!bus.active()) throw new SchedulingException(BUS_INACTIVE);
        var times = ServiceTimes.minutes(toStopTimes(schedule));
        if (!ServiceTimes.unambiguous(date, times)) throw new SchedulingException(SERVICE_DATE_INVALID);
        var start = ServiceTimes.onDate(date, times.getFirst());
        var end = ServiceTimes.onDate(date, times.getLast());
        if (repository.scheduleDateTaken(schedule.id(), date, except)) throw new SchedulingException(SCHEDULE_DATE_CONFLICT);
        if (repository.busWindowTaken(busId, start, end, except)) throw new SchedulingException(BUS_ASSIGNMENT_CONFLICT);
        return new Window(start, end);
    }

    private static void validateDate(LocalDate date) {
        if (date.getYear() < 2000 || date.getYear() > 9999) throw new SchedulingException(SERVICE_DATE_INVALID);
    }

    private static List<Integer> validateTimes(List<StopTime> times, List<Long> routeStops) {
        if (!times.stream().map(StopTime::stopId).toList().equals(routeStops)) {
            throw new SchedulingException(SCHEDULE_STOPS_INVALID);
        }
        var minutes = ServiceTimes.minutes(times);
        if (!ServiceTimes.valid(minutes)) throw new SchedulingException(SCHEDULE_TIMES_INVALID);
        return minutes;
    }

    private static List<StopTime> toStopTimes(Schedule current) {
        return current.stopTimes().stream().map(stop -> new StopTime(stop.stopId(), stop.time(), stop.dayOffset())).toList();
    }

    private Schedule requireSchedule(long id, boolean lock) {
        return repository.schedule(id, lock).orElseThrow(() -> new SchedulingException(SCHEDULE_NOT_FOUND));
    }

    private static void checkVersion(long actual, long expected, SchedulingException.Reason reason) {
        if (actual != expected) throw new SchedulingException(reason);
    }

    private record Window(OffsetDateTime start, OffsetDateTime end) {}
}
