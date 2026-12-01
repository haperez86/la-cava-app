package co.lacava.gestion.cash.application;

/**
 * Puerto de lectura de las cuentas abiertas. Lo implementa {@code orders} sobre la misma consulta que alimenta la
 * ocupación de mesas (una sola fuente de verdad), así {@code cash} no depende de {@code orders} ni de {@code billing}.
 */
public interface OpenAccountsQuery {

    OpenAccountsSummary summarize();
}
