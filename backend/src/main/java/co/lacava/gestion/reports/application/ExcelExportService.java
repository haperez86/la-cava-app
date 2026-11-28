package co.lacava.gestion.reports.application;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import co.lacava.gestion.billing.domain.PaymentMethod;

/**
 * Exportación a {@code .xlsx} del informe (LCV-HU-20 CA3, D49), adaptada del {@code ExportService} de Proto pero con
 * Apache POI: hojas "Resumen", "Top productos" y "Detalle"; montos como números con formato de pesos y textos
 * siempre como celdas de texto (nunca fórmulas).
 */
@Service
public class ExcelExportService {

    public static final String CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String MONEY_FORMAT = "\"$\"#,##0";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Map<PaymentMethod, String> METHOD_LABELS = Map.of(PaymentMethod.CASH, "Efectivo",
            PaymentMethod.TRANSFER, "Transferencia", PaymentMethod.CARD, "Datáfono");

    private final ZoneId businessZone;

    public ExcelExportService(ZoneId businessZone) {
        this.businessZone = businessZone;
    }

    /** Archivo exportado: nombre y contenido. */
    public record ExcelFile(String filename, byte[] content) {
    }

    public ExcelFile export(ReportPeriod period, MonthlyReportView report) {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Styles styles = new Styles(book);
            summary(book.createSheet("Resumen"), styles, period, report);
            top(book.createSheet("Top productos"), styles, report);
            detail(book.createSheet("Detalle"), styles, report);
            book.write(out);
            return new ExcelFile(filename(period), out.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String filename(ReportPeriod period) {
        String suffix = period.month() != null ? period.month() : period.from() + "_" + period.to();
        return "informe-la-cava-" + suffix + ".xlsx";
    }

    private void summary(Sheet sheet, Styles s, ReportPeriod period, MonthlyReportView r) {
        int n = 0;
        text(sheet.createRow(n++), 0, "LA CAVA - Informe", s.header);
        Row range = sheet.createRow(n++);
        text(range, 0, "Periodo", s.bold);
        text(range, 1, period.from() + " a " + period.to(), null);
        n++;
        Row head = sheet.createRow(n++);
        text(head, 0, "Indicador", s.header);
        text(head, 1, "Valor", s.header);
        n = indicator(sheet, n, "Pedidos", r.orders(), s.integer);
        n = indicator(sheet, n, "Consumo", r.consumption(), s.money);
        n = indicator(sheet, n, "Recaudado", r.collected(), s.money);
        n = indicator(sheet, n, "Saldo por cobrar", r.receivable(), s.money);
        n++;
        Row payHead = sheet.createRow(n++);
        text(payHead, 0, "Medio de pago", s.header);
        text(payHead, 1, "Facturas", s.header);
        text(payHead, 2, "Total", s.header);
        for (MonthlyReportView.PaymentSummary p : r.paymentMethods()) {
            Row row = sheet.createRow(n++);
            text(row, 0, METHOD_LABELS.get(p.paymentMethod()), null);
            number(row, 1, p.bills(), s.integer);
            number(row, 2, p.total().doubleValue(), s.money);
        }
        widths(sheet, 24, 18, 18);
    }

    private int indicator(Sheet sheet, int rowIndex, String label, Number value, CellStyle style) {
        Row row = sheet.createRow(rowIndex);
        text(row, 0, label, null);
        number(row, 1, value instanceof BigDecimal bd ? bd.doubleValue() : value.doubleValue(), style);
        return rowIndex + 1;
    }

    private void top(Sheet sheet, Styles s, MonthlyReportView r) {
        Row head = sheet.createRow(0);
        String[] titles = {"#", "Producto", "Unidades", "Valor"};
        for (int i = 0; i < titles.length; i++) {
            text(head, i, titles[i], s.header);
        }
        int n = 1;
        for (MonthlyReportView.TopProduct p : r.topProducts()) {
            Row row = sheet.createRow(n);
            number(row, 0, n, s.integer);
            text(row, 1, p.name(), null);
            number(row, 2, p.units(), s.integer);
            number(row, 3, p.value().doubleValue(), s.money);
            n++;
        }
        widths(sheet, 6, 34, 12, 16);
    }

    private void detail(Sheet sheet, Styles s, MonthlyReportView r) {
        Row head = sheet.createRow(0);
        String[] titles = {"Factura", "Fecha", "Mesa", "Cajero", "Medio de pago", "Total"};
        for (int i = 0; i < titles.length; i++) {
            text(head, i, titles[i], s.header);
        }
        int n = 1;
        for (MonthlyReportView.BillRow b : r.bills()) {
            Row row = sheet.createRow(n++);
            text(row, 0, b.number(), null);
            text(row, 1, DATE_TIME.format(b.createdAt().atZone(businessZone)), null);
            number(row, 2, b.tableNumber(), s.integer);
            text(row, 3, b.cashierName(), null);
            text(row, 4, METHOD_LABELS.get(b.paymentMethod()), null);
            number(row, 5, b.total().doubleValue(), s.money);
        }
        widths(sheet, 18, 18, 8, 24, 16, 16);
    }

    private static void text(Row row, int column, String value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value);
        if (style != null) {
            cell.setCellStyle(style);
        }
    }

    private static void number(Row row, int column, double value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value);
        cell.setCellStyle(style);
    }

    private static void widths(Sheet sheet, int... characters) {
        for (int i = 0; i < characters.length; i++) {
            sheet.setColumnWidth(i, characters[i] * 256);
        }
    }

    private static final class Styles {
        final CellStyle header;
        final CellStyle bold;
        final CellStyle money;
        final CellStyle integer;

        Styles(XSSFWorkbook book) {
            Font font = book.createFont();
            font.setBold(true);
            header = book.createCellStyle();
            header.setFont(font);
            bold = header;
            money = book.createCellStyle();
            money.setDataFormat(book.createDataFormat().getFormat(MONEY_FORMAT));
            integer = book.createCellStyle();
            integer.setDataFormat(book.createDataFormat().getFormat("0"));
        }
    }
}
