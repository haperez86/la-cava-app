package co.lacava.gestion.shared.config;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import co.lacava.gestion.billing.application.BusinessProperties;

/**
 * Con el perfil prod los datos del negocio de la tirilla son obligatorios y no pueden estar vacíos (HU-44, D69):
 * si una variable BUSINESS_* está vacía la aplicación no arranca. En local siguen los valores de la demo.
 */
@Component
@Profile("prod")
public class BusinessDataValidator {

    public BusinessDataValidator(BusinessProperties business) {
        validate(business);
    }

    static void validate(BusinessProperties business) {
        Map<String, String> required = new LinkedHashMap<>();
        required.put("BUSINESS_NAME", business.name());
        required.put("BUSINESS_TAGLINE", business.tagline());
        required.put("BUSINESS_NIT", business.nit());
        required.put("BUSINESS_ADDRESS", business.address());
        required.put("BUSINESS_PHONE", business.phone());
        String empty = required.entrySet().stream()
                .filter(e -> e.getValue() == null || e.getValue().isBlank())
                .map(Map.Entry::getKey)
                .reduce((a, b) -> a + ", " + b)
                .orElse(null);
        if (empty != null) {
            throw new IllegalStateException("Faltan datos del negocio para la tirilla: " + empty
                    + " no pueden estar vacíos en producción.");
        }
    }
}
