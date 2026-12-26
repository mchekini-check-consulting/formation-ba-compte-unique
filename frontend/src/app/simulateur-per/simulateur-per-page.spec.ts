import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';
import { SimulateurPerPage, palier } from './simulateur-per-page';
import { HypothesesPer, ResultatPer, effacerSimulationPer, lireSimulationPer } from './simulateur-per';

const URL = '/api/backend/simulateur-per';
const MENTIONS = ['Estimation non contractuelle.', 'Taux non garanti.', 'Les unités de compte présentent un risque de perte en capital.',
  'Votre épargne est bloquée jusqu’à la retraite, sauf cas de déblocage anticipé.'];
const HYPOTHESES: HypothesesPer = {
  anneeEnCours: 2026, rendementFondsEurosPct: 2.9, dateTauxFondsEuros: '2026-01-01', fraisFondsEurosPct: 0.7,
  profils: [
    { profil: 'PRUDENT', partFondsEurosPct: 75, rendementUcPct: 3, fraisUcPct: 0.9 },
    { profil: 'EQUILIBRE', partFondsEurosPct: 50, rendementUcPct: 4, fraisUcPct: 0.9 },
    { profil: 'DYNAMIQUE', partFondsEurosPct: 25, rendementUcPct: 5, fraisUcPct: 0.9 },
  ],
  gestionLibre: { profil: null, partFondsEurosPct: null, rendementUcPct: 4, fraisUcPct: 0.7 },
  grille: [
    { profil: 'EQUILIBRE', anneesMin: 10, partSecuriseePct: 50 },
    { profil: 'EQUILIBRE', anneesMin: 5, partSecuriseePct: 50 },
    { profil: 'EQUILIBRE', anneesMin: 2, partSecuriseePct: 60 },
    { profil: 'EQUILIBRE', anneesMin: 0, partSecuriseePct: 80 },
  ],
  provisoires: true, tauxConversionPct: { 62: 3.8, 64: 4 }, plafondMinimum: 4710, tmis: [0, 11, 30, 41, 45], fraisVersementPct: 0,
  limites: { ageActuelMin: 18, ageActuelMax: 75, ageDepartMin: 62, ageDepartMax: 75, ageDepartDefaut: 64, versementMax: 10000000, rendementMaxPct: 8, fraisMaxPct: 5, fraisVersementMaxPct: 5 },
  fiscalite: {
    debutValidite: '2026-01-01', passParAnnee: '2025=47100;2026=48060', reportParAnneePlafond: '2000=3;2026=5', tauxPlafondPct: 10, passMax: 8,
    ageLimiteDeduction: 70, tauxForfaitairePct: 12.8, tauxPrelevementsSociauxPct: 18.6, abattementRentePct: 10, fractionRenteParAge: '0=70;50=50;60=40;70=30',
  },
  mentions: MENTIONS,
};
const BILAN = { economies: 1500, economiesPartCapital: 1500, impotVersements: 550, gainFiscalReel: 950, rendementNetAnnuelPct: 3.1 };
const RESULTAT: ResultatPer = {
  versementsCumules: 5000, versementsDeduits: 5000, versementsNonDeduits: 0, montantInvesti: 5000, capital: 5700, gains: 700, fraisEstimes: 90,
  economiesImpot: 1500, effortReel: 3500, impotPremiereAnnee: null,
  annees: [{ annee: 2026, age: 40, verse: 5000, deduit: 5000, nonDeduit: 0, economie: 1500, partFondsEurosPct: 50, palier: 10, capital: 5010 }],
  plafondsRestants: [{ annee: 2026, montant: 1000, jusquEn: 2031 }],
  messages: [{ code: 'RESTE_ANNEE', texte: 'Il vous reste jusqu’au 31/12/2026 pour utiliser votre plafond 2026.' },
    { code: 'DETAILLER_PLAFONDS', texte: 'Détailler mes plafonds par année (voir mon avis d’imposition)' }],
  sortie: {
    type: 'CAPITAL', partCapitalPct: 100,
    capital: { montant: 5700, impotVersements: 550, impotGains: 90, prelevementsGains: 130, optionBareme: 207, capitalNet: 4930 },
    rente: null, bilan: BILAN,
  },
};

