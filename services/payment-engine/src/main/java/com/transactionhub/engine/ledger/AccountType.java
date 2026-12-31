package com.transactionhub.engine.ledger;

public enum AccountType {
    // money we owe the merchant but haven't released yet
    MERCHANT_PENDING(Category.LIABILITY, true),
    MERCHANT_AVAILABLE(Category.LIABILITY, true),
    // money the gateway owes us for captured payments
    GATEWAY_CLEARING(Category.ASSET, false),
    PLATFORM_FEES(Category.REVENUE, false);

    public enum Category {
        ASSET, LIABILITY, REVENUE
    }

    public enum Side {
        DEBIT, CREDIT
    }

    private final Category category;
    private final boolean merchantScoped;

    AccountType(Category category, boolean merchantScoped) {
        this.category = category;
        this.merchantScoped = merchantScoped;
    }

    public Category category() {
        return category;
    }

    public boolean merchantScoped() {
        return merchantScoped;
    }

    public Side normalBalance() {
        return category == Category.ASSET ? Side.DEBIT : Side.CREDIT;
    }
}
