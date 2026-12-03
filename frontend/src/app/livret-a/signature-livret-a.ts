import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { refusDe } from '../beneficiaires/beneficiaires';
import { formaterSolde } from '../comptes/comptes';
import { ConventionLivretA, DemandeLivretA, LivretAService } from './livret-a';

export const CODE_A_SAISIR = 'Saisissez le code à 6 chiffres reçu par SMS.';
export const CONVENTION_INDISPONIBLE = 'La convention de votre Livret A est momentanément indisponible. Veuillez réessayer plus tard.';
export const CODE_ENVOYE = 'Un code vous a été envoyé par SMS. Il est valable 5 minutes.';
const INDISPONIBLE = 'Le service est momentanément indisponible. Veuillez réessayer plus tard.';
const CODE = /^\d{6}$/;

// CU-34 : signature de la convention du Livret A, une fois l'ouverture validée et le versement initial choisi
// (CU-33). La cliente lit la convention, reçoit un code par SMS (valable 5 minutes, nouveau code possible ; au 3e
// code erroné, signature bloquée 30 minutes) et le saisit. Code correct : le versement initial est débité du compte
// courant et le Livret A est ouvert. Émet la demande mise à jour (code envoyé, puis demande signée).
@Component({
  selector: 'app-signature-livret-a',
  template: `
    <div class="signature">
      <h3>Signature de ma convention</h3>
      @if (erreur(); as e) {
        <p class="ko" role="alert">{{ e }}</p>
      }
      @if (info(); as i) {
        <p class="info" role="status">{{ i }}</p>
      }
      @if (convention(); as c) {
        <div class="convention" tabindex="0" aria-label="Convention de votre Livret A">{{ c.texte }}</div>
        <p class="muted">
          En signant, vous acceptez la convention et le débit de votre versement initial de {{ montant() }} sur votre compte
          courant.
        </p>
        @if (codeEnvoye()) {
          <form (submit)="signer($event)" novalidate>
            <div class="champ">
              <label for="code-signature">Code reçu par SMS</label>
              <input
                id="code-signature"
                name="code"
                inputmode="numeric"
                autocomplete="one-time-code"
                maxlength="6"
                [value]="saisie()"
                [attr.aria-invalid]="erreurCode() ? 'true' : null"
                [attr.aria-describedby]="erreurCode() ? 'err-code' : null"
                (input)="saisie.set($any($event.target).value)"
              />
              @if (erreurCode(); as e) {
                <p class="ko" id="err-code">{{ e }}</p>
              }
            </div>
            <div class="actions">
              <button type="submit" [disabled]="envoi()">Signer ma convention</button>
              <button type="button" class="secondaire" [disabled]="envoi()" (click)="envoyerCode()">Recevoir un nouveau code</button>
            </div>
          </form>
        } @else {
          <button type="button" [disabled]="envoi()" (click)="envoyerCode()">Recevoir mon code par SMS</button>
        }
      } @else if (conventionLue()) {
        <p class="ko" role="alert">{{ conventionIndisponible }}</p>
      }
    </div>
  `,
  styles: `
    .signature { display: grid; gap: 10px; margin-top: 8px; padding: 14px; border: 1px solid #d5ddeb; border-radius: 12px; max-width: 560px; }
    h3 { color: #0b2545; font-size: 16px; margin: 0; }
    .convention { white-space: pre-wrap; max-height: 260px; overflow-y: auto; padding: 12px; border: 1px solid #d5ddeb; border-radius: 8px; background: #f7f9fc; color: #0f1b33; font-size: 13px; line-height: 1.5; }
    form { display: grid; gap: 12px; }
    .champ { display: grid; gap: 4px; }
    label { color: #0f1b33; font-size: 14px; }
    input { font: inherit; padding: 9px 11px; border: 1px solid #b9c4d6; border-radius: 8px; max-width: 140px; letter-spacing: 2px; }
    input[aria-invalid="true"] { border-color: #b3261e; }
    .actions { display: flex; gap: 8px; flex-wrap: wrap; }
    .muted { color: #5d6887; font-size: 13px; margin: 0; }
    .info { color: #0a7d63; font-size: 13px; margin: 0; }
    .ko { color: #b3261e; font-size: 13px; margin: 0; }
    button { justify-self: start; padding: 8px 14px; border-radius: 8px; border: 1px solid #0b2545; background: #0b2545; color: #fff; font: inherit; cursor: pointer; }
    button.secondaire { background: #fff; color: #0b2545; }
    button[disabled] { opacity: .6; cursor: default; }
  `,
})
export class SignatureLivretA implements OnInit {
  private readonly service = inject(LivretAService);

  /** Demande dont l'ouverture est validée et le versement initial choisi. */
  readonly demande = input.required<DemandeLivretA>();
  /** Demande mise à jour (code envoyé, puis convention signée). */
  readonly demandeChange = output<DemandeLivretA>();

  protected readonly conventionIndisponible = CONVENTION_INDISPONIBLE;
  protected readonly convention = signal<ConventionLivretA | null>(null);
  protected readonly conventionLue = signal(false);
  protected readonly saisie = signal('');
  protected readonly erreurCode = signal<string | null>(null);
  protected readonly erreur = signal<string | null>(null);
  protected readonly info = signal<string | null>(null);
  protected readonly envoi = signal(false);

  protected readonly codeEnvoye = computed(() => !!this.demande().signature?.codeEnvoyeLe);
  protected readonly montant = computed(() => formaterSolde(this.demande().versementInitialCentimes ?? 0));

  ngOnInit(): void {
    this.service.convention().subscribe({
      next: (convention) => {
        this.convention.set(convention);
        this.conventionLue.set(true);
      },
      error: () => this.conventionLue.set(true),
    });
  }

  protected envoyerCode(): void {
    this.erreur.set(null);
    this.info.set(null);
    this.envoi.set(true);
    this.service.envoyerCodeSignature(this.demande().reference).subscribe({
      next: (demande) => {
        this.envoi.set(false);
        this.saisie.set('');
        this.info.set(CODE_ENVOYE);
        this.demandeChange.emit(demande);
      },
      error: (erreur: HttpErrorResponse) => this.refus(erreur),
    });
  }

  protected signer(evenement: Event): void {
    evenement.preventDefault();
    const code = this.saisie().trim();
    if (!CODE.test(code)) {
      this.erreurCode.set(CODE_A_SAISIR);
      return;
    }
    this.erreurCode.set(null);
    this.erreur.set(null);
    this.info.set(null);
    this.envoi.set(true);
    this.service.signer(this.demande().reference, code).subscribe({
      next: (demande) => {
        this.envoi.set(false);
        this.demandeChange.emit(demande);
      },
      error: (erreur: HttpErrorResponse) => this.refus(erreur),
    });
  }

  private refus(erreur: HttpErrorResponse): void {
    this.envoi.set(false);
    // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
    if (erreur.status !== 401) {
      this.erreur.set(refusDe(erreur, INDISPONIBLE).texte);
    }
  }
}
