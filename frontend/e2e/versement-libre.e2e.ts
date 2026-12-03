import { expect, test } from '@playwright/test';

// AV-03 (CU-332) / PER-05 (CU-350), PO 02/12/2026 : parcours « Verser sur mon contrat » dans le navigateur, à 1024 px :
// montant → récapitulatif → code SMS → confirmation et lien « Suivre mon contrat ». Aucun montant ne passe à la ligne.
// Les backends sont simulés (aucun identifiant ni mot de passe).

const CONTRAT = 'AV-1A2B3C4D';

const RECAP = {
  id: 'v1', numeroContrat: CONTRAT, produit: 'AV', mode: 'PILOTEE', montant: 125_000.5, compte: 'FR76 **** 1234',
  repartition: [
    { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', montant: 75_000.3, nonCote: false },
    { codeSupport: 'QZ0000000306', nom: 'Patrimoine Dynamique', montant: 40_000.16, nonCote: false },
    { codeSupport: 'QZ0000000990', nom: 'Private Equity', montant: 10_000.04, nonCote: true },
  ],
  partNonCotee: 10_000.04, dateInvestissementPrevue: '2026-12-04', statut: 'A_SIGNER', codeEnvoyeLe: null,
  signeLe: null, dateEncaissement: null, nonDeductible: true,
};

test.use({ viewport: { width: 1024, height: 768 } });

test('1024 px : verser sur son assurance vie, du montant à la confirmation', async ({ page }) => {
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) =>
      route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }),
    );
  }
  await page.route(`**/api/backend/versements-libres?contrat=${CONTRAT}`, (route) => route.fulfill({
    status: 200,
    json: { numeroContrat: CONTRAT, produit: 'AV', mode: 'PILOTEE', profil: 'DYNAMIQUE', minimum: 60,
      compte: 'FR76 **** 1234', soldeCentimes: 25_000_000, nonDeductible: true },
  }));
  let saisie: { id: string; numeroContrat: string; montant: number } | null = null;
  await page.route('**/api/backend/versements-libres', (route) => {
    saisie = route.request().postDataJSON();
    return route.fulfill({ status: 200, json: RECAP });
  });
  await page.route('**/api/backend/versements-libres/*/code', (route) =>
    route.fulfill({ status: 200, json: { ...RECAP, codeEnvoyeLe: '2026-12-02T10:00:00+01:00' } }));
  await page.route('**/api/backend/versements-libres/*/signature', (route) =>
    route.fulfill({ status: 200, json: { ...RECAP, statut: 'SIGNE', signeLe: '2026-12-02T10:01:00+01:00', dateEncaissement: '2026-12-02' } }));

  await page.goto(`/versement-libre?contrat=${CONTRAT}`);
  const montant = page.locator('[data-test="montant"]');
  await expect(montant).toBeVisible({ timeout: 30_000 }); // 1er chargement de la page

  await montant.fill('59');
  await expect(page.locator('[data-test="erreur-montant"]')).toHaveText('Le versement minimum est de 60 €');
  await expect(page.locator('[data-test="continuer"]')).toBeDisabled();

  await montant.fill('125000,50');
  await page.locator('[data-test="continuer"]').click();
  await expect(page.locator('[data-test="recapitulatif"]')).toBeVisible();
  expect(saisie).toMatchObject({ numeroContrat: CONTRAT, montant: 125_000.5 });
  await expect(page.locator('[data-test="sans-frais"]')).toHaveText('Sans frais');
  await expect(page.locator('[data-test="non-deductible"]')).toHaveText('Non déductible du revenu');

  const montants = page.locator('.versement-libre .montant');
  expect(await montants.count()).toBe(4); // montant du versement + 3 lignes de répartition
  const coupes = await montants.evaluateAll((elements) =>
    elements
      .filter((e) => {
        const range = document.createRange();
        range.selectNodeContents(e);
        const hauts = new Set([...range.getClientRects()].map((r) => Math.round(r.top)));
        return hauts.size > 1 || (e.textContent ?? '').includes(' ');
      })
      .map((e) => e.textContent),
  );
  expect(coupes).toEqual([]);

  await page.locator('[data-test="code"]').click();
  await page.locator('#code-sms').fill('123456');
  await page.getByRole('button', { name: 'Signer et verser' }).click();
  await expect(page.locator('[data-test="confirmation"]')).toContainText('Versement de 125\u00A0000,50\u00A0€');
  await expect(page.locator('[data-test="suivre"]')).toHaveAttribute('href', `/suivi?contrat=${CONTRAT}`);
});
