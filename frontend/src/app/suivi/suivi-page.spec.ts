import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { SuiviPage } from './suivi-page';
import { DetailContrat, LigneSupport, gainSigne, jourMois, montant, pourcentageSigne, sens } from './suivi';

// AV-09 (CU-334) et PER-10 (CU-317) : page « Suivre mon contrat ». L'écran met en forme ce que calcule le backend.
const PARAMETRES = '/api/backend/catalogue/parametres-publics';
const MENTIONS = {
  'taux-non-garanti': 'Taux non garanti.',
  'capital-garanti-fonds-euros': 'Le capital net investi sur le fonds en euros est garanti par l’assureur.',
  'perte-capital-uc': 'Les unités de compte présentent un risque de perte en capital.',
  'performances-passees': 'Les performances passées ne préjugent pas des performances futures.',
  'interets-fonds-euros': 'Les intérêts du fonds en euros sont calculés au 31 décembre et crédités entre mi-janvier et mi-février.',
  'gains-per': 'Vos gains restent dans votre PER jusqu’à la retraite, sauf cas de déblocage anticipé prévus par la loi.',
};
const PARAMETRES_PUBLICS = {
  fraisUcPct: { PER: 0.5, AV: 0.65 },
  fondsEurosAv: { tauxBrutVisePct: 2.9, dateMiseAJour: '2026-01-01', fraisGestionPct: null, tauxServiPct: null },
  fondsEurosPer: { tauxBrutVisePct: 2.9, dateMiseAJour: '2026-01-01', fraisGestionPct: 0.65, tauxServiPct: null },
  famillesCategories: {},
  mentions: MENTIONS,
};

const FONDS: LigneSupport = {
  codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', fondsEuros: true, retire: false, nombreParts: null, prixMoyen: null,
  sommeInvestie: 3000, valeurLiquidative: null, dateVl: null, valeurActuelle: 3000, gain: null, gainPct: null,
  variationPct: null, variationDepuis: null, gainDuJour: null, partPct: 47.99,
};
const UC: LigneSupport = {
  codeSupport: 'QZ0000000306', nom: 'Patrimoine Dynamique', fondsEuros: false, retire: false, nombreParts: 120,
  prixMoyen: 25, sommeInvestie: 3000, valeurLiquidative: 27.1, dateVl: '2026-12-02', valeurActuelle: 3252, gain: 252,
  gainPct: 8.4, variationPct: 0.78, variationDepuis: '2026-12-01', gainDuJour: 25.2, partPct: 52.01,
};
const RETIRE: LigneSupport = {
  ...UC, codeSupport: 'QZ0000000314', nom: 'Multi-actifs Croissance', retire: true, dateVl: '2026-11-28',
  valeurLiquidative: 19.5, gain: -50, gainPct: -2.5, variationPct: null, variationDepuis: null, gainDuJour: null,
};

function detail(modif: Partial<DetailContrat> = {}): DetailContrat {
  return {
    numeroContrat: 'AV-1A2B3C4D', ouvertLe: '2026-11-27T22:30:00Z', produit: 'AV', mode: 'LIBRE', profil: 'EQUILIBRE', dateValorisation: '2026-12-02',
    total: 6252, sommeInvestie: 6000, supports: [FONDS, UC],
    versements: [
      { date: '2026-11-27', verseLe: '2026-11-27', codeSupport: 'FONDS_EUROS', support: 'Fonds en euros', montant: 3000 },
      { date: '2026-11-28', verseLe: null, codeSupport: 'QZ0000000306', support: 'Patrimoine Dynamique', montant: 1000 },
      { date: '2026-12-01', verseLe: '2026-11-30', codeSupport: 'QZ0000000306', support: 'Patrimoine Dynamique', montant: 2000 },
    ],
    versementsEnCours: [],
    frais: [{ type: 'UNITES_DE_COMPTE', tauxPct: 0.65 }],
    versementsRejetes: [],
    ...modif,
  };
}

