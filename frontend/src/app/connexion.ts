import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { apiBase } from './api';
import { SaisiesEnCours } from './session/saisies-en-cours';

export interface SessionOuverte {
  identifiant: string;
}

/** CU-17 : session en cours et secondes restantes avant sa fermeture faute d'activité. */
export interface SessionEnCours extends SessionOuverte {
  expireDansSecondes: number;
}

export interface RefusConnexion {
  message: string;
  invitation: string | null;
  /** CU-171 : pendant un blocage (429), secondes restantes avant de pouvoir réessayer. */
  reessayerDansSecondes?: number | null;
}

// Connexion à l'espace (POST /connexion), session en cours (GET /connexion/session, ne prolonge
// pas la session), action de la cliente (POST /connexion/session/activite) et déconnexion
// (POST /connexion/deconnexion, CU-17). La session est portée par un cookie que le navigateur
// envoie seul au gateway (withCredentials).
@Injectable({ providedIn: 'root' })
export class ConnexionService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/connexion`;
  private readonly saisies = inject(SaisiesEnCours);

  connecter(identifiant: string, motDePasse: string): Observable<SessionOuverte> {
    return this.http.post<SessionOuverte>(this.url, { identifiant, motDePasse }, { withCredentials: true });
  }

  session(): Observable<SessionEnCours> {
    return this.suivre(this.http.get<SessionEnCours>(`${this.url}/session`, { withCredentials: true }));
  }

  activite(): Observable<SessionEnCours> {
    return this.suivre(this.http.post<SessionEnCours>(`${this.url}/session/activite`, null, { withCredentials: true }));
  }

  deconnecter(): Observable<void> {
    return this.http.post<void>(`${this.url}/deconnexion`, null, { withCredentials: true });
  }

  /** CU-571 : la cliente connectée est connue de toutes les saisies en cours, effacées si la session est fermée. */
  private suivre(session: Observable<SessionEnCours>): Observable<SessionEnCours> {
    return session.pipe(
      tap({
        next: ({ identifiant }) => this.saisies.sessionOuverte(identifiant),
        error: (erreur: HttpErrorResponse) => {
          if (erreur.status === 401) {
            this.saisies.sessionFermee();
          }
        },
      }),
    );
  }
}
