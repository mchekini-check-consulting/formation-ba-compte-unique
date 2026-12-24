import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { BaremesCreditTest, LigneBareme } from './baremes-credit-test';

const URL = '/api/backend/test/baremes-credit';
const USURE: LigneBareme = {
  type: 'USURE_IMMO_20_ANS_ET_PLUS', libelle: 'Taux d’usure immobilier, 20 ans et plus', enEuros: false, decimales: 2, valeur: 5.4,
  dateDebut: '2026-10-01', dateFin: '2026-12-31', source: 'Banque de France', deTest: false, retiree: false, enVigueur: true,
};
const DOSSIER: LigneBareme = { ...USURE, type: 'FRAIS_DOSSIER_IMMO', libelle: 'Frais de dossier immobilier', enEuros: true, valeur: 1000, dateFin: null, source: 'Valeur provisoire' };
const TEST: LigneBareme = { ...USURE, valeur: 6, source: 'Valeur de test', deTest: true };

async function ouvrir(lignes: LigneBareme[], statut = 200) {
  TestBed.configureTestingModule({ imports: [BaremesCreditTest], providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(BaremesCreditTest);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  http.expectOne(URL).flush(statut === 200 ? lignes : null, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
  await rafraichir();
  const texte = (s: string) => page.querySelector(s)?.textContent?.replace(/\s+/g, ' ').trim();
  const ajouter = async (valeur: string, debut: string, fin: string) => {
    page.querySelector<HTMLInputElement>('[data-test="bareme-valeur"]')!.value = valeur;
    page.querySelector<HTMLInputElement>('[data-test="bareme-debut"]')!.value = debut;
    page.querySelector<HTMLInputElement>('[data-test="bareme-fin"]')!.value = fin;
    page.querySelector('form')!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  return { page, http, rafraichir, texte, ajouter };
}

// CU-584 : barèmes de crédit datés sur /test/parametres.
describe('Barèmes de crédit de test', () => {
  it('affiche chaque valeur avec sa période et sa source, en % ou en €', async () => {
    const { page, texte } = await ouvrir([USURE, DOSSIER]);
    expect(texte('tbody tr:nth-child(1)')).toBe('Taux d’usure immobilier, 20 ans et plus5,40 %01/10/202631/12/2026 Banque de France En vigueur');
    expect(texte('tbody tr:nth-child(2)')).toContain('1 000,00 €01/10/2026Sans fin');
    expect(page.querySelectorAll('option')).toHaveLength(2);
    expect(page.querySelector('[data-test="baremes-officiels"]')).toBeNull();
  });

  it('ajoute une valeur de test datée, la signale « valeur de test », puis revient aux valeurs officielles', async () => {
    const { http, rafraichir, texte, ajouter, page } = await ouvrir([USURE]);
    await ajouter('6', '2026-12-01', '2027-03-31');
    const ajout = http.expectOne(URL);
    expect([ajout.request.method, ajout.request.body]).toEqual(['POST', { type: USURE.type, valeur: 6, dateDebut: '2026-12-01', dateFin: '2027-03-31' }]);
    ajout.flush(TEST);
    http.expectOne(URL).flush([TEST, { ...USURE, enVigueur: false }]);
    await rafraichir();
    expect(texte('tbody tr:nth-child(1) .etiquette')).toBe('valeur de test');
    expect(texte('tbody tr:nth-child(2) td:last-child')).toBe('—');
    expect(texte('[data-test="succes-baremes"]')).toContain('noté dans le journal');

    page.querySelector<HTMLElement>('[data-test="baremes-officiels"]')!.click();
    http.expectOne(`${URL}/valeurs-officielles`).flush([]);
    http.expectOne(URL).flush([{ ...TEST, retiree: true, enVigueur: false }, USURE]);
    await rafraichir();
    expect(texte('tbody tr:nth-child(1) td:last-child')).toBe('Retirée');
    expect(page.querySelector('[data-test="baremes-officiels"]')).toBeNull();
  });

  it('date de fin ou valeur absente : aucun appel ; refus du serveur et page absente affichés', async () => {
    const { http, rafraichir, texte, ajouter } = await ouvrir([USURE]);
    await ajouter('6', '2026-12-01', '');
    await ajouter('abc', '2026-12-01', '2027-03-31');
    http.expectNone(URL);
    expect(texte('[data-test="erreur-baremes"]')).toContain('la date de fin');
    await ajouter('6', '2027-12-01', '2027-03-31');
    http.expectOne(URL).flush({ message: 'Période refusée' }, { status: 400, statusText: 'Refus' });
    await rafraichir();
    expect(texte('[data-test="erreur-baremes"]')).toBe('Période refusée');
  });

  it('preprod et prod : aucune liste ni formulaire', async () => {
    const { page, texte } = await ouvrir([], 404);
    expect(texte('[data-test="erreur-baremes"]')).toContain('indisponible dans cet environnement');
    expect(page.querySelector('form')).toBeNull();
  });
});
