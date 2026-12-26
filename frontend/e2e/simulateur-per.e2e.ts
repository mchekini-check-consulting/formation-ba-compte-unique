import { type Page, expect, test } from '@playwright/test';

// CU-555 à CU-557 : mise en page du simulateur PER, page publique et page de l'espace, à 320, 375, 1 100 et 1 440 px,
// avec les corrections de la recette de l'assurance vie : rien ne dépasse de l'écran, les colonnes s'empilent quand la
// place manque, en-tête public = barre de la landing page. Backends simulés (aucun identifiant ni mot de passe).

const HYPOTHESES = {
  anneeEnCours: 2026, rendementFondsEurosPct: 2.9, dateTauxFondsEuros: '2026-01-01', fraisFondsEurosPct: 0.7,
  profils: [
    { profil: 'PRUDENT', partFondsEurosPct: 75, rendementUcPct: 3, fraisUcPct: 0.9 },
    { profil: 'EQUILIBRE', partFondsEurosPct: 50, rendementUcPct: 4, fraisUcPct: 0.9 },
    { profil: 'DYNAMIQUE', partFondsEurosPct: 25, rendementUcPct: 5, fraisUcPct: 0.9 },
  ],
  gestionLibre: { profil: null, partFondsEurosPct: null, rendementUcPct: 4, fraisUcPct: 0.7 },
  grille: [10, 5, 2, 0].map((anneesMin, i) => ({ profil: 'EQUILIBRE', anneesMin, partSecuriseePct: [50, 50, 60, 80][i] })),
  provisoires: true, tauxConversionPct: { 62: 3.8, 64: 4 }, plafondMinimum: 4_710, tmis: [0, 11, 30, 41, 45], fraisVersementPct: 0,
  limites: { ageActuelMin: 18, ageActuelMax: 75, ageDepartMin: 62, ageDepartMax: 75, ageDepartDefaut: 64, versementMax: 10_000_000, rendementMaxPct: 8, fraisMaxPct: 5, fraisVersementMaxPct: 5 },
  fiscalite: {
    debutValidite: '2026-01-01', passParAnnee: '2025=47100;2026=48060', reportParAnneePlafond: '2000=3;2026=5', tauxPlafondPct: 10, passMax: 8,
    ageLimiteDeduction: 70, tauxForfaitairePct: 12.8, tauxPrelevementsSociauxPct: 18.6, abattementRentePct: 10, fractionRenteParAge: '0=70;50=50;60=40;70=30',
  },
  mentions: ['Estimation non contractuelle.', 'Taux non garanti.', 'Les unités de compte présentent un risque de perte en capital.',
    'Votre épargne est bloquée jusqu’à la retraite, sauf cas de déblocage anticipé.'],
};
const RESULTAT = {
  versementsCumules: 34_900, versementsDeduits: 34_900, versementsNonDeduits: 0, montantInvesti: 34_900, capital: 52_300, gains: 17_400, fraisEstimes: 4_100,
  economiesImpot: 10_470, effortReel: 24_430, impotPremiereAnnee: null,
  annees: Array.from({ length: 25 }, (_, i) => ({ annee: 2026 + i, age: 40 + i, verse: i ? 1_200 : 5_100, deduit: i ? 1_200 : 5_100, nonDeduit: 0,
    economie: i ? 360 : 1_530, partFondsEurosPct: i > 22 ? 80 : 50, palier: i > 22 ? 0 : 10, capital: 5_100 + i * 1_900 })),
  plafondsRestants: [{ annee: 2026, montant: 900, jusquEn: 2031 }],
  messages: [{ code: 'RESTE_ANNEE', texte: 'Il vous reste jusqu’au 31/12/2026 pour utiliser votre plafond 2026.' },
    { code: 'DETAILLER_PLAFONDS', texte: 'Détailler mes plafonds par année (voir mon avis d’imposition)' }],
  sortie: {
    type: 'MIXTE', partCapitalPct: 40,
    capital: { montant: 20_920, impotVersements: 1_536, impotGains: 891, prelevementsGains: 1_295, optionBareme: 2_088, capitalNet: 17_198 },
    rente: { capitalConverti: 31_380, tauxConversionPct: 4, renteBrute: 1_255, impot: 124, prelevementsSociaux: 93, renteNette: 1_038, renteNetteMensuelle: 87 },
    bilan: { economies: 10_470, economiesPartCapital: 4_188, impotVersements: 1_536, gainFiscalReel: 2_652, rendementNetAnnuelPct: 4.2 },
  },
};

