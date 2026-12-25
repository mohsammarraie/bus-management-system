package io.github.mohsammarraie.busmanagement.routing.application;

import java.util.Locale;

final class RoutingSearch {
    private RoutingSearch() {
    }

    static String pattern(String query) {
        return "%" + query.strip().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
