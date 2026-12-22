import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { PreparationRachat, Rachat, SOLDE_MINIMUM } from './rachat';
import { RachatPage } from './rachat-page';

// AV-11 (CU-340) : page « Racheter ». Le serveur fait tous les contrôles et calculs (RachatsTest) ; l'écran guide la
// saisie et affiche les refus mot pour mot.
const URL = '/api/backend/rachats';
const FE = 'FONDS_EUROS';

function preparation(modif: Partial<PreparationRachat> = {}): PreparationRachat {
  return {
    numeroContrat: 'AV-1', mode: 'LIBRE', minimum: 60, disponible: 45000, compte: 'FR76 •••• 789',
    supports: [
      { codeSupport: FE, nom: 'Fonds en euros', disponible: 15000 },
      { codeSupport: 'QZ0000000017', nom: 'Actions Monde', disponible: 30000 },
    ],
    optionPossible: false, optionFixee: null, anneeExecution: 2026, ...modif,
  };
}

function rachat(modif: Partial<Rachat> = {}): Rachat {
  return {
    id: 'r1', numeroContrat: 'AV-1', montant: 10000,
    repartition: [{ codeSupport: FE, nom: 'Fonds en euros', montant: 3000 }, { codeSupport: 'QZ0000000017', nom: 'Actions Monde', montant: 7000 }],
    optionFiscale: null, optionFixee: false, gains: 2000, abattementUtilise: 2000, abattementRestant: 2600, impot: 0,
    prelevementsSociaux: 344, net: 9656, compte: 'FR76 •••• 789', dateExecutionPrevue: '2026-12-23', aPartirDu: false,
    delai: 'sous 3 jours ouvrés', virements: [{ montant: 10000, net: 9656, delai: 'sous 3 jours ouvrés', plusTard: false }],
    anneeExecution: 2026, anneeSuivante: false, statut: 'A_SIGNER', codeEnvoyeLe: null, signeLe: null, ...modif,
  };
}

async function ouvrir(prep: PreparationRachat | null = preparation()) {
  TestBed.configureTestingModule({
    imports: [RachatPage],
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ contrat: 'AV-1' }) } } },
    ],
  });
  const fixture = TestBed.createComponent(RachatPage);
  const http = TestBed.inject(HttpTestingController);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  const appel = http.expectOne(`${URL}/preparation?contrat=AV-1`);
  expect(appel.request.withCredentials).toBe(true);
  if (prep) {
    appel.flush(prep);
  } else {
    appel.flush({ message: "Ce contrat n'est pas accessible." }, { status: 403, statusText: 'Refus' });
  }
  await rafraichir();
  const saisir = async (valeur: string) => {
    const champ = element(page, 'montant') as HTMLInputElement;
    champ.value = valeur;
    champ.dispatchEvent(new Event('input'));
    await rafraichir();
  };
  const cliquer = async (test: string) => {
    element(page, test)!.click();
    await rafraichir();
  };
  /** Saisie de 10 000 € et réponse du serveur. */
  const jusquAuRecapitulatif = async (r: Rachat = rachat()) => {
    await saisir('10000');
    await cliquer('continuer');
    const envoi = http.expectOne(URL);
    envoi.flush(r);
    await rafraichir();
    return envoi.request.body;
  };
  /** Code demandé, reçu et validé ; renvoie l'appel de signature à terminer. */
  const signer = async (r: Rachat = rachat()) => {
    await cliquer('code');
    http.expectOne((q) => q.url.endsWith('/code')).flush({ ...r, codeEnvoyeLe: '2026-12-22T10:00:00Z' });
    await rafraichir();
    const champ = page.querySelector<HTMLInputElement>('#code-sms')!;
    champ.value = '123456';
    champ.dispatchEvent(new Event('input'));
    await rafraichir();
    element(page, 'formulaire-code')!.dispatchEvent(new Event('submit'));
    return http.expectOne((q) => q.url.endsWith('/signature'));
  };
  return { http, page, rafraichir, saisir, cliquer, jusquAuRecapitulatif, signer };
}

