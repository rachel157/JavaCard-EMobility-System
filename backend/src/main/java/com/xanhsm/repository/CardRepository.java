package com.xanhsm.repository;

import com.xanhsm.entity.Card;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CardRepository extends JpaRepository<Card, String> {

    Optional<Card> findByCardUid(String cardUid);

    @Query("SELECT c FROM Card c JOIN FETCH c.customer WHERE c.cardUid IN :cardUids")
    List<Card> findByCardUidInWithCustomer(@Param("cardUids") Collection<String> cardUids);

    @Query("SELECT MAX(c.cardUid) FROM Card c WHERE c.cardUid LIKE CONCAT(:prefix, '%')")
    Optional<String> findMaxCardUidByPrefix(@Param("prefix") String prefix);

    List<Card> findAllByOrderByIssuedAtDesc();

    List<Card> findByStatusNotOrderByIssuedAtDesc(String status);

    List<Card> findByStationIdAndStatusNotOrderByIssuedAtDesc(Long stationId, String status);

    List<Card> findByCustomerIdOrderByIssuedAtDesc(Long customerId);

    List<Card> findByCustomerIdAndStatusNotOrderByIssuedAtDesc(Long customerId, String status);

    boolean existsByCustomerIdAndStatus(Long customerId, String status);

    boolean existsByCustomerIdAndStatusAndCardUidNot(Long customerId, String status, String cardUid);

    long countByStatus(String status);
}
