// Règles de saisie de l'étape 1 « M'identifier » (CUB-8, CUB-9, CUB-12), sans appel au
// backend : elles sont testées seules dans regles.spec.ts.

export const MESSAGE_ANNULATION =
  "Votre demande d'ouverture en ligne est annulée. Pour ouvrir un compte à la banque, contactez un conseiller.";
export const MESSAGE_INDISPONIBLE = 'Vérification impossible, réessayez plus tard';

/** Une valeur d'une liste fermée : code enregistré en base, libellé affiché. */
export interface Choix {
  code: string;
  libelle: string;
}

/** CUB-8 : une seule valeur ; « États-Unis » porte l'indice américain (FATCA). */
export const PAYS_NAISSANCE: Choix[] = [
  { code: 'FRANCE', libelle: 'France' },
  { code: 'UE_HORS_FRANCE', libelle: 'Union européenne hors France' },
  { code: 'HORS_UE', libelle: 'Hors Union européenne' },
  { code: 'ETATS_UNIS', libelle: 'États-Unis' },
];

/** CUB-8 : une seule catégorie de nationalité. */
export const NATIONALITES: Choix[] = [
  { code: 'FRANCE', libelle: 'France' },
  { code: 'UE_HORS_FRANCE', libelle: 'Union européenne hors France' },
  { code: 'HORS_UE', libelle: 'Hors Union européenne' },
];

/** CUB-8 : le passeport n'est pas proposé. */
export const TYPES_PIECE: Choix[] = [
  { code: 'CARTE_NATIONALE_IDENTITE', libelle: "Carte nationale d'identité" },
  { code: 'TITRE_SEJOUR', libelle: 'Titre de séjour' },
];

export const PAYS_ADRESSE = ['France', 'Belgique', 'Autre pays'];

/** Champs de « Mon identité » (CUB-8), tels que saisis ; listes fermées sous forme de code. */
export interface Identite {
  civilite: string;
  nomNaissance: string;
  nomUsage: string;
  prenoms: string;
  dateNaissance: string;
  communeNaissance: string;
  paysNaissance: string;
  nationalite: string;
  voie: string;
  complement: string;
  codePostal: string;
  ville: string;
  paysAdresse: string;
  email: string;
  mobile: string;
  fixe: string;
  typePiece: string;
  numeroPiece: string;
  dateExpiration: string;
}

export type ChampIdentite = keyof Identite;
export type Erreurs = Partial<Record<ChampIdentite, string>>;

const OBLIGATOIRES: Partial<Record<ChampIdentite, string>> = {
  nomNaissance: 'Nom de naissance obligatoire',
  prenoms: 'Au moins un prénom est obligatoire',
  dateNaissance: 'Date de naissance obligatoire',
  communeNaissance: 'Commune de naissance obligatoire',
  nationalite: 'Choisissez votre nationalité',
  voie: 'Numéro et voie obligatoires',
  codePostal: 'Code postal obligatoire',
  ville: 'Ville obligatoire',
  email: 'Adresse e-mail obligatoire',
  mobile: 'Téléphone mobile obligatoire',
  numeroPiece: 'Numéro de pièce obligatoire',
  dateExpiration: "Date d'expiration obligatoire",
};

/** E-mail : un seul « @ », pas d'espace, un domaine avec au moins un point (ex. exemple.fr). */
export function emailValide(texte: string): boolean {
  const [local, domaine, ...reste] = texte.split('@');
  if (reste.length > 0 || !local || !domaine || /\s/.test(texte)) {
    return false;
  }
  const parties = domaine.split('.');
  return parties.length >= 2 && parties.every((partie) => partie.length > 0);
}
const MOBILE = /^(0|\+33\s?)[67]([\s.-]?\d{2}){4}$/;
const TELEPHONE = /^(0|\+33\s?)[1-9]([\s.-]?\d{2}){4}$/;

