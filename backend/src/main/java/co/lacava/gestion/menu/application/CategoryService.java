package co.lacava.gestion.menu.application;

import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.menu.domain.Category;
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

    private final CategoryRepository categories;
    private final ProductRepository products;

    public CategoryService(CategoryRepository categories, ProductRepository products) {
        this.categories = categories;
        this.products = products;
    }

    @Transactional(readOnly = true)
    public List<CategoryView> list() {
        return categories.findAllByOrderByNameAsc().stream()
                .map(c -> new CategoryView(c.getId(), c.getName()))
                .toList();
    }

    /** La categoría existente, o 422 si el producto apunta a un id que no existe. */
    @Transactional(readOnly = true)
    public Category require(Long id) {
        return categories.findById(id).orElseThrow(() -> BusinessException.rule(NOT_FOUND));
    }

    @Transactional
    public CategoryView create(String name) {
        String trimmed = name.trim();
        if (categories.existsByNameIgnoreCase(trimmed)) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        try {
            Category saved = categories.saveAndFlush(new Category(trimmed));
            return new CategoryView(saved.getId(), saved.getName());
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
    }

    @Transactional
    public CategoryView rename(long id, String name) {
        Category category = categories.findById(id).orElseThrow(() -> BusinessException.notFound(NOT_FOUND));
        String trimmed = name.trim();
        if (categories.existsByNameIgnoreCaseAndIdNot(trimmed, id)) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        category.rename(trimmed);
        try {
            categories.flush();
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        return new CategoryView(category.getId(), category.getName());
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

    public record CategoryView(Long id, String name) {
    }
}
