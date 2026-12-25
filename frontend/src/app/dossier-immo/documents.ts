// CU-604 : justificatifs du dossier. La liste, les états et ce que la cliente peut faire viennent du serveur.

export type EtatDocument = 'A_DEPOSER' | 'RECU' | 'ACCEPTE' | 'A_REMPLACER' | 'PLUS_TARD' | 'PLUS_DEMANDE';
export const ETATS: Record<EtatDocument, string> = {
  A_DEPOSER: 'À déposer',
  RECU: 'Reçu',
  ACCEPTE: 'Accepté',
  A_REMPLACER: 'À remplacer',
  PLUS_TARD: 'À déposer plus tard',
  PLUS_DEMANDE: 'N’est plus demandé',
};

export interface FichierDepose {
  id: number;
  /** Vide si le nom ne peut plus être lu. */
  nom: string | null;
  format: 'PDF' | 'PNG' | 'JPEG';
  taille: number;
  deposeLe: string;
}

export interface DocumentDemande {
  /** À renvoyer pour déposer. */
  cle: string;
  titre: string;
  aFournir: string;
  /** Vide pour un document qui n'est plus demandé. */
  utilite: string | null;
  etat: EtatDocument;
  raison: string | null;
  le: string | null;
  depot: boolean;
  suppression: boolean;
  fichiers: FichierDepose[];
}

export interface Documents {
  recus: number;
  obligatoires: number;
  complet: boolean;
  /** Raison si aucun dépôt n'est possible. */
  messageDepot: string | null;
  environnementTest: boolean;
  aucunCompteAilleurs: boolean;
  choixComptesPossible: boolean;
  documents: DocumentDemande[];
}

export const TAILLE_MAX = 10 * 1024 * 1024;

/** 1 536 000 octets -> « 1,5 Mo ». */
export const tailleLisible = (octets: number): string =>
  octets < 1024 * 1024 ? `${Math.max(1, Math.round(octets / 1024))} Ko` : `${(octets / 1024 / 1024).toLocaleString('fr-FR', { maximumFractionDigits: 1 })} Mo`;
