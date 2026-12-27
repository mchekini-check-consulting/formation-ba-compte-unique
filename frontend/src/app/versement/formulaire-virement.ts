import { ErreurChamp } from '../pedagogie/erreur-champ';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, ElementRef, Injector, OnInit, afterNextRender, computed, inject, output, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Beneficiaire, BeneficiairesService, refusDe } from '../beneficiaires/beneficiaires';
import { formaterSolde } from '../comptes/comptes';
import { montantEnCentimes } from './virements-test';
import { DemandeAccord } from './demande-accord';
import { DemandesConseiller } from './demandes-conseiller';
import { DemandeVirement, Recapitulatif, SeuilAtteint, VirementsService } from './virements';

/** Lot 7 : champ = id du champ concerné ; le message d'erreur s'affiche alors juste sous lui (composant commun). */
type Message = { texte: string; erreur: boolean; champ?: string };
type Liste = { lue: false } | { lue: true; erreur: boolean; beneficiaires: Beneficiaire[] };

const INDISPONIBLE = 'Le virement est momentanément indisponible. Veuillez réessayer plus tard.';
const CONNEXION_COUPEE =
  'La connexion a été coupée. Votre virement est peut-être déjà parti : vérifiez l’historique de vos mouvements avant de recommencer.';
const LIBELLE_MAX = 140;

// CU-147 (US-21) : « Faire un virement » vers un de mes bénéficiaires (CU-146), sur la page Virement.
// 1. Choix d'un bénéficiaire de la liste : son nom et son IBAN masqué sont affichés, jamais ressaisis (critère 2).
// 2. Montant et libellé ; contrôles immédiats (montant, libellé), puis ceux du backend (solde, premier virement...).
// CU-707 : un seuil est atteint -> motif et justificatif pour le conseiller (DemandeAccord), sans code SMS ; les demandes
//    et la signature d'un virement autorisé sont sous le formulaire (DemandesConseiller).
// 3. Récapitulatif et code reçu par SMS : le virement n'est exécuté qu'avec le bon code (critères 9 à 12).
@Component({
  selector: 'app-formulaire-virement',
  imports: [RouterLink, ErreurChamp, DemandeAccord, DemandesConseiller],
  template: `
    <section class="virement" aria-label="Virement vers un bénéficiaire">
      <h3>Virement vers un bénéficiaire</h3>
      @if (message(); as m) {
        @if (!m.champ) {
          <p class="message" tabindex="-1" [class.ko]="m.erreur" [attr.role]="m.erreur ? 'alert' : 'status'">{{ m.texte }}</p>
        }
      }
      @if (liste(); as l) {
        @if (!l.lue) {
          <p>Chargement…</p>
        } @else if (l.erreur) {
          <p role="alert">Vos bénéficiaires sont momentanément indisponibles.</p>
        } @else if (l.beneficiaires.length === 0) {
          <p class="vide">
            Aucun bénéficiaire enregistré. <a routerLink="/beneficiaires">Ajoutez un bénéficiaire</a> pour lui faire un virement.
          </p>
        } @else if (accord(); as a) {
          <app-demande-accord [demande]="a.demande" [beneficiaire]="a.beneficiaire" [seuil]="a.seuil" (envoyee)="demandeEnvoyee($event)" (inutile)="fermerAccord($event)" (retour)="fermerAccord('')" />
        } @else if (recap(); as r) {
          <form class="signature" (submit)="signer($event, code.value)">
            <dl class="recap">
              <dt>Bénéficiaire</dt><dd>{{ r.beneficiaire }} ({{ r.nomBeneficiaire }})</dd>
              <dt>IBAN</dt><dd>{{ r.ibanMasque }}</dd>
              <dt>Montant</dt><dd>{{ euros(r.montantCentimes) }}</dd>
              <dt>Libellé</dt><dd>{{ r.libelle }}</dd>
            </dl>
            <p>{{ r.message }}</p>
            <label for="vir-code">Code reçu par SMS</label>
            <input #code id="vir-code" name="code" inputmode="numeric" maxlength="6" autocomplete="one-time-code"
              [attr.aria-invalid]="!!erreurDe('vir-code')" [attr.aria-describedby]="erreurDe('vir-code') ? 'vir-code-erreur' : null" />
            <app-erreur-champ pour="vir-code" [message]="erreurDe('vir-code')" />
            <div class="actions">
              <button type="submit" [disabled]="envoi()">Valider le virement</button>
              <button type="button" class="secondaire" (click)="annuler()">Annuler</button>
            </div>
          </form>
        } @else {
          <form class="saisie" (submit)="preparer($event, montant.value, libelle.value)">
            <label for="vir-beneficiaire">Bénéficiaire</label>
            <select #choix id="vir-beneficiaire" name="beneficiaire" (change)="choisir(choix.value)">
              @for (b of l.beneficiaires; track b.id) {
                <option [value]="b.id" [selected]="b.id === choisi()?.id">{{ b.libelle }}</option>
              }
            </select>
            @if (choisi(); as b) {
              <p class="verifie">{{ b.nomVerifie }} · {{ b.ibanMasque }}</p>
            }
            <label for="vir-montant">Montant (€)</label>
            <input #montant id="vir-montant" name="montant" inputmode="decimal" autocomplete="off" [value]="reprise()?.montant ?? ''"
              [attr.aria-invalid]="!!erreurDe('vir-montant')" [attr.aria-describedby]="erreurDe('vir-montant') ? 'vir-montant-erreur' : null" />
            <app-erreur-champ pour="vir-montant" [message]="erreurDe('vir-montant')" />
            <label for="vir-libelle">Libellé</label>
            <input #libelle id="vir-libelle" name="libelle" autocomplete="off" [value]="reprise()?.libelle ?? ''"
              [attr.aria-invalid]="!!erreurDe('vir-libelle')" [attr.aria-describedby]="erreurDe('vir-libelle') ? 'vir-libelle-erreur' : null" />
            <app-erreur-champ pour="vir-libelle" [message]="erreurDe('vir-libelle')" />
            <app-erreur-champ pour="vir-saisie" [message]="erreurDe('vir-saisie')" />
            <button type="submit" [disabled]="envoi()">Continuer</button>
          </form>
        }
      }
    </section>
    <app-demandes-conseiller [actualisation]="actualisation()" (code)="signerDemande($event)" />
  `,
  styles: `
    .virement { background: #fff; border: 1px solid #e5eaf3; border-radius: 20px; padding: 24px; margin-bottom: 20px; }
    h3 { color: #0b2545; font-size: 16px; margin: 0 0 12px; }
    p { color: #5d6887; line-height: 1.6; margin: 4px 0; }
    form { display: grid; gap: 6px; max-width: 420px; }
    label { font-size: 14px; color: #0f1b33; margin-top: 6px; }
    input, select { padding: 8px 10px; border: 1px solid #b7c3d9; border-radius: 8px; font: inherit; min-width: 0; background: #fff; }
    button { justify-self: start; padding: 8px 14px; border-radius: 8px; border: 1px solid #0b2545; background: #0b2545; color: #fff; font: inherit; cursor: pointer; }
    button.secondaire { background: #fff; color: #0b2545; }
    button[disabled] { opacity: .6; cursor: default; }
    .actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 6px; }
    .verifie { font-size: 14px; }
    .recap { display: grid; grid-template-columns: auto 1fr; gap: 4px 16px; margin: 0 0 8px; }
    .recap dt { color: #5d6887; }
    .recap dd { margin: 0; color: #0f1b33; font-weight: 600; overflow-wrap: anywhere; }
    .message { font-weight: 600; color: #0a7d63; }
    .ko { color: #b3261e; }
  `,
})
export class FormulaireVirement implements OnInit {
  /** Virement exécuté, ou peut-être exécuté (connexion coupée) : la page recharge le solde et les mouvements. */
  readonly execute = output<void>();

