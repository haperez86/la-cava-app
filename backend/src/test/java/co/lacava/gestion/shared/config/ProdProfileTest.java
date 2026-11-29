package co.lacava.gestion.shared.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/** LCV-HU-42 CA1 y CA3 (D67) y LCV-HU-44 CA6 (D69): el archivo del perfil prod y los datos de ejemplo solo en local. */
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
    @DisplayName("CA6 los datos del negocio de la tirilla salen de BUSINESS_* sin valores por defecto")
    void businessDataIsMandatory() {
        assertThat(value("app.business.name")).isEqualTo("${BUSINESS_NAME}");
        assertThat(value("app.business.tagline")).isEqualTo("${BUSINESS_TAGLINE}");
        assertThat(value("app.business.nit")).isEqualTo("${BUSINESS_NIT}");
        assertThat(value("app.business.address")).isEqualTo("${BUSINESS_ADDRESS}");
        assertThat(value("app.business.phone")).isEqualTo("${BUSINESS_PHONE}");
    }

    @Test
    @DisplayName("CA6 sin las variables BUSINESS_* el perfil prod no resuelve los placeholders y la app no arranca")
    void missingBusinessVariablesFailTheStartup() {
        StandardEnvironment env = new StandardEnvironment();
        env.getPropertySources().addFirst(prod);
        assertThatThrownBy(() -> env.getProperty("app.business.nit"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("BUSINESS_NIT");
        env.getPropertySources().addFirst(new MapPropertySource("vars", Map.of("BUSINESS_NIT", "901.234.567-8")));
        assertThat(env.getProperty("app.business.nit")).isEqualTo("901.234.567-8");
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
