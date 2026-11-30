import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { EtatExecution, ScenarioSociete, jourSeul, montantEnEuros, nombreDeParts } from './execution';
import { ExecutionTest } from './execution-test';

const URL = '/api/backend/test/execution';
const NOMINAL: ScenarioSociete = { reponse: 'ACCEPTATION', codeIsin: null };
const ETAT: EtatExecution = {
  dateMetier: '2026-12-03',
  executeeAujourdhui: true,
  scenario: NOMINAL,
  jours: [
    {
      dateMetier: '2026-12-03',
      debut: '2026-12-03T02:00:00+01:00',
      fin: '2026-12-03T02:00:01+01:00',
      executes: 2,
      rejetes: 1,
      restesEnCours: 1,
      nets: [{ support: 'QZ0000000017', sens: 'ACHAT', montant: 3000, reponse: 'ACCEPTE', motif: null }],
      ordres: [
        {
          ordreId: 'o1', numeroContrat: 'AV-TEST-0001', produit: 'AV', type: 'VERSEMENT', sens: 'ACHAT', support: 'QZ0000000017',
          nombreParts: 40, valeurLiquidative: 25, dateVl: '2026-12-02', montant: 1000, dateValeur: '2026-12-02',
        },
        {
          ordreId: 'o2', numeroContrat: 'X-1', produit: null, type: 'VERSEMENT', sens: 'ACHAT', support: 'FONDS_EUROS',
          nombreParts: null, valeurLiquidative: null, dateVl: null, montant: 500, dateValeur: '2026-12-01',
        },
      ],
      nonExecutes: [{ ordreId: 'o3', numeroContrat: 'AV-TEST-0003', type: 'RACHAT', resultat: 'REJETE', motif: 'Support suspendu' }],
    },
    { dateMetier: '2026-12-02', debut: '2026-12-02T02:00:00+01:00', fin: null, executes: 0, rejetes: 0, restesEnCours: 0, nets: [], ordres: [], nonExecutes: [] },
  ],
  enAttente: [
    {
      ordreId: 'o4', numeroContrat: 'AV-TEST-0004', supportDepart: 'QZ0000000017', supportArrivee: 'QZ0000000025', montant: 1980,
      motif: 'Support suspendu', statut: 'EN_ATTENTE_DE_DECISION', depuis: '2026-12-03T02:00:00+01:00',
    },
  ],
};

async function page(etat: EtatExecution = ETAT) {
  TestBed.configureTestingModule({
    imports: [ExecutionTest],
    providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
  });
  const fixture = TestBed.createComponent(ExecutionTest);
  const http = TestBed.inject(HttpTestingController);
  http.expectOne(URL).flush(etat);
  await fixture.whenStable();
  http.expectOne(`${URL}/scenario`).flush(etat.scenario);
  await fixture.whenStable();
  return { fixture, http, ecran: fixture.nativeElement as HTMLElement };
}

describe('ExecutionTest (CU-377)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('affiche les ordres exécutés, rejetés, les ordres nets et les arbitrages en attente de décision', async () => {
    const { ecran } = await page();
    expect(ecran.querySelector('[data-test="nets"] tr')!.textContent).toContain('3 000,00 €');
    const executes = ecran.querySelectorAll('[data-test="executes"] tr');
    expect(executes[0].textContent).toContain('AV-TEST-0001 (AV)');
    expect(executes[0].textContent).toContain('40');
    expect(executes[1].textContent).toContain('FONDS_EUROS');
    expect(executes[1].textContent).toContain('01/12/2026');
    expect(ecran.querySelector('[data-test="non-executes"] tr')!.textContent).toContain('Rejeté');
    expect(ecran.querySelector('[data-test="en-attente"] tbody tr')!.textContent).toContain('En attente de décision');
    expect(ecran.querySelector('[data-test="en-attente"] tbody tr')!.textContent).toContain('1 980,00 €');
    expect(ecran.querySelector('[data-test="deja"]')).not.toBeNull();
    expect(ecran.textContent).toContain('1 ordre(s) rejeté(s)');
  });

  it('lance la chaîne, puis actualise ; un échec est affiché', async () => {
    const { fixture, http, ecran } = await page({ ...ETAT, jours: [], enAttente: [], executeeAujourdhui: false });
    expect(ecran.textContent).toContain('Aucune exécution');
    const lancer = ecran.querySelector<HTMLButtonElement>('[data-test="lancer"]')!;
    lancer.click();
    http.expectOne(`${URL}/lancement`).flush(null, { status: 202, statusText: 'Accepted' });
    await fixture.whenStable();
    expect(ecran.querySelector('[role="status"]')!.textContent).toContain('publié');
    lancer.click();
    http.expectOne(`${URL}/lancement`).error(new ProgressEvent('error'));
    await fixture.whenStable();
    expect(ecran.querySelector('[role="alert"]')!.textContent).toContain('n’a pas pu être publié');
    ecran.querySelector<HTMLButtonElement>('[data-test="actualiser"]')!.click();
    http.expectOne(URL).flush(ETAT);
    await fixture.whenStable();
    expect(ecran.querySelector('[data-test="jour-2026-12-03"]')).not.toBeNull();
  });

  it('D8 : choisit la réponse de la société de gestion et le support suspendu, enregistrés en base', async () => {
    const { fixture, http, ecran } = await page();
    ecran.querySelector<HTMLInputElement>('input[value="SUPPORT_SUSPENDU"]')!.click();
    const envoi = http.expectOne((r) => r.method === 'PUT');
    expect(envoi.request.body).toEqual({ reponse: 'SUPPORT_SUSPENDU', codeIsin: null });
    envoi.flush({ reponse: 'SUPPORT_SUSPENDU', codeIsin: null });
    await fixture.whenStable();
    const champ = ecran.querySelector<HTMLInputElement>('#isin-suspendu')!;
    champ.value = 'QZ0000000017';
    champ.dispatchEvent(new Event('change'));
    const isin = http.expectOne((r) => r.method === 'PUT');
    expect(isin.request.body).toEqual({ reponse: 'SUPPORT_SUSPENDU', codeIsin: 'QZ0000000017' });
    isin.error(new ProgressEvent('error'));
    await fixture.whenStable();
    expect(ecran.querySelector('[role="alert"]')!.textContent).toContain('n’a pas pu être enregistré');
  });

  it('PO 30/11 : chaîne suspendue : annoncée, lancement désactivé', async () => {
    const { ecran } = await page({ ...ETAT, suspendue: true });
    expect(ecran.querySelector('[data-test="suspendue"]')!.textContent).toContain('suspendue');
    expect(ecran.querySelector<HTMLButtonElement>('[data-test="lancer"]')!.disabled).toBe(true);
  });

  it('en preprod et prod (404) : page indisponible', async () => {
    TestBed.configureTestingModule({
      imports: [ExecutionTest],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(ExecutionTest);
    TestBed.inject(HttpTestingController).expectOne(URL).flush(null, { status: 404, statusText: 'Not Found' });
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('indisponible');
  });

});

describe('Formats de la page /test/execution', () => {
  it('euros, parts et jours, « — » sans valeur', () => {
    expect(montantEnEuros(1980)).toBe('1 980,00 €');
    expect(nombreDeParts(0.330299)).toBe('0,330299');
    expect(nombreDeParts(null)).toBe('—');
    expect(jourSeul('2026-12-02')).toBe('02/12/2026');
    expect(jourSeul(null)).toBe('—');
  });
});
