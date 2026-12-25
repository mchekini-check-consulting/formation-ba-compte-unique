import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { ContratGestion, EtatGestion } from './gestion';
import { GestionPage } from './gestion-page';
import { of } from 'rxjs';
import { FonctionnalitesService } from '../fonctionnalites/fonctionnalites';
import { SupportsService } from '../supports/supports';

const URL = '/api/backend/gestion';
const NUMERO = 'AV-TEST-1A2B3C4D';

function contrat(modif: Partial<ContratGestion> = {}): ContratGestion {
  return {
    numeroContrat: NUMERO,
    ouvertLe: '2026-11-26T23:30:00Z',
    mode: 'PILOTEE',
    profil: 'EQUILIBRE',
    changeLe: '2026-11-26T15:30:00+01:00',
    encours: 1000,
    encoursNonCote: 0,
    contraintes: { partMinNonCotePct: 4, partMinFaibleRisquePct: 0, horizonAnnees: null, grilleAValider: false },
    allocation: [
      { codeIsin: 'NC', nom: 'Non coté', categorie: 'SCPI', niveauRisque: 6, nonCote: true, partPct: 4 },
      { codeIsin: 'AC', nom: 'Actions', categorie: 'Actions', niveauRisque: 5, nonCote: false, partPct: 96 },
    ],
    allocationIndisponible: null,
    historique: [{ mode: 'PILOTEE', profil: 'EQUILIBRE', horizonAnnees: null, frais: 0, changeLe: '2026-11-26T15:30:00+01:00' }],
    reequilibrages: [],
    ...modif,
  };
}

function etat(modif: Partial<EtatGestion> = {}): EtatGestion {
  return {
    produit: 'AV',
    profilInvestisseur: 'EQUILIBRE',
    contratsDeTest: true,
    mandat: { tauxToutComprisPct: 1.5, montantMinimum: 50000 },
    contrat: contrat(),
    ...modif,
  };
}

const ligne = (numeroContrat: string, produit = 'AV') => ({ produit, numeroContrat, ouvertLe: '2026-11-26T23:30:00Z', mode: 'PILOTEE', profil: 'EQUILIBRE' });

function creerPage(adresse: Record<string, string>) {
  TestBed.configureTestingModule({
    imports: [GestionPage],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      // Lot 7 : info-bulles des modes de gestion (paramètres publics) ; leurs textes sont testés à part.
      { provide: SupportsService, useValue: { parametresPublics: () => of({}) } },
      { provide: FonctionnalitesService, useValue: { etats: () => of({}) } },
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(adresse) } } },
    ],
  });
  return { fixture: TestBed.createComponent(GestionPage), http: TestBed.inject(HttpTestingController) };
}

async function ouvrirPage(reponse: EtatGestion | null, produit = 'AV') {
  const { fixture, http } = creerPage({ produit });
  const sansContrat = !!reponse && !reponse.contrat;
  // Un contrat de l'autre produit n'est jamais compté.
  http.expectOne(`${URL}/contrats`).flush([ligne('X-1', produit === 'AV' ? 'PER' : 'AV'), ...(sansContrat ? [] : [ligne(NUMERO, produit)])]);
  const demande = http.expectOne((r) => r.url === URL);
  expect(demande.request.params.get('contrat')).toBe(sansContrat ? null : NUMERO);
  expect(demande.request.params.get('produit')).toBe(sansContrat ? produit : null);
  expect(demande.request.withCredentials).toBe(true);
  if (reponse) {
    demande.flush(reponse);
  } else {
    demande.flush(null, { status: 503, statusText: 'Indisponible' });
  }
  fixture.detectChanges();
  await fixture.whenStable();
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  return { fixture, http, page, rafraichir };
}

const choisirMode = (page: HTMLElement, mode: string) => {
  const radio = page.querySelector<HTMLInputElement>(`input[name="mode"][value="${mode}"]`)!;
  radio.click();
};

