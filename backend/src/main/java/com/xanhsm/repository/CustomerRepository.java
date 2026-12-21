package com.xanhsm.repository;

import com.xanhsm.entity.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    Optional<Customer> findByCustomerCode(String customerCode);

    Optional<Customer> findByIdNumber(String idNumber);

    Optional<Customer> findByPhone(String phone);

    Optional<Customer> findByEmailIgnoreCase(String email);

    @Query("SELECT MAX(c.customerCode) FROM Customer c WHERE c.customerCode LIKE CONCAT(:prefix, '%')")
    Optional<String> findMaxCustomerCodeByPrefix(@Param("prefix") String prefix);

    @Query("SELECT c.id, c.customerCode, c.fullName FROM Customer c WHERE c.id IN :ids")
    List<Object[]> findSummariesByIds(@Param("ids") Collection<Long> ids);

    @Query("SELECT c.id FROM Customer c WHERE LOWER(c.fullName) LIKE :pattern OR LOWER(c.customerCode) LIKE :pattern")
    List<Long> findIdsMatchingQuery(@Param("pattern") String pattern);
}
