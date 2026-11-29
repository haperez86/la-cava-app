package co.lacava.gestion.users.application;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.shared.error.BusinessException;
import co.lacava.gestion.users.domain.AppUser;
import co.lacava.gestion.users.domain.Role;
import co.lacava.gestion.users.infrastructure.AppUserRepository;

/** Usuarios del sistema. */
@Service
public class UserService {

    public static final int MIN_USERNAME = 3;
    public static final int MAX_USERNAME = 30;
    public static final String DUPLICATE = "Ya existe un usuario con ese nombre de usuario.";
    public static final String LAST_ADMIN = "No se puede desactivar el último administrador activo.";
    public static final int MAX_FULL_NAME = 80;
    public static final int MIN_PASSWORD = 8;
    /** BCrypt solo usa los primeros 72 bytes: una contraseña más larga se rechaza en vez de truncarse en silencio. */
    public static final int MAX_PASSWORD = 72;

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public UserService(AppUserRepository users, PasswordEncoder passwordEncoder, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    public static final String ROLE_NOT_AVAILABLE = "El perfil Preparación ya no se puede asignar.";

    /**
     * HU-38 CA1 (D64): el perfil Preparación queda inactivo; no se acepta para usuarios nuevos desde la API (422 en el
     * campo {@code role}). Los usuarios KITCHEN existentes no se tocan. {@link #create} no lo impone para no romper
     * datos y pruebas que arman usuarios directamente.
     */
    public static void requireAssignableRole(Role role) {
        if (role == Role.KITCHEN) {
            throw new BusinessException(org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    co.lacava.gestion.shared.error.Problems.VALIDATION, java.util.Map.of("errors",
                            List.of(new co.lacava.gestion.shared.error.FieldError("role", ROLE_NOT_AVAILABLE))));
        }
    }

    /** Normaliza el nombre de usuario: sin espacios y en minúsculas. */
    public static String normalizeUsername(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    @Transactional(readOnly = true)
    public Optional<AppUser> findByUsername(String username) {
        return users.findByUsername(normalizeUsername(username));
    }

    /** Si la base ya tiene al menos un usuario (activo o no). */
    @Transactional(readOnly = true)
    public boolean hasUsers() {
        return users.count() > 0;
    }

    /** Meseros activos ordenados por nombre (para asignar pedidos, D38). */
    @Transactional(readOnly = true)
    public List<AppUser> activeWaiters() {
        return users.findByRoleAndActiveTrueOrderByFullNameAscIdAsc(Role.WAITER);
    }

    /** Usuario por id, si existe. */
    @Transactional(readOnly = true)
    public Optional<AppUser> findById(long id) {
        return users.findById(id);
    }

    /** Crea un usuario activo con la contraseña cifrada con BCrypt. 409 si el usuario ya existe. */
    @Transactional
    public AppUser create(String username, String fullName, String rawPassword, Role role) {
        String normalized = normalizeUsername(username);
        if (normalized.length() < MIN_USERNAME || normalized.length() > MAX_USERNAME
                || !normalized.matches("[a-z0-9._-]+")) {
            throw BusinessException.rule("El usuario debe tener de " + MIN_USERNAME + " a " + MAX_USERNAME
                    + " caracteres: letras sin tilde, números, punto, guion o guion bajo.");
        }
        String name = fullName == null ? "" : fullName.trim();
        if (name.isEmpty() || name.length() > MAX_FULL_NAME) {
            throw BusinessException.rule("El nombre completo es obligatorio (máximo " + MAX_FULL_NAME + " caracteres).");
        }
        if (role == null) {
            throw BusinessException.rule("Selecciona el perfil.");
        }
        checkPassword(rawPassword);
        if (users.existsByUsername(normalized)) {
            throw BusinessException.conflict(DUPLICATE);
        }
        return users.save(new AppUser(normalized, name, passwordEncoder.encode(rawPassword), role, clock.instant()));
    }

    /** Todos los usuarios (activos e inactivos), por nombre. */
    @Transactional(readOnly = true)
    public List<AppUser> findAll() {
        return users.findAll(Sort.by("fullName", "id"));
    }

    /**
     * Activa o desactiva (CA1). Desactivar al último administrador activo → 409 (CA2): los administradores activos
     * se bloquean (FOR UPDATE) para que dos desactivaciones simultáneas se serialicen (D50).
     */
    @Transactional
    public AppUser setActive(long id, boolean active) {
        List<AppUser> activeAdmins = users.lockActiveAdmins();
        AppUser user = find(id);
        if (!active && user.isActive() && user.getRole() == Role.ADMIN && activeAdmins.size() <= 1) {
            throw BusinessException.conflict(LAST_ADMIN);
        }
        user.setActive(active);
        return user;
    }

    /** Restablece la contraseña (CA1); la anterior deja de servir para iniciar sesión. */
    @Transactional
    public void resetPassword(long id, String newPassword) {
        checkPassword(newPassword);
        find(id).changePasswordHash(passwordEncoder.encode(newPassword));
    }

    private AppUser find(long id) {
        return users.findById(id).orElseThrow(() -> BusinessException.notFound("El usuario no existe."));
    }

    private static void checkPassword(String raw) {
        if (raw == null || raw.length() < MIN_PASSWORD || raw.length() > MAX_PASSWORD) {
            throw BusinessException.rule("La contraseña debe tener entre " + MIN_PASSWORD + " y " + MAX_PASSWORD
                    + " caracteres.");
        }
        if (raw.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD) {
            throw BusinessException.rule("La contraseña es demasiado larga: con tildes o ñ, usa una más corta.");
        }
    }
}
