import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { BaremesCreditTest } from './baremes-credit-test';
import { BaremeTest } from './fiscalite-test';
import { TauxCreditTest } from './taux-credit-test';
import { JoursNonOuvresTest } from './jours-non-ouvres-test';
import { TauxUsureTest } from './taux-usure-test';
import { SECTIONS_PER, SimulateurAvTest } from './simulateur-av-test';
import {
  ConditionsTarifaires, LigneGrille, PRODUITS_TEST, PROFILS_TEST, ParametresTest, ProduitTest, QuotaTest, RecetteService, STYLE_TEST, TYPES_FRAIS, TauxProduit,
  enJour, enPourcent, enTaux, messageRefus, nombreSaisi,
} from './recette';

const INVALIDE = 'Saisissez un pourcentage entre 0 et 100, par exemple 25 ou 12,5.';

/** CU-544 : part du fonds en euros par défaut, à la suite des autres valeurs par défaut. */
const defautFonds = (valeur: number | null) => (valeur === null ? '' : `, fonds en euros ${enPourcent(valeur)}`);

// CU-467 : page /test/parametres (local, dev et qualif). Grille PER par horizon et quotas de non coté de l'assurance vie :
// les mêmes paramètres que l'application, appliqués aux allocations suivantes sans redéploiement.
@Component({
  selector: 'app-parametres-test',
  imports: [RouterLink, BaremesCreditTest, BaremeTest, TauxCreditTest, TauxUsureTest, JoursNonOuvresTest, SimulateurAvTest],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Paramètres de la gestion pilotée</h1>
      <p class="aide">
        Une modification s’applique tout de suite à toutes les allocations suivantes de cet environnement, et elle est
        enregistrée dans le <a routerLink="/test/journal">journal</a>.
      </p>
      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (donnees(); as d) {
        <h2>PER : grille par horizon</h2>
        <div class="tableau">
          <table data-test="grille">
            <thead>
              <tr>
                <th scope="col">Profil</th><th scope="col">Années avant la retraite</th>
                <th scope="col">Part minimale à faible risque (%)</th><th scope="col">Part minimale de non coté (%)</th><th scope="col">Fonds en euros (%)</th>
                <th scope="col">Valeurs par défaut</th><th scope="col"><span class="masque">Action</span></th>
              </tr>
            </thead>
            <tbody>
              @for (l of d.grille; track l.id) {
                <tr>
                  <td>{{ profils[l.profil] }}</td>
                  <td>{{ l.anneesMin }} ans et plus</td>
                  <td><input #faible class="court" inputmode="decimal" [value]="l.partMinFaibleRisquePct" [attr.aria-label]="'Faible risque, ' + profils[l.profil] + ', ' + l.anneesMin + ' ans'" /></td>
                  <td><input #nonCote class="court" inputmode="decimal" [value]="l.partMinNonCotePct" [attr.aria-label]="'Non coté, ' + profils[l.profil] + ', ' + l.anneesMin + ' ans'" /></td>
                  <td><input #fondsGrille class="court" inputmode="decimal" [value]="l.partFondsEurosPct" [attr.aria-label]="'Fonds en euros, ' + profils[l.profil] + ', ' + l.anneesMin + ' ans'" /></td>
                  <td>{{ defautGrille(l) }}</td>
                  <td><button type="button" class="secondaire" [disabled]="envoi()" (click)="grille(l, faible.value, nonCote.value, fondsGrille.value)">Enregistrer</button></td>
                </tr>
              }
            </tbody>
          </table>
        </div>
        <h2>Assurance vie : quota minimal de non coté</h2>
        <div class="tableau">
          <table data-test="quotas">
            <thead><tr><th scope="col">Profil</th><th scope="col">Quota de non coté (%)</th><th scope="col">Fonds en euros (%)</th><th scope="col">Valeurs par défaut</th><th scope="col"><span class="masque">Action</span></th></tr></thead>
            <tbody>
              @for (q of d.quotas; track q.profil) {
                <tr>
                  <td>{{ profils[q.profil] }}</td>
                  <td><input #quota class="court" inputmode="decimal" [value]="q.partMinNonCotePct" [attr.aria-label]="'Quota, ' + profils[q.profil]" /></td>
                  <td><input #fondsQuota class="court" inputmode="decimal" [value]="q.partFondsEurosPct" [attr.aria-label]="'Fonds en euros, ' + profils[q.profil]" /></td>
                  <td>{{ defautQuota(q) }}</td>
                  <td><button type="button" class="secondaire" [disabled]="envoi()" (click)="modifierQuota(q, quota.value, fondsQuota.value)">Enregistrer</button></td>
                </tr>
              }
            </tbody>
          </table>
        </div>
        @if (d.gestionLibre; as g) {
          <h2>Gestion libre : minimum par support</h2>
          <p class="aide">Montant minimum de chaque ligne d’une répartition (GL-01) ; s’applique aux répartitions suivantes.</p>
          <p class="ligne" data-test="minimum-par-support">
            <input #minimum class="court" inputmode="decimal" [value]="g.minimumParSupport" aria-label="Minimum par support, en euros" /> €
            <span>(valeur par défaut : {{ g.defautMinimumParSupport }} €)</span>
            <button type="button" class="secondaire" [disabled]="envoi()" (click)="modifierMinimum(minimum.value)">Enregistrer</button>
          </p>
        }
        <p class="ligne"><button type="button" data-test="defaut" [disabled]="envoi()" (click)="parDefaut()">Revenir aux valeurs par défaut</button></p>
      }
      @if (tarifs(); as conditions) {
        <h2>Taux de frais des produits</h2>
        <p class="aide">
          Un nouveau taux vaut seulement pour les nouvelles souscriptions ; les contrats existants gardent le leur. Il s’affiche aussi
          sur la page publique et dans les documents : remettez les taux initiaux après le test.
        </p>
        @for (c of conditions; track c.produit) {
          <h3>{{ produits[c.produit] }} : conditions {{ c.version }}, en vigueur depuis le {{ enJour(c.dateEffet) }}</h3>
          <div class="tableau">
            <table [attr.data-test]="'tarifs-' + c.produit">
              <thead><tr><th scope="col">Frais</th><th scope="col">Taux par an</th><th scope="col">Nouveau taux (%)</th><th scope="col"><span class="masque">Action</span></th></tr></thead>
              <tbody>
                @for (t of c.taux; track t.type) {
                  <tr>
                    <td>{{ types[t.type] }}</td>
                    <td>{{ enTaux(t.tauxPct) }}</td>
                    <td><input #nouveau class="court" inputmode="decimal" [attr.data-test]="'taux-' + c.produit + '-' + t.type" [attr.aria-label]="types[t.type] + ', ' + produits[c.produit]" /></td>
                    <td><button type="button" class="secondaire" [disabled]="envoi()" (click)="taux(c.produit, t, nouveau.value); nouveau.value = ''">Enregistrer</button></td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
        <p class="ligne"><button type="button" data-test="taux-initiaux" [disabled]="envoi()" (click)="tauxInitiaux()">Revenir aux taux initiaux</button></p>
      }
      <app-taux-usure-test />
      <app-taux-credit-test />
      <app-baremes-credit-test />
      <app-bareme-test />
      <app-simulateur-av-test />
      <app-simulateur-av-test chemin="simulateur-per" [sections]="sectionsPer" />
      <app-jours-non-ouvres-test />
    </main>
  `,
  styles: STYLE_TEST,
})
export class ParametresTestPage {
  /** CU-555 : paramètres datés du simulateur PER, même section que l'assurance vie. */
  protected readonly sectionsPer = SECTIONS_PER;
  private readonly service = inject(RecetteService);
  protected readonly profils = PROFILS_TEST;
  protected readonly pourcent = enPourcent;
  protected readonly donnees = signal<ParametresTest | null>(null);
  protected readonly tarifs = signal<ConditionsTarifaires[] | null>(null);
  protected readonly produits = PRODUITS_TEST;
  protected readonly types = TYPES_FRAIS;
  protected readonly enTaux = enTaux;
  protected readonly enJour = enJour;
  protected readonly message = signal('');
  protected readonly erreur = signal('');
  protected readonly envoi = signal(false);

  constructor() {
    this.charger();
  }

  protected defautGrille(l: LigneGrille): string {
    return l.defautFaibleRisquePct === null || l.defautNonCotePct === null
      ? '—'
      : `${enPourcent(l.defautFaibleRisquePct)} et ${enPourcent(l.defautNonCotePct)}${defautFonds(l.defautFondsEurosPct)}`;
  }

  protected defautQuota(q: QuotaTest): string {
    return q.defautNonCotePct === null ? '—' : `${enPourcent(q.defautNonCotePct)}${defautFonds(q.defautFondsEurosPct)}`;
  }

  protected grille(l: LigneGrille, faible: string, nonCote: string, fonds: string): void {
    const a = nombreSaisi(faible);
    const b = nombreSaisi(nonCote);
    const c = nombreSaisi(fonds);
    if (a === null || b === null || c === null) {
      this.refuser(INVALIDE);
      return;
    }
    this.appeler(this.service.modifierGrille(l.id, a, b, c), 'Grille modifiée : les allocations suivantes l’appliquent.');
  }

  protected modifierQuota(q: QuotaTest, saisie: string, fonds: string): void {
    const part = nombreSaisi(saisie);
    const fondsEuros = nombreSaisi(fonds);
    if (part === null || fondsEuros === null) {
      this.refuser(INVALIDE);
      return;
    }
    this.appeler(this.service.modifierQuota(q.profil, part, fondsEuros), 'Quota modifié : les versements suivants l’appliquent.');
  }

  protected modifierMinimum(saisie: string): void {
    const minimum = nombreSaisi(saisie);
    if (minimum === null) {
      this.refuser('Saisissez un montant en euros, par exemple 50.');
      return;
    }
    this.appeler(this.service.modifierMinimumParSupport(minimum), 'Minimum par support modifié : les répartitions suivantes l’appliquent.');
  }

  protected taux(produit: ProduitTest, t: TauxProduit, saisie: string): void {
    const nouveau = nombreSaisi(saisie);
    if (nouveau === null) {
      this.refuser('Saisissez un pourcentage entre 0 et 100, par exemple 0,70.');
      return;
    }
    this.appeler(this.service.modifierTaux(produit, t.type, nouveau), `${TYPES_FRAIS[t.type]}, ${PRODUITS_TEST[produit]} : ${enTaux(nouveau)} pour les nouvelles souscriptions.`);
  }

  protected tauxInitiaux(): void {
    this.appeler(this.service.tauxInitiaux(), 'Taux des produits remis à leurs valeurs initiales.');
  }

  protected parDefaut(): void {
    this.appeler(this.service.valeursParDefaut(), 'Grille, quotas et minimum par support remis à leurs valeurs par défaut.');
  }

  private refuser(texte: string): void {
    this.message.set('');
    this.erreur.set(texte);
  }

  private appeler(appel: Observable<unknown>, texte: string): void {
    this.envoi.set(true);
    this.refuser('');
    appel.subscribe({
      next: () => {
        this.envoi.set(false);
        this.message.set(texte);
        this.charger();
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.refuser(messageRefus(refus));
      },
    });
  }

  private charger(): void {
    this.service.tarifs().subscribe({
      next: (t) => this.tarifs.set(t),
      error: (refus: HttpErrorResponse) => this.refuser(messageRefus(refus)),
    });
    this.service.parametres().subscribe({
      next: (d) => this.donnees.set(d),
      error: (refus: HttpErrorResponse) => this.refuser(messageRefus(refus)),
    });
  }
}
