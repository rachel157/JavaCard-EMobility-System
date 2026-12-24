package com.xanhsm.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "cards")
public class Card {

    @Id
    @Column(name = "card_uid", nullable = false, length = 32)
    private String cardUid;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(name = "tier", nullable = false)
    private short tier = 0;

    @Column(name = "puk_code", nullable = false, length = 255)
    private String pukCode;

    @Column(name = "public_key", columnDefinition = "TEXT")
    private String publicKey;

    @Column(name = "has_pin", nullable = false)
    private boolean hasPin = false;

    @Column(name = "pin_locked", nullable = false)
    private boolean pinLocked = false;

    @Column(name = "pin_tries", nullable = false)
    private short pinTries = 3;

    @Column(name = "has_avatar", nullable = false)
    private boolean hasAvatar = false;

    @Column(name = "wallet_balance", nullable = false)
    private long walletBalance = 0L;

    @Column(name = "tx_counter", nullable = false)
    private long txCounter = 0L;

    @Column(name = "eco_points", nullable = false)
    private long ecoPoints = 0L;

    @Column(name = "status", nullable = false, length = 20)
    private String status = "ACTIVE";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "station_id")
    private Station station;

    @Column(name = "issued_by")
    private Long issuedBy;

    @Column(name = "last_eco_reward_at")
    private Instant lastEcoRewardAt;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (this.issuedAt == null) {
            this.issuedAt = now;
        }
        if (this.updatedAt == null) {
            this.updatedAt = now;
        }
        if (this.status == null) {
            this.status = "ACTIVE";
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public String getCardUid() {
        return cardUid;
    }

    public void setCardUid(String cardUid) {
        this.cardUid = cardUid;
    }

    public Customer getCustomer() {
        return customer;
    }

    public void setCustomer(Customer customer) {
        this.customer = customer;
    }

    public short getTier() {
        return tier;
    }

    public void setTier(short tier) {
        this.tier = tier;
    }

    public String getPukCode() {
        return pukCode;
    }

    public void setPukCode(String pukCode) {
        this.pukCode = pukCode;
    }

    public String getPublicKey() {
        return publicKey;
    }

    public void setPublicKey(String publicKey) {
        this.publicKey = publicKey;
    }

    public boolean isHasPin() {
        return hasPin;
    }

    public void setHasPin(boolean hasPin) {
        this.hasPin = hasPin;
    }

    public boolean isPinLocked() {
        return pinLocked;
    }

    public void setPinLocked(boolean pinLocked) {
        this.pinLocked = pinLocked;
    }

    public short getPinTries() {
        return pinTries;
    }

    public void setPinTries(short pinTries) {
        this.pinTries = pinTries;
    }

    public boolean isHasAvatar() {
        return hasAvatar;
    }

    public void setHasAvatar(boolean hasAvatar) {
        this.hasAvatar = hasAvatar;
    }

    public long getWalletBalance() {
        return walletBalance;
    }

    public void setWalletBalance(long walletBalance) {
        this.walletBalance = walletBalance;
    }

    public long getTxCounter() {
        return txCounter;
    }

    public void setTxCounter(long txCounter) {
        this.txCounter = txCounter;
    }

    public long getEcoPoints() {
        return ecoPoints;
    }

    public void setEcoPoints(long ecoPoints) {
        this.ecoPoints = ecoPoints;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Station getStation() {
        return station;
    }

    public void setStation(Station station) {
        this.station = station;
    }

    public Long getIssuedBy() {
        return issuedBy;
    }

    public void setIssuedBy(Long issuedBy) {
        this.issuedBy = issuedBy;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public void setIssuedAt(Instant issuedAt) {
        this.issuedAt = issuedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Instant getLastEcoRewardAt() {
        return lastEcoRewardAt;
    }

    public void setLastEcoRewardAt(Instant lastEcoRewardAt) {
        this.lastEcoRewardAt = lastEcoRewardAt;
    }
}
