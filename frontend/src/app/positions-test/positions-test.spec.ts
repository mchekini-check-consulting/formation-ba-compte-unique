import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ContratRegistre, MouvementRegistre, PositionContrat } from './positions';
import { PositionsTest } from './positions-test';

const URL = '/api/backend/test/positions';
const POSITION: PositionContrat = {
  support: 'QZ0000000017', nombreParts: 160, prixMoyen: 25.63, montantInvesti: 4100, valeurLiquidative: 27.1, valorisation: 4336,
};
const FONDS: PositionContrat = {
  support: 'FONDS_EUROS', nombreParts: null, prixMoyen: null, montantInvesti: 500, valeurLiquidative: null, valorisation: 500,
};
const SANS_VL: PositionContrat = { ...POSITION, support: 'QZ0000000099', valeurLiquidative: null, valorisation: null };
const MOUVEMENT: MouvementRegistre = {
  id: 'm1', dateValeur: '2026-12-01', support: 'QZ0000000017', type: 'VERSEMENT', sens: 'ACHAT', nombreParts: 160,
  valeurLiquidative: 25.625, montant: 4100, mouvementAnnule: null, annule: false, evenementOrigine: 'e1', dateMetier: '2026-12-02',
};
const CONTRAT: ContratRegistre = {
  numeroContrat: 'AV-TEST-0001',
  positions: [POSITION, FONDS, SANS_VL],
  primesNettes: 32000,
  mouvements: [
    MOUVEMENT,
    { ...MOUVEMENT, id: 'm2', annule: true, type: 'REPRISE_TEST', evenementOrigine: null },
    { ...MOUVEMENT, id: 'm3', type: 'ANNULATION', sens: 'VENTE', mouvementAnnule: 'm2', evenementOrigine: null },
    { ...MOUVEMENT, id: 'm4', support: 'FONDS_EUROS', nombreParts: null, valeurLiquidative: null, evenementOrigine: null },
  ],
  instantane: { dateMetier: '2026-12-02', calculeLe: '2026-12-02T02:00:00+01:00', positions: [POSITION, FONDS] },
};

