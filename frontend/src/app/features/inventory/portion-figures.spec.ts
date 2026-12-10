import { ComponentFixture, TestBed } from '@angular/core/testing';
import { portionFigures } from './inventory.model';
import { PortionFigures, PortionSource } from './portion-figures';

describe('PortionFigures', () => {
  let fixture: ComponentFixture<PortionFigures>;
  let root: HTMLElement;

  async function render(source: PortionSource): Promise<void> {
    TestBed.configureTestingModule({ imports: [PortionFigures] });
    fixture = TestBed.createComponent(PortionFigures);
    fixture.componentRef.setInput('source', source);
    await fixture.whenStable();
    root = fixture.nativeElement as HTMLElement;
  }

  const text = (testid: string) => root.querySelector(`[data-testid="${testid}"]`)?.textContent?.replace(/\s+/g, ' ').trim();

  it('P8 shows the four distinct magnitudes for a portion product', async () => {
    await render({
      available: 70,
      portionKind: 'PORTION',
      portionsPerPresentation: 32,
      purchasePresentation: '500 gr',
      presentationsAvailable: 2,
      looseQuantity: 6,
    });
    expect(text('figure-presentation')).toBe('500 gr');
    expect(text('figure-ratio')).toBe('32');
    expect(text('figure-presentations')).toBe('2 + 6 sueltas');
    expect(text('figure-available')).toBe('70');
    const labels = Array.from(root.querySelectorAll('dt')).map((dt) => dt.textContent?.trim());
    expect(labels).toEqual([
      'Presentación de compra',
      'Porciones por presentación',
      'Presentaciones disponibles',
      'Porciones disponibles',
    ]);
  });

  it('P8 uses «Shots» labels for a shot product and derives presentations from the balance when the API omits them', async () => {
    await render({ available: 60, portionKind: 'SHOT', portionsPerPresentation: 25, purchasePresentation: 'Botella 750 ml' });
    const labels = Array.from(root.querySelectorAll('dt')).map((dt) => dt.textContent?.trim());
    expect(labels).toContain('Shots por presentación');
    expect(labels).toContain('Shots disponibles');
    expect(text('figure-presentations')).toBe('2 + 10 sueltas');
  });

  it('P8 a product without portions renders nothing (listing unchanged)', async () => {
    await render({ available: 12, portionKind: null, portionsPerPresentation: null });
    expect(root.querySelector('[data-testid="portion-figures"]')).toBeNull();
    expect(portionFigures({ available: 12 })).toBeNull();
  });

  it('P8 shows no cost per portion or shot anywhere', async () => {
    await render({ available: 70, portionKind: 'PORTION', portionsPerPresentation: 32, purchasePresentation: '500 gr' });
    expect(root.textContent?.toLowerCase()).not.toMatch(/costo|cop|\$/);
  });

  it('P8 falls back to «Sin presentación definida» when there is no purchase presentation text', async () => {
    await render({ available: 5, portionKind: 'PORTION', portionsPerPresentation: 4 });
    expect(text('figure-presentation')).toBe('Sin presentación definida');
  });
});
