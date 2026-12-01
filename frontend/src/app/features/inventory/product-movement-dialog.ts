import { CdkTrapFocus } from '@angular/cdk/a11y';
import { Component, input, output } from '@angular/core';

/** Tipo de movimiento que el administrador elige para un producto. */
export type ProductMovementKind = 'entry' | 'output' | 'adjustment';

/**
 * "Movimiento" de una fila de productos: pregunta si es entrada, salida o ajuste. El formulario elegido
 * (entrada con vencimiento real, salida FEFO con motivo o ajuste por conteo) se abre con el producto ya elegido.
 */
@Component({
  selector: 'app-product-movement-dialog',
  imports: [CdkTrapFocus],
  templateUrl: './product-movement-dialog.html',
  styleUrl: './product-movement-dialog.scss',
  host: { '(document:keydown.escape)': 'closed.emit()' },
})
export class ProductMovementDialog {
  /** Producto de la fila "Movimiento"; sin él (botón «Registrar movimiento») el formulario trae su propio selector. */
  readonly productName = input<string | null>(null);
  readonly chosen = output<ProductMovementKind>();
  readonly closed = output<void>();
}
