import { getDocument } from 'pdfjs-dist/legacy/build/pdf.mjs';
import { describe, expect, it } from 'vitest';
import {
  LU_SUR_IMAGE,
  MESSAGE_70_ANS,
  NON_RECONNU,
  TAILLE_MAX,
  Tranche,
  calculerTmi,
  economieEstimee,
  estAvis,
  lireValeurs,
  messageAnneePassee,
  montants,
  normaliser,
  refusFichier,
} from './avis-imposition';
import { lignesDePage } from './lecture-avis';

// CU-545 (PER-26) : lecture des avis FICTIFS de la recette (backend/src/main/resources/avis-fictifs, fabriqués par
// frontend/scripts/avis-fictifs.mjs). Identités et numéros inventés, aucune vraie donnée fiscale.
// Les tests tournent sous Node (vitest) : lecture des fichiers sans dépendre des types de Node dans le projet.
const MODULE_FS = 'node:fs';
const DOSSIER = '../backend/src/main/resources/avis-fictifs/';

export async function lireFichierFictif(fichier: string): Promise<Uint8Array> {
  const fs = (await import(/* @vite-ignore */ MODULE_FS)) as { readFileSync(chemin: string): Uint8Array };
  return new Uint8Array(fs.readFileSync(DOSSIER + fichier));
}

const BAREME_2025: Tranche[] = [
  { debutEuros: 0, taux: 0 },
  { debutEuros: 11601, taux: 11 },
  { debutEuros: 29580, taux: 30 },
  { debutEuros: 84578, taux: 41 },
  { debutEuros: 181918, taux: 45 },
];
const BAREME_2024: Tranche[] = [
  { debutEuros: 0, taux: 0 },
  { debutEuros: 11498, taux: 11 },
  { debutEuros: 29316, taux: 30 },
  { debutEuros: 83824, taux: 41 },
  { debutEuros: 180295, taux: 45 },
];
const BAREME_2023: Tranche[] = [
  { debutEuros: 0, taux: 0 },
  { debutEuros: 11295, taux: 11 },
  { debutEuros: 28798, taux: 30 },
  { debutEuros: 82342, taux: 41 },
  { debutEuros: 177107, taux: 45 },
];

async function lignes(fichier: string): Promise<string[]> {
  const tache = getDocument({ data: await lireFichierFictif(fichier), verbosity: 0 });
  const doc = await tache.promise;
  const resultat: string[] = [];
  for (let n = 1; n <= doc.numPages; n++) {
    resultat.push(...lignesDePage((await (await doc.getPage(n)).getTextContent()).items));
  }
  await tache.destroy();
  return resultat;
}

function pdf(octets: string, taille?: number): File {
  const fichier = new File([octets], 'avis.pdf', { type: 'application/pdf' });
  if (taille !== undefined) {
    Object.defineProperty(fichier, 'size', { value: taille });
  }
  return fichier;
}

