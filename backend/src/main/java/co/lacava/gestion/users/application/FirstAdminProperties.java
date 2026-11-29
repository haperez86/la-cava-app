package co.lacava.gestion.users.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Administrador inicial de producción (HU-42, D67): {@code ADMIN_USERNAME}, {@code ADMIN_FULL_NAME} y
 * {@code ADMIN_PASSWORD}. Solo se usan si la base no tiene usuarios; por eso no se validan al enlazar.
 */
@ConfigurationProperties(prefix = "app.first-admin")
public record FirstAdminProperties(String username, String fullName, String password) {
}
