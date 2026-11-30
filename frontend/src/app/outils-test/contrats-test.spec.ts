import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ContratsTest } from './contrats-test';

const URL = '/api/backend/test/gestion/contrats';

async function ouvrirPage() {
  TestBed.configureTestingModule({
    imports: [ContratsTest],
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
  const fixture = TestBed.createComponent(ContratsTest);
  fixture.detectChanges();
  await fixture.whenStable();
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  return { http: TestBed.inject(HttpTestingController), page, rafraichir };
}

describe('ContratsTest (/test/contrats)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('crée un contrat de test pour la cliente dont l’identifiant est saisi, sans session', async () => {
    const { http, page, rafraichir } = await ouvrirPage();
    page.querySelector<HTMLInputElement>('[data-test="identifiant"]')!.value = ' 29559120 ';
    page.querySelector<HTMLButtonElement>('[data-test="creer-AV"]')!.click();
    const creation = http.expectOne(URL);
    expect(creation.request.body).toEqual({ identifiant: '29559120', produit: 'AV' });
    expect(creation.request.withCredentials).toBe(false);
    creation.flush({ numeroContrat: 'AV-TEST-1' });
    await rafraichir();
    expect(page.querySelector('.succes')?.textContent).toContain('AV-TEST-1');
  });

  it('identifiant vide sans appel ; refus du backend', async () => {
    const { http, page, rafraichir } = await ouvrirPage();
    page.querySelector<HTMLButtonElement>('[data-test="creer-PER"]')!.click();
    await rafraichir();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('Saisissez l’identifiant');
    page.querySelector<HTMLInputElement>('[data-test="identifiant"]')!.value = '1';
    page.querySelector<HTMLButtonElement>('[data-test="creer-PER"]')!.click();
    http.expectOne(URL).flush({ message: 'Aucune cliente' }, { status: 404, statusText: 'Not Found' });
    await rafraichir();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('Aucune cliente');
  });
});
