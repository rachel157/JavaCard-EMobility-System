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
@Table(name = "vehicles")
public class Vehicle {

    @Id
    @Column(name = "vehicle_id", nullable = false, length = 20)
    private String vehicleId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "station_id", nullable = false)
    private Station station;

    @Column(name = "model", nullable = false, length = 100)
    private String model;

    @Column(name = "battery_serial", nullable = false, unique = true, length = 20)
    private String batterySerial;

    @Column(name = "battery_soc", nullable = false)
    private short batterySoc = 100;

    @Column(name = "status", nullable = false, length = 20)
    private String status = "AVAILABLE";

    @Column(name = "current_card_uid", length = 32)
    private String currentCardUid;

    @Column(name = "rented_at")
    private Instant rentedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        if (this.updatedAt == null) {
            this.updatedAt = Instant.now();
        }
        if (this.status == null) {
            this.status = "AVAILABLE";
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public String getVehicleId() {
        return vehicleId;
    }

    public void setVehicleId(String vehicleId) {
        this.vehicleId = vehicleId;
    }

    public Station getStation() {
        return station;
    }

    public void setStation(Station station) {
        this.station = station;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getBatterySerial() {
        return batterySerial;
    }

    public void setBatterySerial(String batterySerial) {
        this.batterySerial = batterySerial;
    }

    public short getBatterySoc() {
        return batterySoc;
    }

    public void setBatterySoc(short batterySoc) {
        this.batterySoc = batterySoc;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getCurrentCardUid() {
        return currentCardUid;
    }

    public void setCurrentCardUid(String currentCardUid) {
        this.currentCardUid = currentCardUid;
    }

    public Instant getRentedAt() {
        return rentedAt;
    }

    public void setRentedAt(Instant rentedAt) {
        this.rentedAt = rentedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
