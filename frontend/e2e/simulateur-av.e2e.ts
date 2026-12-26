import { type Page, expect, test } from '@playwright/test';

// CU-548 / CU-549, recette du 17/12/2026 : mise en page du simulateur d'assurance vie, page publique et page de l'espace,
// à 320, 375, 1 100 et 1 440 px (320 : marge pour les polices plus larges de la CI Linux). Aucun élément ne dépasse de l'écran (pas de défilement de côté), les champs de « Mon épargne »
// ne passent jamais sous la carte de résultat (les colonnes s'empilent quand la place manque) et l'en-tête public reprend
// la barre de la landing page (fond bleu, pleine largeur). Les backends sont simulés (aucun identifiant ni mot de passe).

const HYPOTHESES = {
  rendementFondsEurosPct: 2.9, dateTauxFondsEuros: '2026-01-01', fraisFondsEurosPct: 0.65, fraisFondsEurosProvisoires: true,
  profils: [
    { profil: 'PRUDENT', partFondsEurosPct: 75, rendementUcPct: 3, fraisUcPct: 0.85 },
    { profil: 'EQUILIBRE', partFondsEurosPct: 50, rendementUcPct: 4, fraisUcPct: 0.85 },
    { profil: 'DYNAMIQUE', partFondsEurosPct: 25, rendementUcPct: 5, fraisUcPct: 0.85 },
  ],
  gestionLibre: { profil: null, partFondsEurosPct: null, rendementUcPct: 4, fraisUcPct: 0.65 },
  rendementsUcProvisoires: true, fraisVersementPct: 0,
  limites: { versementInitialMin: 100, versementMax: 10_000_000, dureeMinAns: 1, dureeMaxAns: 30, rendementMaxPct: 8, fraisMaxPct: 5, fraisVersementMaxPct: 5 },
  fiscalite: {
    debutValidite: '2018-01-01', tauxForfaitairePct: 12.8, tauxReduitPct: 7.5, abattementSeul: 4600, abattementCouple: 9200,
    seuilVersements: 150_000, tauxPrelevementsSociauxPct: 17.2, ancienneteAns: 8,
  },
  mentions: ['Estimation non contractuelle.', 'Taux non garanti.', 'Les unités de compte présentent un risque de perte en capital.'],
};
const RESULTAT = {
  versementsCumules: 19_600, montantInvesti: 19_600, capital: 22_800, gains: 3_200, fraisEstimes: 1_026, partFondsEurosPct: 50,
  annees: Array.from({ length: 8 }, (_, i) => ({ annee: i + 1, verse: 11_200 + i * 1_200, gains: 264 + i * 400, capital: 11_464 + i * 1_620 })),
  sortie: { ancienneteAns: 8, gainsFondsEuros: 1_162, gainsUc: 2_039, abattement: 4_600, impot: 0, prelevementsSociaux: 351,
    capitalNet: 22_449, anneesRestantes: null, economieImpot: null },
};

async function simuler(page: Page, connectee: boolean) {
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  await page.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ status: 200, json: { 'simulateur-av': true } }));
  if (connectee) {
    for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
      await page.route(adresse, (route) =>
        route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
    }
  }
  await page.route('**/api/backend/simulateur-av', (route) => route.fulfill({ status: 200, json: HYPOTHESES }));
  await page.route('**/api/backend/simulateur-av/simulations', (route) => route.fulfill({ status: 200, json: { avecVosValeurs: RESULTAT, avecNosFrais: RESULTAT, ecart: 0 } }));
  await page.goto('/simulateur-assurance-vie');
  await page.locator('[data-test="versement-initial"]').fill('10000', { timeout: 30_000 }); // 1er chargement
  await page.locator('[data-test="frequence"]').selectOption('MENSUELLE');
  await page.locator('[data-test="versement-programme"]').fill('100');
  await page.locator('[data-test="duree"]').fill('8');
  await page.locator('[data-test="simuler"]').click();
  await expect(page.locator('[data-test="vous-capital"]')).toHaveText('22 800 €');
  await page.locator('[data-test="tableau"]').evaluate((t) => t.closest('details')!.setAttribute('open', ''));
}

