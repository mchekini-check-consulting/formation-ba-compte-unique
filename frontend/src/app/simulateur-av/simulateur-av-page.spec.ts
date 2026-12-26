import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';
import { taux } from '../simulateurs/page-simulateur';
import { SimulateurAvPage } from './simulateur-av-page';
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
  limites: { versementInitialMin: 100, versementMax: 10000000, dureeMinAns: 1, dureeMaxAns: 30, rendementMaxPct: 8, fraisMaxPct: 5, fraisVersementMaxPct: 5 },
  fiscalite: {
    debutValidite: '2018-01-01', tauxForfaitairePct: 12.8, tauxReduitPct: 7.5, abattementSeul: 4600, abattementCouple: 9200,
    seuilVersements: 150000, tauxPrelevementsSociauxPct: 17.2, ancienneteAns: 8,
  },
  mentions: MENTIONS,
};
const sortie = (anciennete: number, avant: boolean): ResultatAv['sortie'] => ({
  ancienneteAns: anciennete, gainsFondsEuros: 900, gainsUc: 1100, fraisVersement: 0, gainsSoumis: 1100, abattement: avant ? null : 4600, impot: avant ? 256 : 0,
  prelevementsSociaux: 189, capitalNet: 21555, anneesRestantes: avant ? 8 - anciennete : null, economieImpot: avant ? 256 : null,
});
const RESULTAT: ResultatAv = {
  versementsCumules: 19600, montantInvesti: 19600, capital: 22000, gains: 2400, fraisEstimes: 1250, partFondsEurosPct: 50,
  annees: Array.from({ length: 8 }, (_, i) => ({ annee: i + 1, verse: 11200 + i * 1200, gains: 100 * (i + 1), capital: 11300 + i * 1300 })),
  sortie: sortie(8, false),
};

