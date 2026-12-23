import { BrowserContext, Page, expect, test } from '@playwright/test';

// CU-573 : un dossier en cours de signature ne se reprend que par la preuve d'identité, jamais parce qu'on utilise le même
// navigateur. Les backends sont simulés (partagés entre les onglets, comme le stockage du navigateur) ; identités fictives.
const CLE = 'compte-unique.dossier-en-signature';
const MESSAGE = 'Vous avez déjà une ouverture de compte en cours. Reprenez-la.';

interface Dossier {
  numeroPiece: string;
  signature: { etat: string; codesFaux: number } | null;
}

async function simuler(context: BrowserContext): Promise<Map<string, Dossier>> {
  const dossiers = new Map<string, Dossier>();
  const reference = (url: string) => decodeURIComponent(/dossiers\/([^/]+)/.exec(url)![1]);
  const dossier = (ref: string) => ({ reference: ref, statut: 'EN_COURS_DE_VERIFICATION', indiceAmericain: false, residenceFrancaise: true,
    controleSanctions: 'OK', controlePep: 'OK', controleLe: '2026-12-23T10:00:00+01:00' });
  const signature = (ref: string) => {
    const s = dossiers.get(ref)?.signature;
    return { etat: s?.etat ?? 'A_SIGNER', enveloppeId: s ? 'env-1' : null, codesFaux: s?.codesFaux ?? 0, essaisRestants: 3 - (s?.codesFaux ?? 0),
      nouveauCodePossible: false, motifAnnulation: null, signeeLe: null, convention: 'Convention de compte (fictive)', empreinteDocument: 'abc', statutDossier: 'EN_COURS_DE_VERIFICATION' };
  };
  await context.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  await context.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ json: { 'outils-test': true } }));
  await context.route('**/api/backend/dossiers/*/identite', (route) => {
    const ref = reference(route.request().url());
    const { numeroPiece } = route.request().postDataJSON();
    const existant = [...dossiers].find(([r, d]) => r !== ref && d.numeroPiece === numeroPiece);
    if (existant) {
      return route.fulfill({ status: 409, json: { code: 'OUVERTURE_EN_COURS', message: MESSAGE, reprise: { reference: existant[0], etape: existant[1].signature ? 'SIGNATURE' : 'IDENTITE' }, conseiller: null } });
    }
    dossiers.set(ref, { numeroPiece, signature: null });
    return route.fulfill({ json: dossier(ref) });
  });
  await context.route('**/api/backend/dossiers/*/controles', (route) => route.fulfill({ json: dossier(reference(route.request().url())) }));
  await context.route('**/api/bouchons-identite/sanctions-pep/controles', (route) =>
    route.fulfill({ json: { resultat: 'AUCUNE_CORRESPONDANCE', suite: 'POURSUIVRE', statutDossier: 'EN_COURS_DE_VERIFICATION', message: null } }));
  await context.route('**/api/bouchons-identite/stripe-identity/verifications-document', (route) =>
    route.fulfill({ json: { statut: 'VERIFIE', motif: null, suite: 'POURSUIVRE', statutDossier: 'EN_COURS_DE_VERIFICATION', message: null } }));
  await context.route('**/api/bouchons-identite/stripe-identity/verifications-selfie/*/dernier', (route) => route.fulfill({ json: { resultat: 'CORRESPONDANCE' } }));
  await context.route('**/api/backend/dossiers/*/signature', (route) => route.fulfill({ json: signature(reference(route.request().url())) }));
  await context.route('**/api/bouchons-identite/docusign/enveloppes', (route) => route.fulfill({ json: { enveloppeId: 'env-1', resultat: 'ENVELOPPE_ENVOYEE', message: '' } }));
  await context.route('**/api/backend/dossiers/*/signature/enveloppe', (route) => {
    const ref = reference(route.request().url());
    dossiers.get(ref)!.signature = { etat: 'ENVOYEE', codesFaux: 0 };
    return route.fulfill({ json: signature(ref) });
  });
  await context.route('**/api/bouchons-identite/docusign/enveloppes/env-1/code', (route) => route.fulfill({ json: { enveloppeId: 'env-1', resultat: 'CODE_FAUX', message: '' } }));
  await context.route('**/api/backend/dossiers/*/signature/resultat', (route) => {
    const ref = reference(route.request().url());
    dossiers.get(ref)!.signature!.codesFaux++;
    return route.fulfill({ json: signature(ref) });
  });
  return dossiers;
}

async function demarrer(context: BrowserContext): Promise<Page> {
  const page = await context.newPage();
  await page.goto('/');
  await page.getByRole('banner').getByRole('link', { name: 'Ouvrir mon compte' }).click({ timeout: 30_000 });
  return page;
}

