// CU-545 (PER-26), plan validé par le PO le 11/12/2026 : lecture d'un avis d'imposition dans le navigateur.
// Fonctions pures (sans réseau) : contrôle du fichier, recherche des valeurs dans le texte lu, calcul de la TMI.
// Le revenu net imposable et le nombre de parts ne servent qu'au calcul de la TMI : ils ne sont ni affichés, ni gardés,
// ni envoyés. Aucun texte de l'avis n'est écrit dans un log ni dans le stockage du navigateur.

export const NON_RECONNU =
  "Ce document n'est pas reconnu comme un avis d'imposition. Vous pouvez saisir votre plafond vous-même.";
export const TROP_FLOU =
  'Votre avis est trop flou pour être lu. Déposez une version plus nette ou saisissez votre plafond vous-même.';
export const LU_SUR_IMAGE = 'Lu sur une image : vérifiez chaque valeur';
/** Ajouté par l'OCR après un mot chiffré lu avec une confiance trop basse : valeur douteuse (voir lireValeurs). */
export const DOUTEUX = '¤';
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
  /** Plafond total imprimé pour chaque déclarant (1 ou 2), vide si la ligne est introuvable ou illisible. */
  plafonds: number[];
  /** Ligne du plafond trouvée mais valeur douteuse (somme du détail différente, chiffre peu sûr) : à saisir. */
  plafondIllisible: boolean;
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

/**
 * Texte d'une image trop pauvre pour être reconnu comme un avis, mais qui en a l'air (un des mots de l'avis est lu) :
 * la cliente est invitée à déposer une version plus nette plutôt qu'à croire que ce n'est pas un avis.
 */
