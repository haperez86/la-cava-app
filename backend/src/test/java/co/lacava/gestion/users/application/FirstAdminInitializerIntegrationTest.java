package co.lacava.gestion.users.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.lacava.gestion.auth.application.AuthService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.domain.AppUser;
import co.lacava.gestion.users.domain.Role;

/** LCV-HU-42 CA2 (D67): primer Administrador creado desde variables de entorno. */
class FirstAdminInitializerIntegrationTest extends IntegrationTest {

    private static final String SECRET = "Inicial-2026-Secreta";

    @Autowired
    private UserService userService;

    @Autowired
    private AuthService authService;

    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private Logger logger;

    @BeforeEach
    void captureLogs() {
        logger = (Logger) LoggerFactory.getLogger(FirstAdminInitializer.class);
        logger.setLevel(Level.DEBUG);
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        logger.detachAppender(logs);
        logs.stop();
    }

    private FirstAdminInitializer initializer(String username, String fullName, String password) {
        return new FirstAdminInitializer(userService, new FirstAdminProperties(username, fullName, password));
    }

    @Test
    @DisplayName("CA2 base vacía con variables: crea un ADMIN activo con la contraseña cifrada con BCrypt")
    void emptyDatabaseCreatesTheAdministrator() {
        boolean created = initializer("Duena", "Dueña La Cava", SECRET).createIfNoUsers();

        assertThat(created).isTrue();
        assertThat(userService.findAll()).singleElement().satisfies(admin -> {
            assertThat(admin.getUsername()).isEqualTo("duena");
            assertThat(admin.getFullName()).isEqualTo("Dueña La Cava");
            assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
            assertThat(admin.isActive()).isTrue();
            assertThat(admin.getPasswordHash()).startsWith("$2").isNotEqualTo(SECRET);
        });
        assertThat(authService.login("duena", SECRET).user().getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    @DisplayName("CA2 con usuarios existentes no hace nada ni sobrescribe contraseñas (idempotente)")
    void existingUsersCreateNothingAndKeepPasswords() {
        userService.create("admin", "Administrador", "Admin-2026!", Role.ADMIN);
        String hashBefore = userService.findByUsername("admin").orElseThrow().getPasswordHash();

        assertThat(initializer(null, null, null).createIfNoUsers()).isFalse();
        assertThat(initializer("admin", "Otro nombre", "Otra-Clave-2026").createIfNoUsers()).isFalse();
        assertThat(initializer("otro", "Otro", "Otra-Clave-2026").createIfNoUsers()).isFalse();

        assertThat(userService.findAll()).extracting(AppUser::getUsername).containsExactly("admin");
        assertThat(userService.findByUsername("admin").orElseThrow().getPasswordHash()).isEqualTo(hashBefore);
        assertThat(authService.login("admin", "Admin-2026!").user().getUsername()).isEqualTo("admin");
    }

    @Test
    @DisplayName("CA2 sin variables y sin usuarios: advertencia clara que las nombra y no crea nada")
    void missingVariablesWarnAndCreateNothing() {
        assertThat(initializer(null, " ", null).createIfNoUsers()).isFalse();
        assertThat(initializer("duena", "Dueña", "").createIfNoUsers()).isFalse();

        assertThat(userService.findAll()).isEmpty();
        assertThat(logs.list).hasSize(2).allSatisfy(event -> assertThat(event.getLevel()).isEqualTo(Level.WARN));
        assertThat(logs.list.get(0).getFormattedMessage())
                .contains("ADMIN_USERNAME", "ADMIN_FULL_NAME", "ADMIN_PASSWORD")
                .contains("no se creó");
        assertThat(logs.list.get(1).getFormattedMessage()).contains("ADMIN_PASSWORD")
                .doesNotContain("ADMIN_USERNAME");
    }

    @Test
    @DisplayName("CA2 la contraseña nunca se escribe en los logs (éxito o valor inválido)")
    void neverLogsThePassword() {
        assertThatThrownBy(() -> initializer("dueña proto", "Dueña", SECRET).createIfNoUsers())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(SECRET);
        initializer("duena", "Dueña La Cava", SECRET).createIfNoUsers();

        assertThat(logs.list).isNotEmpty()
                .allSatisfy(event -> assertThat(event.getFormattedMessage() + event.getThrowableProxy())
                        .doesNotContain(SECRET));
    }

    @Test
    @DisplayName("CA2 valores inválidos (contraseña corta o usuario inválido): falla con mensaje claro sin crear nada")
    void invalidValuesFailWithAClearMessage() {
        assertThatThrownBy(() -> initializer("duena", "Dueña", "corta").createIfNoUsers())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("Primer administrador: ")
                .hasMessageContaining("8");
        assertThatThrownBy(() -> initializer("dueña proto", "Dueña", SECRET).createIfNoUsers())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageEndingWith("Revisa ADMIN_USERNAME, ADMIN_FULL_NAME y ADMIN_PASSWORD.");
        assertThat(userService.hasUsers()).isFalse();
    }

    @Test
    @DisplayName("CA2 el bootstrap solo existe con el perfil prod")
    void onlyActiveInProd() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withBean(UserService.class, () -> mock(UserService.class))
                .withBean(FirstAdminProperties.class, () -> new FirstAdminProperties(null, null, null))
                .withUserConfiguration(FirstAdminInitializer.class);

        runner.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> assertThat(ctx).hasSingleBean(FirstAdminInitializer.class));
        runner.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("local"))
                .run(ctx -> assertThat(ctx).doesNotHaveBean(FirstAdminInitializer.class));
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(FirstAdminInitializer.class));
    }
}
