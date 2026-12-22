import { expect, test, type Page } from '@playwright/test';

// AV-11 (CU-340) : à 320 px de large, le parcours « Racheter » entier se fait au clavier sans élargir la page, et
// « Mes rachats » défile dans son bloc. Les backends sont simulés.

const LONG = 'Actions Monde Thématique Transition Énergétique et Solidaire (ancienne gamme)';
const PREPARATION = {
  numeroContrat: 'AV-1A2B3C4D', mode: 'LIBRE', minimum: 60, disponible: 123_456.78, compte: 'FR76 •••• •••• 789',
  supports: [
    { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', disponible: 23_456.78 },
    { codeSupport: 'QZ0000000306', nom: LONG, disponible: 100_000 },
  ],
  optionPossible: true, optionFixee: null, anneeExecution: 2027,
};
const RACHAT = {
  id: 'r1', numeroContrat: 'AV-1A2B3C4D', montant: 10_000,
  repartition: [{ codeSupport: 'QZ0000000306', nom: LONG, montant: 10_000 }],
  optionFiscale: 'BAREME', optionFixee: false, gains: 2000, abattementUtilise: 0, abattementRestant: 0, impot: null,
  prelevementsSociaux: 344, net: 9656, compte: 'FR76 •••• •••• 789', dateExecutionPrevue: '2027-01-02', aPartirDu: true,
  delai: 'selon la prochaine valeur liquidative (mensuelle)',
  virements: [{ montant: 10_000, net: 9656, delai: 'selon la prochaine valeur liquidative (mensuelle)', plusTard: true }],
  anneeExecution: 2027, anneeSuivante: true, statut: 'A_SIGNER', codeEnvoyeLe: null, signeLe: null,
};
const MONTANTS = { montant: 10_000, gains: 2000, abattement: 0, impot: null, prelevementsSociaux: 344, net: 9656 };
const SUIVI = {
  numeroContrat: 'AV-1A2B3C4D', produit: 'AV', mode: 'LIBRE', profil: 'EQUILIBRE', dateValorisation: '2026-12-21',
  total: 3000, sommeInvestie: 3000, supports: [], frais: [], versements: [], versementsEnCours: [], versementsRejetes: [],
  rachats: [{
    id: 'r1', demandeLe: '2026-12-21T10:00:00+01:00', dateExecutionPrevue: '2026-12-21', aPartirDu: false, estimation: MONTANTS,
    supports: [{ codeSupport: 'QZ0000000306', nom: LONG, montant: 10_000, estimation: true, statut: 'rejeté', motif: 'Support suspendu par la société de gestion' }],
    virements: [{ montants: MONTANTS, verseLe: '2026-12-22' }],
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

/** Tabulation jusqu'à l'élément, comme une cliente sans souris. */
async function allerA(page: Page, selecteur: string) {
  for (let i = 0; i < 80; i++) {
    if (await page.locator(selecteur).evaluate((e) => e === document.activeElement)) {
      return;
    }
    await page.keyboard.press('Tab');
  }
  throw new Error(`${selecteur} inaccessible au clavier`);
}

test.use({ viewport: { width: 320, height: 700 } });

test('320 px et clavier seul : saisie, récapitulatif, code et confirmation', async ({ page }) => {
  await connectee(page);
  await page.route('**/api/backend/rachats/preparation?contrat=AV-1A2B3C4D', (r) => r.fulfill({ status: 200, json: PREPARATION }));
  await page.route('**/api/backend/rachats', (r) => r.fulfill({ status: 200, json: RACHAT }));
  await page.route('**/api/backend/rachats/*/code', (r) => r.fulfill({ status: 200, json: { ...RACHAT, codeEnvoyeLe: '2026-12-31T14:00:00Z' } }));
  await page.route('**/api/backend/rachats/*/signature', (r) => r.fulfill({ status: 200, json: { ...RACHAT, statut: 'SIGNE' } }));

  await page.goto('/rachat?contrat=AV-1A2B3C4D');
  await expect(page.locator('[data-test="montant"]')).toBeVisible({ timeout: 30_000 }); // 1er chargement de la page
  await expect(page.getByRole('navigation').filter({ hasText: 'Épargne et placements' }).last()).toContainText('Racheter');
  expect(await largeurPage(page)).toBeLessThanOrEqual(320);
  await allerA(page, '[data-test="montant"]');
  await page.keyboard.type('10000');
  await allerA(page, '[data-test="option-PFU"]');
  await page.keyboard.press('ArrowDown');
  await expect(page.locator('[data-test="option-BAREME"]')).toBeChecked();
  await allerA(page, '[data-test="continuer"]');
  await page.keyboard.press('Enter');

  await expect(page.locator('[data-test="recap-net"]')).toContainText('9');
  expect(await largeurPage(page)).toBeLessThanOrEqual(320);
  await allerA(page, '[data-test="code"]');
  await page.keyboard.press('Enter');
  await expect(page.locator('#code-sms')).toBeVisible();
  await allerA(page, '#code-sms');
  await page.keyboard.type('123456');
  await expect(page.getByRole('button', { name: 'Signer mon rachat' })).toBeEnabled();
  await page.keyboard.press('Enter');
  await expect(page.locator('[data-test="confirmation"]')).toBeVisible();
  expect(await largeurPage(page)).toBeLessThanOrEqual(320);
});

test('320 px : « Mes rachats » défile dans son bloc sans élargir « Suivre mon contrat »', async ({ page }) => {
  await connectee(page);
  await page.route('**/api/backend/suivi/contrats/AV-1A2B3C4D', (r) => r.fulfill({ status: 200, json: SUIVI }));

  await page.goto('/suivi?contrat=AV-1A2B3C4D');
  await expect(page.locator('[data-test="rachat-montants"]')).toBeVisible({ timeout: 30_000 });

  expect(await largeurPage(page)).toBeLessThanOrEqual(320);
});
