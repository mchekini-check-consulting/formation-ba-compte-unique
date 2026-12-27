import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, afterNextRender, inject, input, output, signal, viewChild } from '@angular/core';
import { Beneficiaire, refusDe } from '../beneficiaires/beneficiaires';
import { formaterSolde } from '../comptes/comptes';
import { TAILLE_MAX } from '../dossier-immo/documents';
import { ErreurChamp } from '../pedagogie/erreur-champ';
import { montantEnCentimes } from './virements-test';
import { DemandeVirement, SeuilAtteint, VirementsService } from './virements';

const INTERROMPU = 'L’envoi a été interrompu. Réessayez : votre demande ne sera pas envoyée deux fois.';

// CU-707 : un seuil est atteint. Motif et justificatif pour le conseiller ; aucun code SMS, rien n'est débité.
@Component({
  selector: 'app-demande-accord',
  imports: [ErreurChamp],
  template: `
    <h4 #titre tabindex="-1">Accord de votre conseiller nécessaire</h4>
    <p class="alerte" data-test="seuil">{{ seuil().message }}</p>
    <dl class="recap">
      <dt>Bénéficiaire</dt><dd>{{ beneficiaire().libelle }} ({{ beneficiaire().nomVerifie }})</dd>
      <dt>IBAN</dt><dd>{{ beneficiaire().ibanMasque }}</dd>
      <dt>Montant</dt><dd>{{ montant() }}</dd>
    </dl>
    @if (!seuil().depotPossible) {
      <p class="ko" role="alert" data-test="depot-impossible">{{ seuil().messageDepot }}</p>
      <button type="button" class="secondaire" (click)="retour.emit()">Retour</button>
    } @else {
      @if (seuil().environnementTest) { <p class="alerte">Environnement de test : déposez uniquement des documents fictifs.</p> }
      <form (submit)="envoyer($event, motif.value)" novalidate>
        <label for="acc-motif">Motif du virement</label>
        <textarea #motif id="acc-motif" name="motif" rows="3" maxlength="300" required [attr.aria-invalid]="!!erreurDe('acc-motif')" [attr.aria-describedby]="erreurDe('acc-motif') ? 'acc-motif-erreur' : null"></textarea>
        <app-erreur-champ pour="acc-motif" [message]="erreurDe('acc-motif')" />
        <label for="acc-fichier">Justificatif (facture, devis, compromis de vente…)</label>
        <p class="aide" id="acc-aide">PDF, PNG ou JPEG, 10 Mo maximum. Un seul fichier.</p>
        <input id="acc-fichier" type="file" accept=".pdf,.png,.jpg,.jpeg" required [attr.aria-invalid]="!!erreurDe('acc-fichier')" [attr.aria-describedby]="'acc-aide' + (erreurDe('acc-fichier') ? ' acc-fichier-erreur' : '')" (change)="choisir($event)" />
        <app-erreur-champ pour="acc-fichier" [message]="erreurDe('acc-fichier')" />
        <p class="aide">Rien ne sera débité avant l’accord de votre conseiller et votre signature.</p>
        <div class="actions">
          <button type="submit" [disabled]="envoi()">{{ envoi() ? 'Envoi en cours…' : 'Envoyer ma demande' }}</button>
          <button type="button" class="secondaire" [disabled]="envoi()" (click)="retour.emit()">Retour</button>
        </div>
      </form>
    }
  `,
  styles: `
    :host { display: block; }
    h4 { color: #0b2545; font-size: 15px; margin: 0 0 8px; }
    p { line-height: 1.6; margin: 4px 0; color: #5d6887; }
    .alerte { background: #fff8e6; border-left: 4px solid #b7791f; border-radius: 8px; padding: 8px 12px; color: #0f1b33; }
    .ko { color: #b3261e; font-weight: 600; }
    .aide { font-size: 14px; }
    .recap { display: grid; grid-template-columns: auto 1fr; gap: 4px 16px; margin: 12px 0; }
    dt { color: #5d6887; }
    dd { margin: 0; color: #0f1b33; font-weight: 600; min-width: 0; overflow-wrap: anywhere; }
    form { display: grid; grid-template-columns: minmax(0, 1fr); gap: 6px; max-width: 420px; }
    label { font-size: 14px; color: #0f1b33; margin-top: 6px; }
    input, textarea { padding: 8px 10px; border: 1px solid #b7c3d9; border-radius: 8px; font: inherit; min-width: 0; width: 100%; box-sizing: border-box; background: #fff; }
    button { padding: 8px 14px; border-radius: 8px; border: 1px solid #0b2545; background: #0b2545; color: #fff; font: inherit; cursor: pointer; }
    button.secondaire { background: #fff; color: #0b2545; }
    button[disabled] { opacity: .6; cursor: default; }
    .actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 6px; }
  `,
})
export class DemandeAccord {
  readonly demande = input.required<DemandeVirement>();
  readonly beneficiaire = input.required<Beneficiaire>();
  readonly seuil = input.required<SeuilAtteint>();
  /** Demande enregistrée : message à afficher. */
  readonly envoyee = output<string>();
  /** L'accord n'est plus nécessaire (minuit est passé) : message du serveur. */
  readonly inutile = output<string>();
  readonly retour = output<void>();

