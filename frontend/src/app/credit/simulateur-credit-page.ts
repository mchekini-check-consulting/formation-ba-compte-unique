import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { lireMontant } from '../souscription/souscription-page';
import { montant } from '../suivi/suivi';
import { FicheCreditComponent } from './fiche-credit';
import { ConditionsCredit, SimulateurCreditService, SimulationCredit } from './simulateur-credit';

// Textes de la story CU-355, mot pour mot ; durée maximale : BA, 14/12/2026.
export const MONTANT_HORS_LIMITES = 'Le montant doit être compris entre 200 € et 75 000 €';
export const DUREE_TROP_COURTE = 'La durée doit être supérieure à 3 mois';
export const DUREE_TROP_LONGUE = 'La durée ne doit pas dépasser 84 mois';
const CHARGEMENT_IMPOSSIBLE = 'Le simulateur n’a pas pu être chargé. Réessayez.';
const SIMULATION_IMPOSSIBLE = 'La simulation n’a pas pu être calculée. Réessayez.';

/** Taux en % affiché à deux décimales : 6,21 %. */
export const pourcent = (taux: number): string => `${taux.toFixed(2).replace('.', ',')}\u00a0%`;

// CU-355 : simuler un crédit depuis la rubrique Simulateurs (cliente connectée). Hypothèses visibles, contrôles du
// montant et de la durée, mensualité, TAEG, coût total et taux d'endettement (à calculer tant que les revenus et charges
// ne sont pas déclarés : lien vers CU-363, qui revient ici avec ?montant=&duree= et relance la simulation).
@Component({
  selector: 'app-simulateur-credit-page',
  imports: [ErreurChamp, FicheCreditComponent, RouterLink],
  template: `
    <div class="page simulateur-credit">
      <h1>Simuler un crédit</h1>
      @if (chargement()) {
        <p data-test="chargement">Chargement…</p>
      } @else if (!conditions()) {
        <section class="carte">
          <p class="alerte" role="alert" data-test="erreur-page">{{ erreurPage() }}</p>
          <button class="btn p" type="button" data-test="reessayer" (click)="charger()">Réessayer</button>
        </section>
      } @else if (conditions(); as c) {
        <section class="carte" data-test="hypotheses">
          <h2>Hypothèses</h2>
          <ul>
            <li>Taux nominal : {{ pct(c.tauxNominalPct) }} par an.</li>
            <li>Assurance emprunteur : {{ pct(c.tauxAssurancePct) }} par an du montant emprunté, incluse dans la mensualité et le TAEG.</li>
            <li>Montant de {{ euros(c.montantMin) }} à {{ euros(c.montantMax) }}, durée de {{ c.dureeMinExclue + 1 }} à {{ c.dureeMax }} mois.</li>
          </ul>
        </section>

        <section class="carte">
          <h2>Mon projet</h2>
          <form (submit)="$event.preventDefault(); simuler()" novalidate data-test="formulaire">
            <label for="montant">Montant à emprunter (€)
              <input id="montant" name="montant" type="text" inputmode="decimal" autocomplete="off" data-test="saisie-montant"
                [value]="montantSaisi()" (input)="montantSaisi.set(valeur($event))"
                [attr.aria-invalid]="!!erreurs()['montant']" [attr.aria-describedby]="erreurs()['montant'] ? id('montant') : null" />
            </label>
            <app-erreur-champ pour="montant" data-test="erreur-montant" [message]="erreurs()['montant']" />
            <label for="duree">Durée (mois)
              <input id="duree" name="duree" type="text" inputmode="numeric" autocomplete="off" data-test="saisie-duree"
                [value]="dureeSaisie()" (input)="dureeSaisie.set(valeur($event))"
                [attr.aria-invalid]="!!erreurs()['dureeMois']" [attr.aria-describedby]="erreurs()['dureeMois'] ? id('duree') : null" />
            </label>
            <app-erreur-champ pour="duree" data-test="erreur-duree" [message]="erreurs()['dureeMois']" />
            @if (erreurPage()) {
              <p class="alerte" role="alert" data-test="erreur-page">{{ erreurPage() }}</p>
            }
            <button class="btn p" type="submit" data-test="simuler" [disabled]="envoi()">Simuler</button>
          </form>
        </section>

        @if (simulation(); as s) {
          <section class="carte" data-test="resultat" aria-live="polite">
            <h2>Ma simulation</h2>
            <dl>
              <dt>Mensualité, assurance comprise</dt><dd data-test="mensualite">{{ euros(s.mensualite) }} pendant {{ s.dureeMois }} mois</dd>
              <dt>Dont assurance emprunteur</dt><dd data-test="assurance">{{ euros(s.assuranceMensuelle) }} par mois</dd>
              <dt>TAEG</dt><dd data-test="taeg">{{ pct(s.taegPct) }}</dd>
              <dt>Coût total du crédit</dt><dd data-test="cout-total">{{ euros(s.coutTotal) }}</dd>
              <dt>Montant total dû</dt><dd data-test="total-du">{{ euros(s.montantTotalDu) }}</dd>
              <dt>Taux d'endettement</dt>
              <dd data-test="endettement">
                @if (s.tauxEndettementPct !== null) {
                  {{ pct(s.tauxEndettementPct) }}
                  <a routerLink="/situation-financiere" [queryParams]="{ montant: s.montant, duree: s.dureeMois }" data-test="modifier-situation">Modifier mes revenus et mes charges</a>
                } @else {
                  À calculer : déclarez vos revenus et vos charges pour le connaître.
                  <a routerLink="/situation-financiere" [queryParams]="{ montant: s.montant, duree: s.dureeMois }" data-test="declarer-situation">Déclarer mes revenus et mes charges</a>
                }
                <span class="aide">Loyer ou crédit immobilier, crédits en cours et nouvelle mensualité, divisés par vos revenus nets.
                  Le seuil d'acceptation est de {{ pct(s.seuilEndettementPct) }}.</span>
              </dd>
            </dl>
            <p class="information" data-test="information">{{ s.information }}</p>
            <p class="info" role="status" data-test="fiche">
              {{ recalculee() ? 'Simulation recalculée : la fiche d’information devra être lue à nouveau avant de vous engager.'
                : 'Avant de vous engager, vous devrez lire la fiche d’information de cette simulation.' }}
            </p>
            <!-- CU-357 : une fiche par simulation ; recréée à chaque nouvelle simulation, la case repart décochée. -->
            @for (id of [s.id]; track id) {
              <app-fiche-credit [simulationId]="id" />
            }
          </section>
        }
      }
    </div>
  `,
  styles: `
    .simulateur-credit { display: grid; gap: 16px; }
    .carte, form { display: grid; gap: 12px; justify-items: start; }
    label { display: grid; gap: 4px; font-weight: 700; }
    ul { margin: 0; padding-left: 20px; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
    dt { font-weight: 700; }
    dd { margin: 0; display: grid; gap: 2px; }
    .aide { font-size: 13px; color: #475467; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .info { padding: 10px 14px; border-radius: 10px; background: #eef6ff; }
    .information { font-size: 13px; color: #475467; }
    @media (max-width: 560px) { dl { grid-template-columns: 1fr; } }
  `,
})
export class SimulateurCreditPage implements OnInit {
  private readonly service = inject(SimulateurCreditService);
  private readonly parametres = inject(ActivatedRoute).snapshot.queryParamMap;

