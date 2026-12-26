import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { CasDeTest } from '../identification/bouchons-identite';
import { ResultatFiscal } from '../identification/bouchons-identite';

export type StatutDemande =
  | 'EN_COURS_DE_VERIFICATION'
  | 'OUVERTURE_VALIDEE'
  | 'LIVRET_A_EXISTANT'
  // CU-296 : Livret A détenu ailleurs.
  | 'EN_ATTENTE_CERTIFICAT'
  | 'CERTIFICAT_A_VERIFIER'
  | 'ANNULEE'
  | 'RENONCEE'
  // CU-34 : convention signée, Livret A ouvert.
  | 'SIGNEE';

/** CU-34 : code de signature envoyé (null sinon), fin du blocage après 3 codes erronés, date de signature. */
export interface SignatureLivretA {
  codeEnvoyeLe: string | null;
  bloqueeJusquAu: string | null;
  signeeLe: string | null;
}

/** CU-34 : Livret A ouvert à la signature (solde en centimes). */
export interface LivretOuvert {
  numero: string;
  soldeCentimes: number;
  ouvertLe: string;
}

/** CU-34 : convention du Livret A présentée à la signature. */
export interface ConventionLivretA {
  version: string;
  texte: string;
}

/** CU-296 : « Je clôture moi-même mon ancien livret » ou « Je renonce à l'ouverture ». */
export type SuiteLivretAExistant = 'CLOTURE_PAR_CLIENTE' | 'RENONCIATION';

/** CU-296 : détail du Livret A détenu ailleurs (date AAAA-MM-JJ), communiqué seulement si le partage est autorisé. */
export interface DetailLivretA {
  etablissement: string;
  agence: string;
  dateOuverture: string;
}

/** CU-296 : dernier certificat de clôture déposé. decision null = à vérifier par un conseiller. */
export interface CertificatCloture {
  nomFichier: string;
  deposeLe: string;
  decision: 'VALIDE' | 'REFUSE' | null;
  motifRefus: string | null;
}

/** CU-296 : une demande annulée ou renoncée ne bloque plus une nouvelle demande. */
/**
 * CU-37 : « Mon Livret A », calculé par le backend : solde et sa dernière mise à jour, taux et sa date d'effet,
 * intérêts acquis depuis le 1er janvier (règle des quinzaines), montant encore versable avant le plafond.
 */
export interface MonLivretA {
  numero: string;
  soldeCentimes: number;
  soldeMisAJourLe: string;
  ouvertLe: string;
  tauxPct: number;
  tauxDateEffet: string;
  interetsAcquisCentimes: number;
  interetsDepuis: string;
  plafondCentimes: number;
  versableCentimes: number;
  plafondAtteint: boolean;
}

/** CU-41 : ce que la page affiche avant la saisie d'un virement exceptionnel. */
export interface PreparationVirement {
  compteDebite: string;
  soldeDisponibleCentimes: number;
  versableCentimes: number;
  minimumCentimes: number;
  plafondAtteint: boolean;
}

/** CU-41 : virement exceptionnel EN_ATTENTE (code envoyé) ou EFFECTUE (récapitulatif). */
export interface VirementLivretA {
  id: number;
  statut: 'EN_ATTENTE' | 'EFFECTUE' | 'ANNULE';
  compteDebite: string;
  montantCentimes: number;
  nouveauSoldeCentimes: number;
  codeEnvoyeLe: string | null;
  effectueLe: string | null;
  interetsAPartirDu: string;
  information: string;
}

/** CU-37 : erreur de lecture, aucune valeur affichée. */
export const SOLDE_INDISPONIBLE = 'Votre solde est momentanément indisponible';
/** CU-709, CU-710 : Livret A illisible ; on ne sait pas si la cliente en a un. */
export const LIVRET_A_INDISPONIBLE = 'Les informations du Livret A sont momentanément indisponibles.';

/** CU-297 : point d'entrée de l'ouverture (espace client ou site public). */
export type CanalOuverture = 'ESPACE_CLIENT' | 'SITE';

/** Dernière demande de la cliente ; CU-297 : compte courant clôturé ou non. */
export interface EtatLivretA {
  demande: DemandeLivretA | null;
  compteCloture?: boolean;
}

