import { Page, expect, test } from '@playwright/test';

// CU-709 « Mes comptes », CU-710 « Verser » avec le Livret A, CU-711 page introuvable et date de lecture : au clavier, à
// 320, 768 et 1280 px. Les backends sont simulés (aucun identifiant ni mot de passe).
const LE = '2026-12-18T08:05:00Z';
const carte = (type: string, id: string, modif: object = {}) => ({
  type, id, reference: id, montant: 1000, statut: null, misAJourLe: null, dateValeur: null, enCoursInvestissement: null, ouvertLe: null, ...modif,
});
const COURANT = carte('COMPTE_COURANT', '5', { reference: 'FR76 •••• •••• •••• •••• •••0 105', statut: 'ACTIF', montant: 123_456.78, misAJourLe: LE });
const LIVRET = carte('LIVRET_A', 'LA-TEST-1A2B3C4D', { montant: 22_950, misAJourLe: LE });
const contrat = (type: string, id: string, modif: object = {}) => carte(type, id, { dateValeur: '2026-12-17', ouvertLe: '2026-12-03', ...modif });
const TOUT = [COURANT, LIVRET, contrat('AV', 'AV-TEST-00000001'), contrat('AV', 'AV-TEST-00000002', { enCoursInvestissement: 100 }), contrat('PER', 'PER-TEST-00000003', { montant: null, dateValeur: null })];
const CONTRATS = [{ numeroContrat: 'AV-TEST-00000001', produit: 'AV', ouvertLe: LE }, { numeroContrat: 'PER-TEST-00000003', produit: 'PER', ouvertLe: LE }];

const livret = (plafondAtteint: boolean) => ({ numero: 'LA-TEST-1A2B3C4D', soldeCentimes: 2_295_000, soldeMisAJourLe: LE, ouvertLe: LE, tauxPct: 1.5, tauxDateEffet: '2026-08-01',
  interetsAcquisCentimes: 0, interetsDepuis: '2026-01-01', plafondCentimes: 2_295_000, versableCentimes: 0, plafondAtteint });

type Reponse = { status: number; json?: unknown };
interface Serveur { comptes: Reponse; livret: Reponse; contrats: Reponse; lus: string[] }

async function simuler(page: Page, modif: Partial<Serveur> = {}, connectee = true): Promise<Serveur> {
  const serveur: Serveur = {
    comptes: { status: 200, json: { cartes: TOUT, livretAIndisponible: false, contratsIndisponibles: false } },
    livret: { status: 200, json: livret(false) }, contrats: { status: 200, json: CONTRATS }, lus: ['DIC'], ...modif,
  };
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill(connectee ? { status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } } : { status: 401 }));
  }
  await page.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ status: 200, json: { 'versement-libre': true, 'suivi-contrat': true } }));
  await page.route('**/api/backend/mes-comptes', (route) => route.fulfill(serveur.comptes));
  await page.route('**/api/backend/livret-a/mon-livret', (route) => route.fulfill(serveur.livret));
  await page.route('**/api/backend/gestion/contrats', (route) => route.fulfill(serveur.contrats));
  const documents = () => ({ status: 200, json: { produit: 'AV', peutContinuer: serveur.lus.length === 2,
    documents: ['DIC', 'FICHE_PRODUIT'].map((code) => ({ code, titre: `Titre ${code}`, version: '2026-01', contenu: `Contenu ${code}`, ouvert: true, lu: serveur.lus.includes(code),
      luLe: serveur.lus.includes(code) ? '2026-12-18T23:30:00Z' : null })) } });
  await page.route('**/api/backend/decouverte?produit=AV', (route) => route.fulfill(documents()));
  await page.route('**/api/backend/decouverte/lectures', (route) => {
    serveur.lus.push(route.request().postDataJSON().document);
    return route.fulfill(documents());
  });
  return serveur;
}

const el = (page: Page, nom: string) => page.locator(`[data-test="${nom}"]`);

