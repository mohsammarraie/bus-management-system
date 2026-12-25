package io.github.mohsammarraie.busmanagement.routing.api;

import java.util.List;
import org.springframework.data.domain.Page;

public record RoutingPage<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
    public static <T> RoutingPage<T> from(Page<T> page) {
        return new RoutingPage<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
