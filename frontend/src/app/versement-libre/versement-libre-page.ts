import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { GestionService, LIBELLE_MODE, LigneContrat, Produit } from '../gestion/gestion';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { SignatureSms } from '../signature/signature-sms';
import { lireMontant } from '../souscription/souscription-page';
import { jourMois, montant } from '../suivi/suivi';
import { MESSAGE_MINIMUM, MINIMUM, PreparationVersement, VersementLibre, VersementLibreService } from './versement-libre';

type Etape = 'choix' | 'montant' | 'recapitulatif' | 'confirmation';
type ZoneErreur = 'page' | 'montant' | 'code';

const NOMS: Record<Produit, string> = { PER: 'PER', AV: 'Assurance vie' };

// AV-03 (CU-332) et PER-05 (CU-350) : « Verser sur mon contrat » (?contrat=<numéro>), décisions PO du 02/12/2026.
// V1 : montant → récapitulatif (compte débité, répartition, date d'investissement prévue, « Sans frais ») → signature
// par code SMS (composant partagé avec la souscription) → confirmation, avec le lien « Suivre mon contrat ». Rien n'est
// débité avant un code valide. V2 : 60 € minimum, contrôlé ici et par le serveur. Sans contrat dans l'adresse (action
// rapide « Verser ») : la cliente choisit d'abord son contrat. Refus du serveur affichés mot pour mot.
@Component({
  selector: 'app-versement-libre-page',
  imports: [RouterLink, ErreurChamp, SignatureSms],
  template: `
    <div class="page versement-libre">
      <h1>Verser sur mon contrat</h1>
      @if (chargement()) {
        <p data-test="chargement">Chargement…</p>
      } @else {
        @if (erreur() && zoneErreur() === 'page') {
          <p class="alerte" role="alert" data-test="erreur-page">{{ erreur() }}</p>
        }
        @switch (etape()) {
          @case ('choix') {
            <section class="carte" data-test="choix-contrat">
              <h2>Sur quel contrat voulez-vous verser ?</h2>
              @if (contrats().length) {
                <ul class="contrats">
                  @for (c of contrats(); track c.numeroContrat) {
                    <li><a class="btn o" routerLink="/versement-libre" [queryParams]="{ contrat: c.numeroContrat }">{{ nom(c.produit) }} · {{ c.numeroContrat }}</a></li>
                  }
                </ul>
              } @else {
                <p data-test="aucun-contrat">Vous n'avez pas encore de PER ni d'assurance vie.</p>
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
                <table data-test="repartition">
                  <caption>Répartition de votre versement</caption>
                  <thead><tr><th scope="col">Support</th><th scope="col">Montant</th></tr></thead>
                  <tbody>
                    @for (l of v.repartition; track l.codeSupport) {
                      <tr><td>{{ l.nom }}@if (l.nonCote) {{{ ' ' }}<span class="etiquette">non coté</span>}</td><td class="montant">{{ euros(l.montant) }}</td></tr>
                    }
                  </tbody>
                </table>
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
  `,
})
export class VersementLibrePage {
  private readonly service = inject(VersementLibreService);
  private readonly gestion = inject(GestionService);
  private readonly contrat = inject(ActivatedRoute).snapshot.queryParamMap.get('contrat');
  /**
   * Un identifiant par versement : une nouvelle saisie remplace la précédente, un double envoi ne débite qu'une fois.
   * Versement abandonné (code expiré sans signature, PO 03/12/2026) : nouvel identifiant, la tentative suivante crée
   * un nouveau versement.
   */
  private id = crypto.randomUUID();

  protected readonly chargement = signal(true);
  protected readonly etape = signal<Etape>('choix');
  protected readonly contrats = signal<LigneContrat[]>([]);
  protected readonly preparation = signal<PreparationVersement | null>(null);
  protected readonly versement = signal<VersementLibre | null>(null);
  protected readonly saisie = signal('');
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  protected readonly message = signal('');
  protected readonly zoneErreur = signal<ZoneErreur>('page');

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
    const valeur = lireMontant(this.saisie());
    return !Number.isNaN(valeur) && valeur >= MINIMUM;
  });

  protected readonly euros = montant;
  protected readonly jour = jourMois;

  constructor() {
    if (this.contrat) {
      this.service.preparer(this.contrat).subscribe({
        next: (p) => {
          this.preparation.set(p);
          this.etape.set('montant');
          this.chargement.set(false);
        },
        error: (refus: HttpErrorResponse) => {
          this.refuser(refus, 'page');
          this.chargement.set(false);
        },
      });
    } else {
      this.gestion.contrats().subscribe({
        next: (c) => {
          this.contrats.set(c);
          this.chargement.set(false);
        },
        error: (refus: HttpErrorResponse) => {
          this.refuser(refus, 'page');
          this.chargement.set(false);
        },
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
    this.appeler(this.service.saisir(this.id, this.preparation()!.numeroContrat, lireMontant(this.saisie())), 'montant', '');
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
      return;
    }
    // Un refus de profil ou de solde concerne tout le versement : affiché en haut de l'étape « montant ».
    this.zoneErreur.set(refus.status === 409 && zone === 'montant' ? 'page' : zone);
  }
}
