import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, output, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { formaterDate, formaterSolde } from '../comptes/comptes';
import { LivretAService, PreparationVirement, VirementLivretA } from './livret-a';

export const VIREMENT_IMPOSSIBLE = 'Le virement n’a pas pu être traité. Réessayez.';

type Etape =
  | { nom: 'ferme' }
  | { nom: 'saisie'; preparation: PreparationVirement }
  | { nom: 'code'; virement: VirementLivretA }
  | { nom: 'fait'; virement: VirementLivretA };

// CU-41 (US-30) : virement exceptionnel du compte courant Hi-Tech Bank vers le Livret A, depuis « Mon Livret A »
// (choix BA du 15/12/2026). Le backend contrôle tout (minimum, plafond, solde, code SMS, blocage) ; l'écran affiche
// ses messages. Bouton masqué quand le plafond est atteint ; le récapitulatif reste affiché après le virement.
@Component({
  selector: 'app-virement-livret-a',
  template: `
    <section class="virement" data-test="virement-livret-a" aria-labelledby="titre-virement">
      @switch (etape().nom) {
        @case ('ferme') {
          @if (!plafondAtteint()) {
            <button class="btn p" type="button" data-test="ouvrir-virement" [disabled]="envoi()" (click)="ouvrir()">
              Faire un virement sur mon Livret A
            </button>
          }
        }
        @case ('saisie') {
          @if (preparation(); as p) {
            <h2 id="titre-virement">Virement sur mon Livret A</h2>
            <p data-test="compte-debite">
              Compte débité : <b>compte courant {{ p.compteDebite }}</b>
              <span class="muted">Solde disponible : {{ montant(p.soldeDisponibleCentimes) }}</span>
            </p>
            <div class="champ">
              <label for="montant-virement">Montant du virement (en euros)</label>
              <input id="montant-virement" type="text" inputmode="decimal" autocomplete="off" data-test="montant"
                [value]="saisie()" (input)="saisie.set($any($event.target).value)" />
              <span class="muted" data-test="aide-montant">
                Minimum {{ montant(p.minimumCentimes) }} · vous pouvez encore verser {{ montant(p.versableCentimes) }}.
              </span>
            </div>
            <div class="actions">
              <button class="btn p" type="button" data-test="valider-virement" [disabled]="envoi()" (click)="valider()">Valider</button>
              <button class="btn" type="button" data-test="annuler-virement" [disabled]="envoi()" (click)="fermer()">Annuler</button>
            </div>
          }
        }
        @case ('code') {
          @if (virement(); as v) {
            <h2 id="titre-virement">Confirmer mon virement</h2>
            <p data-test="virement-en-attente">
              Virement de <b>{{ montant(v.montantCentimes) }}</b> depuis votre compte courant {{ v.compteDebite }}.
              Nouveau solde prévu de votre Livret A : {{ montant(v.nouveauSoldeCentimes) }}.
            </p>
            <div class="champ">
              <label for="code-virement">Code reçu par SMS (valable 5 minutes)</label>
              <input id="code-virement" type="text" inputmode="numeric" autocomplete="one-time-code" maxlength="6" data-test="code"
                [value]="code()" (input)="code.set($any($event.target).value)" />
            </div>
            <div class="actions">
              <button class="btn p" type="button" data-test="confirmer-virement" [disabled]="envoi()" (click)="confirmer()">Confirmer le virement</button>
              <button class="btn" type="button" data-test="nouveau-code" [disabled]="envoi()" (click)="nouveauCode()">Recevoir un nouveau code</button>
              <button class="btn" type="button" data-test="annuler-virement" [disabled]="envoi()" (click)="fermer()">Annuler</button>
            </div>
          }
        }
        @case ('fait') {
          @if (virement(); as v) {
            <div class="recap" role="status" data-test="recap-virement">
              <h2 id="titre-virement">Votre virement est effectué</h2>
              <dl>
                <dt>Compte débité</dt><dd>Compte courant {{ v.compteDebite }}</dd>
                <dt>Montant</dt><dd>{{ montant(v.montantCentimes) }}</dd>
                <dt>Date</dt><dd>{{ v.effectueLe ? jourHeure(v.effectueLe) : '' }}</dd>
                <dt>Nouveau solde</dt><dd>{{ montant(v.nouveauSoldeCentimes) }}</dd>
              </dl>
              <p class="muted" data-test="info-interets">{{ v.information }}</p>
            </div>
          }
          @if (!plafondAtteint()) {
            <button class="btn" type="button" data-test="ouvrir-virement" [disabled]="envoi()" (click)="ouvrir()">Faire un autre virement</button>
          }
        }
      }
      @if (erreur()) {
        <p class="alerte" role="alert" data-test="erreur-virement">{{ erreur() }}</p>
      }
    </section>
  `,
  styles: `
    .virement { display: grid; gap: 12px; justify-items: start; margin-top: 20px; max-width: 640px; }
    h2 { margin: 0; font-size: 20px; }
    p { margin: 0; display: grid; gap: 4px; }
    .champ { display: grid; gap: 4px; }
    input { font: inherit; padding: 9px 11px; border: 1px solid #b9c4d6; border-radius: 8px; max-width: 220px; }
    .actions { display: flex; flex-wrap: wrap; gap: 8px; }
    .muted { font-size: 13px; color: #5d6887; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .recap { background: #fff; border: 1px solid #e5eaf3; border-radius: 16px; padding: 16px 18px; display: grid; gap: 10px; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
    dt { font-weight: 700; }
    dd { margin: 0; }
    @media (max-width: 560px) { dl { grid-template-columns: 1fr; } }
  `,
})
export class VirementLivretAComponent {
  private readonly service = inject(LivretAService);

