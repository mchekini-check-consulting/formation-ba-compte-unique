import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { TauxCreditTest, tauxSaisi } from './taux-credit-test';

const URL = '/api/backend/test/taux-credit';
const PRODUIT = { tauxNominalPct: 5.5, tauxAssurancePct: 0.3 };
const ETAT = { enVigueur: PRODUIT, produit: PRODUIT, tauxDeTest: false, modifiable: true };

async function ouvrir(etat: object, statut = 200) {
  TestBed.configureTestingModule({ imports: [TauxCreditTest], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(TauxCreditTest);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  http.expectOne(URL).flush(etat, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
  await rafraichir();
  const texte = (selecteur: string) => page.querySelector(selecteur)?.textContent?.replace(/\s+/g, ' ').trim();
  const saisir = async (nominal: string, assurance: string) => {
    page.querySelector<HTMLInputElement>('[data-test="taux-nominal"]')!.value = nominal;
    page.querySelector<HTMLInputElement>('[data-test="taux-assurance"]')!.value = assurance;
    page.querySelector('[data-test="taux-credit"] form')!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  return { page, http, rafraichir, texte, saisir };
}

// CU-355 : taux du crédit de test sur /test/parametres.
describe('Taux du crédit de test', () => {
  it('affiche les taux du produit, fixe des taux de test puis revient aux taux du produit', async () => {
    const { page, http, rafraichir, texte, saisir } = await ouvrir(ETAT);
    expect(texte('[data-test="taux-credit-en-vigueur"]')).toBe('En vigueur : taux nominal 5,50 %, assurance emprunteur 0,30 % par an, taux du produit.');
    expect(texte('[data-test="taux-credit"]')).toContain('valeurs provisoires');
    expect(page.querySelector('[data-test="taux-du-produit"]')).toBeNull();

    await saisir('7,25', '0');
    const appel = http.expectOne(URL);
    expect([appel.request.method, appel.request.body]).toEqual(['PUT', { tauxNominalPct: 7.25, tauxAssurancePct: 0 }]);
    appel.flush({ ...ETAT, enVigueur: { tauxNominalPct: 7.25, tauxAssurancePct: 0 }, tauxDeTest: true });
    await rafraichir();
    expect(texte('[data-test="taux-credit-en-vigueur"]')).toContain('7,25 %');
    expect(texte('[data-test="taux-credit-en-vigueur"]')).toContain('taux de test');
    expect(texte('[data-test="succes-taux-credit"]')).toContain('noté dans le journal');

    page.querySelector<HTMLElement>('[data-test="taux-du-produit"]')!.click();
    await rafraichir();
    const retour = http.expectOne(`${URL}/taux-du-produit`);
    expect(retour.request.method).toBe('POST');
    retour.flush(ETAT);
    await rafraichir();
    expect(texte('[data-test="succes-taux-credit"]')).toBe('Taux du produit rétablis.');
    http.verify();
  });

  it('refuse une saisie invalide sans appeler le serveur', async () => {
    const { http, texte, saisir } = await ouvrir(ETAT);
    await saisir('abc', '0,3');
    expect(texte('[data-test="erreur-taux-credit"]')).toContain('entre 0 et 100 %');
    await saisir('5,5', '');
    expect(texte('[data-test="erreur-taux-credit"]')).toContain('entre 0 et 100 %');
    http.verify();
  });

  it('affiche le refus du serveur et une page indisponible', async () => {
    const { http, rafraichir, texte, saisir } = await ouvrir(ETAT);
    await saisir('5', '1');
    http.expectOne(URL).flush({ message: 'Les taux du crédit ne peuvent pas être modifiés dans cet environnement.' }, { status: 403, statusText: 'Refus' });
    await rafraichir();
    expect(texte('[data-test="erreur-taux-credit"]')).toContain('ne peuvent pas être modifiés');
    TestBed.resetTestingModule();
    const indisponible = await ouvrir({}, 404);
    expect(indisponible.texte('[data-test="erreur-taux-credit"]')).toContain('indisponible');
  });

  it('lit un taux saisi', () => {
    expect(tauxSaisi('5,5')).toBe(5.5);
    expect(tauxSaisi(' 0 ')).toBe(0);
    expect(tauxSaisi('100')).toBe(100);
    expect(tauxSaisi('100,01')).toBeNull();
    expect(tauxSaisi('5,555')).toBeNull();
    expect(tauxSaisi('-1')).toBeNull();
  });
});
