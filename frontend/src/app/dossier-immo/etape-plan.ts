import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, ElementRef, Injector, OnInit, afterNextRender, computed, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';
import { dateLongue, eurosAuCentime, pourcentage } from '../livret-a/parametres';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { ResumeAssurance, siEstimation } from './assurance';
import { ChampChoix } from './champs';
import { CleEtape, Dossier, DossierImmoService } from './dossier-immo';
import { ContenuPlan, EnsemblePlan, Plan } from './plan';

const IMPOSSIBLE = 'Votre demande n’a pas pu aboutir. Réessayez dans un instant.';
const A_METTRE_A_JOUR = 'Vous avez changé vos choix : cliquez d’abord sur « Mettre à jour mon plan », puis vérifiez les montants.';
const ERREUR = '[data-test="erreur-plan"]';
const PRET = '[data-test="titre-pret"]';
/** Le premier affiché : état du plan validé, sinon raison de l'absence de calcul, sinon « Mon prêt ». */
const ETAT = `[data-test="etat-plan"], [data-test="indisponible"], ${PRET}`;
const DUREES = Array.from({ length: 16 }, (_, i) => ({ code: String(i + 10), libelle: `${i + 10} ans` }));
const DECALAGES = [{ code: '0', libelle: 'Aucun décalage' }, ...['6', '12', '18', '24'].map((code) => ({ code, libelle: `${code} mois` }))];
const JOURS = ['5', '10', '15'].map((code) => ({ code, libelle: `Le ${code} du mois` }));

