import { expect, test } from '@playwright/test';

// CU-599 : « Découvrir le prêt immobilier », page publique et espace, à 320, 768 et 1 280 px ; PDF téléchargé au clavier.
const LONG = 'Vous payez des frais au départ, et d’autres si vous revendez le logement avant la fin du prêt. '.repeat(3);
const CONTENU = {
  version: '2026-12-provisoire', versionDu: '2026-12-24', creeLe: '2026-12-24', avertissement: 'Texte provisoire, à valider par la conformité',
  parties: Array.from({ length: 7 }, (_, i) => ({ titre: `Partie ${i + 1}`, paragraphes: i === 1 ? [] : [LONG], etapes: i === 1 ? ['Simuler : vous estimez.', LONG] : [] })),
  exemple: { montant: 200000, dureeAns: 20, mensualites: 240, mensualite: 1240.99, taegPct: 4.58, coutTotal: 101497.6, totalDu: 301497.6 },
  exempleIndisponible: null,
  informations: Array.from({ length: 12 }, (_, i) => ({ titre: `${i + 1}. Point`, paragraphes: [LONG] })),
  engagement: 'Un crédit vous engage et doit être remboursé.',
};

test('« Ouvrir mon compte » : première étape en un clic, puis « précédent » vers l’accueil et vers la page', async ({ page }) => {
  await page.route('**/api/**', (r) => r.fulfill({ status: 404 }));
  await page.route('**/api/backend/decouverte-credit-immo', (r) => r.fulfill({ status: 200, json: CONTENU }));
  await page.goto('/decouvrir-pret-immobilier');
  await page.locator('[data-test="ouvrir-compte"]').click({ timeout: 30_000 });
  const etape = page.locator('app-etape-identite');
  await expect(etape).toBeVisible();

  // Saisie commencée : « précédent » demande confirmation, comme depuis l'accueil.
  await etape.locator('input:not([type="radio"]):not([type="checkbox"])').first().fill('Test');
  await page.goBack();
  await expect(page.locator('.dialogue-sortie')).toBeVisible();
  await page.locator('.dialogue-sortie .rester').click();
  await expect(etape).toBeVisible();
  await page.goBack();
  await page.locator('.dialogue-sortie button:not(.rester)').click();
  await expect(etape).toHaveCount(0);
  await expect(page.locator('#compte')).toBeAttached();
  await page.goBack();
  await expect(page.locator('[data-test="ouvrir-compte"]')).toBeVisible();
});

for (const connectee of [false, true]) {
  for (const largeur of [320, 768, 1280]) {
    test(`${connectee ? 'espace' : 'page publique'}, ${largeur} px : rien ne dépasse, PDF au clavier`, async ({ page }, info) => {
      await page.setViewportSize({ width: largeur, height: 900 });
      await page.route('**/api/**', (r) => r.fulfill({ status: 404 }));
      await page.route('**/api/backend/fonctionnalites', (r) => r.fulfill({ status: 200, json: { 'simulateur-credit-immo': true } }));
      await page.route('**/api/backend/decouverte-credit-immo', (r) => r.fulfill({ status: 200, json: CONTENU }));
      if (connectee) {
        for (const adresse of ['**/api/backend/connexion/session', '**/api/backend/connexion/session/activite']) {
          await page.route(adresse, (r) => r.fulfill({ status: 200, json: { identifiant: '12345678', expireDansSecondes: 600 } }));
        }
      }
      await page.goto('/decouvrir-pret-immobilier');
      const bouton = page.locator('[data-test="telecharger"]');
      await expect(bouton).toBeVisible({ timeout: 30_000 });
      await bouton.focus();
      const [fichier] = await Promise.all([page.waitForEvent('download'), page.keyboard.press('Enter')]);
      expect(fichier.suggestedFilename()).toBe('informations-pret-immobilier.pdf');
      await page.screenshot({ path: info.outputPath('page.png'), fullPage: true });
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(largeur);
    });
  }
}
