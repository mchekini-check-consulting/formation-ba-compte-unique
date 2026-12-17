import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';
import { DELAI_RECALCUL_MS, SimulateurAvPage, taux } from './simulateur-av-page';
import { HypothesesAv, ResultatAv, effacerSimulation, lireSimulation } from './simulateur-av';

const URL = '/api/backend/simulateur-av';
const MENTIONS = ['Estimation non contractuelle.', 'Taux non garanti.', 'Les unités de compte présentent un risque de perte en capital.'];
const HYPOTHESES: HypothesesAv = {
  rendementFondsEurosPct: 2.9, dateTauxFondsEuros: '2026-01-01', fraisFondsEurosPct: 0.65, fraisFondsEurosProvisoires: true,
  profils: [
    { profil: 'PRUDENT', partFondsEurosPct: 75, rendementUcPct: 3, fraisUcPct: 0.85 },
    { profil: 'EQUILIBRE', partFondsEurosPct: 50, rendementUcPct: 4, fraisUcPct: 0.85 },
    { profil: 'DYNAMIQUE', partFondsEurosPct: 25, rendementUcPct: 5, fraisUcPct: 0.85 },
  ],
  gestionLibre: { profil: null, partFondsEurosPct: null, rendementUcPct: 4, fraisUcPct: 0.65 },
  rendementsUcProvisoires: true, fraisVersementPct: 0,
  limites: { versementInitialMin: 100, versementMax: 10000000, dureeMinAns: 1, dureeMaxAns: 30, rendementMaxPct: 8, fraisMaxPct: 3 },
  fiscalite: {
    debutValidite: '2018-01-01', tauxForfaitairePct: 12.8, tauxReduitPct: 7.5, abattementSeul: 4600, abattementCouple: 9200,
    seuilVersements: 150000, tauxPrelevementsSociauxPct: 17.2, ancienneteAns: 8,
  },
  mentions: MENTIONS,
};
const sortie = (anciennete: number, avant: boolean): ResultatAv['sortie'] => ({
  ancienneteAns: anciennete, gainsFondsEuros: 900, gainsUc: 1100, abattement: avant ? null : 4600, impot: avant ? 256 : 0,
  prelevementsSociaux: 189, capitalNet: 21555, anneesRestantes: avant ? 8 - anciennete : null, economieImpot: avant ? 256 : null,
});
const RESULTAT: ResultatAv = {
  versementsCumules: 19600, capital: 22000, gains: 2400, fraisEstimes: 1250, partFondsEurosPct: 50,
  annees: Array.from({ length: 8 }, (_, i) => ({ annee: i + 1, verse: 11200 + i * 1200, gains: 100 * (i + 1), capital: 11300 + i * 1300 })),
  sortie: sortie(8, false),
};

const attendre = () => new Promise((fin) => setTimeout(fin, DELAI_RECALCUL_MS + 50));

async function ouvrir(dansEspace = false, hypotheses: object | null = HYPOTHESES) {
  TestBed.configureTestingModule({
    imports: [SimulateurAvPage],
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter([]),
      { provide: ActivatedRoute, useValue: { snapshot: { data: dansEspace ? { dansEspace: true } : {} } } },
    ],
  });
  const fixture = TestBed.createComponent(SimulateurAvPage);
  const http = TestBed.inject(HttpTestingController);
  const router = TestBed.inject(Router);
  const naviguer = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
  const page = fixture.nativeElement as HTMLElement;
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  const chargement = http.expectOne(URL);
  if (hypotheses) {
    chargement.flush(hypotheses);
  } else {
    chargement.flush({ message: 'Le simulateur d’assurance vie sera bientôt disponible.' }, { status: 409, statusText: 'Conflict' });
  }
  await rafraichir();
  const el = <T extends HTMLElement>(test: string) => page.querySelector<T>(`[data-test="${test}"]`)!;
  const texte = (test: string) => page.querySelector(`[data-test="${test}"]`)?.textContent?.replace(/\s+/g, ' ').trim();
  const saisir = async (test: string, valeur: string) => {
    const champ = el<HTMLInputElement>(test);
    champ.value = valeur;
    champ.dispatchEvent(new Event('input'));
    await rafraichir();
  };
  const cliquer = async (test: string) => {
    el(test).click();
    await rafraichir();
  };
  /** Attend le recalcul (délai), répond au calcul et renvoie la demande envoyée. */
  const calculer = async (resultat: object = RESULTAT, statut = 200) => {
    await attendre();
    const r = http.expectOne(`${URL}/simulations`);
    r.flush(resultat, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return r.request.body;
  };
  return { page, http, el, texte, saisir, cliquer, calculer, naviguer, rafraichir };
}

