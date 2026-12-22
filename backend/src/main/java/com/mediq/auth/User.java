package com.mediq.auth;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "users")
public class User {
    public enum Status { ACTIVE, DISABLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "disabled_at")
    private Instant disabledAt;

    /** Set by the retention job once the personal data of a disabled patient is gone. */
    @Column(name = "erased_at")
    private Instant erasedAt;

    protected User() {}

    public User(String email, String passwordHash, String fullName, Role role) {
        this.email = email.trim().toLowerCase();
        this.passwordHash = passwordHash;
        this.fullName = fullName.trim();
        this.role = role;
    }

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName.trim(); }
    public Role getRole() { return role; }
    public Status getStatus() { return status; }
    public boolean isActive() { return status == Status.ACTIVE; }
    public void disable(Instant now) { this.status = Status.DISABLED; this.disabledAt = now; }
    public void enable() { this.status = Status.ACTIVE; this.disabledAt = null; }
    public Instant getDisabledAt() { return disabledAt; }
    public Instant getErasedAt() { return erasedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
