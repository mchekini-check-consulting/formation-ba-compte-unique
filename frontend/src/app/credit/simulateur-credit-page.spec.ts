import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { routes } from '../app.routes';
import { FONCTIONNALITES } from '../fonctionnalites/fonctionnalites';
import { DUREE_TROP_COURTE, DUREE_TROP_LONGUE, MONTANT_HORS_LIMITES, SimulateurCreditPage, pourcent } from './simulateur-credit-page';

const URL = '/api/backend/simulateur-credit';
const INFORMATION = 'Résultat indicatif, qui ne vaut pas offre de prêt. L\'assurance emprunteur est incluse dans le TAEG. La décision dépend de votre capacité de remboursement.';
const CONDITIONS = {
  tauxNominalPct: 5.5, tauxAssurancePct: 0.3, montantMin: 200, montantMax: 75000, dureeMinExclue: 3, dureeMax: 84,
  seuilEndettementPct: 35, budgetConnu: false, information: INFORMATION,
};
const SIMULATION = {
  id: 1, montant: 10000, dureeMois: 60, tauxNominalPct: 5.5, tauxAssurancePct: 0.3, mensualite: 193.51, mensualiteHorsAssurance: 191.01,
  assuranceMensuelle: 2.5, taegPct: 6.21, coutTotal: 1610.6, montantTotalDu: 11610.6, tauxEndettementPct: null, seuilEndettementPct: 35,
  simuleeLe: '2026-12-14T10:00:00+01:00', information: INFORMATION,
};

