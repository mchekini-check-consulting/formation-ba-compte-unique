import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { messageDisponible } from '../arbitrage/arbitrage';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { SignatureSms } from '../signature/signature-sms';
import { lireMontant } from '../souscription/souscription-page';
import { jourMois, montant } from '../suivi/suivi';
import { OptionFiscale, PreparationRachat, Rachat, RachatService, SOLDE_MINIMUM, messageMinimum } from './rachat';

type Etape = 'saisie' | 'recapitulatif' | 'confirmation';
type Zone = 'page' | 'montant' | 'code';

// AV-11 (CU-340) : « Racheter » (?contrat=<numéro>), assurance vie seulement, dans les trois modes de gestion. Saisie
// (montant brut, un support en gestion libre, impôt au choix avant 8 ans) → récapitulatif estimé → code SMS →
// confirmation. Refus du serveur affichés mot pour mot.
@Component({
  selector: 'app-rachat-page',
  imports: [RouterLink, ErreurChamp, SignatureSms, BoutonFonctionnalite],
  template: `
    <div class="page rachat">
      <h1>Racheter</h1>
      @if (chargement()) {
        <p data-test="chargement">Chargement…</p>
      } @else if (!preparation()) {
        <section class="carte" data-test="echec-chargement">
          <p class="alerte" role="alert" data-test="erreur">{{ erreur() }}</p>
          <button class="btn p" type="button" data-test="reessayer" (click)="charger()">Réessayer</button>
        </section>
      } @else {
        @if (erreur() && zone() === 'page') {
          <p class="alerte" role="alert" data-test="erreur">{{ erreur() }}</p>
        }
        @switch (etape()) {
          @case ('saisie') {
            @if (preparation(); as p) {
              <form class="carte" data-test="etape-saisie" (submit)="continuer($event)">
                <h2>Assurance vie · {{ p.numeroContrat }}</h2>
                <p data-test="disponible">Montant disponible : <span class="montant">{{ euros(p.disponible) }}</span></p>
                @if (p.supports.length > 1) {
                  <label>Où retirer l'argent
                    <select id="support" data-test="support" (change)="changerSupport(valeur($event))">
                      <option value="" [selected]="!support()">Tous mes supports, en proportion</option>
                      @for (s of p.supports; track s.codeSupport) {
                        <option [value]="s.codeSupport" [selected]="support() === s.codeSupport">{{ s.nom }} · disponible {{ euros(s.disponible) }}</option>
                      }
                    </select>
                  </label>
                } @else {
                  <p>Le montant est retiré de tous vos supports, en proportion.</p>
                }
                <label>Montant à racheter, avant impôt et prélèvements ({{ euros(p.minimum) }} minimum)
                  <input id="montant" data-test="montant" inputmode="decimal" [value]="saisie()" (input)="changerMontant(valeur($event))"
                    [attr.aria-invalid]="!!messageMontant()" [attr.aria-describedby]="messageMontant() ? 'montant-erreur' : null" />
                </label>
                <app-erreur-champ pour="montant" data-test="erreur-montant" [message]="messageMontant()" />
                @if (messageMontant() === soldeMinimum) {
                  <app-bouton-fonctionnalite cle="cloture-assurance-vie" classe="btn o" data-test="cloture">Racheter la totalité</app-bouton-fonctionnalite>
                }
                @if (p.optionPossible) {
                  @if (p.optionFixee; as fixee) {
                    <p class="info" data-test="option-fixee">Votre contrat a moins de 8 ans. Pour vos rachats de {{ p.anneeExecution }}, vous avez déjà choisi : {{ libelleOption(fixee) }}.</p>
                  } @else {
                    <fieldset data-test="option-fiscale">
                      <legend>Impôt sur vos gains (contrat de moins de 8 ans)</legend>
                      <label class="choix"><input type="radio" name="option" data-test="option-PFU" [checked]="option() === 'PFU'" (change)="option.set('PFU')" /> Prélèvement forfaitaire : l'impôt est prélevé sur votre rachat</label>
                      <label class="choix"><input type="radio" name="option" data-test="option-BAREME" [checked]="option() === 'BAREME'" (change)="option.set('BAREME')" /> Barème de l'impôt sur le revenu : rien n'est prélevé maintenant, vous déclarez vos gains</label>
                      <p class="aide">Ce premier choix vaut pour tous vos rachats de {{ p.anneeExecution }}.</p>
                    </fieldset>
                  }
                }
                <button class="btn p" type="submit" data-test="continuer" [disabled]="!peutContinuer() || envoi()">Continuer</button>
              </form>
            }
          }
          @case ('recapitulatif') {
            @if (rachat(); as r) {
              <section class="carte" data-test="recapitulatif">
                <h2>Récapitulatif</h2>
                <dl>
                  <dt>Contrat</dt><dd>Assurance vie · {{ r.numeroContrat }}</dd>
                  <dt>Montant racheté</dt><dd class="montant" data-test="recap-montant">{{ euros(r.montant) }}</dd>
                  <dt>Part de gains</dt><dd class="montant" data-test="recap-gains">{{ euros(r.gains) }}</dd>
                  @if (!r.optionFiscale) {
                    <dt>Abattement utilisé</dt><dd class="montant" data-test="recap-abattement">{{ euros(r.abattementUtilise) }}</dd>
                    <dt>Abattement restant en {{ r.anneeExecution }}</dt><dd class="montant" data-test="recap-abattement-restant">{{ euros(r.abattementRestant) }}</dd>
                  }
                  <dt>Impôt</dt><dd data-test="recap-impot">@if (r.impot === null) {Non calculé, non prélevé} @else {<span class="montant">{{ euros(r.impot) }}</span>}</dd>
                  <dt>Prélèvements sociaux</dt><dd class="montant" data-test="recap-sociaux">{{ euros(r.prelevementsSociaux) }}</dd>
                  <dt>Montant net estimé</dt><dd class="net montant" data-test="recap-net">{{ euros(r.net) }}</dd>
                  <dt>Compte crédité</dt><dd data-test="recap-compte">Compte courant Hi-Tech Bank <span class="montant">{{ r.compte }}</span></dd>
                  <dt>Date d'exécution prévue</dt><dd data-test="recap-date">{{ r.aPartirDu ? 'à partir du ' : '' }}{{ jour(r.dateExecutionPrevue) }}</dd>
                  <dt>Délai</dt><dd data-test="recap-delai">Exécution {{ r.delai }}</dd>
                </dl>
                <h3>Supports vendus</h3>
                <ul class="lignes" data-test="repartition">
                  @for (l of r.repartition; track l.codeSupport) {
                    <li>{{ l.nom }} : <span class="montant">{{ euros(l.montant) }}</span></li>
                  }
                </ul>
                @if (r.impot === null) {
                  <p class="info" data-test="mention-bareme">Vous avez choisi le barème de l'impôt sur le revenu : nous ne calculons pas l'impôt et ne le prélevons pas. Vous déclarerez {{ euros(r.gains) }} de gains imposables. Seuls les prélèvements sociaux sont retenus.</p>
                }
                @if (r.optionFixee) {
                  <p class="info" data-test="mention-option-fixee">Impôt : c'est le choix de votre premier rachat de {{ r.anneeExecution }}, valable toute l'année.</p>
                }
                @if (r.anneeSuivante) {
                  <p class="info" data-test="mention-annee">Votre rachat sera exécuté en {{ r.anneeExecution }} : l'abattement et le choix d'impôt de {{ r.anneeExecution }} s'appliqueront.</p>
                }
                @if (r.aPartirDu) {
                  <div class="info" data-test="mention-virements">
                    <p>{{ r.virements.length > 1 ? 'Vous recevrez plusieurs virements :' : 'Votre virement partira quand le prix du support sera publié :' }}</p>
                    <ul>
                      @for (v of r.virements; track v.plusTard) {
                        <li>environ <span class="montant">{{ euros(v.net) }}</span> {{ v.plusTard ? 'plus tard, ' : '' }}{{ v.delai }}</li>
                      }
                    </ul>
                  </div>
                }
                <p class="info" data-test="mention-estimation">Tous ces montants sont des estimations. Ils seront recalculés à l'exécution, au prix réel de vente : c'est ce montant net qui vous sera versé.</p>
                <button class="btn o" type="button" data-test="modifier" (click)="modifier()">Modifier</button>
              </section>
              <section class="carte" data-test="signature">
                <h2>Signer mon rachat</h2>
                <app-signature-sms [codeEnvoye]="!!r.codeEnvoyeLe" [envoi]="envoi()" [erreur]="zone() === 'code' ? erreur() : ''"
                  libelleSigner="Signer mon rachat" (codeDemande)="envoyerCode()" (signe)="signer($event)" />
                @if (message()) {
                  <p class="info" role="status" data-test="message">{{ message() }}</p>
                }
              </section>
            }
          }
          @case ('confirmation') {
            @if (rachat(); as r) {
              <section class="carte" data-test="confirmation" role="status">
                <h2>Votre rachat est enregistré</h2>
                <p>Rachat de <span class="montant">{{ euros(r.montant) }}</span>, soit environ <span class="montant">{{ euros(r.net) }}</span> net sur votre compte courant.
                  Exécution prévue {{ r.aPartirDu ? 'à partir du' : 'le' }} <span data-test="confirmation-date">{{ jour(r.dateExecutionPrevue) }}</span>, {{ r.delai }}.</p>
                <p>Il apparaît dans « Mes rachats » de votre contrat.</p>
                <a class="btn p" data-test="suivre" routerLink="/suivi" [queryParams]="{ contrat: r.numeroContrat }">Suivre mon contrat</a>
              </section>
            }
          }
        }
      }
    </div>
  `,
  styles: `
    .rachat { display: grid; gap: 16px; }
    form, .carte { display: grid; gap: 12px; justify-items: start; }
    /* minmax(0, 1fr) : un nom de support long tient dans la carte à 320 px, sans élargir la page. */
    .rachat, form, .carte { grid-template-columns: minmax(0, 1fr); }
    label { display: grid; gap: 4px; font-weight: 700; width: 100%; min-width: 0; }
    select { width: 100%; min-width: 0; }
    input:not([type=radio]) { max-width: 100%; }
    fieldset { display: grid; gap: 8px; min-width: 0; border: 1px solid #eef1f5; border-radius: 10px; padding: 12px 16px; }
    legend { font-weight: 700; }
    .choix { display: flex; gap: 8px; align-items: baseline; font-weight: 400; }
    .aide { margin: 0; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
    dt, .net { font-weight: 700; }
    dd { margin: 0; }
    .lignes { margin: 0; padding-left: 20px; }
    .montant { white-space: nowrap; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .info { padding: 10px 14px; border-radius: 10px; background: #eef6ff; }
    .info p, .info ul { margin: 0; }
    @media (max-width: 480px) { dl { grid-template-columns: 1fr; gap: 2px; } dd { margin-bottom: 8px; } }
  `,
})
export class RachatPage {
  private readonly service = inject(RachatService);
  private readonly contrat = inject(ActivatedRoute).snapshot.queryParamMap.get('contrat') ?? '';
  /** Un identifiant par rachat : un double envoi n'en crée qu'un ; renouvelé après un abandon (code expiré). */
  private id = crypto.randomUUID();

