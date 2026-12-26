import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Observable, catchError, forkJoin, of } from 'rxjs';
import { GestionService, LIBELLE_MODE, LigneContrat, Produit, ouvertLe } from '../gestion/gestion';
import { EstimationFiscaleBloc } from '../fiscalite/estimation-fiscale';
import { LIVRET_A_INDISPONIBLE, LivretAService, MonLivretA } from '../livret-a/livret-a';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { SignatureSms } from '../signature/signature-sms';
import { lireMontant } from '../souscription/souscription-page';
import { jourMois, montant } from '../suivi/suivi';
import { SupportEligible, SupportsService } from '../supports/supports';
import { Repartition, SaisieRepartition } from './saisie-repartition';
import {
  MESSAGE_MINIMUM, MINIMUM, PreparationVersement, VersementLibre, VersementLibreService,
} from './versement-libre';

type Etape = 'choix' | 'montant' | 'recapitulatif' | 'confirmation';
type ZoneErreur = 'page' | 'montant' | 'code';

/** Source que le serveur n'a pas pu lire. */
const ILLISIBLE = 'illisible' as const;
const NOMS: Record<Produit, string> = { PER: 'PER', AV: 'Assurance vie' };

// AV-03 (CU-332) et PER-05 (CU-350) : « Verser sur mon contrat » (?contrat=<numéro>), décisions PO du 02/12/2026.
// V1 : montant → récapitulatif (compte débité, répartition, date d'investissement prévue, « Sans frais ») → signature
// par code SMS (composant partagé avec la souscription) → confirmation, avec le lien « Suivre mon contrat ». Rien n'est
// débité avant un code valide. V2 : 60 € minimum, contrôlé ici et par le serveur. Sans contrat dans l'adresse (action
// rapide « Verser ») : la cliente choisit d'abord son contrat, ou son Livret A qui a sa propre page (CU-710). Refus du serveur affichés mot pour mot.
@Component({
  selector: 'app-versement-libre-page',
  imports: [RouterLink, ErreurChamp, SignatureSms, EstimationFiscaleBloc, SaisieRepartition],
  template: `
    <div class="page versement-libre">
      <h1>{{ contrat ? 'Verser sur mon contrat' : 'Verser' }}</h1>
      @if (chargement()) {
        <p data-test="chargement">Chargement…</p>
      } @else if (echecChargement()) {
        <!-- Recette PO du 04/12/2026 : une erreur au chargement n'affiche que le message et « Réessayer ». -->
        <section class="carte" data-test="echec-chargement">
          <p class="alerte" role="alert" data-test="erreur-page">{{ erreur() }}</p>
          <button class="btn p" type="button" data-test="reessayer" (click)="charger()">Réessayer</button>
        </section>
      } @else {
        @if (erreur() && zoneErreur() === 'page') {
          <p class="alerte" role="alert" data-test="erreur-page">{{ erreur() }}</p>
        }
        @switch (etape()) {
          @case ('choix') {
            <!-- CU-710 : Livret A et contrats lus séparément ; une erreur de lecture n'affiche jamais « aucun produit ». -->
            <section class="carte" data-test="choix-contrat">
              <h2 id="choix" tabindex="-1">Où voulez-vous verser ?</h2>
              @if (livretIllisible()) {
                <p class="alerte" role="alert" data-test="livret-indisponible">{{ livretIndisponible }}</p>
              }
              @if (contratsIllisibles()) {
                <p class="alerte" role="alert" data-test="contrats-indisponibles">Vos contrats sont momentanément indisponibles.</p>
              }
              @if (livret() || contrats().length) {
                <ul class="contrats">
                  @if (livret(); as l) {
                    <li><a class="btn o" routerLink="/mon-livret-a" data-test="livret-a">Livret A · {{ l.numero }}@if (l.plafondAtteint) { · Plafond atteint}</a></li>
                  }
                  @for (c of contrats(); track c.numeroContrat) {
                    <li><a class="btn o" routerLink="/versement-libre" [queryParams]="{ contrat: c.numeroContrat }">{{ nom(c.produit) }} · {{ c.numeroContrat }}, {{ ouvertLe(c.produit, c.ouvertLe) }}</a></li>
                  }
                </ul>
              } @else if (!livretIllisible() && !contratsIllisibles()) {
                <p data-test="aucun-produit">Vous n'avez pas encore de produit d'épargne.</p>
                <a class="btn p" routerLink="/espace" fragment="epargne">Voir les produits à souscrire</a>
              }
              @if (livretIllisible() || contratsIllisibles()) {
                <button class="btn p" type="button" data-test="reessayer" (click)="reessayer()">Réessayer</button>
              }
            </section>
          }
          @case ('montant') {
            @if (preparation(); as p) {
              <form class="carte" data-test="etape-montant" (submit)="continuer($event)">
                <h2>{{ nom(p.produit) }} · {{ p.numeroContrat }}</h2>
                <p>Prélevé sur votre compte courant Hi-Tech Bank <span class="compte">{{ p.compte }}</span>
                  (solde : <span class="montant">{{ euros(p.soldeCentimes / 100) }}</span>).</p>
                <label>Montant du versement (60 € minimum)
                  <input id="montant" data-test="montant" inputmode="decimal" [value]="saisie()" (input)="saisie.set(valeur($event))"
                    [attr.aria-invalid]="!!messageMontant()" [attr.aria-describedby]="messageMontant() ? 'montant-erreur' : null" />
                </label>
                <app-erreur-champ pour="montant" data-test="erreur-montant" [message]="messageMontant()" />
                @if (etatLibre(); as e) {
                  <fieldset class="repartition" data-test="repartition-libre">
                    <legend>Répartition de votre versement</legend>
                    @if (!e.profilValide) {
                      <p class="info" data-test="profil-a-revalider">Votre profil investisseur est à revalider : votre versement est placé sur le fonds en euros. <a routerLink="/profil" data-test="mettre-a-jour-profil">Mettez à jour votre profil</a> pour choisir vos supports.</p>
                    } @else {
                      <app-saisie-repartition [etat]="repartition" [supports]="supports()" />
                    }
                  </fieldset>
                }
                <button class="btn p" type="submit" data-test="continuer" [disabled]="!peutContinuer() || envoi()">Continuer</button>
              </form>
            }
          }
          @case ('recapitulatif') {
            @if (versement(); as v) {
              <section class="carte" data-test="recapitulatif">
                <h2>Récapitulatif</h2>
                <dl>
                  <dt>Contrat</dt><dd>{{ nom(v.produit) }} · {{ v.numeroContrat }} · gestion {{ mode(v) }}</dd>
                  <dt>Montant</dt><dd data-test="recap-montant"><span class="montant">{{ euros(v.montant) }}</span>
                    <button class="lien" type="button" data-test="modifier" (click)="modifier()">Modifier</button></dd>
                  <dt>Compte débité</dt><dd data-test="recap-compte">Compte courant Hi-Tech Bank <span class="compte">{{ v.compte }}</span></dd>
                  <dt>Date d'investissement prévue</dt><dd data-test="recap-date">{{ jour(v.dateInvestissementPrevue) }}</dd>
                  <dt>Frais</dt><dd data-test="sans-frais">Sans frais</dd>
                  @if (v.nonDeductible) {
                    <dt>Fiscalité</dt><dd data-test="non-deductible">Non déductible du revenu</dd>
                  }
                </dl>
                <table role="table" data-test="repartition">
                  <caption>Répartition de votre versement</caption>
                  <thead><tr role="row"><th role="columnheader" scope="col">Support</th>@if (avecParts(v)) {<th role="columnheader" scope="col">Part</th>}<th role="columnheader" scope="col">Montant</th></tr></thead>
                  <tbody>
                    @for (l of v.repartition; track l.codeSupport) {
                      <tr role="row"><td role="cell">{{ l.nom }}@if (l.nonCote) {{{ ' ' }}<span class="etiquette">non coté</span>}</td>@if (avecParts(v)) {<td role="cell" data-test="recap-part">{{ l.partPct === null || l.partPct === undefined ? '' : pourcent(l.partPct) }}</td>}<td role="cell" class="montant">{{ euros(l.montant) }}</td></tr>
                    }
                  </tbody>
                </table>
                <app-estimation-fiscale [estimation]="v.estimationFiscale" />
              </section>
              <section class="carte" data-test="signature">
                <h2>Signer mon versement</h2>
                <app-signature-sms [codeEnvoye]="!!v.codeEnvoyeLe" [envoi]="envoi()" [erreur]="zoneErreur() === 'code' ? erreur() : ''"
                  libelleSigner="Signer et verser" (codeDemande)="envoyerCode()" (signe)="signer($event)" />
                @if (message()) {
                  <p class="info" role="status" data-test="message">{{ message() }}</p>
                }
              </section>
            }
          }
          @case ('confirmation') {
            @if (versement(); as v) {
              <section class="carte" data-test="confirmation">
                <h2>Votre versement est enregistré</h2>
                <p>Versement de <span class="montant">{{ euros(v.montant) }}</span> sur votre {{ nom(v.produit) }} {{ v.numeroContrat }},
                  prélevé sur votre compte courant. Investissement prévu le {{ jour(v.dateInvestissementPrevue) }}.</p>
                <p>Il apparaît dans « En cours » jusqu'à son investissement.</p>
                <app-estimation-fiscale [estimation]="v.estimationFiscale" />
                <a class="btn p" data-test="suivre" routerLink="/suivi" [queryParams]="{ contrat: v.numeroContrat }">Suivre mon contrat</a>
              </section>
            }
          }
        }
      }
    </div>
  `,
  styles: `
    .versement-libre { display: grid; gap: 16px; }
    form, .carte { display: grid; gap: 12px; justify-items: start; }
    label { display: grid; gap: 4px; font-weight: 700; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
    dt { font-weight: 700; }
    dd { margin: 0; }
    table { border-collapse: collapse; min-width: 280px; }
    caption { text-align: left; font-weight: 700; padding-bottom: 6px; }
    th, td { text-align: left; padding: 4px 12px 4px 0; border-bottom: 1px solid #eef1f5; }
    .montant, .compte { white-space: nowrap; }
    .etiquette { font-size: 12px; padding: 1px 6px; border-radius: 6px; background: #f2f4f7; }
    .contrats { list-style: none; padding: 0; margin: 0; display: grid; gap: 8px; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .info { padding: 10px 14px; border-radius: 10px; background: #eef6ff; }
    .repartition { display: grid; gap: 8px; border: 1px solid #eef1f5; border-radius: 10px; padding: 12px 16px; }
    legend { font-weight: 700; }
    /* CU-568 : sur téléphone, valeur sous son libellé et répartition en liste, comme au récapitulatif de souscription. */
    @media (max-width: 600px) {
      .versement-libre, form, .carte { grid-template-columns: minmax(0, 1fr); }
      .versement-libre h2 { font-size: 24px; }
      label { grid-template-columns: minmax(0, 1fr); max-width: 100%; }
      input { max-width: 100%; box-sizing: border-box; }
      dl { grid-template-columns: minmax(0, 1fr); gap: 2px; }
      dd { margin-bottom: 8px; }
      thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
      table, caption, tbody { display: block; }
      table { width: 100%; min-width: 0; }
      tbody tr { display: flex; flex-wrap: wrap; justify-content: space-between; padding: 8px 0; border-bottom: 1px solid #eef1f5; }
      tbody tr td { padding: 0; border: 0; }
      tbody tr td:first-child { flex: 0 0 100%; }
    }
  `,
})
export class VersementLibrePage {
  protected readonly ouvertLe = ouvertLe;
  private readonly page: HTMLElement = inject(ElementRef).nativeElement;
  private readonly service = inject(VersementLibreService);
  private readonly gestion = inject(GestionService);
  private readonly catalogue = inject(SupportsService);
  private readonly livrets = inject(LivretAService);
  protected readonly contrat = inject(ActivatedRoute).snapshot.queryParamMap.get('contrat');
  /**
   * Un identifiant par versement : une nouvelle saisie remplace la précédente, un double envoi ne débite qu'une fois.
   * Versement abandonné (code expiré sans signature, PO 03/12/2026) : nouvel identifiant, la tentative suivante crée
   * un nouveau versement.
   */
  private id = crypto.randomUUID();

