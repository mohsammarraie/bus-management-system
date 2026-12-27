package io.github.mohsammarraie.busmanagement.reporting.application;

import io.github.mohsammarraie.busmanagement.reporting.api.TripReport;
import io.github.mohsammarraie.busmanagement.reporting.api.TripReportFilters;
import io.github.mohsammarraie.busmanagement.reporting.persistence.TripReportRepository;
import io.github.mohsammarraie.busmanagement.scheduling.api.ScheduleModels.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TripReportService {
    private final TripReportRepository repository;

    public TripReportService(TripReportRepository repository) {
        this.repository = repository;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<TripReport> list(TripReportFilters filters, int page, int size) {
        return repository.list(filters, page, size);
    }
}
