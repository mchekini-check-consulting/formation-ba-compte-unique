import { Page, expect, test } from '@playwright/test';

// CU-343 (AV-14) / CU-620 (PER-33) : « Bénéficiaires en cas de décès » d'un contrat, à 320, 768 et 1280 px et au clavier ;
// changement de contrat et session expirée. Les backends sont simulés (aucun identifiant ni mot de passe réel).
const TEXTE = 'mon conjoint ou partenaire de Pacs, à défaut mes enfants, à défaut mes héritiers';
const NOM = 'Martin-Dubois-de-la-Rochefoucauld';
const LE = '2026-11-27T10:00:00+01:00';
const PERSONNE = { nom: NOM, prenom: 'Marie-Charlotte', dateNaissance: '2010-05-01', quotePartPct: 100 };

const clause = (numeroContrat: string) => ({
  numeroContrat, produit: numeroContrat.startsWith('PER') ? 'PER' : 'AV', nonModifiable: null, serviceClient: null,
  enVigueur: numeroContrat.startsWith('PER')
    ? { version: 1, type: 'AUCUN', texte: null, beneficiaires: [], debut: LE, fin: null }
    : { version: 2, type: 'NOMMEE', texte: null, beneficiaires: [{ ...PERSONNE, accepte: false }], debut: LE, fin: null },
  historique: numeroContrat.startsWith('PER') ? [] : [{ version: 1, type: 'STANDARD', texte: TEXTE, beneficiaires: [], debut: LE, fin: LE }],
  clauseStandard: { version: '1', texte: TEXTE },
});

async function simuler(page: Page) {
  const etat = { cliente: '11111111' as string | null, cookie: true };
  const refus = () => ({ status: 401, json: etat.cookie ? { motif: 'EXPIREE' } : {} });
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill(etat.cliente ? { status: 200, json: { identifiant: etat.cliente, expireDansSecondes: 600 } } : refus()));
  }
  await page.route('**/api/backend/connexion', (route) => {
    etat.cliente = route.request().postDataJSON().identifiant;
    return route.fulfill({ status: 200, json: { identifiant: etat.cliente } });
  });
  await page.route('**/api/backend/clauses-deces?contrat=*', (route) =>
    route.fulfill(etat.cliente ? { status: 200, json: clause(new URL(route.request().url()).searchParams.get('contrat')!) } : refus()));
  let demande: Record<string, unknown> = {};
  await page.route('**/api/backend/clauses-deces', (route) => {
    demande = { ...route.request().postDataJSON(), texte: TEXTE, statut: 'A_SIGNER', codeEnvoyeLe: null, signeLe: null };
    return route.fulfill({ status: 200, json: demande });
  });
  await page.route('**/api/backend/clauses-deces/*/code', (route) => route.fulfill({ status: 200, json: (demande = { ...demande, codeEnvoyeLe: LE }) }));
  await page.route('**/api/backend/clauses-deces/*/signature', (route) => route.fulfill({ status: 200, json: { ...demande, statut: 'SIGNE', signeLe: LE } }));
  return etat;
}

const el = (page: Page, nom: string) => page.locator(`[data-test="${nom}"]`);

async function aller(page: Page, adresse: string) {
  await page.evaluate((a) => {
    history.pushState(null, '', a);
    dispatchEvent(new PopStateEvent('popstate'));
  }, adresse);
}

for (const largeur of [320, 768, 1280]) {
  test(`${largeur} px, au clavier : consultation, saisie, code SMS, confirmation, sans débordement`, async ({ page }) => {
    await page.setViewportSize({ width: largeur, height: 800 });
    await simuler(page);
    const sansDebordement = async () =>
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(largeur);

    await page.goto('/beneficiaires-deces?contrat=AV-1');
    await expect(el(page, 'en-vigueur')).toContainText(NOM, { timeout: 30_000 });
    await expect(el(page, 'historique')).toContainText(TEXTE);
    await sansDebordement();

    await el(page, 'modifier').press('Enter');
    await expect(page.getByRole('heading', { name: 'Ma nouvelle clause' })).toBeFocused();
    await expect(el(page, 'clause-NOMMEE')).toBeChecked();
    await expect(page.getByRole('group', { name: 'Bénéficiaire 1' })).toBeVisible();
    await sansDebordement();
    await el(page, 'clause-NOMMEE').focus();
    await page.keyboard.press('ArrowUp');
    await expect(el(page, 'clause-STANDARD')).toBeChecked();
    await expect(el(page, 'continuer')).toBeEnabled();
    await el(page, 'continuer').press('Enter');

    await expect(el(page, 'recapitulatif')).toContainText(TEXTE);
    await sansDebordement();
    await el(page, 'code').press('Enter');
    await page.locator('#code-sms').fill('123456');
    await page.locator('#code-sms').press('Enter');
    await expect(page.getByRole('heading', { name: 'Votre nouvelle clause est signée' })).toBeFocused();
    await sansDebordement();
  });
}

test('la page suit le contrat de l’adresse', async ({ page }) => {
  await simuler(page);
  await page.goto('/beneficiaires-deces?contrat=AV-1');
  await expect(el(page, 'en-vigueur')).toContainText(NOM, { timeout: 30_000 });
  await el(page, 'modifier').click();
  await aller(page, '/beneficiaires-deces?contrat=PER-2');
  await expect(el(page, 'contrat')).toContainText('PER-2');
  await expect(el(page, 'en-vigueur')).toContainText('Aucun bénéficiaire désigné');
  await expect(page.locator('body')).not.toContainText(NOM);
});

test('session expirée : retour sur le même contrat, aucune personne gardée dans le navigateur', async ({ page }) => {
  const etat = await simuler(page);
  await page.goto('/beneficiaires-deces?contrat=AV-1');
  await el(page, 'modifier').click({ timeout: 30_000 });
  etat.cliente = null;
  await aller(page, '/beneficiaires-deces?contrat=PER-2');
  await expect(page.getByText('Session expirée')).toBeVisible();
  expect(await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }))).not.toMatch(/Martin|2010-05-01/);
  await page.getByLabel('Identifiant de connexion').fill('11111111');
  await page.getByLabel('Mot de passe', { exact: true }).fill('factice');
  await page.getByRole('button', { name: 'Me connecter' }).click();
  await expect(page).toHaveURL(/\/beneficiaires-deces\?contrat=PER-2$/, { timeout: 30_000 });
  await expect(el(page, 'contrat')).toContainText('PER-2');
});
