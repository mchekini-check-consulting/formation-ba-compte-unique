import { type Page, expect, test } from '@playwright/test';

// CU-589 : simulateur de prêt immobilier, page publique et espace, à 320, 768 et 1 280 px : rien ne dépasse de l'écran.
// Parcours complet au clavier. Backends simulés, aucun identifiant réel.

const HYPOTHESES = {
  taux: [{ durees: 'de 10 à 15 ans', tauxPct: 3.55 }, { durees: 'plus de 15 ans, jusqu’à 20 ans', tauxPct: 3.8 }, { durees: 'plus de 20 ans, jusqu’à 25 ans', tauxPct: 3.9 }],
  tauxAssurancePct: 0.3, fraisDossier: 1000, garantiePct: 1.33, seuilEffortPct: 35,
  mentions: ['Simulation indicative, qui ne vaut pas offre de prêt.', 'Un crédit vous engage et doit être remboursé. Vérifiez vos capacités de remboursement avant de vous engager.'],
  declaration: null as object | null,
};
const RESULTAT = {
  montant: 1_500_000, dureeAns: 20, mensualite: 9307.41, assuranceMensuelle: 375, taegPct: 4.5, tauxUsurePct: 5.4, coutTotal: 754_728.4, coutInterets: 643_778.4,
  coutAssurance: 90_000, fraisDossier: 1000, fraisGarantie: 19_950, tauxNominalPct: 3.8, tauxAssurancePct: 0.3, tauxEffortPct: 36.95, seuilEffortPct: 35,
  alerteEffort: 'Votre taux d’effort dépasse 35 %. Pour revenir à 35 % ou moins, vous pouvez allonger la durée (de 23 à 25 ans) ou augmenter votre apport de 13 000 €. Une durée plus longue augmente le coût total.',
};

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
  await page.goto('/simulateur-credit-immobilier');
  await expect(page.locator('[data-test="formulaire"]')).toBeVisible({ timeout: 30_000 });
}

/** Au clavier seulement : Tab d'un champ à l'autre, Entrée pour simuler. */
async function remplirAuClavier(page: Page) {
  await page.locator('[data-test="type-bien"]').focus();
  await page.keyboard.press('ArrowDown');
  await page.keyboard.press('Tab');
  await page.keyboard.press('ArrowDown');
  for (const valeur of ['1480000', '', '40000', '20000', '20']) {
    await page.keyboard.press('Tab');
    await page.keyboard.type(valeur);
  }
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
    });
  }
}