  protected readonly chargement = signal(true);
  protected readonly preparation = signal<PreparationRachat | null>(null);
  protected readonly etape = signal<Etape>('saisie');
  protected readonly support = signal('');
  protected readonly saisie = signal('');
  protected readonly option = signal<OptionFiscale>('PFU');
  protected readonly rachat = signal<Rachat | null>(null);
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  protected readonly zone = signal<Zone>('page');
  protected readonly message = signal('');

  protected readonly soldeMinimum = SOLDE_MINIMUM;
  protected readonly euros = montant;
  protected readonly jour = jourMois;

  private readonly disponible = computed(() => {
    const p = this.preparation();
    return p?.supports.find((s) => s.codeSupport === this.support())?.disponible ?? p?.disponible ?? 0;
  });
  /** Minimum et disponible (le serveur les refait), ou le refus du serveur pour ce montant. */
  protected readonly messageMontant = computed(() => {
    const p = this.preparation();
    const texte = this.saisie().trim();
    if (p && texte !== '') {
      const valeur = lireMontant(texte);
      if (Number.isNaN(valeur) || valeur <= 0) {
        return 'Saisissez un montant en euros et centimes.';
      }
      if (valeur < p.minimum) {
        return messageMinimum(p.minimum);
      }
      if (valeur > this.disponible()) {
        return messageDisponible(this.disponible());
      }
    }
    return this.zone() === 'montant' ? this.erreur() : '';
  });
  protected readonly peutContinuer = computed(() => this.saisie().trim() !== '' && this.messageMontant() === '');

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
        this.afficher(refus, 'page');
        this.chargement.set(false);
      },
    });
  }

  protected libelleOption(option: OptionFiscale): string {
    return option === 'PFU' ? 'prélèvement forfaitaire' : "barème de l'impôt sur le revenu";
  }

  /** Une nouvelle saisie efface le refus du serveur sur l'ancienne. */
  protected changerMontant(valeur: string): void {
    this.erreur.set('');
    this.saisie.set(valeur);
  }

  protected changerSupport(code: string): void {
    this.erreur.set('');
    this.support.set(code);
  }

  protected continuer(event: Event): void {
    event.preventDefault();
    const p = this.preparation();
    if (!p || !this.peutContinuer() || this.envoi()) {
      return;
    }
    this.appeler(
      this.service.saisir({
        id: this.id,
        numeroContrat: p.numeroContrat,
        montant: lireMontant(this.saisie()),
        support: this.support() || null,
        option: p.optionPossible ? (p.optionFixee ?? this.option()) : null,
      }),
      'montant',
      '',
    );
  }

  protected modifier(): void {
    this.erreur.set('');
    this.message.set('');
    this.etape.set('saisie');
  }

  protected envoyerCode(): void {
    this.appeler(this.service.envoyerCode(this.id), 'code', 'Un code vous a été envoyé par SMS.');
  }

  protected signer(code: string): void {
    this.appeler(this.service.signer(this.id, code), 'code', '', true);
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  private appeler(appel: Observable<Rachat>, zone: Zone, texte: string, signature = false): void {
    this.envoi.set(true);
    this.erreur.set('');
    this.message.set('');
    appel.subscribe({
      next: (r) => {
        this.envoi.set(false);
        this.rachat.set(r);
        this.message.set(texte);
        this.etape.set(r.statut === 'SIGNE' ? 'confirmation' : 'recapitulatif');
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.afficher(refus, zone);
        if (refus.status === 410) {
          // Rachat abandonné (code expiré) : « Continuer » en crée un nouveau, saisie conservée.
          this.id = crypto.randomUUID();
        }
        if (refus.status === 410 || (signature && (refus.status === 409 || refus.status === 422))) {
          // Montants ou disponible changés depuis le récapitulatif : retour à la saisie, à jour.
          this.zone.set('page');
          this.etape.set('saisie');
          this.service.preparer(this.contrat).subscribe({ next: (p) => this.preparation.set(p), error: () => undefined });
        }
      },
    });
  }

  private afficher(refus: HttpErrorResponse, zone: Zone): void {
    this.zone.set(zone);
    this.erreur.set(refus.error?.message ?? 'Votre demande n’a pas pu être enregistrée. Réessayez.');
  }
}
