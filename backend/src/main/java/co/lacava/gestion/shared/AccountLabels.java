package co.lacava.gestion.shared;

/**
 * Texto de una cuenta en pantallas, tirilla e informes (HU-38, HU-39): "Mesa N" en mesas fijas y
 * "Nombre · Ticket N" en cuentas de cliente. Una sola forma para el dominio y las consultas nativas.
 */
public final class AccountLabels {

    private AccountLabels() {
    }

    /** {@code tab} es true en cuentas de cliente; {@code number} es null en ellas. */
    public static String of(boolean tab, Integer number, String customerName, Long ticketNumber) {
        return tab ? customerName + " · Ticket " + ticketNumber : "Mesa " + (number == null ? 0 : number);
    }
}