async function saisirIdentite(page: Page, prenom: string, numeroPiece: string) {
  await expect(page.locator('#pstep')).toContainText('Étape 1 sur 6');
  await page.locator('#id-civilite').selectOption('Mme');
  await page.locator('#id-nomNaissance').fill('Exemple');
  await page.locator('#id-prenoms').fill(prenom);
  await page.locator('#id-dateNaissance').pressSequentially('14051990');
  await page.locator('#id-communeNaissance').fill('Lyon');
  await page.locator('#id-nationalite').check();
  await page.locator('#id-voie').fill('1 rue de la Recette');
  await page.locator('#id-codePostal').fill('69001');
  await page.locator('#id-ville').fill('Lyon');
  await page.locator('#id-email').fill('cliente@exemple.fr');
  await page.locator('#id-mobile').fill('06 00 00 00 00');
  await page.locator('#id-numeroPiece').fill(numeroPiece);
  await page.locator('#id-dateExpiration').pressSequentially('16062030');
  await page.getByRole('button', { name: 'Continuer' }).click();
}

async function allerALaSignature(page: Page) {
  await expect(page.locator('#pstep')).toContainText('Étape 2 sur 6');
  await page.locator('#id-piece-fichier').setInputFiles({ name: 'recto.png', mimeType: 'image/png', buffer: Buffer.from('png fictif') });
  await page.locator('.pv.on .actions .pbtn:not(.ghost)').click();
  await expect(page.locator('#pstep')).toContainText('Étape 4 sur 6', { timeout: 20_000 });
  for (const choix of ['Salaire', 'Gestion du quotidien']) {
    await page.getByLabel(choix, { exact: true }).check();
  }
  await page.locator('fieldset').nth(2).getByLabel('Non').check();
  await page.locator('fieldset').nth(3).getByLabel('Non').check();
  await page.locator('#consentement-identite').check();
  await page.locator('.pv.on .pbtn:not(.ghost)').last().click();
  await expect(page.locator('#pstep')).toContainText('Étape 5 sur 6');
}

test('CU-573 : la personne suivante commence à l’identité ; la première retrouve sa signature par son identité', async ({ context }) => {
  test.setTimeout(120_000);
  const dossiers = await simuler(context);

  const personne1 = await demarrer(context);
  await saisirIdentite(personne1, 'Camille', 'X4RTBPFW4');
  await allerALaSignature(personne1);
  await personne1.getByRole('button', { name: 'Recevoir mon code par SMS' }).click();
  for (const essais of ['2 essais', '1 essai']) {
    await personne1.locator('#code-signature').fill('000000');
    await personne1.getByRole('button', { name: 'Signer' }).click();
    await expect(personne1.locator('#code-signature-erreur')).toContainText(`Il vous reste ${essais}`);
  }
  expect(await personne1.evaluate((cle) => localStorage.getItem(cle), CLE)).toBeNull();
  await personne1.close();
  const [reference1, avant] = [...dossiers][0];
  const copie = structuredClone(avant);

  // Autre personne, même navigateur : identité vide, rien du dossier précédent, sa demande continue.
  const personne2 = await demarrer(context);
  await expect(personne2.locator('#pstep')).toContainText('Étape 1 sur 6');
  for (const champ of ['nomNaissance', 'prenoms', 'dateNaissance', 'email', 'mobile', 'numeroPiece']) {
    await expect(personne2.locator(`#id-${champ}`)).toHaveValue('');
  }
  await saisirIdentite(personne2, 'Louise', 'B7KLMNPQ2');
  await expect(personne2.locator('#pstep')).toContainText('Étape 2 sur 6');
  expect(dossiers.get(reference1)).toEqual(copie);
  await personne2.close();

  // La première ressaisit son identité : même message qu'avant, puis la signature directement, avec un seul essai.
  const retour = await demarrer(context);
  await saisirIdentite(retour, 'Camille', 'X4RTBPFW4');
  await expect(retour.getByText(MESSAGE)).toBeVisible();
  await retour.getByRole('button', { name: 'Reprendre mon ouverture' }).click();
  await expect(retour.locator('#pstep')).toContainText('Étape 5 sur 6');
  await expect(retour.locator('#code-signature')).toBeVisible();
  expect(dossiers.get(reference1)).toEqual(copie);
});

test('CU-573 : une référence gardée avant la correction est effacée sans être utilisée', async ({ context }) => {
  const dossiers = await simuler(context);
  dossiers.set('ancienne', { numeroPiece: 'X4RTBPFW4', signature: { etat: 'ENVOYEE', codesFaux: 0 } });
  await context.addInitScript((cle) => localStorage.setItem(cle, 'ancienne'), CLE);
  const appels: string[] = [];
  context.on('request', (r) => appels.push(r.url()));

  const page = await demarrer(context);

  await expect(page.locator('#pstep')).toContainText('Étape 1 sur 6');
  expect(await page.evaluate((cle) => localStorage.getItem(cle), CLE)).toBeNull();
  expect(appels.filter((u) => u.includes('ancienne'))).toEqual([]);
});
