package co.lacava.gestion.reports.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.billing.domain.PaymentMethod;
import co.lacava.gestion.inventory.application.InventoryRow;
import co.lacava.gestion.inventory.application.InventoryState;
import co.lacava.gestion.inventory.application.InventoryViewService;
import co.lacava.gestion.inventory.application.MovementView;
import co.lacava.gestion.inventory.domain.MovementType;
import co.lacava.gestion.reports.infrastructure.ReportQueries;
import co.lacava.gestion.reports.infrastructure.ReportQueries.CashRow;
import co.lacava.gestion.reports.infrastructure.ReportQueries.ReconciliationRow;
import co.lacava.gestion.shared.csv.CsvWriter;

/**
 * Exportaciones CSV (LCV-HU-26, D60), adaptadas del {@code ExportService} de Proto: ventas (una fila por factura),
 * inventario (foto del momento), movimientos y caja (una fila por turno). Las fechas salen en la zona de negocio
 * como {@code dd/MM/yyyy HH:mm} y los montos con punto decimal.
 */
@Service
public class CsvExportService {

    public static final String CONTENT_TYPE = "text/csv;charset=UTF-8";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    /** Balde de conciliación del turno: medio + marca de transferencia histórica (S14). */
    private record Bucket(PaymentMethod method, boolean legacy) {
    }

    /** Baldes de la conciliación en el CSV de caja y su prefijo de columnas (los dos primeros ya existían). */
    private static final Map<Bucket, String> CASH_BUCKETS = new LinkedHashMap<>();

    static {
        CASH_BUCKETS.put(new Bucket(PaymentMethod.CARD, false), "Datáfono");
        CASH_BUCKETS.put(new Bucket(PaymentMethod.TRANSFER, false), "Transferencias");
        CASH_BUCKETS.put(new Bucket(PaymentMethod.NEQUI, false), "Nequi");
        CASH_BUCKETS.put(new Bucket(PaymentMethod.DAVIPLATA, false), "Daviplata");
        CASH_BUCKETS.put(new Bucket(PaymentMethod.TRANSFER, true), "Transferencia sin especificar");
    }
    private static final Map<InventoryState, String> STATE_LABELS = Map.of(InventoryState.OUT_OF_SEASON,
            "Fuera de temporada", InventoryState.OUT, "Agotado", InventoryState.LOW, "Stock bajo",
            InventoryState.EXPIRING, "Por vencer", InventoryState.AVAILABLE, "Disponible");
    private static final Map<MovementType, String> TYPE_LABELS = Map.of(MovementType.LOT_IN, "Entrada de lote",
            MovementType.SALE, "Venta", MovementType.ORDER_CANCEL_RETURN, "Devolución por cancelación",
            MovementType.WASTE_OUT, "Salida: merma", MovementType.DAMAGED_OUT, "Salida: producto dañado",
            MovementType.INTERNAL_USE_OUT, "Salida: consumo interno", MovementType.ADJUSTMENT_OUT, "Salida: ajuste",
            MovementType.MANUAL_OUT, "Salida manual", MovementType.EXPIRED_WRITE_OFF, "Baja por vencimiento");

    private final ReportQueries queries;
    private final InventoryViewService inventory;
    private final Clock clock;
    private final ZoneId zone;

    public CsvExportService(ReportQueries queries, InventoryViewService inventory, Clock clock, ZoneId zone) {
        this.queries = queries;
        this.inventory = inventory;
        this.clock = clock;
        this.zone = zone;
    }

    /** Archivo exportado: nombre y contenido. */
    public record CsvFile(String filename, byte[] content) {
    }

    @Transactional(readOnly = true)
    public CsvFile sales(ReportPeriod period) {
        CsvWriter csv = new CsvWriter().row("Factura", "Fecha", "Cuenta", "Mesero(s)", "Cajero", "Cliente",
                "Documento", "Medio de pago", "Referencia / aprobación", "Total");
        queries.salesRows(period.start(), period.end()).forEach(r -> csv.row(r.number(), time(r.createdAt()),
                r.accountLabel(), r.waiters(), r.cashierName(), r.customerName(), r.customerDoc(),
                r.paymentMethod().label(r.legacyTransfer()), r.reference(), r.total()));
        return new CsvFile("ventas-la-cava-" + range(period) + ".csv", csv.toBytes());
    }

    @Transactional(readOnly = true)
    public CsvFile inventory() {
        CsvWriter csv = new CsvWriter().row("Producto", "Categoría", "Temporada", "Temporada hasta", "Disponible",
                "Mínimo", "Próximo vencimiento", "Unidades vencidas", "Estado");
        inventory.search(null, null, null, null, PageRequest.of(0, Integer.MAX_VALUE)).forEach(
                (InventoryRow r) -> csv.row(r.name(), r.categoryName(), r.seasonName(), date(r.seasonUntil()),
                        r.available(), r.minStock(), date(r.nextExpiresOn()), r.expiredUnits(),
                        STATE_LABELS.get(r.state())));
        return new CsvFile("inventario-la-cava-" + LocalDate.ofInstant(clock.instant(), zone) + ".csv",
                csv.toBytes());
    }

