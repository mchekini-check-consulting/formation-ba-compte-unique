import { DOCUMENT, NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { FonctionnalitesService } from '../fonctionnalites/fonctionnalites';
import { ouvertLe } from '../gestion/gestion';
import { LIVRET_A_INDISPONIBLE } from '../livret-a/livret-a';
import { LIBELLES, MESSAGE_INDISPONIBLE, TypeProduit, ancre, lienDetail, revenirAuProduit } from '../patrimoine/patrimoine';
import { SuiviSession } from '../session/suivi-session';
import { jourMois, montant } from '../suivi/suivi';
import { CarteMesComptes, ComptesService, VueMesComptes, formaterDate, libelleStatut } from './comptes';

/** Bandeau de couleur de chaque produit (styles de l'espace). */
const COULEURS: Partial<Record<TypeProduit, string>> = { COMPTE_COURANT: 'blue', LIVRET_A: 'mint', AV: 'amber', PER: 'violet' };

// CU-20 et CU-709 : comptes et contrats de la cliente connectée (compte courant, Livret A, chaque assurance vie, chaque
// PER), aux montants de « Mon patrimoine ». Un montant illisible n'affecte que sa carte. Sans session, retour à la connexion.
@Component({
  selector: 'app-mes-comptes',
  imports: [NgTemplateOutlet, RouterLink],
  template: `
    <div class="page">
      <section class="block">
        <div class="wrap">
          <div class="eyebrow">Mes comptes</div>
          <h1 class="titre">Mes comptes</h1>
          <p class="lead">Vos comptes et vos contrats à la banque. Choisissez-en un pour ouvrir sa page.</p>
          @if (erreur()) {
            <p role="alert">Vos comptes sont momentanément indisponibles.</p>
          } @else if (vue(); as v) {
            @if (v.livretAIndisponible) {
              <p class="indisponible" role="alert" data-test="livret-indisponible">{{ livretIndisponible }}</p>
            }
            @if (v.contratsIndisponibles) {
              <p class="indisponible" role="alert" data-test="contrats-indisponibles">Vos contrats d'assurance vie et PER sont momentanément indisponibles.</p>
            }
            @if (v.cartes.length === 0) {
              <div class="noacct">
                <span class="tag t-blue">Pas encore de compte</span>
                <div>
                  <h3>Vous n'avez pas encore de compte.</h3>
                  <p>Ouverture en environ 30 minutes, sans versement initial.</p>
                  <a class="btn m" routerLink="/">Ouvrir mon compte</a>
                </div>
              </div>
            } @else {
              <ul class="cards">
                @for (c of v.cartes; track c.type + c.id) {
                  <li [id]="ancre(c)">
                    @if (lien(c); as l) {
                      <a class="card compte" [routerLink]="l.lien" [queryParams]="l.queryParams">
                        <ng-container *ngTemplateOutlet="carte; context: { $implicit: c, lien: true }" />
                      </a>
                    } @else {
                      <div class="card compte"><ng-container *ngTemplateOutlet="carte; context: { $implicit: c }" /></div>
                    }
                  </li>
                }
              </ul>
            }
          }
        </div>
      </section>

      <ng-template #carte let-c let-lien="lien">
        <div class="art {{ couleurs[c.type] }}"><span></span></div>
        <div class="body">
          @if (c.statut) {
            <span class="tag" [class.t-mint]="c.statut !== 'CLOTURE'" [class.t-blue]="c.statut === 'CLOTURE'">{{ libelleStatut(c.statut) }}</span>
          }
          <h2>{{ libelle(c) }}</h2>
          <p class="reference">{{ c.reference }}@if (c.ouvertLe) {, {{ ouvertLe(c.type, c.ouvertLe) }}}</p>
          @if (c.montant === null) {
            <p class="indisponible" data-test="montant-indisponible">{{ indisponible }}</p>
          } @else {
            <p class="montant" data-test="montant">{{ montant(c.montant) }}</p>
            @if (c.enCoursInvestissement) {
              <p data-test="en-cours">+ {{ montant(c.enCoursInvestissement) }} en cours d’investissement</p>
            }
            @if (c.misAJourLe) {
              <p data-test="date">Mis à jour le {{ jourHeure(c.misAJourLe) }}</p>
            } @else if (c.dateValeur) {
              <p data-test="date">valeur au {{ jourMois(c.dateValeur, false) }}</p>
            }
          }
          @if (lien) {
            <div class="foot"><span class="go">{{ c.type === 'PER' || c.type === 'AV' ? 'Voir le contrat' : 'Voir le compte' }} →</span></div>
          }
        </div>
      </ng-template>
    </div>
  `,
  styles: `
    ul.cards { list-style: none; margin: 0; padding: 0; grid-template-columns: repeat(auto-fill, minmax(min(100%, 240px), 1fr)); }
    li { display: grid; min-width: 0; scroll-margin-top: 90px; }
    .card h2 { margin: 0; font-size: 20px; letter-spacing: -.01em; }
    .reference { overflow-wrap: anywhere; }
    .card .body .montant { color: var(--navy); font-size: clamp(18px, 6vw, 24px); overflow-wrap: anywhere; font-weight: 800; font-variant-numeric: tabular-nums; }
    .card .body .indisponible, .indisponible { font-weight: 700; color: var(--muted); }
  `,
})
export class MesComptes {
  private readonly document = inject(DOCUMENT);
  private readonly fragment = inject(ActivatedRoute).snapshot.fragment;
  private readonly etats = toSignal(inject(FonctionnalitesService).etats(), { initialValue: {} as Record<string, boolean> });
  /** Comme « Mes contrats » : le suivi s'ouvre seulement si « Suivre mon contrat » est activé. */
  private readonly suiviActif = computed(() => !!this.etats()['suivi-contrat']);
  protected readonly vue = signal<VueMesComptes | null>(null);
  protected readonly erreur = signal(false);
  protected readonly couleurs = COULEURS as Record<string, string>;
  protected readonly indisponible = MESSAGE_INDISPONIBLE;
  protected readonly livretIndisponible = LIVRET_A_INDISPONIBLE;
  protected readonly libelleStatut = libelleStatut;
  protected readonly montant = montant;
  protected readonly jourMois = jourMois;
  protected readonly jourHeure = formaterDate;
  protected readonly ouvertLe = ouvertLe;
  protected readonly ancre = ancre;

  constructor() {
    // CU-17 : ouvrir la page est une action de la cliente ; le suivi s'arrête quand elle la quitte.
    const suivi = inject(SuiviSession);
    suivi.ouvrir().subscribe({ error: () => undefined });
    inject(DestroyRef).onDestroy(() => suivi.arreter());
    inject(ComptesService)
      .comptesEtContrats()
      .subscribe({
        next: (vue) => {
          this.vue.set(vue);
          // Retour d'une page de compte ou de contrat : sur la carte ouverte.
          setTimeout(() => revenirAuProduit(this.document, this.fragment));
        },
        error: (erreur: HttpErrorResponse) => {
          // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
          if (erreur.status !== 401) {
            this.erreur.set(true);
          }
        },
      });
  }

  protected libelle(c: CarteMesComptes): string {
    return LIBELLES[c.type];
  }

  protected lien(c: CarteMesComptes): ReturnType<typeof lienDetail> {
    return (c.type === 'PER' || c.type === 'AV') && !this.suiviActif() ? null : lienDetail(c, 'comptes');
  }
}
