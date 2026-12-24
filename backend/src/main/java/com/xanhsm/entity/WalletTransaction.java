package com.xanhsm.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "wallet_transactions")
public class WalletTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "card_uid", nullable = false, length = 32)
    private String cardUid;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "station_id")
    private Long stationId;

    @Column(name = "actor_staff_id")
    private Long actorStaffId;

    @Column(name = "rental_session_id")
    private Long rentalSessionId;

    @Column(name = "tx_type", nullable = false, length = 20)
    private String txType;

    @Column(name = "tx_counter", nullable = false)
    private long txCounter;

    @Column(name = "amount", nullable = false)
    private int amount;

    @Column(name = "balance_before", nullable = false)
    private long balanceBefore;

    @Column(name = "balance_after", nullable = false)
    private long balanceAfter;

    @Column(name = "tx_timestamp", nullable = false)
    private Instant txTimestamp;

    @Column(name = "server_nonce_hex", nullable = false, length = 32)
    private String serverNonceHex;

    @Column(name = "rsa_signature_base64", nullable = false, columnDefinition = "TEXT")
    private String rsaSignatureBase64;

    @Column(name = "signature_verified", nullable = false)
    private boolean signatureVerified;

    @Column(name = "status", nullable = false, length = 30)
    private String status = "COMPLETED";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public Long getId() { return id; }
    public String getCardUid() { return cardUid; }
    public void setCardUid(String cardUid) { this.cardUid = cardUid; }
    public Long getCustomerId() { return customerId; }
    public void setCustomerId(Long customerId) { this.customerId = customerId; }
    public Long getStationId() { return stationId; }
    public void setStationId(Long stationId) { this.stationId = stationId; }
    public Long getActorStaffId() { return actorStaffId; }
    public void setActorStaffId(Long actorStaffId) { this.actorStaffId = actorStaffId; }
    public Long getRentalSessionId() { return rentalSessionId; }
    public void setRentalSessionId(Long rentalSessionId) { this.rentalSessionId = rentalSessionId; }
    public String getTxType() { return txType; }
    public void setTxType(String txType) { this.txType = txType; }
    public long getTxCounter() { return txCounter; }
    public void setTxCounter(long txCounter) { this.txCounter = txCounter; }
    public int getAmount() { return amount; }
    public void setAmount(int amount) { this.amount = amount; }
    public long getBalanceBefore() { return balanceBefore; }
    public void setBalanceBefore(long balanceBefore) { this.balanceBefore = balanceBefore; }
    public long getBalanceAfter() { return balanceAfter; }
    public void setBalanceAfter(long balanceAfter) { this.balanceAfter = balanceAfter; }
    public Instant getTxTimestamp() { return txTimestamp; }
    public void setTxTimestamp(Instant txTimestamp) { this.txTimestamp = txTimestamp; }
    public String getServerNonceHex() { return serverNonceHex; }
    public void setServerNonceHex(String serverNonceHex) { this.serverNonceHex = serverNonceHex; }
    public String getRsaSignatureBase64() { return rsaSignatureBase64; }
    public void setRsaSignatureBase64(String rsaSignatureBase64) { this.rsaSignatureBase64 = rsaSignatureBase64; }
    public boolean isSignatureVerified() { return signatureVerified; }
    public void setSignatureVerified(boolean signatureVerified) { this.signatureVerified = signatureVerified; }
    public Instant getCreatedAt() { return createdAt; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