// CU-548 (AV-18) et CU-549 (AV-19) : simulateur d'assurance vie, scénarios Gherkin des deux stories.
describe('Simulateur d’assurance vie', () => {
  afterEach(() => effacerSimulation());

  it('AV-18 scénario 1 : 10 000 € + 100 €/mois, 8 ans, équilibré → versements, capital, gains, frais, hypothèses et mentions', async () => {
    const { http, texte, calculer, page } = await ouvrir();

    const demande = await calculer();

    expect(demande).toEqual({
      versementInitial: 10000, versementProgramme: 100, frequence: 'MENSUELLE', dureeAns: 8, profil: 'EQUILIBRE', partFondsEurosPct: null,
      rendementFondsEurosPct: 2.9, rendementUcPct: 4, fraisFondsEurosPct: 0.65, fraisUcPct: 0.85, couple: false,
    });
    expect(texte('verse')).toBe('19 600 €');
    expect(texte('capital')).toBe('22 000 €');
    expect(texte('gains')).toBe('2 400 €');
    expect(texte('frais')).toBe('1 250 €');
    expect(texte('frais-versement')).toBe('0 % de frais sur versement : chaque euro versé est investi.');
    expect(texte('hypotheses')).toContain('Répartition : 50 % en fonds en euros, 50 % en unités de compte (gestion pilotée, profil équilibré)');
    expect(texte('hypotheses')).toContain('fonds en euros 2,9 % (taux de l’année), unités de compte 4 %');
    expect(texte('hypotheses')).toContain('abattement de 4 600 € (9 200 € pour un couple marié ou pacsé)');
    expect([...page.querySelectorAll('[data-test="mention"]')].map((m) => m.textContent)).toEqual(MENTIONS);
    expect(page.querySelectorAll('[data-test="tableau"] tbody tr')).toHaveLength(8);
    expect(page.querySelectorAll('svg.barres rect')).toHaveLength(16);
    expect(page.querySelector('svg.barres')!.getAttribute('aria-hidden')).toBe('true');
    http.verify();
  });

  it('AV-18 scénario 3 : profil dynamique → recalcul avec 25 % en fonds en euros, rendement et frais de son mode', async () => {
    const { el, cliquer, calculer, texte } = await ouvrir();
    await calculer();

    await cliquer('mode-DYNAMIQUE');
    const demande = await calculer({ ...RESULTAT, partFondsEurosPct: 25 });

    expect(demande).toMatchObject({ profil: 'DYNAMIQUE', partFondsEurosPct: null, rendementUcPct: 5, fraisUcPct: 0.85 });
    expect(texte('hypotheses')).toContain('25 % en fonds en euros, 75 % en unités de compte (gestion pilotée, profil dynamique)');
    expect(el<HTMLInputElement>('rendement-uc').value).toBe('5');
  });

  it('Gestion libre : curseur de répartition, frais de la gestion libre (0,65 %), libellés du mode de gestion', async () => {
    const { el, cliquer, calculer, saisir, page } = await ouvrir();
    await calculer();

    await cliquer('mode-LIBRE');
    await saisir('part', '30');
    const demande = await calculer();

    expect(demande).toMatchObject({ profil: null, partFondsEurosPct: 30, rendementUcPct: 4, fraisUcPct: 0.65 });
    expect(el('part').getAttribute('aria-valuetext')).toBe('30 % en fonds en euros, 70 % en unités de compte');
    expect(page.querySelector('label[for="fraisUcPct"]')!.textContent).toContain('gestion libre');
  });

  it('AV-18 scénario 4 : 10 % de rendement → « maximum 8 % », aucun recalcul ; « Revenir aux valeurs par défaut » remet les 4 champs', async () => {
    const { http, el, saisir, cliquer, calculer, page } = await ouvrir();
    await calculer();

    await saisir('rendement-uc', '10');
    await saisir('frais-euros', '1');
    await attendre();

    expect(page.querySelector('[data-erreur="rendementUcPct"]')!.textContent!.replace(/\s+/g, ' ')).toContain('Le rendement maximum est de 8 %.');
    expect(el('rendement-uc').getAttribute('aria-invalid')).toBe('true');
    expect(el('rendement-uc').getAttribute('aria-describedby')).toBe('rendementUcPct-erreur');
    expect(page.querySelector('[data-test="resultat"]')).toBeNull();
    http.expectNone(`${URL}/simulations`);

    await cliquer('valeurs-par-defaut');
    expect(['rendement-euros', 'rendement-uc', 'frais-euros', 'frais-uc'].map((c) => el<HTMLInputElement>(c).value)).toEqual(['2,9', '4', '0,65', '0,85']);
    expect(await calculer()).toMatchObject({ rendementFondsEurosPct: 2.9, rendementUcPct: 4, fraisFondsEurosPct: 0.65, fraisUcPct: 0.85 });
  });

  it('AV-18 scénario 5 : 35 ans ou 50 € → message de la limite, aucun résultat ; autres limites des champs', async () => {
    const { http, saisir, el, page } = await ouvrir();
    const erreur = (champ: string) => page.querySelector(`[data-erreur="${champ}"]`)?.textContent?.replace(/\s+/g, ' ').trim();

    await saisir('duree', '35');
    await saisir('versement-initial', '50');
    await saisir('versement-programme', '0');
    await saisir('frais-uc', '3,5');
    await saisir('rendement-euros', '-1');
    await attendre();

    expect(erreur('dureeAns')).toBe('La durée doit être comprise entre 1 et 30 ans.');
    expect(erreur('versementInitial')).toBe('Le versement initial doit être d’au moins 100 €.');
    expect(erreur('versementProgramme')).toBe('Saisissez un versement programmé supérieur à 0 €, ou choisissez « Aucun ».');
    expect(erreur('fraisUcPct')).toBe('Les frais maximum sont de 3 %.');
    expect(erreur('rendementFondsEurosPct')).toBe('Le rendement doit être compris entre 0 et 8 %.');
    expect(el<HTMLButtonElement>('simuler').disabled).toBe(true);
    expect(page.querySelector('[data-test="resultat"]')).toBeNull();
    http.expectNone(`${URL}/simulations`);

    await saisir('versement-initial', '20000000');
    expect(erreur('versementInitial')).toBe('Le versement initial ne doit pas dépasser 10 000 000 €.');
    await saisir('versement-programme', '20000000');
    expect(erreur('versementProgramme')).toBe('Le versement programmé ne doit pas dépasser 10 000 000 €.');
    await saisir('duree', 'abc');
    expect(erreur('dureeAns')).toBe('La durée doit être comprise entre 1 et 30 ans.');
  });

  it('Fréquence « Aucune » : pas de versement programmé envoyé ; bouton Simuler : calcul immédiat', async () => {
    const { http, el, page, rafraichir, calculer } = await ouvrir();
    await calculer();
    const frequence = el<HTMLSelectElement>('frequence');
    frequence.value = 'AUCUNE';
    frequence.dispatchEvent(new Event('change'));
    await rafraichir();
    expect(el<HTMLInputElement>('versement-programme').disabled).toBe(true);

    page.querySelector('[data-test="formulaire"]')!.dispatchEvent(new Event('submit'));
    const immediat = http.expectOne(`${URL}/simulations`);
    expect(immediat.request.body).toMatchObject({ frequence: 'AUCUNE', versementProgramme: 0 });
    immediat.flush(RESULTAT);
    await calculer();
  });

  it('AV-19 scénarios 2 et 3 : avant 8 ans, impôt et économie d’une sortie à 8 ans ; case couple envoyée', async () => {
    const { texte, saisir, cliquer, calculer, page } = await ouvrir();
    await calculer();

    await saisir('duree', '6');
    await cliquer('couple');
    const demande = await calculer({ ...RESULTAT, sortie: sortie(6, true) });

    expect(demande).toMatchObject({ dureeAns: 6, couple: true });
    expect(texte('impot')).toBe('256 €');
    expect(texte('prelevements')).toBe('189 €');
    expect(texte('capital-net')).toBe('21 555 €');
    expect(texte('economie')).toBe('En attendant 2 ans de plus, vous économiseriez 256 € d’impôt sur les mêmes gains.');
    expect(page.querySelector('[data-test="abattement"]')).toBeNull();
  });

  it('AV-19 scénario 1 : après 8 ans, abattement affiché et aucun message d’économie', async () => {
    const { texte, calculer, page } = await ouvrir();
    await calculer();

    expect(texte('abattement')).toBe('4 600 € de gains non imposés');
    expect(page.querySelector('[data-test="economie"]')).toBeNull();
  });

  it('AV-18 scénario 6 : visiteur, « Ouvrir mon assurance vie » garde la simulation dans le navigateur puis mène à la connexion', async () => {
    const { cliquer, calculer, naviguer, page } = await ouvrir();
    expect(page.querySelector('[data-test="me-connecter"]')).not.toBeNull();
    await calculer();

    await cliquer('ouvrir');

    expect(naviguer).toHaveBeenCalledWith(`/connexion?suite=${encodeURIComponent('/souscrire?produit=AV')}`);
    expect(lireSimulation()).toEqual({ versementInitial: 10000, versementProgramme: 100, frequence: 'MENSUELLE', dureeAns: 8, capital: 22000 });
  });

  it('Dans l’espace (cliente connectée) : gabarit de l’espace, « Ouvrir » mène directement à la souscription', async () => {
    const { cliquer, calculer, naviguer, page } = await ouvrir(true);
    expect(page.querySelector('[data-test="me-connecter"]')).toBeNull();
    expect(page.querySelector('.espace')).toBeNull();
    await calculer();

    await cliquer('ouvrir');

    expect(naviguer).toHaveBeenCalledWith('/souscrire?produit=AV');
  });

  it('Refus du serveur : message sous le champ (400), message de page (429), aucun résultat', async () => {
    const { calculer, saisir, page, texte } = await ouvrir();
    await calculer({ message: 'Vérifiez les champs signalés.', champs: { dureeAns: 'La durée doit être comprise entre 1 et 25 ans.' } }, 400);
    expect(page.querySelector('[data-erreur="dureeAns"]')!.textContent).toContain('entre 1 et 25 ans');
    expect(page.querySelector('[data-test="resultat"]')).toBeNull();

    await saisir('duree', '9');
    await calculer({ message: 'Trop de simulations en peu de temps : réessayez dans une minute.', champs: {} }, 429);
    expect(texte('erreur-page')).toBe('Trop de simulations en peu de temps : réessayez dans une minute.');
  });

  it('Simulateur indisponible (interrupteur désactivé) : message et « Réessayer »', async () => {
    const { texte, cliquer, http } = await ouvrir(false, null);
    expect(texte('erreur-page')).toBe('Le simulateur d’assurance vie sera bientôt disponible.');

    await cliquer('reessayer');
    http.expectOne(URL).flush(null, { status: 500, statusText: 'Erreur' });
  });

  it('Taux affichés : entier sans décimale, sinon deux décimales', () => {
    expect(taux(0)).toBe('0\u00a0%');
    expect(taux(2.9)).toBe('2,90\u00a0%');
  });
});
