import { Page, expect, test } from '@playwright/test';

// CU-568 : versement libre, PER et assurance vie, dans les trois modes de gestion, à 320, 580, 768 et 1280 px, de la saisie à
// la confirmation : la page ne déborde pas, le contenu garde une largeur utile et rien ne sort de sa carte. À 768 et
// 1280 px, le récapitulatif reste un tableau. Les backends sont simulés (aucun identifiant ni mot de passe).

/** Largeur d'écran → largeur minimale du contenu. */
const LARGEURS: Record<number, number> = { 320: 230, 580: 480, 768: 640, 1280: 600 };
const UC = { codeSupport: 'QZ0000000207', nom: 'Obligations Subordonnées Financières Long Terme' };

async function simuler(page: Page, produit: string, mode: string) {
  const contrat = `${produit}-1A2B3C4D`;
  const part = (partPct: number) => (mode === 'LIBRE' ? { partPct } : {});
  const recap = {
    id: 'v1', numeroContrat: contrat, produit, mode, montant: 123_456.78, compte: 'FR76 **** **** 1234',
    repartition: [
      { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', montant: 61_728.39, nonCote: false, ...part(50) },
      { ...UC, montant: 49_382.72, nonCote: false, ...part(40) },
      { codeSupport: 'QZ0000000990', nom: 'Private Equity Transition Européenne', montant: 12_345.67, nonCote: true, ...part(10) },
    ],
    partNonCotee: 12_345.67, dateInvestissementPrevue: '2026-12-23', statut: 'A_SIGNER', codeEnvoyeLe: null as string | null, signeLe: null,
    dateEncaissement: null, nonDeductible: produit === 'AV',
    estimationFiscale: produit === 'PER' ? { montant: 123_456.78, dateEncaissement: '2026-12-22', annee: 2026, partDeductible: 37_680, partNonDeductible: 85_776.78,
      tmi: 30, plafond: 37_680, anneePlafond: 2025, plafondRestant: 37_680, economieEstimee: 11_304, motif: 'PLAFOND_ANNEE_PRECEDENTE',
      message: 'Estimation calculée avec votre plafond 2025. Mettez-le à jour dès réception de votre nouvel avis d’imposition.', information: 'Ces montants sont une estimation.' } : null,
  };
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
  }
  await page.route('**/api/backend/versements-libres?contrat=*', (route) => route.fulfill({ status: 200, json: {
    numeroContrat: contrat, produit, mode, profil: 'EQUILIBRE', minimum: 60, compte: recap.compte, soldeCentimes: 25_000_000, nonDeductible: produit === 'AV',
    repartitionLibre: mode === 'LIBRE' ? { active: true, profilValide: true, minimumParSupport: 50, actuelleIndisponible: null, actuelle: [
      { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', partPct: 60, nonCote: false }, { ...UC, partPct: 40, nonCote: false }] } : null,
  } }));
  await page.route('**/api/backend/catalogue/supports?produit=*', (route) => route.fulfill({ status: 200, json: { produit, profilValide: true, profilInvestisseur: 'EQUILIBRE',
    fraisContratPct: 0.65, message: null, supports: [{ codeIsin: UC.codeSupport, nom: UC.nom, categorie: 'Obligations', niveauRisque: 2, fraisSupportPct: 0.5,
      valeurLiquidative: 100, dateVl: '2026-12-03', nonCote: false, label: null, periodiciteVl: 'quotidienne' }] } }));
  await page.route('**/api/backend/versements-libres', (route) => route.fulfill({ status: 200, json: recap }));
  await page.route('**/api/backend/versements-libres/*/code', (route) => route.fulfill({ status: 200, json: { ...recap, codeEnvoyeLe: '2026-12-22T10:00:00+01:00' } }));
  await page.route('**/api/backend/versements-libres/*/signature', (route) =>
    route.fulfill({ status: 200, json: { ...recap, statut: 'SIGNE', signeLe: '2026-12-22T10:01:00+01:00', dateEncaissement: '2026-12-22' } }));
  return contrat;
}

async function verifier(page: Page, largeur: number, etape: string) {
  const mesure = await page.evaluate(() => {
    const contenu = document.querySelector('.versement-libre')!;
    return {
      page: document.documentElement.scrollWidth,
      contenu: Math.round(contenu.querySelector('.carte')!.getBoundingClientRect().width),
      horsCarte: [...contenu.querySelectorAll('.carte')].flatMap((carte) => {
        const cadre = carte.getBoundingClientRect();
        // Sur téléphone, l'en-tête du tableau n'est gardé que pour les lecteurs d'écran.
        const lu = (e: Element) => !!e.closest('thead') && getComputedStyle(e.closest('thead')!).position === 'absolute';
        return [...carte.querySelectorAll('*')].filter((e) => e.getBoundingClientRect().width > 0 && !lu(e))
          .filter((e) => e.getBoundingClientRect().right > cadre.right + 1 || e.getBoundingClientRect().left < cadre.left - 1)
          .map((e) => `${e.tagName}.${e.className} ${(e.textContent ?? '').trim().slice(0, 30)}`);
      }),
    };
  });
  expect.soft(mesure.page, `${etape} : largeur de la page`).toBeLessThanOrEqual(largeur);
  expect.soft(mesure.contenu, `${etape} : largeur du contenu`).toBeGreaterThanOrEqual(LARGEURS[largeur]);
  expect.soft(mesure.horsCarte, `${etape} : éléments hors de la carte`).toEqual([]);
}

for (const largeur of Object.keys(LARGEURS).map(Number)) {
  for (const produit of ['PER', 'AV']) {
    for (const mode of ['LIBRE', 'PILOTEE', 'MANDAT']) {
      test(`${produit}, ${mode}, ${largeur} px : le versement libre ne déborde pas`, async ({ page }) => {
        await page.setViewportSize({ width: largeur, height: 800 });
        const contrat = await simuler(page, produit, mode);
        await page.goto(`/versement-libre?contrat=${contrat}`);
        await expect(page.locator('[data-test="etape-montant"]')).toBeVisible({ timeout: 30_000 });
        await page.locator('[data-test="montant"]').fill('123456,78');
        await verifier(page, largeur, 'Saisie');
        if (mode === 'LIBRE') {
          await page.locator('[data-test="choix-NOUVELLE"]').check();
          await page.locator('[data-test="ajouter-ligne"]').click();
          await page.locator('[data-test="support-1"]').selectOption(UC.codeSupport);
          await page.locator('[data-test="valeur-0"]').fill('60');
          await page.locator('[data-test="valeur-1"]').fill('40');
          await verifier(page, largeur, 'Saisie, nouvelle répartition');
        }
        await page.locator('[data-test="continuer"]').click();

        await expect(page.locator('[data-test="recapitulatif"]')).toBeVisible();
        await verifier(page, largeur, 'Récapitulatif');
        await expect(page.getByRole('row')).toHaveCount(4);
        expect(await page.locator('[data-test="repartition"] tbody tr').first().evaluate((e) => getComputedStyle(e).display)).toBe(largeur <= 600 ? 'flex' : 'table-row');
        await page.locator('[data-test="code"]').click();
        await page.locator('#code-sms').fill('123456');
        await verifier(page, largeur, 'Signature');
        await page.getByRole('button', { name: 'Signer et verser' }).click();

        await expect(page.locator('[data-test="confirmation"]')).toBeVisible();
        await verifier(page, largeur, 'Confirmation');
      });
    }
  }
}
