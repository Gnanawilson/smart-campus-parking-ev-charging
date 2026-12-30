package com.campus.smartparking.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * One user waiting for one parking slot. When the slot is freed (cancel,
 * check-out or no-show auto-release) the first WAITING entry becomes
 * OFFERED and that user is notified first, before anyone else.
 */
@Entity
@Table(name = "waitlist_entries")
public class WaitlistEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private AppUser user;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "slot_id", nullable = false)
    private ParkingSlot slot;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private Enums.WaitlistStatus status = Enums.WaitlistStatus.WAITING;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime offeredAt;

    public WaitlistEntry() {}
    public Long getId(){return id;} public void setId(Long v){id=v;}
    public AppUser getUser(){return user;} public void setUser(AppUser v){user=v;}
    public ParkingSlot getSlot(){return slot;} public void setSlot(ParkingSlot v){slot=v;}
    public Enums.WaitlistStatus getStatus(){return status;} public void setStatus(Enums.WaitlistStatus v){status=v;}
    public LocalDateTime getCreatedAt(){return createdAt;} public void setCreatedAt(LocalDateTime v){createdAt=v;}
    public LocalDateTime getOfferedAt(){return offeredAt;} public void setOfferedAt(LocalDateTime v){offeredAt=v;}
}
