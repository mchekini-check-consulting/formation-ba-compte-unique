import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, Injectable, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { apiBase } from '../api';
import { STYLE_TEST } from './recette';

// CU-545 (PER-26), plan validé par le PO le 11/12/2026 : outils de recette de l'import de l'avis d'imposition (local,
// dev et qualif ; routes absentes en preprod et prod). Barème de l'impôt par année de revenus sur /test/parametres
// (modifier une année, en ajouter une) ; avis d'imposition FICTIFS à télécharger sur /test/avis-fictifs.

export interface TrancheTest {
  debutEuros: number;
  taux: number;
}

export interface BaremeAnnee {
  anneeRevenus: number;
  tranches: TrancheTest[];
}

export interface AvisFictif {
  fichier: string;
  libelle: string;
  attendu: string;
}

export const TAUX_BAREME = [0, 11, 30, 41, 45];
const ECHEC = 'Le barème n’a pas pu être enregistré.';

@Injectable({ providedIn: 'root' })
export class FiscaliteTestService {
  private readonly http = inject(HttpClient);
  private readonly url = `${apiBase('backend')}/test/fiscalite`;

  baremes(): Observable<BaremeAnnee[]> {
    return this.http.get<BaremeAnnee[]>(`${this.url}/bareme`);
  }

  enregistrer(anneeRevenus: number, tranches: TrancheTest[]): Observable<BaremeAnnee> {
    return this.http.put<BaremeAnnee>(`${this.url}/bareme/${anneeRevenus}`, tranches);
  }

  avisFictifs(): Observable<AvisFictif[]> {
    return this.http.get<AvisFictif[]>(`${this.url}/avis-fictifs`);
  }

  /** Adresse de téléchargement d'un avis fictif (servi par le backend, jamais par un site externe). */
  lien(fichier: string): string {
    return `${this.url}/avis-fictifs/${fichier}`;
  }
}

/** Tranches d'une année en cours de modification : début (euros) et taux, en texte tant qu'elles sont saisies. */
interface Brouillon {
  anneeRevenus: number;
  tranches: { debut: string; taux: number }[];
}

function brouillon(b: BaremeAnnee): Brouillon {
  return { anneeRevenus: b.anneeRevenus, tranches: b.tranches.map((t) => ({ debut: String(t.debutEuros), taux: t.taux })) };
}

/** Nouvelle année : les 5 taux du barème, débuts à saisir (la première tranche commence à 0 €). */
export function nouvelleAnnee(anneeRevenus: number): Brouillon {
  return { anneeRevenus, tranches: TAUX_BAREME.map((taux, i) => ({ debut: i === 0 ? '0' : '', taux })) };
}

@Component({
  selector: 'app-bareme-test',
  template: `
    <h2>Barème de l'impôt par année de revenus (CU-545)</h2>
    <p class="aide">
      Tranches par part : chaque taux s’applique à partir du début indiqué (quotient familial en euros). La TMI proposée
      à l’import d’un avis utilise le barème de l’année de ses revenus ; une année absente laisse la TMI à saisir.
    </p>
    @if (erreur()) {
      <p class="erreur" role="alert" data-test="erreur-bareme">{{ erreur() }}</p>
    }
    @if (succes()) {
      <p class="succes" role="status" data-test="succes-bareme">{{ succes() }}</p>
    }
    @for (b of brouillons(); track b.anneeRevenus; let i = $index) {
      <div class="tableau">
        <table [attr.data-test]="'bareme-' + b.anneeRevenus">
          <caption class="masque">Barème des revenus {{ b.anneeRevenus }}</caption>
          <thead><tr><th scope="col">Revenus {{ b.anneeRevenus }}</th><th scope="col">À partir de (€)</th><th scope="col">Taux</th></tr></thead>
          <tbody>
            @for (t of b.tranches; track $index; let j = $index) {
              <tr>
                <td>Tranche {{ j + 1 }}</td>
                <td><input class="court" inputmode="numeric" [value]="t.debut" (input)="t.debut = valeur($event)"
                  [attr.data-test]="'debut-' + b.anneeRevenus + '-' + j" [attr.aria-label]="'Début de la tranche ' + (j + 1) + ', revenus ' + b.anneeRevenus" /></td>
                <td>{{ t.taux }} %</td>
              </tr>
            }
          </tbody>
        </table>
      </div>
      <p class="ligne"><button type="button" class="secondaire" [disabled]="envoi()" [attr.data-test]="'enregistrer-bareme-' + b.anneeRevenus"
        (click)="enregistrer(i)">Enregistrer le barème {{ b.anneeRevenus }}</button></p>
    }
    <form class="ligne" (submit)="$event.preventDefault(); ajouter(annee.value); annee.value = ''">
      <label>Ajouter une année de revenus <input #annee class="court" inputmode="numeric" data-test="nouvelle-annee" /></label>
      <button type="submit" class="secondaire" data-test="ajouter-annee">Ajouter</button>
    </form>
  `,
  styles: STYLE_TEST,
})
export class BaremeTest implements OnInit {
  private readonly service = inject(FiscaliteTestService);

