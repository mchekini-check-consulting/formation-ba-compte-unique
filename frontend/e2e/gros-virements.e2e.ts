import { Page, expect, test } from '@playwright/test';

// CU-707 : gros virement au clavier, de la saisie à la signature, et page du conseiller, à 320, 768 et 1280 px.
// Backends simulés, aucun identifiant réel.
const BENEFICIAIRE = { id: 5, libelle: 'Garage', nomVerifie: 'Garage Martin et Fils Automobiles', ibanMasque: '•••• 0202', ajouteLe: '2026-11-11T09:00:00Z', verification: 'vérifié' };
const DEMANDE = { id: 31, statut: 'BLOQUE', nomBeneficiaire: BENEFICIAIRE.nomVerifie, ibanMasque: '•••• 0202', montantCentimes: 2_290_000, libelle: '', motif: 'Achat d’une voiture',
  creeLe: '2027-01-08T09:00:00Z', echeance: '2027-01-12T09:00:00Z', motifDecision: null, codesBloquesJusquAu: null, justificatif: true };
const SEUIL = { message: 'Avec ce virement, vos virements du jour atteignent 22 900 €. À partir de 10 000 € par jour, votre conseiller doit donner son accord.',
  termine: false, seuil: 'JOUR', totalCentimes: 2_290_000, seuilCentimes: 1_000_000, depotPossible: true, messageDepot: null, environnementTest: true };
const PDF = { name: 'facture.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF-1.4') };

const sansDebordement = async (page: Page, largeur: number, zone: string) => {
  const { defilable, hors } = await page.evaluate((z) => ({
    defilable: document.documentElement.scrollWidth,
    hors: [...document.querySelectorAll<HTMLElement>(`${z} *`)].filter((e) => !e.closest('.tableau') && e.getBoundingClientRect().right > document.documentElement.clientWidth + 1).map((e) => e.tagName + ' ' + e.textContent),
  }), zone);
  expect(hors).toEqual([]);
  expect(defilable).toBeLessThanOrEqual(largeur);
};

