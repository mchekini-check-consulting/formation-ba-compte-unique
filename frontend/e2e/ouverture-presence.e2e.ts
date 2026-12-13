import { BrowserContext, Page, expect, test } from '@playwright/test';

// Corrections du parcours d'ouverture de compte, plan validé par le PO le 13/12/2026 : parcours complet dans un vrai
// navigateur, de « Ouvrir mon compte » à « Compte ouvert », SANS caméra : la vérification de présence est passée depuis
// les outils de recette (/test/presence), dans un second onglet. L'onglet de la cliente avance seul, sans rien ressaisir.
// Les backends sont simulés (context.route, partagés entre les deux onglets) ; identité fictive, aucun identifiant.

interface Etat {
  reference: string | null;
  presencePassee: boolean;
  identiteEnvoyee: Record<string, unknown> | null;
  documentEnvoye: Record<string, unknown> | null;
}

const DOSSIER = (reference: string) => ({
  reference, statut: 'EN_COURS_DE_VERIFICATION', indiceAmericain: false, residenceFrancaise: true,
  controleSanctions: 'OK', controlePep: 'OK', controleLe: '2026-12-13T10:00:00+01:00',
});
const SIGNATURE = (etat: string, enveloppeId: string | null) => ({
  etat, enveloppeId, codesFaux: 0, essaisRestants: 3, nouveauCodePossible: true, motifAnnulation: null,
  signeeLe: null, convention: 'Convention de compte (fictive)', empreinteDocument: 'abc', statutDossier: 'EN_COURS_DE_VERIFICATION',
});

async function simulerLesBackends(context: BrowserContext): Promise<Etat> {
  const etat: Etat = { reference: null, presencePassee: false, identiteEnvoyee: null, documentEnvoye: null };
  await context.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  await context.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ json: { 'outils-test': true } }));
  await context.route('**/api/backend/dossiers/*/identite', (route) => {
    etat.reference = decodeURIComponent(route.request().url().split('/').at(-2)!);
    etat.identiteEnvoyee = route.request().postDataJSON();
    return route.fulfill({ json: DOSSIER(etat.reference) });
  });
  await context.route('**/api/backend/dossiers/*/controles', (route) => route.fulfill({ json: DOSSIER(etat.reference!) }));
  await context.route('**/api/bouchons-identite/sanctions-pep/controles', (route) =>
    route.fulfill({ json: { resultat: 'AUCUNE_CORRESPONDANCE', suite: 'POURSUIVRE', statutDossier: 'EN_COURS_DE_VERIFICATION', message: null } }),
  );
  await context.route('**/api/bouchons-identite/stripe-identity/verifications-document', (route) => {
    etat.documentEnvoye = route.request().postDataJSON();
    return route.fulfill({ json: { statut: 'VERIFIE', motif: null, suite: 'POURSUIVRE', statutDossier: 'EN_COURS_DE_VERIFICATION', message: null } });
  });
  // Bouchon selfie : rien tant que la présence n'est pas passée depuis les outils de recette.
  await context.route('**/api/bouchons-identite/stripe-identity/verifications-selfie/*/dernier', (route) =>
    route.fulfill(etat.presencePassee ? { json: { resultat: 'CORRESPONDANCE' } } : { status: 404 }),
  );
  // Outils de recette (backend principal) : dossier bloqué à la présence, puis « Passer ».
  await context.route('**/api/backend/test/presence', (route) =>
    route.fulfill({ json: etat.reference && !etat.presencePassee ? [{ reference: etat.reference, commenceLe: '2026-12-13T09:00:00Z' }] : [] }),
  );
  await context.route('**/api/backend/test/presence/*/passer', (route) => {
    expect(route.request().method()).toBe('POST');
    etat.presencePassee = true;
    return route.fulfill({ status: 204 });
  });
  // Signature (code fictif du bouchon) puis compte ouvert.
  await context.route('**/api/backend/dossiers/*/signature', (route) => route.fulfill({ json: SIGNATURE('A_SIGNER', null) }));
  await context.route('**/api/bouchons-identite/docusign/enveloppes', (route) =>
    route.fulfill({ json: { enveloppeId: 'env-1', resultat: 'ENVELOPPE_ENVOYEE', message: '' } }),
  );
  await context.route('**/api/backend/dossiers/*/signature/enveloppe', (route) => route.fulfill({ json: SIGNATURE('ENVOYEE', 'env-1') }));
  await context.route('**/api/bouchons-identite/docusign/enveloppes/env-1/code', (route) =>
    route.fulfill({ json: { enveloppeId: 'env-1', resultat: 'SIGNEE', message: '' } }),
  );
  await context.route('**/api/backend/dossiers/*/signature/resultat', (route) => route.fulfill({ json: SIGNATURE('SIGNEE', 'env-1') }));
  await context.route('**/api/backend/dossiers/*/ouverture', (route) =>
    route.fulfill({
      json: { statutDossier: 'COMPTE_OUVERT', ibanMasque: 'FR76 **** 0001', emailMasque: 'c***@exemple.fr', mobileMasque: '06 ** ** ** 00', envoiEmail: 'ENVOYE', envoiSms: 'ENVOYE' },
    }),
  );
  return etat;
}

