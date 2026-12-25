import { HttpClient, HttpEvent, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, filter, map, timeout } from 'rxjs';
import { apiBase } from '../api';
import { ContratAssurance, EnsembleAssurance, ResumeAssurance } from './assurance';
import { Documents } from './documents';
import { ChoixPlan, ContenuPlan, EnsemblePlan } from './plan';
import { Ensemble, PartieSituation, Situation } from './situation';
import { Departement, TypeBien, UsageBien } from '../simulateur-immo/simulateur-immo';

// CU-600 et CU-602 : dossier de prêt immobilier. Le backend contrôle et calcule tout ; montants et adresse du bien sont dans le corps
// de la demande, jamais dans l'adresse de la page. Rien n'est gardé dans le navigateur.

export type CleEtape = 'PROJET' | 'COUT' | 'FINANCEMENT' | 'REVENUS' | 'CHARGES' | 'EPARGNE' | 'RECAPITULATIF' | 'DOCUMENTS' | 'PLAN' | 'ASSURANCE';
export const ETAPES: { cle: CleEtape; libelle: string }[] = [
  { cle: 'PROJET', libelle: 'Mon projet' },
  { cle: 'COUT', libelle: 'Coût et frais' },
  { cle: 'FINANCEMENT', libelle: 'Apport et durée' },
  { cle: 'REVENUS', libelle: 'Mes revenus' },
  { cle: 'CHARGES', libelle: 'Mes crédits et mon logement' },
  { cle: 'EPARGNE', libelle: 'Mon épargne et mon foyer' },
  { cle: 'RECAPITULATIF', libelle: 'Récapitulatif' },
  { cle: 'DOCUMENTS', libelle: 'Mes documents' },
  { cle: 'PLAN', libelle: 'Mon plan de financement' },
  { cle: 'ASSURANCE', libelle: 'Mon assurance' },
];

export type EtapeProjetImmo = 'projet' | 'cout' | 'financement';

export type NatureBien = TypeBien | 'SUR_PLAN';
export const NATURES_BIEN: { code: NatureBien; libelle: string }[] = [
  { code: 'ANCIEN', libelle: 'Bien ancien' },
  { code: 'NEUF', libelle: 'Bien neuf' },
  { code: 'SUR_PLAN', libelle: 'Bien sur plan (à construire par un promoteur)' },
  { code: 'CONSTRUCTION', libelle: 'Construction de ma maison' },
];

export type Avancement = 'JE_CHERCHE' | 'OFFRE_ACCEPTEE' | 'SIGNE';
export const AVANCEMENTS: { code: Avancement; libelle: string }[] = [
  { code: 'JE_CHERCHE', libelle: 'Je cherche un bien' },
  { code: 'OFFRE_ACCEPTEE', libelle: 'Mon offre est acceptée' },
  { code: 'SIGNE', libelle: 'La promesse de vente ou le contrat de réservation est signé' },
];

export type Dpe = 'A' | 'B' | 'C' | 'D' | 'E' | 'F' | 'G' | 'INCONNU';
export const DPES: { code: Dpe; libelle: string }[] = [
  ...(['A', 'B', 'C', 'D', 'E', 'F', 'G'] as const).map((code) => ({ code, libelle: code })),
  { code: 'INCONNU', libelle: 'Je ne sais pas' },
];

export type OrigineApport = 'EPARGNE' | 'DONATION' | 'VENTE' | 'AUTRE';
export const ORIGINES_APPORT: { code: OrigineApport; libelle: string }[] = [
  { code: 'EPARGNE', libelle: 'Mon épargne' },
  { code: 'DONATION', libelle: 'Une donation' },
  { code: 'VENTE', libelle: 'La vente d’un bien' },
  { code: 'AUTRE', libelle: 'Autre' },
];

export interface Bien {
  avancement: Avancement | null;
  natureBien: NatureBien | null;
  usage: UsageBien | null;
  departement: string | null;
  commune: string | null;
  surface: number | null;
  dpe: Dpe | null;
  loyerPrevu: number | null;
  /** AAAA-MM-JJ. */
  dateLimite: string | null;
}

/** fraisNotaire vide à l'envoi : estimés par le serveur avec les taux du jour. */
export interface Cout {
  prix: number | null;
  travaux: number | null;
  fraisAgence: number | null;
  fraisNotaire: number | null;
  proprietaireRecent: boolean | null;
}