// CU-605, étape 9 : coût du projet et son financement, choix de la cliente, comparaison des durées et validation. Tous les
// calculs viennent du serveur ; un choix n'est validé qu'après avoir été recalculé et affiché.
@Component({
  selector: 'app-etape-plan',
  imports: [ChampChoix, NgTemplateOutlet],
  template: `
    @if (vue(); as v) {
      @if (v.lecture && !compteCloture()) {
        <p class="alerte" data-test="lecture">{{ v.lecture }}</p>
        <button type="button" class="btn o" data-test="vers-recapitulatif" (click)="aller.emit('RECAPITULATIF')">Refaire ma confirmation</button>
      }
      @if (v.valide; as ancien) {
        <div [class]="ancien.aRevalider.length ? 'alerte' : 'atout'" tabindex="-1" data-test="etat-plan">
          @if (ancien.aRevalider.length) {
            <p><strong>À valider de nouveau.</strong> Votre plan a été validé le {{ jour(ancien.le) }}. Depuis :</p>
            <ul>@for (r of ancien.aRevalider; track r) { <li>{{ r }}</li> }</ul>
          } @else { <p>Validé le {{ jour(ancien.le) }}.</p> }
        </div>
      }
      @if (v.indisponible) { <p class="alerte" tabindex="-1" data-test="indisponible">{{ v.indisponible }}</p> }

      @if (v.plan; as p) {
        <div class="colonnes" data-test="colonnes">
          <section aria-labelledby="titre-cout"><h3 id="titre-cout">Ce que votre projet coûte</h3><ng-container *ngTemplateOutlet="cout; context: { $implicit: p }" /></section>
          <section aria-labelledby="titre-paie"><h3 id="titre-paie">Ce qui le paie</h3><ng-container *ngTemplateOutlet="paie; context: { $implicit: p }" /></section>
        </div>
        @if (!v.lecture) { <button type="button" class="lien" data-test="modifier-apport" (click)="aller.emit('FINANCEMENT')">Modifier mon apport</button> }
        <h3>À payer en plus avec votre argent</h3>
        <ng-container *ngTemplateOutlet="enPlus; context: { $implicit: p }" />
        @if (v.messageEpargne) { <p class="info" data-test="message-epargne">{{ v.messageEpargne }}</p> }

        @if (!v.lecture) {
          <h3>Mes choix</h3>
          @if (v.decalageRetire) { <p class="alerte" data-test="decalage-retire">Votre début décalé de {{ v.decalageRetire }} mois est retiré : il n’est plus possible pour ce projet.</p> }
          <form (submit)="mettreAJour($event)" novalidate data-test="choix">
            <app-champ-choix cle="dureeAns" libelle="Durée de remboursement" [options]="durees" [valeur]="duree()" [erreur]="refus()['dureeAns']" (changement)="duree.set($event)" />
            @if (v.decalagePossible) {
              <app-champ-choix cle="decalageMois" libelle="Commencer à rembourser plus tard" [options]="decalages" [valeur]="decalage()" [erreur]="refus()['decalageMois']" (changement)="decalage.set($event)" />
              <p class="aide" data-test="aide-decalage">Utile si votre logement n’est pas prêt tout de suite. Pendant le décalage, vous payez les intérêts et l’assurance, sans rembourser le prêt. La durée de remboursement commence ensuite.</p>
            } @else {
              <p class="aide" data-test="decalage-impossible">Le début de remboursement décalé n’est pas proposé : il est réservé à un bien neuf, sur plan, à une construction, ou à un bien ancien dont les travaux représentent au moins 10 % du coût total.</p>
            }
            <app-champ-choix cle="jourPrelevement" libelle="Jour de prélèvement, obligatoire pour valider" [options]="jours" [valeur]="jourChoisi()" [erreur]="refus()['jourPrelevement']" (changement)="jourChoisi.set($event)" />
            <button type="submit" class="btn o" data-test="mettre-a-jour" [disabled]="envoi() || conflit()">Mettre à jour mon plan</button>
          </form>
        }

        <h3 tabindex="-1" data-test="titre-pret">Mon prêt</h3>
        <ng-container *ngTemplateOutlet="pret; context: { $implicit: p }" />
        @if (v.effetDecalage; as e) {
          <p class="info" data-test="effet-decalage">Le décalage ajoute <strong>{{ euros(e.cout) }}</strong> au coût total.@if (e.tauxPlusEleve) { Ce montant comprend aussi un taux plus élevé, car votre prêt dure plus longtemps.} Le TAEG peut baisser alors que le coût total augmente : regardez toujours les deux.</p>
          <p class="aide" data-test="estimation-prudente">Estimation prudente : nous calculons comme si tout le prêt était versé le premier jour. Si l’argent est versé en plusieurs fois, vous paierez moins d’intérêts au début.</p>
        }
        <p class="aide" data-test="garantie-assurance">{{ phraseAssurance() }}</p>
        @if (v.messageUsure) { <p class="alerte" data-test="message-usure">{{ v.messageUsure }}</p> }

        <h3>Comparer {{ v.durees.length }} durées</h3>
        <ul class="durees" data-test="comparaison">
          @for (c of v.durees; track c.dureeAns) {
            <li [class.choisie]="c.choisie" [attr.data-test]="'duree-' + c.dureeAns">
              <strong>{{ c.dureeAns }} ans{{ c.choisie ? ' (votre choix)' : '' }}</strong>
              <dl>
                @if (c.mensualitePendant !== null) { <dt>Par mois, pendant le décalage</dt><dd>{{ euros(c.mensualitePendant) }}</dd> }
                <dt>{{ c.mensualitePendant === null ? 'Par mois' : 'Par mois, ensuite' }}</dt><dd>{{ euros(c.mensualite) }}</dd>
                <dt>Coût total</dt><dd>{{ euros(c.coutTotal) }}</dd>
                <dt>TAEG</dt><dd>{{ taux(c.taegPct) }}{{ estimation() }}</dd>
              </dl>
              @if (c.depasseUsure) { <p class="aide">TAEG au-dessus du taux d’usure.</p> }
            </li>
          }
        </ul>
        <p class="info" data-test="phrase-duree">Une durée plus longue baisse la mensualité, mais augmente le coût total.</p>
      }

      @if (v.valide; as ancien) {
        @if (ancien.aRevalider.length || !v.plan) {
          <section class="ancien" aria-labelledby="titre-ancien" data-test="ancien-plan">
            <h3 id="titre-ancien">Mon plan validé le {{ jour(ancien.le) }}</h3>
            <ng-container *ngTemplateOutlet="cout; context: { $implicit: ancien.contenu }" />
            <ng-container *ngTemplateOutlet="paie; context: { $implicit: ancien.contenu }" />
            <ng-container *ngTemplateOutlet="enPlus; context: { $implicit: ancien.contenu }" />
            <ng-container *ngTemplateOutlet="pret; context: { $implicit: ancien.contenu }" />
          </section>
        }
      }

      @if (v.plan || v.valide) {
        <h3>Mon taux d’effort</h3>
        <p data-test="taux-effort"><strong>{{ v.tauxEffortPct === null ? 'À calculer' : taux(v.tauxEffortPct) }}</strong> de vos revenus comptés, avec la mensualité la plus élevée.</p>
        @if (v.effortACalculer) { <p class="info" data-test="effort-a-calculer">{{ v.effortACalculer }}</p> }
        @if (v.messageEffort) { <p class="alerte" data-test="message-effort">{{ v.messageEffort }}</p> }
      }

      @if (v.plan; as p) {
        <h3>Ce que vous pourrez changer plus tard</h3>
        <ul class="plus-tard" data-test="plus-tard">
          <li><strong>Rembourser plus tôt :</strong> l’indemnité ne peut pas dépasser 6 mois d’intérêts sur la somme remboursée, ni 3 % du capital restant dû.</li>
          <li><strong>Reporter ou changer vos mensualités :</strong> Ces possibilités seront précisées dans votre offre de prêt.</li>
        </ul>
        @if (!v.lecture && (!v.valide || v.valide.aRevalider.length)) {
          <button type="button" class="btn p" data-test="valider-plan" [disabled]="envoi() || conflit()" (click)="valider(p)">Valider mon plan</button>
          <p class="aide">Cette validation ne vous engage pas et ne vaut pas offre de prêt.</p>
        }
      }
    } @else if (!message()) {
      <p data-test="chargement-plan">Chargement…</p>
    }

    @if (message()) { <p class="alerte" role="alert" tabindex="-1" data-test="erreur-plan">{{ message() }}</p> }
    @if (conflit()) { <button type="button" class="btn o" data-test="derniere-version" (click)="recharger()">Afficher la dernière version</button> }
    @else if (message() && !vue()) { <button type="button" class="btn p" data-test="recharger-plan" (click)="recharger()">Réessayer</button> }
    <p role="status" class="visuellement-cache" data-test="annonce-plan">{{ annonce() }}</p>

    <ng-template #cout let-p>
      <dl>
        <dt>Prix</dt><dd>{{ euros(p.prix) }}</dd>
        <dt>Travaux</dt><dd>{{ euros(p.travaux) }}</dd>
        <dt>Frais d’agence</dt><dd>{{ euros(p.fraisAgence) }}</dd>
        <dt>Frais de notaire</dt><dd>{{ euros(p.fraisNotaire) }}</dd>
        <dt>Total</dt><dd data-test="total-cout"><strong>{{ euros(p.coutProjet) }}</strong></dd>
      </dl>
    </ng-template>
    <ng-template #paie let-p>
      <dl>
        <dt>Apport</dt><dd>{{ euros(p.apport) }}</dd>
        <dt>Prêt</dt><dd>{{ euros(p.montant) }}</dd>
        <dt>Total</dt><dd data-test="total-paie"><strong>{{ euros(p.coutProjet) }}</strong></dd>
      </dl>
    </ng-template>
    <ng-template #enPlus let-p>
      <dl data-test="en-plus">
        <dt>Frais de dossier</dt><dd>{{ euros(p.fraisDossier) }}</dd>
        <dt>Garantie (estimation)</dt><dd>{{ euros(p.fraisGarantie) }}</dd>
        <dt>Total à prévoir, avec l’apport</dt><dd><strong>{{ euros(p.aPrevoir) }}</strong></dd>
      </dl>
    </ng-template>
    <ng-template #pret let-p>
      <dl data-test="pret">
        <dt>Durée de remboursement</dt><dd>{{ p.dureeAns }} ans{{ p.decalageMois ? ', après ' + p.decalageMois + ' mois de décalage' : '' }}</dd>
        @if (p.mensualitePendant !== null) {
          <dt>Par mois, pendant les {{ p.decalageMois }} mois de décalage</dt><dd><strong>{{ euros(p.mensualitePendant) }}</strong></dd>
          <dt>Par mois, ensuite</dt><dd><strong>{{ euros(p.mensualite) }}</strong></dd>
        } @else { <dt>Par mois, assurance comprise</dt><dd><strong>{{ euros(p.mensualite) }}</strong></dd> }
        <dt>Coût total du prêt</dt><dd><strong>{{ euros(p.coutTotal) }}</strong></dd>
        <dt>TAEG</dt><dd>{{ taux(p.taegPct) }}{{ estimation() }}</dd>
        <dt>Taux du prêt</dt><dd>{{ taux(p.tauxNominalPct) }}</dd>
        <dt>Assurance, par mois</dt><dd>{{ euros(p.assuranceMensuelle) }}</dd>
        <dt>Taux annuel de l’assurance (sa part dans le TAEG)</dt><dd>{{ taux(p.tauxAnnuelAssurancePct) }}{{ estimation() }}</dd>
        <dt>Taux d’usure (maximum autorisé)</dt><dd>{{ taux(p.tauxUsurePct) }}</dd>
        <dt>Jour de prélèvement</dt><dd>{{ p.jourPrelevement ? 'Le ' + p.jourPrelevement + ' du mois' : 'À choisir' }}</dd>
      </dl>
    </ng-template>
  `,
  styles: STYLE_SIMULATEUR + `
    :host { display: grid; grid-template-columns: minmax(0, 1fr); gap: 12px; } p { margin: 0; } h3 { margin: 10px 0 0; }
    .colonnes { grid-template-columns: repeat(auto-fit, minmax(min(100%, 280px), 1fr)); } .colonnes h3 { margin: 0 0 8px; }
    .btn { justify-self: start; max-width: 100%; } ul { margin: 0; padding-left: 20px; } [tabindex="-1"]:focus { outline: none; }
    .durees { list-style: none; padding: 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 210px), 1fr)); gap: 12px; }
    .durees li { min-width: 0; display: grid; gap: 8px; align-content: start; border: 1px solid #e5eaf3; border-radius: 12px; padding: 12px 14px; } .durees .choisie { border: 2px solid #0b2545; }
    .durees dd { white-space: nowrap; }
    .plus-tard { display: grid; gap: 6px; } .ancien { display: grid; gap: 12px; border: 1px solid #e5eaf3; border-radius: 12px; padding: 14px; } .ancien h3 { margin: 0; }
    @media (max-width: 420px) { dl { grid-template-columns: minmax(0, 1fr); gap: 2px; } dd { margin-bottom: 8px; } }
  `,
})
export class EtapePlan implements OnInit {
  private readonly service = inject(DossierImmoService);
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly fin = inject(DestroyRef);

