import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { TauxUsureTest } from './taux-usure-test';

const URL = '/api/backend/test/taux-usure';
const OFFICIEL = { tauxPct: 8, tauxOfficielPct: 8, tauxDeTest: false, modifiable: true };

async function ouvrir(etat: object, statut = 200) {
  TestBed.configureTestingModule({ imports: [TauxUsureTest], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(TauxUsureTest);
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
  const saisir = async (valeur: string) => {
    page.querySelector<HTMLInputElement>('[data-test="taux-test"]')!.value = valeur;
    page.querySelector('[data-test="taux-usure"] form')!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  return { page, http, rafraichir, texte, saisir };
}

// CU-374 : taux d'usure de test sur /test/parametres.
describe('Taux d’usure de test', () => {
  it('affiche le taux officiel provisoire, fixe un taux de test puis revient au taux officiel', async () => {
    const { page, http, rafraichir, texte, saisir } = await ouvrir(OFFICIEL);
    expect(texte('[data-test="taux-en-vigueur"]')).toBe('Taux en vigueur : 8,00 %, taux officiel.');
    expect(texte('[data-test="taux-usure"]')).toContain('valeur provisoire');
    expect(page.querySelector('[data-test="usure-officielle"]')).toBeNull();

    await saisir('21,5');
    const appel = http.expectOne(URL);
    expect([appel.request.method, appel.request.body]).toEqual(['PUT', { tauxPct: 21.5 }]);
    appel.flush({ ...OFFICIEL, tauxPct: 21.5, tauxDeTest: true });
    await rafraichir();
    expect(texte('[data-test="taux-en-vigueur"]')).toBe('Taux en vigueur : 21,50 %, taux de test.');
    expect(texte('[data-test="succes-usure"]')).toContain('21,50 %');

    page.querySelector<HTMLElement>('[data-test="usure-officielle"]')!.click();
    await rafraichir();
    const retour = http.expectOne(`${URL}/taux-officiel`);
    expect(retour.request.method).toBe('POST');
    retour.flush(OFFICIEL);
    await rafraichir();
    expect(texte('[data-test="taux-en-vigueur"]')).toBe('Taux en vigueur : 8,00 %, taux officiel.');
    expect(texte('[data-test="succes-usure"]')).toBe('Taux d’usure officiel rétabli.');
    http.verify();
  });

  it('refuse une saisie invalide sans appeler le serveur', async () => {
    const { http, texte, saisir } = await ouvrir(OFFICIEL);
    for (const saisie of ['abc', '0', '100,01', '8,123']) {
      await saisir(saisie);
      expect(texte('[data-test="erreur-usure"]')).toContain('entre 0,01 et 100 %');
    }
    http.verify();
  });

  it('affiche le refus du serveur', async () => {
    const { http, rafraichir, texte, saisir } = await ouvrir(OFFICIEL);
    await saisir('12');
    http.expectOne(URL).flush({ message: 'Le taux d\'usure ne peut pas être modifié dans cet environnement.' }, { status: 403, statusText: 'Refus' });
    await rafraichir();
    expect(texte('[data-test="erreur-usure"]')).toContain('ne peut pas être modifié');
  });

  it('en preprod et prod : taux officiel affiché, sans champ de saisie', async () => {
    const { page, texte } = await ouvrir({ ...OFFICIEL, modifiable: false });
    expect(page.querySelector('[data-test="taux-test"]')).toBeNull();
    expect(texte('[data-test="usure-fixe"]')).toContain('ne peut pas être modifié dans cet environnement');
  });

  it('page indisponible', async () => {
    const { texte } = await ouvrir({}, 404);
    expect(texte('[data-test="erreur-usure"]')).toContain('indisponible');
  });
});
