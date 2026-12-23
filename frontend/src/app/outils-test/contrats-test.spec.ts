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

  it('CU-529 : taux enregistrés avec un contrat, « Non renseigné » jamais 0 ; contrat sans taux', async () => {
    const { http, page, rafraichir } = await ouvrirPage();
    const lire = async (numero: string) => {
      page.querySelector<HTMLInputElement>('[data-test="numero"]')!.value = numero;
      page.querySelector('[data-test="taux"]')!.dispatchEvent(new Event('submit', { cancelable: true }));
      await rafraichir();
    };
    await lire('  ');
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('Saisissez le numéro');
    await lire(' AV-20288744 ');
    const appel = http.expectOne((r) => r.url === '/api/backend/test/tarifs/contrat');
    expect([appel.request.params.get('numero'), appel.request.withCredentials]).toEqual(['AV-20288744', false]);
    const commun = { version: 'AV-2026-11-25', dateEffet: '2026-11-28', origine: 'REPRISE' };
    appel.flush([{ type: 'UNITES_DE_COMPTE', tauxPct: 0.65, ...commun }, { type: 'FONDS_EUROS', tauxPct: null, ...commun, origine: 'SOUSCRIPTION' }]);
    await rafraichir();
    const lignes = [...page.querySelectorAll('[data-test="taux-contrat"] tbody tr')].map((l) => [...l.querySelectorAll('td')].map((c) => c.textContent?.replace(/\s/g, ' ')));
    expect(lignes).toEqual([
      ['Unités de compte', '0,65 %', 'AV-2026-11-25', '28/11/2026', 'Reprise'],
      ['Fonds en euros', 'Non renseigné', 'AV-2026-11-25', '28/11/2026', 'Souscription'],
    ]);
    await lire('AV-TEST-R01');
    http.expectOne((r) => r.url === '/api/backend/test/tarifs/contrat').flush({ message: 'Aucun taux' }, { status: 404, statusText: 'Not Found' });
    await rafraichir();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('Aucun taux');
    expect(page.querySelector('[data-test="taux-contrat"]')).toBeNull();
  });

  it('CU-529 : reprise relancée, contrats repris puis aucun ; indisponible', async () => {
    const { http, page, rafraichir } = await ouvrirPage();
    const reprendre = async (corps: object, statut = 200) => {
      page.querySelector<HTMLButtonElement>('[data-test="reprise"]')!.click();
      http.expectOne('/api/backend/test/gestion/reprise-taux').flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Erreur' });
      await rafraichir();
    };
    await reprendre({ repris: ['AV-1', 'PER-1'], dejaRenseignes: 2 });
    expect(page.querySelector('.succes')?.textContent).toContain('Contrats repris : AV-1, PER-1. Déjà renseignés : 2.');
    await reprendre({ repris: [], dejaRenseignes: 4 });
    expect(page.querySelector('.succes')?.textContent).toContain('Contrats repris : aucun. Déjà renseignés : 4.');
    await reprendre({}, 500);
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('Reprise impossible');
  });

  it('CU-343 : marquer un bénéficiaire comme accepté puis annuler ; aucune personne ; refus', async () => {
    const { http, page, rafraichir } = await ouvrirPage();
    const CLAUSES = '/api/backend/test/clauses-deces';
    const lire = async (numero: string) => {
      page.querySelector<HTMLInputElement>('[data-test="contrat-clause"]')!.value = numero;
      page.querySelector('[data-test="clause"]')!.dispatchEvent(new Event('submit', { cancelable: true }));
      await rafraichir();
    };
    const liste = () => page.querySelector('[data-test="acceptations"]')?.textContent;
    await lire(' ');
    expect(page.textContent).toContain('Saisissez le numéro du contrat.');
    await lire(' AV-1 ');
    http.expectOne(`${CLAUSES}?contrat=AV-1`).flush([{ rang: 1, quotePartPct: 100, accepte: false }]);
    await rafraichir();
    expect(liste()).toContain('Bénéficiaire 1 (100 %) : n’a pas accepté');
    for (const accepte of [true, false]) {
      page.querySelector<HTMLButtonElement>('[data-test="acceptation-1"]')!.click();
      const envoi = http.expectOne(CLAUSES);
      expect(envoi.request.method).toBe('PUT');
      expect(envoi.request.body).toEqual({ numeroContrat: 'AV-1', rang: 1, accepte });
      envoi.flush([{ rang: 1, quotePartPct: 100, accepte }]);
      await rafraichir();
      expect(liste()).toContain(accepte ? 'Annuler l’acceptation' : 'Marquer comme accepté');
    }
    await lire('PER-1');
    http.expectOne(`${CLAUSES}?contrat=PER-1`).flush([]);
    await rafraichir();
    expect(liste()).toContain('Aucune personne nommée');
    await lire('X');
    http.expectOne(`${CLAUSES}?contrat=X`).flush({ message: 'Contrat inconnu' }, { status: 404, statusText: 'Refus' });
    await rafraichir();
    expect(page.textContent).toContain('Contrat inconnu');
    expect(liste()).toBeUndefined();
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
