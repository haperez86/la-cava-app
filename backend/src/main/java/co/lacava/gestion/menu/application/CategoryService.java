package co.lacava.gestion.menu.application;

import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.menu.domain.Category;
import co.lacava.gestion.menu.domain.ComboCategory;
import co.lacava.gestion.menu.infrastructure.CategoryRepository;
import co.lacava.gestion.menu.infrastructure.ProductRepository;
import co.lacava.gestion.shared.error.BusinessException;

/** Categorías de la carta (LCV-HU-22, D57): alta, edición y baja las hace solo el administrador. */
@Service
public class CategoryService {

    public static final String DUPLICATE_NAME = "Ya existe una categoría con ese nombre.";
    public static final String NOT_FOUND = "La categoría no existe.";
    public static final String HAS_PRODUCTS =
            "No se puede eliminar la categoría porque tiene productos asociados. Cambia la categoría de esos "
                    + "productos y vuelve a intentarlo.";

    /** Prefijo del mensaje; el servicio añade « (nombres).» con hasta {@link #MEMBER_NAMES_MAX} productos. */
    public static final String CATEGORY_HAS_COMBO_MEMBERS = "No se puede renombrar la categoría a «Combos»: contiene "
            + "productos que son componentes u opciones de un combo";
    private static final int MEMBER_NAMES_MAX = 5;

    private final CategoryRepository categories;
    private final ProductRepository products;

    public CategoryService(CategoryRepository categories, ProductRepository products) {
        this.categories = categories;
        this.products = products;
    }

    @Transactional(readOnly = true)
    public List<CategoryView> list() {
        return list(null);
    }

    @Transactional(readOnly = true)
    public List<CategoryView> list(Boolean active) {
        return categories.findAllByOrderByNameAsc().stream()
                .filter(category -> active == null || category.isActive() == active)
                .map(CategoryService::view)
                .toList();
    }

    /** La categoría existente, o 422 si el producto apunta a un id que no existe. */
    @Transactional(readOnly = true)
    public Category require(Long id) {
        return categories.findById(id).orElseThrow(() -> BusinessException.rule(NOT_FOUND));
    }

    /**
     * Bloquea la fila de la categoría hasta el fin de la transacción (primer eslabón del orden de bloqueo
     * categoría → productos). Una categoría inexistente se ignora: la validación posterior responde como siempre.
     */
    @Transactional
    public void lockForUpdate(Long id) {
        categories.findByIdForUpdate(id);
    }

    /** Categorías inactivas se conservan en productos existentes, pero no admiten asignaciones nuevas. */
    @Transactional(readOnly = true)
    public Category requireForAssignment(Long id, boolean alreadyAssigned) {
        Category category = require(id);
        if (!category.isActive() && !alreadyAssigned) {
            throw BusinessException.rule("La categoría está inactiva y no puede asignarse.");
        }
        return category;
    }

    @Transactional
    public CategoryView create(String name) {
        return create(name, null);
    }

    @Transactional
    public CategoryView create(String name, String description) {
        return create(name, description, null);
    }

    @Transactional
    public CategoryView create(String name, String description, Boolean active) {
        String trimmed = name.trim();
        if (categories.existsByNameIgnoreCase(trimmed)) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        try {
            Category saved = categories.saveAndFlush(new Category(trimmed, trimToNull(description),
                    active == null || active));
            return view(saved);
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
    }

    @Transactional
    public CategoryView rename(long id, String name) {
        return update(id, name, null, null);
    }

    @Transactional
    public CategoryView update(long id, String name, String description, Boolean active) {
        // Orden de bloqueo: categoría primero (aquí), productos después en id asc (guardComboRename).
        Category category = categories.findByIdForUpdate(id).orElseThrow(() -> BusinessException.notFound(NOT_FOUND));
        String trimmed = name.trim();
        if (categories.existsByNameIgnoreCaseAndIdNot(trimmed, id)) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        guardComboRename(category, trimmed);
        category.update(trimmed, description == null ? category.getDescription() : trimToNull(description),
                active == null ? category.isActive() : active);
        try {
            categories.flush();
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        return view(category);
    }

    /**
     * Renombrar a «Combos»/«Combo» (ComboCategory) una categoría con productos que son componentes u opciones de un
     * combo dejaría combos dentro de combos. Solo se comprueba cuando el nombre PASA a ser de combo. Antes de mirar
     * los miembros se bloquean las filas de producto de la categoría en orden ascendente de id (como
     * ComboService.replace y ProductService.update), así un replace concurrente espera, relee la categoría ya
     * renombrada y se rechaza, o su composición confirmada es visible para el chequeo.
     */
    private void guardComboRename(Category category, String newName) {
        if (!ComboCategory.matches(newName) || ComboCategory.matches(category.getName())) {
            return;
        }
        products.lockAllByCategoryIdOrderById(category.getId());
        List<String> members = products.findComboMemberNamesByCategoryId(category.getId());
        if (!members.isEmpty()) {
            String names = String.join(", ", members.stream().limit(MEMBER_NAMES_MAX).toList())
                    + (members.size() > MEMBER_NAMES_MAX ? ", …" : "");
            throw BusinessException.rule(CATEGORY_HAS_COMBO_MEMBERS + " (" + names + ").");
        }
    }

    @Transactional
    public void delete(long id) {
        Category category = categories.findById(id).orElseThrow(() -> BusinessException.notFound(NOT_FOUND));
        if (products.existsByCategoryId(id)) {
            throw BusinessException.conflict(HAS_PRODUCTS);
        }
        try {
            categories.delete(category);
            categories.flush();
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict(HAS_PRODUCTS);
        }
    }

    private static CategoryView view(Category category) {
        return new CategoryView(category.getId(), category.getName(), category.getDescription(), category.isActive());
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record CategoryView(Long id, String name, String description, boolean active) {

        public CategoryView(Long id, String name) {
            this(id, name, null, true);
        }
    }
}