async function ouvrir(dansEspace = false, hypotheses: object | null = HYPOTHESES, rempli = true) {
  TestBed.configureTestingModule({
    imports: [SimulateurPerPage],
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      provideRouter([]),
      { provide: ActivatedRoute, useValue: { snapshot: { data: dansEspace ? { dansEspace: true } : {} } } },
    ],
  });
  const fixture = TestBed.createComponent(SimulateurPerPage);
  const http = TestBed.inject(HttpTestingController);
  const naviguer = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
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
    chargement.flush({ message: 'Le simulateur PER sera bientôt disponible.' }, { status: 409, statusText: 'Conflict' });
  }
  await rafraichir();
  const el = <T extends HTMLElement>(test: string) => page.querySelector<T>(`[data-test="${test}"]`)!;
  const texte = (test: string) => page.querySelector(`[data-test="${test}"]`)?.textContent?.replace(/\s+/g, ' ').trim();
  /** Texte de toute la page, espaces insécables compris ramenés à une espace. */
  const tout = () => page.textContent!.replace(/\s+/g, ' ');
  const saisir = async (test: string, valeur: string) => {
    const champ = el<HTMLInputElement>(test);
    champ.value = valeur;
    champ.dispatchEvent(new Event('input', { bubbles: true }));
    champ.dispatchEvent(new Event('change', { bubbles: true }));
    await rafraichir();
  };
  const choisir = async (test: string, valeur: string) => {
    const champ = el<HTMLSelectElement>(test);
    champ.value = valeur;
    champ.dispatchEvent(new Event('change'));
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
  /** 40 ans, 5 000 € puis 100 € par mois ; âge de départ et plafond proposés. */
  const remplir = async () => {
    await saisir('age-actuel', '40');
    await saisir('versement-initial', '5000');
    await saisir('versement-mensuel', '100');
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
  return { page, http, el, texte, tout, saisir, choisir, cliquer, simuler, calculer, naviguer, rafraichir };
}

// CU-555 (PER-27), CU-556 (PER-28), CU-557 (PER-29) : simulateur PER, scénarios Gherkin des trois stories.
describe('Simulateur PER', () => {
  afterEach(() => effacerSimulationPer());

  it('PER-27 : 5 000 € versés, plafond 6 000 €, TMI 30 % → économie 1 500 €, effort réel 3 500 €, hypothèses et 4 mentions', async () => {
    const { saisir, texte, calculer, page } = await ouvrir();
    await saisir('versement-mensuel', '0');
    await saisir('plafond', '6000');

    const demande = await calculer();

    expect(demande).toMatchObject({
      ageActuel: 40, ageDepart: 64, versementInitial: 5000, versementMensuel: 0, versementAnnuel: 0, plafondAnnee: 6000,
      plafondsDetailles: false, reports: [], tmi: 30, modePrecis: false, profil: 'EQUILIBRE', partFondsEurosPct: null,
      rendementFondsEurosPct: 2.9, rendementUcPct: 4, fraisFondsEurosPct: 0.7, fraisUcPct: 0.9, fraisVersementPct: 0, sortie: 'CAPITAL', partCapitalPct: null, tmiRetraite: 11,
    });
    expect(texte('economies')).toBe('1 500 €');
    expect(texte('effort')).toContain('3 500 €');
    expect(texte('deduits')).toBe('5 000 €');
    expect(texte('frais-versement-nous')).toContain('0 % de frais sur versement');
    expect(texte('hypotheses')).toContain('votre âge augmente d’un an au 1er janvier');
    expect(texte('grille')).toContain('La part à faible risque est simulée au rendement du fonds en euros');
    expect(texte('grille')).toContain('80 % à moins de 2 ans du départ');
    expect(texte('hypothese-plafonds')).toContain('ne vaut que pour 2026');
    expect([...page.querySelectorAll('[data-test="mention"]')].map((m) => m.textContent)).toEqual(MENTIONS);
    expect(page.querySelector('table caption')).toBeTruthy();
    // Recette 17/12 : le tableau qui défile reçoit le focus au clavier et porte un nom.
    const defilement = page.querySelector('[data-test="defilement"]')!;
    expect([defilement.getAttribute('tabindex'), defilement.getAttribute('role'), defilement.getAttribute('aria-label')])
      .toEqual(['0', 'region', 'Détail année par année']);
    expect(texte('impot-avant')).toBeUndefined();
  });

  it('PER-27 : messages du calcul ; plafond restant de l’année et lien « Détailler mes plafonds » (pas d’alerte d’expiration)', async () => {
    const { texte, calculer, cliquer, el } = await ouvrir();
    await calculer();

    expect(texte('message-RESTE_ANNEE')).toBe('Il vous reste jusqu’au 31/12/2026 pour utiliser votre plafond 2026.');
    expect(texte('detailler')).toBe('Détailler mes plafonds par année (voir mon avis d’imposition)');
    expect(texte('message-DETAILLER_PLAFONDS')).toBeUndefined();
    expect(texte('plafonds-restants')).toContain('1 000 € de plafond 2026, reportables jusqu’en 2031');

    await cliquer('detailler');

    // Report de 3 ans jusqu'à 2025 : 2023, 2024 et 2025 encore utilisables en 2026.
    expect(el('report-2022')).toBeNull();
    expect(el('report-2023')).toBeTruthy();
    expect(el('report-2025')).toBeTruthy();
  });

  it('PER-28 : plafonds détaillés par année → reports envoyés, alerte d’expiration affichée', async () => {
    const { cliquer, saisir, calculer, texte } = await ouvrir();
    await cliquer('detailler');
    await saisir('plafond', '5000');
    await saisir('report-2023', '1000');
    await saisir('report-2024', '2000');
    await saisir('versement-initial', '3000');

    const demande = await calculer({
      ...RESULTAT, messages: [{ code: 'PLAFOND_PERDU', texte: '1 000 € de plafond 2023 seront perdus au 31/12/2026.' }],
    });

    expect(demande).toMatchObject({ plafondsDetailles: true, plafondAnnee: 5000, reports: [{ annee: 2023, montant: 1000 }, { annee: 2024, montant: 2000 }] });
    expect(texte('message-PLAFOND_PERDU')).toBe('1 000 € de plafond 2023 seront perdus au 31/12/2026.');
    expect(texte('hypothese-plafonds')).toContain('le plafond 2026 non utilisé est reporté');
  });

  it('PER-28 : mode précis → revenu et parts envoyés, mention hors décote ; revenu manquant → aucun calcul', async () => {
    const { cliquer, saisir, simuler, calculer, texte, http } = await ouvrir();
    await cliquer('mode-precis');
    await saisir('revenu-imposable', '');
    await simuler();

    expect(texte('formulaire')).toContain('Saisissez le revenu net imposable de votre foyer.');
    http.expectNone(`${URL}/simulations`);

    await saisir('revenu-imposable', '40000');
    const demande = await calculer({ ...RESULTAT, impotPremiereAnnee: { annee: 2026, impotAvant: 4600, impotApres: 3100 } });
    expect(demande).toMatchObject({ modePrecis: true, revenuImposable: 40000, parts: 1, tmi: 30 });
    expect(texte('impot-avant')).toBe('4 600 €');
    expect(texte('impot-apres')).toBe('3 100 €');
    expect(texte('detail')).toContain('Impôt avant versement (2026)');
    expect(texte('mention-precis')).toContain('hors décote et plafonnement du quotient familial');
  });

  it('PER-28 : limites des champs (âges, rendement, frais) → messages et aucun résultat', async () => {
    const { saisir, simuler, el, http, tout } = await ouvrir();
    await saisir('age-actuel', '17');
    await saisir('age-depart', '61');
    await saisir('rendement-uc', '9');
    await saisir('frais-euros', '5,01');
    await saisir('frais-versement', '5,01');
    await simuler();

    const messages = tout();
    expect(messages).toContain('Votre âge doit être compris entre 18 et 75 ans.');
    expect(messages).toContain('L’âge de départ doit être compris entre 62 et 75 ans.');
    expect(messages).toContain('Le rendement doit être compris entre 0 et 8 %.');
    expect(messages.split('Les frais doivent être compris entre 0 et 5 %.')).toHaveLength(3);
    expect(el('resultat')).toBeNull();
    http.expectNone(`${URL}/simulations`);

    await saisir('age-actuel', '66');
    await saisir('age-depart', '65');
    expect(tout()).toContain('L’âge de départ doit être supérieur à votre âge actuel.');
  });

  it('refus du serveur → message sous le champ ; autre refus → message de page', async () => {
    const { calculer, tout, saisir, texte } = await ouvrir();
    await calculer({ champs: { versementInitial: 'Le versement initial ne doit pas dépasser 10 000 000 €.' } }, 400);
    expect(tout()).toContain('Le versement initial ne doit pas dépasser 10 000 000 €.');

    await saisir('versement-initial', '4000');
    await calculer({ message: 'Trop de simulations. Réessayez dans une minute.' }, 429);
    expect(texte('erreur-page')).toBe('Trop de simulations. Réessayez dans une minute.');
  });

  it('PER-29 : sortie mixte → part en capital et TMI de retraite envoyées, capital, rente et bilan affichés', async () => {
    const { cliquer, saisir, choisir, calculer, texte } = await ouvrir();
    await cliquer('sortie-MIXTE');
    await saisir('part-capital', '40');
    await choisir('tmi-retraite', '30');

    const demande = await calculer({
      ...RESULTAT,
      sortie: {
        type: 'MIXTE', partCapitalPct: 40,
        bilan: { economies: 9693, economiesPartCapital: 3877, impotVersements: 1422, gainFiscalReel: 2455, rendementNetAnnuelPct: 3.1 },
        capital: { montant: 2280, impotVersements: 600, impotGains: 36, prelevementsGains: 52, optionBareme: 136, capitalNet: 1592 },
        rente: { capitalConverti: 3420, tauxConversionPct: 4, renteBrute: 137, impot: 37, prelevementsSociaux: 10, renteNette: 90, renteNetteMensuelle: 8 },
      },
    });

    expect(demande).toMatchObject({ sortie: 'MIXTE', partCapitalPct: 40, tmiRetraite: 30 });
    expect(texte('sortie')).toContain('Partie en capital (40 %)');
    expect(texte('capital-net')).toBe('1 592 €');
    expect(texte('nous-capital-net')).toBe('1 592 €');
    expect(texte('nous-rente-nette')).toBe('8 €');
    expect(texte('rente-nette')).toContain('90 € par an');
    expect(texte('rente-nette')).toContain('8 € par mois');
    expect(texte('economies-capital')).toBe('3 877 €');
    expect(texte('bilan')).toContain('Gain fiscal réel (partie en capital)');
    expect(texte('gain-fiscal')).toBe('2 455 €');
    expect(texte('rendement-net')).toBe('3,10 %');
  });

  it('PER-27 : gestion libre → curseur, rendement et frais de la gestion libre ; « Revenir aux valeurs par défaut »', async () => {
    const { cliquer, saisir, calculer, el } = await ouvrir();
    await cliquer('mode-LIBRE');
    await saisir('part', '30');
    await saisir('rendement-euros', '5');

    expect(el<HTMLInputElement>('frais-uc').value).toBe('0,7');
    await cliquer('valeurs-par-defaut');
    expect(el<HTMLInputElement>('rendement-euros').value).toBe('2,9');
    const demande = await calculer();
    expect(demande).toMatchObject({ profil: null, partFondsEurosPct: 30, rendementUcPct: 4, fraisUcPct: 0.7, rendementFondsEurosPct: 2.9 });
  });

  it('« Ouvrir mon PER » (visiteur) : simulation gardée sans revenu ni plafond, puis connexion vers la souscription PER', async () => {
    const { calculer, cliquer, naviguer } = await ouvrir();
    await calculer();

    await cliquer('ouvrir');

    expect(lireSimulationPer()).toEqual({ versementInitial: 5000, versementMensuel: 100, versementAnnuel: 0, ageDepart: 64 });
    expect(JSON.stringify(localStorage)).not.toContain('plafond');
    expect(naviguer).toHaveBeenCalledWith('/connexion?suite=%2Fsouscrire%3Fproduit%3DPER');
  });

  it('Espace : plafond et TMI repris de « Ma situation fiscale » (modifiables) ; « Ouvrir mon PER » va à la souscription', async () => {
    const { http, el, texte, rafraichir, calculer, cliquer, naviguer } = await ouvrir(true);
    http.expectOne('/api/backend/situation-fiscale').flush({ enVigueur: { plafondEuros: 9000, tmi: 41 }, plafondRestant: 7500 });
    await rafraichir();

    expect(el<HTMLInputElement>('plafond').value).toBe('7500');
    expect(el<HTMLSelectElement>('tmi').value).toBe('41');
    expect(texte('situation-reprise')).toContain('Repris de « Ma situation fiscale »');
    expect(texte('situation-non-reprise')).toBeUndefined();
    expect(el('me-connecter')).toBeNull();
    const demande = await calculer();
    expect(demande).toMatchObject({ plafondAnnee: 7500, tmi: 41 });

    await cliquer('ouvrir');
    expect(naviguer).toHaveBeenCalledWith('/souscrire?produit=PER');
  });

  it('Espace : situation fiscale indisponible (409 « bientôt disponible ») ou vide → valeurs par défaut et message', async () => {
    const { http, el, rafraichir, texte } = await ouvrir(true);
    http.expectOne('/api/backend/situation-fiscale').flush({ message: 'Bientôt disponible.' }, { status: 409, statusText: 'Conflict' });
    await rafraichir();
    expect(el<HTMLInputElement>('plafond').value).toBe('4710');
    expect(texte('situation-reprise')).toBeUndefined();
    expect(texte('situation-non-reprise')).toBe('Votre situation fiscale n’a pas pu être reprise : saisissez votre plafond.');
    TestBed.resetTestingModule();

    const vide = await ouvrir(true);
    vide.http.expectOne('/api/backend/situation-fiscale').flush({ enVigueur: null, plafondRestant: null });
    await vide.rafraichir();
    expect(vide.texte('situation-non-reprise')).toBe('Votre situation fiscale n’a pas pu être reprise : saisissez votre plafond.');
  });

  it('simulateur indisponible → message et bouton « Réessayer »', async () => {
    const { texte, el } = await ouvrir(false, null);
    expect(texte('erreur-page')).toBe('Le simulateur PER sera bientôt disponible.');
    expect(el('reessayer')).toBeTruthy();
  });

  it('palier : valeur de la clé la plus grande qui ne dépasse pas', () => {
    expect(palier('2000=3;2026=5', 2025)).toBe(3);
    expect(palier('2000=3;2026=5', 2026)).toBe(5);
    expect(palier('2000=3;2026=5', 1990)).toBe(3);
  });

  // CU-708 : comparer avec l'offre d'une autre banque ou d'un autre assureur.
  it('CU-708 : âge et montants vides avec un exemple, âge de départ et plafond proposés, aucun message', async () => {
    const { http, el, page, texte } = await ouvrir(false, HYPOTHESES, false);
    const val = (c: string) => el<HTMLInputElement>(c).value;

    expect(['age-actuel', 'versement-initial', 'versement-mensuel', 'versement-annuel'].map(val)).toEqual(['', '', '', '']);
    expect([val('age-depart'), val('plafond'), val('frais-versement')]).toEqual(['64', '4710', '0']);
    expect(page.querySelector('#aide-ageActuel')!.textContent).toBe('Exemple : 40. De 18 à 75 ans.');
    expect(page.querySelector('#aide-fraisVersementPct')!.textContent!.replace(/\s+/g, ' ')).toContain('Entre 0 et 5 %.');
    expect(page.querySelectorAll('.erreur-champ')).toHaveLength(0);
    expect(texte('etat')).toBe('Remplissez le formulaire, puis cliquez sur « Simuler ».');
    http.expectNone(`${URL}/simulations`);
  });

  it('CU-708 : aucun versement → « Saisissez au moins un versement. », focus sur le versement initial', async () => {
    const { el, saisir, simuler, page, http } = await ouvrir(false, HYPOTHESES, false);
    await saisir('age-actuel', '40');
    await simuler();

    expect(document.activeElement).toBe(el('versement-initial'));
    expect(page.querySelector('[data-erreur="versementInitial"]')!.textContent).toContain('Saisissez au moins un versement.');
    http.expectNone(`${URL}/simulations`);
  });

  it.each([
    ['CAPITAL', ['capital-net']], ['RENTE', ['rente-nette']], ['MIXTE', ['capital-net', 'rente-nette']],
  ])('CU-708 : sortie %s → les deux résultats avec leur montant net, écart, économie d’impôt une seule fois', async (type, nets) => {
    const { cliquer, saisir, calculer, texte, page, el } = await ouvrir();
    await cliquer(`sortie-${type}`);
    await saisir('frais-versement', '5');
    if (type === 'MIXTE') {
      await saisir('part-capital', '35');
    }
    const avec = (capital: number, net: number) => ({
      ...RESULTAT, capital, sortie: {
        type, partCapitalPct: 40, bilan: BILAN,
        capital: type === 'RENTE' ? null : { ...RESULTAT.sortie.capital!, capitalNet: net },
        rente: type === 'CAPITAL' ? null : { capitalConverti: 3420, tauxConversionPct: 4, renteBrute: 137, impot: 37, prelevementsSociaux: 10, renteNette: 90, renteNetteMensuelle: net / 100 },
      },
    });

    expect(await calculer(avec(5200, 4500), 200, avec(5700, 4900), 500)).toMatchObject({ sortie: type, fraisVersementPct: 5 });

    expect([texte('vous-capital'), texte('nous-capital')]).toEqual(['5 200 €', '5 700 €']);
    expect(texte('offre-nous')).toContain('Capital estimé à 64 ans');
    if (type !== 'RENTE') {
      expect(texte('offre-vous')).toContain(type === 'MIXTE' ? 'Capital net après impôt (partie en capital, 35 %)4 500 €' : 'Capital net après impôt4 500 €');
    }
    expect(texte('ecart')).toBe('Écart entre les deux résultats : 500 €.');
    for (const net of ['capital-net', 'rente-nette']) {
      expect(page.querySelectorAll(`[data-test="vous-${net}"], [data-test="nous-${net}"]`)).toHaveLength(nets.includes(net) ? 2 : 0);
    }
    expect(page.querySelectorAll('[data-test="economies"]')).toHaveLength(1);
    expect(document.activeElement).toBe(el('titre-resultat'));
  });

  it('CU-708 : « (taux de l’année) » seulement avec le rendement par défaut du fonds en euros', async () => {
    const { texte, saisir, cliquer } = await ouvrir();
    expect(texte('hypotheses')).toContain('(taux de l’année)');
    await saisir('rendement-euros', '3,5');
    expect(texte('hypotheses')).not.toContain('(taux de l’année)');
    await cliquer('valeurs-par-defaut');
    expect(texte('hypotheses')).toContain('(taux de l’année)');
  });

  it('CU-708 : chaque champ changé retire le résultat et le dit ; aucun calcul sans clic', async () => {
    const { http, el, saisir, choisir, cliquer, calculer, texte } = await ouvrir();
    const changements: (() => Promise<void>)[] = [
      () => saisir('age-actuel', '41'), () => saisir('age-depart', '65'), () => saisir('versement-initial', '6000'), () => saisir('versement-mensuel', '50'),
      () => saisir('versement-annuel', '10'), () => saisir('plafond', '5000'), () => saisir('revenu-pro', '40000'), () => choisir('tmi', '11'),
      ...['rendement-euros', 'rendement-uc', 'frais-euros', 'frais-uc', 'frais-versement'].map((c) => () => saisir(c, '3')),
      () => cliquer('mode-PRUDENT'), () => cliquer('valeurs-par-defaut'), () => choisir('tmi-retraite', '30'), () => cliquer('sortie-RENTE'),
      () => cliquer('detailler'), () => saisir('report-2023', '100'),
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

  it('CU-708 : réponse lente ignorée ; frais saisis gardés au changement de profil', async () => {
    const { http, el, saisir, simuler, cliquer } = await ouvrir();
    await saisir('frais-uc', '2');
    await simuler();
    const lente = http.expectOne(`${URL}/simulations`);
    await cliquer('mode-DYNAMIQUE');

    expect(lente.cancelled).toBe(true);
    expect(el('resultat')).toBeNull();
    expect([el<HTMLInputElement>('frais-uc').value, el<HTMLInputElement>('rendement-uc').value]).toEqual(['2', '5']);
  });
});