async function page() {
  TestBed.configureTestingModule({
    imports: [PositionsTest],
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
  const fixture = TestBed.createComponent(PositionsTest);
  const http = TestBed.inject(HttpTestingController);
  http.expectOne(URL).flush({
    contrats: ['AV-TEST-0001'],
    purges: [{ purgeLe: '2026-12-01T10:00:00+01:00', contrats: 'AV-TEST-0009', mouvements: 3 }],
  });
  await fixture.whenStable();
  return { fixture, http, ecran: fixture.nativeElement as HTMLElement };
}

async function pageAvec(contrat: ContratRegistre) {
  const p = await page();
  const champ = p.ecran.querySelector<HTMLInputElement>('#contrat')!;
  champ.value = ' AV-TEST-0001 ';
  champ.dispatchEvent(new Event('change'));
  p.ecran.querySelector<HTMLFormElement>('[data-test="choix"]')!.dispatchEvent(new Event('submit'));
  const lecture = p.http.expectOne((r) => r.url === `${URL}/contrat`);
  expect(lecture.request.params.get('contrat')).toBe('AV-TEST-0001');
  lecture.flush(contrat);
  await p.fixture.whenStable();
  return p;
}

describe('PositionsTest (CU-378)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('affiche positions, prix moyen, primes nettes, instantané, mouvements et purges', async () => {
    const { ecran } = await pageAvec(CONTRAT);
    const positions = ecran.querySelectorAll('[data-test="positions"] tr');
    expect(positions[0].textContent).toContain('25,63 €');
    expect(positions[0].textContent).toContain('4 336,00 €');
    expect(positions[1].textContent).toContain('FONDS_EUROS');
    expect(positions[2].textContent).toContain('—');
    expect(ecran.querySelector('[data-test="primes"]')!.textContent).toContain('32 000,00 €');
    expect(ecran.querySelector('[data-test="instantane"]')!.textContent).toContain('160 parts au prix moyen de 25,63 €');
    const mouvements = ecran.querySelectorAll('[data-test="mouvements"] tr');
    expect(mouvements[0].textContent).toContain('Ordre exécuté');
    expect(mouvements[1].textContent).toContain('Reprise de test (annulé)');
    expect(mouvements[2].textContent).toContain('Annule un mouvement');
    expect(mouvements[3].textContent).toContain('Correction');
    expect(ecran.querySelectorAll('[data-test="correction"]')).toHaveLength(2);
    expect(ecran.querySelector('[data-test="purges"]')!.textContent).toContain('3 mouvement(s)');
  });

  it('« Recalculer depuis les mouvements » compare à l’instantané : identique, différent, ou sans instantané', async () => {
    const { fixture, http, ecran } = await pageAvec({ ...CONTRAT, instantane: { ...CONTRAT.instantane!, positions: [] } });
    const bouton = ecran.querySelector<HTMLButtonElement>('[data-test="recalculer"]')!;
    const recalcul = { dateInstantane: '2026-12-02', identique: true, mouvementsDepuis: true, recalcul: [POSITION], instantane: [POSITION] };
    bouton.click();
    http.expectOne((r) => r.url === `${URL}/recalcul`).flush(recalcul);
    await fixture.whenStable();
    expect(ecran.querySelector('[data-test="comparaison"]')!.textContent).toContain('Identique');
    expect(ecran.querySelector('[data-test="comparaison"]')!.textContent).toContain('depuis cet instantané');
    bouton.click();
    http.expectOne((r) => r.url === `${URL}/recalcul`).flush({ ...recalcul, identique: false, mouvementsDepuis: false });
    await fixture.whenStable();
    expect(ecran.querySelector('[data-test="comparaison"]')!.textContent).toContain('Différent');
    bouton.click();
    http.expectOne((r) => r.url === `${URL}/recalcul`).flush({ message: 'Aucun instantané calculé pour le moment.' }, { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();
    expect(ecran.querySelector('[role="alert"]')!.textContent).toContain('Aucun instantané');
  });

  it('corrige un mouvement par annulation et nouveau mouvement ; saisie invalide et refus affichés', async () => {
    const { fixture, http, ecran } = await pageAvec(CONTRAT);
    const formulaire = ecran.querySelector<HTMLFormElement>('[data-test="correction"]')!;
    const champ = formulaire.querySelector('input')!;
    champ.value = 'zéro';
    formulaire.dispatchEvent(new Event('submit'));
    await fixture.whenStable();
    expect(ecran.querySelector('[role="alert"]')!.textContent).toContain('Quantité invalide');

    champ.value = '150,5';
    formulaire.dispatchEvent(new Event('submit'));
    const envoi = http.expectOne(`${URL}/mouvements/m1/correction`);
    expect(envoi.request.body).toEqual({ quantite: 150.5 });
    envoi.flush({ ...CONTRAT, positions: [], mouvements: [MOUVEMENT], instantane: null });
    await fixture.whenStable();
    expect(ecran.querySelector('[role="status"]')!.textContent).toContain('annulation');
    expect(ecran.textContent).toContain('Aucune position');
    expect(ecran.textContent).toContain('Aucun instantané');

    const suivant = ecran.querySelector<HTMLFormElement>('[data-test="correction"]')!;
    suivant.querySelector('input')!.value = '1';
    suivant.dispatchEvent(new Event('submit'));
    http.expectOne(`${URL}/mouvements/m1/correction`).flush({ message: 'Déjà annulé.' }, { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();
    expect(ecran.querySelector('[role="alert"]')!.textContent).toContain('Déjà annulé');
  });

  it('contrat vide refusé, contrat sans mouvement, lecture impossible', async () => {
    const { fixture, http, ecran } = await page();
    const formulaire = ecran.querySelector<HTMLFormElement>('[data-test="choix"]')!;
    formulaire.dispatchEvent(new Event('submit'));
    await fixture.whenStable();
    expect(ecran.querySelector('[role="alert"]')!.textContent).toContain('Indiquez un numéro');
    const champ = ecran.querySelector<HTMLInputElement>('#contrat')!;
    champ.value = 'X';
    champ.dispatchEvent(new Event('change'));
    formulaire.dispatchEvent(new Event('submit'));
    http.expectOne((r) => r.url === `${URL}/contrat`).error(new ProgressEvent('error'));
    await fixture.whenStable();
    expect(ecran.querySelector('[role="alert"]')!.textContent).toContain('n’a pas pu être lu');
    formulaire.dispatchEvent(new Event('submit'));
    http.expectOne((r) => r.url === `${URL}/contrat`).flush({ ...CONTRAT, mouvements: [] });
    await fixture.whenStable();
    expect(ecran.textContent).toContain('Aucun mouvement');
  });

  it('en preprod et prod (404) : page indisponible', async () => {
    TestBed.configureTestingModule({
      imports: [PositionsTest],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(PositionsTest);
    TestBed.inject(HttpTestingController).expectOne(URL).flush(null, { status: 404, statusText: 'Not Found' });
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('indisponible');
  });
});