  readonly dossierId = input.required<number>();
  /** Lecture seulement, sans bouton : la page affiche déjà la raison. */
  readonly compteCloture = input(false);
  /** Dossier à jour : version, durée et dates changent avec le plan. */
  readonly lu = output<Dossier>();
  readonly aller = output<CleEtape>();

  protected readonly euros = eurosAuCentime;
  protected readonly taux = pourcentage;
  protected readonly jour = (date: string) => dateLongue(date.slice(0, 10));
  protected readonly durees = DUREES;
  protected readonly decalages = DECALAGES;
  protected readonly jours = JOURS;

  protected readonly vue = signal<Plan | null>(null);
  private readonly assurance = signal<ResumeAssurance | null>(null);
  protected readonly estimation = computed(() => siEstimation(this.assurance()?.type));
  /** CU-606 : quelle assurance est dans ce calcul. */
  protected readonly phraseAssurance = computed(() => {
    const a = this.assurance();
    if (!a?.type) {
      return 'Calcul avec une caution et l’assurance de la banque. Estimation : vous choisirez votre assurance à la prochaine étape et votre garantie plus tard.';
    }
    if (a.aRevoir) {
      return 'Calcul avec une caution. Votre assurance confirmée est à revoir à l’étape « Mon assurance » : son coût ci-dessus est une estimation.';
    }
    return a.type === 'BANQUE'
      ? 'Calcul avec une caution et l’assurance de la banque, que vous avez confirmée.'
      : `Calcul avec une caution et votre assurance confirmée : ${a.nomAssureur}. Pour les autres durées, son coût par mois est une estimation.`;
  });
  protected readonly duree = signal('');
  protected readonly decalage = signal('0');
  protected readonly jourChoisi = signal('');
  protected readonly refus = signal<Record<string, string>>({});
  protected readonly message = signal('');
  protected readonly conflit = signal(false);
  protected readonly envoi = signal(false);
  protected readonly annonce = signal('');
  private version = 0;

