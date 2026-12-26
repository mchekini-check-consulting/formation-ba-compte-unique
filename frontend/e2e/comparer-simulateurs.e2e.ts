import { type Page, expect, test } from '@playwright/test';

// CU-708 : comparer avec l'offre d'une autre banque, simulateurs assurance vie et PER, au clavier, à 320, 768 et 1 280 px,
// visiteur et cliente connectée ; puis souscription : aucun frais simulé n'est gardé ni envoyé. Backends simulés.

const PROFILS = [['PRUDENT', 75, 3], ['EQUILIBRE', 50, 4], ['DYNAMIQUE', 25, 5]]
  .map(([profil, partFondsEurosPct, rendementUcPct]) => ({ profil, partFondsEurosPct, rendementUcPct, fraisUcPct: 0.85 }));
const COMMUN = {
  rendementFondsEurosPct: 2.9, dateTauxFondsEuros: '2026-01-01', fraisFondsEurosPct: 0.65, profils: PROFILS, fraisVersementPct: 0,
  gestionLibre: { profil: null, partFondsEurosPct: null, rendementUcPct: 4, fraisUcPct: 0.65 }, mentions: ['Estimation non contractuelle.'],
};
const MAXIMUMS = { versementMax: 10_000_000, rendementMaxPct: 8, fraisMaxPct: 5, fraisVersementMaxPct: 5 };

interface Cas {
  produit: 'av' | 'per';
  adresse: string;
  hypotheses: object;
  resultat: (capital: number) => object;
  /** Champs obligatoires, dans l'ordre de la page. */
  champs: [string, string][];
  garde: object;
}

const CAS: Cas[] = [
  {
    produit: 'av', adresse: '/simulateur-assurance-vie',
    hypotheses: { ...COMMUN, fraisFondsEurosProvisoires: true, rendementsUcProvisoires: true, limites: { ...MAXIMUMS, versementInitialMin: 100, dureeMinAns: 1, dureeMaxAns: 30 },
      fiscalite: { debutValidite: '2018-01-01', tauxForfaitairePct: 12.8, tauxReduitPct: 7.5, abattementSeul: 4600, abattementCouple: 9200, seuilVersements: 150_000, tauxPrelevementsSociauxPct: 17.2, ancienneteAns: 8 } },
    resultat: (capital) => ({ versementsCumules: 10_000, montantInvesti: 9_600, capital, gains: capital - 10_000, fraisEstimes: 2_000, partFondsEurosPct: 50,
      annees: [{ annee: 1, verse: 10_000, gains: 0, capital: 10_000 }],
      sortie: { ancienneteAns: 8, gainsFondsEuros: 300, gainsUc: 400, abattement: 4_600, impot: 0, prelevementsSociaux: 69, capitalNet: capital - 69, anneesRestantes: null, economieImpot: null } }),
    champs: [['versement-initial', '10000'], ['duree', '8']],
    garde: { versementInitial: 10_000, versementProgramme: 0, frequence: 'AUCUNE', dureeAns: 8 },
  },
  {
    produit: 'per', adresse: '/simulateur-per',
    hypotheses: { ...COMMUN, anneeEnCours: 2026, grille: [], provisoires: true, tauxConversionPct: { 64: 4 }, plafondMinimum: 4_710, tmis: [0, 11, 30, 41, 45],
      limites: { ...MAXIMUMS, ageActuelMin: 18, ageActuelMax: 75, ageDepartMin: 62, ageDepartMax: 75, ageDepartDefaut: 64 },
      fiscalite: { debutValidite: '2026-01-01', passParAnnee: '2026=48060', reportParAnneePlafond: '2000=3;2026=5', tauxPlafondPct: 10, passMax: 8, ageLimiteDeduction: 70,
        tauxForfaitairePct: 12.8, tauxPrelevementsSociauxPct: 18.6, abattementRentePct: 10, fractionRenteParAge: '0=70;60=40' } },
    resultat: (capital) => ({ versementsCumules: 10_000, versementsDeduits: 4_710, versementsNonDeduits: 5_290, montantInvesti: 9_600, capital, gains: capital - 10_000,
      fraisEstimes: 2_000, economiesImpot: 1_413, effortReel: 8_587, impotPremiereAnnee: null, plafondsRestants: [], messages: [],
      annees: [{ annee: 2026, age: 40, verse: 10_000, deduit: 4_710, nonDeduit: 5_290, economie: 1_413, partFondsEurosPct: 50, palier: null, capital: 10_000 }],
      sortie: { type: 'CAPITAL', partCapitalPct: 100, rente: null,
        capital: { montant: capital, impotVersements: 518, impotGains: 100, prelevementsGains: 140, optionBareme: 220, capitalNet: capital - 758 },
        bilan: { economies: 1_413, economiesPartCapital: 1_413, impotVersements: 518, gainFiscalReel: 895, rendementNetAnnuelPct: 1.2 } } }),
    champs: [['age-actuel', '40'], ['versement-initial', '10000']],
    garde: { versementInitial: 10_000, versementMensuel: 0, versementAnnuel: 0, ageDepart: 64 },
  },
];

