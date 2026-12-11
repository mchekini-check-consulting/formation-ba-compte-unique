// CU-545 (PER-26), plan validé par le PO le 11/12/2026 : lecture d'un avis d'imposition dans le navigateur.
// Fonctions pures (sans réseau) : contrôle du fichier, recherche des valeurs dans le texte lu, calcul de la TMI.
// Le revenu net imposable et le nombre de parts ne servent qu'au calcul de la TMI : ils ne sont ni affichés, ni gardés,
// ni envoyés. Aucun texte de l'avis n'est écrit dans un log ni dans le stockage du navigateur.

export const NON_RECONNU =
  "Ce document n'est pas reconnu comme un avis d'imposition. Vous pouvez saisir votre plafond vous-même.";
export const LU_SUR_IMAGE = 'Lu sur une image : vérifiez chaque valeur';
export const TAILLE_MAX = 10 * 1024 * 1024;
export const MESSAGE_70_ANS = 'Depuis 2026, les versements effectués à partir de 70 ans ne sont plus déductibles.';

export type Methode = 'TEXTE' | 'OCR';

/** Une tranche du barème (par part) : elle commence à debutEuros. */
export interface Tranche {
  debutEuros: number;
  taux: number;
}

/** Ce qui est lu sur l'avis. null : valeur introuvable (la cliente la saisit). */
export interface ValeursAvis {
  anneeRevenus: number | null;
  /** Année des versements concernés par le plafond (« plafond pour les cotisations versées en … »). */
  anneePlafond: number | null;
  /** Plafond total imprimé pour chaque déclarant (1 ou 2), vide si la ligne est introuvable. */
  plafonds: number[];
  revenuNetImposable: number | null;
  nombreParts: number | null;
}

/** Refus avant lecture : pas un PDF ou plus de 10 Mo. null si le fichier peut être lu. */
export async function refusFichier(fichier: File): Promise<string | null> {
  if (fichier.size > TAILLE_MAX) {
    return NON_RECONNU;
  }
  const entete = new Uint8Array(await fichier.slice(0, 5).arrayBuffer());
  const pdf = String.fromCharCode(...entete) === '%PDF-';
  return pdf ? null : NON_RECONNU;
}