/** CU-297 critère 8 : message du backend quand le compte courant est clôturé. */
export const COMPTE_CLOTURE = 'Votre compte courant est clôturé : contactez votre conseiller pour ouvrir un Livret A.';

/** CU-297 : paramètre des liens « Ouvrir mon Livret A » de l'espace client (/livret-a?depuis=espace). */
export const DEPUIS_ESPACE = { depuis: 'espace' };

export function demandeTerminee(demande: DemandeLivretA): boolean {
  return demande.statut === 'ANNULEE' || demande.statut === 'RENONCEE';
}

/** Identité à transmettre à l'administration fiscale (date au format AAAA-MM-JJ). */
export interface Transmission {
  nom: string;
  prenoms: string;
  sexe: string;
  dateNaissance: string;
  lieuNaissance: string;
}

// CU-31 : demande d'ouverture de Livret A telle qu'affichée. message : texte à montrer à la cliente.
/** Statut d'une demande de Livret A, tel qu'affiché (page Livret A et synthèse de l'espace). */
export const LIBELLES_DEMANDE: Record<DemandeLivretA['statut'], string> = {
  EN_COURS_DE_VERIFICATION: 'En cours de vérification',
  OUVERTURE_VALIDEE: 'Ouverture validée',
  LIVRET_A_EXISTANT: 'Livret A existant dans un autre établissement',
  EN_ATTENTE_CERTIFICAT: 'En attente du certificat de clôture',
  CERTIFICAT_A_VERIFIER: 'Certificat à vérifier',
  ANNULEE: 'Demande annulée',
  RENONCEE: 'Demande annulée (renonciation)',
  SIGNEE: 'Livret A ouvert',
};

export interface DemandeLivretA {
  reference: string;
  statut: StatutDemande;
  message: string;
  attestationLe: string;
  partageDetailAutorise: boolean;
  choixPartageLe: string;
  interrogationLe: string | null;
  reponseFiscale: ResultatFiscal | null;
  retard: boolean;
  delai: string;
  transmission: Transmission | null;
  // CU-296 (absents des réponses antérieures : facultatifs).
  detail?: DetailLivretA | null;
  suiteChoisie?: SuiteLivretAExistant | null;
  dateLimiteCertificat?: string | null;
  certificat?: CertificatCloture | null;
  delaiVerification?: string;
  // CU-33 : versement initial choisi (en centimes) et date de saisie ; null tant qu'il n'est pas choisi.
  versementInitialCentimes?: number | null;
  versementSaisiLe?: string | null;
  // CU-34 : état de la signature et Livret A ouvert (null avant la signature).
  signature?: SignatureLivretA | null;
  livret?: LivretOuvert | null;
}

/** CU-28 : coordonnées modifiables par la cliente (complément d'adresse facultatif). */
export interface Coordonnees {
  voie: string;
  complement: string | null;
  codePostal: string;
  ville: string;
  paysAdresse: string;
  email: string;
  mobile: string;
}

/** CU-28 : identité pré-remplie depuis le dossier client (date au format AAAA-MM-JJ). */
export interface IdentiteLivretA {
  civilite: string;
  nom: string;
  prenoms: string;
  dateNaissance: string;
  coordonnees: Coordonnees;
  residenceFiscale: string;
}

export type StatutControleIdentite = 'EN_COURS' | 'VALIDE' | 'BLOQUE' | 'ATTENTE_RESPONSABLE' | 'EN_ATTENTE';
export type ResultatSanctions = 'AUCUNE_CORRESPONDANCE' | 'CORRESPONDANCE_SANCTIONS' | 'CORRESPONDANCE_PEP' | 'SANS_REPONSE';

/** CU-28 : contrôle d'identité. aControler : identité à envoyer au contrôle sanctions/PPE tant qu'il est en cours. */
export interface ControleIdentite {
  reference: string;
  statut: StatutControleIdentite;
  message: string;
  utilisable: boolean;
  aControler: { nomNaissance: string; prenoms: string; dateNaissance: string; nationalite: string; casDeTest?: CasDeTest | null } | null;
}