async function ouvrir(dansEspace = false, hypotheses: object | null = HYPOTHESES, rempli = true) {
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
    champ.dispatchEvent(new Event('input', { bubbles: true }));
    champ.dispatchEvent(new Event('change', { bubbles: true }));
    await rafraichir();
  };
  const cliquer = async (test: string) => {
    el(test).click();
    await rafraichir();
  };
  const simuler = async () => {
    page.querySelector('[data-test="formulaire"]')!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  const choisirFrequence = async (code: string) => {
    const frequence = el<HTMLSelectElement>('frequence');
    frequence.value = code;
    frequence.dispatchEvent(new Event('change', { bubbles: true }));
    await rafraichir();
  };
  /** Scénario 1 d'AV-18 : 10 000 € puis 100 € par mois pendant 8 ans. */
  const remplir = async () => {
    await saisir('versement-initial', '10000');
    await choisirFrequence('MENSUELLE');
    await saisir('versement-programme', '100');
    await saisir('duree', '8');
  };
  if (hypotheses && rempli) {
    await remplir();
  }
  /** Clique sur « Simuler », répond au calcul et renvoie la demande envoyée ; nous : résultat avec les frais de la banque. */
  const calculer = async (resultat: object = RESULTAT, statut = 200, nous: object = resultat, ecart = 0) => {
    await simuler();
    const r = http.expectOne(`${URL}/simulations`);
    r.flush(statut === 200 ? { avecVosValeurs: resultat, avecNosFrais: nous, ecart } : resultat, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return r.request.body;
  };
  return { page, http, el, texte, saisir, cliquer, simuler, calculer, remplir, choisirFrequence, naviguer, rafraichir };
}

// CU-548 (AV-18) et CU-549 (AV-19) : simulateur d'assurance vie, scénarios Gherkin des deux stories.
describe('Simulateur d’assurance vie', () => {
  afterEach(() => effacerSimulation());

  it('AV-18 scénario 1 : 10 000 € + 100 €/mois, 8 ans, équilibré → versements, capital, gains, frais, hypothèses et mentions', async () => {
    const { http, texte, calculer, page } = await ouvrir();

    const demande = await calculer();

    expect(demande).toEqual({
      versementInitial: 10000, versementProgramme: 100, frequence: 'MENSUELLE', dureeAns: 8, profil: 'EQUILIBRE', partFondsEurosPct: null,
      rendementFondsEurosPct: 2.9, rendementUcPct: 4, fraisFondsEurosPct: 0.65, fraisUcPct: 0.85, fraisVersementPct: 0, couple: false,
    });
    expect(texte('vous-verse')).toBe('19 600 €');
    expect(texte('vous-capital')).toBe('22 000 €');
    expect(texte('gains')).toBe('2 400 €');
    expect(texte('vous-frais')).toBe('1 250 €');
    expect(texte('frais-versement-nous')).toBe('0 % de frais sur versement : chaque euro versé est investi.');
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

  it('AV-18 scénario 4 : 10 % de rendement → limites rappelées, aucun calcul ; « Revenir aux valeurs par défaut » remet les 5 champs', async () => {
    const { http, el, saisir, cliquer, simuler, calculer, page } = await ouvrir();

    await saisir('rendement-uc', '10');
    await saisir('frais-euros', '1');
    await saisir('frais-versement', '3');
    await simuler();

    expect(page.querySelector('[data-erreur="rendementUcPct"]')!.textContent!.replace(/\s+/g, ' ')).toContain('Le rendement doit être compris entre 0 et 8 %.');
    expect(el('rendement-uc').getAttribute('aria-invalid')).toBe('true');
    expect(el('rendement-uc').getAttribute('aria-describedby')).toBe('rendementUcPct-erreur aide-rendementUcPct');
    expect(document.activeElement).toBe(el('rendement-uc'));
    http.expectNone(`${URL}/simulations`);

    await cliquer('valeurs-par-defaut');
    expect(['rendement-euros', 'rendement-uc', 'frais-euros', 'frais-uc', 'frais-versement'].map((c) => el<HTMLInputElement>(c).value)).toEqual(['2,9', '4', '0,65', '0,85', '0']);
    expect(await calculer()).toMatchObject({ rendementFondsEurosPct: 2.9, rendementUcPct: 4, fraisFondsEurosPct: 0.65, fraisUcPct: 0.85, fraisVersementPct: 0 });
  });

  it('AV-18 scénario 5 : 35 ans ou 50 € → message de la limite, aucun résultat ; autres limites des champs', async () => {
    const { http, saisir, simuler, page } = await ouvrir();
    const erreur = (champ: string) => page.querySelector(`[data-erreur="${champ}"]`)?.textContent?.replace(/\s+/g, ' ').trim();

    await saisir('duree', '35');
    await saisir('versement-initial', '50');
    await saisir('versement-programme', '0');
    await saisir('frais-uc', '5,01');
    await saisir('frais-versement', '5,01');
    await saisir('rendement-euros', '');
    await simuler();

    expect(erreur('dureeAns')).toBe('La durée doit être comprise entre 1 et 30 ans.');
    expect(erreur('versementInitial')).toBe('Le versement initial doit être d’au moins 100 €.');
    expect(erreur('versementProgramme')).toBe('Saisissez un versement programmé supérieur à 0 €, ou choisissez « Aucune ».');
    expect(erreur('fraisUcPct')).toBe('Les frais doivent être compris entre 0 et 5 %.');
    expect(erreur('fraisVersementPct')).toBe('Les frais doivent être compris entre 0 et 5 %.');
    expect(erreur('rendementFondsEurosPct')).toBe('Le rendement doit être compris entre 0 et 8 %.');
    http.expectNone(`${URL}/simulations`);

    await saisir('versement-initial', '20000000');
    expect(erreur('versementInitial')).toBe('Le versement initial ne doit pas dépasser 10 000 000 €.');
    await saisir('versement-programme', '20000000');
    expect(erreur('versementProgramme')).toBe('Le versement programmé ne doit pas dépasser 10 000 000 €.');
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
    expect(lireSimulation()).toEqual({ versementInitial: 10000, versementProgramme: 100, frequence: 'MENSUELLE', dureeAns: 8 });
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

  // CU-708 : comparer avec l'offre d'une autre banque.
  it('CU-708 : champs vides au départ avec un exemple, fréquence « Aucune », aucun message ni calcul avant une action', async () => {
    const { http, el, page, texte } = await ouvrir(false, HYPOTHESES, false);

    expect(['versement-initial', 'versement-programme', 'duree'].map((c) => el<HTMLInputElement>(c).value)).toEqual(['', '', '']);
    expect(el<HTMLSelectElement>('frequence').value).toBe('AUCUNE');
    expect(page.querySelector('#aide-versementInitial')!.textContent!.replace(/\s+/g, ' ')).toBe('Exemple : 10 000. De 100 € à 10 000 000 €.');
    expect(page.querySelector('#aide-dureeAns')!.textContent).toBe('Exemple : 8. De 1 à 30 ans.');
    expect(page.querySelector('#aide-fraisVersementPct')!.textContent!.replace(/\s+/g, ' ')).toBe('Retirés de chaque versement avant son investissement. Entre 0 et 5 %.');
    expect(page.querySelector('#aide-rendementUcPct')!.textContent!.replace(/\s+/g, ' ')).toBe('Entre 0 et 8 %.');
    expect(el<HTMLInputElement>('frais-versement').value).toBe('0');
    expect(page.querySelectorAll('.erreur-champ')).toHaveLength(0);
    expect(texte('etat')).toBe('Remplissez le formulaire, puis cliquez sur « Simuler ».');
    http.expectNone(`${URL}/simulations`);
  });

  it('CU-708 : « Simuler » cliquable ; le premier champ à corriger reçoit le focus avec son message', async () => {
    const { el, simuler, saisir, page } = await ouvrir(false, HYPOTHESES, false);
    expect(el<HTMLButtonElement>('simuler').disabled).toBe(false);

    await simuler();
    expect(document.activeElement).toBe(el('versement-initial'));
    expect(page.querySelector('[data-erreur="versementInitial"]')!.textContent).toContain('au moins');

    await saisir('versement-initial', '10 000,50 €');
    expect(el<HTMLInputElement>('versement-initial').value).toBe('10000,50');
    await simuler();
    expect(document.activeElement).toBe(el('duree'));
  });

  it('CU-708 : fréquence « Aucune » → montant grisé, non compté, sans erreur', async () => {
    const { el, texte, page, choisirFrequence, calculer } = await ouvrir();
    await choisirFrequence('AUCUNE');

    expect(el<HTMLInputElement>('versement-programme').disabled).toBe(true);
    expect(page.querySelector('#aide-versementProgramme')!.textContent).toBe('Choisissez une fréquence pour saisir un montant.');
    expect(await calculer()).toMatchObject({ frequence: 'AUCUNE', versementProgramme: 0 });
    expect(texte('titre-resultat')).toBe('Résultat de votre simulation');
  });

  it('CU-708 : deux résultats, écart sans jugement ; frais de 5 % acceptés ; le titre du résultat reçoit le focus', async () => {
    const { el, saisir, calculer, texte, page } = await ouvrir();
    await saisir('frais-uc', '5');
    await saisir('frais-versement', '5');

    const demande = await calculer({ ...RESULTAT, capital: 20596, montantInvesti: 19012, fraisEstimes: 3230 }, 200, { ...RESULTAT, capital: 22800 }, 2204);

    expect(demande).toMatchObject({ fraisUcPct: 5, fraisVersementPct: 5 });
    expect(texte('offre-vous')).toContain('Capital estimé dans 8 ans20 596 €');
    expect(texte('vous-investi')).toBe('19 012 €');
    expect(texte('nous-capital')).toBe('22 800 €');
    expect(texte('offre-vous')).not.toContain('chaque euro versé est investi');
    expect(texte('ecart')).toBe('Écart entre les deux résultats : 2 204 €.');
    expect(document.activeElement).toBe(el('titre-resultat'));
    expect(page.querySelectorAll('[data-test="mention"]')).toHaveLength(3);
  });

  it('CU-708 : frais sur versement → frais déduits et gains soumis affichés, hypothèse adaptée ; à 0 %, rien de plus', async () => {
    const { el, texte, saisir, calculer } = await ouvrir();
    await calculer();
    expect(el('frais-deduits')).toBeNull();
    expect(el('gains-soumis')).toBeNull();
    expect(texte('hypotheses')).toContain('de prélèvements sociaux sur les gains des unités de compte.');

    await saisir('frais-versement', '3');
    await calculer({ ...RESULTAT, sortie: { ...sortie(8, false), gainsUc: 1174, fraisVersement: 588, gainsSoumis: 586, prelevementsSociaux: 101 } });
    expect(texte('sortie')).toContain('Frais sur versement déduits588 €Gains soumis aux prélèvements sociaux à la sortie586 €');
    expect(texte('prelevements')).toBe('101 €');
    expect(texte('hypotheses')).toContain('de prélèvements sociaux sur les gains des unités de compte, moins les frais sur versement.');
  });

  it('CU-708 : « (taux de l’année) » seulement avec le rendement par défaut du fonds en euros', async () => {
    const { texte, saisir, cliquer } = await ouvrir();
    await saisir('rendement-euros', '3,5');
    expect(texte('hypotheses')).toContain('fonds en euros 3,5 %, unités de compte');
    await cliquer('valeurs-par-defaut');
    expect(texte('hypotheses')).toContain('fonds en euros 2,9 % (taux de l’année)');
  });

  it('CU-708 : chaque champ changé retire le résultat et le dit ; aucun calcul sans clic', async () => {
    const { http, el, saisir, cliquer, choisirFrequence, calculer, texte } = await ouvrir();
    const changements: (() => Promise<void>)[] = [
      ...['versement-initial', 'versement-programme', 'duree', 'rendement-euros', 'rendement-uc', 'frais-euros', 'frais-uc', 'frais-versement']
        .map((c) => () => saisir(c, c === 'versement-initial' ? '2000' : '3')),
      () => choisirFrequence('TRIMESTRIELLE'), () => cliquer('mode-PRUDENT'), () => cliquer('couple'), () => cliquer('valeurs-par-defaut'),
      () => cliquer('mode-LIBRE'), () => saisir('part', '30'),
    ];
    for (const changer of changements) {
      await calculer();
      expect(el('resultat')).not.toBeNull();
      await changer();
      expect(el('resultat')).toBeNull();
      expect(texte('etat')).toBe('Vous avez changé une valeur. Relancez la simulation.');
    }
    http.expectNone(`${URL}/simulations`);
  });

  it('CU-708 : une réponse lente à une ancienne demande ne réaffiche jamais de résultat', async () => {
    const { http, el, saisir, simuler, rafraichir } = await ouvrir();
    await simuler();
    const lente = http.expectOne(`${URL}/simulations`);

    await saisir('duree', '9');
    expect(lente.cancelled).toBe(true);
    expect(el('resultat')).toBeNull();

    await simuler();
    http.expectOne(`${URL}/simulations`).flush({ avecVosValeurs: RESULTAT, avecNosFrais: RESULTAT, ecart: 0 });
    await rafraichir();
    expect(el('resultat')).not.toBeNull();
  });

  it('CU-708 : taux saisis gardés au changement de profil, même égaux aux nôtres ; puis valeurs par défaut', async () => {
    const { el, saisir, cliquer } = await ouvrir();
    const val = (c: string) => el<HTMLInputElement>(c).value;
    await saisir('frais-uc', '2');
    await saisir('rendement-uc', '4');

    await cliquer('mode-DYNAMIQUE');
    expect([val('frais-uc'), val('rendement-uc')]).toEqual(['2', '4']);

    await cliquer('valeurs-par-defaut');
    expect([val('frais-uc'), val('rendement-uc')]).toEqual(['0,85', '5']);
    await cliquer('mode-PRUDENT');
    expect(val('rendement-uc')).toBe('3');
  });
});
