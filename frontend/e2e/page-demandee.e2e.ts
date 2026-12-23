import { Page, expect, test } from '@playwright/test';

// CU-577 : après une expiration, la page demandée ne se rouvre que pour la même cliente, et rien d'elle n'apparaît dans
// l'adresse de la connexion. Les backends sont simulés.
const CONTRAT = 'PER-12345678';
const SUIVI = `/suivi?contrat=${CONTRAT}`;
const CLIENTE1 = '11111111';

interface Etat {
  cliente: string | null;
  cookie: boolean;
}

async function simuler(page: Page, etat: Etat = { cliente: null, cookie: false }): Promise<Etat> {
  const refus = () => ({ status: 401, json: etat.cookie ? { motif: 'EXPIREE' } : {} });
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill(etat.cliente ? { status: 200, json: { identifiant: etat.cliente, expireDansSecondes: 600 } } : refus()));
  }
  await page.route('**/api/backend/connexion', (route) => {
    etat.cliente = route.request().postDataJSON().identifiant;
    etat.cookie = true;
    return route.fulfill({ status: 200, json: { identifiant: etat.cliente } });
  });
  // Le serveur ne donne le contrat qu'à sa titulaire (vérifié par SuiviIT).
  await page.route('**/api/backend/suivi/contrats/*', (route) => route.fulfill(etat.cliente ? { status: 403, json: { message: 'Contrat inaccessible' } } : refus()));
  return etat;
}

async function seConnecter(page: Page, identifiant: string) {
  await page.getByLabel('Identifiant de connexion').fill(identifiant);
  await page.getByLabel('Mot de passe', { exact: true }).fill('factice');
  await page.getByRole('button', { name: 'Me connecter' }).click();
  await expect(page.getByRole('button', { name: 'Me déconnecter' })).toBeVisible({ timeout: 30_000 });
}

async function allerSansRecharger(page: Page, adresse: string) {
  await page.evaluate((a) => {
    history.pushState(null, '', a);
    dispatchEvent(new PopStateEvent('popstate'));
  }, adresse);
}

/** Cliente 1 connectée sur son accueil, puis session expirée quand elle ouvre le suivi de son contrat. */
async function expirerSurLeSuivi(page: Page): Promise<void> {
  const etat = await simuler(page);
  await page.goto('/connexion');
  await seConnecter(page, CLIENTE1);
  etat.cliente = null;
  await allerSansRecharger(page, SUIVI);
  await expect(page.getByText('Session expirée')).toBeVisible();
}

test('session expirée sur le suivi d’un contrat : aucun numéro dans l’adresse de la connexion', async ({ page }) => {
  await expirerSurLeSuivi(page);
  await expect(page).toHaveURL(/\/connexion\?motif=\w+$/);
});

test('session expirée : la même cliente revient à la page demandée', async ({ page }) => {
  await expirerSurLeSuivi(page);
  await seConnecter(page, CLIENTE1);
  await expect(page).toHaveURL(new RegExp(`/suivi\\?contrat=${CONTRAT}$`));
});

test('session expirée : une autre cliente arrive sur son accueil', async ({ page }) => {
  await expirerSurLeSuivi(page);
  await seConnecter(page, '22222222');
  await expect(page).toHaveURL(/\/espace$/);
});

test('page de connexion rechargée après une expiration : accueil', async ({ page }) => {
  await expirerSurLeSuivi(page);
  await page.reload();
  await expect(page.getByText('Session expirée')).toBeVisible();
  await seConnecter(page, CLIENTE1);
  await expect(page).toHaveURL(/\/espace$/);
});

test('lien reçu, sans session : la page s’ouvre après la connexion, sans numéro dans l’adresse de la connexion', async ({ page }) => {
  await simuler(page);
  await page.goto(SUIVI);
  await expect(page).toHaveURL(/\/connexion$/);
  await seConnecter(page, CLIENTE1);
  await expect(page).toHaveURL(new RegExp(`/suivi\\?contrat=${CONTRAT}$`));
});

test('lien reçu, avec l’ancienne session expirée d’une cliente inconnue : accueil', async ({ page }) => {
  await simuler(page, { cliente: null, cookie: true });
  await page.goto(SUIVI);
  await expect(page).toHaveURL(/\/connexion\?motif=expiree$/);
  await seConnecter(page, CLIENTE1);
  await expect(page).toHaveURL(/\/espace$/);
});

