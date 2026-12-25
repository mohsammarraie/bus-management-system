package io.github.mohsammarraie.busmanagement.routing.persistence;

import io.github.mohsammarraie.busmanagement.routing.domain.Route;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RouteRepository extends JpaRepository<Route, Long>, JpaSpecificationExecutor<Route> {
    @Lock(LockModeType.OPTIMISTIC)
    @Query("select r from Route r where r.id = :id")
    Optional<Route> findForMutation(@Param("id") long id);
}
