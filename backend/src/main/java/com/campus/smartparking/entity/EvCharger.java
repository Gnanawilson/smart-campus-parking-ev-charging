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
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "ev_chargers")
@Getter
@Setter
@NoArgsConstructor
public class EvCharger {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "zone_id", nullable = false)
    private ParkingZone zone;

    /** Human-readable charger code, e.g. EV-A1. */
    @Column(nullable = false, unique = true, length = 20)
    private String code;

    @Column(nullable = false, length = 30)
    private String connector;

    @Column(nullable = false)
    private int powerKw;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Enums.ChargerStatus status = Enums.ChargerStatus.AVAILABLE;

    @Column(nullable = false, precision = 8, scale = 2)
    private BigDecimal pricePerKwh;
}
