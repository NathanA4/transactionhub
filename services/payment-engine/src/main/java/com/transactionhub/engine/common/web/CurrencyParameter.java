package com.transactionhub.engine.common.web;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.money.CurrencyCode;

/** Reads a currency sent by a client, naming the parameter in the error when it is not supported. */
public final class CurrencyParameter {

    private CurrencyParameter() {}

    public static CurrencyCode parse(String code, String param) {
        try {
            return CurrencyCode.parse(code);
        } catch (IllegalArgumentException ex) {
            throw ApiException.invalid("currency_unsupported", ex.getMessage(), param);
        }
    }
}
