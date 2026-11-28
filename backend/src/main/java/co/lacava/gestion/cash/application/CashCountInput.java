package co.lacava.gestion.cash.application;

/** Cantidad contada de una denominación recibida desde la API. */
public record CashCountInput(int denomination, int quantity) {
}