export interface Dossier {
  id: number;
  version: number;
  statut: string;
  etape: CleEtape;
  /** Étapes à remplir ou à corriger. */
  aCompleter: CleEtape[];
  modifieLe: string;
  effaceLe: string;
  /** Dossier commencé avec une simulation de cette date. */
  simuleeLe: string | null;
  fraisACompleter: boolean;
  bien: Bien;
  cout: Cout;
  fraisNotaireOrigine: 'ESTIMES' | 'SAISIS' | null;
  coutTotal: number | null;
  apport: number | null;
  origines: OrigineApport[];
  dureeAns: number | null;
  montant: number | null;
  messageDateLimite: string | null;
  messageUsure: string | null;
  /** Compte courant non ouvert : lecture et suppression seulement. */
  compteRequis: string | null;
  /** Vide si les réponses actuelles ne sont pas confirmées. */
  confirmeLe: string | null;
  confirmationARefaire: boolean;
  /** Dernier dossier : ce que devient la situation déclarée. */
  messageSuppression: string | null;
  /** CU-605 : début décalé choisi dans le plan et possible pour ce projet, 0 sinon. */
  decalageMois: number;
  /** CU-606 : montants de l'étape 9, vides avant la première confirmation. */
  plan: ContenuPlan | null;
  assurance: ResumeAssurance;
}

export interface ResumeDossier {
  id: number;
  natureBien: NatureBien | null;
  commune: string | null;
  prix: number | null;
  modifieLe: string;
  effaceLe: string;
  dateLimite: string | null;
}

export interface AccueilDossiers {
  dossiers: ResumeDossier[];
  /** Date de la dernière simulation enregistrée ; vide sans aucune. */
  simuleeLe: string | null;
  compteRequis: string | null;
  departements: Departement[];
}

/** Libellé d'une réponse, ou « Non renseigné ». */
export function libelle<T extends string>(liste: { code: T; libelle: string }[], code: T | null): string {
  return liste.find((e) => e.code === code)?.libelle ?? 'Non renseigné';
}

/** Montant enregistré -> texte du champ : 1500.5 -> « 1500,5 ». */
export const texteMontant = (n: number | null | undefined): string => (n === null || n === undefined ? '' : String(n).replace('.', ','));

