import { routes } from './app.routes';

describe('routes (LCV-HU-40)', () => {
  it('CA3 the browser tab of the accounts route says "Cuentas · La Cava"', () => {
    const shell = routes.find((r) => r.children);
    const accounts = shell?.children?.find((r) => r.path === 'mesas');

    expect(accounts?.title).toBe('Cuentas · La Cava');
  });
});
