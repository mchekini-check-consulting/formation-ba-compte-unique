import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, Injectable, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { STYLE_TEST, leDate, messageRefus } from './recette';

/** Dossier d'ouverture bloqué à la vérification de présence : sa référence (aléatoire) et sa date de début. */
export interface DossierEnAttente {
  reference: string;
  commenceLe: string | null;
}

// Appels au serveur principal : GET /test/presence et POST /test/presence/{reference}/passer (absents en preprod et prod).
@Injectable({ providedIn: 'root' })
export class PresenceTestService {
  private readonly http = inject(HttpClient);
  private readonly base = `${apiBase('backend')}/test/presence`;

  enAttente(): Observable<DossierEnAttente[]> {
    return this.http.get<DossierEnAttente[]>(this.base);
  }

  passer(reference: string): Observable<unknown> {
    return this.http.post(`${this.base}/${encodeURIComponent(reference)}/passer`, {});
  }
}

// Outils de recette (PO, 13/12/2026), rubrique « Ouverture de compte » : « Passer la vérification de présence » quand le
// poste n'a pas de caméra. Rien ne change sur l'écran de la cliente : son onglet passe seul à l'étape suivante.
// Aucune donnée personnelle : la référence du dossier et sa date de début.
@Component({
  selector: 'app-presence-test',
  imports: [RouterLink],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Passer la vérification de présence</h1>
      <p class="aide">
        Dossiers d'ouverture de compte arrêtés à l'étape « Vérification de présence » (selfie). « Passer » valide l'étape
        comme si le selfie était conforme (bouchon selfie, résultat « Selfie conforme »). Dans l'onglet de la cliente, le
        parcours passe tout seul à l'étape suivante en quelques secondes. L'action est inscrite au
        <a routerLink="/test/journal">journal des modifications</a>.
      </p>
      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      <p><button type="button" class="secondaire" data-test="actualiser" [disabled]="envoi()" (click)="charger()">Actualiser la liste</button></p>
      @if (dossiers(); as liste) {
        @if (liste.length === 0) {
          <p class="aide" data-test="aucun">Aucun dossier en attente de la vérification de présence.</p>
        } @else {
          <div class="tableau">
            <table data-test="dossiers">
              <caption class="masque">Dossiers bloqués à la vérification de présence</caption>
              <thead><tr><th scope="col">Référence du dossier</th><th scope="col">Commencé le</th><th scope="col"><span class="masque">Action</span></th></tr></thead>
              <tbody>
                @for (d of liste; track d.reference) {
                  <tr>
                    <td><code>{{ d.reference }}</code></td>
                    <td>{{ date(d.commenceLe) }}</td>
                    <td><button type="button" data-test="passer" [disabled]="envoi()" [attr.aria-label]="'Passer la vérification de présence du dossier ' + d.reference" (click)="passer(d)">Passer</button></td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      }
    </main>
  `,
  styles: STYLE_TEST,
})
export class PresenceTest {
  private readonly service = inject(PresenceTestService);
  protected readonly date = leDate;
  protected readonly dossiers = signal<DossierEnAttente[] | null>(null);
  protected readonly message = signal('');
  protected readonly erreur = signal('');
  protected readonly envoi = signal(false);

  constructor() {
    this.charger();
  }

  /** Relit la liste ; après un refus, le message du refus reste affiché. */
  protected charger(garderLErreur = false): void {
    if (!garderLErreur) {
      this.erreur.set('');
    }
    this.service.enAttente().subscribe({
      next: (liste) => this.dossiers.set(liste),
      error: (refus: HttpErrorResponse) => {
        this.dossiers.set(null);
        this.erreur.set(messageRefus(refus));
      },
    });
  }

  protected passer(dossier: DossierEnAttente): void {
    this.envoi.set(true);
    this.erreur.set('');
    this.message.set('');
    this.service.passer(dossier.reference).subscribe({
      next: () => {
        this.envoi.set(false);
        this.message.set(`Vérification de présence passée pour le dossier ${dossier.reference}.`);
        this.charger();
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus, 'La vérification de présence n’a pas pu être passée.'));
        this.charger(true);
      },
    });
  }
}
