import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, Injectable, OnInit, computed, inject, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { STYLE_TEST, enEuros, enJour, messageRefus } from './recette';

// CU-584 : barèmes de crédit datés, section de /test/parametres. Une valeur de test s'ajoute, avec sa période, sans
// remplacer une valeur existante. Absent en preprod et prod (le backend répond 404).

export interface LigneBareme {
  type: string;
  libelle: string;
  enEuros: boolean;
  /** 3 pour les frais de notaire (0,715 %), 2 ailleurs. */
  decimales: number;
  valeur: number;
  dateDebut: string;
  dateFin: string | null;
  source: string;
  deTest: boolean;
  retiree: boolean;
  enVigueur: boolean;
}

export interface ValeurDeTest {
  type: string;
  valeur: number;
  dateDebut: string;
  dateFin: string;
}

const INCOMPLET = 'Indiquez la valeur (trois décimales au plus), la date de début et la date de fin.';

@Injectable({ providedIn: 'root' })
export class BaremesCreditService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/test/baremes-credit`;

  lire(): Observable<LigneBareme[]> {
    return this.http.get<LigneBareme[]>(this.url);
  }

  ajouter(valeur: ValeurDeTest): Observable<unknown> {
    return this.http.post(this.url, valeur);
  }

  revenir(): Observable<unknown> {
    return this.http.post(`${this.url}/valeurs-officielles`, {});
  }
}

@Component({
  selector: 'app-baremes-credit-test',
  template: `
    <section data-test="baremes-credit">
      <h2>Barèmes de crédit (CU-584)</h2>
      <p class="aide">
        Utilisés par le simulateur de prêt immobilier, selon la date métier. Une valeur de test s’applique pendant sa période,
        jusqu’à l’arrivée d’une valeur officielle plus récente. Aucune valeur n’est remplacée ni supprimée.
      </p>
      @if (erreur()) {
        <p class="erreur" role="alert" data-test="erreur-baremes">{{ erreur() }}</p>
      }
      @if (succes()) {
        <p class="succes" role="status" data-test="succes-baremes">{{ succes() }}</p>
      }
      @if (lignes().length) {
        <div class="tableau">
          <table data-test="liste-baremes">
            <thead><tr><th scope="col">Barème</th><th scope="col">Valeur</th><th scope="col">Du</th><th scope="col">Au</th><th scope="col">Source</th><th scope="col">État</th></tr></thead>
            <tbody>
              @for (l of lignes(); track $index) {
                <tr>
                  <td>{{ l.libelle }}</td>
                  <td class="droite">{{ l.enEuros ? enEuros(l.valeur) : tauxDe(l) }}</td>
                  <td>{{ enJour(l.dateDebut) }}</td>
                  <td>{{ l.dateFin ? enJour(l.dateFin) : 'Sans fin' }}</td>
                  <td>@if (l.deTest) { <span class="etiquette alerte">valeur de test</span> } @else { {{ l.source }} }</td>
                  <td>{{ l.enVigueur ? 'En vigueur' : l.retiree ? 'Retirée' : '—' }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
        <form class="ligne" (submit)="$event.preventDefault(); ajouter(type.value, valeur.value, debut.value, fin.value)">
          <label>Barème
            <select #type data-test="bareme-type">
              @for (t of types(); track t.type) { <option [value]="t.type">{{ t.libelle }}</option> }
            </select>
          </label>
          <label>Valeur de test (% ou €) <input #valeur class="court" inputmode="decimal" data-test="bareme-valeur" /></label>
          <label>Début <input #debut type="date" required data-test="bareme-debut" /></label>
          <label>Fin (obligatoire) <input #fin type="date" required data-test="bareme-fin" /></label>
          <button type="submit" class="secondaire" [disabled]="envoi()" data-test="ajouter-bareme">Ajouter la valeur de test</button>
        </form>
        @if (testActif()) {
          <p class="ligne"><button type="button" [disabled]="envoi()" data-test="baremes-officiels" (click)="revenir()">Revenir aux valeurs officielles</button></p>
        }
      }
    </section>
  `,
  styles: STYLE_TEST + 'select { max-width: 100%; } label { min-width: 0; }',
})
export class BaremesCreditTest implements OnInit {
  private readonly service = inject(BaremesCreditService);
  protected readonly tauxDe = (l: LigneBareme) => `${l.valeur.toFixed(l.decimales).replace('.', ',')} %`;
  protected readonly enEuros = enEuros;
  protected readonly enJour = enJour;
  protected readonly lignes = signal<LigneBareme[]>([]);
  protected readonly erreur = signal('');
  protected readonly succes = signal('');
  protected readonly envoi = signal(false);
  /** Chaque barème une seule fois, pour la liste de choix. */
  protected readonly types = computed(() => [...new Map(this.lignes().map((l) => [l.type, l])).values()]);
  protected readonly testActif = computed(() => this.lignes().some((l) => l.deTest && !l.retiree));

  ngOnInit(): void {
    this.charger();
  }

  protected ajouter(type: string, saisie: string, dateDebut: string, dateFin: string): void {
    // Le nombre exact de décimales dépend du barème : le serveur le contrôle.
    const texte = saisie.replace(/\s/g, '').replace(',', '.');
    const valeur = Number(texte);
    if (!/^\d{1,9}(\.\d{1,3})?$/.test(texte) || !dateDebut || !dateFin) {
      this.succes.set('');
      this.erreur.set(INCOMPLET);
      return;
    }
    this.appeler(this.service.ajouter({ type, valeur, dateDebut, dateFin }), 'Valeur de test ajoutée. Le changement est noté dans le journal.');
  }

  protected revenir(): void {
    this.appeler(this.service.revenir(), 'Valeurs officielles rétablies.');
  }

  private charger(): void {
    this.service.lire().subscribe({
      next: (l) => this.lignes.set(l),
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