async function ouvrir(conditions: object = CONDITIONS, statut = 200, parametres: Record<string, string> = {}) {
  TestBed.configureTestingModule({
    imports: [SimulateurCreditPage],
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter([]),
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(parametres) } } },
    ],
  });
  const fixture = TestBed.createComponent(SimulateurCreditPage);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  const chargement = http.expectOne(URL);
  expect(chargement.request.withCredentials).toBe(true);
  chargement.flush(conditions, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
  await rafraichir();
  const texte = (selecteur: string) => page.querySelector(selecteur)?.textContent?.replace(/\s+/g, ' ').trim();
  const saisir = async (montant: string, duree: string) => {
    for (const [champ, valeur] of [['saisie-montant', montant], ['saisie-duree', duree]]) {
      const input = page.querySelector<HTMLInputElement>(`[data-test="${champ}"]`)!;
      input.value = valeur;
      input.dispatchEvent(new Event('input'));
    }
    page.querySelector('[data-test="formulaire"]')!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  const repondre = async (corps: object, statut = 200) => {
    const r = http.expectOne(`${URL}/simulations`);
    r.flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return r.request;
  };
  return { page, http, rafraichir, texte, saisir, repondre };
}

// CU-355 : simuler un crédit (rubrique Simulateurs).
describe('Simulateur de crédit', () => {
  it('critère 1 et 4 : 10 000 € sur 60 mois affiche mensualité, TAEG, coût total et les mentions', async () => {
    const { http, texte, saisir, repondre } = await ouvrir();
    expect(texte('[data-test="hypotheses"]')).toContain('Taux nominal : 5,50 % par an');
    expect(texte('[data-test="hypotheses"]')).toContain('durée de 4 à 84 mois');

    await saisir('10 000', '60');
    const requete = await repondre(SIMULATION);
    expect(requete.body).toEqual({ montant: 10000, dureeMois: 60 });
    expect(requete.withCredentials).toBe(true);
    expect(texte('[data-test="mensualite"]')).toBe('193,51 € pendant 60 mois');
    expect(texte('[data-test="assurance"]')).toBe('2,50 € par mois');
    expect(texte('[data-test="taeg"]')).toBe('6,21 %');
    expect(texte('[data-test="cout-total"]')).toBe('1 610,60 €');
    expect(texte('[data-test="total-du"]')).toBe('11 610,60 €');
    expect(texte('[data-test="information"]')).toBe(INFORMATION);
    expect(texte('[data-test="fiche"]')).toContain('Avant de vous engager, vous devrez lire la fiche d’information');
    http.verify();
  });

  it('critère 2 : 150 € refusé avec le message de la story, sans appel au serveur', async () => {
    const { page, http, texte, saisir } = await ouvrir();
    await saisir('150', '60');
    expect(texte('[data-test="erreur-montant"]')).toBe(MONTANT_HORS_LIMITES);
    expect(page.querySelector('[data-test="saisie-montant"]')!.getAttribute('aria-invalid')).toBe('true');
    await saisir('75000,01', '60');
    expect(texte('[data-test="erreur-montant"]')).toBe(MONTANT_HORS_LIMITES);
    await saisir('abc', '60');
    expect(texte('[data-test="erreur-montant"]')).toBe(MONTANT_HORS_LIMITES);
    http.verify();
  });

  it('critère 3 : 3 mois ou moins refusé ; plus de 84 mois refusé', async () => {
    const { http, texte, saisir } = await ouvrir();
    for (const duree of ['3', '0', '', '12,5']) {
      await saisir('1000', duree);
      expect(texte('[data-test="erreur-duree"]')).toBe(DUREE_TROP_COURTE);
    }
    await saisir('1000', '85');
    expect(texte('[data-test="erreur-duree"]')).toBe(DUREE_TROP_LONGUE);
    http.verify();
  });

  it('critère 6 : taux d’endettement « à calculer » sans revenus connus, sinon affiché ; seuil de 35 %', async () => {
    const { page, texte, saisir, repondre } = await ouvrir();
    await saisir('10000', '60');
    await repondre(SIMULATION);
    expect(texte('[data-test="endettement"]')).toContain('À calculer : déclarez vos revenus et vos charges');
    // CU-363 : lien vers le formulaire, avec le montant et la durée de la simulation pour revenir ici.
    expect(page.querySelector('[data-test="declarer-situation"]')!.getAttribute('href')).toBe('/situation-financiere?montant=10000&duree=60');
    expect(texte('[data-test="endettement"]')).toContain('Le seuil d\'acceptation est de 35,00 %');

    await saisir('10000', '60');
    await repondre({ ...SIMULATION, id: 2, tauxEndettementPct: 31.5 });
    expect(texte('[data-test="endettement"]')).toContain('31,50 %');
    // Critère 7 : une simulation recalculée doit faire relire la fiche d'information.
    expect(texte('[data-test="fiche"]')).toContain('Simulation recalculée : la fiche d’information devra être lue à nouveau');
  });

  it('CU-357 critère 3 : une nouvelle simulation repart d’une fiche non ouverte et d’une case décochée', async () => {
    const { page, http, rafraichir, saisir, repondre } = await ouvrir();
    await saisir('10000', '60');
    await repondre(SIMULATION);
    page.querySelector<HTMLElement>('[data-test="lire-fiche"]')!.click();
    await rafraichir();
    http.expectOne(`${URL}/simulations/1/fiche`).flush({ ...SIMULATION, simulationId: 1, version: 'v', preteur: 'p', typeCredit: 't', mentions: [], ouverteLe: SIMULATION.simuleeLe, lue: false });
    await rafraichir();
    page.querySelector<HTMLElement>('[data-test="case-fiche"]')!.click();
    await rafraichir();
    http.expectOne(`${URL}/simulations/1/fiche/lue`).flush({ ...SIMULATION, simulationId: 1, version: 'v', preteur: 'p', typeCredit: 't', mentions: [], ouverteLe: SIMULATION.simuleeLe, lue: true });
    await rafraichir();
    expect(page.querySelector<HTMLInputElement>('[data-test="case-fiche"]')!.checked).toBe(true);

    await saisir('12000', '48');
    await repondre({ ...SIMULATION, id: 2, montant: 12000, dureeMois: 48 });
    expect(page.querySelector<HTMLInputElement>('[data-test="case-fiche"]')!.checked).toBe(false);
    expect(page.querySelector<HTMLButtonElement>('[data-test="faire-demande"]')!.disabled).toBe(true);
    expect(page.querySelector('[data-test="lire-fiche"]')).not.toBeNull();
    http.verify();
  });

  it('CU-363 : retour du formulaire avec ?montant=&duree= : saisie reprise et simulation relancée', async () => {
    const { page, http, texte, repondre } = await ouvrir(CONDITIONS, 200, { montant: '10000', duree: '60' });
    const requete = await repondre({ ...SIMULATION, tauxEndettementPct: 41.74 });
    expect(requete.body).toEqual({ montant: 10000, dureeMois: 60 });
    expect(page.querySelector<HTMLInputElement>('[data-test="saisie-montant"]')!.value).toBe('10000');
    expect(texte('[data-test="endettement"]')).toContain('41,74 %');
    expect(page.querySelector('[data-test="modifier-situation"]')!.getAttribute('href')).toBe('/situation-financiere?montant=10000&duree=60');
    expect(texte('[data-test="fiche"]')).toContain('Avant de vous engager');
    http.verify();
  });

  it('refus du serveur : erreurs par champ, ou message général (TAEG au-dessus du taux d’usure)', async () => {
    const { page, texte, saisir, repondre } = await ouvrir();
    await saisir('10000', '60');
    await repondre({ message: 'Vérifiez', champs: { dureeMois: DUREE_TROP_COURTE } }, 400);
    expect(texte('[data-test="erreur-duree"]')).toBe(DUREE_TROP_COURTE);

    await saisir('10000', '60');
    await repondre({ message: 'Ce crédit ne peut pas être proposé : son TAEG (6,21 %) dépasse le taux d\'usure (6,00 %).', champs: {} }, 422);
    expect(texte('[role=alert][data-test="erreur-page"]')).toContain('dépasse le taux d\'usure');
    expect(page.querySelector('[data-test="resultat"]')).toBeNull();

    await saisir('10000', '60');
    await repondre({}, 500);
    expect(texte('[data-test="erreur-page"]')).toBe('La simulation n’a pas pu être calculée. Réessayez.');
  });

  it('simulateur indisponible (interrupteur désactivé) puis « Réessayer »', async () => {
    const { page, http, rafraichir, texte } = await ouvrir({ message: 'Le simulateur de crédit sera bientôt disponible.' }, 409);
    expect(texte('[data-test="erreur-page"]')).toBe('Le simulateur de crédit sera bientôt disponible.');
    page.querySelector<HTMLElement>('[data-test="reessayer"]')!.click();
    await rafraichir();
    http.expectOne(URL).flush({}, { status: 500, statusText: 'Erreur' });
    await rafraichir();
    expect(texte('[data-test="erreur-page"]')).toBe('Le simulateur n’a pas pu être chargé. Réessayez.');
  });

  it('page de l’espace, rubrique Simulateurs ; le bouton « Simuler un crédit » y mène', () => {
    const espace = routes.find((r) => r.children?.some((c) => c.path === 'simulateur-credit'));
    const route = espace!.children!.find((c) => c.path === 'simulateur-credit')!;
    expect(route.data?.['ariane']).toEqual(expect.objectContaining({ rubrique: 'Simulateurs', page: 'Simuler un crédit' }));
    expect(FONCTIONNALITES['simulateur-credit'].lien).toBe('/simulateur-credit');
    expect(pourcent(8)).toBe('8,00\u00a0%');
  });
});