/** CU-29 : pièce d'identité (le passeport est accepté pour renouveler une pièce expirée). */
export type TypePiece = 'CARTE_NATIONALE_IDENTITE' | 'PASSEPORT' | 'TITRE_SEJOUR';
export type StatutPiece = 'PIECE_A_VERIFIER' | 'SELFIE_A_FAIRE' | 'VALIDE' | 'BLOQUE' | 'EN_ATTENTE';
export type ResultatDocument = 'VERIFIE' | 'A_REPRENDRE' | 'REJETE' | 'ERREUR_TECHNIQUE' | 'SANS_REPONSE';
export type ResultatSelfie = 'CORRESPONDANCE' | 'NON_CORRESPONDANCE' | 'ECHEC_VERIFICATION_PRESENCE' | 'SANS_REPONSE';

/** CU-29 : nouvelle pièce saisie par la cliente (date AAAA-MM-JJ). */
export interface NouvellePiece {
  typePiece: TypePiece;
  numeroPiece: string;
  dateExpiration: string;
}

/** CU-29 : vérification de la nouvelle pièce. aVerifier : identité à envoyer à l'analyse tant qu'elle l'attend. */
export interface VerificationPiece {
  reference: string;
  statut: StatutPiece;
  message: string;
  typePiece: TypePiece;
  dateExpiration: string;
  aVerifier: { nomNaissance: string; prenoms: string; dateNaissance: string; dateExpiration: string } | null;
}

/** CU-29 : nouvelle pièce à fournir (pièce du dossier expirée) et dernière vérification. */
export interface EtapePiece {
  requise: boolean;
  dateExpirationActuelle: string;
  verification: VerificationPiece | null;
}

/** CU-32 : objet de l'épargne. */
export type ObjetEpargne = 'PRECAUTION' | 'PROJET' | 'AUTRE';
/** CU-32 : origine des fonds ; « AUTRE » demande une précision. */
export type OrigineFonds = 'SALAIRE_REVENUS' | 'EPARGNE_EXISTANTE' | 'HERITAGE_DONATION' | 'VENTE_BIEN' | 'AUTRE';

/** CU-32 : réponses au questionnaire de cette ouverture. */
export interface Questionnaire {
  reference: string;
  objetEpargne: ObjetEpargne;
  origineFonds: OrigineFonds;
  precisionOrigine: string | null;
  reponduLe: string;
}

/** CU-32 : texte d'information (à accepter s'il ne l'a pas été dans sa version en vigueur) et questionnaire rempli. */
export interface EtapeQuestions {
  versionTexte: string;
  texte: string;
  texteAAccepter: boolean;
  questionnaire: Questionnaire | null;
}

/** CU-32 : réponses envoyées ; texteAccepte est ignoré si le texte est déjà accepté. */
export interface ReponsesQuestions {
  objetEpargne: ObjetEpargne;
  origineFonds: OrigineFonds;
  precisionOrigine: string | null;
  texteAccepte: boolean;
}

// CU-31 : routes /livret-a du backend (GET /livret-a/demande, POST /livret-a/demandes,
// POST /livret-a/demandes/{reference}/reponse-fiscale), avec le cookie de session. CU-295 critère 5 :
// POST /test/livret-a/demandes/{reference}/expiration-delai (environnement de test seulement).
@Injectable({ providedIn: 'root' })
export class LivretAService {
  private readonly http = inject(HttpClient);
  private readonly base = apiBase('backend');

  /** CU-37 : Livret A ouvert de la cliente (404 si elle n'en a pas). */
  monLivret(): Observable<MonLivretA> {
    return this.http.get<MonLivretA>(`${this.base}/livret-a/mon-livret`, { withCredentials: true });
  }

  /** CU-41 : compte courant proposé par défaut, son solde disponible, et montant encore versable. */
  preparerVirement(): Observable<PreparationVirement> {
    return this.http.get<PreparationVirement>(`${this.base}/livret-a/virements/preparation`, { withCredentials: true });
  }

  /** CU-41 : virement en attente du code envoyé par SMS. */
  demanderVirement(montant: string): Observable<VirementLivretA> {
    return this.http.post<VirementLivretA>(`${this.base}/livret-a/virements`, { montant }, { withCredentials: true });
  }

