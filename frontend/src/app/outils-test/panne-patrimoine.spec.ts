import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { PannePatrimoine } from './panne-patrimoine';

const URL = '/api/backend/test/panne-patrimoine';

describe('Outil de recette : source indisponible dans Mon patrimoine (CU-354)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PannePatrimoine],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lit les sources de la cliente, rend les placements indisponibles puis les rétablit', () => {
    const fixture = TestBed.createComponent(PannePatrimoine);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const champ = page.querySelector('input') as HTMLInputElement;
    champ.value = '12345678';
    champ.dispatchEvent(new Event('input'));
    (page.querySelector('form button, button') as HTMLButtonElement).click();
    fixture.detectChanges();
    http.expectOne((r) => r.url === URL && r.params.get('identifiant') === '12345678').flush({ sources: [] });
    fixture.detectChanges();

    expect(page.querySelector('[data-test="sources"]')!.textContent).toContain('Placements : disponible');

    (page.querySelector('[data-test="source-PLACEMENTS"]') as HTMLButtonElement).click();
    const choix = http.expectOne((r) => r.url === URL && r.method === 'PUT');
    expect(choix.request.body).toEqual({ identifiant: '12345678', source: 'PLACEMENTS', enPanne: true });
    choix.flush({ sources: ['PLACEMENTS'] });
    fixture.detectChanges();

    expect(page.querySelector('[data-test="sources"]')!.textContent).toContain('Placements : indisponible');
    expect(page.querySelector('[role="status"]')!.textContent).toBe('Placements : source indisponible.');

    (page.querySelector('[data-test="source-PLACEMENTS"]') as HTMLButtonElement).click();
    expect(http.expectOne((r) => r.method === 'PUT').request.body.enPanne).toBe(false);
  });

  it('cliente inconnue : message du serveur', () => {
    const fixture = TestBed.createComponent(PannePatrimoine);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const champ = page.querySelector('input') as HTMLInputElement;
    champ.value = '00000000';
    champ.dispatchEvent(new Event('input'));
    (page.querySelector('form button, button') as HTMLButtonElement).click();
    http.expectOne((r) => r.url === URL).flush({ message: 'Aucune cliente' }, { status: 404, statusText: 'Not Found' });
    fixture.detectChanges();

    expect(page.querySelector('[role="alert"]')).not.toBeNull();
  });
});