@Injectable({ providedIn: 'root' })
// CU-417 : withCredentials pour envoyer le cookie de session au gateway (autre adresse que l’écran).
export class DossierImmoService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/dossiers-credit-immo`;

  accueil(): Observable<AccueilDossiers> {
    return this.http.get<AccueilDossiers>(this.url, { withCredentials: true });
  }

  commencer(depuisSimulation: boolean, autreProjet: boolean): Observable<Dossier> {
    return this.http.post<Dossier>(this.url, { depuisSimulation, autreProjet }, { withCredentials: true });
  }

  lire(id: number): Observable<Dossier> {
    return this.http.get<Dossier>(`${this.url}/${id}`, { withCredentials: true });
  }

  /** version lue par l'écran : une version plus récente enregistrée ailleurs est refusée (412). */
  enregistrer(id: number, etape: EtapeProjetImmo, saisie: object): Observable<Dossier> {
    return this.http.put<Dossier>(`${this.url}/${id}/${etape}`, saisie, { withCredentials: true });
  }

  /** Situation de la cliente vue depuis ce dossier, avec le taux d'effort du projet. */
  situation(id: number): Observable<Situation> {
    return this.http.get<Situation>(`${this.url}/${id}/situation`, { withCredentials: true });
  }

  declarer(id: number, partie: PartieSituation, saisie: object): Observable<Ensemble> {
    return this.http.put<Ensemble>(`${this.url}/${id}/situation/${partie}`, saisie, { withCredentials: true });
  }

  confirmer(id: number, version: number, versionSituation: number, exact: boolean): Observable<Ensemble> {
    return this.http.post<Ensemble>(`${this.url}/${id}/confirmation`, { version, versionSituation, exact }, { withCredentials: true });
  }

  /** CU-604 : justificatifs du dossier. */
  documents(id: number): Observable<Documents> {
    return this.http.get<Documents>(`${this.url}/${id}/documents`, { withCredentials: true });
  }

  /** Avancement compris ; sans nouvelle de l'envoi pendant 60 secondes, il est abandonné. */
  deposer(id: number, document: string, fichier: File): Observable<HttpEvent<Documents>> {
    const formulaire = new FormData();
    formulaire.append('document', document);
    formulaire.append('fichier', fichier);
    return this.http
      .post<Documents>(`${this.url}/${id}/documents`, formulaire, { withCredentials: true, observe: 'events', reportUploadProgress: true })
      .pipe(timeout({ each: 60_000 }));
  }

  declarerAutresBanques(id: number, aucun: boolean): Observable<Documents> {
    return this.http.put<Documents>(`${this.url}/${id}/documents/autres-banques`, { aucun }, { withCredentials: true });
  }

  telechargerFichier(id: number, fichier: number): Observable<Blob> {
    return this.http.get(`${this.url}/${id}/documents/fichiers/${fichier}`, { withCredentials: true, responseType: 'blob' });
  }

  supprimerFichier(id: number, fichier: number): Observable<Documents> {
    return this.http.delete<Documents>(`${this.url}/${id}/documents/fichiers/${fichier}`, { withCredentials: true });
  }

  /** CU-605 : plan de financement, avec le dossier à jour. */
  plan(id: number): Observable<EnsemblePlan> {
    return this.http.get<EnsemblePlan>(`${this.url}/${id}/plan`, { withCredentials: true });
  }

  choisirPlan(id: number, version: number, choix: ChoixPlan): Observable<EnsemblePlan> {
    return this.http.put<EnsemblePlan>(`${this.url}/${id}/plan`, { version, ...choix }, { withCredentials: true });
  }

  /** Les montants affichés sont renvoyés : si les taux ont changé depuis, le serveur refuse. */
  validerPlan(id: number, version: number, { mensualite, coutTotal, taegPct }: ContenuPlan): Observable<EnsemblePlan> {
    return this.http.post<EnsemblePlan>(`${this.url}/${id}/plan/validation`, { version, mensualite, coutTotal, taegPct }, { withCredentials: true });
  }

  /** CU-606 : assurance du prêt, avec le dossier à jour. */
  assurance(id: number): Observable<EnsembleAssurance> {
    return this.http.get<EnsembleAssurance>(`${this.url}/${id}/assurance`, { withCredentials: true });
  }

  /** parts : part assurée, en %, par prêt immobilier en cours. effacerContrat : la cliente a répondu à la question. */
  choisirAssuranceBanque(id: number, version: number, parts: Record<string, number>, effacerContrat: boolean): Observable<EnsembleAssurance> {
    return this.http.post<EnsembleAssurance>(`${this.url}/${id}/assurance/banque`, { version, parts, effacerContrat }, { withCredentials: true });
  }

  /** Même envoi qu'un justificatif : abandonné après 60 secondes sans nouvelle. */
  envoyerContratAssurance(id: number, version: number, { fichier, ...saisie }: ContratAssurance, effacerContrat: boolean): Observable<EnsembleAssurance> {
    const formulaire = new FormData();
    for (const [champ, valeur] of Object.entries({ version, ...saisie, effacerContrat })) {
      if (valeur !== null) {
        formulaire.append(champ, String(valeur));
      }
    }
    if (fichier) {
      formulaire.append('fichier', fichier);
    }
    return this.http
      .post<EnsembleAssurance>(`${this.url}/${id}/assurance/autre`, formulaire, { withCredentials: true, observe: 'events', reportUploadProgress: true })
      .pipe(timeout({ each: 60_000 }), filter((e) => e instanceof HttpResponse), map((e) => e.body!));
  }

  /** Les montants affichés sont renvoyés, comme pour le plan. */
  confirmerAssurance(id: number, version: number, numero: number, { mensualite, coutTotal, taegPct }: ContenuPlan, effacerContrat: boolean): Observable<EnsembleAssurance> {
    return this.http.post<EnsembleAssurance>(`${this.url}/${id}/assurance/confirmation`, { version, numero, mensualite, coutTotal, taegPct, effacerContrat }, { withCredentials: true });
  }

  supprimer(id: number): Observable<void> {
    return this.http.delete<void>(`${this.url}/${id}`, { withCredentials: true });
  }
}
