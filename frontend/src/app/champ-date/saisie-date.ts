// Saisie guidée d'une date JJ/MM/AAAA (PO, 13/12/2026) : chiffres seuls, « / » ajoutés automatiquement après le
// jour et le mois, 8 chiffres au plus. Fonctions pures, testées seules dans saisie-date.spec.ts.

export const CHIFFRES_MAX = 8;

/**
 * Met en forme les chiffres saisis. En frappe, le « / » suit le jour ou le mois dès qu'il est complet
 * (12 → 12/, 1203 → 12/03/) ; en effacement, aucun « / » n'est ajouté en fin de saisie (effacer « 12/ » donne
 * « 12 », puis « 1 »).
 */
export function formaterDate(brut: string, enEffacement = false): string {
  const chiffres = brut.replace(/\D/g, '').slice(0, CHIFFRES_MAX);
  const jour = chiffres.slice(0, 2);
  const mois = chiffres.slice(2, 4);
  const annee = chiffres.slice(4);
  let texte = jour;
  if (chiffres.length > 2 || (chiffres.length === 2 && !enEffacement)) {
    texte += `/${mois}`;
  }
  if (chiffres.length > 4 || (chiffres.length === 4 && !enEffacement)) {
    texte += `/${annee}`;
  }
  return texte;
}

/**
 * Position du curseur après mise en forme : derrière le même nombre de chiffres qu'avant, et derrière le « / »
 * qui suit s'il vient d'être ajouté en frappe.
 */
export function positionCurseur(brut: string, curseur: number, formate: string, enEffacement = false): number {
  const chiffresAvant = brut.slice(0, curseur).replace(/\D/g, '').length;
  if (chiffresAvant === 0) {
    return 0;
  }
  let vus = 0;
  for (let i = 0; i < formate.length; i++) {
    if (/\d/.test(formate[i])) {
      vus++;
      if (vus === chiffresAvant) {
        const suivant = i + 1;
        return !enEffacement && formate[suivant] === '/' ? suivant + 1 : suivant;
      }
    }
  }
  return formate.length;
}

/** Date locale → « JJ/MM/AAAA ». */
export function ecrireDate(date: Date): string {
  const deux = (n: number) => String(n).padStart(2, '0');
  return `${deux(date.getDate())}/${deux(date.getMonth() + 1)}/${date.getFullYear()}`;
}

/** Même jour calendaire. */
export function memeJour(a: Date, b: Date): boolean {
  return a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
}

/** Ajoute des jours (calendaires) à une date. */
export function plusJours(date: Date, jours: number): Date {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate() + jours);
}

/** Même jour, n mois plus tard, ramené au dernier jour du mois s'il n'existe pas (31/01 + 1 mois → 28 ou 29/02). */
export function plusMois(date: Date, mois: number): Date {
  const cible = new Date(date.getFullYear(), date.getMonth() + mois, 1);
  const dernier = new Date(cible.getFullYear(), cible.getMonth() + 1, 0).getDate();
  return new Date(cible.getFullYear(), cible.getMonth(), Math.min(date.getDate(), dernier));
}

/**
 * Semaines du mois affiché, du lundi au dimanche ; null pour les cases hors du mois.
 */
export function semainesDuMois(annee: number, mois: number): (Date | null)[][] {
  const premier = new Date(annee, mois, 1);
  const decalage = (premier.getDay() + 6) % 7; // lundi = 0
  const jours = new Date(annee, mois + 1, 0).getDate();
  const cases: (Date | null)[] = Array.from({ length: decalage }, () => null);
  for (let j = 1; j <= jours; j++) {
    cases.push(new Date(annee, mois, j));
  }
  while (cases.length % 7 !== 0) {
    cases.push(null);
  }
  const semaines: (Date | null)[][] = [];
  for (let i = 0; i < cases.length; i += 7) {
    semaines.push(cases.slice(i, i + 7));
  }
  return semaines;
}
