package co.lacava.gestion.shared.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.List;

import org.springframework.core.io.ClassPathResource;

import tools.jackson.databind.json.JsonMapper;

/** Carta real (D66) leída de {@code seed/carta.json}; pensada para reutilizarla al cargar producción. */
record MenuSeedData(String category, List<Item> products) {

    static final String RESOURCE = "seed/carta.json";

    record Item(String name, String description, BigDecimal price, String icon, int minStock, int initialStock) {
    }

    static MenuSeedData load() {
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
            return JsonMapper.builder().build().readValue(in, MenuSeedData.class);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer " + RESOURCE, e);
        }
    }
}
