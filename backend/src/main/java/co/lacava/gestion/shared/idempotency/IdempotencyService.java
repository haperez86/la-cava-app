package co.lacava.gestion.shared.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Supplier;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.shared.error.BusinessException;
import tools.jackson.databind.ObjectMapper;

/**
 * Idempotencia de operaciones con cabecera opcional {@code Idempotency-Key} (Estabilización Fase 1, S7).
 *
 * <p>La clave se inserta con {@code INSERT ... ON CONFLICT DO NOTHING} en la MISMA transacción de la operación:
 * <ul>
 * <li>Si inserta, ejecuta la operación y guarda estado + respuesta JSON antes del commit. Si la operación falla, el
 * rollback borra la clave y el reintento se ejecuta normal.</li>
 * <li>Si hay conflicto (el índice único espera al commit de la otra petición), lee la fila: mismo hash → devuelve la
 * respuesta guardada con {@code Idempotency-Replayed: true}; hash distinto → 422.</li>
 * </ul>
 * El hash es SHA-256 de operación + alcance (p. ej. el id de mesa) + cuerpo canónico.
 */
@Component
public class IdempotencyService {

    public static final String KEY_HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotency-Replayed";
    public static final int KEY_MAX = 80;
    public static final String KEY_INVALID = "La clave de idempotencia debe tener entre 1 y " + KEY_MAX
            + " caracteres.";
    public static final String KEY_REUSED = "La clave de idempotencia ya se usó con otra solicitud.";
    public static final String KEY_IN_PROGRESS = "La solicitud con esta clave de idempotencia sigue en curso.";

    /** Resultado serializado: estado HTTP, cuerpo JSON y si es una réplica de una respuesta guardada. */
    public record Outcome(int status, String body, boolean replayed) {

        public ResponseEntity<Object> toResponse() {
            ResponseEntity.BodyBuilder builder = ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON);
            if (replayed) {
                builder.header(REPLAYED_HEADER, "true");
            }
            return builder.body(body);
        }
    }

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    public IdempotencyService(JdbcTemplate jdbc, ObjectMapper mapper, Clock clock) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Valida la forma de la clave: de 1 a {@value #KEY_MAX} caracteres visibles (si no, 400). */
    public static void requireValid(String key) {
        if (key.isBlank() || key.length() > KEY_MAX) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, KEY_INVALID);
        }
    }

    /**
     * Ejecuta {@code action} una sola vez por (clave, usuario, operación). Debe invocarse sin transacción previa:
     * abre la de la operación, que {@code action} (servicios {@code @Transactional}) reutiliza.
     *
     * @param canonicalRequest cuerpo de la solicitud que identifica su contenido (se serializa a JSON)
     * @param scope parte de la ruta que cambia el sentido de la solicitud (p. ej. el id de mesa)
     */
    @Transactional
    public Outcome execute(String key, long userId, String operation, String scope, Object canonicalRequest,
            HttpStatus successStatus, Supplier<?> action) {
        requireValid(key);
        String hash = hash(operation, scope, mapper.writeValueAsString(canonicalRequest));
        List<Long> inserted = jdbc.queryForList("""
                INSERT INTO idempotency_key (key, user_id, operation, request_hash, created_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (key, user_id, operation) DO NOTHING
                RETURNING id
                """, Long.class, key, userId, operation, hash, Timestamp.from(clock.instant()));
        if (inserted.isEmpty()) {
            return replay(key, userId, operation, hash);
        }
        String body = mapper.writeValueAsString(action.get());
        jdbc.update("UPDATE idempotency_key SET status = ?, response_body = ? WHERE id = ?", successStatus.value(),
                body, inserted.getFirst());
        return new Outcome(successStatus.value(), body, false);
    }

    private Outcome replay(String key, long userId, String operation, String hash) {
        List<Outcome> found = jdbc.query("""
                SELECT request_hash, status, response_body FROM idempotency_key
                WHERE key = ? AND user_id = ? AND operation = ?
                """, (rs, i) -> {
            if (!hash.equals(rs.getString("request_hash"))) {
                throw new BusinessException(HttpStatus.UNPROCESSABLE_CONTENT, KEY_REUSED);
            }
            int status = rs.getInt("status");
            if (rs.wasNull()) {
                throw BusinessException.conflict(KEY_IN_PROGRESS);
            }
            return new Outcome(status, rs.getString("response_body"), true);
        }, key, userId, operation);
        if (found.isEmpty()) {
            throw BusinessException.conflict(KEY_IN_PROGRESS);
        }
        return found.getFirst();
    }

    private static String hash(String operation, String scope, String body) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((operation + "|" + scope + "|" + body).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