test('page affichée à l’expiration : une seule redirection, puis la page rouverte sans les saisies', async ({ page }) => {
  await page.clock.install();
  const etat = await simuler(page);
  const PER = '/souscrire?produit=PER';
  await page.route('**/api/backend/souscriptions/per', (route) => route.fulfill({ status: 200, json: {
    produit: 'PER', profil: 'VALIDE', etape: 'VERSEMENT', minimum: 100, montant: null, origineFonds: null, originePrecision: null, beneficiaires: [], codeEnvoyeLe: null,
    bloqueeJusquAu: null, numeroContrat: null, documentsLus: true, profilGestionParDefaut: 'EQUILIBRE', versionConditions: 'C1', gestion: null, frais: [] } }));
  await page.goto(PER);
  await seConnecter(page, CLIENTE1);
  await expect(page).toHaveURL(/\/souscrire\?produit=PER$/);
  await page.locator('[data-test="montant"]').fill('777');

  // Session expirée : l'action de la cliente est refusée, puis la demande de la page un peu plus tard.
  await page.locator('input[name="origine"][value="REVENUS"]').check();
  await Promise.all([page.waitForResponse('**/connexion/session/activite'), page.clock.fastForward(20_000)]); // saisie déjà signalée
  await page.clock.fastForward(20_000);
  const redirections: string[] = [];
  page.on('framenavigated', (f) => redirections.push(new URL(f.url()).pathname));
  etat.cliente = null;
  let refusee = false;
  await page.route('**/api/backend/souscriptions/per/*', async (route) => {
    await new Promise((fin) => setTimeout(fin, 500));
    await route.fulfill({ status: 401, json: { motif: 'EXPIREE' } });
    refusee = true;
  });
  await page.getByRole('button', { name: 'Continuer' }).click();
  await expect(page.getByText('Session expirée')).toBeVisible();
  await expect.poll(() => refusee).toBe(true);
  await page.waitForTimeout(300);
  expect(redirections).toEqual(['/connexion']);

  await seConnecter(page, CLIENTE1);
  await expect(page).toHaveURL(/\/souscrire\?produit=PER$/);
  await expect(page.locator('[data-test="montant"]')).toHaveValue('');
});

test('versement libre commencé, puis session expirée : la page se rouvre avec un formulaire vide', async ({ page }) => {
  await page.clock.install();
  const etat = await simuler(page);
  const VERSEMENT = '/versement-libre?contrat=AV-12345678';
  await page.route('**/api/backend/versements-libres?contrat=*', (route) => route.fulfill(etat.cliente ? { status: 200, json: {
    numeroContrat: 'AV-12345678', produit: 'AV', mode: 'PILOTEE', profil: 'EQUILIBRE', minimum: 60, compte: 'FR76 **** 1234', soldeCentimes: 500_000,
    nonDeductible: true, repartitionLibre: null } } : { status: 401, json: { motif: 'EXPIREE' } }));
  await page.goto(VERSEMENT);
  await seConnecter(page, CLIENTE1);
  await page.locator('[data-test="montant"]').fill('777');
  await expect(page.locator('[data-test="montant"]')).toHaveValue('777');

  await Promise.all([page.waitForResponse('**/connexion/session/activite'), page.clock.fastForward(20_000)]); // saisie déjà signalée
  etat.cliente = null;
  await page.route('**/api/backend/versements-libres', (route) => route.fulfill({ status: 401, json: { motif: 'EXPIREE' } }));
  await page.locator('[data-test="continuer"]').click();
  await expect(page.getByText('Session expirée')).toBeVisible();
  await seConnecter(page, CLIENTE1);
  await expect(page).toHaveURL(/\/versement-libre\?contrat=AV-12345678$/);
  await expect(page.locator('[data-test="montant"]')).toHaveValue('');
});

test('après « Me déconnecter », la même cliente arrive sur son accueil', async ({ page }) => {
  const etat = await simuler(page);
  await page.route('**/api/backend/connexion/deconnexion', (route) => {
    etat.cliente = null;
    etat.cookie = false;
    return route.fulfill({ status: 204 });
  });
  await page.goto(SUIVI);
  await seConnecter(page, CLIENTE1);
  await expect(page).toHaveURL(new RegExp(`contrat=${CONTRAT}$`));
  await page.getByRole('button', { name: 'Me déconnecter' }).click();
  await expect(page).toHaveURL(/\/connexion$/);
  await seConnecter(page, CLIENTE1);
  await expect(page).toHaveURL(/\/espace$/);
});
