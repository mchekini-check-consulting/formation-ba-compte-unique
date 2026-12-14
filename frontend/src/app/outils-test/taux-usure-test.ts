import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, Injectable, OnInit, inject, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { STYLE_TEST, enTaux, messageRefus, nombreSaisi } from './recette';

// CU-374 : taux d'usure de test du crédit à la consommation, section de /test/parametres. Le contrôle du TAEG de
// l'offre de prêt (CU-368) utilisera le taux en vigueur. Absent en preprod et prod (le backend répond 404).

export interface TauxUsure {
  tauxPct: number;
  tauxOfficielPct: number;
  tauxDeTest: boolean;
  modifiable: boolean;
}

const INVALIDE = 'Saisissez un taux entre 0,01 et 100 %, à deux décimales au plus, par exemple 21,5.';

@Injectable({ providedIn: 'root' })
export class TauxUsureService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/test/taux-usure`;

  lire(): Observable<TauxUsure> {
    return this.http.get<TauxUsure>(this.url);
  }

  fixer(tauxPct: number): Observable<TauxUsure> {
    return this.http.put<TauxUsure>(this.url, { tauxPct });
  }

  revenirAuTauxOfficiel(): Observable<TauxUsure> {
    return this.http.post<TauxUsure>(`${this.url}/taux-officiel`, {});
  }
}

@Component({
  selector: 'app-taux-usure-test',
  template: `
    <section data-test="taux-usure">
      <h2>Crédit à la consommation : taux d’usure (CU-374)</h2>
      @if (erreur()) {
        <p class="erreur" role="alert" data-test="erreur-usure">{{ erreur() }}</p>
      }
      @if (succes()) {
        <p class="succes" role="status" data-test="succes-usure">{{ succes() }}</p>
      }
      @if (etat(); as e) {
        <p data-test="taux-en-vigueur">
          Taux en vigueur : <strong>{{ enTaux(e.tauxPct) }}</strong>,
          {{ e.tauxDeTest ? 'taux de test' : 'taux officiel' }}.
        </p>
        <p class="aide">
          Taux officiel : {{ enTaux(e.tauxOfficielPct) }} (valeur provisoire, en attendant les taux publiés par la Banque de France).
          Le contrôle du TAEG des offres de prêt utilise le taux en vigueur.
        </p>
        @if (e.modifiable) {
          <form class="ligne" (submit)="$event.preventDefault(); fixer(taux.value)">
            <label>Taux de test (%) <input #taux class="court" inputmode="decimal" data-test="taux-test" /></label>
            <button type="submit" class="secondaire" [disabled]="envoi()" data-test="fixer-usure">Appliquer</button>
            @if (e.tauxDeTest) {
              <button type="button" [disabled]="envoi()" data-test="usure-officielle" (click)="revenir()">Revenir au taux officiel</button>
            }
          </form>
        } @else {
          <p class="aide" data-test="usure-fixe">Le taux d’usure ne peut pas être modifié dans cet environnement.</p>
        }
      }
    </section>
  `,
  styles: STYLE_TEST,
})
export class TauxUsureTest implements OnInit {
  private readonly service = inject(TauxUsureService);
  protected readonly enTaux = enTaux;
  protected readonly etat = signal<TauxUsure | null>(null);
  protected readonly erreur = signal('');
  protected readonly succes = signal('');
  protected readonly envoi = signal(false);

  ngOnInit(): void {
    this.service.lire().subscribe({
      next: (e) => this.etat.set(e),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  protected fixer(saisie: string): void {
    const taux = nombreSaisi(saisie);
    if (taux === null || taux <= 0 || taux > 100) {
      this.succes.set('');
      this.erreur.set(INVALIDE);
      return;
    }
    this.appeler(this.service.fixer(taux), `Taux d’usure de test : ${enTaux(taux)}. Le changement est noté dans le journal.`);
  }

  protected revenir(): void {
    this.appeler(this.service.revenirAuTauxOfficiel(), 'Taux d’usure officiel rétabli.');
  }

  private appeler(appel: Observable<TauxUsure>, texte: string): void {
    this.envoi.set(true);
    this.erreur.set('');
    this.succes.set('');
    appel.subscribe({
      next: (e) => {
        this.envoi.set(false);
        this.etat.set(e);
        this.succes.set(texte);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus));
      },
    });
  }
}
