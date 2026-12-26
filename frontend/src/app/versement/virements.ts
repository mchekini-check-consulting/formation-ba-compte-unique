import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';

// CU-147 (US-21) : montant en euros tel que saisi (« 12,50 ») : le backend contrôle les décimales.
export interface DemandeVirement {
  beneficiaireId: number;
  montant: string;
  libelle: string;
}

// Critère 9 : récapitulatif affiché avant la saisie du code SMS (IBAN masqué).
export interface Recapitulatif {
  virementId: number;
  beneficiaire: string;
  nomBeneficiaire: string;
  ibanMasque: string;
  montantCentimes: number;
  libelle: string;
  message: string;
}

/** CU-707 : seuil atteint, l'accord du conseiller est nécessaire. messageDepot : aucune demande possible pour le moment. */
export interface SeuilAtteint {
  message: string;
  termine: boolean;
  seuil: 'JOUR' | 'SEMAINE' | 'MOIS';
  totalCentimes: number;
  seuilCentimes: number;
  depotPossible: boolean;
  messageDepot: string | null;
  environnementTest: boolean;
}

export type StatutDemande = 'BLOQUE' | 'AUTORISE' | 'REFUSE' | 'ANNULE' | 'EXECUTE';

/** CU-707 : gros virement soumis au conseiller, IBAN masqué. */
export interface DemandeConseiller {
  id: number;
  statut: StatutDemande;
  nomBeneficiaire: string;
  ibanMasque: string;
  montantCentimes: number;
  libelle: string;
  motif: string;
  creeLe: string;
  echeance: string;
  motifDecision: string | null;
  codesBloquesJusquAu: string | null;
  justificatif: boolean;
}

/** Télécharge le fichier reçu ; son nom d'origine, chiffré, n'est pas repris. */
export function telechargerJustificatif(demandeId: number, contenu: Blob): void {
  const adresse = URL.createObjectURL(contenu);
  const lien = document.createElement('a');
  lien.href = adresse;
  lien.download = `justificatif-demande-${demandeId}.${{ 'image/png': 'png', 'image/jpeg': 'jpg' }[contenu.type] ?? 'pdf'}`;
  lien.click();
  setTimeout(() => URL.revokeObjectURL(adresse));
}

export interface Execution {
  message: string;
  soldeCentimes: number;
}

// CU-147 : virement vers un bénéficiaire (POST /virements, POST /virements/{id}/signature), avec le cookie de
// session. Bouchon de test (dev, qualif, local) : refus simulé de la banque destinataire (critère 14).
@Injectable({ providedIn: 'root' })
export class VirementsService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/virements`;
  private readonly urlTest = `${apiBase('backend')}/test/virements`;

  preparer(demande: DemandeVirement): Observable<Recapitulatif> {
    return this.http.post<Recapitulatif>(this.url, demande, { withCredentials: true });
  }

  signer(virementId: number, code: string): Observable<Execution> {
    return this.http.post<Execution>(`${this.url}/${virementId}/signature`, { code }, { withCredentials: true });
  }

  demandes(): Observable<DemandeConseiller[]> {
    return this.http.get<DemandeConseiller[]>(`${this.url}/demandes`, { withCredentials: true });
  }

  /** cle : la même pour chaque nouvel essai, une seule demande est alors créée. */
  demander(demande: DemandeVirement, motif: string, fichier: File, cle: string): Observable<DemandeConseiller> {
    const corps = new FormData();
    corps.set('cle', cle);
    corps.set('beneficiaireId', String(demande.beneficiaireId));
    corps.set('montant', demande.montant);
    corps.set('libelle', demande.libelle);
    corps.set('motif', motif);
    corps.set('fichier', fichier);
    return this.http.post<DemandeConseiller>(`${this.url}/demandes`, corps, { withCredentials: true });
  }

  annulerDemande(demande: DemandeConseiller): Observable<DemandeConseiller> {
    return this.http.post<DemandeConseiller>(`${this.url}/demandes/${demande.id}/annulation`, { statut: demande.statut }, { withCredentials: true });
  }

  /** Virement autorisé : code SMS, puis signature habituelle. */
  codeDemande(id: number): Observable<Recapitulatif> {
    return this.http.post<Recapitulatif>(`${this.url}/demandes/${id}/code`, null, { withCredentials: true });
  }

  justificatif(id: number): Observable<Blob> {
    return this.http.get(`${this.url}/demandes/${id}/justificatif`, { withCredentials: true, responseType: 'blob' });
  }

  simulerRefus(virementId: number, motif: string): Observable<Execution> {
    return this.http.post<Execution>(`${this.urlTest}/${virementId}/refus`, { motif });
  }
}