const el = (page: Page, nom: string) => page.locator(`[data-test="${nom}"]`);

async function preparer(page: Page, cas: Cas, connectee: boolean) {
  let cliente = connectee ? '12345678' : null;
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  await page.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ status: 200, json: { 'simulateur-av': true, 'simulateur-per': true } }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill(cliente ? { status: 200, json: { identifiant: cliente, expireDansSecondes: 600 } } : { status: 401, json: {} }));
  }
  await page.route('**/api/backend/connexion', (route) => {
    cliente = route.request().postDataJSON().identifiant;
    return route.fulfill({ status: 200, json: { identifiant: cliente } });
  });
  await page.route(`**/api/backend/simulateur-${cas.produit}`, (route) => route.fulfill({ status: 200, json: cas.hypotheses }));
  const demandes: Record<string, unknown>[] = [];
  await page.route(`**/api/backend/simulateur-${cas.produit}/simulations`, (route) => {
    demandes.push(route.request().postDataJSON());
    return route.fulfill({ status: 200, json: { avecVosValeurs: cas.resultat(10_700), avecNosFrais: cas.resultat(12_180), ecart: 1_480 } });
  });
  return demandes;
}

/** Souscription sans saisie, et capital recalculé par le serveur ; renvoie les demandes d'estimation reçues. */
async function preparerSouscription(page: Page, cas: Cas) {
  await page.route(`**/api/backend/souscriptions/${cas.produit}`, (route) => route.fulfill({ status: 200, json: {
    produit: cas.produit.toUpperCase(), profil: 'VALIDE', etape: 'VERSEMENT', minimum: 100, montant: null, origineFonds: null, originePrecision: null, beneficiaires: [], codeEnvoyeLe: null,
    bloqueeJusquAu: null, numeroContrat: null, documentsLus: true, profilGestionParDefaut: 'EQUILIBRE', frais: [{ type: 'UNITES_DE_COMPTE', tauxPct: 0.65 }], versionConditions: 'V1', gestion: null,
  } }));
  const estimations: unknown[] = [];
  await page.route(`**/api/backend/souscriptions/${cas.produit}/estimation`, (route) => {
    estimations.push(route.request().postDataJSON());
    return route.fulfill({ status: 200, json: { capital: 12_180, profil: 'EQUILIBRE', age: cas.produit === 'per' ? 47 : null } });
  });
  return estimations;
}

/** Remplit au clavier puis lance avec la touche Entrée. */
async function simulerAuClavier(page: Page, cas: Cas) {
  for (const [champ, valeur] of [...cas.champs, ['frais-versement', '4']]) {
    await el(page, champ).focus();
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.type(valeur);
  }
  await page.keyboard.press('Enter');
}

