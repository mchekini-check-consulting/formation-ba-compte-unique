import { expect, test } from '@playwright/test';

// CU-580 : « Gestion de mon PER » et « Gestion de mon assurance vie » du menu, l'un après l'autre, sans recharger la page.
// Les backends sont simulés.
const CONTRAINTES = { partMinNonCotePct: 4, partMinFaibleRisquePct: 0, horizonAnnees: null, grilleAValider: false };
const etat = (produit: string) => {
  const mode = produit === 'PER' ? 'LIBRE' : 'PILOTEE';
  const changeLe = '2026-11-26T15:30:00+01:00';
  return {
    produit, profilInvestisseur: 'EQUILIBRE', contratsDeTest: false, mandat: { tauxToutComprisPct: 1.5, montantMinimum: 50_000 },
    contrat: { numeroContrat: `${produit}-1`, ouvertLe: changeLe, mode, profil: 'EQUILIBRE', changeLe, encours: 1000, encoursNonCote: 0, contraintes: CONTRAINTES,
      allocation: [], allocationIndisponible: null, historique: [{ mode, profil: 'EQUILIBRE', horizonAnnees: null, frais: 0, changeLe }], reequilibrages: [] },
  };
};

test('menu : le contrat affiché et modifié est celui du dernier clic, même si les réponses arrivent dans le désordre', async ({ page }) => {
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
  }
  let attente: Promise<void> | null = null;
  await page.route('**/api/backend/gestion/contrats', (route) => route.fulfill({ status: 200, json: ['PER', 'AV'].map((produit) => ({ produit, numeroContrat: `${produit}-1`, ouvertLe: '2026-11-26T15:30:00+01:00' })) }));
  await page.route('**/api/backend/gestion?contrat=*', async (route) => {
    const produit = new URL(route.request().url()).searchParams.get('contrat')!.split('-')[0];
    if (produit === 'PER') {
      await attente;
    }
    await route.fulfill({ status: 200, json: etat(produit) });
  });
  let choix: { numeroContrat: string } | null = null;
  await page.route('**/api/backend/gestion/choix', (route) => {
    choix = route.request().postDataJSON();
    return route.fulfill({ status: 200, json: etat(choix!.numeroContrat.split('-')[0]) });
  });
  const per = page.getByRole('link', { name: 'Gestion de mon PER' });
  const assuranceVie = page.getByRole('link', { name: 'Gestion de mon assurance vie' });
  const actuelle = page.locator('[data-test="actuelle"]');

  await page.goto('/gestion?produit=PER');
  await expect(actuelle).toContainText('PER-1', { timeout: 30_000 });
  await page.evaluate(() => document.querySelectorAll('aside, main .top').forEach((e) => e.setAttribute('data-garde', 'oui')));
  await assuranceVie.click();
  await expect(actuelle).toContainText('AV-1');
  await per.click();
  await expect(actuelle).toContainText('PER-1');
  await page.locator('input[name="mode"][value="MANDAT"]').check(); // choix non validé
  await assuranceVie.click();
  await expect(page.locator('input[name="mode"][value="PILOTEE"]')).toBeChecked();

  // Deux clics rapides : la réponse du PER arrive après celle de l'assurance vie.
  let liberer!: () => void;
  attente = new Promise((r) => (liberer = r));
  const reponsePer = page.waitForResponse('**/api/backend/gestion?contrat=PER-1');
  await per.click();
  await assuranceVie.click();
  await expect(actuelle).toContainText('AV-1');
  liberer();
  await reponsePer;
  await expect(actuelle).toContainText('AV-1');

  await page.locator('input[name="mode"][value="LIBRE"]').check();
  await page.locator('[data-test="valider"]').click();
  await expect.poll(() => choix?.numeroContrat).toBe('AV-1');
  await expect(page.locator('[data-garde="oui"]')).toHaveCount(2);
});
