package co.lacava.gestion.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/** LCV-HU-42 CA1 y CA3 (D67): el archivo del perfil prod y los datos de ejemplo solo en local. */
class ProdProfileTest {

    private static PropertySource<?> prod;

    @BeforeAll
    static void load() throws IOException {
        prod = new YamlPropertySourceLoader().load("prod", new ClassPathResource("application-prod.yml")).getFirst();
    }

    private static String value(String key) {
        Object value = prod.getProperty(key);
        return value == null ? null : value.toString();
    }

    @Test
    @DisplayName("CA1 base y secretos solo por variables de entorno, sin valores por defecto")
    void secretsHaveNoDefaults() {
        assertThat(value("spring.datasource.url")).isEqualTo("${DB_URL}");
        assertThat(value("spring.datasource.username")).isEqualTo("${DB_USER}");
        assertThat(value("spring.datasource.password")).isEqualTo("${DB_PASSWORD}");
        assertThat(value("app.jwt.secret")).isEqualTo("${JWT_SECRET}");
        assertThat(value("app.qr.secret")).isEqualTo("${QR_SECRET}");
    }

    @Test
    @DisplayName("CA1 puerto 8081 por variable, Flyway habilitado, Swagger apagado y logs a consola")
    void portFlywaySwaggerAndLogs() {
        assertThat(value("server.port")).isEqualTo("${PORT:8081}");
        assertThat(value("server.address")).isEqualTo("127.0.0.1");
        assertThat(value("spring.flyway.enabled")).isEqualTo("true");
        assertThat(value("spring.flyway.clean-disabled")).isEqualTo("true");
        assertThat(value("springdoc.api-docs.enabled")).isEqualTo("false");
        assertThat(value("springdoc.swagger-ui.enabled")).isEqualTo("false");
        assertThat(value("logging.level.root")).isEqualTo("INFO");
        assertThat(value("logging.file.name")).isNull();
    }

    @Test
    @DisplayName("CA2 el Administrador inicial se lee de ADMIN_USERNAME, ADMIN_FULL_NAME y ADMIN_PASSWORD, sin defaults")
    void firstAdministratorComesFromTheEnvironment() {
        assertThat(value("app.first-admin.username")).isEqualTo("${ADMIN_USERNAME:}");
        assertThat(value("app.first-admin.full-name")).isEqualTo("${ADMIN_FULL_NAME:}");
        assertThat(value("app.first-admin.password")).isEqualTo("${ADMIN_PASSWORD:}");
    }

    @Test
    @DisplayName("CA3 LocalDataSeeder solo existe con el perfil local; con prod no se crean datos de ejemplo")
    void seederOnlyInLocal() {
        ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(LocalDataSeeder.class);

        runner.withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("prod"))
                .run(ctx -> assertThat(ctx).doesNotHaveBean(LocalDataSeeder.class));
        runner.run(ctx -> assertThat(ctx).doesNotHaveBean(LocalDataSeeder.class));
    }
}
