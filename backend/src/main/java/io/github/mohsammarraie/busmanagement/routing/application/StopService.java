package io.github.mohsammarraie.busmanagement.routing.application;

import io.github.mohsammarraie.busmanagement.routing.api.RoutingPage;
import io.github.mohsammarraie.busmanagement.routing.api.StopResponse;
import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.routing.domain.Stop;
import io.github.mohsammarraie.busmanagement.routing.persistence.StopRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@PreAuthorize("hasRole('ADMIN')")
public class StopService {
    private final StopRepository stops;

    public StopService(StopRepository stops) { this.stops = stops; }

    public RoutingPage<StopResponse> list(int page, int size, String sort, String direction, String query, Boolean active) {
        Sort order = Sort.by(Sort.Direction.fromString(direction), sort.equals("name") ? "name.en" : sort);
        if (!sort.equals("id")) order = order.and(Sort.by("id"));
        Specification<Stop> filter = (root, criteria, cb) -> cb.conjunction();
        if (active != null) filter = filter.and((root, criteria, cb) -> cb.equal(root.get("active"), active));
        if (query != null && !query.isBlank()) {
            String pattern = RoutingSearch.pattern(query);
            filter = filter.and((root, criteria, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name").get("en")), pattern, '\\'),
                    cb.like(cb.lower(root.get("name").get("de")), pattern, '\\'),
                    cb.like(cb.lower(root.get("name").get("ar")), pattern, '\\')));
        }
        return RoutingPage.from(stops.findAll(filter, PageRequest.of(page, size, order)).map(StopResponse::from));
    }

    public StopResponse get(long id) {
        return StopResponse.from(stops.findById(id)
                .orElseThrow(() -> new RoutingException(RoutingException.Reason.STOP_NOT_FOUND)));
    }

    @Transactional
    public StopResponse create(LocalizedText name, boolean active) {
        return StopResponse.from(stops.saveAndFlush(new Stop(name, active)));
    }

    @Transactional
    public StopResponse update(long id, LocalizedText name, boolean active, long version) {
        Stop stop = forMutation(id, version);
        stop.changeDetails(name, active);
        stops.flush();
        return StopResponse.from(stop);
    }

    @Transactional
    public void delete(long id, long version) {
        stops.delete(forMutation(id, version));
        stops.flush();
    }

    private Stop forMutation(long id, long version) {
        Stop stop = stops.findForMutation(id)
                .orElseThrow(() -> new RoutingException(RoutingException.Reason.STOP_NOT_FOUND));
        if (stop.getVersion() != version) throw new RoutingException(RoutingException.Reason.STOP_VERSION_CONFLICT);
        return stop;
    }
}
