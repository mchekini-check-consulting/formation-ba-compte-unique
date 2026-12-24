import { Page, expect, test } from '@playwright/test';

// CU-600 : dossier de prêt immobilier dans l'espace, serveur simulé : largeurs, clavier, connexion et stockage du navigateur.
const VIDE = {
  id: 7, version: 1, statut: 'EN_PREPARATION', etape: 'PROJET', aCompleter: ['PROJET', 'COUT', 'FINANCEMENT'], modifieLe: '2026-12-24T10:00:00+01:00',
  effaceLe: '2027-06-24', simuleeLe: null, fraisACompleter: false,
  bien: { avancement: null, natureBien: null, usage: null, departement: null, commune: null, surface: null, dpe: null, loyerPrevu: null, dateLimite: null as string | null },
  cout: { prix: null as number | null, travaux: null, fraisAgence: null, fraisNotaire: null as number | null, proprietaireRecent: null }, fraisNotaireOrigine: null as string | null,
  coutTotal: null as number | null, apport: null as number | null, origines: [] as string[], dureeAns: null as number | null, montant: null as number | null,
  messageDateLimite: null as string | null, messageUsure: null as string | null, compteRequis: null,
};

async function serveur(page: Page, connectee = () => true) {
  let dossier = structuredClone(VIDE);
  let existe = false;
  await page.route('**/api/**', (r) => r.fulfill({ status: 404 }));
  await page.route('**/api/backend/fonctionnalites', (r) => r.fulfill({ status: 200, json: { 'demande-credit-immo': true, 'simulateur-credit-immo': true } }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (r) => (connectee() ? r.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }) : r.fulfill({ status: 401 })));
  }
  await page.route('**/api/backend/simulateur-credit-immo/frais-notaire', (r) => r.fulfill({ status: 200, json: { total: 20119.95 } }));
  await page.route('**/api/backend/dossiers-credit-immo', (r) => {
    if (r.request().method() === 'POST') {
      existe = true;
      return r.fulfill({ status: 201, json: dossier });
    }
    return r.fulfill({ status: 200, json: { dossiers: existe ? [{ id: 7, natureBien: 'ANCIEN', commune: null, prix: null, modifieLe: VIDE.modifieLe, effaceLe: VIDE.effaceLe, dateLimite: null }] : [], simuleeLe: null, compteRequis: null, departements: [{ code: '33', nom: 'Gironde' }] } });
  });
  await page.route('**/api/backend/dossiers-credit-immo/7', (r) => r.fulfill({ status: 200, json: dossier }));
  await page.route('**/api/backend/dossiers-credit-immo/7/*', (r) => {
    const corps = r.request().postDataJSON();
    const etape = r.request().url().split('/').pop();
    dossier = { ...dossier, version: dossier.version + 1 };
    if (etape === 'projet') {
      dossier = { ...dossier, bien: corps.bien, etape: 'COUT', aCompleter: ['COUT', 'FINANCEMENT'], messageDateLimite: 'Votre date limite est dans moins de 30 jours. Prévenez votre notaire : il peut demander un délai supplémentaire au vendeur.' };
    } else if (etape === 'cout') {
      dossier = { ...dossier, cout: { ...corps.cout, fraisNotaire: 20119.95 }, fraisNotaireOrigine: 'ESTIMES', coutTotal: 270119.95, etape: 'FINANCEMENT', aCompleter: ['FINANCEMENT'] };
    } else {
      dossier = { ...dossier, apport: corps.apport, origines: corps.origines, dureeAns: corps.dureeAns, montant: 200000, etape: 'RECAPITULATIF', aCompleter: [], messageUsure: 'Aux taux du jour et avec une caution, le TAEG estimé dépasse le taux maximum autorisé. Vous pouvez continuer votre dossier.' };
    }
    return r.fulfill({ status: 200, json: dossier });
  });
}

/** Tabulation jusqu'à l'élément voulu : prouve qu'il est atteignable au clavier, dans l'ordre de la page. */
async function tabuler(page: Page, test: string) {
  for (let i = 0; i < 60; i++) {
    if (await page.evaluate((t) => document.activeElement?.getAttribute('data-test') === t || document.activeElement?.id === t, test)) {
      return;
    }
    await page.keyboard.press('Tab');
  }
  throw new Error(`« ${test} » n'est pas atteint au clavier`);
}