// La police dépend de l'appareil : avec une police large, un grand montant ne doit pas sortir de sa carte.
test('CU-709 : 320 px et police large : les grands montants tiennent dans leur carte', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 800 });
  await simuler(page, { comptes: { status: 200, json: { livretAIndisponible: false, contratsIndisponibles: false, cartes: [COURANT, contrat('AV', 'AV-TEST-00000001', { montant: 1_234_567.89 })] } } });
  await page.goto('/comptes');
  await expect(page.locator('.card.compte')).toHaveCount(2, { timeout: 30_000 });
  await page.addStyleTag({ content: '.espace, .espace * { font-family: Verdana, "DejaVu Sans", sans-serif !important; }' });
  expect(await page.locator('.card.compte').evaluateAll((cartes) => cartes.map((c) => c.scrollWidth - c.clientWidth))).toEqual([0, 0]);
});

for (const largeur of [320, 768, 1280]) {
  test.describe(`${largeur} px`, () => {
    test.beforeEach(({ page }) => page.setViewportSize({ width: largeur, height: 800 }));
    const sansDebordement = async (page: Page, ou: string) => {
      expect(await page.evaluate(() => document.documentElement.scrollWidth), ou).toBeLessThanOrEqual(largeur);
      // Rien ne sort non plus d'une carte ou d'un bouton.
      expect(await page.evaluate(() => [...document.querySelectorAll('.page .card, .page .carte, .page .btn')].filter((e) => e.scrollWidth > e.clientWidth + 1).map((e) => e.textContent)), ou).toEqual([]);
    };

    test('CU-709 : une carte par produit ; ouvrir au clavier puis « ← Retour » ramène à la carte ouverte', async ({ page }) => {
      await simuler(page);
      await page.goto('/comptes');
      const cartes = page.locator('.card.compte');
      await expect(cartes).toHaveCount(5, { timeout: 30_000 });
      await expect(cartes.nth(1)).toContainText('Mis à jour le 18/12/2026 à 09:05');
      await expect(cartes.nth(3)).toContainText('en cours d’investissement');
      await expect(cartes.nth(4)).toContainText('Montant momentanément indisponible');
      await expect(cartes.nth(4)).toContainText('PER-TEST-00000003');
      await sansDebordement(page, 'mes comptes');
      for (const [rang, adresse] of [[0, /\/comptes\/5\?/], [1, /\/mon-livret-a\?/], [4, /\/suivi\?contrat=PER-TEST-00000003/]] as const) {
        await cartes.nth(rang).focus();
        await page.keyboard.press('Enter');
        await expect(page).toHaveURL(adresse);
        await page.locator('a.retour').focus();
        await page.keyboard.press('Enter');
        await expect(page).toHaveURL(/\/comptes#produit-/);
        await expect(cartes.nth(rang)).toBeFocused();
        await expect(cartes.nth(rang)).toBeInViewport();
      }
    });

    test('CU-709 : Livret A et contrats illisibles : messages au-dessus de la carte du compte', async ({ page }) => {
      await simuler(page, { comptes: { status: 200, json: { cartes: [{ ...COURANT, montant: 0 }], livretAIndisponible: true, contratsIndisponibles: true } } });
      await page.goto('/comptes');
      await expect(el(page, 'livret-indisponible')).toHaveText('Les informations du Livret A sont momentanément indisponibles.', { timeout: 30_000 });
      await expect(el(page, 'contrats-indisponibles')).toBeVisible();
      await expect(page.locator('.card.compte')).toHaveCount(1);
      await expect(el(page, 'montant')).toHaveText(/^0,00\s€$/);
      await sansDebordement(page, 'indisponibilités');
    });

    test('CU-710 : plafond atteint et contrats illisibles, « Réessayer », puis Mon Livret A, au clavier', async ({ page }) => {
      const serveur = await simuler(page, { livret: { status: 200, json: livret(true) }, contrats: { status: 500 } });
      await page.goto('/versement-libre');
      await expect(page.locator('h1')).toHaveText('Verser', { timeout: 30_000 });
      await expect(page.locator('.ariane li').last()).toHaveText('Verser');
      await expect(page.locator('#choix')).toHaveText('Où voulez-vous verser ?');
      await expect(el(page, 'livret-a')).toHaveText('Livret A · LA-TEST-1A2B3C4D · Plafond atteint');
      await expect(el(page, 'contrats-indisponibles')).toHaveText('Vos contrats sont momentanément indisponibles.');
      await sansDebordement(page, 'contrats illisibles');
      serveur.contrats = { status: 200, json: CONTRATS };
      await el(page, 'reessayer').focus();
      await page.keyboard.press('Enter');
      await expect(page.locator('.contrats a')).toHaveCount(3);
      await expect(page.locator('#choix')).toBeFocused();
      await sansDebordement(page, 'choix');
      await page.keyboard.press('Tab');
      await expect(el(page, 'livret-a')).toBeFocused();
      await page.keyboard.press('Enter');
      await expect(page).toHaveURL(/\/mon-livret-a$/);
    });

    test('CU-710 : Livret A illisible, puis aucun produit d’épargne', async ({ page }) => {
      const serveur = await simuler(page, { livret: { status: 500 }, contrats: { status: 200, json: [] } });
      await page.goto('/versement-libre');
      await expect(el(page, 'livret-indisponible')).toBeVisible({ timeout: 30_000 });
      await expect(el(page, 'aucun-produit')).toHaveCount(0);
      await sansDebordement(page, 'Livret A illisible');
      serveur.livret = { status: 404 };
      await el(page, 'reessayer').press('Enter');
      await expect(el(page, 'aucun-produit')).toHaveText("Vous n'avez pas encore de produit d'épargne.");
      await sansDebordement(page, 'aucun produit');
      await page.getByRole('link', { name: 'Voir les produits à souscrire' }).press('Enter');
      await expect(page).toHaveURL(/\/espace#epargne$/);
    });

    test('CU-711 : adresse inconnue, visiteur puis cliente connectée', async ({ page }) => {
      await simuler(page, {}, false);
      await page.goto('/adresse-tapee/inconnue');
      await expect(page.locator('h1')).toHaveText("Cette page n'existe pas", { timeout: 30_000 });
      await expect(page.locator('body')).not.toContainText('adresse-tapee');
      await expect(page.locator('aside nav')).toHaveCount(0);
      await sansDebordement(page, 'visiteur');
      await page.getByRole('link', { name: 'Retour à l\'accueil' }).press('Enter');
      await expect(page).toHaveURL(/:\d+\/$/);

      await page.unrouteAll();
      await simuler(page);
      await page.goto('/adresse-tapee/inconnue');
      await expect(page.locator('.page h1')).toHaveText("Cette page n'existe pas", { timeout: 30_000 });
      await expect(page.locator('aside nav')).toHaveCount(1);
      await expect(page.locator('body')).not.toContainText('adresse-tapee');
      await sansDebordement(page, 'connectée');
      await page.getByRole('link', { name: 'Retour à mon espace' }).press('Enter');
      await expect(page).toHaveURL(/\/espace$/);
    });

    test('CU-711 : document lu avec sa date ; l’autre case, vide, reçoit sa date quand la cliente la coche', async ({ page }) => {
      await simuler(page);
      await page.goto('/decouvrir?produit=AV');
      await expect(el(page, 'document-DIC').locator('[data-test="lu-le"]')).toHaveText('Lu le 19/12/2026', { timeout: 30_000 });
      const fiche = el(page, 'document-FICHE_PRODUIT');
      await expect(fiche.locator('[data-test="case"]')).not.toBeChecked();
      await expect(fiche.locator('[data-test="lu-le"]')).toHaveCount(0);
      await fiche.locator('[data-test="case"]').focus();
      await page.keyboard.press('Space');
      await expect(fiche.locator('[data-test="lu-le"]')).toHaveText('Lu le 19/12/2026');
      await sansDebordement(page, 'documents');
    });
  });
}
