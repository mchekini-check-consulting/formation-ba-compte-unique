import { Page, Request, expect, test } from '@playwright/test';
import { join } from 'node:path';

// CU-545 (PER-26), plan validé par le PO le 11/12/2026 : import de l'avis d'imposition dans un vrai navigateur, avec
// les avis FICTIFS de la recette (identités et numéros inventés). Vrai PDF.js, vrai Tesseract.js et vrai modèle « fra »,
// servis par l'application. Les backends sont simulés (page.route) : on vérifie ce qui part sur le réseau.

const AVIS = join(__dirname, '..', '..', 'backend', 'src', 'main', 'resources', 'avis-fictifs');
const BAREME_2025 = [
  { debutEuros: 0, taux: 0 }, { debutEuros: 11601, taux: 11 }, { debutEuros: 29580, taux: 30 },
  { debutEuros: 84578, taux: 41 }, { debutEuros: 181918, taux: 45 },
];

function situation(enVigueur: object | null, plafondRestant: number | null) {
  return {
    enVigueur, historique: enVigueur ? [enVigueur] : [], annee: 2026, versements: [], totalDeductible: 0, plafondRestant,
    economieEstimee: 0, message: null, information: 'Ces montants sont une estimation.', apres70Ans: false,
  };
}

/** Backends simulés ; toutes les requêtes du navigateur sont relevées, avec leur corps. */
async function preparer(page: Page) {
  const requetes: Request[] = [];
  const envois: unknown[] = [];
  page.on('request', (r) => requetes.push(r));
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
  }
  await page.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ status: 200, json: { 'situation-fiscale': true } }));
  await page.route('**/api/backend/situation-fiscale', (route) => route.fulfill({ status: 200, json: situation(null, null) }));
  await page.route('**/api/backend/situation-fiscale/bareme/2025', (route) => route.fulfill({ status: 200, json: BAREME_2025 }));
  await page.route('**/api/backend/situation-fiscale/avis', (route) => {
    const corps = route.request().postDataJSON();
    envois.push(corps);
    const enVigueur = { plafondEuros: Number(String(corps.plafondEuros).replace(',', '.')), anneePlafond: corps.anneePlafond, tmi: corps.tmi,
      saisieLe: '2026-12-11T10:00:00+01:00', origine: 'AVIS_IMPOSITION', methode: corps.methode };
    return route.fulfill({ status: 200, json: situation(enVigueur, enVigueur.plafondEuros) });
  });
  return { requetes, envois };
}

/** Scénario 5 : aucun appel vers un autre domaine ; aucun envoi ne contient le PDF ni une donnée de l'avis. */
function verifierConfidentialite(requetes: Request[], origine: string, interdits: string[]) {
  const externes = requetes.map((r) => r.url()).filter((u) => !u.startsWith('data:') && !u.startsWith('blob:') && new URL(u).origin !== origine);
  expect(externes).toEqual([]);
  for (const r of requetes) {
    const corps = r.postData() ?? '';
    expect(corps.includes('%PDF'), r.url()).toBe(false);
    for (const mot of interdits) {
      expect(corps.includes(mot), `${r.url()} : ${mot}`).toBe(false);
    }
  }
}

test('scénarios 1, 2 et 5 : avis texte lu en moins de 5 s, seules 4 valeurs envoyées, économie 900 €', async ({ page, baseURL }) => {
  const { requetes, envois } = await preparer(page);
  await page.goto('/situation-fiscale?import=avis');
  const fichier = page.locator('[data-test="fichier-avis"]');
  await expect(fichier).toBeVisible({ timeout: 30_000 }); // 1er chargement de la page
  await expect(fichier).toBeFocused();

  const debut = Date.now();
  await fichier.setInputFiles(join(AVIS, 'avis-fictif-personne-seule-2025.pdf'));
  await expect(page.locator('[data-test="confirmation-avis"]')).toBeVisible({ timeout: 5_000 });
  expect(Date.now() - debut).toBeLessThan(5_000);
  await expect(page.locator('[data-test="plafond-avis"]')).toHaveValue('4710');
  await expect(page.locator('[data-test="annee-avis"]')).toHaveValue('2026');
  await expect(page.locator('[data-test="tmi-avis"]')).toHaveValue('30');
  expect(envois).toEqual([]); // rien d'enregistré avant « Enregistrer »

  await page.locator('[data-test="enregistrer-avis"]').click();
  await expect(page.locator('[data-test="aide-versement"]')).toBeVisible();
  expect(envois).toEqual([{ plafondEuros: '4710', anneePlafond: 2026, tmi: 30, methode: 'TEXTE' }]);
  await page.locator('[data-test="montant-envisage"]').fill('3000');
  await expect(page.locator('[data-test="economie-avis"]')).toHaveText('Économie d’impôt estimée : 900,00 €');
  await expect(page.locator('[data-test="mention-estimation"]')).toContainText('Estimation');

  verifierConfidentialite(requetes, new URL(baseURL!).origin, ['42000', '42 000', 'Camille', 'FICTIVE', '3000', 'Exemple', 'fictif']);
  // Le texte de l'avis n'est gardé ni dans le stockage du navigateur ni dans le modèle OCR (non chargé ici).
  const stockage = await page.evaluate(() => JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage }));
  expect(stockage).not.toContain('42');
  expect(requetes.some((r) => r.url().includes('/ocr/'))).toBe(false);
});

test('scénario 4 : avis scanné lu par OCR dans le navigateur, avec progression et mention « Lu sur une image »', async ({ page, baseURL }) => {
  test.setTimeout(120_000);
  const { requetes, envois } = await preparer(page);
  await page.goto('/situation-fiscale');
  const fichier = page.locator('[data-test="fichier-avis"]');
  await expect(fichier).toBeVisible({ timeout: 30_000 });

  await fichier.setInputFiles(join(AVIS, 'avis-fictif-scanne-2025.pdf'));
  await expect(page.locator('[data-test="progression"]')).toBeVisible({ timeout: 30_000 });
  await expect(page.locator('[data-test="confirmation-avis"]')).toBeVisible({ timeout: 90_000 });
  await expect(page.locator('[data-test="lu-sur-image"]')).toHaveText('Lu sur une image : vérifiez chaque valeur');
  await expect(page.locator('[data-test="plafond-avis"]')).toHaveValue('3950');
  await expect(page.locator('[data-test="annee-avis"]')).toHaveValue('2026');
  await expect(page.locator('[data-test="tmi-avis"]')).toHaveValue('11');

  await page.locator('[data-test="enregistrer-avis"]').click();
  await expect(page.locator('[data-test="aide-versement"]')).toBeVisible();
  expect(envois).toEqual([{ plafondEuros: '3950', anneePlafond: 2026, tmi: 11, methode: 'OCR' }]);

  // Moteur OCR et modèle « fra » servis par l'application ; rien vers un autre domaine, le PDF n'est envoyé nulle part.
  expect(requetes.some((r) => r.url().endsWith('/ocr/lang/fra.traineddata.gz'))).toBe(true);
  verifierConfidentialite(requetes, new URL(baseURL!).origin, ['27500', '27 500', '30 100', 'ESSAI', 'Exemple']);
});