  private readonly beneficiaires = inject(BeneficiairesService);
  private readonly virements = inject(VirementsService);

  protected readonly liste = signal<Liste>({ lue: false });
  protected readonly choixId = signal<number | null>(null);
  protected readonly recap = signal<Recapitulatif | null>(null);
  /** CU-707 : virement à soumettre au conseiller. */
  protected readonly accord = signal<{ demande: DemandeVirement; beneficiaire: Beneficiaire; seuil: SeuilAtteint } | null>(null);
  /** Saisie remise dans le formulaire au retour de la demande au conseiller ; vidée dès que le virement avance. */
  protected readonly reprise = signal<DemandeVirement | null>(null);
  protected readonly actualisation = signal(0);
  private derniere: { demande: DemandeVirement; beneficiaire: Beneficiaire } | null = null;
  private readonly element = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injecteur = inject(Injector);
  protected readonly envoi = signal(false);
  protected readonly message = signal<Message | null>(null);
  protected readonly euros = formaterSolde;

  /** Bénéficiaire choisi : le premier de la liste par défaut. */
  protected readonly choisi = computed(() => {
    const liste = this.liste();
    if (!liste.lue) {
      return null;
    }
    return liste.beneficiaires.find((b) => b.id === this.choixId()) ?? liste.beneficiaires[0] ?? null;
  });

