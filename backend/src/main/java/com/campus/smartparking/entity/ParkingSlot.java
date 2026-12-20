package com.campus.smartparking.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "parking_slots")
public class ParkingSlot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "zone_id", nullable = false)
    private ParkingZone zone;

    /** Human-readable slot code, e.g. A-07. */
    @Column(nullable = false, unique = true, length = 20)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Enums.SlotStatus status = Enums.SlotStatus.AVAILABLE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Enums.SlotType type = Enums.SlotType.STANDARD;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Enums.VehicleCategory vehicleCategory = Enums.VehicleCategory.FOUR_WHEELER;

    public ParkingSlot() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public ParkingZone getZone() {
        return zone;
    }

    public void setZone(ParkingZone zone) {
        this.zone = zone;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public Enums.SlotStatus getStatus() {
        return status;
    }

    public void setStatus(Enums.SlotStatus status) {
        this.status = status;
    }

    public Enums.SlotType getType() {
        return type;
    }

    public void setType(Enums.SlotType type) {
        this.type = type;
    }

    public Enums.VehicleCategory getVehicleCategory() {
        return vehicleCategory;
    }

    public void setVehicleCategory(Enums.VehicleCategory vehicleCategory) {
        this.vehicleCategory = vehicleCategory;
    }
}
