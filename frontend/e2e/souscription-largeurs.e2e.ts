import { Page, expect, test } from '@playwright/test';

// CU-528 (recette du PO) : chaque étape du tunnel de souscription, PER et assurance vie, à 320, 768 et 1280 px : la page
// ne déborde pas, le contenu garde une largeur utile et rien ne sort de son cadre (un tableau peut défiler dans le sien).
// Les backends sont simulés (aucun identifiant ni mot de passe).

/** Largeur d'écran → largeur minimale du contenu de l'étape. */
const LARGEURS: Record<number, number> = { 320: 230, 768: 640, 1280: 600 };

const UC = { codeSupport: 'QZ0000000215', nom: 'Obligations Crédit Euro ISR Long Terme', nonCote: false, partPct: 40, montant: 49_382.72 };
const REPARTITION = [{ codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', nonCote: false, partPct: 50, montant: 61_728.39 }, UC,
  { codeSupport: 'QZ0000000990', nom: 'Private Equity Transition Européenne', nonCote: true, partPct: 10, montant: 12_345.67 }];
const REGLES = { profilInvestisseur: 'EQUILIBRE', mandat: { tauxToutComprisPct: 1.6, montantMinimum: 50_000 }, repartitionActive: true, minimumParSupport: 50 };
const GESTION = { mode: 'PILOTEE', profil: 'EQUILIBRE' as string | null, choisieLe: null as string | null, repartitionChoisie: null as unknown, repartition: REPARTITION,
  version: 'v1', refus: null as string | null, etapeACorriger: null as string | null, regles: REGLES };
const LIBRE = { ...GESTION, mode: 'LIBRE', profil: null, choisieLe: '2026-12-22T10:00:00+01:00', repartitionChoisie: { choix: 'NOUVELLE', saisie: 'POURCENTAGE',
  lignes: [{ codeSupport: 'FONDS_EUROS', valeur: 60 }, { codeSupport: UC.codeSupport, valeur: 40 }] } };
const PHRASE = 'En gestion libre, vous choisissez vous-même les supports sur lesquels votre épargne est investie, à tout moment et sans frais.';
const INFO_BULLES = Object.fromEntries(['gestion-pilotee', 'gestion-libre', 'unite-de-compte', 'valeur-liquidative', 'niveau-risque', 'non-cote', 'fonds-euros', 'plafond-retraite'].map((t) => [t, PHRASE]));

function souscription(produit: string, modif: object = {}) {
  return {
    produit, profil: 'VALIDE', etape: 'SIGNATURE', minimum: 100, montant: 123_456.78, origineFonds: 'VENTE_BIEN', originePrecision: null,
    beneficiaires: produit === 'AV' ? [{ nom: 'Martin-Dubois', prenom: 'Marie-Charlotte', dateNaissance: '2010-05-01', quotePartPct: 100 }] : [],
    codeEnvoyeLe: null, bloqueeJusquAu: null, numeroContrat: null, documentsLus: true, profilGestionParDefaut: 'EQUILIBRE', versionConditions: 'C1',
    frais: [{ type: 'UNITES_DE_COMPTE', tauxPct: 0.65 }, { type: 'FONDS_EUROS', tauxPct: 0.65 }, { type: 'GESTION_PILOTEE', tauxPct: 0.2 }], gestion: GESTION,
    estimationFiscale: produit === 'PER' ? { montant: 123_456.78, dateEncaissement: '2026-12-22', annee: 2026, partDeductible: 37_680, partNonDeductible: 85_776.78, tmi: 30,
      plafond: 37_680, anneePlafond: 2025, plafondRestant: 37_680, economieEstimee: 11_304, motif: 'PLAFOND_ANNEE_PRECEDENTE',
      message: 'Estimation calculée avec votre plafond 2025. Mettez-le à jour dès réception de votre nouvel avis d’imposition.', information: 'Ces montants sont une estimation, sans valeur contractuelle.' } : null,
    ...modif,
  };
}

async function simuler(page: Page, produit: string) {
  const etat = { souscription: souscription(produit), profil: 'A_COMPLETER' };
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) => route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
  }
  await page.route('**/api/backend/catalogue/parametres-publics', (route) => route.fulfill({ status: 200, json: {
    fraisUcPct: { PER: 0.5, AV: 0.65 }, famillesCategories: {}, infoBulles: INFO_BULLES,
    fondsEurosAv: { tauxBrutVisePct: 2.9, dateMiseAJour: '2026-01-01', fraisGestionPct: null }, fondsEurosPer: { tauxBrutVisePct: 2.9, dateMiseAJour: '2026-01-01', fraisGestionPct: 0.65 },
    mentions: { 'taux-non-garanti': 'Taux non garanti.', 'capital-garanti-fonds-euros': 'Le capital net investi sur le fonds en euros est garanti par l’assureur.' },
  } }));
  await page.route('**/api/backend/profil', (route) => route.fulfill({ status: 200, json: { statut: etat.profil, profil: null } }));
  await page.route('**/api/backend/profil/versions', (route) => route.fulfill({ status: 200, json: [] }));
  await page.route('**/api/backend/decouverte?produit=*', (route) => route.fulfill({ status: 200, json: { produit, peutContinuer: false, documents: [
    { code: 'DIC', titre: 'Document d’informations clés', version: '2026-01', contenu: 'Contenu du document.', ouvert: true, lu: false },
    { code: 'FICHE_PRODUIT', titre: 'Fiche produit', version: '2026-01', contenu: 'Contenu de la fiche.', ouvert: false, lu: false },
  ] } }));
  await page.route('**/api/backend/catalogue/supports?produit=*', (route) => route.fulfill({ status: 200, json: { produit, profilValide: true, profilInvestisseur: 'EQUILIBRE',
    fraisContratPct: 0.65, message: null, supports: [{ codeIsin: UC.codeSupport, nom: UC.nom, categorie: 'Obligations', niveauRisque: 2, fraisSupportPct: 0.5,
      valeurLiquidative: 100, dateVl: '2026-12-03', nonCote: false, label: null, periodiciteVl: 'quotidienne' }] } }));
  await page.route(`**/api/backend/souscriptions/${produit.toLowerCase()}`, (route) => route.fulfill({ status: 200, json: etat.souscription }));
  return etat;
}

