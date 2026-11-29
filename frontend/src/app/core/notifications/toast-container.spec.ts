import { TestBed } from '@angular/core/testing';
import { ToastContainer } from './toast-container';
import { ToastService } from './toast.service';

describe('ToastContainer (LCV-HU-28)', () => {
  it('CA1 a toast with an action shows the full message as a button; touching it dismisses it and runs the action', () => {
    const fixture = TestBed.createComponent(ToastContainer);
    const toasts = TestBed.inject(ToastService);
    const open = vi.fn();
    toasts.show('Nuevo pedido #41 · Mesa 3', 'info', 0, open);
    toasts.show('Producto guardado.', 'success', 0);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('[data-testid="toast-open"]')).toHaveLength(1);

    el.querySelector<HTMLButtonElement>('[data-testid="toast-open"]')!.click();
    fixture.detectChanges();

    expect(open).toHaveBeenCalledOnce();
    expect(toasts.toasts().map((t) => t.message)).toEqual(['Producto guardado.']);
  });
});
