// CU-545 (PER-26) : fabrique les avis d'imposition FICTIFS de la recette (identités, adresses et numéros inventés,
// marqués « SPÉCIMEN – FICTIF »). Aucune vraie donnée fiscale. Les PDF sont servis par le backend sous /test
// (local, dev, qualif) et lus par les tests de l'écran.
//
//   node scripts/avis-fictifs.mjs
//
// pdf-lib écrit les PDF texte ; l'avis « scanné » est une image (rendue par le Chromium de Playwright) sans aucun texte.
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { PDFDocument, StandardFonts, rgb } from 'pdf-lib';
import { chromium } from '@playwright/test';

const ICI = dirname(fileURLToPath(import.meta.url));
const SORTIE = join(ICI, '..', '..', 'backend', 'src', 'main', 'resources', 'avis-fictifs');
const SPECIMEN = 'SPÉCIMEN – FICTIF – document de test sans aucune valeur';

/** Lignes d'un avis : [libellé, valeur(s)] ; null = ligne vide ; chaîne seule = titre. */
function avis({ anneeAvis, anneeRevenus, declarants, parts, situation, rni, rfr, plafonds }) {
  const lignes = [
    `AVIS D'IMPÔT ${anneeAvis} SUR LES REVENUS DE L'ANNÉE ${anneeRevenus}`,
    'IMPÔT SUR LE REVENU',
    null,
    ...declarants.map((d, i) => [`Déclarant ${i + 1}`, d]),
    ['Adresse', '1 rue de l’Exemple, 00000 VILLE-FICTIVE'],
    ['Numéro fiscal', '0000 00 000 000 0 (fictif)'],
    ['Référence de l’avis', '00 00 0000000 00 (fictif)'],
    ['Numéro de rôle', '000 (fictif)'],
    ['Situation de famille', situation],
    ['Nombre de parts', parts],
    ['Revenu fiscal de référence', `${rfr} €`],
    null,
    'DÉTAIL DU CALCUL',
    ['Revenu brut global', `${rni} €`],
    ['Revenu net imposable', `${rni} €`],
    null,
  ];
  if (plafonds) {
    lignes.push(
      'PLAFOND DE DÉDUCTION ÉPARGNE RETRAITE',
      ['', plafonds.map((_, i) => `Déclarant ${i + 1}`)],
      [`Plafond non utilisé pour les revenus de ${anneeRevenus - 3}`, plafonds.map(() => '0 €')],
      [`Plafond non utilisé pour les revenus de ${anneeRevenus - 2}`, plafonds.map((p) => `${p.reliquat} €`)],
      [`Plafond non utilisé pour les revenus de ${anneeRevenus - 1}`, plafonds.map(() => '0 €')],
      [`Plafond calculé sur les revenus de ${anneeRevenus}`, plafonds.map((p) => `${p.calcule} €`)],
      [`PLAFOND POUR LES COTISATIONS VERSÉES EN ${anneeAvis}`, plafonds.map((p) => `${p.total} €`)],
    );
  }
  return lignes;
}

const AVIS = {
  'avis-fictif-personne-seule-2025.pdf': avis({
    anneeAvis: 2026, anneeRevenus: 2025, declarants: ['Camille FICTIVE'], parts: '1,00', situation: 'Célibataire',
    rni: '42 000', rfr: '43 210', plafonds: [{ reliquat: '510', calcule: '4 200', total: '4 710' }],
  }),
  'avis-fictif-couple-2025.pdf': avis({
    anneeAvis: 2026, anneeRevenus: 2025, declarants: ['Dominique EXEMPLE', 'Alix EXEMPLE'], parts: '2,00',
    situation: 'Marié(e)s', rni: '78 000', rfr: '80 150',
    plafonds: [{ reliquat: '1 380', calcule: '4 800', total: '6 180' }, { reliquat: '790', calcule: '3 600', total: '4 390' }],
  }),
  'avis-fictif-revenus-2024.pdf': avis({
    anneeAvis: 2025, anneeRevenus: 2024, declarants: ['Sacha MODELE'], parts: '1,00', situation: 'Célibataire',
    rni: '29 400', rfr: '29 900', plafonds: [{ reliquat: '1 220', calcule: '2 900', total: '4 120' }],
  }),
  'avis-fictif-sans-plafond-2025.pdf': avis({
    anneeAvis: 2026, anneeRevenus: 2025, declarants: ['Noa TEMOIN'], parts: '1,00', situation: 'Célibataire',
    rni: '18 000', rfr: '18 400', plafonds: null,
  }),
};

