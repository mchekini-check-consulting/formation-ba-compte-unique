import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, Injectable, OnInit, inject, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { STYLE_TEST, enJour, messageRefus } from './recette';

// TECH-18 : calendrier des jours non ouvrés (fermetures de la Bourse de Paris), section de /test/parametres. Utilisé
// par le batch du catalogue et la date d'exécution prévue des ordres. Absent en preprod et prod (le backend répond
// 404) : le calendrier y est complété par une migration.

export interface JourNonOuvre {
  jour: string;
  libelle: string;
}

@Injectable({ providedIn: 'root' })
export class JoursNonOuvresService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/test/calendrier`;

  lire(): Observable<JourNonOuvre[]> {
    return this.http.get<JourNonOuvre[]>(this.url);
  }

  ajouter(jour: string, libelle: string): Observable<JourNonOuvre> {
    return this.http.post<JourNonOuvre>(this.url, { jour, libelle });
  }

  retirer(jour: string): Observable<void> {
    return this.http.delete<void>(`${this.url}/${jour}`);
  }
}

@Component({
  selector: 'app-jours-non-ouvres-test',
  template: `
    <section data-test="jours-non-ouvres">
      <h2>Jours non ouvrés (TECH-18)</h2>
      <p class="aide">
        Fermetures de la Bourse de Paris, en plus des samedis et dimanches : ces jours-là, le batch du catalogue ne tourne
        pas, et un ordre passé la veille après 12 h est prévu pour le jour ouvré suivant.
      </p>
      @if (erreur()) {
        <p class="erreur" role="alert" data-test="erreur-calendrier">{{ erreur() }}</p>
      }
      @if (succes()) {
        <p class="succes" role="status" data-test="succes-calendrier">{{ succes() }}</p>
      }
      <div class="tableau">
        <table>
          <caption class="masque">Jours non ouvrés du calendrier</caption>
          <thead><tr><th scope="col">Date</th><th scope="col">Libellé</th><th scope="col"><span class="masque">Action</span></th></tr></thead>
          <tbody>
            @for (j of jours(); track j.jour) {
              <tr data-test="jour-non-ouvre">
                <td>{{ enJour(j.jour) }}</td>
                <td>{{ j.libelle }}</td>
                <td><button type="button" class="secondaire" [disabled]="envoi()" [attr.aria-label]="'Retirer le ' + enJour(j.jour)" (click)="retirer(j)">Retirer</button></td>
              </tr>
            } @empty {
              <tr><td colspan="3">Aucun jour non ouvré.</td></tr>
            }
          </tbody>
        </table>
      </div>
      <form class="ligne" (submit)="$event.preventDefault(); ajouter(date.value, libelle.value)">
        <label>Date <input #date type="date" data-test="date-non-ouvree" /></label>
        <label>Libellé <input #libelle maxlength="60" data-test="libelle-non-ouvre" /></label>
        <button type="submit" class="secondaire" [disabled]="envoi()" data-test="ajouter-jour">Ajouter</button>
      </form>
    </section>
  `,
  styles: STYLE_TEST,
})
export class JoursNonOuvresTest implements OnInit {
  private readonly service = inject(JoursNonOuvresService);
  protected readonly enJour = enJour;
  protected readonly jours = signal<JourNonOuvre[]>([]);
  protected readonly erreur = signal('');
  protected readonly succes = signal('');
  protected readonly envoi = signal(false);

  ngOnInit(): void {
    this.charger();
  }

  protected ajouter(jour: string, libelle: string): void {
    if (!jour) {
      this.succes.set('');
      this.erreur.set('Indiquez la date du jour non ouvré.');
      return;
    }
    this.appeler(this.service.ajouter(jour, libelle), `${enJour(jour)} ajouté au calendrier. Le changement est noté dans le journal.`);
  }

  protected retirer(j: JourNonOuvre): void {
    this.appeler(this.service.retirer(j.jour), `${enJour(j.jour)} retiré du calendrier. Le changement est noté dans le journal.`);
  }

  private charger(): void {
    this.service.lire().subscribe({
      next: (jours) => this.jours.set(jours),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  private appeler(appel: Observable<unknown>, texte: string): void {
    this.envoi.set(true);
    this.erreur.set('');
    this.succes.set('');
    appel.subscribe({
      next: () => {
        this.envoi.set(false);
        this.succes.set(texte);
        this.charger();
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus));
      },
    });
  }
}
