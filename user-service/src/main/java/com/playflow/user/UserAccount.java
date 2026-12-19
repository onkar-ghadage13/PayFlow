package com.playflow.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "users")
public class UserAccount {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(nullable = false, length = 120)
    public String name;
    @Column(nullable = false, unique = true, length = 254)
    public String email;
    @Column(name = "phone_number", unique = true, length = 16)
    public String phoneNumber;
    @Column(name = "password_hash", nullable = false, length = 255)
    public String passwordHash;
    @Column(nullable = false, length = 32)
    public String role = "USER";
    @Column(name = "kyc_status", nullable = false, length = 32)
    public String kycStatus = "PENDING";
    @Column(name = "created_at", nullable = false)
    public Instant createdAt = Instant.now();

    protected UserAccount() {}

    public UserAccount(String name, String email, String phoneNumber, String passwordHash) {
        this.name = name;
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.passwordHash = passwordHash;
    }
}