  readonly plafondAtteint = input(false);
  /** Virement effectué : la page relit le Livret A (solde, intérêts, versable). */
  readonly effectue = output<VirementLivretA>();

  protected readonly etape = signal<Etape>({ nom: 'ferme' });
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  protected readonly saisie = signal('');
  protected readonly code = signal('');
  protected readonly montant = formaterSolde;
  protected readonly jourHeure = formaterDate;

  protected preparation(): PreparationVirement | null {
    const e = this.etape();
    return e.nom === 'saisie' ? e.preparation : null;
  }

  protected virement(): VirementLivretA | null {
    const e = this.etape();
    return e.nom === 'code' || e.nom === 'fait' ? e.virement : null;
  }

  protected ouvrir(): void {
    this.appeler(this.service.preparerVirement(), (preparation) => {
      this.saisie.set('');
      this.etape.set({ nom: 'saisie', preparation });
    });
  }

  protected fermer(): void {
    this.erreur.set('');
    this.etape.set({ nom: 'ferme' });
  }

  protected valider(): void {
    this.appeler(this.service.demanderVirement(this.saisie()), (virement) => {
      this.code.set('');
      this.etape.set({ nom: 'code', virement });
    });
  }

  protected nouveauCode(): void {
    const v = this.virement();
    if (v) {
      this.appeler(this.service.nouveauCodeVirement(v.id), (virement) => {
        this.code.set('');
        this.etape.set({ nom: 'code', virement });
      });
    }
  }

  protected confirmer(): void {
    const v = this.virement();
    if (v) {
      this.appeler(this.service.confirmerVirement(v.id, this.code()), (virement) => {
        this.etape.set({ nom: 'fait', virement });
        this.effectue.emit(virement);
      });
    }
  }

  private appeler<T>(appel: Observable<T>, suite: (reponse: T) => void): void {
    this.envoi.set(true);
    this.erreur.set('');
    appel.subscribe({
      next: (reponse) => {
        this.envoi.set(false);
        suite(reponse);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(refus.error?.message ?? VIREMENT_IMPOSSIBLE);
      },
    });
  }
}