/** Éléments du simulateur qui dépassent à droite de l'écran (texte du sélecteur), et largeur défilable de la page. */
async function depassements(page: Page) {
  return page.evaluate(() => {
    const largeur = document.documentElement.clientWidth;
    const horsEcran = [...document.querySelectorAll<HTMLElement>('.simulateur-av, .simulateur-av *, .barre-site')]
      .filter((e) => e.getBoundingClientRect().width > 0 && e.getBoundingClientRect().right > largeur + 1)
      .filter((e) => !e.closest('.defilement') || e.classList.contains('defilement'))
      .map((e) => `${e.tagName.toLowerCase()}.${[...e.classList].join('.')}[${e.getAttribute('data-test') ?? ''}]`);
    return { largeur, defilable: document.documentElement.scrollWidth, horsEcran };
  });
}

/** Les champs et libellés de « Mon épargne » restent dans leur carte, et cette carte ne chevauche pas le résultat. */
async function chevauchements(page: Page) {
  return page.evaluate(() => {
    const [saisie, resultat] = [...document.querySelectorAll<HTMLElement>('.colonnes > *')].map((c) => c.getBoundingClientRect());
    const dedans = [...document.querySelectorAll<HTMLElement>('.colonnes > :first-child :is(label, input, select, legend, button)')]
      .filter((e) => e.getBoundingClientRect().width > 0)
      .filter((e) => { const r = e.getBoundingClientRect(); return r.left < saisie.left - 1 || r.right > saisie.right + 1; })
      .map((e) => e.getAttribute('data-test') ?? e.textContent?.trim().slice(0, 30));
    const separees = saisie.right <= resultat.left + 1 || saisie.bottom <= resultat.top + 1;
    return { horsCarte: dedans, separees, empilees: resultat.top >= saisie.bottom - 1 };
  });
}

for (const connectee of [false, true]) {
  for (const largeur of [320, 375, 768, 1100, 1280, 1440]) {
    test(`${connectee ? 'espace' : 'page publique'}, ${largeur} px : rien ne dépasse, les colonnes ne se chevauchent pas`, async ({ page }) => {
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

test('page publique : en-tête de la landing page, fond bleu sur toute la largeur, logo et « Me connecter » visibles', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await simuler(page, false);

  const barre = page.locator('.barre-site');
  expect((await barre.boundingBox())!.width).toBe(1440);
  expect(await barre.evaluate((e) => getComputedStyle(e).backgroundImage)).toContain('gradient');
  await expect(page.locator('.barre-site .logo')).toHaveText('Hi-TechBank');
  expect(await page.locator('.barre-site .logo').evaluate((e) => getComputedStyle(e).color)).toBe('rgb(255, 255, 255)');
  const connexion = (await page.locator('[data-test="me-connecter"]').boundingBox())!;
  expect(connexion.x + connexion.width).toBeGreaterThan(1300); // à droite, pas au centre
  // Recette 17/12 : pas de cadre gris autour du bouton (barre .top de l'espace) ; même bouton et même logo que la landing.
  expect(await page.locator('.barre-site .top').evaluate((e) => getComputedStyle(e).backgroundColor)).toBe('rgba(0, 0, 0, 0)');
  const apparence = (selecteur: string) => page.locator(selecteur).first().evaluate((e) => {
    const r = e.getBoundingClientRect();
    return { x: Math.round(r.x), y: Math.round(r.y), largeur: Math.round(r.width), hauteur: Math.round(r.height) };
  });
  await page.evaluate(() => scrollTo(0, 0)); // CU-708 : la page a défilé jusqu'au résultat
  const simulateur = { bouton: await apparence('[data-test="me-connecter"]'), logo: await apparence('.barre-site .logo') };
  await page.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ status: 200, json: {} }));
  await page.goto('/');
  await expect(page.locator('.barre-site .top a.btn.o')).toBeVisible();
  expect(simulateur.logo).toEqual(await apparence('.barre-site .logo'));
  const landing = await apparence('.barre-site .top a.btn.o');
  expect({ ...simulateur.bouton, x: 0 }).toEqual({ ...landing, x: 0 }); // même taille ; la landing a un 2e bouton à droite
});

test('page publique, 375 px : bouton sans cadre gris, logo sur une ligne', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 800 });
  await simuler(page, false);
  expect(await page.locator('.barre-site .top').evaluate((e) => getComputedStyle(e).backgroundColor)).toBe('rgba(0, 0, 0, 0)');
  const logo = (await page.locator('.barre-site .logo').boundingBox())!;
  expect(logo.height).toBeLessThan(40);
});