  protected readonly chargement = signal(true);
  protected readonly conditions = signal<ConditionsCredit | null>(null);
  protected readonly simulation = signal<SimulationCredit | null>(null);
  protected readonly recalculee = signal(false);
  protected readonly montantSaisi = signal('');
  protected readonly dureeSaisie = signal('');
  protected readonly erreurs = signal<Record<string, string>>({});
  protected readonly erreurPage = signal('');
  protected readonly envoi = signal(false);
  protected readonly euros = montant;
  protected readonly pct = pourcent;
  protected readonly id = idErreur;

  ngOnInit(): void {
    this.montantSaisi.set(this.parametres.get('montant') ?? '');
    this.dureeSaisie.set(this.parametres.get('duree') ?? '');
    this.charger();
  }

  protected charger(): void {
    this.chargement.set(true);
    this.erreurPage.set('');
    this.service.conditions().subscribe({
      next: (c) => {
        this.conditions.set(c);
        this.chargement.set(false);
        if (this.parametres.has('montant') && this.parametres.has('duree') && !this.simulation()) {
          this.simuler();
        }
      },
      error: (refus: HttpErrorResponse) => {
        this.erreurPage.set(refus.error?.message ?? CHARGEMENT_IMPOSSIBLE);
        this.chargement.set(false);
      },
    });
  }

  protected simuler(): void {
    this.erreurPage.set('');
    const montantEuros = lireMontant(this.montantSaisi());
    const texteDuree = this.dureeSaisie().trim();
    const duree = /^\d{1,4}$/.test(texteDuree) ? Number(texteDuree) : Number.NaN;
    const erreurs: Record<string, string> = {};
    if (!(montantEuros >= 200 && montantEuros <= 75_000)) {
      erreurs['montant'] = MONTANT_HORS_LIMITES;
    }
    if (!(duree > 3)) {
      erreurs['dureeMois'] = DUREE_TROP_COURTE;
    } else if (duree > 84) {
      erreurs['dureeMois'] = DUREE_TROP_LONGUE;
    }
    this.erreurs.set(erreurs);
    if (Object.keys(erreurs).length) {
      return;
    }
    this.envoi.set(true);
    this.service.simuler(montantEuros, duree).subscribe({
      next: (s) => {
        this.envoi.set(false);
        this.recalculee.set(this.simulation() !== null);
        this.simulation.set(s);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.simulation.set(null);
        this.recalculee.set(false);
        const champs = refus.error?.champs ?? {};
        this.erreurs.set(champs);
        if (!Object.keys(champs).length) {
          this.erreurPage.set(refus.error?.message ?? SIMULATION_IMPOSSIBLE);
        }
      },
    });
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }
}