// Vraie coupure : le navigateur donne son message technique (« Failed to fetch »), jamais affiché à la cliente.
test('connexion coupée : envoi, annulation, code et signature donnent un message clair ; « Retour » garde la saisie', async ({ page }) => {
  let demandes: object[] = [];
  await page.route('**/api/**', (r) => r.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (r) => r.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
  }
  await page.route('**/api/backend/comptes', (r) => r.fulfill({ status: 200, json: [{ id: 5, ibanMasque: 'FR76 •••• 105', statut: 'ACTIF', soldeCentimes: 30_000_000, soldeMisAJourLe: DEMANDE.creeLe, premierVersementAttendu: false }] }));
  await page.route('**/api/backend/beneficiaires', (r) => r.fulfill({ status: 200, json: [BENEFICIAIRE] }));
  await page.route('**/api/backend/virements', (r) => r.fulfill({ status: 422, json: SEUIL }));
  await page.route('**/api/backend/virements/demandes', (r) => (r.request().method() === 'POST' ? r.abort() : r.fulfill({ status: 200, json: demandes })));
  await page.route('**/api/backend/virements/demandes/31/*', (r) => r.abort());

  await page.goto('/versement');
  await page.locator('#vir-montant').fill('22900', { timeout: 30_000 });
  await page.locator('#vir-libelle').fill('Voiture');
  await page.getByRole('button', { name: 'Continuer' }).click();
  await page.locator('#acc-motif').fill('Achat');
  await page.locator('#acc-fichier').setInputFiles(PDF);
  await page.getByRole('button', { name: 'Envoyer ma demande' }).click();
  await expect(page.locator('#acc-fichier-erreur')).toHaveText('L’envoi a été interrompu. Réessayez : votre demande ne sera pas envoyée deux fois.');
  await page.getByRole('button', { name: 'Retour', exact: true }).click();
  await expect(page.locator('#vir-montant')).toHaveValue('22900');
  await expect(page.locator('#vir-libelle')).toHaveValue('Voiture');

  demandes = [{ ...DEMANDE, statut: 'AUTORISE' }];
  await page.reload();
  const message = page.locator('.demandes .message');
  await page.getByRole('button', { name: 'Signer mon virement' }).click({ timeout: 30_000 });
  await expect(message).toHaveText('Votre demande n’a pas pu aboutir. Réessayez dans un instant.');
  await page.getByRole('button', { name: 'Annuler ma demande' }).click();
  await page.getByRole('button', { name: 'Oui, annuler ma demande' }).click();
  await expect(page.getByRole('button', { name: 'Oui, annuler ma demande' })).toHaveCount(0);
  await expect(message).toHaveText('Votre demande n’a pas pu aboutir. Réessayez dans un instant.');

  await page.route('**/api/backend/virements/demandes/31/code', (r) => r.fulfill({ status: 202, json: { virementId: 40, beneficiaire: 'Garage', nomBeneficiaire: 'Garage',
    ibanMasque: '•••• 0202', montantCentimes: 2_290_000, libelle: '', message: 'Un code à 6 chiffres vous a été envoyé par SMS.' } }));
  // Le serveur traite la signature, puis la réponse se perd.
  let signatures = 0;
  let relectures = 0;
  const compte = (soldeCentimes: number) => ({ id: 5, ibanMasque: 'FR76 •••• 105', statut: 'ACTIF', soldeCentimes, soldeMisAJourLe: DEMANDE.creeLe, premierVersementAttendu: false });
  await page.route('**/api/backend/virements/40/signature', (r) => {
    signatures++;
    demandes = [{ ...DEMANDE, statut: 'EXECUTE' }];
    return r.abort();
  });
  await page.route('**/api/backend/comptes', (r) => r.fulfill({ status: 200, json: [compte(30_000_000 - signatures * 2_290_000)] }));
  await page.route('**/api/backend/comptes/5/versements', (r) => {
    relectures++;
    return r.fulfill({ status: 200, json: { iban: null, mouvements: Array.from({ length: signatures }, () => ({ date: DEMANDE.creeLe, libelle: 'Virement', emetteur: null, beneficiaire: 'Garage', ibanMasque: '•••• 0202', montantCentimes: 2_290_000, sortant: true, simule: false, statut: null, recredit: false, motif: null })) } });
  });
  await page.getByRole('button', { name: 'Signer mon virement' }).click();
  await page.locator('#vir-code').fill('123456');
  await page.getByRole('button', { name: 'Valider le virement' }).click();
  const coupee = page.locator('.virement .message');
  await expect(coupee).toHaveText('La connexion a été coupée. Votre virement est peut-être déjà parti : vérifiez l’historique de vos mouvements avant de recommencer.');
  await expect(coupee).toBeFocused();
  await expect(page.locator('#vir-code')).toHaveCount(0);
  await expect(page.locator('app-carte-compte .solde')).toHaveText(/277\s100,00/);
  await expect(page.locator('app-rubrique-versements .mouvements li')).toHaveCount(1);
  await expect(page.locator('[data-test="demande-31"]')).toContainText('Signé');
  expect(relectures).toBeGreaterThan(0);
  expect(signatures).toBe(1);
  await expect(page.locator('body')).not.toContainText('Failed to fetch');
});

