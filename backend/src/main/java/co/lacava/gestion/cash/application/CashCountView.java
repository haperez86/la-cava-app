package co.lacava.gestion.cash.application;

import java.math.BigDecimal;

import co.lacava.gestion.cash.domain.CashCount;

/** Línea del arqueo: denominación, cantidad contada y subtotal en pesos enteros. */
public record CashCountView(int denomination, int quantity, BigDecimal subtotal) {

    public static CashCountView from(CashCount count) {
        BigDecimal subtotal = BigDecimal.valueOf(count.getDenomination())
                .multiply(BigDecimal.valueOf(count.getQuantity()));
        return new CashCountView(count.getDenomination(), count.getQuantity(), subtotal);
    }
}
