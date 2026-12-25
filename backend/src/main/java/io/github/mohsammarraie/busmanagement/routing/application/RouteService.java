package io.github.mohsammarraie.busmanagement.routing.application;

import io.github.mohsammarraie.busmanagement.routing.api.RouteResponse;
import io.github.mohsammarraie.busmanagement.routing.api.RoutingPage;
import io.github.mohsammarraie.busmanagement.routing.domain.LocalizedText;
import io.github.mohsammarraie.busmanagement.routing.domain.Route;
import io.github.mohsammarraie.busmanagement.routing.persistence.RouteRepository;
import io.github.mohsammarraie.busmanagement.routing.persistence.StopRepository;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
@PreAuthorize("hasRole('ADMIN')")
public class RouteService {
    private final RouteRepository routes;
    private final StopRepository stops;

    public RouteService(RouteRepository routes, StopRepository stops) {
        this.routes = routes;
        this.stops = stops;
    }

    public RoutingPage<RouteResponse> list(int page, int size, String sort, String direction, String query, Boolean active) {
        Sort order = Sort.by(Sort.Direction.fromString(direction), sort);
        if (!sort.equals("id")) order = order.and(Sort.by("id"));
        Specification<Route> filter = (root, criteria, cb) -> cb.conjunction();
        if (active != null) filter = filter.and((root, criteria, cb) -> cb.equal(root.get("active"), active));
        if (query != null && !query.isBlank()) {
            String pattern = RoutingSearch.pattern(query);
            filter = filter.and((root, criteria, cb) -> cb.or(
                    cb.like(cb.lower(root.get("code")), pattern, '\\'),
                    cb.like(cb.lower(root.get("source").get("en")), pattern, '\\'),
                    cb.like(cb.lower(root.get("source").get("de")), pattern, '\\'),
                    cb.like(cb.lower(root.get("source").get("ar")), pattern, '\\'),
                    cb.like(cb.lower(root.get("destination").get("en")), pattern, '\\'),
                    cb.like(cb.lower(root.get("destination").get("de")), pattern, '\\'),
                    cb.like(cb.lower(root.get("destination").get("ar")), pattern, '\\')));
        }
        return RoutingPage.from(routes.findAll(filter, PageRequest.of(page, size, order)).map(RouteResponse::from));
    }

    public RouteResponse get(long id) {
        return RouteResponse.from(routes.findById(id)
                .orElseThrow(() -> new RoutingException(RoutingException.Reason.ROUTE_NOT_FOUND)));
    }

    @Transactional
    public RouteResponse create(String code, LocalizedText source, LocalizedText destination,
                                boolean active, List<Long> stopIds) {
        validateStops(stopIds);
        return RouteResponse.from(routes.saveAndFlush(new Route(code, source, destination, active, stopIds)));
    }

    @Transactional
    public RouteResponse update(long id, String code, LocalizedText source, LocalizedText destination,
                                boolean active, List<Long> stopIds, long version) {
        Route route = forMutation(id, version);
        validateStops(stopIds);
        route.changeDetails(code, source, destination, active, stopIds);
        routes.flush();
        return RouteResponse.from(route);
    }

    @Transactional
    public void delete(long id, long version) {
        routes.delete(forMutation(id, version));
        routes.flush();
    }

    private Route forMutation(long id, long version) {
        Route route = routes.findForMutation(id)
                .orElseThrow(() -> new RoutingException(RoutingException.Reason.ROUTE_NOT_FOUND));
        if (route.getVersion() != version) throw new RoutingException(RoutingException.Reason.ROUTE_VERSION_CONFLICT);
        return route;
    }

    private void validateStops(List<Long> ids) {
        if (!Route.validStopOrder(ids) || (!ids.isEmpty() && stops.countByIdIn(ids) != ids.size())) {
            throw new RoutingException(RoutingException.Reason.ROUTE_STOPS_INVALID);
        }
    }
}