/** « JJ/MM/AAAA » -> date locale, ou null si le format ou la date est invalide. */
export function lireDate(texte: string): Date | null {
  const m = /^(\d{2})\/(\d{2})\/(\d{4})$/.exec(texte.trim());
  if (!m) {
    return null;
  }
  const [jour, mois, annee] = [Number(m[1]), Number(m[2]), Number(m[3])];
  const date = new Date(annee, mois - 1, jour);
  return date.getDate() === jour && date.getMonth() === mois - 1 ? date : null;
}

/** « JJ/MM/AAAA » -> « AAAA-MM-JJ » (format attendu par le backend). */
export function versIso(texte: string): string {
  const [jour, mois, annee] = texte.trim().split('/');
  return `${annee}-${mois}-${jour}`;
}

// Corrections du parcours d'ouverture (PO, 13/12/2026) : code postal par pays, bornes des dates, exception des
// cartes d'identité françaises prolongées de 5 ans. Mêmes règles côté serveur (backend : ReglesIdentite ; bouchon
// pièce : VerificationDocumentService).
export const MESSAGE_CODE_POSTAL = 'Code postal invalide';
export const MESSAGE_NAISSANCE = 'Date de naissance invalide';
export const MESSAGE_MINEURE = 'Vous devez être majeure pour ouvrir un compte';
export const MESSAGE_EXPIRATION = "Date d'expiration invalide";
export const MESSAGE_EXPIREE = "Votre pièce d'identité est expirée";
export const AGE_MAJORITE = 18;
export const AGE_MAXIMUM = 120;

/**
 * France : 5 chiffres de 01000 à 98999 ; Belgique : 4 chiffres de 1000 à 9999 ; autres pays : 3 à 10 caractères
 * (lettres, chiffres, espace ou tiret), jamais uniquement des zéros.
 */
export function codePostalValide(code: string, pays: string): boolean {
  const cp = code.trim();
  if (pays === 'France') {
    return /^\d{5}$/.test(cp) && Number(cp) >= 1000 && Number(cp) <= 98999;
  }
  if (pays === 'Belgique') {
    return /^\d{4}$/.test(cp) && Number(cp) >= 1000;
  }
  return /^[A-Za-z0-9 -]{3,10}$/.test(cp) && /[A-Za-z1-9]/.test(cp);
}

/** Date du jour à minuit, décalée de « ans » années. */
export function jourJ(aujourdhui: Date, ans = 0): Date {
  return new Date(aujourdhui.getFullYear() + ans, aujourdhui.getMonth(), aujourdhui.getDate());
}

function plusAns(date: Date, ans: number): Date {
  return new Date(date.getFullYear() + ans, date.getMonth(), date.getDate());
}

/** Dates de naissance possibles : la cliente est majeure et a 120 ans au plus. */
export function bornesNaissance(aujourdhui: Date): { min: Date; max: Date } {
  return { min: jourJ(aujourdhui, -AGE_MAXIMUM), max: jourJ(aujourdhui, -AGE_MAJORITE) };
}

export function controleNaissance(texte: string, aujourdhui: Date): string | null {
  const naissance = lireDate(texte);
  if (!naissance || naissance > jourJ(aujourdhui) || naissance < jourJ(aujourdhui, -AGE_MAXIMUM)) {
    return MESSAGE_NAISSANCE;
  }
  return naissance > jourJ(aujourdhui, -AGE_MAJORITE) ? MESSAGE_MINEURE : null;
}

/** Ce dont dépend l'exception des cartes d'identité prolongées : type de pièce, nationalité et date de naissance. */
export type ContextePiece = Pick<Identite, 'typePiece' | 'nationalite' | 'dateNaissance'>;

const PROLONGATION_DEBUT = new Date(2014, 0, 2);
const PROLONGATION_FIN = new Date(2023, 11, 31);
const DUREE_CARTE_ANS = 10;
export const PROLONGATION_ANS = 5;

/**
 * Carte nationale d'identité française délivrée à une majeure entre le 02/01/2004 et le 31/12/2013 : date imprimée
 * entre le 02/01/2014 et le 31/12/2023, et cliente majeure à la délivrance (date imprimée moins 10 ans).
 */
