import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { formaterDate, formaterSolde } from '../comptes/comptes';
import { SuiviSession } from '../session/suivi-session';
import { DEPUIS_ESPACE, LivretAService, MonLivretA, SOLDE_INDISPONIBLE } from './livret-a';
import { dateLongue, pourcentage } from './parametres';
import { VirementLivretAComponent } from './virement-livret-a';

/** Message du backend quand la cliente n'a pas de Livret A. */
export const SANS_LIVRET_A = 'Vous n’avez pas encore de Livret A.';

type Etat = { lu: false } | { lu: true; livret: MonLivretA } | { lu: true; erreur: string; sansLivret: boolean };

// CU-37 (US-26) : « Mon Livret A ». Tout est calculé par le backend (solde, intérêts acquis, versable avant le
// plafond) ; l'écran ne fait que le mettre en forme. Erreur de lecture : message simple, aucune valeur affichée.
@Component({
  selector: 'app-mon-livret-a',
  imports: [RouterLink, VirementLivretAComponent],
  template: `
    <div class="page">
      <section class="block">
        <div class="wrap">
          <a class="go" routerLink="/espace">← Mon espace</a>
          <div class="eyebrow">Épargne · Livret A</div>
          <h1 class="titre">Mon Livret A</h1>
          @if (etat(); as e) {
            @if (!e.lu) {
              <p>Chargement…</p>
            } @else if ('livret' in e) {
              <p class="lead">Livret A n° {{ e.livret.numero }} · ouvert le {{ jourHeure(e.livret.ouvertLe) }}</p>
              <dl class="livret" data-test="mon-livret-a">
                <div class="solde">
                  <dt>Solde</dt>
                  <dd>
                    <b data-test="solde">{{ montant(e.livret.soldeCentimes) }}</b>
                    <span class="muted">Mis à jour le {{ jourHeure(e.livret.soldeMisAJourLe) }}</span>
                  </dd>
                </div>
                <div>
                  <dt>Taux en vigueur</dt>
                  <dd data-test="taux">{{ taux(e.livret.tauxPct) }} net depuis le {{ date(e.livret.tauxDateEffet) }}</dd>
                </div>
                <div>
                  <dt>Intérêts acquis depuis le {{ date(e.livret.interetsDepuis) }}</dt>
                  <dd data-test="interets">
                    {{ montant(e.livret.interetsAcquisCentimes) }}
                    <span class="muted">versés au 31 décembre</span>
                  </dd>
                </div>
                <div>
                  <dt>Versements possibles</dt>
                  <dd data-test="plafond">
                    @if (e.livret.plafondAtteint) {
                      <b class="atteint">Plafond atteint : vous ne pouvez plus effectuer de versement.</b>
                    } @else {
                      Vous pouvez encore verser <b>{{ montant(e.livret.versableCentimes) }}</b> avant le plafond de
                      {{ montant(e.livret.plafondCentimes) }}.
                    }
                    <span class="muted">
                      Les intérêts capitalisés peuvent faire dépasser ce plafond. Un retrait libère de la place pour de
                      nouveaux versements.
                    </span>
                  </dd>
                </div>
              </dl>
              <app-virement-livret-a [plafondAtteint]="e.livret.plafondAtteint" (effectue)="lire()" />
            } @else {
              <p class="lead refus" role="alert" data-test="erreur">{{ e.erreur }}</p>
              @if (e.sansLivret) {
                <a class="btn p sm" routerLink="/livret-a" [queryParams]="depuisEspace">Ouvrir mon Livret A</a>
              }
            }
          }
        </div>
      </section>
    </div>
  `,
  styles: `
    .livret { display: grid; gap: 14px; margin: 20px 0 0; max-width: 640px; }
    .livret > div { background: #fff; border: 1px solid #e5eaf3; border-radius: 16px; padding: 16px 18px; }
    dt { font-size: 13px; color: #5d6887; margin-bottom: 4px; }
    dd { margin: 0; color: #0f1b33; display: grid; gap: 4px; }
    .solde b { font-size: 28px; }
    .muted { font-size: 13px; color: #5d6887; }
    .atteint { color: #8a4b00; }
    .refus { margin-top: 24px; }
  `,
})
export class MonLivretAPage {
  private readonly livrets = inject(LivretAService);
  protected readonly etat = signal<Etat>({ lu: false });
  protected readonly depuisEspace = DEPUIS_ESPACE;
  protected readonly montant = formaterSolde;
  protected readonly jourHeure = formaterDate;
  protected readonly taux = pourcentage;
  protected readonly date = dateLongue;

  constructor() {
    // CU-17 : ouvrir la page est une action de la cliente ; le suivi s'arrête quand elle la quitte.
    const suivi = inject(SuiviSession);
    suivi.ouvrir().subscribe({ error: () => undefined });
    inject(DestroyRef).onDestroy(() => suivi.arreter());
    this.lire();
  }

  /** Lecture du Livret A, relue après un virement (CU-41) : solde, intérêts et versable à jour. */
  protected lire(): void {
    this.livrets
      .monLivret()
      .subscribe({
        next: (livret) => this.etat.set({ lu: true, livret }),
        error: (erreur: HttpErrorResponse) => {
          // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
          if (erreur.status === 404) {
            this.etat.set({ lu: true, erreur: SANS_LIVRET_A, sansLivret: true });
          } else if (erreur.status !== 401) {
            this.etat.set({ lu: true, erreur: SOLDE_INDISPONIBLE, sansLivret: false });
          }
        },
      });
  }
}
