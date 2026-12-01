package co.lacava.gestion.cash.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** S16: el texto de cuentas abiertas usa un formato fijo (punto de miles), sin depender del locale ni del JDK. */
class OpenAccountsMessageTest {

    @Test
    @DisplayName("S16 formatPesos separa miles con punto y no usa decimales")
    void formatsPesosWithDotThousands() {
        assertThat(CashService.formatPesos(new BigDecimal("54000.00"))).isEqualTo("54.000");
        assertThat(CashService.formatPesos(new BigDecimal("1234567.00"))).isEqualTo("1.234.567");
        assertThat(CashService.formatPesos(BigDecimal.ZERO)).isEqualTo("0");
    }

    @Test
    @DisplayName("S16 el mensaje exacto en singular y plural")
    void exactMessage() {
        assertThat(CashService.openAccountsMessage(new OpenAccountsSummary(2, new BigDecimal("54000.00"))))
                .isEqualTo("Hay 2 cuentas abiertas sin cobrar por $ 54.000. Confirma el cierre para dejarlas abiertas.");
        assertThat(CashService.openAccountsMessage(new OpenAccountsSummary(1, new BigDecimal("18000.00"))))
                .isEqualTo("Hay 1 cuenta abierta sin cobrar por $ 18.000. Confirma el cierre para dejarla abierta.");
    }
}