describe('CU-545 lecture des avis fictifs', () => {
  it('scénario 1 : personne seule, revenus 2025 : plafond 4 710 € pour 2026, TMI 30 % avec le barème 2025', async () => {
    const l = await lignes('avis-fictif-personne-seule-2025.pdf');
    expect(estAvis(l)).toBe(true);
    const v = lireValeurs(l);
    expect(v).toEqual({ anneeRevenus: 2025, anneePlafond: 2026, plafonds: [4710], revenuNetImposable: 42000, nombreParts: 1 });
    expect(calculerTmi(v.revenuNetImposable, v.nombreParts, BAREME_2025)).toBe(30);
  });

  it('scénario 3 : couple : deux plafonds (déclarant 1 et 2), quotient sur 2 parts', async () => {
    const v = lireValeurs(await lignes('avis-fictif-couple-2025.pdf'));
    expect(v.plafonds).toEqual([6180, 4390]);
    expect(v.anneePlafond).toBe(2026);
    expect(v.nombreParts).toBe(2);
    expect(calculerTmi(v.revenuNetImposable, v.nombreParts, BAREME_2025)).toBe(30);
  });

  it('scénario 9 : avis 2025 sur les revenus 2024 : barème 2024 (30 %, 11 % avec celui de 2025) et message sur 2025', async () => {
    const v = lireValeurs(await lignes('avis-fictif-revenus-2024.pdf'));
    expect(v.anneeRevenus).toBe(2024);
    expect(v.anneePlafond).toBe(2025);
    expect(v.plafonds).toEqual([4120]);
    expect(calculerTmi(v.revenuNetImposable, v.nombreParts, BAREME_2024)).toBe(30);
    expect(calculerTmi(v.revenuNetImposable, v.nombreParts, BAREME_2025)).toBe(11);
    expect(messageAnneePassee(v.anneePlafond, 2026)).toBe(
      "Ce plafond concerne les versements de 2025. Déposez votre dernier avis si vous l'avez.",
    );
  });

  it('scénario 7 : avis sans ligne de plafond : plafond vide, les autres valeurs proposées', async () => {
    const l = await lignes('avis-fictif-sans-plafond-2025.pdf');
    expect(estAvis(l)).toBe(true);
    const v = lireValeurs(l);
    expect(v.plafonds).toEqual([]);
    expect(v.anneePlafond).toBe(2026);
    expect(calculerTmi(v.revenuNetImposable, v.nombreParts, BAREME_2025)).toBe(11);
  });

  it('scénario 6 : un PDF qui n’est pas un avis n’est pas reconnu', async () => {
    expect(estAvis(await lignes('document-fictif-non-avis.pdf'))).toBe(false);
  });

  it('scénario 4 : l’avis scanné n’a aucun texte (il passe par l’OCR)', async () => {
    expect((await lignes('avis-fictif-scanne-2025.pdf')).join('')).toBe('');
  });

  it('les avis fictifs portent la mention SPÉCIMEN – FICTIF', async () => {
    for (const f of ['avis-fictif-personne-seule-2025.pdf', 'avis-fictif-couple-2025.pdf', 'avis-fictif-revenus-2024.pdf',
      'avis-fictif-sans-plafond-2025.pdf', 'document-fictif-non-avis.pdf']) {
      expect((await lignes(f)).join(' '), f).toContain('SPÉCIMEN – FICTIF');
    }
  });
});

