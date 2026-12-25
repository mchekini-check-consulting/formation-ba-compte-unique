import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { SupportEligible } from '../supports/supports';
import { Arbitrage, PreparationArbitrage } from './arbitrage';
import { ArbitragePage } from './arbitrage-page';

// AV-08 (CU-339) et PER-12 (CU-319) : page « Arbitrer ». Le serveur refait tous les contrôles (ArbitragesTest) ;
// l'écran guide la saisie (minimum, reste, disponible) et affiche les refus mot pour mot.
const URL = '/api/backend/arbitrages';
const FE = 'FONDS_EUROS';
const UC = 'QZ0000000306';

function support(codeIsin: string, nom: string, modif: Partial<SupportEligible> = {}): SupportEligible {
  return {
    codeIsin, nom, categorie: 'Actions', niveauRisque: 4, fraisSupportPct: 0.8, valeurLiquidative: 27.1, dateVl: '2026-12-02',
    nonCote: false, label: null, periodiciteVl: 'quotidienne', ...modif,
  };
}

function preparation(modif: Partial<PreparationArbitrage> = {}): PreparationArbitrage {
  return {
    numeroContrat: 'AV-1A2B3C4D', produit: 'AV', mode: 'LIBRE', ouvert: true, minimum: 50, dateExecutionPrevue: '2026-12-02',
    delai: 'sous 3 jours ouvrés', codeFondsEuros: FE,
    departs: [
      { codeSupport: FE, nom: 'Fonds en euros', fondsEuros: true, encours: 120, disponible: 120, ordreEnCours: false },
      { codeSupport: UC, nom: 'Patrimoine Dynamique', fondsEuros: false, encours: 3000, disponible: 2000, ordreEnCours: true },
      { codeSupport: 'QZ0000000017', nom: 'Petite ligne', fondsEuros: false, encours: 26.96, disponible: 26.96, ordreEnCours: false },
      { codeSupport: 'QZ0000000025', nom: 'Tout vendu', fondsEuros: false, encours: 100, disponible: 0, ordreEnCours: true },
    ],
    arrivees: [support(UC, 'Patrimoine Dynamique'), support('QZ0000000990', 'Private Equity', { niveauRisque: 6, nonCote: true })],
    messageArrivees: null,
    ...modif,
  };
}

function arbitrage(modif: Partial<Arbitrage> = {}): Arbitrage {
  return {
    id: 'a1', numeroContrat: 'AV-1A2B3C4D', produit: 'AV', supportDepart: UC, nomDepart: 'Patrimoine Dynamique',
    supportArrivee: 'QZ0000000990', nomArrivee: 'Private Equity', montant: 2000, estimation: true, totalite: true,
    ordreEnCours: true, frais: 0, dateExecutionPrevue: '2026-12-02', delai: 'sous 3 jours ouvrés', statut: null, aPartirDu: false, ...modif,
  };
}

async function ouvrir(prep: PreparationArbitrage | null = preparation(), statut = 0) {
  TestBed.configureTestingModule({
    imports: [ArbitragePage],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ contrat: 'AV-1A2B3C4D' }) } } },
    ],
  });
  const fixture = TestBed.createComponent(ArbitragePage);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  const appel = http.expectOne(`${URL}/preparation?contrat=AV-1A2B3C4D`);
  expect(appel.request.withCredentials).toBe(true);
  if (statut) {
    appel.flush({ message: 'Ce contrat n\'est pas accessible.' }, { status: statut, statusText: 'Erreur' });
  } else {
    appel.flush(prep);
  }
  await rafraichir();
  return { http, page, rafraichir };
}

const element = (page: HTMLElement, test: string) => page.querySelector<HTMLElement>(`[data-test="${test}"]`);
const texte = (page: HTMLElement, test: string) => element(page, test)?.textContent?.replace(/[ \t\n]+/g, ' ').trim();
const continuer = (page: HTMLElement) => element(page, 'continuer') as HTMLButtonElement;

function choisir(page: HTMLElement, test: string, valeur: string) {
  const champ = element(page, test) as HTMLSelectElement;
  champ.value = valeur;
  champ.dispatchEvent(new Event('change'));
}

function saisir(page: HTMLElement, valeur: string) {
  const champ = element(page, 'montant') as HTMLInputElement;
  champ.value = valeur;
  champ.dispatchEvent(new Event('input'));
}

function cocherTout(page: HTMLElement) {
  const caseTout = element(page, 'tout') as HTMLInputElement;
  caseTout.checked = true;
  caseTout.dispatchEvent(new Event('change'));
}