  protected readonly chargement = signal(true);
  protected readonly etape = signal<Etape>('choix');
  protected readonly contrats = signal<LigneContrat[]>([]);
  protected readonly contratsIllisibles = signal(false);
  /** CU-710 : Livret A de la cliente ; null si elle n'en a pas ou s'il est illisible. */
  protected readonly livret = signal<MonLivretA | null>(null);
  protected readonly livretIllisible = signal(false);
  protected readonly livretIndisponible = LIVRET_A_INDISPONIBLE;
  protected readonly preparation = signal<PreparationVersement | null>(null);
  protected readonly versement = signal<VersementLibre | null>(null);
  protected readonly saisie = signal('');
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  protected readonly message = signal('');
  protected readonly zoneErreur = signal<ZoneErreur>('page');
  /** Chargement du contrat de l'adresse en échec : message et « Réessayer » seulement. */
  protected readonly echecChargement = signal(false);

  // GL-01 (CU-525), décisions PO du 03/12/2026 : répartition d'un versement en gestion libre (interrupteur
  // « repartition-gestion-libre »). Le serveur refait le calcul et fait foi ; ici, les mêmes règles pour guider la saisie.
  protected readonly supports = signal<SupportEligible[]>([]);
  protected readonly etatLibre = computed(() => {
    const etat = this.preparation()?.repartitionLibre;
    return etat?.active ? etat : null;
  });
  private readonly montantVerse = computed(() => {
    const valeur = lireMontant(this.saisie());
    return Number.isNaN(valeur) || valeur < MINIMUM ? null : valeur;
  });
  protected readonly repartition = new Repartition(this.montantVerse, this.etatLibre);

