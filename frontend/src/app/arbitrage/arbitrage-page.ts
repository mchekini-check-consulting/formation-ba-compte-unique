import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { LIBELLE_MODE, Produit } from '../gestion/gestion';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { Mention } from '../pedagogie/mention';
import { lireMontant } from '../souscription/souscription-page';
import { jourMois, montant } from '../suivi/suivi';
import { SupportEligible } from '../supports/supports';
import {
  Arbitrage, ArbitrageService, DemandeArbitrage, PreparationArbitrage, SupportDepart, messageDisponible, messageMinimum,
  messageReste,
} from './arbitrage';

type Etape = 'saisie' | 'recapitulatif' | 'confirmation';

const NOMS: Record<Produit, string> = { PER: 'PER', AV: 'Assurance vie' };
const FONDS_EUROS = 'Fonds en euros';
/** Refus du serveur pour un profil à compléter ou à revalider (Arbitrages.PROFIL_A_VALIDER). */
const PROFIL_A_VALIDER = 'Votre profil doit être validé pour investir en unités de compte';

// AV-08 (CU-339) et PER-12 (CU-319) : « Arbitrer » (?contrat=<numéro>), un seul parcours pour les deux produits.
// Saisie (support de départ et son disponible, support d'arrivée, montant ou « Tout arbitrer ») → récapitulatif (rien
// n'est enregistré) → confirmation sans code SMS (décision PO 5), avec le lien « Suivre mon contrat ». Gestion pilotée
// ou sous mandat : pas de saisie, lien « Mon mode de gestion » (décision PO 2). Refus du serveur affichés mot pour mot.
@Component({
  selector: 'app-arbitrage-page',
  imports: [RouterLink, ErreurChamp, Mention],
  template: `
    <div class="page arbitrage">
      <h1>Arbitrer</h1>
      @if (chargement()) {
        <p data-test="chargement">Chargement…</p>
      } @else if (!preparation()) {
        <section class="carte" data-test="echec-chargement">
          <p class="alerte" role="alert" data-test="erreur">{{ erreur() }}</p>
          <button class="btn p" type="button" data-test="reessayer" (click)="charger()">Réessayer</button>
        </section>
      } @else {
        @if (preparation(); as p) {
        @if (erreur()) {
          <p class="alerte" role="alert" data-test="erreur">{{ erreur() }}</p>
          @if (erreur() === profilAValider) {
            <a data-test="lien-profil" routerLink="/profil">Compléter ou revalider mon profil</a>
          }
        }
        @if (!p.ouvert) {
          <section class="carte" data-test="gestion-non-libre">
            <h2>{{ nom(p.produit) }} · {{ p.numeroContrat }}</h2>
            <p class="info">L'arbitrage est réservé à la gestion libre. Votre contrat est en gestion {{ mode(p) }} : votre épargne est arbitrée pour vous. Pour arbitrer vous-même, changez de mode de gestion.</p>
            <a class="btn p" data-test="lien-gestion" routerLink="/gestion" [queryParams]="{ produit: p.produit, contrat: p.numeroContrat }">Mon mode de gestion</a>
          </section>
        } @else {
          @switch (etape()) {
            @case ('saisie') {
              <form class="carte" data-test="etape-saisie" (submit)="continuer($event)">
                <h2>{{ nom(p.produit) }} · {{ p.numeroContrat }}</h2>
                @if (!p.departs.length) {
                  <p data-test="aucun-support">Vous n'avez pas encore d'épargne à arbitrer sur ce contrat.</p>
                } @else {
                  <label>Support de départ
                    <select id="depart" data-test="depart" (change)="choisirDepart(valeur($event))">
                      <option value="" [selected]="!depart()">Choisissez un support</option>
                      @for (d of p.departs; track d.codeSupport) {
                        <option [value]="d.codeSupport" [selected]="depart()?.codeSupport === d.codeSupport">{{ d.nom }} · disponible {{ euros(d.disponible) }}</option>
                      }
                    </select>
                  </label>
                  @if (depart(); as d) {
                    <p data-test="disponible">Montant disponible : <span class="montant">{{ euros(d.disponible) }}</span>@if (d.ordreEnCours) { (un ordre est déjà en cours sur ce support)}</p>
                  }
                  <label>Support d'arrivée
                    <select id="arrivee" data-test="arrivee" (change)="arriveeChoisie.set(valeur($event))">
                      <option value="" [selected]="!arrivee()">Choisissez un support</option>
                      @if (depart() && !depart()!.fondsEuros) {
                        <option [value]="p.codeFondsEuros" [selected]="arrivee() === p.codeFondsEuros">{{ fondsEuros }}</option>
                      }
                      @for (s of arrivees(); track s.codeIsin) {
                        <option [value]="s.codeIsin" [selected]="arrivee() === s.codeIsin">{{ s.nom }} — risque {{ s.niveauRisque }}/7{{ s.nonCote ? ' — non coté' : '' }}</option>
                      }
                    </select>
                  </label>
                  @if (p.messageArrivees) {
                    <p class="info" data-test="message-arrivees">{{ p.messageArrivees }}</p>
                    @if (p.messageArrivees === profilAValider) {
                      <a data-test="lien-profil" routerLink="/profil">Compléter ou revalider mon profil</a>
                    }
                  }
                  @if (supportArrivee(); as s) {
                    <dl class="detail" data-test="detail-arrivee">
                      <dt>Niveau de risque</dt><dd>{{ s.niveauRisque }}/7</dd>
                      <dt>Frais du support</dt><dd>{{ pourcent(s.fraisSupportPct) }} par an</dd>
                      <dt>Dernière valeur liquidative</dt><dd><span class="montant">{{ euros(s.valeurLiquidative) }}</span> au {{ jour(s.dateVl) }}</dd>
                    </dl>
                    <app-mention cle="perte-capital-uc" />
                    @if (s.nonCote) {
                      <app-mention cle="non-cote" />
                    }
                  }
                  <a data-test="comparer" routerLink="/supports" [queryParams]="{ produit: p.produit }" target="_blank" rel="noopener">Comparer les supports disponibles (nouvel onglet)</a>
                  <label class="case"><input type="checkbox" data-test="tout" [checked]="totalite()" [disabled]="disponibleNul()" (change)="totalite.set(coche($event))" /> Tout arbitrer (le montant disponible)</label>
                  <label>Montant à arbitrer
                    <input id="montant" data-test="montant" inputmode="decimal" [value]="totalite() ? disponibleSaisi() : saisie()" [disabled]="totalite() || disponibleNul()" (input)="saisie.set(valeur($event))"
                      [attr.aria-invalid]="!!messageMontant()" [attr.aria-describedby]="messageMontant() ? 'montant-erreur' : null" />
                  </label>
                  <app-erreur-champ pour="montant" data-test="erreur-montant" [message]="messageMontant()" />
                  @if (inviterTotalite()) {
                    <button class="lien" type="button" data-test="arbitrer-totalite" (click)="totalite.set(true)">Arbitrer la totalité</button>
                  }
                  <button class="btn p" type="submit" data-test="continuer" [disabled]="!peutContinuer() || envoi()">Continuer</button>
                }
              </form>
            }
            @case ('recapitulatif') {
              @if (arbitrage(); as a) {
                <section class="carte" data-test="recapitulatif">
                  <h2>Récapitulatif</h2>
                  <dl>
                    <dt>Contrat</dt><dd>{{ nom(a.produit) }} · {{ a.numeroContrat }}</dd>
                    <dt>Support de départ</dt><dd data-test="recap-depart">{{ a.nomDepart }}</dd>
                    <dt>Support d'arrivée</dt><dd data-test="recap-arrivee">{{ a.nomArrivee }}</dd>
                    <dt>Montant</dt><dd data-test="recap-montant"><span class="montant">{{ euros(a.montant) }}</span>@if (a.estimation) { (estimation)}@if (a.totalite) { · totalité du disponible}</dd>
                    <dt>Frais</dt><dd data-test="recap-frais"><span class="montant">{{ euros(a.frais) }}</span> (gratuit)</dd>
                    <dt>Date d'exécution prévue</dt><dd data-test="recap-date">{{ a.aPartirDu ? 'à partir du ' : '' }}{{ jour(a.dateExecutionPrevue) }}</dd>
                    <dt>Délai</dt><dd data-test="recap-delai">Exécution {{ a.delai }}</dd>
                  </dl>
                  @if (a.estimation) {
                    <p class="info" data-test="mention-estimation">Le montant est une estimation : le montant exact sera connu à la valeur liquidative de la vente.@if (deuxUc(a)) { L'achat se fera à la valeur liquidative suivante, avec le montant réellement obtenu.}</p>
                  }
                  @if (a.ordreEnCours) {
                    <p class="info" data-test="mention-ordre-en-cours">Un ordre est déjà en cours sur ce support : l'arbitrage porte sur le montant disponible. Un petit reste est possible ; vous pourrez l'arbitrer ensuite avec « Tout arbitrer », même s'il vaut moins de {{ euros(p.minimum) }}.</p>
                  }
                  <div class="boutons">
                    <button class="btn o" type="button" data-test="modifier" (click)="modifier()">Modifier</button>
                    <button class="btn p" type="button" data-test="confirmer" [disabled]="envoi()" (click)="confirmer()">Confirmer l'arbitrage</button>
                  </div>
                </section>
              }
            }
            @case ('confirmation') {
              @if (arbitrage(); as a) {
                <section class="carte" data-test="confirmation">
                  <h2>Votre arbitrage est enregistré</h2>
                  <p>Arbitrage de <span class="montant">{{ euros(a.montant) }}</span>@if (a.estimation) { (estimation)} de {{ a.nomDepart }} vers {{ a.nomArrivee }}.
                    Exécution prévue {{ a.aPartirDu ? 'à partir du' : 'le' }} <span data-test="confirmation-date">{{ jour(a.dateExecutionPrevue) }}</span>, {{ a.delai }}.</p>
                  <p>Il apparaît dans « Mes arbitrages » de votre contrat.</p>
                  <a class="btn p" data-test="suivre" routerLink="/suivi" [queryParams]="{ contrat: a.numeroContrat }">Suivre mon contrat</a>
                </section>
              }
            }
          }
        }
        }
      }
    </div>
  `,
  styles: `
    .arbitrage { display: grid; gap: 16px; }
    form, .carte { display: grid; gap: 12px; justify-items: start; }
    /* minmax(0, 1fr) et width: 100 % : une liste aux noms longs tient dans la carte (320 px), sans élargir la page. */
    .arbitrage, form, .carte { grid-template-columns: minmax(0, 1fr); }
    label { display: grid; gap: 4px; font-weight: 700; width: 100%; min-width: 0; }
    select { width: 100%; min-width: 0; }
    input:not([type=checkbox]) { max-width: 100%; }
    .case { display: flex; gap: 8px; align-items: center; font-weight: 400; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
    dt { font-weight: 700; }
    dd { margin: 0; }
    .montant { white-space: nowrap; }
    .boutons { display: flex; flex-wrap: wrap; gap: 8px; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .info { padding: 10px 14px; border-radius: 10px; background: #eef6ff; }
    @media (max-width: 480px) { dl { grid-template-columns: 1fr; gap: 2px; } dd { margin-bottom: 8px; } }
  `,
})
export class ArbitragePage {
  private readonly service = inject(ArbitrageService);
  private readonly contrat = inject(ActivatedRoute).snapshot.queryParamMap.get('contrat') ?? '';
  /** Un identifiant par arbitrage : un double envoi n'enregistre qu'un ordre (critère 9). */
  private readonly id = crypto.randomUUID();

