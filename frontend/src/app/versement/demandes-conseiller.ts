import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, effect, inject, input, output, signal, untracked, viewChild } from '@angular/core';
import { refusDe } from '../beneficiaires/beneficiaires';
import { formaterSolde } from '../comptes/comptes';
import { DemandeConseiller, Recapitulatif, StatutDemande, VirementsService, telechargerJustificatif } from './virements';

const STATUTS: Record<StatutDemande, string> = {
  BLOQUE: 'Bloqué, en attente de votre conseiller',
  AUTORISE: 'Autorisé, à signer',
  REFUSE: 'Refusé par votre conseiller',
  ANNULE: 'Annulé par vous',
  EXECUTE: 'Signé',
};
const IMPOSSIBLE = 'Votre demande n’a pas pu aboutir. Réessayez dans un instant.';

const date = (le: string): string =>
  new Date(le).toLocaleString('fr-FR', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Europe/Paris' }).replace(' ', ' à ');

// CU-707 : « Mes demandes au conseiller », sous le formulaire de virement. Rien n'est affiché sans demande.
@Component({
  selector: 'app-demandes-conseiller',
  template: `
    @if (demandes().length > 0 || message()) {
      <section class="demandes" aria-labelledby="titre-demandes">
        <h3 id="titre-demandes">Mes demandes au conseiller</h3>
        <p #annonce class="message" tabindex="-1" [class.ko]="message()?.erreur" [attr.role]="message()?.erreur ? 'alert' : 'status'">{{ message()?.texte }}</p>
        <ul>
          @for (d of demandes(); track d.id) {
            <li [attr.data-test]="'demande-' + d.id">
              <p class="ligne"><b>{{ euros(d.montantCentimes) }}</b> <span class="statut" [class]="d.statut">{{ statuts[d.statut] }}</span></p>
              <p>Vers {{ d.nomBeneficiaire }} · {{ d.ibanMasque }}</p>
              <p>Motif : {{ d.motif }}</p>
              <p>Demandé le {{ date(d.creeLe) }}@if (d.statut === 'BLOQUE') {. Réponse au plus tard le {{ date(d.echeance) }}. Rien n’a été débité}.</p>
              @if (d.statut === 'REFUSE') { <p>Motif du refus : {{ d.motifDecision }}</p> }
              @if (d.statut === 'AUTORISE') { <p>Rien n’a encore été débité : demandez votre code pour signer.</p> }
              @if (d.codesBloquesJusquAu; as jusquAu) { <p class="ko">Trois codes incorrects : nouveau code possible à partir du {{ date(jusquAu) }}.</p> }
              @if (aConfirmer() === d.id) {
                <p>Annuler cette demande ? Votre justificatif sera effacé.</p>
                <div class="actions">
                  <button type="button" [disabled]="envoi()" (click)="annuler(d)">Oui, annuler ma demande</button>
                  <button type="button" class="secondaire" [disabled]="envoi()" (click)="aConfirmer.set(null)">Non, la garder</button>
                </div>
              } @else {
                <div class="actions">
                  @if (d.statut === 'AUTORISE') { <button type="button" [disabled]="envoi()" (click)="signer(d)">Signer mon virement</button> }
                  @if (d.statut === 'BLOQUE' || d.statut === 'AUTORISE') { <button type="button" class="secondaire" [disabled]="envoi()" (click)="aConfirmer.set(d.id)">Annuler ma demande</button> }
                  @if (d.justificatif) { <button type="button" class="secondaire" [disabled]="envoi()" (click)="ouvrir(d)">Voir mon justificatif</button> }
                </div>
              }
            </li>
          }
        </ul>
      </section>
    }
  `,
  styles: `
    .demandes { background: #fff; border: 1px solid #e5eaf3; border-radius: 20px; padding: 24px; margin-bottom: 20px; }
    h3 { color: #0b2545; font-size: 16px; margin: 0 0 12px; }
    ul { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: minmax(0, 1fr); gap: 16px; }
    .demandes li { display: block; padding: 0; }
    .demandes li + li { border-top: 1px solid #e5eaf3; padding-top: 16px; }
    p { color: #5d6887; line-height: 1.6; margin: 2px 0; overflow-wrap: anywhere; }
    .ligne { display: flex; flex-wrap: wrap; gap: 4px 12px; align-items: baseline; color: #0f1b33; }
    .statut { border-radius: 999px; padding: 1px 10px; font-size: 13px; font-weight: 700; background: #eef2f9; color: #0f1b33; }
    .statut.AUTORISE { background: #e6f6f1; color: #075e4a; }
    .statut.REFUSE { background: #fdecea; color: #8a1c12; }
    .message { font-weight: 600; color: #0a7d63; }
    .message:empty { display: none; }
    .ko { color: #b3261e; }
    .actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 8px; }
    button { padding: 8px 14px; border-radius: 8px; border: 1px solid #0b2545; background: #0b2545; color: #fff; font: inherit; cursor: pointer; }
    button.secondaire { background: #fff; color: #0b2545; }
    button[disabled] { opacity: .6; cursor: default; }
  `,
})
export class DemandesConseiller {
  /** Augmenté après une demande envoyée ou une signature : la liste est relue. */
  readonly actualisation = input(0);
  /** Code envoyé pour un virement autorisé : la signature s'ouvre. */
  readonly code = output<Recapitulatif>();

  private readonly virements = inject(VirementsService);
  private readonly annonce = viewChild<ElementRef<HTMLElement>>('annonce');
  protected readonly demandes = signal<DemandeConseiller[]>([]);
  protected readonly message = signal<{ texte: string; erreur: boolean } | null>(null);
  protected readonly aConfirmer = signal<number | null>(null);
  protected readonly envoi = signal(false);
  protected readonly statuts = STATUTS;
  protected readonly euros = formaterSolde;
  protected readonly date = date;

  constructor() {
    effect(() => {
      this.actualisation();
      untracked(() => {
        this.message.set(null);
        this.lire();
      });
    });
  }

  protected annuler(d: DemandeConseiller): void {
    this.envoi.set(true);
    this.virements.annulerDemande(d).subscribe({
      next: () => this.finir('Votre demande est annulée. Rien n’a été débité.', false),
      error: (erreur: HttpErrorResponse) => this.refus(erreur),
    });
  }

  protected signer(d: DemandeConseiller): void {
    this.envoi.set(true);
    this.virements.codeDemande(d.id).subscribe({
      next: (recap) => {
        this.envoi.set(false);
        this.message.set(null);
        this.code.emit(recap);
      },
      error: (erreur: HttpErrorResponse) => this.refus(erreur),
    });
  }

  protected ouvrir(d: DemandeConseiller): void {
    this.envoi.set(true);
    this.virements.justificatif(d.id).subscribe({
      next: (contenu) => {
        this.envoi.set(false);
        telechargerJustificatif(d.id, contenu);
      },
      // La réponse attendue est un fichier : le message du serveur n'est pas lisible ici.
      error: () => this.finir('Votre justificatif ne peut pas être lu pour le moment. Réessayez plus tard.', true),
    });
  }

  private refus(erreur: HttpErrorResponse): void {
    // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
    if (erreur.status !== 401) {
      this.finir(refusDe(erreur, IMPOSSIBLE).texte, true);
    }
  }

  /** La liste est relue : le conseiller a pu répondre entre-temps. */
  private finir(texte: string, erreur: boolean): void {
    this.envoi.set(false);
    this.aConfirmer.set(null);
    this.message.set({ texte, erreur });
    setTimeout(() => this.annonce()?.nativeElement.focus());
    this.lire();
  }

  private lire(): void {
    this.virements.demandes().subscribe({
      next: (demandes) => this.demandes.set(demandes),
      error: (erreur: HttpErrorResponse) => {
        if (erreur.status !== 401) {
          this.message.set({ texte: 'Vos demandes au conseiller sont momentanément indisponibles.', erreur: true });
        }
      },
    });
  }
}
