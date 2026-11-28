package co.lacava.gestion.users.api;

import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Cuerpos de /users (LCV-HU-21, D50). */
final class UserRequests {

    private UserRequests() {
    }

    /** POST /users. El usuario se guarda sin espacios y en minúsculas. */
    record Create(
            @NotBlank(message = "El usuario es obligatorio.")
            @Pattern(regexp = "\\s*[A-Za-z0-9._-]{3,30}\\s*",
                    message = "El usuario debe tener de 3 a 30 caracteres: letras sin tilde, números, punto, guion o guion bajo.") String username,
            @NotBlank(message = "El nombre es obligatorio.")
            @Size(max = UserService.MAX_FULL_NAME, message = "El nombre admite máximo 80 caracteres.") String name,
            @NotNull(message = "Selecciona el perfil.") Role role,
            @NotNull(message = "La contraseña es obligatoria.")
            @Size(min = UserService.MIN_PASSWORD, max = UserService.MAX_PASSWORD,
                    message = "La contraseña debe tener entre 8 y 72 caracteres.") String password) {
    }

    /** PATCH /users/{id}/active. */
    record Active(@NotNull(message = "Indica si el usuario queda activo.") Boolean active) {
    }

    /** POST /users/{id}/password. */
    record NewPassword(
            @NotNull(message = "La contraseña es obligatoria.")
            @Size(min = UserService.MIN_PASSWORD, max = UserService.MAX_PASSWORD,
                    message = "La contraseña debe tener entre 8 y 72 caracteres.") String password) {
    }
}