  ngOnInit(): void {
    this.beneficiaires.lister().subscribe({
      next: (beneficiaires) => this.liste.set({ lue: true, erreur: false, beneficiaires }),
      error: (erreur: HttpErrorResponse) => {
        // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
        if (erreur.status !== 401) {
          this.liste.set({ lue: true, erreur: true, beneficiaires: [] });
        }
      },
    });
  }

  protected choisir(id: string): void {
    this.choixId.set(Number(id));
  }

  // Critères 3 et 7 contrôlés tout de suite ; les autres par le backend (message exact du ticket).
  protected preparer(evenement: Event, montant: string, libelle: string): void {
    evenement.preventDefault();
    const beneficiaire = this.choisi();
    if (!beneficiaire) {
      return;
    }
    if (montantEnCentimes(montant) === null) {
      this.message.set({ texte: 'Montant invalide', erreur: true, champ: 'vir-montant' });
      return;
    }
    if (libelle.trim().length > LIBELLE_MAX) {
      this.message.set({ texte: 'Libellé trop long', erreur: true, champ: 'vir-libelle' });
      return;
    }
    this.envoi.set(true);
    this.message.set(null);
    const demande = { beneficiaireId: beneficiaire.id, montant, libelle };
    this.derniere = { demande, beneficiaire };
    this.virements.preparer(demande).subscribe({
      next: (recap) => {
        this.envoi.set(false);
        this.reprise.set(null);
        this.recap.set(recap);
      },
      error: (erreur: HttpErrorResponse) => this.refus(erreur, 'vir-saisie'),
    });
  }

  protected signer(evenement: Event, code: string): void {
    evenement.preventDefault();
    const recap = this.recap();
    if (!recap) {
      return;
    }
    this.envoi.set(true);
    this.message.set(null);
    this.virements.signer(recap.virementId, code.trim()).subscribe({
      next: (execution) => {
        this.envoi.set(false);
        this.recap.set(null);
        this.message.set({ texte: execution.message, erreur: false });
        this.actualisation.update((n) => n + 1);
        this.execute.emit();
      },
      error: (erreur: HttpErrorResponse) => {
        // Pas de réponse : le serveur a peut-être débité. La saisie se ferme et tout est relu, sans rien renvoyer.
        if (erreur.status === 0) {
          this.envoi.set(false);
          this.recap.set(null);
          this.message.set({ texte: CONNEXION_COUPEE, erreur: true });
          this.focus('.message');
          this.actualisation.update((n) => n + 1);
          this.execute.emit();
          return;
        }
        if (this.refus(erreur, 'vir-code')?.termine) {
          this.recap.set(null);
          this.actualisation.update((n) => n + 1);
        }
      },
    });
  }

  protected annuler(): void {
    this.recap.set(null);
    this.message.set(null);
  }

  protected demandeEnvoyee(texte: string): void {
    this.reprise.set(null);
    this.accord.set(null);
    this.actualisation.update((n) => n + 1);
    this.message.set({ texte, erreur: false });
    this.focus('.message');
  }

  /** texte : raison donnée par le serveur (accord devenu inutile), vide si la cliente revient en arrière. */
  protected fermerAccord(texte: string): void {
    this.reprise.set(this.accord()?.demande ?? null);
    this.accord.set(null);
    this.message.set(texte ? { texte, erreur: false } : null);
    this.focus(texte ? '.message' : '#vir-montant');
  }

  /** Virement autorisé par le conseiller : le code vient d'être envoyé. */
  protected signerDemande(recap: Recapitulatif): void {
    this.derniere = null;
    this.reprise.set(null);
    this.accord.set(null);
    this.message.set(null);
    this.recap.set(recap);
    this.focus('#vir-code');
  }

  private focus(selecteur: string): void {
    afterNextRender(() => this.element.nativeElement.querySelector<HTMLElement>(selecteur)?.focus(), { injector: this.injecteur });
  }

  /** Message d'erreur du champ, vide sinon. */
  protected erreurDe(champ: string): string {
    const m = this.message();
    return m?.erreur && m.champ === champ ? m.texte : '';
  }

  // Refus du serveur, mot pour mot, sous le champ envoyé ; parcours terminé (formulaire refermé) : en haut.
  private refus(erreur: HttpErrorResponse, champ: string): { termine: boolean } | null {
    this.envoi.set(false);
    // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
    if (erreur.status === 401) {
      return null;
    }
    if (erreur.error?.seuil && this.derniere) {
      this.message.set(null);
      this.accord.set({ ...this.derniere, seuil: erreur.error as SeuilAtteint });
      return { termine: true };
    }
    const refus = refusDe(erreur, INDISPONIBLE);
    this.message.set({ texte: refus.texte, erreur: true, champ: refus.termine ? undefined : champ });
    return refus;
  }
}