describe('CU-545 recherche des valeurs (texte lu par OCR)', () => {
  // Texte tel que Tesseract le rend : accents perdus, apostrophes droites, colonnes séparées par de simples espaces.
  const OCR = [
    "AVIS D'IMPOT 2026 SUR LES REVENUS DE L'ANNEE 2025",
    'IMPOT SUR LE REVENU',
    'Nombre de parts 1,00',
    'Revenu fiscal de reference 30 100 €',
    'Revenu net imposable 27 500 €',
    'PLAFOND POUR LES COTISATIONS VERSEES EN 2026 3 950 €',
  ];

  it('scénario 4 : valeurs lues sur l’image ; TMI sur le revenu net imposable, jamais le revenu fiscal de référence', () => {
    const v = lireValeurs(OCR);
    expect(v).toEqual({ anneeRevenus: 2025, anneePlafond: 2026, plafonds: [3950], revenuNetImposable: 27500, nombreParts: 1 });
    expect(calculerTmi(v.revenuNetImposable, v.nombreParts, BAREME_2025)).toBe(11);
    expect(calculerTmi(30100, 1, BAREME_2025)).toBe(30);
    expect(LU_SUR_IMAGE).toBe('Lu sur une image : vérifiez chaque valeur');
  });

  it('la valeur peut être sur la ligne suivant son libellé', () => {
    const v = lireValeurs(['Avis d’impôt 2026', 'Revenu net imposable', '42 000 €', 'Nombre de parts', '2,5',
      'Plafond pour les cotisations versées en 2026', '5 000 €']);
    expect(v.revenuNetImposable).toBe(42000);
    expect(v.nombreParts).toBe(2.5);
    expect(v.plafonds).toEqual([5000]);
  });

  it('les libellés sont cherchés sur toute la page, quel que soit leur ordre', () => {
    const v = lireValeurs(['PLAFOND POUR LES COTISATIONS VERSÉES EN 2026 | 4 710 € | 1 200 €', 'Revenu net imposable | 42 000',
      'Avis d’impôt 2026 sur les revenus 2025']);
    expect(v.plafonds).toEqual([4710, 1200]);
    expect(v.anneeRevenus).toBe(2025);
    expect(v.nombreParts).toBeNull();
  });

  // Format réel (recette PO du 11/12/2026) : « Revenu imposable », montants sans séparateur de milliers, colonnes
  // séparées par des points de conduite, nombre de parts sur la page de garde, taux marginal imprimé au feuillet 2/2.
  // brut : revenu brut global (et salaires nets) ; il diffère du revenu imposable quand des charges sont déduites.
  const formatReel = (revenus: number, revenu: number, parts: string, plafonds: string, brut = revenu): string[] => [
    `Impôt sur les revenus de ${revenus}`, 'SPÉCIMEN', `Avis d'impôt établi en ${revenus + 1}`, 'FICTIF',
    'Numéro fiscal (C) : | 00 00 000 000 009', 'Référence de l\'avis : | 00 00 A000000 09',
    `Revenu fiscal de référence : | ${Math.floor(revenu / 1000)} ${String(revenu % 1000).padStart(3, '0')}`,
    `Nombre de parts : | ${parts}`,
    'Détail des revenus | Déclar. 1 | Total',
    `Salaires, pensions, rentes nets..................... | ${brut} | ${brut}`,
    `Revenu brut global.................................. | ${brut}`,
    'CHARGES DEDUCTIBLES DU REVENU GLOBAL | déclaré | retenu',
    `Total des charges déduites.......................... | - | ${brut - revenu}`,
    `Revenu imposable.................................... | ${revenu}`,
    'Total de l\'impôt sur le revenu net.................. | 1234',
    `Revenu fiscal de référence......................... | ${revenu}`,
    `Plafond total de ${revenus + 1}.................................... | ${plafonds}`,
    `Plafond pour les cotisations versées en ${revenus + 1}............... | = | ${plafonds.replace(' | ', ' | = | ')}`,
    'Taux marginal d\'imposition........................ | 30,00%',
  ];

  it('format réel : « Revenu imposable » (jamais brut global, salaires nets ni RFR), montants sans séparateur, parts en page de garde', () => {
    const couple = lireValeurs(formatReel(2025, 72000, '2,00', '8250 | 4850'));
    expect(couple).toEqual({ anneeRevenus: 2025, anneePlafond: 2026, plafonds: [8250, 4850], revenuNetImposable: 72000, nombreParts: 2 });
    expect(calculerTmi(couple.revenuNetImposable, couple.nombreParts, BAREME_2025)).toBe(30);

    const seule = lireValeurs(formatReel(2025, 38500, '1,00', '4710'));
    expect(seule).toMatchObject({ plafonds: [4710], revenuNetImposable: 38500, nombreParts: 1 });
    expect(calculerTmi(seule.revenuNetImposable, seule.nombreParts, BAREME_2025)).toBe(30);

    // Piège : le revenu brut global (33 000 €) donnerait 30 % ; seul le revenu imposable (24 000 €) compte.
    const precedente = lireValeurs(formatReel(2024, 24000, '1,00', '4565', 33000));
    expect(precedente).toMatchObject({ anneeRevenus: 2024, anneePlafond: 2025, plafonds: [4565], revenuNetImposable: 24000 });
    expect(calculerTmi(precedente.revenuNetImposable, precedente.nombreParts, BAREME_2024)).toBe(11);
    expect(calculerTmi(33000, 1, BAREME_2024)).toBe(30);
  });

  it('valeurs introuvables : null', () => {
    expect(lireValeurs(['rien'])).toEqual({ anneeRevenus: null, anneePlafond: null, plafonds: [], revenuNetImposable: null, nombreParts: null });
    expect(lireValeurs(['Nombre de parts : aucune'])).toMatchObject({ nombreParts: null });
  });

  it('montants : séparés par €, | ou par leur groupement en milliers', () => {
    expect(montants(' 6 180 € 4 390 €')).toEqual([6180, 4390]);
    expect(montants(' 6 180 4 390')).toEqual([6180, 4390]);
    expect(montants('1 234,56 EUR')).toEqual([1234.56]);
    expect(montants('aucun')).toEqual([]);
  });

  it('normalisation : accents, apostrophes et espaces insécables', () => {
    expect(normaliser('  Avis d’IMPÔT 2026  ')).toBe("avis d'impot 2026");
  });
});