async function simuler(page: Page, connectee: boolean) {
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  await page.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ status: 200, json: { 'simulateur-per': true } }));
  if (connectee) {
    for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
      await page.route(adresse, (route) =>
        route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
    }
  }
  await page.route('**/api/backend/simulateur-per', (route) => route.fulfill({ status: 200, json: HYPOTHESES }));
  await page.route('**/api/backend/simulateur-per/simulations', (route) => route.fulfill({ status: 200, json: { avecVosValeurs: RESULTAT, avecNosFrais: RESULTAT, ecart: 0 } }));
  await page.goto('/simulateur-per');
  await page.locator('[data-test="age-actuel"]').fill('40', { timeout: 30_000 }); // 1er chargement
  await page.locator('[data-test="versement-initial"]').fill('5000');
  await page.locator('[data-test="versement-mensuel"]').fill('100');
  await page.locator('[data-test="simuler"]').click();
  await expect(page.locator('[data-test="vous-capital"]')).toHaveText('52 300 €');
  await page.locator('[data-test="tableau"]').evaluate((t) => t.closest('details')!.setAttribute('open', ''));
}

/** Éléments du simulateur qui dépassent à droite de l'écran, et largeur défilable de la page. */
async function depassements(page: Page) {
  return page.evaluate(() => {
    const largeur = document.documentElement.clientWidth;
    const horsEcran = [...document.querySelectorAll<HTMLElement>('.simulateur-per, .simulateur-per *, .barre-site')]
      .filter((e) => e.getBoundingClientRect().width > 0 && e.getBoundingClientRect().right > largeur + 1)
      .filter((e) => !e.closest('.defilement') || e.classList.contains('defilement'))
      .map((e) => `${e.tagName.toLowerCase()}.${[...e.classList].join('.')}[${e.getAttribute('data-test') ?? ''}]`);
    return { defilable: document.documentElement.scrollWidth, horsEcran };
  });
}

/** Les champs de la saisie restent dans leur carte, et cette carte ne chevauche pas le résultat. */
async function chevauchements(page: Page) {
  return page.evaluate(() => {
    const [saisie, resultat] = [...document.querySelectorAll<HTMLElement>('.colonnes > *')].map((c) => c.getBoundingClientRect());
    const horsCarte = [...document.querySelectorAll<HTMLElement>('.colonnes > :first-child :is(label, input, select, legend, button)')]
      .filter((e) => e.getBoundingClientRect().width > 0)
      .filter((e) => { const r = e.getBoundingClientRect(); return r.left < saisie.left - 1 || r.right > saisie.right + 1; })
      .map((e) => e.getAttribute('data-test') ?? e.textContent?.trim().slice(0, 30));
    return { horsCarte, separees: saisie.right <= resultat.left + 1 || saisie.bottom <= resultat.top + 1, empilees: resultat.top >= saisie.bottom - 1 };
  });
}

for (const connectee of [false, true]) {
  for (const largeur of [320, 375, 768, 1100, 1280, 1440]) {
    test(`PER, ${connectee ? 'espace' : 'page publique'}, ${largeur} px : rien ne dépasse, les colonnes ne se chevauchent pas`, async ({ page }) => {
      await page.setViewportSize({ width: largeur, height: 900 });
      await simuler(page, connectee);

      const { defilable, horsEcran } = await depassements(page);
      expect(horsEcran).toEqual([]);
      expect(defilable).toBeLessThanOrEqual(largeur);
      const { horsCarte, separees, empilees } = await chevauchements(page);
      expect(horsCarte).toEqual([]);
      expect(separees).toBe(true);
      if (largeur <= 375) {
        expect(empilees).toBe(true);
      }
    });
  }
}

test('PER, page publique : en-tête de la landing page sur toute la largeur, « Me connecter » à droite', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await simuler(page, false);

  expect((await page.locator('.barre-site').boundingBox())!.width).toBe(1440);
  await expect(page.locator('.barre-site .logo')).toHaveText('Hi-TechBank');
  const connexion = (await page.locator('[data-test="me-connecter"]').boundingBox())!;
  expect(connexion.x + connexion.width).toBeGreaterThan(1300);
});
