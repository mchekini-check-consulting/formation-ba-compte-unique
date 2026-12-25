import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, afterNextRender, effect, inject, input, output, signal, viewChild } from '@angular/core';
import { EtatSouscription, Produit, SouscriptionService } from './souscription';

/** Confirmation de l'abandon : reçoit le focus, donc visible, une fois la page réaffichée. */
@Component({
  selector: 'app-message-abandon',
  template: `<p #message class="succes" role="status" tabindex="-1">Votre souscription est abandonnée. Rien n’a été débité.</p>`,
})
export class MessageAbandon {
  private readonly message = viewChild.required<ElementRef<HTMLElement>>('message');

  constructor() {
    afterNextRender(() => {
      const message = this.message().nativeElement;
      message.focus({ preventScroll: true });
      // Immédiat : la page vient de raccourcir, ce qui annule un défilement en douceur. (Absent de jsdom.)
      message.scrollIntoView?.({ block: 'center', behavior: 'instant' });
    });
  }
}

// CU-705 : abandon d'une souscription non signée, avec confirmation dans la page. Le serveur refuse pendant une
// vérification de conformité ; son message est affiché tel quel. Le focus suit la question, puis revient au lien.
@Component({
  selector: 'app-abandon-souscription',
  template: `
    @if (demande()) {
      <div class="carte" role="group" aria-labelledby="question-abandon" data-test="confirmer-abandon">
        <p #question id="question-abandon" tabindex="-1">Abandonner cette souscription ? Vos choix seront perdus. Rien n’a été débité.</p>
        <p class="boutons">
          <button class="btn p" type="button" data-test="oui-abandonner" [disabled]="envoi()" (click)="abandonner()">Oui, abandonner</button>
          <button class="btn o" type="button" data-test="non-garder" [disabled]="envoi()" (click)="garder()">Non, la garder</button>
        </p>
      </div>
    } @else {
      <button #lien class="lien" type="button" data-test="abandonner" (click)="demande.set(true)">Abandonner cette souscription</button>
    }
    @if (erreur()) {
      <p class="erreur" role="alert">{{ erreur() }}</p>
    }
  `,
  styles: `
    .boutons { display: flex; flex-wrap: wrap; gap: 12px; }
  `,
})
export class AbandonSouscription {
  private readonly service = inject(SouscriptionService);
  readonly produit = input.required<Produit>();
  readonly souscriptionId = input.required<number>();
  readonly abandonnee = output<EtatSouscription>();
  protected readonly demande = signal(false);
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  private readonly question = viewChild<ElementRef<HTMLElement>>('question');
  private readonly lien = viewChild<ElementRef<HTMLElement>>('lien');
  private gardee = false;

  constructor() {
    effect(() => this.question()?.nativeElement.focus());
    effect(() => {
      const lien = this.lien();
      if (this.gardee) {
        lien?.nativeElement.focus();
      }
    });
  }

  protected garder(): void {
    this.gardee = true;
    this.erreur.set('');
    this.demande.set(false);
  }

  protected abandonner(): void {
    this.envoi.set(true);
    this.erreur.set('');
    this.service.abandonner(this.produit(), this.souscriptionId()).subscribe({
      next: (etat) => {
        this.envoi.set(false);
        this.demande.set(false);
        this.abandonnee.emit(etat);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(refus.error?.message ?? 'Votre demande n’a pas pu être enregistrée. Réessayez.');
      },
    });
  }
}
