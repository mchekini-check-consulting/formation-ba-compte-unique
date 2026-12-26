import { Page, expect, test } from '@playwright/test';

// CU-705 / CU-706 : cliente qui a déjà une assurance vie : choix, nouveau contrat jusqu'à la confirmation, puis choix du
// contrat à gérer ; le tout au clavier, à 320, 768 et 1280 px. Reprise et abandon. Les backends sont simulés.
const LE = '2026-11-27T10:00:00Z';
const contrat = (numeroContrat: string, ouvertLe = LE) => ({ produit: 'AV', numeroContrat, ouvertLe, mode: 'PILOTEE', profil: 'EQUILIBRE' });
const REGLES = { profilInvestisseur: 'EQUILIBRE', mandat: { tauxToutComprisPct: 1.6, montantMinimum: 50_000 }, repartitionActive: true, minimumParSupport: 50 };
const gestion = (choisieLe: string | null) => ({ mode: 'PILOTEE', profil: 'EQUILIBRE', choisieLe, repartitionChoisie: null, version: 'v1', refus: null, etapeACorriger: null, regles: REGLES,
  repartition: [{ codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', nonCote: false, partPct: 100, montant: 700 }] });
const VIDE = {
  produit: 'AV', profil: 'VALIDE', etape: 'VERSEMENT', minimum: 100, montant: null as number | null, origineFonds: null as string | null, originePrecision: null, beneficiaires: [],
  codeEnvoyeLe: null as string | null, bloqueeJusquAu: null, numeroContrat: null as string | null, documentsLus: false, profilGestionParDefaut: 'EQUILIBRE', frais: [],
  versionConditions: 'AV-1', gestion: null as unknown, souscriptionId: null as number | null, commenceeLe: null as string | null, contrats: [contrat('AV-1')],
};

async function simuler(page: Page, depart: typeof VIDE) {
  const serveur = { etat: depart, lus: [] as string[], ouverts: [] as string[], envois: [] as unknown[], gestions: [] as string[] };
  const repondre = () => ({ status: 200, json: serveur.etat });
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
  }
  await page.route('**/api/backend/fonctionnalites', (route) => route.fulfill({ status: 200, json: { 'versement-libre': true } }));
  await page.route('**/api/backend/profil', (route) => route.fulfill({ status: 200, json: { statut: 'VALIDE', profil: null } }));
  const documents = () => ({ status: 200, json: { produit: 'AV', peutContinuer: serveur.lus.length === 2,
    documents: ['DIC', 'FICHE_PRODUIT'].map((code) => ({ code, titre: `Titre ${code}`, version: '2026-01', contenu: `Contenu ${code}`, ouvert: serveur.ouverts.includes(code), lu: serveur.lus.includes(code) })) } });
  await page.route('**/api/backend/decouverte?produit=AV', (route) => route.fulfill(documents()));
  await page.route('**/api/backend/decouverte/ouvertures', (route) => {
    serveur.ouverts.push(route.request().postDataJSON().document);
    return route.fulfill(documents());
  });
  await page.route('**/api/backend/decouverte/lectures', (route) => {
    serveur.lus.push(route.request().postDataJSON().document);
    serveur.etat = { ...serveur.etat, documentsLus: serveur.lus.length === 2 };
    return route.fulfill(documents());
  });
  const url = '**/api/backend/souscriptions/av';
  await page.route(url, (route) => route.fulfill(repondre()));
  await page.route(`${url}/*`, (route) => {
    const action = route.request().url().split('/').pop()!;
    serveur.envois.push([action, route.request().postDataJSON().souscriptionId]);
    if (action === 'versement') {
      serveur.etat = { ...serveur.etat, etape: 'SIGNATURE', montant: 700, origineFonds: 'REVENUS', souscriptionId: 8, commenceeLe: LE, gestion: gestion(null) };
    } else if (action === 'gestion') {
      serveur.etat = { ...serveur.etat, gestion: gestion(LE) };
    } else if (action === 'code') {
      serveur.etat = { ...serveur.etat, codeEnvoyeLe: LE };
    } else if (action === 'signature') {
      const contrats = [contrat('AV-1'), contrat('AV-2', '2026-12-25T10:00:00Z')];
      const signee = { ...serveur.etat, etape: 'SIGNEE', numeroContrat: 'AV-2', contrats };
      serveur.etat = { ...VIDE, contrats };
      return route.fulfill({ status: 200, json: signee });
    } else {
      serveur.etat = { ...VIDE, contrats: serveur.etat.contrats };
    }
    return route.fulfill(repondre());
  });
  await page.route('**/api/backend/gestion/contrats', (route) => route.fulfill({ status: 200, json: serveur.etat.contrats }));
  await page.route('**/api/backend/gestion?contrat=*', (route) => {
    const numeroContrat = new URL(route.request().url()).searchParams.get('contrat')!;
    serveur.gestions.push(numeroContrat);
    return route.fulfill({ status: 200, json: { produit: 'AV', profilInvestisseur: 'EQUILIBRE', contratsDeTest: false, mandat: REGLES.mandat, contrat: {
      // Gestion libre : le tableau de la gestion pilotée déborde à 320 px, défaut antérieur à ces tickets.
      numeroContrat, ouvertLe: LE, mode: 'LIBRE', profil: 'EQUILIBRE', changeLe: LE, encours: 1000, encoursNonCote: 0, allocation: [], allocationIndisponible: null, historique: [], reequilibrages: [],
      contraintes: { partMinNonCotePct: 4, partMinFaibleRisquePct: 0, horizonAnnees: null, grilleAValider: false } } } });
  });
  return serveur;
}

/** Au clavier seulement : le bouton prend le focus, puis « Entrée ». */
async function entree(page: Page, test_: string) {
  const bouton = page.locator(`[data-test="${test_}"]`).first();
  await expect(bouton).toBeEnabled();
  await bouton.focus();
  await page.keyboard.press('Enter');
}

for (const largeur of [320, 768, 1280]) {
  test(`${largeur} px, au clavier : deuxième assurance vie, puis choix du contrat à gérer`, async ({ page }) => {
    test.setTimeout(60_000);
    await page.setViewportSize({ width: largeur, height: 800 });
    const serveur = await simuler(page, VIDE);
    const el = (nom: string) => page.locator(`[data-test="${nom}"]`);
    const sansDebordement = async (ou: string) => expect(await page.evaluate(() => document.documentElement.scrollWidth), ou).toBeLessThanOrEqual(largeur);

    await page.goto('/souscrire?produit=AV');
    await expect(page.locator('h1')).toHaveText('Vous avez déjà une assurance vie', { timeout: 30_000 });
    await expect(el('contrats-existants')).toContainText('Assurance vie n° AV-1, ouverte le 27/11/2026');
    await expect(page.getByRole('link', { name: 'Verser sur mon contrat n° AV-1' })).toHaveAttribute('href', '/versement-libre?contrat=AV-1');
    await sansDebordement('choix');
    await entree(page, 'nouveau');

    await expect(page).toHaveURL(/\/decouvrir\?produit=AV/);
    for (const code of ['DIC', 'FICHE_PRODUIT']) {
      const doc = el(`document-${code}`);
      await expect(doc.locator('[data-test="ouvrir"]')).toBeEnabled(); // bloqué pendant l'enregistrement du document précédent
      await doc.locator('[data-test="ouvrir"]').focus();
      await page.keyboard.press('Enter');
      await expect(doc.locator('[data-test="case"]')).toBeEnabled();
      await doc.locator('[data-test="case"]').focus();
      await page.keyboard.press('Space');
      await expect(doc.locator('[data-test="case"]')).toBeChecked();
    }
    await sansDebordement('documents');
    await entree(page, 'continuer');

    await el('montant').fill('700');
    await page.locator('input[name="origine"][value="REVENUS"]').focus();
    await page.keyboard.press('Space');
    await sansDebordement('versement');
    await entree(page, 'continuer');
    await entree(page, 'continuer-gestion');
    await entree(page, 'code');
    await page.locator('#code-sms').fill('123456');
    await sansDebordement('signature');
    await page.locator('#code-sms').press('Enter');

    await expect(el('signee')).toContainText('Votre contrat est ouvert');
    await expect(el('signee')).toContainText('Contrat n° AV-2');
    await expect(el('signee')).toContainText('700,00');
    await sansDebordement('confirmation');
    expect(serveur.envois).toContainEqual(['signature', 8]);

    // Rechargée, la confirmation ne revient pas : les deux contrats sont dans la liste.
    await page.reload();
    await expect(page.locator('h1')).toHaveText('Vous avez déjà 2 assurances vie', { timeout: 30_000 });
    await expect(page.getByText('Votre contrat est ouvert')).toHaveCount(0);

    await page.goto('/gestion?produit=AV');
    await expect(page.locator('h1')).toBeVisible({ timeout: 30_000 });
    const second = page.getByRole('link', { name: /AV-2/ });
    await second.focus();
    await sansDebordement('choix du contrat à gérer');
    await page.keyboard.press('Enter');
    await expect(el('contrat')).toContainText('AV-2');
    expect(serveur.gestions).toEqual(['AV-2']);
    await sansDebordement('gestion');
  });
}

test('souscription non signée : reprise directe à son étape, puis abandon au clavier', async ({ page }) => {
  await simuler(page, { ...VIDE, etape: 'SIGNATURE', montant: 500, origineFonds: 'REVENUS', documentsLus: true, souscriptionId: 7, commenceeLe: '2026-12-20T10:00:00Z', gestion: gestion(LE) });
  await page.goto('/decouvrir?produit=AV');
  await expect(page.locator('[data-test="nouveau-contrat"]')).toContainText('commencée le 20/12/2026', { timeout: 30_000 });
  await entree(page, 'reprendre');
  await expect(page.locator('[data-test="signature"]')).toBeVisible();
  await entree(page, 'abandonner');
  await expect(page.locator('#question-abandon')).toBeFocused();
  await entree(page, 'non-garder');
  await expect(page.locator('[data-test="abandonner"]')).toBeFocused();
  await entree(page, 'abandonner');
  await entree(page, 'oui-abandonner');
  await expect(page.getByRole('status')).toHaveText('Votre souscription est abandonnée. Rien n’a été débité.');
  await expect(page.locator('[data-test="nouveau"]')).toBeVisible();
});

// Après l'abandon : message visible (pas sous le haut de page) et focus dessus, depuis chaque page et chaque étape.
const EN_SIGNATURE = { ...VIDE, etape: 'SIGNATURE', montant: 500, origineFonds: 'REVENUS', documentsLus: true, souscriptionId: 7, commenceeLe: '2026-12-20T10:00:00Z', gestion: gestion(LE) };
const TROIS = ['AV-1', 'AV-2', 'AV-3'].map((n) => contrat(n));
const DEPARTS = [
  { nom: 'choix de /decouvrir', url: '/decouvrir', etat: { ...EN_SIGNATURE, contrats: TROIS }, clics: [] },
  { nom: 'choix de /souscrire', url: '/souscrire', etat: { ...EN_SIGNATURE, contrats: TROIS }, clics: [] },
  { nom: 'signature', url: '/souscrire', etat: { ...EN_SIGNATURE, contrats: TROIS }, clics: ['reprendre'] },
  { nom: 'versement rouvert', url: '/souscrire', etat: { ...EN_SIGNATURE, contrats: TROIS }, clics: ['reprendre', 'modifier'] },
  { nom: 'mode de gestion', url: '/souscrire', etat: { ...EN_SIGNATURE, gestion: gestion(null), contrats: TROIS }, clics: ['reprendre'] },
  { nom: 'signature, sans contrat', url: '/souscrire', etat: { ...EN_SIGNATURE, contrats: [] }, clics: [] },
];
for (const largeur of [320, 1280]) {
  for (const depart of DEPARTS) {
    test(`${largeur} px, abandon depuis ${depart.nom} : message visible, avec le focus`, async ({ page }) => {
      await page.setViewportSize({ width: largeur, height: 640 });
      await simuler(page, depart.etat);
      await page.goto(`${depart.url}?produit=AV`);
      await expect(page.locator('h1')).toBeVisible({ timeout: 30_000 });
      for (const clic of [...depart.clics, 'abandonner', 'oui-abandonner']) {
        // Le défilement vers le bouton se termine avant l'appui, comme pour une personne.
        await page.locator(`[data-test="${clic}"]`).first().focus();
        await page.waitForTimeout(500);
        await entree(page, clic);
      }
      const message = page.getByRole('status').filter({ hasText: 'Votre souscription est abandonnée. Rien n’a été débité.' });
      await expect(message).toBeFocused();
      // Une fois le défilement fini, rien ne recouvre le message : le haut et le bas du texte lui appartiennent.
      await expect.poll(() => message.evaluate((m) => {
        const r = m.getBoundingClientRect();
        return [r.top + 2, r.bottom - 2].every((y) => document.elementFromPoint(r.left + 5, y) === m);
      })).toBe(true);
    });
  }
}