  protected readonly chargement = signal(true);
  protected readonly preparation = signal<PreparationArbitrage | null>(null);
  protected readonly etape = signal<Etape>('saisie');
  protected readonly departChoisi = signal('');
  protected readonly arriveeChoisie = signal('');
  protected readonly saisie = signal('');
  protected readonly totalite = signal(false);
  protected readonly arbitrage = signal<Arbitrage | null>(null);
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');

  protected readonly fondsEuros = FONDS_EUROS;
  protected readonly profilAValider = PROFIL_A_VALIDER;
  protected readonly euros = montant;
  protected readonly jour = jourMois;

  protected readonly depart = computed<SupportDepart | null>(
    () => this.preparation()?.departs.find((d) => d.codeSupport === this.departChoisi()) ?? null,
  );
  /** UC éligibles, sans le support de départ (précision PO 3), dans l'ordre de « Supports disponibles ». */
  protected readonly arrivees = computed<SupportEligible[]>(
    () => this.preparation()?.arrivees.filter((s) => s.codeIsin !== this.departChoisi()) ?? [],
  );
  /** Support d'arrivée encore possible pour le départ choisi (vide sinon). */
  protected readonly arrivee = computed(() => {
    const code = this.arriveeChoisie();
    const p = this.preparation();
    const fe = code !== '' && code === p?.codeFondsEuros && !this.depart()?.fondsEuros;
    return fe || this.arrivees().some((s) => s.codeIsin === code) ? code : '';
  });
  protected readonly supportArrivee = computed(() => this.arrivees().find((s) => s.codeIsin === this.arrivee()) ?? null);
  protected readonly disponibleNul = computed(() => this.depart()?.disponible === 0);
  /** « Tout arbitrer » coché : le champ montre le disponible (pas l'ancienne saisie). */
  protected readonly disponibleSaisi = computed(() => this.depart()?.disponible.toFixed(2).replace('.', ',') ?? '');
  private readonly montantSaisi = computed(() => lireMontant(this.saisie().trim()));
  /** Règles du minimum, du disponible et du reste (le serveur les refait) ; vide si la saisie est valable ou vide. */
  protected readonly messageMontant = computed(() => {
    const d = this.depart();
    const p = this.preparation();
    if (!d || !p) {
      return '';
    }
    if (d.disponible === 0) {
      return messageDisponible(0);
    }
    if (this.totalite() || this.saisie().trim() === '') {
      return '';
    }
    const valeur = this.montantSaisi();
    if (Number.isNaN(valeur) || valeur <= 0) {
      return 'Saisissez un montant en euros et centimes.';
    }
    if (Math.round(valeur * 100) === Math.round(d.disponible * 100)) {
      return ''; // égal au disponible : vaut « Tout arbitrer », même sous le minimum
    }
    if (valeur < p.minimum) {
      return messageMinimum(p.minimum);
    }
    if (valeur > d.disponible) {
      return messageDisponible(d.disponible);
    }
    const reste = Math.round((d.disponible - valeur) * 100);
    return reste > 0 && reste < Math.round(p.minimum * 100) ? messageReste(p.minimum) : '';
  });
  protected readonly inviterTotalite = computed(() => {
    const p = this.preparation();
    return !!p && this.messageMontant() === messageReste(p.minimum);
  });
  protected readonly peutContinuer = computed(
    () =>
      !!this.depart() &&
      this.arrivee() !== '' &&
      !this.disponibleNul() &&
      this.messageMontant() === '' &&
      (this.totalite() || this.saisie().trim() !== ''),
  );

