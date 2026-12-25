package io.github.mohsammarraie.busmanagement.routing.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.Objects;

@Entity
@Table(name = "stops", schema = "bus_management")
public class Stop {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "en", column = @Column(name = "name_en", nullable = false, length = 512)),
            @AttributeOverride(name = "de", column = @Column(name = "name_de", length = 512)),
            @AttributeOverride(name = "ar", column = @Column(name = "name_ar", length = 512))
    })
    private LocalizedText name;

    @Column(nullable = false)
    private boolean active;

    @Version
    @Column(nullable = false)
    private long version;

    protected Stop() {
    }

    public Stop(LocalizedText name, boolean active) {
        changeDetails(name, active);
    }

    public void changeDetails(LocalizedText name, boolean active) {
        Objects.requireNonNull(name, "Name is required").requireValid();
        this.name = name;
        this.active = active;
    }

    public Long getId() { return id; }
    public LocalizedText getName() { return name; }
    public boolean isActive() { return active; }
    public long getVersion() { return version; }
}
