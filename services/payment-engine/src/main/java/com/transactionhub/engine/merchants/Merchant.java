package com.transactionhub.engine.merchants;

import com.transactionhub.engine.common.money.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/** A business that accepts payments. The merchant is the tenant boundary for all other data. */
@Entity
@Table(name = "merchants")
public class Merchant {

    // Version 7 UUIDs are time-ordered, which keeps primary key index inserts local.
    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "default_currency", nullable = false, length = 3)
    private CurrencyCode defaultCurrency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MerchantStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected Merchant() {}

    public Merchant(String name, CurrencyCode defaultCurrency) {
        this.name = name.strip();
        this.defaultCurrency = defaultCurrency;
        this.status = MerchantStatus.ACTIVE;
        this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public void rename(String newName) {
        name = newName.strip();
    }

    public void changeDefaultCurrency(CurrencyCode currency) {
        defaultCurrency = currency;
    }

    public void suspend() {
        status = MerchantStatus.SUSPENDED;
    }

    public void reactivate() {
        status = MerchantStatus.ACTIVE;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public CurrencyCode getDefaultCurrency() {
        return defaultCurrency;
    }

    public MerchantStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