  constructor() {
    this.charger();
  }

  protected charger(): void {
    this.chargement.set(true);
    this.erreur.set('');
    this.service.preparer(this.contrat).subscribe({
      next: (p) => {
        this.preparation.set(p);
        this.chargement.set(false);
      },
      error: (refus: HttpErrorResponse) => {
        this.refuser(refus);
        this.chargement.set(false);
      },
    });
  }

  protected nom(produit: Produit): string {
    return NOMS[produit];
  }

  protected mode(p: PreparationArbitrage): string {
    return LIBELLE_MODE[p.mode].toLowerCase();
  }

  protected pourcent(valeur: number): string {
    return `${valeur.toLocaleString('fr-FR', { maximumFractionDigits: 2 })}\u00a0%`;
  }

  protected deuxUc(a: Arbitrage): boolean {
    const fe = this.preparation()?.codeFondsEuros;
    return a.supportDepart !== fe && a.supportArrivee !== fe;
  }

  protected choisirDepart(code: string): void {
    this.departChoisi.set(code);
    this.totalite.set(false);
  }

  protected continuer(event: Event): void {
    event.preventDefault();
    if (this.peutContinuer() && !this.envoi()) {
      this.appeler(this.service.recapituler(this.demande()), 'recapitulatif');
    }
  }