export function ressembleAvis(lignes: string[]): boolean {
  return /avis d.?imp|impot|imposable|plafond/.test(lignes.map(normaliser).join('\n'));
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

/** Ce qui sert à contrôler les valeurs lues : comment l'avis a été lu et l'année en cours (date métier). */
export interface Contexte {
  methode: Methode;
  anneeEnCours: number;
}

interface Plafond {
  annee: number | null;
  montants: number[];
  illisible: boolean;
}

const TOTAL_PLAFOND = /plafond pour les cotisations versees en ?/;
const DETAIL_PLAFOND = /plafond (non utilise pour|calcule sur) les revenus(?: de)? ?\d*/;

/**
 * Plafond total (une colonne par déclarant), contrôlé par son détail (recette dev CU-545) : plafonds non utilisés des
 * années précédentes + plafond calculé sur l'année = total, pour chaque déclarant. Somme différente ou, sur une image,
 * détail introuvable : plafond illisible (vide, à saisir). Sur une image, la confiance de l'OCR ne sert pas ici : elle est
 * basse même sur un montant juste suivi de « € » ; c'est l'accord du total avec son détail qui garantit la lecture.
 * Un PDF texte sans détail garde son total (texte exact, format réel vu en recette).
 */
function lirePlafond(lignesLues: string[], methode: Methode): Plafond {
  const lignes = lignesLues.map((l) => l.replaceAll(DOUTEUX, ''));
  const i = lignes.findIndex((l) => TOTAL_PLAFOND.test(l));
  if (i < 0) {
    return { annee: null, montants: [], illisible: false };
  }
  const libelle = TOTAL_PLAFOND.exec(lignes[i])!;
  const reste = lignes[i].slice(libelle.index + libelle[0].length);
  const annee = /^\d{4}\b/.exec(reste);
  const apresAnnee = annee ? reste.slice(4) : reste.replace(/^\S*/, '');
  const totaux = colonnes(/\d/.test(apresAnnee) ? apresAnnee : (lignes[i + 1] ?? ''));
  const lu = (montantsLus: number[]) => ({ annee: annee ? Number(annee[0]) : null, montants: montantsLus, illisible: montantsLus.length === 0 });
  const details: { calcule: boolean; valeurs: number[] }[] = [];
  lignes.forEach((l, n) => {
    const d = DETAIL_PLAFOND.exec(l);
    if (d) {
      const suite = l.slice(d.index + d[0].length);
      details.push({ calcule: d[1] === 'calcule sur', valeurs: colonnes(/\d/.test(suite) ? suite : (lignes[n + 1] ?? '')) });
    }
  });
  if (!details.some((d) => d.calcule)) {
    return lu(methode === 'TEXTE' ? totaux : []);
  }
  const centimes = (n: number) => Math.round(n * 100);
  const coherent = details.every((d) => d.valeurs.length === totaux.length) &&
    totaux.every((t, col) => details.reduce((somme, d) => somme + centimes(d.valeurs[col]), 0) === centimes(t));
  return lu(coherent ? totaux : []);
}

/** Montants d'un morceau de ligne : deux colonnes (déclarants) au plus. */
function colonnes(morceau: string): number[] {
  return montants(morceau).slice(0, 2);
}

/** Morceau sans chiffre douteux (lu par l'OCR avec une confiance trop basse), sinon null. */
function sur(morceau: string | null): string | null {
  return morceau?.includes(DOUTEUX) ? null : morceau;
}

/**
 * Années vraisemblables (recette dev CU-545) : versements = revenus + 1, et année en cours ou précédente. Sinon les deux
 * restent vides (l'une des deux est fausse, sans savoir laquelle ; la TMI, qui dépend du barème de l'année, aussi).
 * L'année des revenus doit être sûre ; celle des versements est confirmée par cet accord.
 */
function annees(revenus: number | null, plafond: number | null, anneeEnCours: number): { revenus: number | null; plafond: number | null } {
  const vraisemblable = revenus !== null && plafond === revenus + 1 && (plafond === anneeEnCours || plafond === anneeEnCours - 1);
  return vraisemblable ? { revenus, plafond } : { revenus: null, plafond: null };
}

/** Nombre de parts : multiple de 0,25 entre 1 et 10, sinon vide (la TMI n'est pas calculée). */
function parts(morceau: string | null): number | null {
  const lu = morceau ? /(\d+(?:[,.]\d+)?)/.exec(morceau) : null;
  const n = lu ? Number(lu[1].replace(',', '.')) : null;
  return n !== null && n >= 1 && n <= 10 && Number.isInteger(n * 4) ? n : null;
}

/** Année de 4 chiffres exactement (« 72026 » mal lu ne donne pas 7202), sûre (non suivie de DOUTEUX). */
const ANNEE = `(\\d{4})\\b(?!${DOUTEUX})`;

/**
 * Cherche les valeurs par leur libellé, jamais par leur position sur la page : la ligne du total du plafond
 * (« plafond pour les cotisations versées en AAAA ») et son détail, le revenu (net) imposable, le nombre de parts (souvent
 * sur la page de garde) et l'année des revenus. Montants avec ou sans séparateur de milliers (« 72 000 » ou « 72000 »).
 * Règle (recette dev CU-545) : jamais de valeur douteuse proposée, mieux vaut un champ vide à saisir. Une valeur lue sur
 * une image est proposée si l'OCR en est sûr (revenu, parts, année des revenus) ou si un contrôle la confirme (plafond,
 * année des versements).
 */
export function lireValeurs(lignesBrutes: string[], contexte: Contexte): ValeursAvis {
  const lignes = lignesBrutes.map(normaliser).filter((l) => l.length > 0);
  const texte = lignes.join('\n');
  const revenus = [`revenus de l'annee ${ANNEE}`, `sur les revenus (?:de )?${ANNEE}`, `revenus ${ANNEE}`]
    .map((r) => new RegExp(r).exec(texte))
    .find((r) => r !== null);
  const avis = /avis d'(?:impot|imposition) (\d{4})\b/.exec(texte);
  const plafond = lirePlafond(lignes, contexte.methode);
  const lues = annees(revenus ? Number(revenus[1]) : null, plafond.annee ?? (avis ? Number(avis[1]) : null), contexte.anneeEnCours);

  // « Revenu net imposable » (avis fictifs) ou « Revenu imposable » (format réel), jamais « Revenu brut global ».
  const rni = sur(apres(lignes, /revenu (?:net )?imposable:?/));
  return {
    anneeRevenus: lues.revenus,
    anneePlafond: lues.plafond,
    plafonds: plafond.montants,
    plafondIllisible: plafond.illisible,
    revenuNetImposable: rni ? (montants(rni)[0] ?? null) : null,
    nombreParts: parts(sur(apres(lignes, /nombre de parts:?/))),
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
