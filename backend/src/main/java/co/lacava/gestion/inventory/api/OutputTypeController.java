package co.lacava.gestion.inventory.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import co.lacava.gestion.inventory.application.OutputTypeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Tipos de salida de inventario (LCV-HU-25, D58). Todo es solo del administrador. */
@RestController
@RequestMapping("/api/v1/inventory/output-types")
@Tag(name = "Inventario")
class OutputTypeController {

    static final String NAME_REQUIRED = "El nombre es obligatorio.";
    static final String NAME_SIZE = "El nombre admite máximo 40 caracteres.";
    static final String ACTIVE_REQUIRED = "Indica si el tipo queda activo.";

    private final OutputTypeService service;

    OutputTypeController(OutputTypeService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Tipos de salida por nombre; con active=true solo los activos")
    List<OutputTypeResponse> list(@RequestParam(required = false) Boolean active) {
        return service.list(Boolean.TRUE.equals(active)).stream().map(OutputTypeController::toResponse).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Crea un tipo de salida activo (nombre único sin distinguir mayúsculas)")
    OutputTypeResponse create(@Valid @RequestBody OutputTypeRequest request) {
        return toResponse(service.create(request.name()));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Renombra un tipo de salida")
    OutputTypeResponse rename(@PathVariable long id, @Valid @RequestBody OutputTypeRequest request) {
        return toResponse(service.rename(id, request.name()));
    }

    @PatchMapping("/{id}/active")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Activa o desactiva un tipo de salida")
    OutputTypeResponse setActive(@PathVariable long id, @Valid @RequestBody ActiveRequest request) {
        return toResponse(service.setActive(id, request.active()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Elimina un tipo de salida sin movimientos (409 si los tiene: solo se desactiva)")
    void delete(@PathVariable long id) {
        service.delete(id);
    }

    private static OutputTypeResponse toResponse(OutputTypeService.OutputTypeView view) {
        return new OutputTypeResponse(view.id(), view.name(), view.active());
    }

    record OutputTypeRequest(
            @NotBlank(message = NAME_REQUIRED) @Size(max = 40, message = NAME_SIZE) String name) {
    }

    record ActiveRequest(@NotNull(message = ACTIVE_REQUIRED) Boolean active) {
    }

    record OutputTypeResponse(Long id, String name, boolean active) {
    }
}
