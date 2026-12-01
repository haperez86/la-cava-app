/** Cabecera opcional del backend para no duplicar pedidos ni cobros ante reintentos (Estabilización Fase 1, S7). */
export const IDEMPOTENCY_HEADER = 'Idempotency-Key';

/**
 * Clave de idempotencia de un envío: una `crypto.randomUUID()` por intento. Si el mismo envío se reintenta tras un
 * error (red, timeout), con el mismo contenido, se reutiliza; se regenera tras un éxito o si el contenido cambió.
 */
export class IdempotencyKeys {
  #key: string | null = null;
  #signature = '';

  /** Clave para enviar `body`: la vigente si el contenido es el mismo; si no, una nueva. */
  keyFor(body: unknown): string {
    const signature = JSON.stringify(body);
    if (this.#key === null || signature !== this.#signature) {
      this.#key = crypto.randomUUID();
      this.#signature = signature;
    }
    return this.#key;
  }

  /** El envío tuvo éxito: el próximo es una operación nueva. */
  reset(): void {
    this.#key = null;
  }
}
