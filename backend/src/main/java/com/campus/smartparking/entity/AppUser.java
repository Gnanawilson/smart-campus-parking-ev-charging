package com.campus.smartparking.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Specific campus ID, e.g. STU-2026-001, STF-2026-001, ADM-001. */
    @Column(nullable = false, unique = true, length = 30)
    private String campusId;

    @Column(nullable = false, length = 100)
    private String fullName;

    @Column(length = 120)
    private String email;

    @Column(nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Enums.Role role;

    @Column(length = 100)
    private String department;

    @Column(length = 20)
    private String phone;

    private int greenPoints;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
