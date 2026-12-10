package co.lacava.gestion.menu.api;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import co.lacava.gestion.menu.application.InitialLot;
import co.lacava.gestion.menu.application.ProductData;

/** Cuerpos de petición del menú. Las reglas entre campos (CA2, CA4) las valida {@code ProductService}. */
final class ProductRequests {

    static final String NAME_REQUIRED = "El nombre es obligatorio.";
    static final String NAME_SIZE = "El nombre admite máximo 60 caracteres.";
    static final String CATEGORY_REQUIRED = "La categoría es obligatoria.";
    static final String PRICE_REQUIRED = "El precio es obligatorio.";
    static final String PRICE_POSITIVE = "El precio debe ser mayor que 0.";
    static final String PRICE_DIGITS = "El precio admite hasta 12 enteros y 2 decimales.";
    static final String DESCRIPTION_SIZE = "La descripción admite máximo 120 caracteres.";
    static final String ICON_SIZE = "El ícono admite máximo 16 caracteres.";
    static final String MIN_STOCK = "El stock mínimo no puede ser negativo.";
    static final String CONTROL_UNIT_SIZE = "La unidad de control admite máximo 30 caracteres.";
    static final String PURCHASE_PRESENTATION_SIZE = "La presentación de compra admite máximo 80 caracteres.";
    static final String PURCHASE_COST_POSITIVE = "El costo de compra debe ser mayor que 0.";
    static final String PURCHASE_COST_DIGITS = "El costo de compra admite hasta 12 enteros y 2 decimales.";
    static final String SUPPLIER_SIZE = "El proveedor admite máximo 80 caracteres.";
    static final String SEASON_SIZE = "El nombre de la temporada admite máximo 40 caracteres.";
    static final String QUANTITY_POSITIVE = "La cantidad debe ser mayor que 0.";
    static final String PORTION_KIND_SIZE = "El tipo de porción admite máximo 10 caracteres.";
    static final String PORTIONS_POSITIVE = "Las porciones por presentación deben ser mayores que 0.";

    private ProductRequests() {
    }

    /** Alta: datos del producto y lote inicial opcional. */
    record CreateProductRequest(
            @NotBlank(message = NAME_REQUIRED) @Size(max = 60, message = NAME_SIZE) String name,
            @NotNull(message = CATEGORY_REQUIRED) Long categoryId,
            @NotNull(message = PRICE_REQUIRED) @Positive(message = PRICE_POSITIVE)
            @Digits(integer = 12, fraction = 2, message = PRICE_DIGITS) BigDecimal price,
            @Size(max = 120, message = DESCRIPTION_SIZE) String description,
            @Size(max = 16, message = ICON_SIZE) String icon,
            @PositiveOrZero(message = MIN_STOCK) Integer minStock,
            @Size(max = 30, message = CONTROL_UNIT_SIZE) String controlUnit,
            @Size(max = 80, message = PURCHASE_PRESENTATION_SIZE) String purchasePresentation,
            @jakarta.validation.constraints.Positive(message = PURCHASE_COST_POSITIVE)
            @Digits(integer = 12, fraction = 2, message = PURCHASE_COST_DIGITS) BigDecimal purchaseCost,
            @Size(max = 80, message = SUPPLIER_SIZE) String supplier,
            @Size(max = 40, message = SEASON_SIZE) String seasonName,
            LocalDate seasonUntil,
            Boolean sellable,
            Boolean tracksStock,
            @Size(max = 10, message = PORTION_KIND_SIZE) String portionKind,
            @Positive(message = PORTIONS_POSITIVE) Integer portionsPerPresentation,
            @Valid InitialLotRequest initialLot,
            Boolean requiresRecipe) {

        ProductData data() {
            return new ProductData(name, categoryId, price, description, icon, minStock, controlUnit,
                    purchasePresentation, purchaseCost, supplier, seasonName, seasonUntil, sellable, tracksStock,
                    portionKind, portionsPerPresentation, requiresRecipe);
        }

        InitialLot lot() {
            return initialLot == null ? null : new InitialLot(initialLot.quantity(), initialLot.expiresOn());
        }
    }

    /** Edición: los mismos datos, sin lote inicial. */
    record UpdateProductRequest(
            @NotBlank(message = NAME_REQUIRED) @Size(max = 60, message = NAME_SIZE) String name,
            @NotNull(message = CATEGORY_REQUIRED) Long categoryId,
            @NotNull(message = PRICE_REQUIRED) @Positive(message = PRICE_POSITIVE)
            @Digits(integer = 12, fraction = 2, message = PRICE_DIGITS) BigDecimal price,
            @Size(max = 120, message = DESCRIPTION_SIZE) String description,
            @Size(max = 16, message = ICON_SIZE) String icon,
            @PositiveOrZero(message = MIN_STOCK) Integer minStock,
            @Size(max = 30, message = CONTROL_UNIT_SIZE) String controlUnit,
            @Size(max = 80, message = PURCHASE_PRESENTATION_SIZE) String purchasePresentation,
            @jakarta.validation.constraints.Positive(message = PURCHASE_COST_POSITIVE)
            @Digits(integer = 12, fraction = 2, message = PURCHASE_COST_DIGITS) BigDecimal purchaseCost,
            @Size(max = 80, message = SUPPLIER_SIZE) String supplier,
            @Size(max = 40, message = SEASON_SIZE) String seasonName,
            LocalDate seasonUntil,
            Boolean sellable,
            Boolean tracksStock,
            @Size(max = 10, message = PORTION_KIND_SIZE) String portionKind,
            @Positive(message = PORTIONS_POSITIVE) Integer portionsPerPresentation,
            Boolean requiresRecipe) {

        ProductData data() {
            return new ProductData(name, categoryId, price, description, icon, minStock, controlUnit,
                    purchasePresentation, purchaseCost, supplier, seasonName, seasonUntil, sellable, tracksStock,
                    portionKind, portionsPerPresentation, requiresRecipe);
        }
    }

    record InitialLotRequest(@Positive(message = QUANTITY_POSITIVE) Integer quantity, LocalDate expiresOn) {
    }

    record ActiveRequest(@NotNull(message = "Indica si el producto queda activo.") Boolean active) {
    }
}