/** Choix dans une liste au clavier : première lettre du libellé. */
async function choisir(page: Page, champ: string, touches: string) {
  await tabuler(page, champ);
  await page.keyboard.type(touches);
}

for (const largeur of [320, 768, 1280]) {
  test(`${largeur} px : dossier complet au clavier, rien ne dépasse, rien dans l'adresse ni le stockage`, async ({ page }, info) => {
    await page.setViewportSize({ width: largeur, height: 900 });
    await serveur(page);
    await page.goto('/dossier-pret-immobilier');
    await expect(page.locator('[data-test="de-zero"]')).toBeVisible({ timeout: 30_000 });
    const cadre = async (nom: string) => {
      await page.screenshot({ path: info.outputPath(`${nom}.png`), fullPage: true });
      expect(await page.evaluate(() => document.documentElement.scrollWidth), nom).toBeLessThanOrEqual(largeur);
    };
    await cadre('0-depart');
    await tabuler(page, 'de-zero');
    await page.keyboard.press('Enter');
    await expect(page.locator('[data-test="titre-etape"]')).toBeFocused();

    await choisir(page, 'avancement', 'La promesse');
    await tabuler(page, 'dateLimite');
    await page.keyboard.type('10012027');
    await choisir(page, 'natureBien', 'Bien ancien');
    await choisir(page, 'usage', 'Ma résidence principale');
    await choisir(page, 'departement', '33');
    await tabuler(page, 'commune');
    await page.keyboard.type('7 rue Secrète, Bordeaux');
    await tabuler(page, 'surface');
    await page.keyboard.type('71,5');
    await cadre('1-projet');
    await tabuler(page, 'continuer');
    await page.keyboard.press('Enter');

    await expect(page.locator('[data-test="titre-etape"]')).toHaveText('Coût et frais');
    await tabuler(page, 'prix');
    await page.keyboard.type('250000');
    await expect(page.locator('[data-test="estimation"]')).toContainText('119,95');
    await cadre('2-cout');
    await page.keyboard.press('Enter');

    await expect(page.locator('[data-test="titre-etape"]')).toHaveText('Apport et durée');
    await tabuler(page, 'apport');
    await page.keyboard.type('70119,95');
    await tabuler(page, 'origine-EPARGNE');
    await page.keyboard.press('Space');
    await tabuler(page, 'dureeAns');
    await page.keyboard.type('20');
    await cadre('3-financement');
    await page.keyboard.press('Enter');

    await expect(page.locator('[data-test="enregistre"]')).toBeVisible();
    await expect(page.locator('[data-test="date-limite-dossier"]')).toContainText('10 janvier 2027');
    await tabuler(page, 'supprimer');
    await page.keyboard.press('Enter');
    await expect(page.locator('[data-test="garder"]')).toBeFocused();
    await cadre('4-recapitulatif');

    expect(new URL(page.url()).pathname + new URL(page.url()).search).toBe('/dossier-pret-immobilier');
    const stockage = await page.evaluate(() => JSON.stringify([{ ...localStorage }, { ...sessionStorage }]));
    expect(stockage).not.toMatch(/Secrète|250000|70119|71[.,]5/);
  });
}

test('visiteuse : « Commencer mon dossier » passe par la connexion, puis ouvre le dossier', async ({ page }) => {
  let connectee = false;
  await serveur(page, () => connectee);
  await page.route('**/api/backend/connexion', (r) => {
    connectee = true;
    return r.fulfill({ status: 200, json: { identifiant: '12345678' } });
  });
  await page.route('**/api/backend/decouverte-credit-immo', (r) => r.fulfill({ status: 200, json: { version: '1', versionDu: '2026-12-24', creeLe: '2026-12-24', avertissement: null, parties: [], exemple: null, exempleIndisponible: '', informations: [], engagement: '' } }));
  await page.goto('/decouvrir-pret-immobilier');
  await page.getByRole('link', { name: 'Commencer mon dossier' }).click({ timeout: 30_000 });
  await expect(page).toHaveURL(/\/connexion$/);
  await page.getByLabel('Identifiant de connexion').fill('12345678');
  await page.getByLabel('Mot de passe', { exact: true }).fill('factice');
  await page.getByRole('button', { name: 'Me connecter' }).click();
  await expect(page).toHaveURL(/\/dossier-pret-immobilier$/);
  await expect(page.locator('[data-test="de-zero"]')).toBeVisible();
});
