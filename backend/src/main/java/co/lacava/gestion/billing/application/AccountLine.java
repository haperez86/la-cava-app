package co.lacava.gestion.billing.application;

import java.math.BigDecimal;

/** Línea consolidada de la cuenta de una mesa: producto y precio unitario iguales se suman (D46). */
public record AccountLine(Long productId, String productName, BigDecimal unitPrice, int quantity,
        BigDecimal subtotal) {
}
