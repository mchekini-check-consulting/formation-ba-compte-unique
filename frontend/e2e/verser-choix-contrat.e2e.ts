import { expect, test } from '@playwright/test';

// CU-579 : action rapide « Verser », choix du contrat, retour du navigateur, autre contrat. Le menu et l'en-tête ne sont
// pas recréés. Les backends sont simulés.
test('« Verser » : choix de l’assurance vie, retour, puis PER avec un formulaire vide', async ({ page }) => {
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
  }
  await page.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ status: 200, json: { 'versement-libre': true } }));
  await page.route('**/api/backend/gestion/contrats', (route) =>
    route.fulfill({ status: 200, json: [{ numeroContrat: 'AV-1', produit: 'AV', ouvertLe: '2026-12-03T10:00:00Z' }, { numeroContrat: 'PER-1', produit: 'PER', ouvertLe: '2026-12-04T10:00:00Z' }] }));
  await page.route('**/api/backend/versements-libres?contrat=*', (route) => {
    const numeroContrat = new URL(route.request().url()).searchParams.get('contrat')!;
    return route.fulfill({ status: 200, json: { numeroContrat, produit: numeroContrat.split('-')[0], mode: 'PILOTEE', profil: 'EQUILIBRE',
      minimum: 60, compte: 'FR76 **** 1234', soldeCentimes: 250_000, nonDeductible: false } });
  });

  await page.goto('/espace');
  // L'action rapide, pas le lien « Verser » d'un contrat (?contrat=…), affiché selon l'ordre d'arrivée des réponses.
  await page.locator('a.btn[data-fonctionnalite="versement-libre"]').click({ timeout: 30_000 });
  await expect(page.locator('[data-test="choix-contrat"]')).toBeVisible({ timeout: 30_000 });
  await page.evaluate(() => document.querySelectorAll('aside, main .top').forEach((e) => e.setAttribute('data-garde', 'oui')));

  await page.getByRole('link', { name: 'Assurance vie · AV-1' }).click();
  await expect(page.locator('[data-test="etape-montant"] h2')).toHaveText('Assurance vie · AV-1');
  await page.locator('[data-test="montant"]').fill('100');
  await page.goBack();
  await expect(page.locator('[data-test="choix-contrat"]')).toBeVisible();
  await page.getByRole('link', { name: 'PER · PER-1' }).click();
  await expect(page.locator('[data-test="etape-montant"] h2')).toHaveText('PER · PER-1');
  await expect(page.locator('[data-test="montant"]')).toHaveValue('');
  await expect(page.locator('[data-garde="oui"]')).toHaveCount(2);
});
