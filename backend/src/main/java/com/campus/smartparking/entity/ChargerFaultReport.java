package com.campus.smartparking.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** A user-reported EV charger fault; admin resolves it after maintenance. */
@Entity
@Table(name = "charger_fault_reports")
public class ChargerFaultReport {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "charger_id", nullable = false)
    private EvCharger charger;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reported_by_id", nullable = false)
    private AppUser reportedBy;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30)
    private Enums.FaultType faultType;
    @Column(nullable = false, length = 500)
    private String description;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    private Enums.FaultStatus status = Enums.FaultStatus.OPEN;
    @Column(nullable = false) private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime resolvedAt;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "resolved_by_id")
    private AppUser resolvedBy;
    @Column(length = 500) private String resolutionNote;

    public ChargerFaultReport() {}
    public Long getId(){return id;} public void setId(Long v){id=v;}
    public EvCharger getCharger(){return charger;} public void setCharger(EvCharger v){charger=v;}
    public AppUser getReportedBy(){return reportedBy;} public void setReportedBy(AppUser v){reportedBy=v;}
    public Enums.FaultType getFaultType(){return faultType;} public void setFaultType(Enums.FaultType v){faultType=v;}
    public String getDescription(){return description;} public void setDescription(String v){description=v;}
    public Enums.FaultStatus getStatus(){return status;} public void setStatus(Enums.FaultStatus v){status=v;}
    public LocalDateTime getCreatedAt(){return createdAt;} public void setCreatedAt(LocalDateTime v){createdAt=v;}
    public LocalDateTime getResolvedAt(){return resolvedAt;} public void setResolvedAt(LocalDateTime v){resolvedAt=v;}
    public AppUser getResolvedBy(){return resolvedBy;} public void setResolvedBy(AppUser v){resolvedBy=v;}
    public String getResolutionNote(){return resolutionNote;} public void setResolutionNote(String v){resolutionNote=v;}
}