describe('SuiviPage', () => {
  let http: HttpTestingController;

  async function ouvrir(contrat: string | null, reponse?: unknown, statut?: number) {
    TestBed.configureTestingModule({
      imports: [SuiviPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(contrat ? { contrat } : {}) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(SuiviPage);
    if (contrat) {
      const appel = http.expectOne(`/api/backend/suivi/contrats/${contrat}`);
      expect(appel.request.withCredentials).toBe(true);
      if (statut) {
        appel.flush({ message: 'refus' }, { status: statut, statusText: 'Erreur' });
      } else {
        appel.flush(reponse as never);
      }
    }
    fixture.detectChanges();
    await fixture.whenStable();
    http.match(PARAMETRES).forEach((r) => r.flush(PARAMETRES_PUBLICS as never));
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  // PER-08 : le lien « Ma situation fiscale » d'un PER lit les interrupteurs.
  afterEach(() => {
    http.match('/api/backend/fonctionnalites');
    http.verify();
  });

  function cellules(page: HTMLElement, support: string): string[] {
    return [...page.querySelectorAll(`[data-support="${support}"] th, [data-support="${support}"] td`)].map((c) => c.textContent!.trim());
  }

  it('CU-544 scénario 5 : ordres d’arbitrage en attente → « Rééquilibrage en cours » avec la date de la demande, au-dessus de la répartition actuelle ; plus rien une fois exécutés', async () => {
    const page = await ouvrir('AV-1A2B3C4D', detail({ mode: 'PILOTEE', reequilibrageDemandeLe: '2026-12-10T23:30:00+01:00' }));
    const mention = page.querySelector('[data-test="reequilibrage-en-cours"]');
    expect(mention?.textContent?.trim()).toBe('Rééquilibrage en cours depuis le 10/12/2026');
    // Répartition actuelle toujours affichée, sous la mention.
    expect(mention!.compareDocumentPosition(page.querySelector('[data-support="FONDS_EUROS"]')!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('AV-08 / PER-12 : « Mes arbitrages » : supports, montant estimé puis réel, statut, dates, motif de rejet ; pas de « Rééquilibrage en cours »', async () => {
    const page = await ouvrir('AV-1A2B3C4D', detail({
      reequilibrageDemandeLe: null,
      arbitrages: [
        { id: 'a1', supportDepart: 'QZ0000000306', nomDepart: 'Patrimoine Dynamique', supportArrivee: 'FONDS_EUROS', nomArrivee: 'Fonds en euros',
          montant: 2000, estimation: true, statut: 'demandé', demandeLe: '2026-12-01T10:00:00+01:00', dateExecutionPrevue: '2026-12-01', dateValeur: null, motif: null, achatAVenir: false, aPartirDu: false },
        { id: 'a2', supportDepart: 'QZ0000000306', nomDepart: 'Patrimoine Dynamique', supportArrivee: 'QZ0000000314', nomArrivee: 'Multi-actifs Croissance',
          montant: 1980, estimation: false, statut: 'exécuté', demandeLe: '2026-11-30T10:00:00+01:00', dateExecutionPrevue: '2026-11-30', dateValeur: '2026-12-01', motif: null, achatAVenir: false, aPartirDu: false },
        { id: 'a3', supportDepart: 'FONDS_EUROS', nomDepart: 'Fonds en euros', supportArrivee: 'QZ0000000314', nomArrivee: 'Multi-actifs Croissance',
          montant: 500, estimation: false, statut: 'rejeté', demandeLe: '2026-11-27T10:00:00+01:00', dateExecutionPrevue: '2026-11-27', dateValeur: null,
          motif: 'Support d\'arrivée suspendu par la société de gestion', achatAVenir: false, aPartirDu: false },
        { id: 'a4', supportDepart: 'QZ0000000306', nomDepart: 'Patrimoine Dynamique', supportArrivee: 'QZ0000000314', nomArrivee: 'Multi-actifs Croissance',
          montant: 1980, estimation: false, statut: 'en cours', demandeLe: '2026-12-01T10:00:00+01:00', dateExecutionPrevue: '2026-12-01', dateValeur: null, motif: null, achatAVenir: true, aPartirDu: true },
      ],
    }));
    expect(page.querySelector('[data-test="reequilibrage-en-cours"]')).toBeNull();
    const ligne = (id: string) => [...page.querySelectorAll(`[data-arbitrage="${id}"] td`)].map((c) => c.textContent!.replace(/\s+/g, ' ').trim());
    expect(ligne('a1')).toEqual(['Patrimoine Dynamique → Fonds en euros', '2 000,00 € estimation', 'Demandé', 'Exécution prévue le 01/12/2026']);
    expect(ligne('a2')).toEqual(['Patrimoine Dynamique → Multi-actifs Croissance', '1 980,00 €', 'Exécuté', 'Exécution prévue le 30/11/2026 · date de valeur le 01/12/2026']);
    expect(ligne('a3')[2]).toBe('RejetéSupport d\'arrivée suspendu par la société de gestion. Le montant est de nouveau disponible sur le support de départ.');
    // Recette 7 : VL non quotidienne, date « à partir du ».
    expect(ligne('a4')[3]).toBe('Exécution prévue à partir du 01/12/2026');
    // Recette 3 : vendu, pas encore acheté.
    expect(ligne('a4')[2]).toBe('En coursVente effectuée, achat à venir. Ce montant n\'est pas compté dans la valeur de l\'épargne en attendant.');
    expect(page.querySelector('[data-test="arbitrages"]')!.parentElement!.classList).toContain('defilement');
  });

  it('AV-11 (CU-340) : « Mes rachats » : estimation puis montants réels, statut par support, motif de rejet, date du virement', async () => {
    const montants = { montant: 10000, gains: 2000, abattement: 0, impot: 256, prelevementsSociaux: 344, net: 9400 };
    const page = await ouvrir('AV-1A2B3C4D', detail({
      rachats: [{
        id: 'r1', demandeLe: '2026-12-01T10:00:00+01:00', dateExecutionPrevue: '2026-12-01', aPartirDu: false, estimation: montants,
        supports: [
          { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', montant: 3000, estimation: false, statut: 'exécuté', motif: null },
          { codeSupport: 'QZ0000000306', nom: 'Patrimoine Dynamique', montant: 7000, estimation: true, statut: 'rejeté', motif: 'Support suspendu' },
        ],
        virements: [
          { montants: { ...montants, montant: 3000, gains: 600, impot: null, prelevementsSociaux: 103.2, net: 2896.8 }, verseLe: '2026-12-02' },
          { montants, verseLe: null },
        ],
      }],
    }));
    const lignes = (test: string) => [...page.querySelectorAll(`[data-test="${test}"]`)].map((l) => l.textContent!.replace(/\s+/g, ' ').trim());
    expect(lignes('statut-rachat')).toEqual(['Exécuté', "RejetéSupport suspendu. Rien n'est versé pour ce support : le montant est de nouveau disponible."]);
    expect(lignes('rachat-estimation')[0]).toContain('9 400,00 €');
    expect(lignes('rachat-virement')[0]).toContain('Réel, viré le 02/12/2026');
    expect(lignes('rachat-virement')[0]).toContain('Non prélevé (barème)');
    expect(lignes('rachat-virement')[1]).toContain('Réel, virement en cours');
    for (const tableau of ['rachat-supports', 'rachat-montants']) {
      expect(page.querySelector(`[data-test="${tableau}"]`)!.parentElement!.classList).toContain('defilement');
    }
  });

  it('AV-08 / PER-12 : sans arbitrage, pas de rubrique « Mes arbitrages »', async () => {
    const page = await ouvrir('AV-1A2B3C4D', detail({ arbitrages: [] }));
    expect(page.querySelector('[data-test="arbitrages"]')).toBeNull();
  });

  it('CU-544 scénario 5 : ordres exécutés → plus de mention, nouvelle répartition avec la ligne « Fonds en euros »', async () => {
    const apres = await ouvrir('AV-1A2B3C4D', detail({ mode: 'PILOTEE', reequilibrageDemandeLe: null }));
    expect(apres.querySelector('[data-test="reequilibrage-en-cours"]')).toBeNull();
    expect(cellules(apres, 'FONDS_EUROS')[0]).toBe('Fonds en euros');
  });

  it('AV-09 critères 1, 2, 6 et 9 : somme investie, valeur actuelle, gain, variation « du 01/12 au 02/12 », part et total', async () => {
    const page = await ouvrir('AV-1A2B3C4D', detail());
    // PER-08 : le lien « Ma situation fiscale » n'apparaît que sur un PER.
    expect(page.querySelector('[data-test="lien-situation-fiscale"]')).toBeNull();
    expect(page.querySelector('h1')?.textContent).toContain('Mon assurance vie');
    expect(page.querySelector('[data-test="total"]')?.textContent).toBe('6\u00A0252,00\u00A0€');
    expect(page.querySelector('[data-test="somme-investie"]')?.textContent).toBe('6\u00A0000,00\u00A0€');
    expect(cellules(page, 'QZ0000000306')).toEqual([
      'Patrimoine Dynamique', '120', '25,00\u00A0€', '3\u00A0000,00\u00A0€', '27,10\u00A0€ au 02/12/2026', '3\u00A0252,00\u00A0€', '+252,00\u00A0€ (+8,40 %)',
      '+0,78 % (Variation du 01/12 au 02/12) · +25,20\u00A0€', '52,01 %',
    ]);
    expect(page.querySelector('[data-support="QZ0000000306"] [data-test="variation"]')?.className).toBe('hausse');
    expect(cellules(page, 'FONDS_EUROS')).toEqual(['Fonds en euros', '—', '—', '3\u00A0000,00\u00A0€', '—', '3\u00A0000,00\u00A0€', '—', '—', '47,99 %']);
  });

  it('AV-09 critère 7-8, PER-10 critères 3 et 8, S2 : support retiré → dernière VL datée et « retiré du catalogue », baisse en rouge, « — » sans VL précédente', async () => {
    const page = await ouvrir('AV-1A2B3C4D', detail({ supports: [RETIRE] }));
    const ligne = cellules(page, 'QZ0000000314');
    expect(ligne[0]).toContain('Multi-actifs Croissance');
    expect(page.querySelector('[data-test="retire"]')?.textContent).toBe('retiré du catalogue');
    expect(ligne[4]).toBe('19,50\u00A0€ au 28/11/2026');
    expect(ligne[6]).toBe('−50,00\u00A0€ (−2,50 %)');
    expect(page.querySelector('[data-support="QZ0000000314"] [data-test="gain"]')?.className).toBe('baisse');
    expect(ligne[7]).toBe('—');
  });

  it('S4, S5 et mentions UC (assurance vie) : taux brut visé seul, « Taux non garanti. », capital garanti, crédit des intérêts ; pas de mention PER', async () => {
    const page = await ouvrir('AV-1A2B3C4D', detail());
    const taux = page.querySelector('[data-test="taux-fonds-euros-AV"]')!.textContent!;
    expect(taux).toContain('Taux brut visé en 2026 : 2,90 %');
    expect(taux).not.toContain('net de frais');
    expect(taux).toContain('Taux non garanti.');
    expect(taux).toContain(MENTIONS['capital-garanti-fonds-euros']);
    for (const cle of ['interets-fonds-euros', 'perte-capital-uc', 'performances-passees']) {
      expect(page.querySelector(`[data-mention="${cle}"]`)?.textContent, cle).toBe(MENTIONS[cle as keyof typeof MENTIONS]);
    }
    expect(page.querySelector('[data-mention="gains-per"]')).toBeNull();
  });

  it('PER-10 critères 5 et 7, S4 et S9 : PER → 2,90 % brut et 2,25 % net, mention des gains capitalisés, aucun bouton de versement des gains', async () => {
    const page = await ouvrir('AV-1A2B3C4D', detail({ produit: 'PER' }));
    expect(page.querySelector('h1')?.textContent).toContain('Mon PER');
    expect(page.querySelector('[data-test="taux-fonds-euros-PER"]')?.textContent).toContain('soit 2,25 % net de frais de gestion');
    expect(page.querySelector('[data-mention="gains-per"]')?.textContent).toBe(MENTIONS['gains-per']);
    // Aucun bouton d'action (le seul bouton possible : le lien « Ma situation fiscale » en « Bientôt », PER-08).
    expect(page.querySelectorAll('button:not([data-fonctionnalite])')).toHaveLength(0);
    expect(page.querySelector('[data-test="lien-situation-fiscale"] [data-fonctionnalite="situation-fiscale"]')).not.toBeNull();
  });

  it('S6 : taux de frais du contrat (CU-529) par an ; sans taux → pas de rubrique', async () => {
    let page = await ouvrir('AV-1A2B3C4D', detail({ mode: 'PILOTEE', frais: [{ type: 'UNITES_DE_COMPTE', tauxPct: 0.65 }, { type: 'GESTION_PILOTEE', tauxPct: 0.2 }] }));
    expect([...page.querySelectorAll('[data-test="frais"] li')].map((li) => li.textContent!.trim())).toEqual([
      'Frais de gestion sur les unités de compte : 0,65 % par an', 'Surcoût de la gestion pilotée : 0,20 % par an',
    ]);
    expect(page.querySelector('.lead')?.textContent).toBe('Gestion pilotée · profil Équilibré · ouverte le 27/11/2026');
    TestBed.resetTestingModule();
    page = await ouvrir('AV-1A2B3C4D', detail({ frais: [] }));
    expect(page.querySelector('[data-test="frais"]')).toBeNull();
  });

  it('AV-09 critère 11, S7 et PO 04/12/2026 : « Versé le … · investi le … » (deux dates différentes), « Investi le … » sans date de versement ; en cours : « Versé le … · investissement prévu le … », exclus du total', async () => {
    const enCours = [{ id: 'o1', codeSupport: 'QZ0000000306', support: 'Patrimoine Dynamique', montant: 500, demandeLe: '2026-12-02T09:15:00Z', dateExecutionPrevue: '2026-12-03' }];
    const page = await ouvrir('AV-1A2B3C4D', detail({ versementsEnCours: enCours }));
    // Espaces ordinaires seulement : les espaces insécables des montants restent vérifiés.
    const lignes = [...page.querySelectorAll('[data-test="versements"] tbody tr')].map((tr) => tr.textContent!.replace(/[ \t\n]+/g, ' ').trim());
    expect(lignes).toEqual([
      'Versé le 27/11/2026 · investi le 27/11/2026Fonds en euros3\u00A0000,00\u00A0€',
      'Investi le 28/11/2026Patrimoine Dynamique1\u00A0000,00\u00A0€',
      'Versé le 30/11/2026 · investi le 01/12/2026Patrimoine Dynamique2\u00A0000,00\u00A0€',
    ]);
    const encours = [...page.querySelectorAll('[data-test="versements-en-cours"] tbody td')].map((td) => td.textContent!.trim());
    expect(encours).toEqual(['Patrimoine Dynamique', '500,00\u00A0€', 'Versé le 02/12/2026 · investissement prévu le 03/12/2026']);
    expect(page.textContent).toContain('ne sont comptés ni dans la valeur de l\'épargne ni dans la somme investie');
  });

  it('PO 03/12/2026 : versement en cours avec sa date d’encaissement lue à la source → « Versé le » cette date, pas celle de la demande', async () => {
    const enCours = [{ id: 'o2', codeSupport: 'QZ0000000306', support: 'Patrimoine Dynamique', montant: 60,
      demandeLe: '2026-12-02T09:15:00Z', dateExecutionPrevue: '2026-12-03', verseLe: '2026-12-01' }];
    const page = await ouvrir('AV-1A2B3C4D', detail({ versementsEnCours: enCours }));
    const cellules = [...page.querySelectorAll('[data-test="versements-en-cours"] tbody td')].map((td) => td.textContent!.trim());
    expect(cellules[2]).toBe('Versé le 01/12/2026 · investissement prévu le 03/12/2026');
  });

  it('PO : contrat sans versement exécuté → total 0 €, message, versements en cours affichés', async () => {
    const enCours = [{ id: 'o1', codeSupport: 'FONDS_EUROS', support: 'Fonds en euros', montant: 500, demandeLe: '2026-12-02T09:15:00Z', dateExecutionPrevue: '2026-12-02' }];
    const page = await ouvrir('AV-1A2B3C4D', detail({ total: 0, sommeInvestie: 0, supports: [], versements: [], versementsEnCours: enCours }));
    expect(page.querySelector('[data-test="total"]')?.textContent).toBe('0,00\u00A0€');
    expect(page.querySelector('[data-test="sans-epargne"]')).not.toBeNull();
    expect(page.querySelectorAll('[data-test="versements-en-cours"] tbody tr')).toHaveLength(1);
  });

  it('PO 02/12/2026 : versement en cours sans versement exécuté → tableau « En cours » et « Vos versements apparaîtront ici une fois investis. », sans « Aucun versement pour le moment »', async () => {
    const enCours = [{ id: 'o1', codeSupport: 'FONDS_EUROS', support: 'Fonds en euros', montant: 500, demandeLe: '2026-12-02T09:15:00Z', dateExecutionPrevue: '2026-12-03' }];
    const page = await ouvrir('AV-1A2B3C4D', detail({ versements: [], versementsEnCours: enCours }));
    expect(page.querySelectorAll('[data-test="versements-en-cours"] tbody tr')).toHaveLength(1);
    expect(page.querySelector('[data-test="versements-a-venir"]')?.textContent).toBe('Vos versements apparaîtront ici une fois investis.');
    expect(page.querySelector('[data-test="aucun-versement"]')).toBeNull();
    expect(page.textContent).not.toContain('Aucun versement pour le moment');
  });

  it('PO 02/12/2026 : ni versement exécuté ni versement en cours → « Aucun versement pour le moment. » seul', async () => {
    const page = await ouvrir('AV-1A2B3C4D', detail({ versements: [], versementsEnCours: [] }));
    expect(page.querySelector('[data-test="aucun-versement"]')?.textContent).toBe('Aucun versement pour le moment.');
    expect(page.querySelector('[data-test="versements-a-venir"]')).toBeNull();
    expect(page.querySelector('[data-test="versements-en-cours"]')).toBeNull();
  });

  it('V9 (PO 02/12/2026) : versement rejeté → ligne « Rejeté – remboursé » avec le motif ; pas « Aucun versement pour le moment »', async () => {
    const rejetes = [
      { id: 'r1', codeSupport: 'QZ0000000306', support: 'Patrimoine Dynamique', montant: 300, dateExecutionPrevue: '2026-12-03', motif: 'Support suspendu', rembourse: true },
      { id: 'r2', codeSupport: 'QZ0000000306', support: 'Patrimoine Dynamique', montant: 100, dateExecutionPrevue: '2026-12-03', motif: null, rembourse: false },
    ];
    const page = await ouvrir('AV-1A2B3C4D', detail({ versements: [], versementsRejetes: rejetes }));
    const lignes = [...page.querySelectorAll('[data-test="versements-rejetes"] tbody tr')].map((tr) => [...tr.querySelectorAll('td')].map((td) => td.textContent!.trim()));
    expect(lignes).toEqual([
      ['Patrimoine Dynamique', '300,00\u00A0€', '03/12/2026', 'Rejeté – remboursé Support suspendu'],
      ['Patrimoine Dynamique', '100,00\u00A0€', '03/12/2026', 'Rejeté'],
    ]);
    expect(page.querySelector('[data-test="aucun-versement"]')).toBeNull();
    expect(page.querySelector('[data-test="versements-a-venir"]')).not.toBeNull();
  });

  it('PO 02/12/2026 : versement exécuté → tableau des versements, aucun des deux messages', async () => {
    const page = await ouvrir('AV-1A2B3C4D', detail());
    expect(page.querySelector('[data-test="versements"]')).not.toBeNull();
    expect(page.querySelector('[data-test="aucun-versement"]')).toBeNull();
    expect(page.querySelector('[data-test="versements-a-venir"]')).toBeNull();
  });

  it('PO (sécurité) : contrat d’une autre cliente (403) ou sans numéro → « Ce contrat n’est pas accessible. » ; autre erreur → indisponible', async () => {
    let page = await ouvrir('AV-1A2B3C4D', undefined, 403);
    expect(page.querySelector('[data-test="refus"]')?.textContent).toBe('Ce contrat n\'est pas accessible.');
    TestBed.resetTestingModule();
    page = await ouvrir(null);
    expect(page.querySelector('[data-test="refus"]')).not.toBeNull();
    TestBed.resetTestingModule();
    page = await ouvrir('AV-1A2B3C4D', undefined, 503);
    expect(page.textContent).toContain('momentanément indisponible');
  });

  it('mise en forme seulement : montants, signes, dates et couleurs', () => {
    // PO 02/12/2026 : espaces insécables (milliers et avant « € ») : un montant ne se coupe jamais en fin de ligne.
    expect(montant(1234567.5)).toBe('1\u00A0234\u00A0567,50\u00A0€');
    expect(montant(1234567.5)).not.toContain(' ');
    expect(montant(-12.4)).toBe('−12,40\u00A0€');
    expect(gainSigne(0)).toBe('0,00\u00A0€');
    expect(pourcentageSigne(0)).toBe('0,00 %');
    expect(jourMois('2026-12-02', false)).toBe('02/12');
    expect(sens(null)).toBe('');
    expect(sens(0)).toBe('');
  });
});