/** Saisie guidée au clavier : seulement des chiffres, les « / » s'ajoutent seuls. */
async function taperDate(page: Page, id: string, chiffres: string) {
  await page.locator(`#${id}`).pressSequentially(chiffres);
}

test('parcours complet sans caméra : présence passée depuis les outils de recette, la cliente avance seule', async ({ context }) => {
  test.setTimeout(120_000);
  const etat = await simulerLesBackends(context);
  const cliente = await context.newPage();
  await cliente.goto('/');
  const ouvrir = cliente.getByRole('banner').getByRole('link', { name: 'Ouvrir mon compte' });
  await expect(ouvrir).toBeVisible({ timeout: 30_000 });
  await ouvrir.click();

  // Étape 1 : le bouton « Ouvrir mon compte » du haut de page n'est plus proposé.
  await expect(cliente.locator('#pstep')).toContainText('Étape 1 sur 6');
  await expect(cliente.getByRole('banner').getByRole('link', { name: 'Ouvrir mon compte' })).toHaveCount(0);
  await cliente.locator('#id-civilite').selectOption('Mme');
  await cliente.locator('#id-nomNaissance').fill('Exemple');
  await cliente.locator('#id-prenoms').fill('Camille');
  await taperDate(cliente, 'id-dateNaissance', '14051990');
  await expect(cliente.locator('#id-dateNaissance')).toHaveValue('14/05/1990');
  // Retour arrière : le « / » part avec le chiffre.
  await cliente.locator('#id-dateNaissance').press('Backspace');
  await expect(cliente.locator('#id-dateNaissance')).toHaveValue('14/05/199');
  await cliente.locator('#id-dateNaissance').press('0');
  await cliente.locator('#id-communeNaissance').fill('Lyon');
  await cliente.locator('#id-nationalite').check();
  await cliente.locator('#id-voie').fill('1 rue de la Recette');
  await cliente.locator('#id-codePostal').fill('00000');
  await expect(cliente.locator('#id-codePostal-erreur')).toHaveText('Code postal invalide');
  await expect(cliente.getByRole('button', { name: 'Continuer' })).toBeDisabled();
  await cliente.locator('#id-codePostal').fill('69001');
  await expect(cliente.locator('#id-codePostal-erreur')).toHaveCount(0);
  await cliente.locator('#id-ville').fill('Lyon');
  await cliente.locator('#id-email').fill('cliente@exemple.fr');
  await cliente.locator('#id-mobile').fill('06 00 00 00 00');
  await cliente.locator('#id-numeroPiece').fill('X4RTBPFW4');
  // Date d'expiration choisie dans le calendrier, au clavier (année dans la liste, flèches, Entrée).
  await cliente.getByRole('button', { name: "Choisir la date d'expiration dans un calendrier" }).click();
  const calendrier = cliente.getByRole('dialog');
  await calendrier.getByLabel('Année', { exact: true }).selectOption('2030');
  await calendrier.getByLabel('Mois', { exact: true }).selectOption({ label: 'juin' });
  await calendrier.locator('[data-jour="15/06/2030"]').focus();
  await cliente.keyboard.press('ArrowRight');
  await expect(calendrier.locator('[data-jour="16/06/2030"]')).toBeFocused();
  await cliente.keyboard.press('Enter');
  await expect(cliente.locator('#id-dateExpiration')).toHaveValue('16/06/2030');
  await expect(cliente.locator('#id-dateExpiration')).toBeFocused();

  // « Retour » avec une saisie : confirmation ; « Rester » garde tout.
  await cliente.locator('.pbar a').click();
  const sortie = cliente.getByRole('alertdialog');
  await expect(sortie).toContainText('Les informations saisies seront perdues. Voulez-vous quitter ?');
  await sortie.getByRole('button', { name: 'Rester' }).click();
  await expect(cliente.locator('#id-nomNaissance')).toHaveValue('Exemple');

  await cliente.getByRole('button', { name: 'Continuer' }).click();
  expect(etat.identiteEnvoyee).toMatchObject({ codePostal: '69001', dateNaissance: '1990-05-14', dateExpiration: '2030-06-16' });

  // Étape 2 : pièce choisie, supprimée, puis remplacée.
  await expect(cliente.locator('#pstep')).toContainText('Étape 2 sur 6');
  const fichier = cliente.locator('#id-piece-fichier');
  await fichier.setInputFiles({ name: 'piece.docx', mimeType: 'application/msword', buffer: Buffer.from('x') });
  await expect(cliente.locator('.notice.err')).toContainText('Format non accepté');
  await cliente.getByRole('button', { name: 'Supprimer le fichier piece.docx' }).click();
  await expect(cliente.locator('.row')).toHaveCount(0);
  await fichier.setInputFiles({ name: 'recto.png', mimeType: 'image/png', buffer: Buffer.from('png fictif') });
  await expect(cliente.locator('.row')).toContainText('recto.png');
  await expect(cliente.getByRole('button', { name: 'Remplacer le fichier recto.png' })).toBeVisible();
  await cliente.locator('.pv.on .actions .pbtn:not(.ghost)').click();
  expect(etat.documentEnvoye).toMatchObject({ saisie: { typePiece: 'CARTE_NATIONALE_IDENTITE', nationalite: 'FRANCE' } });

  // Étape 3 : pas de caméra. La recette passe la vérification de présence dans un autre onglet.
  await expect(cliente.locator('#pstep')).toContainText('Étape 3 sur 6');
  const ecranSelfie = await cliente.locator('.pv.on').textContent();
  const recette = await context.newPage();
  await recette.goto('/test');
  await recette.getByRole('link', { name: 'Passer la vérification de présence' }).click();
  await expect(recette.getByRole('heading', { name: 'Passer la vérification de présence' })).toBeVisible();
  const ligne = recette.locator('table[data-test=dossiers] tbody tr');
  await expect(ligne).toHaveCount(1);
  await expect(ligne).toContainText(etat.reference!);
  await expect(ligne).not.toContainText('Camille');
  await ligne.getByRole('button', { name: `Passer la vérification de présence du dossier ${etat.reference}` }).click();
  await expect(recette.locator('main p.succes')).toContainText('Vérification de présence passée');
  await expect(recette.locator('[data-test=aucun]')).toBeVisible();
  expect(await cliente.locator('.pv.on').textContent()).toBe(ecranSelfie); // rien ne change chez la cliente…

  // … jusqu'à ce que son onglet passe seul à l'étape suivante (lecture toutes les 5 secondes).
  await expect(cliente.locator('#pstep')).toContainText('Étape 4 sur 6', { timeout: 15_000 });
  for (const choix of ['Salaire', 'Gestion du quotidien']) {
    await cliente.getByLabel(choix, { exact: true }).check();
  }
  await cliente.locator('fieldset').nth(2).getByLabel('Non').check();
  await cliente.locator('fieldset').nth(3).getByLabel('Non').check();
  await cliente.locator('#consentement-identite').check();
  await cliente.locator('.pv.on .pbtn:not(.ghost)').last().click();

  // Étapes 5 et 6 : signature avec le code fictif du bouchon, puis compte ouvert ; plus de confirmation pour quitter.
  await expect(cliente.locator('#pstep')).toContainText('Étape 5 sur 6');
  await cliente.getByRole('button', { name: 'Recevoir mon code par SMS' }).click();
  await cliente.locator('#code-signature').fill('111111');
  await cliente.getByRole('button', { name: 'Signer' }).click();
  await expect(cliente.locator('#pstep')).toContainText('Étape 6 sur 6');
  await cliente.locator('.pbar a').click();
  await expect(cliente.getByRole('alertdialog')).toHaveCount(0);
  await expect(cliente.getByRole('banner').getByRole('link', { name: 'Ouvrir mon compte' })).toBeVisible();
});
