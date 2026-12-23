import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, Injector, afterNextRender, inject, signal, viewChild } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { jourDeSignature } from '../documents/documents';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { SignatureSms } from '../signature/signature-sms';
import { AUCUN_BENEFICIAIRE, ClauseASigner, ClauseContrat, ClauseDecesService, SaisieEnCours, enPart } from './clause';
import { SaisieClause } from './saisie-clause';

type Etape = 'consultation' | 'saisie' | 'recapitulatif' | 'confirmation';
type Zone = 'page' | 'saisie' | 'code';

// CU-343 (AV-14) / CU-620 (PER-33) : « Bénéficiaires en cas de décès » d'un contrat (?contrat=<numéro>). Clause en vigueur
// et historique, puis modification → récapitulatif → code SMS → confirmation. Refus du serveur affichés mot pour mot. La
// saisie n'est gardée que dans cette page ouverte, jamais dans le navigateur.
@Component({
  selector: 'app-beneficiaires-deces-page',
  imports: [NgTemplateOutlet, RouterLink, ErreurChamp, SignatureSms, SaisieClause],
  template: `
    <div class="page clause">
      <h1>Bénéficiaires en cas de décès</h1>
      @if (erreur() && zone() === 'page') {
        <p class="alerte" role="alert" data-test="erreur">{{ erreur() }}</p>
      }
      @if (chargement()) {
        <p data-test="chargement">Chargement…</p>
      } @else if (contrat(); as c) {
        <p data-test="contrat">{{ c.produit === 'PER' ? 'PER' : 'Assurance vie' }} · contrat {{ c.numeroContrat }}</p>
        @switch (etape()) {
          @case ('consultation') {
            <section class="carte" data-test="en-vigueur">
              <h2 #titre tabindex="-1">Clause en vigueur</h2>
              <p>Depuis le <span data-test="depuis">{{ jour(c.enVigueur.debut) }}</span></p>
              <ng-container [ngTemplateOutlet]="contenu" [ngTemplateOutletContext]="{ $implicit: c.enVigueur }" />
              @if (c.nonModifiable) {
                <div class="info" data-test="non-modifiable">
                  <p>{{ c.nonModifiable }}</p>
                  <p>{{ c.serviceClient }}</p>
                </div>
              } @else {
                <button class="btn p" type="button" data-test="modifier" (click)="modifier(c)">
                  {{ c.enVigueur.type === 'AUCUN' ? 'Désigner mes bénéficiaires' : 'Modifier ma clause' }}</button>
              }
            </section>
            @if (c.historique.length > 0) {
              <section class="carte" data-test="historique">
                <h2>Historique</h2>
                <ul class="versions">
                  @for (v of c.historique; track v.version) {
                    <li>
                      <p><strong>Du {{ jour(v.debut) }} au {{ jour(v.fin!) }}</strong></p>
                      <ng-container [ngTemplateOutlet]="contenu" [ngTemplateOutletContext]="{ $implicit: v }" />
                    </li>
                  }
                </ul>
              </section>
            }
          }
          @case ('saisie') {
            <form class="carte" data-test="saisie" (submit)="continuer($event, c)">
              <h2 #titre tabindex="-1">Ma nouvelle clause</h2>
              <p>Votre clause actuelle reste en vigueur jusqu’à votre signature.</p>
              <app-saisie-clause [etat]="saisie" (modifiee)="erreur.set('')" />
              @if (erreur() && zone() === 'saisie') {
                <app-erreur-champ pour="saisie-clause" data-test="erreur-saisie" [message]="erreur()" />
              }
              <p class="boutons">
                <button class="btn p" type="submit" data-test="continuer" [disabled]="!saisie.valide() || envoi()"
                  [attr.aria-describedby]="erreur() && zone() === 'saisie' ? 'saisie-clause-erreur' : null">Continuer</button>
                <button class="btn o" type="button" data-test="annuler" (click)="aller('consultation')">Annuler</button>
              </p>
            </form>
          }
          @case ('recapitulatif') {
            @if (demande(); as d) {
              <section class="carte" data-test="recapitulatif">
                <h2 #titre tabindex="-1">Signer ma nouvelle clause</h2>
                <ng-container [ngTemplateOutlet]="contenu" [ngTemplateOutletContext]="{ $implicit: d }" />
                <button class="btn o" type="button" data-test="corriger" (click)="aller('saisie')">Modifier</button>
                <app-signature-sms (input)="erreur.set('')" [codeEnvoye]="!!d.codeEnvoyeLe" [envoi]="envoi()" [erreur]="zone() === 'code' ? erreur() : ''"
                  libelleSigner="Signer ma clause" (codeDemande)="envoyerCode()" (signe)="signer($event)" />
                @if (d.codeEnvoyeLe && !erreur()) {
                  <p class="info" role="status" data-test="message">Un code vous a été envoyé par SMS.</p>
                }
              </section>
            }
          }
          @case ('confirmation') {
            @if (demande(); as d) {
              <section class="carte" data-test="confirmation">
                <h2 #titre tabindex="-1">Votre nouvelle clause est signée</h2>
                <ng-container [ngTemplateOutlet]="contenu" [ngTemplateOutletContext]="{ $implicit: d }" />
                <p>Elle est en vigueur depuis le {{ jour(d.signeLe!) }}. Retrouvez-la dans <a routerLink="/espace" fragment="documents">Mes documents</a>.</p>
                <button class="btn p" type="button" data-test="voir" (click)="charger()">Voir ma clause et son historique</button>
              </section>
            }
          }
        }
      } @else {
        <button class="btn p" type="button" data-test="reessayer" (click)="charger()">Réessayer</button>
      }
    </div>

    <ng-template #contenu let-clause>
      @switch (clause.type) {
        @case ('STANDARD') {
          <p data-test="contenu">Clause standard : « {{ clause.texte }} »</p>
        }
        @case ('AUCUN') {
          <p data-test="contenu">{{ aucun }}</p>
        }
        @default {
          <ul data-test="contenu">
            @for (b of clause.beneficiaires; track $index) {
              <li>{{ b.prenom }} {{ b.nom }}, date de naissance : {{ naissance(b.dateNaissance) }}, quote-part : {{ part(b.quotePartPct) }}@if (b.accepte) {<strong> · a accepté</strong>}</li>
            }
          </ul>
        }
      }
    </ng-template>
  `,
  styles: `
    /* minmax(0, 1fr) : un nom long tient dans la carte à 320 px, sans élargir la page. */
    .clause, .carte { display: grid; grid-template-columns: minmax(0, 1fr); gap: 14px; }
    .carte { justify-items: start; overflow-wrap: anywhere; }
    h2:focus { outline: none; }
    p, ul { margin: 0; }
    ul { padding-left: 20px; }
    .versions { list-style: none; padding: 0; display: grid; gap: 12px; width: 100%; }
    .versions li + li { border-top: 1px solid #eef1f5; padding-top: 12px; }
    .versions ul li + li { border: 0; padding-top: 0; }
    .boutons { display: flex; flex-wrap: wrap; gap: 12px; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .info { display: grid; gap: 6px; padding: 10px 14px; border-radius: 10px; background: #eef6ff; }
  `,
})
export class BeneficiairesDecesPage {
  private readonly service = inject(ClauseDecesService);
  private readonly numero = inject(ActivatedRoute).snapshot.queryParamMap.get('contrat') ?? '';
  private readonly injector = inject(Injector);
  private readonly titre = viewChild<ElementRef<HTMLElement>>('titre');
  /** Un identifiant par demande : un double envoi ne crée qu'une version ; renouvelé quand la demande est terminée. */
  private id = crypto.randomUUID();

