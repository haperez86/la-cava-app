package co.lacava.gestion.users.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import co.lacava.gestion.users.application.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Usuarios (LCV-HU-21, D50); {@code GET /users/waiters} viene de LCV-HU-10 (D38). */
@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Usuarios")
class UserController {

    private final UserService userService;

    UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/waiters")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER')")
    @Operation(summary = "Meseros activos ordenados por nombre, para asignar pedidos")
    List<WaiterResponse> waiters() {
        return userService.activeWaiters().stream().map(WaiterResponse::from).toList();
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Todos los usuarios, activos e inactivos (solo administrador)")
    List<UserResponse> list() {
        return userService.findAll().stream().map(UserResponse::from).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crear usuario (contraseña de 8 a 72 caracteres; 409 si el usuario ya existe; 422 en role si es Preparación)")
    UserResponse create(@Valid @RequestBody UserRequests.Create body) {
        UserService.requireAssignableRole(body.role());
        return UserResponse.from(userService.create(body.username(), body.name(), body.password(), body.role()));
    }

    @PatchMapping("/{id}/active")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Activar o desactivar (409 si es el último administrador activo)")
    UserResponse setActive(@PathVariable long id, @Valid @RequestBody UserRequests.Active body) {
        return UserResponse.from(userService.setActive(id, body.active()));
    }

    @PostMapping("/{id}/password")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Restablecer la contraseña de un usuario (8 a 72 caracteres)")
    void resetPassword(@PathVariable long id, @Valid @RequestBody UserRequests.NewPassword body) {
        userService.resetPassword(id, body.password());
    }
}
