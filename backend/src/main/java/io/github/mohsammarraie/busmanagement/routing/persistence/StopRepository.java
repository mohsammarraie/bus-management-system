package io.github.mohsammarraie.busmanagement.routing.persistence;

import io.github.mohsammarraie.busmanagement.routing.domain.Stop;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StopRepository extends JpaRepository<Stop, Long>, JpaSpecificationExecutor<Stop> {
    long countByIdIn(Collection<Long> ids);

    @Lock(LockModeType.OPTIMISTIC)
    @Query("select s from Stop s where s.id = :id")
    Optional<Stop> findForMutation(@Param("id") long id);
}