  protected confirmer(): void {
    if (!this.envoi()) {
      this.appeler(this.service.demander(this.demande()), 'confirmation');
    }
  }

  protected modifier(): void {
    this.erreur.set('');
    this.etape.set('saisie');
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected coche(event: Event): boolean {
    return (event.target as HTMLInputElement).checked;
  }

  private demande(): DemandeArbitrage {
    return {
      id: this.id,
      numeroContrat: this.preparation()!.numeroContrat,
      supportDepart: this.departChoisi(),
      supportArrivee: this.arrivee(),
      montant: this.totalite() ? null : this.montantSaisi(),
      totalite: this.totalite(),
    };
  }

  private appeler(appel: ReturnType<ArbitrageService['demander']>, suite: Etape): void {
    this.envoi.set(true);
    this.erreur.set('');
    appel.subscribe({
      next: (a) => {
        this.envoi.set(false);
        this.arbitrage.set(a);
        this.etape.set(suite);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.refuser(refus);
        // Refus à la confirmation (profil, PPE, support, disponible changés) : retour à la saisie, choix conservés.
        this.etape.set('saisie');
      },
    });
  }

  private refuser(refus: HttpErrorResponse): void {
    this.erreur.set(refus.error?.message ?? 'Votre demande n’a pas pu être enregistrée. Réessayez.');
  }
}