/** Minuscules sans accents, apostrophes et espaces unifiés : la lecture ne dépend pas de la typographie (ni de l'OCR). */
export function normaliser(texte: string): string {
  return texte
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[’‘`´]/g, "'")
    .replace(/[  \t]/g, ' ')
    .replace(/ {2,}/g, ' ')
    .trim();
}

/** Un avis d'imposition se reconnaît à son titre et à la mention de l'impôt sur le revenu. */
export function estAvis(lignes: string[]): boolean {
  const texte = lignes.map(normaliser).join('\n');
  return /avis d'(impot|imposition)/.test(texte) && /(impot sur le revenu|revenu net imposable)/.test(texte);
}

const MONTANT = /\d{1,3}(?: \d{3})+(?:,\d{1,2})?|\d+(?:,\d{1,2})?/g;

/** Montants d'un morceau de ligne (« 6 180 € 4 390 € », « 6 180 | 4 390 ») ; les colonnes sont séparées par € ou |. */
export function montants(morceau: string): number[] {
  const colonnes = morceau.split(/€|\|| eur\b/).map((c) => c.trim()).filter((c) => c.length > 0);
  return colonnes.flatMap((c) => (c.match(MONTANT) ?? []).map(enNombre));
}

function enNombre(texte: string): number {
  return Number(texte.replace(/ /g, '').replace(',', '.'));
}

/** Valeur placée après un libellé : sur la même ligne, sinon sur la ligne suivante (OCR). */
function apres(lignes: string[], libelle: RegExp): string | null {
  for (let i = 0; i < lignes.length; i++) {
    const trouve = libelle.exec(lignes[i]);
    if (trouve) {
      const reste = lignes[i].slice(trouve.index + trouve[0].length);
      return /\d/.test(reste) ? reste : (lignes[i + 1] ?? null);
    }
  }
  return null;
}

/**
 * Cherche les valeurs par leur libellé, jamais par leur position sur la page : la ligne du total du plafond
 * (« plafond pour les cotisations versées en AAAA »), le revenu (net) imposable, le nombre de parts (souvent sur la page de
 * garde) et l'année des revenus. Montants avec ou sans séparateur de milliers (« 72 000 » ou « 72000 »).
 */
export function lireValeurs(lignesBrutes: string[]): ValeursAvis {
  const lignes = lignesBrutes.map(normaliser).filter((l) => l.length > 0);
  const texte = lignes.join('\n');
  const revenus =
    /revenus de l'annee (\d{4})/.exec(texte) ?? /sur les revenus (?:de )?(\d{4})/.exec(texte) ?? /revenus (\d{4})/.exec(texte);
  const avis = /avis d'(?:impot|imposition) (\d{4})/.exec(texte);

  let anneePlafond: number | null = avis ? Number(avis[1]) : null;
  let plafonds: number[] = [];
  const total = /plafond pour les cotisations versees en (\d{4})/;
  const ligneTotal = lignes.findIndex((l) => total.test(l));
  if (ligneTotal >= 0) {
    const l = lignes[ligneTotal];
    const t = total.exec(l)!;
    anneePlafond = Number(t[1]);
    const reste = l.slice(t.index + t[0].length);
    plafonds = montants(/\d/.test(reste) ? reste : (lignes[ligneTotal + 1] ?? '')).slice(0, 2);
  }

  // « Revenu net imposable » (avis fictifs) ou « Revenu imposable » (format réel), jamais « Revenu brut global ».
  const rni = apres(lignes, /revenu (?:net )?imposable:?/);
  const parts = apres(lignes, /nombre de parts:?/);
  const nombreParts = parts ? /(\d+(?:,\d+)?)/.exec(parts) : null;
  return {
    anneeRevenus: revenus ? Number(revenus[1]) : null,
    anneePlafond,
    plafonds,
    revenuNetImposable: rni ? (montants(rni)[0] ?? null) : null,
    nombreParts: nombreParts ? enNombre(nombreParts[1]) : null,
  };
}

/**
 * TMI = taux de la tranche du barème de l'année des revenus où tombe le quotient familial (revenu net imposable ÷
 * nombre de parts, en euros entiers ; jamais le revenu fiscal de référence). null si une donnée manque.
 */
export function calculerTmi(revenuNetImposable: number | null, nombreParts: number | null, bareme: Tranche[] | null): number | null {
  if (revenuNetImposable === null || !nombreParts || !bareme?.length) {
    return null;
  }
  const quotient = Math.floor(revenuNetImposable / nombreParts);
  const tranches = [...bareme].sort((a, b) => a.debutEuros - b.debutEuros);
  return tranches.filter((t) => t.debutEuros <= quotient).at(-1)?.taux ?? null;
}

/** Économie estimée = min(montant envisagé ; plafond restant) × TMI ; sans montant : plafond restant × TMI. 0 € à 70 ans. */
export function economieEstimee(plafondRestant: number | null, tmi: number | null, envisage: number | null, apres70Ans: boolean): number {
  if (apres70Ans || plafondRestant === null || tmi === null) {
    return 0;
  }
  const base = envisage === null ? plafondRestant : Math.min(Math.max(envisage, 0), plafondRestant);
  return Math.round(base * tmi) / 100;
}

/** Message affiché avec le plafond quand ses versements concernent une année déjà passée. */
export function messageAnneePassee(anneePlafond: number | null, anneeEnCours: number): string | null {
  return anneePlafond !== null && anneePlafond < anneeEnCours
    ? `Ce plafond concerne les versements de ${anneePlafond}. Déposez votre dernier avis si vous l'avez.`
    : null;
}