  protected readonly brouillons = signal<Brouillon[]>([]);
  protected readonly erreur = signal('');
  protected readonly succes = signal('');
  protected readonly envoi = signal(false);

  ngOnInit(): void {
    this.service.baremes().subscribe({
      next: (b) => this.brouillons.set(b.map(brouillon)),
      error: () => this.erreur.set('Le barème n’a pas pu être chargé.'),
    });
  }

  protected ajouter(saisie: string): void {
    const annee = Number(saisie);
    this.succes.set('');
    if (!Number.isInteger(annee) || annee < 2000 || annee > 2100) {
      this.erreur.set('Saisissez une année de revenus (ex. 2026).');
      return;
    }
    if (this.brouillons().some((b) => b.anneeRevenus === annee)) {
      this.erreur.set(`Le barème des revenus ${annee} existe déjà : modifiez-le.`);
      return;
    }
    this.erreur.set('');
    this.brouillons.update((b) => [nouvelleAnnee(annee), ...b]);
  }

  protected enregistrer(index: number): void {
    const b = this.brouillons()[index];
    const tranches = b.tranches.map((t) => ({ debutEuros: Number(t.debut.replace(/\s/g, '')), taux: t.taux }));
    if (b.tranches.some((t) => t.debut.trim() === '') || tranches.some((t) => !Number.isInteger(t.debutEuros))) {
      this.erreur.set('Chaque tranche a un début en euros entiers.');
      this.succes.set('');
      return;
    }
    this.envoi.set(true);
    this.service.enregistrer(b.anneeRevenus, tranches).subscribe({
      next: () => {
        this.envoi.set(false);
        this.erreur.set('');
        this.succes.set(`Barème des revenus ${b.anneeRevenus} enregistré.`);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.succes.set('');
        this.erreur.set(refus.error?.message ?? ECHEC);
      },
    });
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }
}

@Component({
  selector: 'app-avis-fictifs-test',
  imports: [RouterLink],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Avis d'imposition fictifs (CU-545)</h1>
      <p class="aide">
        Documents de test marqués « SPÉCIMEN – FICTIF » : identités, adresses et numéros inventés, aucune vraie donnée fiscale.
        Téléchargez-les, puis déposez-les dans « Ma situation fiscale » (bouton « Importer mon avis d'imposition (PDF) »).
      </p>
      @if (erreur()) {
        <p class="erreur" role="alert" data-test="erreur-avis">{{ erreur() }}</p>
      }
      <div class="tableau">
        <table data-test="avis-fictifs">
          <thead><tr><th scope="col">Avis</th><th scope="col">Résultat attendu</th><th scope="col">Fichier</th></tr></thead>
          <tbody>
            @for (a of avis(); track a.fichier) {
              <tr>
                <td>{{ a.libelle }}</td>
                <td>{{ a.attendu }}</td>
                <td><a [href]="lien(a.fichier)" download [attr.data-test]="a.fichier">Télécharger</a></td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    </main>
  `,
  styles: STYLE_TEST,
})
export class AvisFictifsTest implements OnInit {
  private readonly service = inject(FiscaliteTestService);

  protected readonly avis = signal<AvisFictif[]>([]);
  protected readonly erreur = signal('');

  ngOnInit(): void {
    this.service.avisFictifs().subscribe({
      next: (a) => this.avis.set(a),
      error: () => this.erreur.set('La liste des avis fictifs n’a pas pu être chargée.'),
    });
  }

  protected lien(fichier: string): string {
    return this.service.lien(fichier);
  }
}