// Avis « scanné » : RFR dans une autre tranche que le revenu net imposable (la TMI ne doit jamais utiliser le RFR).
const SCANNE = avis({
  anneeAvis: 2026, anneeRevenus: 2025, declarants: ['Lou ESSAI'], parts: '1,00', situation: 'Célibataire',
  rni: '27 500', rfr: '30 100', plafonds: [{ reliquat: '700', calcule: '3 250', total: '3 950' }],
});

const NON_AVIS = [
  'RELEVÉ DE COMPTE',
  'Banque Imaginaire – relevé mensuel',
  null,
  ['Titulaire', 'Client FICTIF'],
  ['Période', 'du 01/11/2026 au 30/11/2026'],
  ['Solde au 01/11/2026', '1 250,00 €'],
  ['Virement reçu', '2 000,00 €'],
  ['Prélèvement', '-350,00 €'],
  ['Solde au 30/11/2026', '2 900,00 €'],
];

async function pdfTexte(lignes) {
  const doc = await PDFDocument.create();
  doc.setTitle('Spécimen fictif – test');
  doc.setProducer('formation-ba-compte-unique : avis fictifs de recette');
  const page = doc.addPage([595, 842]);
  const normal = await doc.embedFont(StandardFonts.Helvetica);
  const gras = await doc.embedFont(StandardFonts.HelveticaBold);
  page.drawText(SPECIMEN, { x: 40, y: 805, size: 11, font: gras, color: rgb(0.75, 0, 0) });
  page.drawText('SPÉCIMEN – FICTIF', { x: 120, y: 380, size: 54, font: gras, color: rgb(0.9, 0.9, 0.9), rotate: { type: 'degrees', angle: 35 } });
  let y = 770;
  for (const ligne of lignes) {
    if (ligne === null) {
      y -= 10;
      continue;
    }
    if (typeof ligne === 'string') {
      page.drawText(ligne, { x: 40, y, size: 12, font: gras });
    } else {
      const [libelle, valeurs] = ligne;
      if (libelle) page.drawText(libelle, { x: 40, y, size: 10, font: normal });
      (Array.isArray(valeurs) ? valeurs : [valeurs]).forEach((v, i) =>
        page.drawText(v, { x: Array.isArray(valeurs) ? 360 + i * 110 : 260, y, size: 10, font: normal }));
    }
    y -= 18;
  }
  return doc.save({ useObjectStreams: false });
}

function html(lignes) {
  const corps = lignes.map((l) => {
    if (l === null) return '<div style="height:10px"></div>';
    if (typeof l === 'string') return `<h2>${l}</h2>`;
    const [libelle, valeurs] = l;
    const v = (Array.isArray(valeurs) ? valeurs : [valeurs]).map((x) => `<span class="v">${x}</span>`).join('');
    return `<div class="l"><span class="lib">${libelle}</span>${v}</div>`;
  }).join('');
  return `<html><body style="margin:40px;font-family:Arial,sans-serif;font-size:20px;background:#fff;color:#000">
    <p style="color:#b00;font-weight:bold">${SPECIMEN}</p>${corps}
    <style>h2{font-size:22px;margin:14px 0 6px}.l{display:flex;margin:4px 0}.lib{width:560px}.v{width:170px}</style>
  </body></html>`;
}

async function pdfImage(lignes) {
  const navigateur = await chromium.launch();
  const page = await navigateur.newPage({ viewport: { width: 1240, height: 1754 } });
  await page.setContent(html(lignes));
  const png = await page.screenshot({ type: 'png' });
  await navigateur.close();
  const doc = await PDFDocument.create();
  doc.setTitle('Spécimen fictif – test');
  const image = await doc.embedPng(png);
  const pdfPage = doc.addPage([595, 842]);
  pdfPage.drawImage(image, { x: 0, y: 0, width: 595, height: 842 });
  return doc.save();
}

mkdirSync(SORTIE, { recursive: true });
for (const [fichier, lignes] of Object.entries(AVIS)) {
  writeFileSync(join(SORTIE, fichier), await pdfTexte(lignes));
}
writeFileSync(join(SORTIE, 'document-fictif-non-avis.pdf'), await pdfTexte(NON_AVIS));
writeFileSync(join(SORTIE, 'avis-fictif-scanne-2025.pdf'), await pdfImage(SCANNE));
console.log(`Avis fictifs écrits dans ${SORTIE}`);