/** Départ, arrivée et montant choisis. */
async function saisie(depart: string, arrivee: string, montant: string | null) {
  const ouverte = await ouvrir();
  choisir(ouverte.page, 'depart', depart);
  await ouverte.rafraichir();
  choisir(ouverte.page, 'arrivee', arrivee);
  if (montant === null) {
    cocherTout(ouverte.page);
  } else {
    saisir(ouverte.page, montant);
  }
  await ouverte.rafraichir();
  return ouverte;
}

describe('ArbitragePage', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('Saisie : supports de départ avec leur disponible ; « un ordre est déjà en cours » signalé', async () => {
    const { page, rafraichir } = await ouvrir();
    expect(page.querySelector('h2')?.textContent).toBe('Assurance vie · AV-1A2B3C4D');
    const options = [...(element(page, 'depart') as HTMLSelectElement).options].map((o) => o.textContent!.trim());
    expect(options[1]).toBe('Fonds en euros · disponible 120,00\u00a0€');
    choisir(page, 'depart', UC);
    await rafraichir();
    expect(texte(page, 'disponible')).toBe('Montant disponible : 2\u00a0000,00\u00a0€ (un ordre est déjà en cours sur ce support)');
  });

  it('Précision PO 3 : arrivées = fonds en euros d’abord, puis UC éligibles (risque, non coté), sans le support de départ', async () => {
    const { page, rafraichir } = await ouvrir();
    choisir(page, 'depart', UC);
    await rafraichir();
    const options = [...(element(page, 'arrivee') as HTMLSelectElement).options].map((o) => o.textContent!.trim());
    expect(options).toEqual(['Choisissez un support', 'Fonds en euros', 'Private Equity — risque 6/7 — non coté']);

    choisir(page, 'depart', FE);
    await rafraichir();
    const depuisFonds = [...(element(page, 'arrivee') as HTMLSelectElement).options].map((o) => o.value);
    expect(depuisFonds).toEqual(['', UC, 'QZ0000000990']);
  });

  it('Support d’arrivée choisi : risque, frais, dernière VL et date ; mentions perte en capital et non coté ; lien de comparaison dans un nouvel onglet', async () => {
    const { page } = await saisie(UC, 'QZ0000000990', '');
    expect(texte(page, 'detail-arrivee')).toBe('Niveau de risque6/7Frais du support0,8\u00a0% par anDernière valeur liquidative27,10\u00a0€ au 02/12/2026');
    expect(page.querySelector('app-mention[cle="perte-capital-uc"]')).not.toBeNull();
    expect(page.querySelector('app-mention[cle="non-cote"]')).not.toBeNull();
    const lien = element(page, 'comparer') as HTMLAnchorElement;
    expect(lien.getAttribute('href')).toBe('/supports?produit=AV');
    expect(lien.target).toBe('_blank');
  });

  it('Vers le fonds en euros : ni détail ni mention des UC', async () => {
    const { page } = await saisie(UC, FE, '100');
    expect(element(page, 'detail-arrivee')).toBeNull();
    expect(page.querySelector('app-mention')).toBeNull();
  });

  it('Critère 5 : 40 € qui ne sont pas la totalité → « Continuer » désactivé, « Le montant minimum par support est de 50 € »', async () => {
    const { page } = await saisie(UC, FE, '40');
    expect(texte(page, 'erreur-montant')).toBe('Le montant minimum par support est de 50\u00a0€');
    expect(continuer(page).disabled).toBe(true);
  });

  it('Critère 7 : 120 € sur le support, 90 € saisis → invitée à tout arbitrer ; « Arbitrer la totalité » rend « Continuer » possible', async () => {
    const { page, rafraichir } = await saisie(FE, UC, '90');
    expect(texte(page, 'erreur-montant')).toBe('Il vous resterait moins de 50\u00a0€ sur ce support : arbitrez la totalité.');
    expect(continuer(page).disabled).toBe(true);
    element(page, 'arbitrer-totalite')!.click();
    await rafraichir();
    expect(element(page, 'erreur-montant')?.textContent ?? '').toBe('');
    expect((element(page, 'montant') as HTMLInputElement).disabled).toBe(true);
    expect(continuer(page).disabled).toBe(false);
  });

  it('Critère 8 : plus que le disponible (ordre en cours) → « Montant disponible : 2 000 € »', async () => {
    const { page } = await saisie(UC, FE, '2500');
    expect(texte(page, 'erreur-montant')).toBe('Montant disponible : 2\u00a0000\u00a0€');
    expect(continuer(page).disabled).toBe(true);
  });

  it('Précision PO 3 : disponible de 0 € → « Tout arbitrer » et « Continuer » désactivés, « Montant disponible : 0 € »', async () => {
    const { page } = await saisie('QZ0000000025', FE, '');
    expect(texte(page, 'erreur-montant')).toBe('Montant disponible : 0\u00a0€');
    expect((element(page, 'tout') as HTMLInputElement).disabled).toBe(true);
    expect(continuer(page).disabled).toBe(true);
  });

  it('Critère 6 : 26,96 € sur une UC, « Tout arbitrer » → récapitulatif demandé avec la totalité, sans montant', async () => {
    const { page, http } = await saisie('QZ0000000017', FE, null);
    expect(continuer(page).disabled).toBe(false);
    element(page, 'etape-saisie')!.dispatchEvent(new Event('submit'));
    const recap = http.expectOne(`${URL}/recapitulatif`);
    expect(recap.request.withCredentials).toBe(true);
    expect(recap.request.body).toEqual(expect.objectContaining({
      numeroContrat: 'AV-1A2B3C4D', supportDepart: 'QZ0000000017', supportArrivee: FE, montant: null, totalite: true,
    }));
  });

  it('Récapitulatif puis confirmation (même identifiant) : estimation, frais 0 €, date, délai, ordre en cours ; lien « Suivre mon contrat »', async () => {
    const { page, http, rafraichir } = await saisie(UC, 'QZ0000000990', null);
    element(page, 'etape-saisie')!.dispatchEvent(new Event('submit'));
    const recap = http.expectOne(`${URL}/recapitulatif`);
    recap.flush(arbitrage());
    await rafraichir();
    expect(texte(page, 'recap-montant')).toBe('2\u00a0000,00\u00a0€ (estimation) · totalité du disponible');
    expect(texte(page, 'recap-frais')).toBe('0,00\u00a0€ (gratuit)');
    expect(texte(page, 'recap-date')).toBe('02/12/2026');
    expect(texte(page, 'recap-delai')).toBe('Exécution sous 3 jours ouvrés');
    expect(texte(page, 'mention-estimation')).toContain('L\'achat se fera à la valeur liquidative suivante, avec le montant réellement obtenu.');
    expect(texte(page, 'mention-ordre-en-cours')).toContain('Un petit reste est possible');

    element(page, 'confirmer')!.click();
    const confirmation = http.expectOne(URL);
    expect(confirmation.request.body.id).toBe(recap.request.body.id);
    // Précision PO 8 : 12 h est passée entre-temps : la date de l'ordre est affichée.
    confirmation.flush(arbitrage({ statut: 'demandé', dateExecutionPrevue: '2026-12-03' }));
    await rafraichir();
    expect(texte(page, 'confirmation-date')).toBe('03/12/2026');
    expect((element(page, 'suivre') as HTMLAnchorElement).getAttribute('href')).toBe('/suivi?contrat=AV-1A2B3C4D');
  });

  it('Récapitulatif d’un arbitrage depuis le fonds en euros : ni estimation ni ordre en cours ; « Modifier » revient à la saisie', async () => {
    const { page, http, rafraichir } = await saisie(FE, UC, '70');
    element(page, 'etape-saisie')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${URL}/recapitulatif`).flush(arbitrage({ supportDepart: FE, nomDepart: 'Fonds en euros', supportArrivee: UC, montant: 70, estimation: false, totalite: false, ordreEnCours: false }));
    await rafraichir();
    expect(texte(page, 'recap-montant')).toBe('70,00\u00a0€');
    expect(element(page, 'mention-estimation')).toBeNull();
    expect(element(page, 'mention-ordre-en-cours')).toBeNull();
    element(page, 'modifier')!.click();
    await rafraichir();
    expect(element(page, 'etape-saisie')).not.toBeNull();
  });

  it('Critère 4 / PPE : refus du serveur affiché mot pour mot, la saisie reste affichée', async () => {
    const { page, http, rafraichir } = await saisie(UC, 'QZ0000000990', '100');
    element(page, 'etape-saisie')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${URL}/recapitulatif`).flush({ message: 'Votre profil doit être validé pour investir en unités de compte' }, { status: 409, statusText: 'Conflict' });
    await rafraichir();
    expect(texte(page, 'erreur')).toBe('Votre profil doit être validé pour investir en unités de compte');
    expect(element(page, 'etape-saisie')).not.toBeNull();
    expect((element(page, 'lien-profil') as HTMLAnchorElement).getAttribute('href')).toBe('/profil');
  });

  it('Profil à valider ou demande PPE en cours : la raison est affichée, seul le fonds en euros est proposé', async () => {
    const { page, rafraichir } = await ouvrir(preparation({ arrivees: [], messageArrivees: 'Votre demande est en cours de validation. Vous serez informée de la décision.' }));
    choisir(page, 'depart', UC);
    await rafraichir();
    expect(texte(page, 'message-arrivees')).toBe('Votre demande est en cours de validation. Vous serez informée de la décision.');
    expect([...(element(page, 'arrivee') as HTMLSelectElement).options].map((o) => o.value)).toEqual(['', FE]);
  });

  it('Recette 6 : profil à compléter ou à revalider → lien vers /profil sous le message ; pas de lien pour une demande PPE', async () => {
    const { page } = await ouvrir(preparation({ arrivees: [], messageArrivees: 'Votre profil doit être validé pour investir en unités de compte' }));
    expect((element(page, 'lien-profil') as HTMLAnchorElement).getAttribute('href')).toBe('/profil');
    TestBed.resetTestingModule();
    const ppe = await ouvrir(preparation({ arrivees: [], messageArrivees: 'Votre demande est en cours de validation. Vous serez informée de la décision.' }));
    expect(element(ppe.page, 'lien-profil')).toBeNull();
  });

  it('Recette 4 : montant saisi égal au disponible = « Tout arbitrer », même sous 50 € ; envoyé tel quel au serveur', async () => {
    const { page, http } = await saisie('QZ0000000017', FE, '26,96');
    expect(element(page, 'erreur-montant')?.textContent ?? '').toBe('');
    expect(continuer(page).disabled).toBe(false);
    element(page, 'etape-saisie')!.dispatchEvent(new Event('submit'));
    expect(http.expectOne(`${URL}/recapitulatif`).request.body).toEqual(expect.objectContaining({ montant: 26.96, totalite: false }));
  });

  it('Recette 5 : « Tout arbitrer » coché → le champ affiche le disponible, pas l’ancienne saisie', async () => {
    const { page, rafraichir } = await saisie(FE, UC, '90');
    cocherTout(page);
    await rafraichir();
    const champ = element(page, 'montant') as HTMLInputElement;
    expect(champ.value).toBe('120,00');
    expect(champ.disabled).toBe(true);
  });

  it('Critère 13 : gestion pilotée → aucune saisie, message et lien « Mon mode de gestion »', async () => {
    const { page } = await ouvrir(preparation({ mode: 'PILOTEE', ouvert: false, departs: [], arrivees: [] }));
    expect(element(page, 'etape-saisie')).toBeNull();
    expect(texte(page, 'gestion-non-libre')).toContain('Votre contrat est en gestion pilotée');
    expect((element(page, 'lien-gestion') as HTMLAnchorElement).getAttribute('href')).toBe('/gestion?produit=AV&contrat=AV-1A2B3C4D');
  });

  it('PER : même parcours, délai « sous 3 à 6 jours ouvrés » au récapitulatif', async () => {
    const { page, http, rafraichir } = await saisie(FE, UC, '70');
    element(page, 'etape-saisie')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${URL}/recapitulatif`).flush(arbitrage({ produit: 'PER', numeroContrat: 'PER-1', delai: 'sous 3 à 6 jours ouvrés', estimation: false }));
    await rafraichir();
    expect(texte(page, 'recap-delai')).toBe('Exécution sous 3 à 6 jours ouvrés');
  });

  it('Recette 7 : VL non quotidienne → « Exécution selon la prochaine valeur liquidative (mensuelle) » et date « à partir du » au récapitulatif et à la confirmation', async () => {
    const scpi = 'selon la prochaine valeur liquidative (mensuelle)';
    const { page, http, rafraichir } = await saisie(FE, UC, '70');
    element(page, 'etape-saisie')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${URL}/recapitulatif`).flush(arbitrage({ delai: scpi, estimation: false, aPartirDu: true }));
    await rafraichir();
    expect(texte(page, 'recap-delai')).toBe('Exécution selon la prochaine valeur liquidative (mensuelle)');
    expect(texte(page, 'recap-date')).toBe('à partir du 02/12/2026');
    element(page, 'confirmer')!.click();
    http.expectOne(URL).flush(arbitrage({ delai: scpi, estimation: false, statut: 'demandé', aPartirDu: true }));
    await rafraichir();
    expect(texte(page, 'confirmation')).toContain('Exécution prévue à partir du 02/12/2026, selon la prochaine valeur liquidative (mensuelle).');
  });

  it('Contrat vide : pas de saisie possible', async () => {
    const { page } = await ouvrir(preparation({ departs: [] }));
    expect(texte(page, 'aucun-support')).toBe('Vous n\'avez pas encore d\'épargne à arbitrer sur ce contrat.');
    expect(element(page, 'continuer')).toBeNull();
  });

  it('Critère 15 : contrat d’une autre cliente → message du serveur et « Réessayer »', async () => {
    const { page, http, rafraichir } = await ouvrir(null, 403);
    expect(texte(page, 'erreur')).toBe('Ce contrat n\'est pas accessible.');
    element(page, 'reessayer')!.click();
    http.expectOne(`${URL}/preparation?contrat=AV-1A2B3C4D`).flush(preparation());
    await rafraichir();
    expect(element(page, 'etape-saisie')).not.toBeNull();
  });
});
