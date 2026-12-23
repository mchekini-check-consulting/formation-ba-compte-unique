import { Page, expect, test } from '@playwright/test';
import { join } from 'node:path';

// CU-574 : « Ma situation fiscale », de la page chargée à l'aide au versement après l'import d'un avis, à 320, 600, 768 et
// 1280 px puis à toutes les largeurs entre 320 et 1280 : la page ne déborde pas et rien ne sort de sa carte. À 768 et
// 1280 px, les tableaux restent des tableaux. Avis FICTIFS de la recette ; les backends sont simulés.
const AVIS = join(__dirname, '..', '..', 'backend', 'src', 'main', 'resources', 'avis-fictifs');
/** Largeur d'écran → largeur minimale du contenu. */
const LARGEURS: Record<number, number> = { 320: 230, 600: 480, 768: 640, 1280: 600 };
/** Dont 720 et 721 px, de part et d'autre du passage au tableau. */
const TOUTES = [...Array.from({ length: 49 }, (_, n) => 320 + n * 20), 721];
const VERSEMENT = { dateEncaissement: '2026-11-29', numeroContrat: 'PER-1A2B3C4D', montant: 123_456.78, montantRembourse: 0, partDeductible: 37_680, partNonDeductible: 85_776.78 };
const AVIS_ENREGISTRE = { id: 3, plafondEuros: 137_680.55, anneePlafond: 2026, tmi: 30, saisieLe: '2026-12-11T10:00:00+01:00', origine: 'AVIS_IMPOSITION', methode: 'TEXTE' };
const SITUATION = {
  enVigueur: AVIS_ENREGISTRE,
  historique: [AVIS_ENREGISTRE, { ...AVIS_ENREGISTRE, id: 2, origine: 'AVIS_IMPOSITION', methode: 'OCR', saisieLe: '2026-11-11T10:00:00+01:00' },
    { ...AVIS_ENREGISTRE, id: 1, origine: 'SAISIE', methode: null, saisieLe: '2026-10-11T10:00:00+01:00' },
    { ...AVIS_ENREGISTRE, id: null, plafondEuros: 5000, origine: 'QUESTIONNAIRE', methode: null, saisieLe: '2026-09-11T10:00:00+01:00' }],
  annee: 2026, annees: [2026, 2025],
  versements: [VERSEMENT, { ...VERSEMENT, montantRembourse: 123_456.78, partDeductible: 0, partNonDeductible: 0 }, { ...VERSEMENT, montantRembourse: 85_400.5, partNonDeductible: 376.28 }],
  totalDeductible: 75_360, plafondRestant: 62_320.55, economieEstimee: 22_608, apres70Ans: false,
  message: 'Estimation calculée avec votre plafond 2025. Mettez-le à jour dès réception de votre nouvel avis d’imposition.', information: 'Ces montants sont une estimation. La déduction n’est pas automatique : elle dépend de votre déclaration.',
};

async function ouvrir(page: Page, situation: object = SITUATION) {
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
  }
  await page.route('**/api/backend/situation-fiscale', (route) =>
    route.request().method() === 'POST'
      ? route.fulfill({ status: 400, json: { message: 'Refus', champs: { plafondEuros: 'Saisissez le montant indiqué sur votre avis d’imposition', anneePlafond: 'Saisissez l’année indiquée sur votre avis d’imposition.', tmi: 'Choisissez votre taux marginal d’imposition.' } } })
      : route.fulfill({ status: 200, json: situation }));
  await page.route('**/api/backend/situation-fiscale/avis', (route) => route.fulfill({ status: 200, json: situation }));
  await page.route('**/api/backend/situation-fiscale/versements/2025', (route) => route.fulfill({ status: 200, json: {
    annee: 2025, versements: SITUATION.versements, totalDeductible: 75_360, economieEstimee: 22_608, information: SITUATION.information } }));
  await page.route('**/api/backend/situation-fiscale/bareme/2025', (route) => route.fulfill({ status: 200, json: [
    { debutEuros: 0, taux: 0 }, { debutEuros: 11601, taux: 11 }, { debutEuros: 29580, taux: 30 }, { debutEuros: 84578, taux: 41 }, { debutEuros: 181918, taux: 45 }] }));
  await page.goto('/situation-fiscale?import=avis&produit=PER');
  await expect(page.locator('[data-test="historique"]')).toBeVisible({ timeout: 30_000 });
}