for (const largeur of [320, 768, 1280]) {
  test(`${largeur} px : demande au conseiller au clavier, annulation, puis signature du virement autorisé`, async ({ page }) => {
    await page.setViewportSize({ width: largeur, height: 900 });
    let demandes: object[] = [];
    const envois: string[] = [];
    await page.route('**/api/**', (r) => r.fulfill({ status: 404 }));
    for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
      await page.route(adresse, (r) => r.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
    }
    await page.route('**/api/backend/comptes', (r) => r.fulfill({ status: 200, json: [{ id: 5, ibanMasque: 'FR76 •••• 105', statut: 'ACTIF', soldeCentimes: 30_000_000, soldeMisAJourLe: DEMANDE.creeLe, premierVersementAttendu: false }] }));
    await page.route('**/api/backend/beneficiaires', (r) => r.fulfill({ status: 200, json: [BENEFICIAIRE] }));
    await page.route('**/api/backend/virements', (r) => r.fulfill({ status: 422, json: SEUIL }));
    await page.route('**/api/backend/virements/demandes', (r) => {
      if (r.request().method() === 'POST') {
        envois.push(r.request().postData() ?? '');
        demandes = [DEMANDE];
        return r.fulfill({ status: 201, json: DEMANDE });
      }
      return r.fulfill({ status: 200, json: demandes });
    });
    await page.route('**/api/backend/virements/demandes/31/annulation', (r) => {
      demandes = [{ ...DEMANDE, statut: 'ANNULE', justificatif: false }, { ...DEMANDE, id: 32, statut: 'AUTORISE' }];
      return r.fulfill({ status: 200, json: demandes[0] });
    });
    await page.route('**/api/backend/virements/demandes/32/code', (r) => r.fulfill({ status: 202, json: { virementId: 40, beneficiaire: 'Garage', nomBeneficiaire: BENEFICIAIRE.nomVerifie,
      ibanMasque: '•••• 0202', montantCentimes: 2_290_000, libelle: '', message: 'Un code à 6 chiffres vous a été envoyé par SMS.' } }));
    await page.route('**/api/backend/virements/40/signature', (r) => {
      demandes = [{ ...DEMANDE, id: 32, statut: 'EXECUTE' }];
      return r.fulfill({ status: 200, json: { message: 'Virement exécuté', soldeCentimes: 0 } });
    });

    await page.goto('/versement');
    await page.locator('#vir-montant').focus({ timeout: 30_000 });
    await page.keyboard.type('22900');
    await page.keyboard.press('Enter');
    await expect(page.getByRole('heading', { name: 'Accord de votre conseiller nécessaire' })).toBeFocused();
    await expect(page.locator('[data-test="seuil"]')).toHaveText(SEUIL.message);
    await expect(page.locator('#vir-code')).toHaveCount(0);
    await page.keyboard.press('Tab');
    await expect(page.locator('#acc-motif')).toBeFocused();
    await page.keyboard.type('Achat d’une voiture');
    await page.locator('#acc-fichier').setInputFiles(PDF);
    await sansDebordement(page, largeur, 'app-formulaire-virement');
    await page.getByRole('button', { name: 'Envoyer ma demande' }).focus();
    await page.keyboard.press('Enter');

    await expect(page.locator('.virement .message')).toContainText('Bloqué, en attente de votre conseiller. Rien n’a été débité.');
    await expect(page.locator('.virement .message')).toBeFocused();
    expect(envois).toHaveLength(1);
    const demande = page.locator('[data-test="demande-31"]');
    await expect(demande).toContainText('Réponse au plus tard le 12/01/2027 à 10:00');
    await sansDebordement(page, largeur, 'app-formulaire-virement');

    await demande.getByRole('button', { name: 'Annuler ma demande' }).focus();
    await page.keyboard.press('Enter');
    await demande.getByRole('button', { name: 'Oui, annuler ma demande' }).focus();
    await page.keyboard.press('Enter');
    await expect(page.locator('.demandes .message')).toHaveText('Votre demande est annulée. Rien n’a été débité.');
    await expect(page.locator('.demandes .message')).toBeFocused();

    await page.getByRole('button', { name: 'Signer mon virement' }).focus();
    await page.keyboard.press('Enter');
    await expect(page.locator('#vir-code')).toBeFocused();
    await sansDebordement(page, largeur, 'app-formulaire-virement');
    await page.keyboard.type('123456');
    await page.keyboard.press('Enter');
    await expect(page.locator('[data-test="demande-32"]')).toContainText('Signé');
  });

  test(`${largeur} px : page du conseiller fictif, justificatif ouvert avant de décider`, async ({ page }) => {
    await page.setViewportSize({ width: largeur, height: 900 });
    const LIGNE = { ...DEMANDE, cliente: '•••••678', seuil: 'JOUR', totalCentimes: 2_290_000, seuilCentimes: 1_000_000, conseiller: 'Conseiller fictif 1', justificatifOuvert: false, decidePar: null, decideLe: null };
    await page.route('**/api/**', (r) => r.fulfill({ status: 404 }));
    await page.route('**/api/backend/fonctionnalites', (r) => r.fulfill({ status: 200, json: { 'outils-test': true } }));
    await page.route('**/api/backend/test/virements-a-valider', (r) => r.fulfill({ status: 200, json: { enAttente: [LIGNE], decidees: [] } }));
    await page.route('**/api/backend/test/virements-a-valider/31/justificatif', (r) => r.fulfill({ status: 200, contentType: 'application/pdf', body: '%PDF-1.4' }));
    await page.route('**/api/backend/test/virements-a-valider/31/decision', (r) => r.fulfill({ status: 200, json: { enAttente: [], decidees: [{ ...LIGNE, statut: 'AUTORISE', decidePar: 'Conseiller fictif 1', decideLe: DEMANDE.creeLe, motifDecision: r.request().postDataJSON().motif }] } }));

    await page.goto('/test/virements-a-valider');
    await expect(page.locator('[data-test="autoriser"]')).toBeDisabled({ timeout: 30_000 });
    const fichier = page.waitForEvent('download');
    await page.locator('[data-test="justificatif"]').focus();
    await page.keyboard.press('Enter');
    expect((await fichier).suggestedFilename()).toBe('justificatif-demande-31.pdf');
    await page.locator('[data-test="motif"]').focus();
    await page.keyboard.type('Facture vue');
    await sansDebordement(page, largeur, 'main');
    await page.locator('[data-test="autoriser"]').focus();
    await page.keyboard.press('Enter');
    await expect(page.locator('[data-test="decidees"]')).toContainText('Facture vue');
  });
}