const element = (page: HTMLElement, test: string) => page.querySelector<HTMLElement>(`[data-test="${test}"]`);
const texte = (page: HTMLElement, test: string) => element(page, test)?.textContent?.replace(/\s+/g, ' ').trim();
const inactif = (page: HTMLElement) => (element(page, 'continuer') as HTMLButtonElement).disabled;

describe('RachatPage', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('Critères 8 et 10 : minimum de 60 € et montant disponible affichés sous le champ, « Continuer » désactivé', async () => {
    const { page, saisir } = await ouvrir();
    expect(texte(page, 'disponible')).toBe('Montant disponible : 45 000,00 €');
    expect(inactif(page)).toBe(true);
    await saisir('50');
    expect(texte(page, 'erreur-montant')).toContain("Le montant minimum d'un rachat est de 60 €");
    await saisir('47000');
    expect(texte(page, 'erreur-montant')).toContain('Montant disponible : 45 000 €');
    await saisir('abc');
    expect(texte(page, 'erreur-montant')).toContain('Saisissez un montant');
    expect(inactif(page)).toBe(true);
    await saisir('60');
    expect(inactif(page)).toBe(false);
  });

  it('Critère 9 : refus « solde minimum » mot pour mot, avec la clôture en « Bientôt » ; effacé à la saisie suivante', async () => {
    const { http, page, rafraichir, saisir, cliquer } = await ouvrir();
    await saisir('44950');
    await cliquer('continuer');
    http.expectOne(URL).flush({ message: SOLDE_MINIMUM }, { status: 409, statusText: 'Refus' });
    await rafraichir();
    expect(texte(page, 'erreur-montant')).toContain(SOLDE_MINIMUM);
    expect(element(page, 'cloture')?.querySelector('button')?.getAttribute('aria-disabled')).toBe('true');
    expect(texte(page, 'cloture')).toContain('Bientôt');
    await saisir('1000');
    expect(element(page, 'cloture')).toBeNull();
  });

  it('Critère 1 : récapitulatif complet, puis code SMS, signature et lien « Suivre mon contrat »', async () => {
    const { page, rafraichir, jusquAuRecapitulatif, signer } = await ouvrir();
    const envoye = await jusquAuRecapitulatif();
    expect(envoye).toMatchObject({ numeroContrat: 'AV-1', montant: 10000, support: null, option: null });
    expect(texte(page, 'recap-gains')).toBe('2 000,00 €');
    expect(texte(page, 'recap-abattement')).toBe('2 000,00 €');
    expect(texte(page, 'recap-abattement-restant')).toBe('2 600,00 €');
    expect(texte(page, 'recap-impot')).toBe('0,00 €');
    expect(texte(page, 'recap-sociaux')).toBe('344,00 €');
    expect(texte(page, 'recap-net')).toBe('9 656,00 €');
    expect(texte(page, 'recap-compte')).toContain('FR76 •••• 789');
    expect(texte(page, 'recap-delai')).toBe('Exécution sous 3 jours ouvrés');
    expect(element(page, 'mention-virements')).toBeNull();

    (await signer()).flush(rachat({ statut: 'SIGNE' }));
    await rafraichir();
    expect(texte(page, 'confirmation')).toContain('Votre rachat est enregistré');
    expect(element(page, 'suivre')?.getAttribute('href')).toBe('/suivi?contrat=AV-1');
  });

  it('Critère 4 : option barème envoyée, impôt « non calculé », gain imposable affiché', async () => {
    const { page, cliquer, jusquAuRecapitulatif } = await ouvrir(preparation({ optionPossible: true }));
    await cliquer('option-BAREME');
    const envoye = await jusquAuRecapitulatif(rachat({ optionFiscale: 'BAREME', impot: null, optionFixee: true }));
    expect(envoye.option).toBe('BAREME');
    expect(texte(page, 'recap-impot')).toBe('Non calculé, non prélevé');
    expect(texte(page, 'mention-bareme')).toContain('2 000,00 € de gains imposables');
    expect(element(page, 'recap-abattement')).toBeNull();
    expect(texte(page, 'mention-option-fixee')).toContain('valable toute l\'année');
  });

  it('Option déjà fixée pour l’année : rappelée, sans nouveau choix ; envoyée telle quelle', async () => {
    const { page, jusquAuRecapitulatif } = await ouvrir(preparation({ optionPossible: true, optionFixee: 'BAREME' }));
    expect(texte(page, 'option-fixee')).toContain("barème de l'impôt sur le revenu");
    expect(element(page, 'option-fiscale')).toBeNull();
    expect((await jusquAuRecapitulatif()).option).toBe('BAREME');
  });

  it('Gestion libre : un seul support, dans la limite de son disponible ; autres gestions : pas de choix', async () => {
    const { page, rafraichir, saisir, jusquAuRecapitulatif } = await ouvrir();
    const liste = element(page, 'support') as HTMLSelectElement;
    liste.value = FE;
    liste.dispatchEvent(new Event('change'));
    await rafraichir();
    await saisir('16000');
    expect(texte(page, 'erreur-montant')).toContain('Montant disponible : 15 000 €');
    expect((await jusquAuRecapitulatif()).support).toBe(FE);
    TestBed.resetTestingModule();
    expect(element((await ouvrir(preparation({ mode: 'PILOTEE', supports: [] }))).page, 'support')).toBeNull();
  });

  it('Prix non quotidien et exécution l’année suivante : annoncés avant la signature', async () => {
    const { page, jusquAuRecapitulatif } = await ouvrir();
    await jusquAuRecapitulatif(rachat({
      aPartirDu: true, anneeSuivante: true, anneeExecution: 2027,
      virements: [
        { montant: 3000, net: 2896.8, delai: 'sous 3 jours ouvrés', plusTard: false },
        { montant: 7000, net: 6759.2, delai: 'selon la prochaine valeur liquidative (mensuelle)', plusTard: true },
      ],
    }));
    expect(texte(page, 'mention-virements')).toContain('plusieurs virements');
    expect(texte(page, 'mention-virements')).toContain('6 759,20 € plus tard, selon la prochaine valeur liquidative (mensuelle)');
    expect(texte(page, 'mention-annee')).toContain('exécuté en 2027');
  });

  it('Critère 16 : code faux affiché sous le champ ; code expiré : retour à la saisie avec un nouvel identifiant', async () => {
    const { http, page, rafraichir, jusquAuRecapitulatif, signer } = await ouvrir();
    const premier = await jusquAuRecapitulatif();
    (await signer()).flush({ message: 'Code incorrect' }, { status: 400, statusText: 'Refus' });
    await rafraichir();
    expect(texte(page, 'erreur-code')).toContain('Code incorrect');

    (await signer()).flush({ message: 'Code expiré' }, { status: 410, statusText: 'Refus' });
    http.expectOne(`${URL}/preparation?contrat=AV-1`).flush(preparation());
    await rafraichir();
    expect(texte(page, 'erreur')).toBe('Code expiré');
    expect((await jusquAuRecapitulatif()).id).not.toBe(premier.id);
  });

  it('Montants changés à la signature : message, retour à la saisie, disponible relu ; « Modifier » garde la saisie', async () => {
    const { http, page, rafraichir, cliquer, jusquAuRecapitulatif, signer } = await ouvrir();
    await jusquAuRecapitulatif();
    await cliquer('modifier');
    expect((element(page, 'montant') as HTMLInputElement).value).toBe('10000');
    await jusquAuRecapitulatif();
    (await signer()).flush({ message: 'Votre rachat a changé' }, { status: 409, statusText: 'Refus' });
    http.expectOne(`${URL}/preparation?contrat=AV-1`).flush(preparation({ disponible: 40000 }));
    await rafraichir();
    expect(texte(page, 'erreur')).toBe('Votre rachat a changé');
    expect(texte(page, 'disponible')).toContain('40 000,00');
  });

  it('Contrat refusé : seulement le message et « Réessayer »', async () => {
    const { http, page, rafraichir, cliquer } = await ouvrir(null);
    expect(texte(page, 'erreur')).toBe("Ce contrat n'est pas accessible.");
    expect(element(page, 'etape-saisie')).toBeNull();
    await cliquer('reessayer');
    http.expectOne(`${URL}/preparation?contrat=AV-1`).flush(preparation());
    await rafraichir();
    expect(element(page, 'etape-saisie')).not.toBeNull();
  });
});
