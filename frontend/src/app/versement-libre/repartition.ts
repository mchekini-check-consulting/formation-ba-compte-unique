// GL-01 (CU-525), décisions PO du 03/12/2026 : calcul de la répartition affichée pendant la saisie, avec les mêmes
// règles que le serveur, qui refait le calcul et fait foi (récapitulatif, puis signature).

export const FONDS_EUROS = 'FONDS_EUROS';
export const TOTAL = 'La répartition doit totaliser 100 %';
export const MESSAGE_FONDS_EUROS = 'Votre versement est placé sur le fonds en euros. Vous pouvez choisir vos supports à tout moment.';

export type Choix = 'FONDS_EUROS' | 'ACTUELLE' | 'NOUVELLE';
export type Saisie = 'POURCENTAGE' | 'MONTANT';

/** Une ligne calculée : support, montant et part en %. */
export interface LigneCalculee {
  codeSupport: string;
  montant: number;
  partPct: number;
}

export const messageMinimum = (minimum: number): string => `Le montant minimum par support est de ${euros(minimum)} €`;

export const messageMinimumActuelle = (minimum: number): string =>
  `Avec ce montant, votre répartition actuelle placerait moins de ${euros(minimum)} € sur un support. Choisissez une nouvelle répartition ou augmentez le montant.`;

function euros(montant: number): string {
  return Number.isInteger(montant) ? String(montant) : montant.toFixed(2).replace('.', ',');
}

/**
 * Règle commune du projet : chaque ligne arrondie au centime inférieur, les centimes restants au fonds en euros s'il
 * fait partie de la répartition, sinon à la plus grosse ligne de la saisie (la première en cas d'égalité). Calcul en
 * centimes pour éviter les erreurs d'arrondi.
 */
export function partager(totalCentimes: number, codes: string[], parts: number[], base: number): number[] {
  const centimes = parts.map((part) => Math.floor((totalCentimes * Math.round(part * 100)) / Math.round(base * 100) + 1e-9));
  const reste = totalCentimes - centimes.reduce((a, b) => a + b, 0);
  if (reste !== 0 && centimes.length > 0) {
    let cible = codes.indexOf(FONDS_EUROS);
    if (cible < 0) {
      cible = 0;
      parts.forEach((part, i) => {
        if (part > parts[cible]) {
          cible = i;
        }
      });
    }
    centimes[cible] += reste;
  }
  return centimes;
}

/** Montants d'une répartition en % (total 100). */
export function selonParts(montant: number, codes: string[], parts: number[]): LigneCalculee[] {
  const centimes = partager(Math.round(montant * 100), codes, parts, 100);
  return codes.map((codeSupport, i) => ({ codeSupport, montant: centimes[i] / 100, partPct: parts[i] }));
}

/** Parts en % d'une répartition en euros (total égal au montant versé). */
export function selonMontants(montant: number, codes: string[], montants: number[]): LigneCalculee[] {
  const parts = partager(10_000, codes, montants, montant);
  return codes.map((codeSupport, i) => ({ codeSupport, montant: montants[i], partPct: parts[i] / 100 }));
}

/**
 * Nouvelle répartition saisie : lignes calculées, ou le message qui désactive « Continuer » (total, minimum, support
 * en double ou part illisible). valeurs : nombres saisis (NaN si illisible).
 */
export function calculer(montant: number, saisie: Saisie, codes: string[], valeurs: number[], minimum: number): { lignes: LigneCalculee[]; erreur: string } {
  if (codes.length === 0 || codes.some((c) => !c)) {
    return { lignes: [], erreur: codes.length === 0 ? TOTAL : 'Choisissez un support pour chaque ligne.' };
  }
  if (new Set(codes).size !== codes.length) {
    return { lignes: [], erreur: 'Chaque support ne peut figurer qu’une fois dans la répartition.' };
  }
  if (valeurs.some((v) => Number.isNaN(v) || v <= 0 || Math.abs(v * 100 - Math.round(v * 100)) > 1e-6)) {
    return { lignes: [], erreur: 'Indiquez pour chaque support une part positive, avec deux décimales au plus.' };
  }
  const somme = Math.round(valeurs.reduce((a, b) => a + b, 0) * 100);
  const attendu = saisie === 'POURCENTAGE' ? 10_000 : Math.round(montant * 100);
  if (somme !== attendu) {
    return { lignes: [], erreur: TOTAL };
  }
  const lignes = saisie === 'POURCENTAGE' ? selonParts(montant, codes, valeurs) : selonMontants(montant, codes, valeurs);
  if (lignes.some((l) => Math.round(l.montant * 100) < Math.round(minimum * 100))) {
    return { lignes, erreur: messageMinimum(minimum) };
  }
  return { lignes, erreur: '' };
}

/**
 * Bascule % ↔ € (PO, recette du 04/12/2026) : chaque ligne est convertie telle quelle, sans jamais compléter la
 * répartition. La règle des centimes ne s'applique qu'à une répartition qui totalise déjà 100 % (ou le montant versé) ;
 * sinon chaque ligne est arrondie au centime le plus proche et le total reste faux (message affiché). Lignes
 * illisibles ou montant manquant : lignes vidées.
 */
export function convertir(montant: number, vers: Saisie, codes: string[], valeurs: number[]): number[] {
  if (valeurs.some((v) => Number.isNaN(v) || v < 0) || !(montant > 0)) {
    return valeurs.map(() => NaN);
  }
  const base = vers === 'MONTANT' ? 100 : montant;
  const complete = Math.round(valeurs.reduce((a, b) => a + b, 0) * 100) === Math.round(base * 100);
  if (!complete) {
    const cible = vers === 'MONTANT' ? montant : 100;
    return valeurs.map((v) => Math.round((Math.round(v * 100) * Math.round(cible * 100)) / Math.round(base * 100)) / 100);
  }
  return vers === 'MONTANT'
    ? selonParts(montant, codes, valeurs).map((l) => l.montant)
    : selonMontants(montant, codes, valeurs).map((l) => l.partPct);
}