  /** Choix différents de ceux du plan affiché : à recalculer avant de valider, et question avant de quitter l'étape. */
  readonly modifiee = computed(() => {
    const p = this.vue()?.plan;
    return !!p && !this.vue()!.lecture && (this.duree() !== String(p.dureeAns) || this.decalage() !== String(p.decalageMois) || this.jourChoisi() !== String(p.jourPrelevement ?? ''));
  });

  ngOnInit(): void {
    // Compte clôturé : ce plan s'affiche tout seul en bas de la page, une panne n'y attire pas la cliente.
    this.appeler(this.service.plan(this.dossierId()), undefined, !this.compteCloture());
  }

  protected recharger(): void {
    this.message.set('');
    this.appeler(this.service.plan(this.dossierId()), () => this.viser(ETAT));
  }

  protected mettreAJour(event: Event): void {
    event.preventDefault();
    if (this.envoi()) {
      return;
    }
    const nombre = (texte: string) => (texte ? Number(texte) : null);
    const choix = { dureeAns: nombre(this.duree()), decalageMois: nombre(this.decalage()), jourPrelevement: nombre(this.jourChoisi()) };
    this.appeler(this.service.choisirPlan(this.dossierId(), this.version, choix), (v) => {
      this.annonce.set(`Plan mis à jour. ${this.resume(v.plan!)}`);
      this.viser(PRET);
    });
  }

