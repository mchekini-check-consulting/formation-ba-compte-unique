import { Page, expect, test } from '@playwright/test';
import { join } from 'node:path';

// CU-570 : profil vide → import de l'avis (vrai PDF fictif, lu par le vrai PDF.js) → retour → valeurs pré-remplies →
// validation, à 320 et 1280 px, hors et pendant une souscription de PER. Les backends sont simulés.
const AVIS = join(__dirname, '..', '..', 'backend', 'src', 'main', 'resources', 'avis-fictifs', 'avis-fictif-personne-seule-2025.pdf');
const BAREME_2025 = [{ debutEuros: 0, taux: 0 }, { debutEuros: 11601, taux: 11 }, { debutEuros: 29580, taux: 30 }, { debutEuros: 84578, taux: 41 }];
const LISTES = { statutMatrimonial: 'MARIE', situationProfessionnelle: 'SALARIE', patrimoine: 'PLUS_100K', produitsDetenus: 'LIVRETS', objectif: 'RETRAITE',
  horizon: 'PLUS_8_ANS', reactionBaisse: 'ATTENDRE', perteAcceptable: 'JUSQU_A_10', financeDurable: 'AUCUNE' };

async function simuler(page: Page) {
  let enVigueur: object | null = null;
  const profils: { reponses: Record<string, unknown>; consentement: boolean; situationFiscale: unknown }[] = [];
  const situation = () => ({ enVigueur, historique: enVigueur ? [enVigueur] : [], annee: 2026, annees: [2026], versements: [], totalDeductible: 0,
    plafondRestant: enVigueur && 4710, economieEstimee: 0, message: null, information: 'Ces montants sont une estimation.', apres70Ans: false });
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
  }
  await page.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ status: 200, json: { 'situation-fiscale': true } }));
  await page.route('**/api/backend/situation-fiscale', (route) => route.fulfill({ status: 200, json: situation() }));
  await page.route('**/api/backend/situation-fiscale/bareme/2025', (route) => route.fulfill({ status: 200, json: BAREME_2025 }));
  await page.route('**/api/backend/situation-fiscale/avis', (route) => {
    const { plafondEuros, anneePlafond, tmi, methode } = route.request().postDataJSON();
    enVigueur = { id: 7, plafondEuros: Number(plafondEuros), anneePlafond, tmi, methode, saisieLe: '2026-12-22T10:00:00+01:00', origine: 'AVIS_IMPOSITION' };
    return route.fulfill({ status: 200, json: situation() });
  });
  await page.route('**/api/backend/profil/versions', (route) => route.fulfill({ status: 200, json: [] }));
  await page.route('**/api/backend/profil', (route) => {
    if (route.request().method() === 'GET') {
      return route.fulfill({ status: 200, json: { statut: 'A_COMPLETER', profil: null } });
    }
    const corps = route.request().postDataJSON();
    profils.push(corps);
    return route.fulfill({ status: 201, json: { version: 1, valideLe: '2026-12-22T10:00:00+01:00', revaliderLe: '2027-12-22T10:00:00+01:00',
      reponses: corps.reponses, profilInvestisseur: 'EQUILIBRE', scoreInvestisseur: 2, information: null } });
  });
  return profils;
}

for (const largeur of [320, 1280]) {
  for (const parcours of ['', '?produit=PER']) {
    test(`profil vide, import de l'avis, retour et validation à ${largeur} px ${parcours}`, async ({ page }) => {
      await page.setViewportSize({ width: largeur, height: 800 });
      const profils = await simuler(page);

      await page.goto(`/profil${parcours}`);
      await expect(page.locator('#plafondRetraiteEuros')).toHaveValue('', { timeout: 30_000 });
      await expect(page.locator('[data-test="origine-fiscale"]')).toHaveCount(0);
      await page.locator('#objectif').selectOption('RETRAITE'); // réponse commencée avant l'import

      await page.locator('[data-test="importer-avis"] a').press('Enter');
      await page.locator('[data-test="fichier-avis"]').setInputFiles(AVIS);
      await page.locator('[data-test="enregistrer-avis"]').click();
      await expect(page.locator('[data-test="retour-profil"]')).toHaveText('Revenir à mon profil');
      const retour = (await page.locator('[data-test="retour-profil"]').boundingBox())!;
      expect(retour.x + retour.width).toBeLessThanOrEqual(largeur);
      await page.locator('[data-test="retour-profil"]').press('Enter');

      await expect(page).toHaveURL(new RegExp(`/profil${parcours.replace('?', '\\?')}$`));
      await expect(page.locator('[data-test="origine-fiscale"]')).toHaveText("Repris de votre avis d'imposition du 22/12/2026");
      await expect(page.locator('#plafondRetraiteEuros')).toHaveValue('4710');
      await expect(page.locator('#plafondRetraiteAnnee')).toHaveValue('2026');
      await expect(page.locator('#tmi')).toHaveValue('30');
      await expect(page.locator('#objectif')).toHaveValue('RETRAITE');
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(largeur);
      expect(profils).toEqual([]); // l'import seul ne valide rien

      for (const [id, valeur] of Object.entries(LISTES)) {
        await page.locator(`#${id}`).selectOption(valeur);
      }
      await page.locator('#anneeDepartRetraite').fill('2045');
      await page.locator('#consentement').check();
      await page.locator('form button[type="submit"]').click();

      if (parcours) {
        await expect(page).toHaveURL(/\/decouvrir\?produit=PER$/);
      } else {
        await expect(page.locator('.message')).toContainText('Profil validé : Équilibré.');
      }
      expect(profils).toEqual([{ reponses: { ...LISTES, plafondRetraiteEuros: 4710, plafondRetraiteAnnee: 2026, tmi: 30, anneeDepartRetraite: 2045 },
        consentement: true, situationFiscale: { id: 7 } }]);
      const stockage = await page.evaluate(() => JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage }));
      expect(stockage).not.toMatch(/4710|MARIE/); // rien dans le stockage du navigateur
    });
  }
}