/** Page sans débordement, contenu assez large, rien hors du cadre de l'étape, info-bulles ouvertes entières à l'écran. */
async function verifier(page: Page, largeur: number, etape: string) {
  const mesure = await page.evaluate(() => {
    const contenu = document.querySelector('.tunnel-principal')!;
    const cadre = contenu.getBoundingClientRect();
    const defile = (e: Element | null): boolean => !!e && e !== contenu && (getComputedStyle(e).overflowX !== 'visible' || defile(e.parentElement));
    return {
      page: document.documentElement.scrollWidth,
      contenu: Math.round(cadre.width),
      horsCadre: [...contenu.querySelectorAll('*')]
        .filter((e) => !e.closest('.info-texte') && !defile(e.parentElement) && e.getBoundingClientRect().width > 0)
        .filter((e) => e.getBoundingClientRect().right > cadre.right + 1 || e.getBoundingClientRect().left < cadre.left - 1)
        .map((e) => `${e.tagName}.${e.className}`),
    };
  });
  expect(mesure.page, `${etape} : largeur de la page`).toBeLessThanOrEqual(largeur);
  expect(mesure.contenu, `${etape} : largeur du contenu`).toBeGreaterThanOrEqual(LARGEURS[largeur]);
  expect(mesure.horsCadre, `${etape} : éléments hors du cadre`).toEqual([]);
  for (const bouton of await page.locator('.tunnel-principal form [data-test="info"]').all()) {
    await bouton.focus();
    const bulle = (await page.locator('.info-texte.visible').boundingBox())!;
    expect(bulle.x, `${etape} : info-bulle à gauche`).toBeGreaterThanOrEqual(0);
    expect(bulle.x + bulle.width, `${etape} : info-bulle à droite`).toBeLessThanOrEqual(largeur);
  }
}

