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
@Table(name = "rental_sessions")
public class RentalSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "card_uid", nullable = false, length = 32)
    private String cardUid;

    @Column(name = "vehicle_id", nullable = false, length = 20)
    private String vehicleId;

    @Column(name = "battery_serial", nullable = false, length = 20)
    private String batterySerial;

    @Column(name = "start_station_id", nullable = false)
    private Long startStationId;

    @Column(name = "end_station_id")
    private Long endStationId;

    @Column(name = "checkout_at", nullable = false)
    private Instant checkoutAt;

    @Column(name = "return_at")
    private Instant returnAt;

    @Column(name = "duration_sec")
    private Integer durationSec;

    @Column(name = "billed_minutes")
    private Integer billedMinutes;

    @Column(name = "tier_at_return")
    private Short tierAtReturn;

    @Column(name = "discount_percent")
    private Short discountPercent;

    @Column(name = "gross_fee")
    private Integer grossFee;

    @Column(name = "discount_amount")
    private Integer discountAmount;

    @Column(name = "final_fee")
    private Integer finalFee;

    @Column(name = "status", nullable = false, length = 20)
    private String status = "ACTIVE";

    @PrePersist
    protected void onCreate() {
        if (this.checkoutAt == null) {
            this.checkoutAt = Instant.now();
        }
        if (this.status == null) {
            this.status = "ACTIVE";
        }
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public String getCardUid() {
        return cardUid;
    }

    public void setCardUid(String cardUid) {
        this.cardUid = cardUid;
    }

    public String getVehicleId() {
        return vehicleId;
    }

    public void setVehicleId(String vehicleId) {
        this.vehicleId = vehicleId;
    }

    public String getBatterySerial() {
        return batterySerial;
    }

    public void setBatterySerial(String batterySerial) {
        this.batterySerial = batterySerial;
    }

    public Long getStartStationId() {
        return startStationId;
    }

    public void setStartStationId(Long startStationId) {
        this.startStationId = startStationId;
    }

    public Long getEndStationId() {
        return endStationId;
    }

    public void setEndStationId(Long endStationId) {
        this.endStationId = endStationId;
    }

    public Instant getCheckoutAt() {
        return checkoutAt;
    }

    public void setCheckoutAt(Instant checkoutAt) {
        this.checkoutAt = checkoutAt;
    }

    public Instant getReturnAt() {
        return returnAt;
    }

    public void setReturnAt(Instant returnAt) {
        this.returnAt = returnAt;
    }

    public Integer getDurationSec() {
        return durationSec;
    }

    public void setDurationSec(Integer durationSec) {
        this.durationSec = durationSec;
    }

    public Integer getBilledMinutes() {
        return billedMinutes;
    }

    public void setBilledMinutes(Integer billedMinutes) {
        this.billedMinutes = billedMinutes;
    }

    public Short getTierAtReturn() {
        return tierAtReturn;
    }

    public void setTierAtReturn(Short tierAtReturn) {
        this.tierAtReturn = tierAtReturn;
    }

    public Short getDiscountPercent() {
        return discountPercent;
    }

    public void setDiscountPercent(Short discountPercent) {
        this.discountPercent = discountPercent;
    }

    public Integer getGrossFee() {
        return grossFee;
    }

    public void setGrossFee(Integer grossFee) {
        this.grossFee = grossFee;
    }

    public Integer getDiscountAmount() {
        return discountAmount;
    }

    public void setDiscountAmount(Integer discountAmount) {
        this.discountAmount = discountAmount;
    }

    public Integer getFinalFee() {
        return finalFee;
    }

    public void setFinalFee(Integer finalFee) {
        this.finalFee = finalFee;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
