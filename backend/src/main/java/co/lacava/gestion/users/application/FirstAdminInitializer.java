package co.lacava.gestion.users.application;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import co.lacava.gestion.shared.error.BusinessException;
import co.lacava.gestion.users.domain.Role;

/**
 * Crea el primer Administrador al arrancar con el perfil {@code prod} cuando la base no tiene usuarios (HU-42, D67).
 * Con usuarios no hace nada (no toca contraseñas). Sin las variables {@code ADMIN_*} solo advierte; con valores
 * inválidos el arranque falla con un mensaje claro. La contraseña nunca se escribe en los logs.
 */
@Component
@Profile("prod")
public class FirstAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FirstAdminInitializer.class);
    static final String PREFIX = "Primer administrador: ";

    private final UserService userService;
    private final FirstAdminProperties props;

    public FirstAdminInitializer(UserService userService, FirstAdminProperties props) {
        this.userService = userService;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        createIfNoUsers();
    }

    /** Crea el Administrador si la base no tiene usuarios y están las variables. Devuelve si lo creó. */
    public boolean createIfNoUsers() {
        if (userService.hasUsers()) {
            return false;
        }
        List<String> missing = new ArrayList<>();
        if (blank(props.username())) {
            missing.add("ADMIN_USERNAME");
        }
        if (blank(props.fullName())) {
            missing.add("ADMIN_FULL_NAME");
        }
        if (blank(props.password())) {
            missing.add("ADMIN_PASSWORD");
        }
        if (!missing.isEmpty()) {
            log.warn("{}la base no tiene usuarios y faltan las variables {}; no se creó ningún usuario y nadie podrá "
                    + "iniciar sesión hasta definirlas y reiniciar.", PREFIX, String.join(", ", missing));
            return false;
        }
        try {
            var admin = userService.create(props.username(), props.fullName(), props.password(), Role.ADMIN);
            log.info("{}creado el usuario {} con el perfil Administrador.", PREFIX, admin.getUsername());
            return true;
        } catch (BusinessException e) {
            throw new IllegalStateException(PREFIX + e.getMessage()
                    + " Revisa ADMIN_USERNAME, ADMIN_FULL_NAME y ADMIN_PASSWORD.", e);
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