describe('CU-545 TMI, économie et messages', () => {
  it('barème 2023, 2024 et 2025 : bornes des tranches', () => {
    expect(calculerTmi(11600, 1, BAREME_2025)).toBe(0);
    expect(calculerTmi(11601, 1, BAREME_2025)).toBe(11);
    expect(calculerTmi(84577, 1, BAREME_2025)).toBe(30);
    expect(calculerTmi(181918, 1, BAREME_2025)).toBe(45);
    expect(calculerTmi(29315, 1, BAREME_2024)).toBe(11);
    expect(calculerTmi(29316, 1, BAREME_2024)).toBe(30);
    expect(calculerTmi(82342, 1, BAREME_2023)).toBe(41);
    expect(calculerTmi(57594, 2, BAREME_2023)).toBe(11);
    expect(calculerTmi(57596, 2, BAREME_2023)).toBe(30);
  });

  it('année absente du paramètre ou donnée manquante : TMI vide (saisie par la cliente)', () => {
    expect(calculerTmi(42000, 1, null)).toBeNull();
    expect(calculerTmi(42000, 1, [])).toBeNull();
    expect(calculerTmi(null, 1, BAREME_2025)).toBeNull();
    expect(calculerTmi(42000, null, BAREME_2025)).toBeNull();
  });

  it('scénario 2 : 3 000 € envisagés, plafond restant 4 710 €, TMI 30 % : 900 € ; sans montant : 1 413 €', () => {
    expect(economieEstimee(4710, 30, 3000, false)).toBe(900);
    expect(economieEstimee(4710, 30, null, false)).toBe(1413);
    expect(economieEstimee(4710, 30, 10000, false)).toBe(1413);
    expect(economieEstimee(4710, 11, 333.33, false)).toBe(36.67);
  });

  it('scénario 8 : 70 ans ou plus : 0 € ; plafond restant ou TMI inconnus : 0 €', () => {
    expect(economieEstimee(4710, 30, 3000, true)).toBe(0);
    expect(economieEstimee(null, 30, 3000, false)).toBe(0);
    expect(economieEstimee(4710, null, 3000, false)).toBe(0);
    expect(MESSAGE_70_ANS).toBe('Depuis 2026, les versements effectués à partir de 70 ans ne sont plus déductibles.');
  });

  it('message de l’année du plafond seulement si elle est passée', () => {
    expect(messageAnneePassee(2026, 2026)).toBeNull();
    expect(messageAnneePassee(null, 2026)).toBeNull();
  });
});

describe('CU-545 fichier refusé (scénario 6)', () => {
  it('un PDF de 10 Mo au plus est accepté', async () => {
    expect(await refusFichier(pdf('%PDF-1.7 ...'))).toBeNull();
    expect(await refusFichier(pdf('%PDF-1.7 ...', TAILLE_MAX))).toBeNull();
  });

  it('plus de 10 Mo ou pas un PDF (même nommé .pdf) : message', async () => {
    expect(await refusFichier(pdf('%PDF-1.7', TAILLE_MAX + 1))).toBe(NON_RECONNU);
    expect(await refusFichier(pdf('PNG....'))).toBe(NON_RECONNU);
    expect(NON_RECONNU).toBe("Ce document n'est pas reconnu comme un avis d'imposition. Vous pouvez saisir votre plafond vous-même.");
  });
});
