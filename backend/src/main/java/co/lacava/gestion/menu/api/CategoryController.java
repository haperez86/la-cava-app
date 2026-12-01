package co.lacava.gestion.menu.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import co.lacava.gestion.menu.application.CategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1/categories")
@Tag(name = "Menú")
class CategoryController {

    static final String NAME_REQUIRED = "El nombre es obligatorio.";
    static final String NAME_SIZE = "El nombre admite máximo 40 caracteres.";

    private final CategoryService categoryService;

    CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER', 'WAITER', 'KITCHEN')")
    @Operation(summary = "Categorías ordenadas por nombre")
    List<CategoryResponse> list(@org.springframework.web.bind.annotation.RequestParam(required = false) Boolean active) {
        return categoryService.list(active).stream().map(CategoryController::toResponse).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Crea una categoría (nombre único sin distinguir mayúsculas)")
    CategoryResponse create(@Valid @RequestBody CategoryRequest request) {
        return toResponse(categoryService.create(request.name(), request.description(), request.active()));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Actualiza nombre, descripción y estado de una categoría")
    CategoryResponse rename(@PathVariable long id, @Valid @RequestBody CategoryRequest request) {
        return toResponse(categoryService.update(id, request.name(), request.description(), request.active()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Elimina una categoría sin productos asociados (409 si los tiene)")
    void delete(@PathVariable long id) {
        categoryService.delete(id);
    }

    private static CategoryResponse toResponse(CategoryService.CategoryView view) {
        return new CategoryResponse(view.id(), view.name(), view.description(), view.active());
    }

    record CategoryRequest(
            @NotBlank(message = NAME_REQUIRED) @Size(max = 40, message = NAME_SIZE) String name,
            @Size(max = 120, message = "La descripción admite máximo 120 caracteres.") String description,
            Boolean active) {
    }

    record CategoryResponse(Long id, String name, String description, boolean active) {
    }
}
