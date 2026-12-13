package com.xanhsm.repository;

import com.xanhsm.entity.Card;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CardRepository extends JpaRepository<Card, String> {

    Optional<Card> findByCardUid(String cardUid);

    List<Card> findAllByOrderByIssuedAtDesc();

    List<Card> findByCustomerIdOrderByIssuedAtDesc(Long customerId);

    long countByStatus(String status);
}
