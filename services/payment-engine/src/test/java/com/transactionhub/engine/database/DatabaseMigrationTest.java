package com.transactionhub.engine.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.transactionhub.engine.support.IntegrationTest;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@IntegrationTest
class DatabaseMigrationTest {

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void allMigrationsAreAppliedAndValid() {
        assertThat(flyway.info().applied()).isNotEmpty();
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
    }

    @Test
    void seedsCurrenciesWithTheirMinorUnits() {
        assertThat(minorUnitDigits("USD")).isEqualTo(2);
        assertThat(minorUnitDigits("JPY")).isZero();
    }

    @Test
    void rejectsMalformedCurrencyCode() {
        assertThatThrownBy(() -> insertCurrency("usd", 2))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("currencies_code_format");
    }

    @Test
    void rejectsMinorUnitsOutOfRange() {
        assertThatThrownBy(() -> insertCurrency("XTS", 9))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("currencies_minor_unit_digits_range");
    }

    private Integer minorUnitDigits(String code) {
        return jdbc.queryForObject("SELECT minor_unit_digits FROM currencies WHERE code = ?", Integer.class, code);
    }

    private void insertCurrency(String code, int digits) {
        jdbc.update("INSERT INTO currencies (code, name, minor_unit_digits) VALUES (?, 'Test', ?)", code, digits);
    }
}