  /** CU-41 : nouveau code pour un virement en attente. */
  nouveauCodeVirement(id: number): Observable<VirementLivretA> {
    return this.http.post<VirementLivretA>(`${this.base}/livret-a/virements/${id}/code`, null, { withCredentials: true });
  }

  /** CU-41 : bon code -> virement effectué (récapitulatif). */
  confirmerVirement(id: number, code: string): Observable<VirementLivretA> {
    return this.http.post<VirementLivretA>(`${this.base}/livret-a/virements/${id}/confirmation`, { code }, { withCredentials: true });
  }

  /** CU-297 : compteCloture vrai si le compte courant est clôturé (aucune ouverture possible). */
  etat(): Observable<EtatLivretA> {
    return this.http.get<EtatLivretA>(`${this.base}/livret-a/demande`, { withCredentials: true });
  }

  /** CU-297 : canal ESPACE_CLIENT si l'ouverture a été lancée depuis l'espace ; sans canal, le backend retient SITE. */
  demander(attestation: boolean, partageDetailAutorise: boolean, canal?: CanalOuverture): Observable<DemandeLivretA> {
    return this.http.post<DemandeLivretA>(
      `${this.base}/livret-a/demandes`,
      canal ? { attestation, partageDetailAutorise, canal } : { attestation, partageDetailAutorise },
      { withCredentials: true },
    );
  }

  /** CU-296 : detail du livret existant transmis tel que reçu (le backend ne le garde que si le partage est autorisé). */
  transmettreReponse(
    reference: string,
    interrogationId: string | null,
    resultat: ResultatFiscal,
    detail: DetailLivretA | null = null,
  ): Observable<DemandeLivretA> {
    return this.http.post<DemandeLivretA>(
      `${this.base}/livret-a/demandes/${encodeURIComponent(reference)}/reponse-fiscale`,
      { interrogationId, resultat, detail },
      { withCredentials: true },
    );
  }

  /** CU-296 : choix de la cliente quand un Livret A est détenu ailleurs. */
  choisirSuite(reference: string, choix: SuiteLivretAExistant): Observable<DemandeLivretA> {
    return this.http.post<DemandeLivretA>(
      `${this.base}/livret-a/demandes/${encodeURIComponent(reference)}/suite`,
      { choix },
      { withCredentials: true },
    );
  }

  /** CU-296 : dépôt du certificat de clôture (envoi en multipart, champ « fichier »). */
  deposerCertificat(reference: string, fichier: File): Observable<DemandeLivretA> {
    const formulaire = new FormData();
    formulaire.append('fichier', fichier, fichier.name);
    return this.http.post<DemandeLivretA>(
      `${this.base}/livret-a/demandes/${encodeURIComponent(reference)}/certificats`,
      formulaire,
      { withCredentials: true },
    );
  }

  /** CU-28 : identité pré-remplie et dernier contrôle d'identité. */
  identite(): Observable<{ identite: IdentiteLivretA; controle: ControleIdentite | null }> {
    return this.http.get<{ identite: IdentiteLivretA; controle: ControleIdentite | null }>(`${this.base}/livret-a/identite`, {
      withCredentials: true,
    });
  }

  confirmerIdentite(coordonnees: Coordonnees, residenceFiscaleConfirmee: boolean): Observable<ControleIdentite> {
    return this.http.post<ControleIdentite>(
      `${this.base}/livret-a/identite`,
      { coordonnees, residenceFiscaleConfirmee },
      { withCredentials: true },
    );
  }

  transmettreControle(reference: string, resultat: ResultatSanctions, tentatives: number): Observable<ControleIdentite> {
    return this.http.post<ControleIdentite>(
      `${this.base}/livret-a/identite/${encodeURIComponent(reference)}/resultat`,
      { resultat, tentatives },
      { withCredentials: true },
    );
  }

  /** CU-28 critère 9 (environnement de test) : un responsable valide une personne politiquement exposée. */
  simulerValidationResponsable(reference: string): Observable<ControleIdentite> {
    return this.http.post<ControleIdentite>(
      `${this.base}/test/livret-a/identite/${encodeURIComponent(reference)}/validation-responsable`,
      {},
      { withCredentials: true },
    );
  }