  /** V2 : message sous le champ dès que la saisie est sous le minimum, ou le refus du serveur pour le montant. */
  protected readonly messageMontant = computed(() => {
    const texte = this.saisie().trim();
    const valeur = lireMontant(texte);
    if (texte !== '' && (Number.isNaN(valeur) || valeur < MINIMUM)) {
      return Number.isNaN(valeur) ? 'Saisissez un montant en euros et centimes.' : MESSAGE_MINIMUM;
    }
    return this.zoneErreur() === 'montant' ? this.erreur() : '';
  });
  protected readonly peutContinuer = computed(() => {
    if (this.montantVerse() === null) {
      return false;
    }
    // GL-01 : « Continuer » désactivé tant que la nouvelle répartition est incomplète ou fausse (total, minimum).
    return this.repartition.valide();
  });

  protected readonly euros = montant;
  protected readonly jour = jourMois;

  constructor() {
    this.charger();
  }

  /** CU-710 : les deux lectures sont refaites ; le focus revient sur la question. */
  protected reessayer(): void {
    this.charger(() => setTimeout(() => this.page.querySelector<HTMLElement>('#choix')?.focus()));
  }

  /** Charge le contrat de l'adresse, ou le Livret A et la liste des contrats ; relancé par « Réessayer ». */
  protected charger(ensuite: () => void = () => undefined): void {
    this.chargement.set(true);
    this.echecChargement.set(false);
    this.erreur.set('');
    if (this.contrat) {
      this.service.preparer(this.contrat).subscribe({
        next: (p) => {
          this.preparer(p);
          this.etape.set('montant');
          this.chargement.set(false);
        },
        error: (refus: HttpErrorResponse) => {
          this.refuser(refus, 'page');
          this.echecChargement.set(true);
          this.chargement.set(false);
        },
      });
    } else {
      forkJoin({
        // 404 : pas de Livret A, il n'est pas proposé.
        livret: this.livrets.monLivret().pipe(catchError((refus: HttpErrorResponse) => of(refus.status === 404 ? null : ILLISIBLE))),
        contrats: this.gestion.contrats().pipe(catchError(() => of(ILLISIBLE))),
      }).subscribe(({ livret, contrats }) => {
        this.livretIllisible.set(livret === ILLISIBLE);
        this.livret.set(livret === ILLISIBLE ? null : livret);
        this.contratsIllisibles.set(contrats === ILLISIBLE);
        this.contrats.set(contrats === ILLISIBLE ? [] : contrats);
        this.chargement.set(false);
        ensuite();
      });
    }
  }

