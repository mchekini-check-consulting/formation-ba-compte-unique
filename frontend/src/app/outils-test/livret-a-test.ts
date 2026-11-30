import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { LivretAService } from '../livret-a/livret-a';
import { DemarcheLivretA, RecetteService, messageRefus } from './recette';
import { SaisieCliente } from './saisie-cliente';

/** CU-296 : motif proposé par défaut pour un refus simulé du certificat. */
export const MOTIF_REFUS_TEST = 'Certificat illisible';

// D4 (PO, 27/11/2026) : page /test/livret-a (local, dev et qualif), sans session (PO, 30/11/2026). Simulations sur la démarche
// en cours de la cliente dont l'identifiant est saisi : validation d'un responsable pour une PPE (CU-28 critère 9), expiration du
// délai de l'administration fiscale (CU-295 critère 5), validation ou refus du certificat de clôture (CU-296).
@Component({
  selector: 'app-livret-a-test',
  imports: [RouterLink, SaisieCliente],
  template: `
    <main class="livret-a-test">
      <a routerLink="/test">← Outils de recette</a>
      <h1>Livret A (test)</h1>
      <p>
        Démarche de la cliente dont l’identifiant est saisi. Réponses des bouchons : <a routerLink="/test/scenarios">Scénarios</a> ·
        date limite et relance à J-15 : <a routerLink="/test/date-metier">Date métier</a>.
      </p>
      <app-saisie-cliente (cliente)="choisir($event)" />
      @if (message(); as m) {
        <p [class.erreur]="m.erreur" [class.succes]="!m.erreur" [attr.role]="m.erreur ? 'alert' : 'status'">{{ m.texte }}</p>
      }
      @if (lu()) {
        <h2>Contrôle d’identité (CU-28)</h2>
        @if (controle(); as c) {
          <p data-test="controle">{{ c.message }}</p>
          @if (c.statut === 'ATTENTE_RESPONSABLE') {
            <button type="button" data-test="responsable" [disabled]="envoi()" (click)="validerResponsable(c.reference)">
              Simuler la validation du responsable
            </button>
          }
        } @else {
          <p>Aucun contrôle d’identité en cours.</p>
        }

        <h2>Demande de Livret A (CU-295, CU-296)</h2>
        @if (demande(); as d) {
          <p data-test="demande">{{ d.message }}</p>
          @if (d.statut === 'EN_COURS_DE_VERIFICATION' && d.interrogationLe && !d.retard) {
            <button type="button" data-test="expiration" [disabled]="envoi()" (click)="agir(service.simulerExpirationDelai(d.reference))">
              Simuler l’expiration du délai
            </button>
          }
          @if (d.statut === 'CERTIFICAT_A_VERIFIER') {
            <button type="button" data-test="valider-certificat" [disabled]="envoi()" (click)="agir(service.simulerValidationCertificat(d.reference))">
              Simuler la validation du certificat par un conseiller
            </button>
            <p class="refus">
              <label for="motif-refus">Motif du refus</label>
              <input #motif id="motif-refus" type="text" [value]="motifRefus" />
              <button type="button" data-test="refuser-certificat" [disabled]="envoi()" (click)="agir(service.simulerRefusCertificat(d.reference, motif.value))">
                Simuler le refus du certificat par un conseiller
              </button>
            </p>
          }
        } @else {
          <p>Aucune demande de Livret A en cours.</p>
        }
      }
    </main>
  `,
  styles: `
    .livret-a-test { max-width: 900px; margin: 0 auto; padding: 40px 16px; font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; color: #0f1b33; }
    a { color: #0b2545; font-weight: 700; }
    h2 { color: #0b2545; margin-top: 28px; }
    button { padding: 8px 14px; border-radius: 8px; border: 0; background: #0b2545; color: #fff; font: inherit; cursor: pointer; }
    button:disabled { opacity: 0.6; cursor: default; }
    .refus { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
    input { padding: 6px 8px; border: 1px solid #c9d3e6; border-radius: 6px; font: inherit; }
    .erreur { color: #b42318; font-weight: 700; }
    .succes { color: #067647; font-weight: 700; }
  `,
})
export class LivretATest {
  protected readonly service = inject(LivretAService);
  protected readonly motifRefus = MOTIF_REFUS_TEST;
  protected readonly lu = signal(false);
  private readonly recette = inject(RecetteService);
  private readonly identifiant = signal('');
  protected readonly demande = signal<DemarcheLivretA['demande']>(null);
  protected readonly controle = signal<DemarcheLivretA['controle']>(null);
  protected readonly envoi = signal(false);
  protected readonly message = signal<{ texte: string; erreur: boolean } | null>(null);

  protected choisir(identifiant: string): void {
    this.identifiant.set(identifiant);
    this.message.set(null);
    this.lu.set(false);
    this.charger();
  }

  protected validerResponsable(reference: string): void {
    this.agir(this.service.simulerValidationResponsable(reference));
  }

  /** Simulation sur la démarche en cours, puis relecture de son état. */
  protected agir(appel: Observable<unknown>): void {
    this.envoi.set(true);
    this.message.set(null);
    appel.subscribe({
      next: () => {
        this.envoi.set(false);
        this.message.set({ texte: 'Simulation enregistrée : revenez sur « Ouvrir mon Livret A ».', erreur: false });
        this.charger();
      },
      error: (erreur: HttpErrorResponse) => {
        this.envoi.set(false);
        const texte: unknown = erreur.error?.message;
        this.message.set({ texte: typeof texte === 'string' ? texte : 'La simulation n’a pas pu aboutir.', erreur: true });
      },
    });
  }

  private charger(): void {
    this.recette.livretA(this.identifiant()).subscribe({
      next: (d) => {
        this.demande.set(d.demande);
        this.controle.set(d.controle);
        this.lu.set(true);
      },
      error: (refus: HttpErrorResponse) => this.message.set({ texte: messageRefus(refus), erreur: true }),
    });
  }
}