for (const cas of CAS) {
  for (const connectee of [false, true]) {
    for (const largeur of [320, 768, 1280]) {
      test(`${cas.produit}, ${connectee ? 'cliente' : 'visiteur'}, ${largeur} px, au clavier : comparaison visible, puis retirée au changement`, async ({ page }) => {
        await page.setViewportSize({ width: largeur, height: 720 });
        const demandes = await preparer(page, cas, connectee);
        await page.goto(cas.adresse);
        await expect(el(page, 'simuler')).toBeEnabled({ timeout: 30_000 }); // 1er chargement
        await expect(page.locator('.erreur-champ')).toHaveCount(0);

        if (cas.produit === 'av') {
          const fond = (nom: string) => el(page, nom).evaluate((e) => getComputedStyle(e).backgroundColor);
          await expect(el(page, 'versement-programme')).toBeDisabled();
          expect(await fond('versement-programme')).toBe('rgb(226, 231, 239)');
          expect(await fond('versement-initial')).toBe('rgb(255, 255, 255)');
        }

        // Rien de saisi : focus et message sur le premier champ.
        await el(page, 'simuler').focus();
        await page.keyboard.press('Enter');
        await expect(el(page, cas.champs[0][0])).toBeFocused();
        await expect(page.locator('.erreur-champ').first()).toBeInViewport();
        expect(demandes).toHaveLength(0);

        await simulerAuClavier(page, cas);
        await expect(el(page, 'titre-resultat')).toBeFocused();
        await expect(el(page, 'titre-resultat')).toBeInViewport();
        await expect(el(page, 'vous-capital')).toBeInViewport();
        await expect(el(page, 'vous-capital')).toHaveText('10 700 €');
        await expect(el(page, 'nous-capital')).toHaveText('12 180 €');
        await expect(el(page, 'ecart')).toHaveText('Écart entre les deux résultats : 1 480 €.');
        await expect(el(page, 'mention')).toBeVisible();
        expect(demandes).toHaveLength(1);
        expect(demandes[0]).toMatchObject({ fraisVersementPct: 4 });
        expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(largeur);

        await el(page, 'frais-uc').focus();
        await page.keyboard.type('1');
        await expect(el(page, 'resultat')).toHaveCount(0);
        await expect(el(page, 'etat')).toHaveText('Vous avez changé une valeur. Relancez la simulation.');
        expect(demandes).toHaveLength(1);
      });
    }
  }

  test(`${cas.produit} : lettres refusées ; collage, effacement, annulation et tout sélectionner libres`, async ({ page, context }) => {
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    await preparer(page, cas, false);
    await page.goto(cas.adresse);
    const montant = el(page, 'versement-initial');
    await montant.click({ timeout: 30_000 });
    await page.keyboard.type('1a2b,5e');
    await expect(montant).toHaveValue('12,5');
    await page.keyboard.press('Backspace');
    await expect(montant).toHaveValue('12,');
    await page.keyboard.press('ControlOrMeta+a');
    await page.evaluate(() => navigator.clipboard.writeText('10 000,50 €'));
    await page.keyboard.press('ControlOrMeta+v');
    await expect(montant).toHaveValue('10000,50');

    const entier = el(page, cas.produit === 'av' ? 'duree' : 'age-actuel');
    await entier.click();
    await page.keyboard.type('4,x0');
    await expect(entier).toHaveValue('40');
    await page.keyboard.press('ControlOrMeta+z');
    await expect(entier).not.toHaveValue('40');
  });

  test(`${cas.produit} : réponse lente à une ancienne demande jamais affichée`, async ({ page }) => {
    await preparer(page, cas, false);
    let repondre = () => {};
    const attente = new Promise<void>((fin) => { repondre = fin; });
    await page.route(`**/api/backend/simulateur-${cas.produit}/simulations`, async (route) => {
      await attente;
      await route.fulfill({ status: 200, json: { avecVosValeurs: cas.resultat(10_700), avecNosFrais: cas.resultat(12_180), ecart: 1_480 } }).catch(() => {});
    });
    await page.goto(cas.adresse);
    await expect(el(page, 'simuler')).toBeEnabled({ timeout: 30_000 });
    await simulerAuClavier(page, cas);
    await expect(el(page, 'etat')).toHaveText('Calcul en cours…');
    await el(page, 'versement-initial').fill('20000');
    repondre();
    await expect(el(page, 'etat')).toHaveText('Vous avez changé une valeur. Relancez la simulation.');
    await page.waitForTimeout(300);
    await expect(el(page, 'resultat')).toHaveCount(0);
  });

  test(`${cas.produit} : 4 % de frais simulés, connexion puis souscription → nos frais, aucun frais simulé gardé ni envoyé`, async ({ page }) => {
    await preparer(page, cas, false);
    const estimations = await preparerSouscription(page, cas);
    await page.goto(cas.adresse);
    await expect(el(page, 'simuler')).toBeEnabled({ timeout: 30_000 });
    await simulerAuClavier(page, cas);
    await el(page, 'ouvrir').click();

    await page.getByLabel('Identifiant de connexion').fill('12345678');
    await page.getByLabel('Mot de passe', { exact: true }).fill('factice');
    const cle = cas.produit === 'av' ? 'simulation-assurance-vie' : 'simulation-per';
    const garde = JSON.parse((await page.evaluate((c) => localStorage.getItem(c), cle))!);
    expect(garde).toEqual({ ...cas.garde, expireLe: expect.any(Number) });
    await page.getByRole('button', { name: 'Me connecter' }).click();

    await expect(el(page, 'votre-simulation')).toContainText('12 180 €');
    await expect(el(page, 'votre-simulation')).toContainText('recalculé avec les frais et les hypothèses de Hi-Tech Bank');
    await expect(el(page, 'votre-simulation')).not.toContainText('10 700');
    await expect(el(page, 'montant')).toHaveValue('10000');
    expect(estimations).toEqual([cas.garde]);
    await expect(el(page, 'votre-simulation').getByText('et votre âge (47 ans)')).toHaveCount(cas.produit === 'per' ? 1 : 0);
  });

  test(`${cas.produit} : nouvelle simulation après un montant repris mais non modifié → le nouveau montant ; montant tapé gardé`, async ({ page }) => {
    await preparer(page, cas, true);
    await preparerSouscription(page, cas);
    await page.goto(cas.adresse);
    await expect(el(page, 'simuler')).toBeEnabled({ timeout: 30_000 });
    const simulerPuisOuvrir = async (montant: string) => {
      await simulerAuClavier(page, { ...cas, champs: cas.champs.map(([c, v]) => [c, c === 'versement-initial' ? montant : v]) });
      await el(page, 'ouvrir').click();
      await expect(el(page, 'montant')).toBeVisible();
    };
    await simulerPuisOuvrir('5000');
    await expect(el(page, 'montant')).toHaveValue('5000');
    await page.goBack();
    await simulerPuisOuvrir('3000');
    await expect(el(page, 'montant')).toHaveValue('3000');
    await el(page, 'montant').fill('777');
    await page.goBack();
    await simulerPuisOuvrir('4000');
    await expect(el(page, 'montant')).toHaveValue('777');
  });
}