  private preparer(p: PreparationVersement): void {
    this.preparation.set(p);
    if (p.repartitionLibre?.active && p.repartitionLibre.profilValide) {
      // CAT-01B : supports éligibles au profil ; en cas d'échec, seul le fonds en euros est proposé.
      this.catalogue.lister(p.produit).subscribe({
        next: (d) => {
          this.supports.set(d.supports);
          this.repartition.viderSupportsAbsents(d.supports);
        },
        error: () => this.supports.set([]),
      });
    }
  }

  protected nom(produit: Produit): string {
    return NOMS[produit];
  }

  protected mode(v: VersementLibre): string {
    return LIBELLE_MODE[v.mode].toLowerCase();
  }

  protected continuer(event: Event): void {
    event.preventDefault();
    if (!this.peutContinuer() || this.envoi()) {
      return;
    }
    this.appeler(this.service.saisir(this.id, this.preparation()!.numeroContrat, lireMontant(this.saisie()), this.etatLibre() ? this.repartition.demande() : null), 'montant', '');
  }

  protected pourcent(valeur: number): string {
    return `${valeur.toLocaleString('fr-FR', { maximumFractionDigits: 2 })}\u00a0%`;
  }

  protected avecParts(v: VersementLibre): boolean {
    return v.repartition.some((l) => l.partPct !== null && l.partPct !== undefined);
  }