export function carteProlongee(imprimee: Date, piece: ContextePiece): boolean {
  const naissance = lireDate(piece.dateNaissance);
  if (piece.typePiece !== 'CARTE_NATIONALE_IDENTITE' || piece.nationalite !== 'FRANCE' || !naissance) {
    return false;
  }
  if (imprimee < PROLONGATION_DEBUT || imprimee > PROLONGATION_FIN) {
    return false;
  }
  return plusAns(naissance, AGE_MAJORITE) <= plusAns(imprimee, -DUREE_CARTE_ANS);
}

/** Dernier jour de validité de la pièce : la date imprimée, ou la date imprimée + 5 ans pour une carte prolongée. */
export function finDeValidite(imprimee: Date, piece: ContextePiece): Date {
  return carteProlongee(imprimee, piece) ? plusAns(imprimee, PROLONGATION_ANS) : imprimee;
}

/** Une pièce est valide jusqu'à son dernier jour de validité inclus. */
export function expirationAcceptee(imprimee: Date, piece: ContextePiece, aujourdhui: Date): boolean {
  return finDeValidite(imprimee, piece) >= jourJ(aujourdhui);
}

export function controleExpiration(texte: string, piece: ContextePiece, aujourdhui: Date): string | null {
  const imprimee = lireDate(texte);
  if (!imprimee) {
    return MESSAGE_EXPIRATION;
  }
  return expirationAcceptee(imprimee, piece, aujourdhui) ? null : MESSAGE_EXPIREE;
}

/** Un contrôle de format : message d'erreur, ou null si la valeur est correcte. */
type Controle = (identite: Identite, aujourdhui: Date) => string | null;

// Contrôles de format, lancés seulement sur les champs qui ne sont pas déjà en erreur
// (champ obligatoire vide).
const CONTROLES: Partial<Record<ChampIdentite, Controle>> = {
  email: (i) => (emailValide(i.email.trim()) ? null : 'Adresse e-mail mal formée'),
  mobile: (i) => (MOBILE.test(i.mobile.trim()) ? null : 'Numéro mobile mal formé'),
  fixe: (i) => (!i.fixe.trim() || TELEPHONE.test(i.fixe.trim()) ? null : 'Numéro de téléphone mal formé'),
  codePostal: (i) => (codePostalValide(i.codePostal, i.paysAdresse) ? null : MESSAGE_CODE_POSTAL),
  dateNaissance: (i, aujourdhui) => controleNaissance(i.dateNaissance, aujourdhui),
  dateExpiration: (i, aujourdhui) => controleExpiration(i.dateExpiration, i, aujourdhui),
};

/** Contrôles de CUB-8 ; aujourdhui est passé en paramètre pour les tests. */
export function validerIdentite(identite: Identite, aujourdhui = new Date()): Erreurs {
  const erreurs: Erreurs = {};
  for (const [champ, message] of Object.entries(OBLIGATOIRES) as [ChampIdentite, string][]) {
    if (!identite[champ].trim()) {
      erreurs[champ] = message;
    }
  }
  for (const [champ, controle] of Object.entries(CONTROLES) as [ChampIdentite, Controle][]) {
    const erreur = erreurs[champ] ? null : controle(identite, aujourdhui);
    if (erreur) {
      erreurs[champ] = erreur;
    }
  }
  return erreurs;
}

/** Champs contrôlés pendant la saisie, avant le clic sur « Continuer » (PO, 13/12/2026). */
export const CHAMPS_CONTROLES_EN_DIRECT: ChampIdentite[] = ['codePostal', 'dateNaissance', 'dateExpiration'];

/**
 * Contrôle en direct d'un de ces champs : rien tant que la saisie n'est pas complète (code postal vide, date de
 * moins de 10 caractères), puis le message de l'erreur éventuelle.
 */
