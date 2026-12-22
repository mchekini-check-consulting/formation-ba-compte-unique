import { expect, test, type Page } from '@playwright/test';

// AV-08 (CU-339) / PER-12 (CU-319), recette locale du 22/12/2026, point 2 : à 320 px de large, ni « Arbitrer » (listes
// déroulantes aux noms longs) ni « Mes arbitrages » dans « Suivre mon contrat » n'élargissent la page. Les tableaux
// « Mes arbitrages » et des versements défilent dans leur bloc, comme celui des supports. Les backends sont simulés.

const LONG = 'Actions Monde Thématique Transition Énergétique et Solidaire (ancienne gamme)';

const PREPARATION = {
  numeroContrat: 'AV-1A2B3C4D', produit: 'AV', mode: 'LIBRE', ouvert: true, minimum: 50,
  dateExecutionPrevue: '2026-12-23', delai: 'sous 3 jours ouvrés', codeFondsEuros: 'FONDS_EUROS',
  departs: [
    { codeSupport: 'QZ0000000306', nom: LONG, fondsEuros: false, encours: 123_456.78, disponible: 123_456.78, ordreEnCours: false },
  ],
  arrivees: [{
    codeIsin: 'QZ0000000990', nom: `${LONG} bis`, categorie: 'Actions', niveauRisque: 6, fraisSupportPct: 0.8,
    valeurLiquidative: 27.1, dateVl: '2026-12-21', nonCote: true, label: null, periodiciteVl: 'quotidienne',
  }],
  messageArrivees: null,
};

const SUIVI = {
  numeroContrat: 'AV-1A2B3C4D', produit: 'AV', mode: 'LIBRE', profil: 'EQUILIBRE', dateValorisation: '2026-12-21',
  total: 3000, sommeInvestie: 3000,
  supports: [{
    codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', fondsEuros: true, retire: false, nombreParts: null, prixMoyen: null,
    sommeInvestie: 3000, valeurLiquidative: null, dateVl: null, valeurActuelle: 3000, gain: null, gainPct: null,
    variationPct: null, variationDepuis: null, gainDuJour: null, partPct: 100,
  }],
  frais: [],
  versements: [{ date: '2026-12-02', verseLe: '2026-12-01', codeSupport: 'QZ0000000306', support: LONG, montant: 123_456.78 }],
  versementsEnCours: [{
    id: 'o1', codeSupport: 'QZ0000000306', support: LONG, montant: 123_456.78, verseLe: null,
    demandeLe: '2026-12-21T09:15:00Z', dateExecutionPrevue: '2026-12-22',
  }],
  versementsRejetes: [{
    id: 'r1', codeSupport: 'QZ0000000306', support: LONG, montant: 123_456.78, dateExecutionPrevue: '2026-12-03',
    motif: 'Support suspendu par la société de gestion', rembourse: true,
  }],
  arbitrages: [{
    id: 'a1', supportDepart: 'QZ0000000306', nomDepart: LONG, supportArrivee: 'QZ0000000990', nomArrivee: `${LONG} bis`,
    montant: 123_456.78, estimation: false, statut: 'en cours', demandeLe: '2026-12-21T10:00:00+01:00',
    dateExecutionPrevue: '2026-12-21', dateValeur: null, motif: null, achatAVenir: true, aPartirDu: true,
  }],
};

async function connectee(page: Page) {
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) =>
      route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }),
    );
  }
}

const largeurPage = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth);

test.use({ viewport: { width: 320, height: 700 } });

test('320 px : « Arbitrer » tient dans l’écran, listes déroulantes comprises', async ({ page }) => {
  await connectee(page);
  await page.route('**/api/backend/arbitrages/preparation?contrat=AV-1A2B3C4D', (route) =>
    route.fulfill({ status: 200, json: PREPARATION }),
  );

  await page.goto('/arbitrage?contrat=AV-1A2B3C4D');
  await expect(page.locator('[data-test="depart"]')).toBeVisible({ timeout: 30_000 }); // 1er chargement de la page
  await page.locator('[data-test="depart"]').selectOption('QZ0000000306');
  await page.locator('[data-test="arrivee"]').selectOption('QZ0000000990');

  expect(await largeurPage(page)).toBeLessThanOrEqual(320);
  for (const liste of ['depart', 'arrivee']) {
    const boite = await page.locator(`[data-test="${liste}"]`).boundingBox();
    expect(boite!.x + boite!.width, liste).toBeLessThanOrEqual(320);
  }
});

test('320 px : « Mes arbitrages » et les tableaux de versements défilent dans leur bloc sans élargir « Suivre mon contrat »', async ({ page }) => {
  await connectee(page);
  await page.route('**/api/backend/suivi/contrats/AV-1A2B3C4D', (route) => route.fulfill({ status: 200, json: SUIVI }));

  await page.goto('/suivi?contrat=AV-1A2B3C4D');
  await expect(page.locator('[data-test="arbitrages"]')).toBeVisible({ timeout: 30_000 });

  expect(await largeurPage(page)).toBeLessThanOrEqual(320);
  for (const tableau of ['arbitrages', 'versements-en-cours', 'versements-rejetes', 'versements']) {
    await expect(page.locator(`.defilement:has([data-test="${tableau}"])`), tableau).toHaveCount(1);
  }
});
