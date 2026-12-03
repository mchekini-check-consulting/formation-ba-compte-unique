import { expect, test } from '@playwright/test';

// AV-09 (CU-334) / PER-10 (CU-317), PO 02/12/2026 : sur un écran de 1024 px, aucun montant de « Suivre mon contrat »
// ne passe à la ligne (espaces insécables entre les milliers et avant « € », colonnes de montants sans retour à la
// ligne). Les backends sont simulés : de grands montants, pour forcer des colonnes étroites.

const DETAIL = {
  numeroContrat: 'PER-1E093D88',
  produit: 'PER',
  mode: 'PILOTEE',
  profil: 'EQUILIBRE',
  dateValorisation: '2026-12-03',
  total: 2_469_135.78,
  sommeInvestie: 2_400_000,
  supports: [
    {
      codeSupport: 'FONDS_EUROS', nom: 'Fonds en euros', fondsEuros: true, retire: false, nombreParts: null,
      prixMoyen: null, sommeInvestie: 1_000_000, valeurLiquidative: null, dateVl: null, valeurActuelle: 1_000_000,
      gain: null, gainPct: null, variationPct: null, variationDepuis: null, gainDuJour: null, partPct: 40.5,
    },
    {
      codeSupport: 'QZ0000000447', nom: 'Actions Monde', fondsEuros: false, retire: false, nombreParts: 3_210.123456,
      prixMoyen: 436.12, sommeInvestie: 1_400_000, valeurLiquidative: 457.79, dateVl: '2026-12-03',
      valeurActuelle: 1_469_135.78, gain: 69_135.78, gainPct: 4.94, variationPct: 1.0, variationDepuis: '2026-12-02',
      gainDuJour: 14_543.21, partPct: 59.5,
    },
    {
      codeSupport: 'QZ0000001007', nom: 'Actions Monde Thématique (ancienne gamme)', fondsEuros: false, retire: true,
      nombreParts: 5, prixMoyen: 267.51, sommeInvestie: 1_337.55, valeurLiquidative: 267.51, dateVl: '2026-11-20',
      valeurActuelle: 1_337.55, gain: -1_234.56, gainPct: -0.5, variationPct: null, variationDepuis: null,
      gainDuJour: null, partPct: 0.05,
    },
  ],
  versements: [{ date: '2026-12-03', codeSupport: 'QZ0000000447', support: 'Actions Monde', montant: 1_400_000 }],
  versementsEnCours: [{
    id: 'o1', codeSupport: 'QZ0000000447', support: 'Actions Monde', montant: 125_000.5,
    demandeLe: '2026-12-03T09:15:00Z', dateExecutionPrevue: '2026-12-04',
  }],
  frais: [{ type: 'UNITES_DE_COMPTE', tauxPct: 0.5 }],
  versementsRejetes: [],
};

test.use({ viewport: { width: 1024, height: 768 } });

test('1024 px : aucun montant de « Suivre mon contrat » ne passe à la ligne', async ({ page }) => {
  await page.route('**/api/**', (route) => route.fulfill({ status: 404 }));
  // Session ouverte : lecture (garde de l'espace) et signalement d'activité (gabarit de l'espace).
  for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
    await page.route(adresse, (route) =>
      route.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }),
    );
  }
  await page.route('**/api/backend/suivi/contrats/PER-1E093D88', (route) => route.fulfill({ status: 200, json: DETAIL }));

  await page.goto('/suivi?contrat=PER-1E093D88');
  await expect(page.locator('[data-test="supports"]')).toBeVisible({ timeout: 30_000 }); // 1er chargement de la page

  const montants = page.locator('.suivi .montant, .suivi .synthese b');
  // 2 en synthèse + 13 dans le tableau des supports + 1 versement en cours + 1 versement exécuté.
  expect(await montants.count()).toBe(17);
  const coupes = await montants.evaluateAll((elements) =>
    elements
      .filter((e) => {
        const range = document.createRange();
        range.selectNodeContents(e);
        // Un texte qui passe à la ligne occupe plusieurs rectangles, à des hauteurs différentes.
        const hauts = new Set([...range.getClientRects()].map((r) => Math.round(r.top)));
        return hauts.size > 1 || (e.textContent ?? '').includes(' ');
      })
      .map((e) => e.textContent),
  );
  expect(coupes).toEqual([]);
  await expect(page.locator('[data-test="total"]')).toHaveText('2\u00A0469\u00A0135,78\u00A0€');
});
