import { Component, computed, input } from '@angular/core';
import { PORTION_PLURAL_LABELS } from '../menu/control-unit';
import { PortionKind } from '../menu/product.model';
import { portionFigures } from './inventory.model';

/** Lo mínimo que necesita de un producto o fila de inventario (Product e InventoryRow lo cumplen). */
export interface PortionSource {
  readonly available: number;
  readonly portionKind?: PortionKind | null;
  readonly portionsPerPresentation?: number | null;
  readonly purchasePresentation?: string | null;
  readonly presentationsAvailable?: number | null;
  readonly looseQuantity?: number | null;
}

/**
 * Cuatro magnitudes distintas de un producto por porciones/shots (P8): presentación de compra, porciones o shots
 * por presentación, presentaciones equivalentes disponibles (+ sueltas) y porciones o shots disponibles.
 * Sin costos. No pinta nada para productos que se controlan por unidades.
 */
@Component({
  selector: 'app-portion-figures',
  templateUrl: './portion-figures.html',
  styleUrl: './portion-figures.scss',
})
export class PortionFigures {
  readonly source = input.required<PortionSource>();

  protected readonly figures = computed(() => portionFigures(this.source()));
  /** «Porciones» o «Shots» según el tipo. */
  protected readonly plural = computed(() => {
    const kind = this.figures()?.kind;
    return kind ? PORTION_PLURAL_LABELS[kind] : '';
  });
}