  protected modifier(): void {
    this.erreur.set('');
    this.message.set('');
    this.etape.set('montant');
  }

  protected envoyerCode(): void {
    this.appeler(this.service.envoyerCode(this.id), 'code', 'Un code vous a été envoyé par SMS.');
  }

  protected signer(code: string): void {
    this.appeler(this.service.signer(this.id, code), 'code', '');
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  private appeler(appel: Observable<VersementLibre>, zone: ZoneErreur, texte: string): void {
    this.zoneErreur.set(zone);
    this.envoi.set(true);
    this.erreur.set('');
    this.message.set('');
    appel.subscribe({
      next: (v) => {
        this.envoi.set(false);
        this.versement.set(v);
        this.message.set(texte);
        this.etape.set(v.statut === 'SIGNE' ? 'confirmation' : 'recapitulatif');
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.refuser(refus, zone);
      },
    });
  }

  /** Refus du serveur mot pour mot (récapitulatif changé : la cliente le recalcule par « Modifier »). */
  private refuser(refus: HttpErrorResponse, zone: ZoneErreur): void {
    this.erreur.set(refus.error?.message ?? 'Votre demande n’a pas pu être enregistrée. Réessayez.');
    if (refus.status === 410 && this.preparation()) {
      // Versement abandonné : retour à l'étape « montant », montant conservé ; « Continuer » crée un nouveau versement.
      this.id = crypto.randomUUID();
      this.versement.set(null);
      this.message.set('');
      this.zoneErreur.set('page');
      this.etape.set('montant');
      // CU-567 : support retiré ou inadapté : supports et répartition actuelle relus, sans recharger la page.
      this.service.preparer(this.preparation()!.numeroContrat).subscribe({ next: (p) => this.preparer(p), error: () => undefined });
      return;
    }
    if (refus.status === 409 && zone === 'code') {
      // PER-08 (décision F) et GL-01 : versement changé depuis le récapitulatif ; le récapitulatif affiché est rechargé
      // (nouvelle estimation fiscale, code à redemander), le message du serveur reste affiché.
      this.service.consulter(this.id).subscribe({ next: (v) => this.versement.set(v), error: () => undefined });
    }
    // Un refus de profil ou de solde concerne tout le versement : affiché en haut de l'étape « montant ».
    this.zoneErreur.set(refus.status === 409 && zone === 'montant' ? 'page' : zone);
  }
}
