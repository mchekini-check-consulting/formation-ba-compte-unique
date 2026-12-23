import { Page, expect, test } from '@playwright/test';

// CU-571 : dans le même onglet, sans recharger la page, la cliente suivante ne voit rien de ce que la précédente a saisi.
// Et un simulateur public garde sa simulation pour la visiteuse qui se connecte ensuite. Les backends sont simulés.
const ETAT = {
  profil: 'VALIDE', etape: 'VERSEMENT', minimum: 100, montant: null, origineFonds: null, originePrecision: null, beneficiaires: [], codeEnvoyeLe: null,
  bloqueeJusquAu: null, numeroContrat: null, documentsLus: true, profilGestionParDefaut: 'EQUILIBRE', versionConditions: 'C1', gestion: null, frais: [],
};
const SIMULATION_AV = { versementInitial: 5000, versementProgramme: 0, frequence: 'AUCUNE', dureeAns: 8, capital: 6000 };
const SIMULATION_PER = { versementInitial: 5000, versementMensuel: 0, ageDepart: 64, capital: 7000 };

async function simuler(page: Page) {
  let cliente: string | null = null;
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill(cliente ? { status: 200, json: { identifiant: cliente, expireDansSecondes: 600 } } : { status: 401, json: {} }));
  }
  await page.route('**/api/backend/connexion', (route) => {
    cliente = route.request().postDataJSON().identifiant;
    return route.fulfill({ status: 200, json: { identifiant: cliente } });
  });
  await page.route('**/api/backend/connexion/deconnexion', (route) => {
    cliente = null;
    return route.fulfill({ status: 204 });
  });
  for (const produit of ['PER', 'AV']) {
    await page.route(`**/api/backend/souscriptions/${produit.toLowerCase()}`, (route) => route.fulfill({ status: 200, json: { ...ETAT, produit } }));
  }
}

async function seConnecter(page: Page, identifiant: string) {
  await page.getByLabel('Identifiant de connexion').fill(identifiant);
  await page.getByLabel('Mot de passe', { exact: true }).fill('factice');
  await page.getByRole('button', { name: 'Me connecter' }).click();
}

/** Changement d'adresse sans recharger la page : la mémoire de l'application est gardée. */
async function allerSansRecharger(page: Page, adresse: string) {
  await page.evaluate((a) => {
    history.pushState(null, '', a);
    dispatchEvent(new PopStateEvent('popstate'));
  }, adresse);
}

for (const produit of ['PER', 'AV'] as const) {
  const adresse = `/souscrire?produit=${produit}`;
  const cle = produit === 'AV' ? 'simulation-assurance-vie' : 'simulation-per';
  const simulation = produit === 'AV' ? SIMULATION_AV : SIMULATION_PER;

  test(`${produit} : la cliente 2 ne voit ni la saisie ni la simulation de la cliente 1`, async ({ page }) => {
    await simuler(page);
    await page.goto(adresse);
    await seConnecter(page, '11111111');
    await page.locator('[data-test="montant"]').fill('777', { timeout: 30_000 });
    await page.locator('input[name="origine"][value="REVENUS"]').check();
    if (produit === 'AV') {
      await page.locator('[data-test="ajouter"]').click();
      await page.getByLabel('Prénom').fill('Léa');
    }
    await page.evaluate(([c, s]) => localStorage.setItem(c, s), [cle, JSON.stringify({ ...simulation, expireLe: Date.now() + 3_600_000 })]);

    await page.getByRole('button', { name: 'Me déconnecter' }).click();
    await expect(page).toHaveURL(/\/connexion$/);
    await seConnecter(page, '22222222');
    await expect(page.getByRole('button', { name: 'Me déconnecter' })).toBeVisible();
    await allerSansRecharger(page, adresse);

    await expect(page.locator('[data-test="montant"]')).toBeVisible();
    await expect(page.locator('[data-test="montant"]')).toHaveValue('');
    await expect(page.locator('input[name="origine"]:checked')).toHaveCount(0);
    await expect(page.locator('[data-test="beneficiaire"]')).toHaveCount(0);
    await expect(page.locator('[data-test="votre-simulation"]')).toHaveCount(0);
  });

  test(`${produit} : une visiteuse qui simule puis se connecte garde sa simulation`, async ({ page }) => {
    await simuler(page);
    await page.goto('/connexion');
    await page.evaluate(([c, s]) => localStorage.setItem(c, s), [cle, JSON.stringify({ ...simulation, expireLe: Date.now() + 3_600_000 })]);
    await page.goto(adresse);
    await expect(page).toHaveURL(/\/connexion\?suite=/);
    await seConnecter(page, '22222222');

    await expect(page.locator('[data-test="votre-simulation"]')).toBeVisible();
    await expect(page.locator('[data-test="montant"]')).toHaveValue('5000');
  });
}
