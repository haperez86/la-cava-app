package co.lacava.gestion.shared.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import co.lacava.gestion.billing.application.BusinessProperties;

/** LCV-HU-44 CA6 (D69): en prod un dato del negocio vacío impide el arranque. */
class BusinessDataValidatorTest {

    @Test
    @DisplayName("CA6 un valor vacío de BUSINESS_* falla la validación y nombra la variable")
    void emptyValueFails() {
        BusinessProperties business = new BusinessProperties("LA CAVA", "Copas", "", "Calle 1", "  ");
        assertThatThrownBy(() -> BusinessDataValidator.validate(business))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BUSINESS_NIT")
                .hasMessageContaining("BUSINESS_PHONE");
    }

    @Test
    @DisplayName("CA6 con los cinco datos completos la validación pasa")
    void completeValuesPass() {
        assertThatCode(() -> BusinessDataValidator.validate(
                new BusinessProperties("LA CAVA", "Copas", "901.234.567-8", "Calle 1", "300 000 0000")))
                .doesNotThrowAnyException();
    }
}
