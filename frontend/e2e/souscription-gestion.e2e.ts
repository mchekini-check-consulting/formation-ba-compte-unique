import { expect, test } from '@playwright/test';

// SOU-02 (CU-528) : tunnel de souscription à 320 px et au clavier, du versement à la confirmation, en gestion libre
// (60 % fonds en euros, 40 % sur une unité de compte). Les backends sont simulés (aucun identifiant ni mot de passe).

const UC = 'QZ0000000215';
const CHOISIE = '2026-12-22T10:00:00+01:00';
const REGLES = { profilInvestisseur: 'EQUILIBRE', mandat: { tauxToutComprisPct: 1.6, montantMinimum: 50_000 }, repartitionActive: true, minimumParSupport: 50 };
const FE = { codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', nonCote: false, partPct: 100, montant: 500 };
const ETAT = {
  produit: 'AV', profil: 'VALIDE', etape: 'VERSEMENT', minimum: 100, montant: null as number | null, origineFonds: null as string | null, originePrecision: null,
  beneficiaires: [], codeEnvoyeLe: null as string | null, bloqueeJusquAu: null, numeroContrat: null as string | null, documentsLus: true,
  profilGestionParDefaut: 'EQUILIBRE', frais: [{ type: 'UNITES_DE_COMPTE', tauxPct: 0.65 }], versionConditions: 'AV-1', gestion: null as unknown,
};

test.use({ viewport: { width: 320, height: 640 } });

test('320 px, au clavier : versement, gestion libre, supports 60/40, récapitulatif, signature', async ({ page }) => {
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
  }
  await page.route('**/api/backend/catalogue/supports?produit=AV*', (route) => route.fulfill({ status: 200, json: {
    produit: 'AV', profilValide: true, profilInvestisseur: 'EQUILIBRE', fraisContratPct: 0.65, message: null,
    supports: [{ codeIsin: UC, nom: 'Obligations Crédit Euro ISR Long Terme', categorie: 'Obligations', niveauRisque: 2, fraisSupportPct: 0.5, valeurLiquidative: 100,
      dateVl: '2026-12-03', nonCote: false, label: null, periodiciteVl: 'quotidienne' }],
  } }));
  let etat = { ...ETAT };
  const envois: Record<string, unknown>[] = [];
  const url = '**/api/backend/souscriptions/av';
  await page.route(url, (route) => route.fulfill({ status: 200, json: etat }));
  await page.route(`${url}/versement`, (route) => {
    etat = { ...etat, etape: 'SIGNATURE', montant: 500, origineFonds: 'REVENUS',
      gestion: { mode: 'PILOTEE', profil: 'EQUILIBRE', choisieLe: null, repartitionChoisie: null, repartition: [FE], version: 'v0', refus: null, etapeACorriger: null, regles: REGLES } };
    return route.fulfill({ status: 200, json: etat });
  });
  await page.route(`${url}/gestion`, (route) => {
    const demande = route.request().postDataJSON();
    envois.push(demande);
    etat = { ...etat, gestion: { mode: 'LIBRE', profil: null, choisieLe: CHOISIE, version: `v${envois.length}`, refus: null, etapeACorriger: null, regles: REGLES,
      repartitionChoisie: demande.repartition ?? { choix: 'FONDS_EUROS', saisie: null, lignes: null },
      repartition: demande.repartition ? [{ ...FE, partPct: 60, montant: 300 }, { codeSupport: UC, nom: 'Obligations Crédit Euro ISR Long Terme', nonCote: false, partPct: 40, montant: 200 }] : [FE] } };
    return route.fulfill({ status: 200, json: etat });
  });
  await page.route(`${url}/code`, (route) => {
    etat = { ...etat, codeEnvoyeLe: CHOISIE };
    return route.fulfill({ status: 200, json: etat });
  });
  let signature: unknown = null;
  await page.route(`${url}/signature`, (route) => {
    signature = route.request().postDataJSON();
    etat = { ...etat, etape: 'SIGNEE', numeroContrat: 'AV-1A2B3C4D' };
    return route.fulfill({ status: 200, json: etat });
  });
  const sansDebordement = async () =>
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320);
  const test_ = (nom: string) => page.locator(`[data-test="${nom}"]`);

  await page.goto('/souscrire?produit=AV');
  await expect(test_('montant')).toBeVisible({ timeout: 30_000 }); // 1er chargement de la page
  await test_('montant').fill('500');
  await page.locator('input[name="origine"][value="REVENUS"]').focus();
  await page.keyboard.press('Space');
  await expect(test_('continuer')).toBeEnabled(); // un bouton encore grisé ignore le focus, puis « Entrée »
  await test_('continuer').focus();
  await page.keyboard.press('Enter');

  await expect(test_('etape')).toHaveText('Étape 4 sur 6 : Ma gestion');
  await sansDebordement();
  await expect(page.locator('input[name="mode"][value="PILOTEE"]')).toBeChecked();
  await page.locator('input[name="mode"][value="PILOTEE"]').focus();
  await page.keyboard.press('ArrowDown');
  await expect(page.locator('input[name="mode"][value="LIBRE"]')).toBeChecked();
  await page.keyboard.press('Enter');

  await expect(test_('etape')).toHaveText('Étape 5 sur 7 : Mes supports');
  await test_('choix-FONDS_EUROS').focus();
  await page.keyboard.press('ArrowDown');
  await test_('ajouter-ligne').focus();
  await page.keyboard.press('Enter');
  await test_('valeur-0').fill('60');
  await test_('support-1').selectOption(UC);
  await test_('valeur-1').fill('40');
  await expect(test_('calcule-1')).toHaveText(/200,00/);
  await sansDebordement();
  await test_('valeur-1').press('Enter');

  await expect(test_('recap-gestion')).toContainText('Gestion libre');
  await expect(test_('recap-repartition')).toContainText('40,00');
  await sansDebordement();
  expect(envois).toEqual([
    { mode: 'LIBRE', profil: null, repartition: null },
    { mode: 'LIBRE', profil: null, repartition: { choix: 'NOUVELLE', saisie: 'POURCENTAGE', lignes: [{ codeSupport: 'FONDS_EUROS', valeur: 60 }, { codeSupport: UC, valeur: 40 }] } },
  ]);
  await test_('code').press('Enter');
  await page.locator('#code-sms').fill('123456');
  await page.locator('#code-sms').press('Enter');
  await expect(test_('signee')).toContainText('AV-1A2B3C4D');
  await expect(test_('etape')).toHaveText('Étape 7 sur 7 : Confirmation');
  expect(signature).toEqual({ code: '123456', versionConditions: 'AV-1', versionGestion: 'v2' });
});
