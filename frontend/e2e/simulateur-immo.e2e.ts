import { type Page, expect, test } from '@playwright/test';

// CU-589 : simulateur de prêt immobilier, page publique et espace, à 320, 768 et 1 280 px : rien ne dépasse de l'écran.
// Parcours complet au clavier. Backends simulés, aucun identifiant réel.

const HYPOTHESES = {
  taux: [{ durees: 'de 10 à 15 ans', tauxPct: 3.55 }, { durees: 'plus de 15 ans, jusqu’à 20 ans', tauxPct: 3.8 }, { durees: 'plus de 20 ans, jusqu’à 25 ans', tauxPct: 3.9 }],
  tauxAssurancePct: 0.3, fraisDossier: 1000, garantiePct: 1.33, cautionPartRenduePct: 0.7, hypothequeAncienSansTravauxPct: 0.8, hypothequeAutresCasPct: 1.4, seuilEffortPct: 35,
  departements: [{ code: '04', nom: 'Alpes-de-Haute-Provence' }, { code: '33', nom: 'Gironde' }],
  mentions: ['Simulation indicative, qui ne vaut pas offre de prêt.', 'Un crédit vous engage et doit être remboursé. Vérifiez vos capacités de remboursement avant de vous engager.'],
  declaration: null as object | null,
};
const RESULTAT = {
  montant: 1_500_000, dureeAns: 20, mensualite: 9307.41, assuranceMensuelle: 375, taegPct: 4.5, tauxUsurePct: 5.4, coutTotal: 754_728.4, coutInterets: 643_778.4,
  coutAssurance: 90_000, fraisDossier: 1000, fraisGarantie: 19_950, tauxNominalPct: 3.8, tauxAssurancePct: 0.3, tauxEffortPct: 36.95, seuilEffortPct: 35,
  alerteEffort: 'Votre taux d’effort dépasse 35 %. Pour revenir à 35 % ou moins, vous pouvez allonger la durée (de 23 à 25 ans) ou augmenter votre apport de 13 000 €. Une durée plus longue augmente le coût total.',
  fraisNotaire: 94_835.4, garantie: 'CAUTION', aPrevoir: 95_785.4,
  garanties: [
    { garantie: 'CAUTION', cout: 19_950, partRendue: 10_500, taegPct: 4.5, proposee: true },
    { garantie: 'HYPOTHEQUE', cout: 12_000, partRendue: 0, taegPct: 4.45, proposee: true },
  ],
  estimation: null as object | null,
};
const ESTIMATION = { taxes: 93_513.8, honoraires: 14_666.4, contribution: 1480, autres: 1200, total: 110_860.2, tauxTaxesPct: 6.3185, outreMer: false };

async function ouvrir(page: Page, connectee: boolean) {
  await page.route('**/api/**', (r) => r.fulfill({ status: 404 }));
  await page.route('**/api/backend/fonctionnalites', (r) => r.fulfill({ status: 200, json: { 'simulateur-credit-immo': true } }));
  if (connectee) {
    for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
      await page.route(adresse, (r) => r.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
    }
  }
  const base = `**/api/backend/${connectee ? 'mon-simulateur' : 'simulateur'}-credit-immo`;
  await page.route(base, (r) => r.fulfill({ status: 200, json: { ...HYPOTHESES, declaration: connectee ? { revenus: 4500, creditsGardes: 200, logement: 800 } : null } }));
  await page.route(`${base}/simulations`, (r) => r.fulfill({ status: 200, json: RESULTAT }));
  await page.route('**/api/backend/simulateur-credit-immo/frais-notaire', (r) => r.fulfill({ status: 200, json: ESTIMATION }));
  await page.goto('/simulateur-credit-immobilier');
  await expect(page.locator('[data-test="formulaire"]')).toBeVisible({ timeout: 30_000 });
}

/** Au clavier seulement : Tab d'un champ à l'autre, Entrée pour simuler. */
async function remplirAuClavier(page: Page) {
  await page.locator('[data-test="type-bien"]').focus();
  await page.keyboard.press('ArrowDown');
  // Le département apparaît après ce choix : tapé trop vite, Tab le sauterait et toute la saisie serait décalée d'un champ.
  await expect(page.locator('[data-test="departement"]')).toBeVisible();
  await page.keyboard.press('Tab');
  await page.keyboard.press('ArrowDown');
  // Département, prix, travaux, frais d'agence ; puis premier achat (non), bouton du notaire, apport, durée.
  for (const valeur of ['Gironde', '1480000', '', '1000']) {
    await page.keyboard.press('Tab');
    await page.keyboard.type(valeur);
  }
  await page.keyboard.press('Tab');
  await page.keyboard.press('Space');
  await page.keyboard.press('ArrowDown');
  await expect(page.locator('[data-test="proprietaire-non"]')).toBeChecked();
  await expect(page.locator('[data-test="total-notaire"]')).toBeVisible();
  await page.keyboard.press('Tab');
  await expect(page.locator('[data-test="saisir-notaire"]')).toBeFocused();
  await page.keyboard.press('Tab');
  await page.keyboard.type('91860,20');
  await page.keyboard.press('Tab');
  await page.keyboard.type('20');
  await expect(page.locator('[data-test="duree"]')).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(page.locator('[data-test="mensualite"]')).toBeVisible();
  await expect(page.locator('[data-test="resultat"] h2')).toBeFocused();
}

for (const connectee of [false, true]) {
  for (const largeur of [320, 768, 1280]) {
    test(`${connectee ? 'espace' : 'page publique'}, ${largeur} px : simulation au clavier, rien ne dépasse`, async ({ page }, info) => {
      await page.setViewportSize({ width: largeur, height: 900 });
      await ouvrir(page, connectee);
      await remplirAuClavier(page);
      expect(new URL(page.url()).search).toBe('');

      const { defilable, horsEcran } = await page.evaluate(() => ({
        defilable: document.documentElement.scrollWidth,
        horsEcran: [...document.querySelectorAll<HTMLElement>('.simulateur-immo, .simulateur-immo *')]
          .filter((e) => e.getBoundingClientRect().width > 0 && e.getBoundingClientRect().right > document.documentElement.clientWidth + 1)
          .map((e) => `${e.tagName}[${e.getAttribute('data-test') ?? ''}]`),
      }));
      await page.screenshot({ path: info.outputPath('page.png'), fullPage: true });
      expect(horsEcran).toEqual([]);
      expect(defilable).toBeLessThanOrEqual(largeur);

      // CU-606 : fiche d'information sur l'assurance, au clavier ; seule son adresse est appelée.
      await page.route('**/api/backend/fiche-assurance-emprunteur', (r) => r.fulfill({ status: 200, json: { titre: 'Fiche', mention: null, parties: [{ titre: 'À quoi sert-elle ?', paragraphes: ['Texte.'] }] } }));
      const appels: string[] = [];
      page.on('request', (r) => { if (r.url().includes('/api/')) appels.push(`${r.method()} ${new URL(r.url()).pathname}`); });
      const fiche = page.waitForEvent('download');
      await page.locator('[data-test="fiche-assurance"]').focus();
      await page.keyboard.press('Enter');
      expect((await fiche).suggestedFilename()).toBe('fiche-assurance-emprunteur.pdf');
      expect(appels.filter((a) => !a.includes('/connexion/'))).toEqual(['GET /api/backend/fiche-assurance-emprunteur']);
    });
  }
}
