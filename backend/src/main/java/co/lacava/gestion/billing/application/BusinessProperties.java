package co.lacava.gestion.billing.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Datos del negocio que van en el encabezado de la factura (spec §7, D47), desde {@code app.business.*}.
 * Los valores por defecto son los de la demo.
 */
@ConfigurationProperties(prefix = "app.business")
public record BusinessProperties(
        @DefaultValue("LA CAVA") String name,
        @DefaultValue("Copas y Tablas") String tagline,
        @DefaultValue("900.000.000-0 (demo)") String nit,
        @DefaultValue("Dirección del local") String address,
        @DefaultValue("Teléfono del local") String phone) {
}