    @Transactional(readOnly = true)
    public CsvFile movements(ReportPeriod period) {
        CsvWriter csv = new CsvWriter().row("Fecha", "Producto", "Lote", "Tipo", "Tipo de salida", "Cantidad",
                "Nota", "Pedido", "Usuario");
        inventory.movements(null, period.from(), period.to(), PageRequest.of(0, Integer.MAX_VALUE)).forEach(
                (MovementView m) -> csv.row(time(m.createdAt()), m.productName(), m.lotId(), TYPE_LABELS.get(m.type()),
                        m.outputTypeName(), m.quantity(), m.note(), m.orderId(), m.userName()));
        return new CsvFile("movimientos-la-cava-" + range(period) + ".csv", csv.toBytes());
    }

    /** Una fila por turno abierto en el periodo (D60); el esperado de un turno abierto sale de lo registrado hoy. */
    @Transactional(readOnly = true)
    public CsvFile cash(ReportPeriod period) {
        Map<Long, Map<Bucket, ReconciliationRow>> reconciliations = new HashMap<>();
        queries.reconciliationRows(period.start(), period.end()).forEach(
                r -> reconciliations.computeIfAbsent(r.sessionId(), k -> new HashMap<>())
                        .put(new Bucket(r.method(), r.legacy()), r));
        List<Object> header = new ArrayList<>(List.of("Turno", "Estado", "Apertura", "Cierre", "Abrió", "Cerró",
                "Base", "Ventas en efectivo", "Entradas", "Salidas", "Efectivo esperado", "Efectivo contado",
                "Diferencia", "Resultado"));
        CASH_BUCKETS.values().forEach(label -> {
            for (String column : List.of("esperado", "reportado", "diferencia", "resultado")) {
                header.add(label + " " + column);
            }
        });
        CsvWriter csv = new CsvWriter().row(header);
        for (CashRow s : queries.cashRows(period.start(), period.end())) {
            boolean closed = "CLOSED".equals(s.status());
            BigDecimal expected = closed ? s.closedExpected()
                    : s.opening().add(s.cashSales()).add(s.cashIn()).subtract(s.cashOut());
            BigDecimal counted = closed ? s.closedCounted() : s.savedCount();
            BigDecimal difference = counted == null ? null : counted.subtract(expected);
            List<Object> row = new ArrayList<>(List.of(s.id(), closed ? "Cerrado" : "Abierto", time(s.openedAt()),
                    s.closedAt() == null ? "" : time(s.closedAt()), s.openedBy(),
                    s.closedBy() == null ? "" : s.closedBy(), s.opening(), s.cashSales(), s.cashIn(), s.cashOut()));
            row.add(expected);
            row.add(counted);
            row.add(difference);
            row.add(result(difference));
            Map<Bucket, ReconciliationRow> byBucket = reconciliations.getOrDefault(s.id(), Map.of());
            for (Bucket bucket : CASH_BUCKETS.keySet()) {
                reconciliation(row, byBucket.get(bucket), closed);
            }
            csv.row(row);
        }
        return new CsvFile("caja-la-cava-" + range(period) + ".csv", csv.toBytes());
    }

    /** Esperado, reportado, diferencia y resultado de un medio (misma regla que el arqueo, D55). */
    private static void reconciliation(List<Object> row, ReconciliationRow r, boolean closed) {
        BigDecimal expected = r == null ? BigDecimal.ZERO
                : closed && r.savedExpected() != null ? r.savedExpected() : r.liveTotal();
        BigDecimal reported = r != null && r.savedReported() != null ? r.savedReported()
                : (r == null || r.liveCount() == 0 ? BigDecimal.ZERO : null);
        BigDecimal difference = reported == null ? null : reported.subtract(expected);
        row.add(expected);
        row.add(reported);
        row.add(difference);
        row.add(reported == null ? "Pendiente" : result(difference));
    }

    private static String result(BigDecimal difference) {
        if (difference == null) {
            return "";
        }
        return switch (difference.signum()) {
            case 0 -> "Exacto";
            case -1 -> "Faltante";
            default -> "Sobrante";
        };
    }

    private static String range(ReportPeriod period) {
        return period.from() + "_" + period.to();
    }

    private String time(Instant instant) {
        return DATE_TIME.format(instant.atZone(zone));
    }

    private static String date(LocalDate date) {
        return date == null ? "" : DATE.format(date);
    }
}