  protected readonly chargement = signal(true);
  protected readonly contrat = signal<ClauseContrat | null>(null);
  protected readonly etape = signal<Etape>('consultation');
  protected readonly saisie = new SaisieEnCours();
  protected readonly demande = signal<ClauseASigner | null>(null);
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  protected readonly zone = signal<Zone>('page');

  protected readonly aucun = AUCUN_BENEFICIAIRE;
  protected readonly part = enPart;
  protected readonly jour = jourDeSignature;

  constructor() {
    this.charger();
  }

  protected charger(message = ''): void {
    this.chargement.set(true);
    this.zone.set('page');
    this.erreur.set(message);
    this.service.consulter(this.numero).subscribe({
      next: (c) => {
        this.contrat.set(c);
        this.etape.set('consultation');
        this.chargement.set(false);
      },
      error: (refus: HttpErrorResponse) => {
        this.contrat.set(null);
        this.erreur.set(refus.error?.message ?? 'Vos bénéficiaires sont momentanément indisponibles. Réessayez plus tard.');
        this.chargement.set(false);
      },
    });
  }

  protected naissance(iso: string): string {
    return iso.split('-').reverse().join('/');
  }

  protected modifier(c: ClauseContrat): void {
    this.id = crypto.randomUUID();
    this.saisie.standard.set(c.clauseStandard);
    this.saisie.reprendre(c.enVigueur.type, c.enVigueur.beneficiaires);
    this.aller('saisie');
  }

  /** Change d'étape ; le titre prend le focus, pour le clavier et les lecteurs d'écran. */
  protected aller(etape: Etape, message = ''): void {
    this.zone.set('page');
    this.erreur.set(message);
    this.etape.set(etape);
    afterNextRender(() => this.titre()?.nativeElement.focus(), { injector: this.injector });
  }

  protected continuer(event: Event, c: ClauseContrat): void {
    event.preventDefault();
    if (this.saisie.valide() && !this.envoi()) {
      this.appeler(this.service.saisir({
        id: this.id, numeroContrat: c.numeroContrat, versionVue: c.enVigueur.version, type: this.saisie.type(),
        beneficiaires: this.saisie.beneficiaires(),
      }), 'saisie');
    }
  }

  protected envoyerCode(): void {
    this.appeler(this.service.envoyerCode(this.id), 'code');
  }

  protected signer(code: string): void {
    this.appeler(this.service.signer(this.id, code), 'code');
  }

  private appeler(appel: Observable<ClauseASigner>, zone: Zone): void {
    this.envoi.set(true);
    this.erreur.set('');
    appel.subscribe({
      next: (d) => {
        this.envoi.set(false);
        this.demande.set(d);
        const suivante = d.statut === 'SIGNE' ? 'confirmation' : 'recapitulatif';
        if (this.etape() !== suivante) {
          this.aller(suivante);
        }
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        const message = refus.error?.message ?? 'Votre demande n’a pas pu être enregistrée. Réessayez.';
        if (refus.error?.termine) {
          // Clause changée dans un autre onglet, ou acceptée : la clause à jour est réaffichée.
          this.charger(message);
        } else if (refus.status === 410 || refus.status === 423) {
          // Demande abandonnée par le serveur (code expiré, blocage) : la saisie reste affichée, sous un nouvel identifiant.
          this.id = crypto.randomUUID();
          this.aller('saisie', message);
        } else {
          this.zone.set(zone);
          this.erreur.set(message);
        }
      },
    });
  }
}
