package com.xanhsm.repository;

import com.xanhsm.entity.StaffAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface StaffAccountRepository extends JpaRepository<StaffAccount, Long> {

    Optional<StaffAccount> findByUsername(String username);

    List<StaffAccount> findAllByOrderByIdAsc();

    boolean existsByIdAndActiveTrue(Long id);

    @Query("SELECT s FROM StaffAccount s LEFT JOIN FETCH s.station WHERE s.id = :id")
    Optional<StaffAccount> findWithStationById(@Param("id") Long id);
}