function mesurer(page: Page) {
  return page.evaluate(() => {
    const contenu = document.querySelector('.situation-fiscale')!;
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
}

async function verifier(page: Page, largeurs: number[], etape: string) {
  for (const largeur of largeurs) {
    if (largeurs.length > 1) {
      await page.setViewportSize({ width: largeur, height: 800 });
    }
    const mesure = await mesurer(page);
    expect.soft(mesure.page, `${etape}, ${largeur} px : largeur de la page`).toBeLessThanOrEqual(largeur);
    expect.soft(mesure.horsCarte, `${etape}, ${largeur} px : éléments hors de la carte`).toEqual([]);
    if (LARGEURS[largeur]) {
      expect.soft(mesure.contenu, `${etape}, ${largeur} px : largeur du contenu`).toBeGreaterThanOrEqual(LARGEURS[largeur]);
    }
  }
}

async function parcourir(page: Page, largeurs: number[]) {
  await verifier(page, largeurs, 'Page');
  await page.locator('[data-test="saisie-plafond"]').fill('123456,78');
  await page.locator('[data-test="enregistrer"]').click();
  await expect(page.locator('[data-test="erreur-tmi"]')).toContainText('Choisissez');
  await verifier(page, largeurs, 'Formulaire en erreur');
  const fichier = page.locator('[data-test="fichier-avis"]');
  await fichier.setInputFiles({ name: 'un-document-au-nom-vraiment-tres-long-qui-n-est-pas-un-avis-d-imposition.pdf', mimeType: 'application/pdf', buffer: Buffer.from('pas un PDF') });
  await expect(page.locator('[data-test="refus-avis"]')).toBeVisible();
  await verifier(page, largeurs, 'Avis refusé');
  await fichier.setInputFiles(join(AVIS, 'avis-fictif-couple-2025.pdf'));
  await expect(page.locator('[data-test="choix-declarant"]')).toBeVisible({ timeout: 10_000 });
  await verifier(page, largeurs, 'Valeurs à vérifier, couple');
  await page.locator('[data-test="declarant-1"]').check();
  await page.locator('[data-test="enregistrer-avis"]').click();
  await expect(page.locator('[data-test="aide-versement"]')).toBeVisible();
  await page.locator('[data-test="montant-envisage"]').fill('123456,78');
  await expect(page.locator('[data-test="retour-profil"]')).toBeVisible();
  await verifier(page, largeurs, 'Aide au versement');
  // CU-572 : année choisie au clavier ; l'aide est cachée, puis revient avec sa saisie.
  const annee = page.getByRole('combobox', { name: 'Année', exact: true });
  await annee.focus();
  await page.keyboard.press('ArrowDown');
  await expect(page.getByRole('table', { name: 'Versements signés en 2025' })).toContainText('Remboursé en partie');
  await expect(annee).toBeFocused();
  await expect(page.getByRole('status').filter({ hasText: 'Versements PER de 2025 affichés.' })).toHaveCount(1);
  await expect(page.locator('[data-test="aide-versement"]')).toHaveCount(0);
  await expect(page.locator('[data-test="plafond-restant"]')).toHaveCount(0);
  await verifier(page, largeurs, 'Année passée');
  await annee.selectOption('2026');
  await expect(page.locator('[data-test="montant-envisage"]')).toHaveValue('123456,78');
  await expect(page.locator('[data-test="plafond-restant"]')).toBeVisible();
}

for (const largeur of Object.keys(LARGEURS).map(Number)) {
  test(`${largeur} px : « Ma situation fiscale » ne déborde pas, import et versements remboursés compris`, async ({ page }) => {
    await page.setViewportSize({ width: largeur, height: 800 });
    await ouvrir(page);
    const affichage = largeur < 768 ? 'flex' : 'table-row';
    for (const tableau of ['versements', 'historique']) {
      const ligne = page.locator(`[data-test="${tableau}"] tbody tr`).first();
      expect(await ligne.evaluate((e) => getComputedStyle(e).display)).toBe(affichage);
    }
    // Lecteur d'écran : tableau, en-têtes et cellules gardés à toutes les largeurs.
    const versements = page.getByRole('table', { name: 'Versements signés en 2026' });
    await expect(versements.getByRole('columnheader')).toHaveText(['Date', 'Contrat', 'Montant', 'Part déductible', 'Part non déductible']);
    await expect(versements.getByRole('row').nth(3).getByRole('cell')).toHaveCount(5);
    await expect(versements).toContainText('Remboursé en partie');
    await expect(page.locator('[data-test="ligne-en-vigueur"]')).toHaveCount(1); // CU-576
    await parcourir(page, [largeur]);
  });
}

test('de 320 à 1280 px : aucun défilement horizontal, à chaque étape', async ({ page }) => {
  test.setTimeout(60_000);
  await ouvrir(page);
  await parcourir(page, TOUTES);
});
