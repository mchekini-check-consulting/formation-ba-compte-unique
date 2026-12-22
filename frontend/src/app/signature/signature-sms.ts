import { Component, input, output, signal } from '@angular/core';
import { ErreurChamp } from '../pedagogie/erreur-champ';

// Signature par code SMS, partagée par la souscription (CU-312, CU-330) et le versement libre (AV-03 CU-332, PER-05
// CU-350 ; décision PO V1 du 02/12/2026 : même composant, mêmes règles). Le code (6 chiffres) est valable 5 minutes ;
// 3 codes erronés bloquent la signature 30 minutes. Les contrôles sont faits par le serveur : l'écran envoie la demande
// de code et le code saisi, et affiche le refus du serveur mot pour mot, sous le champ.
@Component({
  selector: 'app-signature-sms',
  imports: [ErreurChamp],
  template: `
    <p>Un code à 6 chiffres vous est envoyé par SMS ; il est valable 5 minutes.</p>
    <button class="btn o" type="button" data-test="code" [disabled]="envoi()" (click)="demanderCode()">
      {{ envoi() ? 'Vérification en cours…' : codeEnvoye() ? 'Recevoir un nouveau code' : 'Recevoir mon code par SMS' }}
    </button>
    @if (codeEnvoye()) {
      <form class="code" data-test="formulaire-code" (submit)="valider($event)">
        <label>Code reçu par SMS
          <input id="code-sms" inputmode="numeric" maxlength="6" autocomplete="one-time-code" [value]="code()" [attr.aria-invalid]="!!erreur()"
            [attr.aria-describedby]="erreur() ? 'code-sms-erreur' : null"
            (input)="code.set(valeur($event))" />
        </label>
        <button class="btn p" type="submit" [disabled]="code().length !== 6 || envoi()">{{ libelleSigner() }}</button>
      </form>
    }
    @if (erreur()) {
      <app-erreur-champ pour="code-sms" data-test="erreur-code" [message]="erreur()" />
    }
  `,
  styles: `
    :host { display: grid; grid-template-columns: minmax(0, 1fr); gap: 12px; justify-items: start; }
    label { display: grid; grid-template-columns: minmax(0, 1fr); gap: 4px; min-width: 0; font-weight: 700; }
    .code { display: flex; flex-wrap: wrap; gap: 12px; align-items: end; }
  `,
})
export class SignatureSms {
  /** Vrai dès qu'un code a été envoyé (le champ du code apparaît). */
  readonly codeEnvoye = input(false);
  /** Demande en cours : boutons désactivés (un double clic n'envoie qu'une demande). */
  readonly envoi = input(false);
  /** Refus du serveur pour le code (faux, expiré, blocage), affiché sous le champ. */
  readonly erreur = input<string | null | undefined>('');
  readonly libelleSigner = input('Signer');
  readonly codeDemande = output<void>();
  readonly signe = output<string>();

  protected readonly code = signal('');

  protected demanderCode(): void {
    this.code.set('');
    this.codeDemande.emit();
  }

  protected valider(event: Event): void {
    event.preventDefault();
    if (this.code().length === 6 && !this.envoi()) {
      this.signe.emit(this.code());
    }
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }
}