  protected valider(p: ContenuPlan): void {
    if (this.envoi()) {
      return;
    }
    if (this.modifiee()) {
      this.message.set(A_METTRE_A_JOUR);
      this.viser(ERREUR);
      return;
    }
    this.appeler(this.service.validerPlan(this.dossierId(), this.version, p), () => {
      this.annonce.set('Votre plan est validé.');
      this.viser('[data-test="etat-plan"]');
    });
  }

  private appeler(demande: Observable<EnsemblePlan>, suite: (v: Plan) => void = () => undefined, viserErreur = true): void {
    this.envoi.set(true);
    this.annonce.set('');
    demande.pipe(takeUntilDestroyed(this.fin)).subscribe({
      next: (e) => {
        this.afficher(e);
        this.refus.set({});
        this.message.set('');
        suite(e.plan);
      },
      error: (r: HttpErrorResponse) => this.echec(r, viserErreur),
    });
  }

  private afficher({ dossier, plan }: EnsemblePlan): void {
    this.envoi.set(false);
    this.conflit.set(false);
    this.version = dossier.version;
    this.vue.set(plan);
    this.assurance.set(dossier.assurance);
    if (plan.plan) {
      this.duree.set(String(plan.plan.dureeAns));
      this.decalage.set(String(plan.plan.decalageMois));
      this.jourChoisi.set(String(plan.plan.jourPrelevement ?? ''));
    }
    this.lu.emit(dossier);
  }

  private echec(r: HttpErrorResponse, viserErreur: boolean): void {
    this.envoi.set(false);
    const champs = r.error?.champs ?? {};
    this.refus.set(champs);
    if (Object.keys(champs).length) {
      this.message.set('');
      this.viser('[aria-invalid="true"]');
      return;
    }
    this.conflit.set(r.status === 412);
    this.message.set(r.error?.message ?? IMPOSSIBLE);
    if (viserErreur) {
      this.viser(ERREUR);
    }
    // Taux changés ou confirmation à refaire : le plan à jour s'affiche, le message reste.
    if (r.status === 409 && this.vue()) {
      this.service.plan(this.dossierId()).pipe(takeUntilDestroyed(this.fin)).subscribe({
        next: (e) => {
          this.afficher(e);
          this.viser(ERREUR); // le plan relu change la hauteur de la page
        },
        error: () => undefined,
      });
    }
  }

  private resume(p: ContenuPlan): string {
    const mois = p.mensualitePendant === null ? `${this.euros(p.mensualite)} par mois` : `${this.euros(p.mensualitePendant)} par mois pendant ${p.decalageMois} mois, puis ${this.euros(p.mensualite)}`;
    return `${mois}. Coût total ${this.euros(p.coutTotal)}, TAEG ${this.taux(p.taegPct)}${this.estimation()}.`;
  }

  /** Focus au milieu de l'écran : jamais sous l'en-tête fixe, dont la hauteur change avec la largeur. */
  private viser(selecteur: string): void {
    afterNextRender(
      () => {
        const cible = this.hote.nativeElement.querySelector<HTMLElement>(selecteur);
        cible?.focus({ preventScroll: true });
        cible?.scrollIntoView?.({ block: 'center' });
      },
      { injector: this.injector },
    );
  }
}
