package io.github.mohsammarraie.busmanagement.routing.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.hibernate.annotations.BatchSize;

@Entity
@Table(name = "routes", schema = "bus_management")
public class Route {
    public static final String CODE_PATTERN = "[A-Z0-9][A-Z0-9-]{0,31}";
    public static final int MAX_STOPS = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32)
    private String code;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "en", column = @Column(name = "source_en", nullable = false, length = 512)),
            @AttributeOverride(name = "de", column = @Column(name = "source_de", length = 512)),
            @AttributeOverride(name = "ar", column = @Column(name = "source_ar", length = 512))
    })
    private LocalizedText source;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "en", column = @Column(name = "destination_en", nullable = false, length = 512)),
            @AttributeOverride(name = "de", column = @Column(name = "destination_de", length = 512)),
            @AttributeOverride(name = "ar", column = @Column(name = "destination_ar", length = 512))
    })
    private LocalizedText destination;

    @Column(nullable = false)
    private boolean active;

    @Version
    @Column(nullable = false)
    private long version;

    // The route owns its ordering; the referenced reusable stops have their own lifecycle/version.
    @ElementCollection
    @CollectionTable(name = "route_stops", schema = "bus_management", joinColumns = @JoinColumn(name = "route_id"))
    @Column(name = "stop_id", nullable = false)
    @OrderColumn(name = "position")
    @BatchSize(size = 100)
    private List<Long> stopIds = new ArrayList<>();

    protected Route() {
    }

    public Route(String code, LocalizedText source, LocalizedText destination, boolean active, List<Long> stopIds) {
        changeDetails(code, source, destination, active, stopIds);
    }

    public void changeDetails(String code, LocalizedText source, LocalizedText destination,
                              boolean active, List<Long> stopIds) {
        if (code == null || !code.matches(CODE_PATTERN)) throw new IllegalArgumentException("Invalid route code");
        Objects.requireNonNull(source, "Source is required").requireValid();
        Objects.requireNonNull(destination, "Destination is required").requireValid();
        if (!validStopOrder(stopIds)) throw new IllegalArgumentException("Invalid stop ordering");
        this.code = code;
        this.source = source;
        this.destination = destination;
        this.active = active;
        if (!this.stopIds.equals(stopIds)) {
            this.stopIds.clear();
            this.stopIds.addAll(stopIds);
        }
    }

    public static boolean validStopOrder(List<Long> ids) {
        return ids != null && ids.size() <= MAX_STOPS
                && ids.stream().allMatch(id -> id != null && id > 0) && new HashSet<>(ids).size() == ids.size();
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public LocalizedText getSource() { return source; }
    public LocalizedText getDestination() { return destination; }
    public boolean isActive() { return active; }
    public long getVersion() { return version; }
    public List<Long> getStopIds() { return List.copyOf(stopIds); }
}