describe('GestionPage (CU-314, CU-338)', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('CU-706 : plusieurs contrats du produit : la cliente choisit d’abord, avec numéro et date d’ouverture', async () => {
    const { fixture, http } = creerPage({ produit: 'AV' });
    http.expectOne(`${URL}/contrats`).flush([ligne('AV-1'), ligne('AV-2'), ligne('PER-1', 'PER')]);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    http.expectNone((r) => r.url === URL); // aucun contrat choisi à sa place
    expect(page.querySelector('[data-test="choix-contrat"] h2')?.textContent).toBe('Quel contrat voulez-vous gérer ?');
    const liens = [...page.querySelectorAll<HTMLAnchorElement>('.contrats a')];
    expect(liens.map((l) => l.textContent)).toEqual(['Assurance vie n° AV-1, ouverte le 27/11/2026', 'Assurance vie n° AV-2, ouverte le 27/11/2026']);
    expect(liens[1].getAttribute('href')).toBe('/gestion?produit=AV&contrat=AV-2');
  });

  it('CU-706 : contrat de l’adresse lu par son numéro ; inconnu ou d’une autre cliente : même refus, sans montant', async () => {
    const { fixture, http } = creerPage({ produit: 'AV', contrat: 'AV-AUTRE' });
    http.expectOne(`${URL}?contrat=AV-AUTRE`).flush({ message: 'x' }, { status: 404, statusText: 'Introuvable' });
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    expect(page.querySelector('[data-test="refus"]')?.textContent).toBe('Ce contrat n’est pas accessible.');
    expect(page.textContent).not.toContain('€');
    expect(page.querySelector('a[href="/espace#contrats"]')).not.toBeNull();
  });

  it('CU-706 : numéro et date du contrat affichés en haut de la page', async () => {
    const { page } = await ouvrirPage(etat());
    expect(page.querySelector('[data-test="contrat"]')?.textContent).toBe(`Assurance vie n° ${NUMERO}, ouverte le 27/11/2026`);
  });

  it('contrats illisibles : message compréhensible', () => {
    const { fixture, http } = creerPage({ produit: 'AV' });
    http.expectOne(`${URL}/contrats`).flush(null, { status: 503, statusText: 'Indisponible' });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')?.textContent).toContain('momentanément indisponible');
  });

  it('backend indisponible : message compréhensible', async () => {
    const { page } = await ouvrirPage(null);
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('momentanément indisponible');
  });

  it('sans contrat, même en environnement de test : la page mène à la souscription, sans contrat de test (AV-01)', async () => {
    const { page } = await ouvrirPage(etat({ contrat: null, contratsDeTest: true }));
    expect(page.querySelector('[data-test="creer"]')).toBeNull();
    expect(page.textContent).not.toContain('contrat de test');
    const souscrire = page.querySelector<HTMLAnchorElement>('[data-test="souscrire"]')!;
    expect(souscrire.textContent).toContain('Souscrire mon assurance vie');
    expect(souscrire.getAttribute('href')).toBe('/produit?produit=AV');
  });

  it('PER sans contrat ni profil validé : lien vers le profil et vers la souscription du PER', async () => {
    const { page } = await ouvrirPage(etat({ produit: 'PER', contrat: null, profilInvestisseur: null }), 'PER');
    expect(page.querySelector('[data-test="profil-requis"] a')?.getAttribute('href')).toBe('/profil');
    expect(page.querySelector('[data-test="souscrire"]')?.getAttribute('href')).toBe('/produit?produit=PER');
  });

  it('contrat de test : aucun lien vers les pages de test', async () => {
    const { page } = await ouvrirPage(etat());
    expect(page.querySelector('a[href^="/test/"]')).toBeNull();
  });

  it('gestion sous mandat sélectionnée : taux tout compris et montant minimum affichés avant validation', async () => {
    const { http, page, rafraichir } = await ouvrirPage(etat());
    expect(page.querySelector('[data-test="conditions-mandat"]')).toBeNull();
    choisirMode(page, 'MANDAT');
    await rafraichir();
    const conditions = page.querySelector('[data-test="conditions-mandat"]')?.textContent;
    expect(conditions).toContain('1,5 % par an');
    expect(conditions).toContain('50 000 €');
    expect(conditions).toContain('sans préavis');
    http.expectNone(`${URL}/choix`);
  });

  it('refus du backend (encours sous le minimum, profil trop risqué) : le message est affiché', async () => {
    const { http, page, rafraichir } = await ouvrirPage(etat());
    choisirMode(page, 'MANDAT');
    await rafraichir();
    page.querySelector<HTMLButtonElement>('[data-test="valider"]')!.click();
    const choix = http.expectOne(`${URL}/choix`);
    expect(choix.request.body).toEqual({ numeroContrat: NUMERO, mode: 'MANDAT', profil: 'EQUILIBRE' });
    choix.flush({ message: 'La gestion sous mandat demande un encours d’au moins 50 000,00 €' }, { status: 422, statusText: 'Refus' });
    await rafraichir();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('au moins 50 000,00 €');
  });

  it('choix inchangé : « Valider » est désactivé ; profil de gestion plafonné rappelé (AV et PER)', async () => {
    const { page, rafraichir } = await ouvrirPage(etat());
    expect(page.querySelector<HTMLButtonElement>('[data-test="valider"]')!.disabled).toBe(true);
    expect(page.textContent).toContain('ne peut pas le dépasser');
    const select = page.querySelector<HTMLSelectElement>('select[name="profil"]')!;
    select.value = 'DYNAMIQUE';
    select.dispatchEvent(new Event('change'));
    await rafraichir();
    expect(page.querySelector<HTMLButtonElement>('[data-test="valider"]')!.disabled).toBe(false);
  });

  it('passage de libre à pilotée : choix enregistré sans frais, rééquilibrage annoncé et affiché', async () => {
    const { http, page, rafraichir } = await ouvrirPage(etat({ contrat: contrat({ mode: 'LIBRE' }) }));
    expect(page.querySelector('[data-test="allocation"]')).toBeNull();
    choisirMode(page, 'PILOTEE');
    await rafraichir();
    page.querySelector<HTMLButtonElement>('[data-test="valider"]')!.click();
    http.expectOne(`${URL}/choix`).flush(
      etat({
        contrat: contrat({
          reequilibrages: [{ demandeLe: '2026-11-26T15:30:00+01:00', montantArbitre: 520, arbitrages: [
            { ordreId: 'o1', supportDepart: 'AC', supportArrivee: 'NC', montant: 40 },
          ] }],
        }),
      }),
    );
    await rafraichir();
    expect(page.querySelector('.succes')?.textContent?.trim()).toBe(`Votre choix est enregistré, sans frais, sur le contrat n° ${NUMERO}.`);
    // CU-544 règle 6 : rééquilibrage annoncé sous le message, pas immédiat.
    expect(page.querySelector('[data-test="annonce-reequilibrage"]')?.textContent?.trim()).toBe(
      'Le rééquilibrage de votre contrat sera effectué sous quelques jours ouvrés, aux prochaines valeurs '
      + 'liquidatives. Votre répartition actuelle reste affichée jusque-là.',
    );
    expect(page.querySelector('[data-test="reequilibrage"]')?.textContent?.trim()).toMatch(/1 arbitrage\(s\) gratuit\(s\), 520,00\s€, exécution sous quelques jours ouvrés\.$/);
    expect(page.querySelector('[data-test="historique"]')?.textContent).toContain('frais 0,00 €');
  });

  it('AV-07 : cliente dynamique avec 2 000 € de SCPI et 1 500 € de capital-investissement, passage en pilotée prudente : message avec 3 500 € avant validation', async () => {
    const { http, page, rafraichir } = await ouvrirPage(
      etat({ profilInvestisseur: 'DYNAMIQUE', contrat: contrat({ mode: 'LIBRE', encoursNonCote: 3500 }) }),
    );
    expect(page.querySelector('[data-test="non-cotes"]')).toBeNull();
    choisirMode(page, 'PILOTEE');
    await rafraichir();
    const select = page.querySelector<HTMLSelectElement>('select[name="profil"]')!;
    select.value = 'PRUDENT';
    select.dispatchEvent(new Event('change'));
    await rafraichir();
    expect(page.querySelector('[data-test="non-cotes"]')?.textContent).toBe(
      'Vos supports non cotés (3 500 €) restent dans votre contrat et ne sont pas gérés par la gestion pilotée.',
    );
    http.expectNone(`${URL}/choix`);
    page.querySelector<HTMLButtonElement>('[data-test="valider"]')!.click();
    expect(http.expectOne(`${URL}/choix`).request.body).toEqual({ numeroContrat: NUMERO, mode: 'PILOTEE', profil: 'PRUDENT' });
  });

  it('AV-07 : sans non coté, ou déjà en pilotée, pas de message', async () => {
    const { page, rafraichir } = await ouvrirPage(etat({ contrat: contrat({ mode: 'LIBRE' }) }));
    choisirMode(page, 'PILOTEE');
    await rafraichir();
    expect(page.querySelector('[data-test="non-cotes"]')).toBeNull();
  });

  it('CU-544 scénario 4 : pilotée Équilibré vers Prudent, choix enregistré et rééquilibrage annoncé sous le message', async () => {
    const { http, page, rafraichir } = await ouvrirPage(etat());
    const profil = page.querySelector<HTMLSelectElement>('select[name="profil"]')!;
    profil.value = 'PRUDENT';
    profil.dispatchEvent(new Event('change'));
    await rafraichir();
    page.querySelector<HTMLButtonElement>('[data-test="valider"]')!.click();
    const choix = http.expectOne(`${URL}/choix`);
    expect(choix.request.body).toEqual({ numeroContrat: NUMERO, mode: 'PILOTEE', profil: 'PRUDENT' });
    choix.flush(etat({ contrat: contrat({ profil: 'PRUDENT' }) }));
    await rafraichir();
    expect(page.querySelector('.succes')?.textContent?.trim()).toBe(`Votre choix est enregistré, sans frais, sur le contrat n° ${NUMERO}.`);
    expect(page.querySelector('[data-test="annonce-reequilibrage"]')?.textContent).toContain(
      'sous quelques jours ouvrés, aux prochaines valeurs liquidatives',
    );
  });

  it('sortie du mandat : enregistrée sans préavis', async () => {
    const { http, page, rafraichir } = await ouvrirPage(etat({ contrat: contrat({ mode: 'MANDAT' }) }));
    choisirMode(page, 'LIBRE');
    await rafraichir();
    expect(page.querySelector('select[name="profil"]')).toBeNull();
    page.querySelector<HTMLButtonElement>('[data-test="valider"]')!.click();
    http.expectOne(`${URL}/choix`).flush(etat({ contrat: contrat({ mode: 'LIBRE' }) }));
    await rafraichir();
    expect(page.querySelector('.succes')?.textContent).toContain('sortie du mandat est enregistrée, sans préavis');
    expect(page.querySelector('[data-test="annonce-reequilibrage"]')).toBeNull();
  });

  it('PER piloté : parts minimales de la grille (exemple à valider) et répartition affichées', async () => {
    const { page } = await ouvrirPage(
      etat({
        produit: 'PER',
        contrat: contrat({ contraintes: { partMinNonCotePct: 8, partMinFaibleRisquePct: 10, horizonAnnees: 15, grilleAValider: true } }),
      }),
      'PER',
    );
    const allocation = page.querySelector('[data-test="allocation"]')?.textContent;
    expect(allocation).toContain('À 15 an(s) de votre retraite');
    expect(allocation).toContain('10 % d’actifs à faible risque');
    expect(allocation).toContain('8 % de non coté');
    expect(page.querySelector('[data-test="a-valider"]')?.textContent).toBe('Pourcentages d’exemple, à valider par la conformité.');
    expect(page.querySelector('.badge')?.textContent).toBe('non coté');
    // PO 28/11 : répartition telle qu'enregistrée, une ligne par support, sans regroupement ni arrondi, rien de replié.
    const lignes = [...page.querySelectorAll('[data-test="repartition-pilotee"] tbody tr')].map((l) => [...l.querySelectorAll('td')].map((td) => td.textContent?.replace(/\s+/g, ' ').trim()).join(' | '));
    expect(lignes).toEqual(['Non coté non coté | SCPI | 6/7 | 4 %', 'Actions | Actions | 5/7 | 96 %']);
    expect(page.querySelector('[data-test="allocation"] details')).toBeNull();
  });

  it('allocation impossible : le motif est affiché à la place de la répartition', async () => {
    const { page } = await ouvrirPage(etat({ contrat: contrat({ allocationIndisponible: 'Aucun support non coté' }) }));
    expect(page.querySelector('[data-test="allocation"] .erreur')?.textContent).toContain('Aucun support non coté');
    expect(page.querySelector('[data-test="versement"]')).toBeNull();
  });

  it('PO 30/11 : « Verser » est « Bientôt » (PER-05 CU-350, AV-03 CU-332), aucun versement n’est envoyé', async () => {
    const { http, page, rafraichir } = await ouvrirPage(etat());
    const bouton = page.querySelector<HTMLButtonElement>('[data-test="versement"] [data-fonctionnalite="versement-libre"]')!;
    expect(bouton.dataset['etat']).toBe('bientot');
    expect(bouton.getAttribute('aria-disabled')).toBe('true');
    expect(page.querySelector('[data-test="versement"] input')).toBeNull();
    bouton.click();
    await rafraichir();
    http.expectNone(`${URL}/versements`);
  });

  it('PO 30/11 : le fonds en euros d’une répartition porte l’étiquette du paramètre, jamais « 0/7 »', async () => {
    const fonds = { codeIsin: 'FONDS_EUROS', nom: 'Fonds en euros', categorie: 'Fonds en euros', niveauRisque: null, nonCote: false, partPct: 20 };
    const { page } = await ouvrirPage(etat({ contrat: contrat({ allocation: [fonds] }) }));
    expect(page.querySelector('[data-test="repartition-pilotee"] app-etiquette-fonds-euros')).not.toBeNull();
    expect(page.querySelector('[data-test="repartition-pilotee"]')!.textContent).not.toContain('/7');
  });

  it('CU-460 : « Dynamique » refusé puis « Gestion libre » : le profil masqué n’est pas envoyé, le choix est accepté', async () => {
    const { http, page, rafraichir } = await ouvrirPage(etat());
    choisirMode(page, 'PILOTEE');
    await rafraichir();
    const profil = page.querySelector<HTMLSelectElement>('select')!;
    profil.value = 'DYNAMIQUE';
    profil.dispatchEvent(new Event('change'));
    await rafraichir();
    page.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${URL}/choix`).flush({ message: 'Votre profil de gestion ne peut pas dépasser votre profil investisseur' }, { status: 422, statusText: 'Refus' });
    await rafraichir();
    expect(page.textContent).toContain('ne peut pas dépasser votre profil investisseur');

    choisirMode(page, 'LIBRE');
    await rafraichir();
    page.querySelector('form')!.dispatchEvent(new Event('submit'));
    const choix = http.expectOne(`${URL}/choix`);
    expect(choix.request.body).toEqual({ numeroContrat: NUMERO, mode: 'LIBRE', profil: null });
    choix.flush(etat({ contrat: contrat({ mode: 'LIBRE' }) }));
    await rafraichir();
    expect(page.textContent).toContain(`Votre choix est enregistré, sans frais, sur le contrat n° ${NUMERO}.`);
    // Passage en gestion libre : aucun rééquilibrage, donc aucune annonce.
    expect(page.querySelector('[data-test="annonce-reequilibrage"]')).toBeNull();
  });
});