for (const largeur of Object.keys(LARGEURS).map(Number)) {
  for (const produit of ['PER', 'AV']) {
    test(`${produit}, ${largeur} px : aucune étape du tunnel ne déborde`, async ({ page }) => {
      test.setTimeout(90_000);
      await page.setViewportSize({ width: largeur, height: 800 });
      const etat = await simuler(page, produit);
      const ouvrir = async (adresse: string, etape: string, repere: string) => {
        await page.goto(`${adresse}?produit=${produit}`);
        await expect(page.locator('[data-test="etape"]')).toContainText(etape, { timeout: 30_000 });
        await expect(page.locator(repere).first()).toBeVisible();
        await verifier(page, largeur, etape);
      };

      await ouvrir('/profil', 'Mon profil', '.tunnel-principal form');
      etat.profil = 'VALIDE';
      await ouvrir('/decouvrir', 'Mes documents', '.tunnel-principal .carte');

      etat.souscription = souscription(produit, { etape: 'VERSEMENT', montant: null, origineFonds: null, beneficiaires: [], gestion: null });
      await ouvrir('/souscrire', 'Mon versement', '[data-test="versement"]');
      if (produit === 'AV') {
        await page.locator('[data-test="ajouter"]').click();
        await verifier(page, largeur, 'Mon versement, avec un bénéficiaire');
      }
      // CU-343 / CU-620 : trois choix de clause (interrupteur actif).
      etat.souscription = souscription(produit, { etape: 'VERSEMENT', montant: null, origineFonds: null, beneficiaires: [], gestion: null,
        clauseStandard: { version: '1', texte: 'mon conjoint ou partenaire de Pacs, à défaut mes enfants, à défaut mes héritiers' } });
      await ouvrir('/souscrire', 'Mon versement', '[data-test="texte-standard"]');
      await page.locator('[data-test="clause-NOMMEE"]').check();
      await expect(page.locator('[data-test="beneficiaire"]')).toBeVisible();
      await verifier(page, largeur, 'Mon versement, personnes nommées');

      const refus = 'La gestion sous mandat demande un versement d’au moins 50 000,00 €';
      etat.souscription = souscription(produit, { gestion: { ...GESTION, mode: 'MANDAT', refus, etapeACorriger: 'GESTION' } });
      await ouvrir('/souscrire', 'Ma gestion', '[data-test="conditions-mandat"]');
      await expect(page.locator('[data-test="erreur-gestion"]')).toContainText(refus);
      await page.locator('input[name="mode"][value="PILOTEE"]').check();
      await expect(page.locator('[data-test="erreur-gestion"]')).toHaveCount(0);
      await verifier(page, largeur, 'Ma gestion, pilotée');

      etat.souscription = souscription(produit, { gestion: { ...LIBRE, refus: 'Un support de votre répartition n’est plus disponible.', etapeACorriger: 'SUPPORTS' } });
      await ouvrir('/souscrire', 'Mes supports', '[data-test="liste-supports"]');

      etat.souscription = souscription(produit, { codeEnvoyeLe: '2026-12-22T10:00:00+01:00', gestion: { ...GESTION, choisieLe: '2026-12-22T10:00:00+01:00' } });
      await ouvrir('/souscrire', 'Récapitulatif et signature', '[data-test="recap-repartition"]');
      // Part et montant de chaque support visibles sans faire défiler.
      expect(await page.locator('[data-test="recap-repartition"] td').evaluateAll((cellules, l) => cellules.filter((c) => c.getBoundingClientRect().right > l - 20).length, largeur)).toBe(0);
      etat.souscription = souscription(produit, { gestion: LIBRE });
      await ouvrir('/souscrire', 'Récapitulatif et signature', '[data-test="recap-repartition"]');

      etat.souscription = souscription(produit, { etape: 'SIGNEE', numeroContrat: `${produit}-1A2B3C4D` });
      await ouvrir('/souscrire', 'Confirmation', '[data-test="signee"]');
    });
  }
}