  private readonly virements = inject(VirementsService);
  private readonly titre = viewChild.required<ElementRef<HTMLElement>>('titre');
  private readonly cle = crypto.randomUUID();
  private fichier: File | null = null;
  protected readonly envoi = signal(false);
  private readonly erreur = signal<{ champ: string; texte: string } | null>(null);

  constructor() {
    afterNextRender(() => this.titre().nativeElement.focus());
  }

  protected montant(): string {
    return formaterSolde(montantEnCentimes(this.demande().montant) ?? 0);
  }

  protected erreurDe(champ: string): string {
    const e = this.erreur();
    return e?.champ === champ ? e.texte : '';
  }

  protected choisir(evenement: Event): void {
    this.fichier = (evenement.target as HTMLInputElement).files?.[0] ?? null;
    this.erreur.set(null);
  }

  /** Première réponse manquante ou à corriger, null si tout y est. */
  private manque(motif: string): { champ: string; texte: string } | null {
    if (!motif.trim()) {
      return { champ: 'acc-motif', texte: 'Indiquez le motif de votre virement.' };
    }
    if (!this.fichier) {
      return { champ: 'acc-fichier', texte: 'Ajoutez un justificatif.' };
    }
    return this.fichier.size > TAILLE_MAX ? { champ: 'acc-fichier', texte: 'Fichier trop lourd : 10 Mo maximum.' } : null;
  }

  protected envoyer(evenement: Event, motif: string): void {
    evenement.preventDefault();
    if (this.envoi()) {
      return;
    }
    const manque = this.manque(motif);
    this.erreur.set(manque);
    if (manque) {
      document.getElementById(manque.champ)?.focus();
      return;
    }
    this.envoi.set(true);
    this.virements.demander(this.demande(), motif.trim(), this.fichier!, this.cle).subscribe({
      next: (d) => {
        const limite = new Date(d.echeance).toLocaleString('fr-FR', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Europe/Paris' }).replace(' ', ' à ');
        this.envoyee.emit(`Bloqué, en attente de votre conseiller. Rien n’a été débité. Réponse au plus tard le ${limite}.`);
      },
      error: (erreur: HttpErrorResponse) => {
        this.envoi.set(false);
        // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
        if (erreur.status === 401) {
          return;
        }
        const refus = refusDe(erreur, INTERROMPU);
        if (refus.termine) {
          this.inutile.emit(refus.texte);
        } else {
          this.erreur.set({ champ: 'acc-fichier', texte: refus.texte });
        }
      },
    });
  }
}