  /** CU-33 : versement initial (« 150 » ou « 150,50 »), enregistré dans la demande ; débité à la signature. */
  choisirVersementInitial(reference: string, montant: string): Observable<DemandeLivretA> {
    return this.http.post<DemandeLivretA>(
      `${this.base}/livret-a/demandes/${encodeURIComponent(reference)}/versement-initial`,
      { montant },
      { withCredentials: true },
    );
  }

  /** CU-34 : convention du Livret A présentée à la signature (GET /livret-a/convention). */
  convention(): Observable<ConventionLivretA> {
    return this.http.get<ConventionLivretA>(`${this.base}/livret-a/convention`, { withCredentials: true });
  }

  /** CU-34 : code de signature envoyé par SMS (POST /livret-a/demandes/{reference}/code). */
  envoyerCodeSignature(reference: string): Observable<DemandeLivretA> {
    return this.http.post<DemandeLivretA>(
      `${this.base}/livret-a/demandes/${encodeURIComponent(reference)}/code`,
      {},
      { withCredentials: true },
    );
  }

  /** CU-34 : signature avec le code reçu : versement débité, Livret A ouvert (POST .../signature). */
  signer(reference: string, code: string): Observable<DemandeLivretA> {
    return this.http.post<DemandeLivretA>(
      `${this.base}/livret-a/demandes/${encodeURIComponent(reference)}/signature`,
      { code },
      { withCredentials: true },
    );
  }

  /** CU-32 : étape « Questions et données » (GET /livret-a/questions). */
  questions(): Observable<EtapeQuestions> {
    return this.http.get<EtapeQuestions>(`${this.base}/livret-a/questions`, { withCredentials: true });
  }

  /** CU-32 : réponses au questionnaire et acceptation du texte d'information (POST /livret-a/questions). */
  repondreQuestions(reponses: ReponsesQuestions): Observable<Questionnaire> {
    return this.http.post<Questionnaire>(`${this.base}/livret-a/questions`, reponses, { withCredentials: true });
  }

  /** CU-29 : pièce du dossier expirée ou non, et dernière vérification de nouvelle pièce. */
  piece(): Observable<EtapePiece> {
    return this.http.get<EtapePiece>(`${this.base}/livret-a/piece`, { withCredentials: true });
  }

  soumettrePiece(piece: NouvellePiece): Observable<VerificationPiece> {
    return this.http.post<VerificationPiece>(`${this.base}/livret-a/piece`, piece, { withCredentials: true });
  }

  transmettreDocument(reference: string, resultat: ResultatDocument, tentatives: number): Observable<VerificationPiece> {
    return this.http.post<VerificationPiece>(
      `${this.base}/livret-a/piece/${encodeURIComponent(reference)}/document`,
      { resultat, tentatives },
      { withCredentials: true },
    );
  }

  transmettreSelfie(
    reference: string,
    resultat: ResultatSelfie,
    score: number | null,
    tentatives: number,
  ): Observable<VerificationPiece> {
    return this.http.post<VerificationPiece>(
      `${this.base}/livret-a/piece/${encodeURIComponent(reference)}/selfie`,
      { resultat, score, tentatives },
      { withCredentials: true },
    );
  }

  simulerExpirationDelai(reference: string): Observable<DemandeLivretA> {
    return this.http.post<DemandeLivretA>(
      `${this.base}/test/livret-a/demandes/${encodeURIComponent(reference)}/expiration-delai`,
      {},
      { withCredentials: true },
    );
  }

  /** CU-296 (environnement de test) : un conseiller valide le certificat de clôture. */
  simulerValidationCertificat(reference: string): Observable<DemandeLivretA> {
    return this.http.post<DemandeLivretA>(
      `${this.base}/test/livret-a/demandes/${encodeURIComponent(reference)}/certificat/validation`,
      {},
      { withCredentials: true },
    );
  }

  /** CU-296 (environnement de test) : un conseiller refuse le certificat de clôture, avec un motif. */
  simulerRefusCertificat(reference: string, motif: string): Observable<DemandeLivretA> {
    return this.http.post<DemandeLivretA>(
      `${this.base}/test/livret-a/demandes/${encodeURIComponent(reference)}/certificat/refus`,
      { motif },
      { withCredentials: true },
    );
  }
}