export function erreurEnDirect(champ: ChampIdentite, identite: Identite, aujourdhui = new Date()): string | null {
  return saisieComplete(champ, identite) ? (CONTROLES[champ]?.(identite, aujourdhui) ?? null) : null;
}

/** Code postal non vide ; date de 10 caractères (JJ/MM/AAAA). */
export function saisieComplete(champ: ChampIdentite, identite: Identite): boolean {
  const valeur = identite[champ].trim();
  return champ === 'codePostal' ? valeur.length > 0 : valeur.length === 10;
}

/** Champs dont dépend le contrôle en direct de chacun de ces champs. */
export const DEPENDANCES: Record<string, ChampIdentite[]> = {
  codePostal: ['paysAdresse'],
  dateNaissance: [],
  dateExpiration: ['dateNaissance', 'typePiece', 'nationalite'],
};

// Pièce d'identité (CUB-9) : refus avant envoi, avec le motif précis.
const TYPES_ACCEPTES = new Set(['image/png', 'image/jpeg', 'image/bmp', 'image/gif', 'application/pdf']);
const EXTENSIONS_ACCEPTEES = /\.(png|jpe?g|bmp|gif|pdf)$/i;
export const TAILLE_MAX_OCTETS = 2 * 1024 * 1024;

export function tailleLisible(octets: number): string {
  return `${(octets / (1024 * 1024)).toFixed(1).replace('.', ',')} Mo`;
}

/** Motif de refus du fichier, ou null s'il peut être envoyé. */
export function refusFichier(fichier: { name: string; type: string; size: number }): string | null {
  if (!TYPES_ACCEPTES.has(fichier.type) &&!EXTENSIONS_ACCEPTEES.test(fichier.name)) {
    return 'Format non accepté : PNG, JPEG, BMP, GIF ou PDF uniquement';
  }
  if (fichier.size > TAILLE_MAX_OCTETS) {
    return `Fichier trop lourd (${tailleLisible(fichier.size)}) : 2 Mo maximum`;
  }
  return null;
}

// Questions obligatoires et consentement (CUB-12).
export interface ResidenceFiscale {
  pays: string;
  nif: string;
}

export interface Reponses {
  origineFonds: string;
  origineAutre: string;
  objetRelation: string;
  pep: string;
  residenceEtranger: string;
  residences: ResidenceFiscale[];
  consentementIdentite: boolean;
  consentementSituation: boolean;
}

export interface ErreursReponses {
  origineFonds?: string;
  objetRelation?: string;
  pep?: string;
  residenceEtranger?: string;
  residences?: { pays?: string; nif?: string }[];
  consentementIdentite?: string;
}

export function validerReponses(r: Reponses): ErreursReponses {
  const erreurs: ErreursReponses = {};
  if (!r.origineFonds) {
    erreurs.origineFonds = 'Choisissez une réponse';
  } else if (r.origineFonds === 'Autre' && !r.origineAutre.trim()) {
    erreurs.origineFonds = "Précisez l'origine des fonds";
  }
  if (!r.objetRelation) {
    erreurs.objetRelation = 'Choisissez une réponse';
  }
  if (!r.pep) {
    erreurs.pep = 'Choisissez une réponse';
  }
  if (!r.residenceEtranger) {
    erreurs.residenceEtranger = 'Choisissez une réponse';
  } else if (r.residenceEtranger === 'Oui') {
    const lignes = r.residences.map((l) => ({
      ...(l.pays.trim() ? {} : { pays: 'Indiquez chaque pays de résidence fiscale' }),
      ...(l.nif.trim() ? {} : { nif: 'Ce champ est obligatoire' }),
    }));
    if (lignes.some((l) => l.pays || l.nif)) {
      erreurs.residences = lignes;
    }
  }
  if (!r.consentementIdentite) {
    erreurs.consentementIdentite =
      "Vous devez accepter le traitement de vos données d'identité pour continuer.";
  }
  return erreurs;
}

export function sansErreur(erreurs: object): boolean {
  return Object.keys(erreurs).length === 0;
}
