package co.lacava.gestion.menu.domain;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Regla única de "producto combo" por clasificación (sin columna): la categoría se llama «Combos» o «Combo»,
 * sin distinguir mayúsculas ni acentos.
 */
public final class ComboCategory {

    private ComboCategory() {
    }

    public static boolean matches(String categoryName) {
        if (categoryName == null) {
            return false;
        }
        String folded = Normalizer.normalize(categoryName.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
        return folded.equals("combos") || folded.equals("combo");
    }

    public static boolean isCombo(Product product) {
        return product != null && product.getCategory() != null && matches(product.getCategory().getName());
    }
}
