import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { formaterDate, formaterSolde } from '../comptes/comptes';
import { VirementsService } from '../versement/virements';
import { VirementsTestService, montantEnCentimes } from '../versement/virements-test';
import { CompteTest, RecetteService, messageRefus } from './recette';
import { SaisieCliente } from './saisie-cliente';

/** CU-147 critère 14 : motif du refus simulé de la banque destinataire. */
export const MOTIF_REFUS_BANQUE = 'Compte du bénéficiaire clôturé';

// D4 (PO, 27/11/2026) : page /test/virements (local, dev et qualif), sans session (PO, 30/11/2026) : virement entrant simulé
// (CU-143, TECH-04) et refus d'un virement exécuté (CU-147 critère 14) sur le compte courant de la cliente dont l'identifiant est
// saisi (IBAN masqué). Données factices. Le bouchon Vérification du Bénéficiaire (CU-145) a sa propre page.
@Component({
  selector: 'app-virements-test-page',
  imports: [RouterLink, SaisieCliente],
  template: `
    <main class="virements-test">
      <a routerLink="/test">← Outils de recette</a>
      <h1>Virements (test)</h1>
      <p>
        Environnement de test : données factices, aucun virement réel.
        <a routerLink="/test/verification-beneficiaire">Bouchon Vérification du Bénéficiaire (VoP)</a>
      </p>
      <app-saisie-cliente (cliente)="choisir($event)" />
      @if (message(); as m) {
        <p [class.erreur]="m.erreur" [class.succes]="!m.erreur" [attr.role]="m.erreur ? 'alert' : 'status'">{{ m.texte }}</p>
      }
      @if (compte(); as c) {
        <p data-test="compte">Compte courant : {{ c.ibanMasque }}</p>
        <h2>Simuler un virement entrant (CU-143)</h2>
        <form data-test="entrant" (submit)="simuler($event, montantSaisi.value, emetteur.value, libelle.value)">
          <label for="sim-montant">Montant (€)</label>
          <input #montantSaisi id="sim-montant" name="montant" inputmode="decimal" autocomplete="off" />
          <label for="sim-emetteur">Nom de l’émetteur</label>
          <input #emetteur id="sim-emetteur" name="emetteur" maxlength="70" autocomplete="off" />
          <label for="sim-libelle">Libellé</label>
          <input #libelle id="sim-libelle" name="libelle" maxlength="140" autocomplete="off" />
          <button type="submit" [disabled]="envoi()">Simuler</button>
        </form>

        <h2>Simuler un refus de la banque destinataire (CU-147 critère 14)</h2>
        @if (c.executes.length === 0) {
          <p>Aucun virement exécuté vers un bénéficiaire.</p>
        } @else {
          <ul data-test="executes">
            @for (m of c.executes; track m.virementId) {
              <li>
                {{ date(m.date) }} · {{ m.libelle }} · {{ montant(m.montantCentimes) }}
                <button type="button" [disabled]="envoi()" (click)="refuser(m.virementId)">Simuler un refus de la banque</button>
              </li>
            }
          </ul>
        }
      }
    </main>
  `,
  styles: `
    .virements-test { max-width: 900px; margin: 0 auto; padding: 40px 16px; font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; color: #0f1b33; }
    a { color: #0b2545; font-weight: 700; }
    h2 { color: #0b2545; margin-top: 28px; }
    form { display: grid; gap: 6px; max-width: 420px; }
    input { padding: 8px 10px; border: 1px solid #b7c3d9; border-radius: 8px; font: inherit; }
    button { justify-self: start; padding: 8px 14px; border-radius: 8px; border: 0; background: #0b2545; color: #fff; font: inherit; cursor: pointer; }
    button:disabled { opacity: 0.6; cursor: default; }
    li { margin: 8px 0; }
    .erreur { color: #b42318; font-weight: 700; }
    .succes { color: #067647; font-weight: 700; }
  `,
})
export class VirementsTestPage {
  private readonly recette = inject(RecetteService);
  private readonly entrants = inject(VirementsTestService);
  private readonly virements = inject(VirementsService);
  protected readonly date = formaterDate;
  protected readonly montant = formaterSolde;
  private readonly identifiant = signal('');
  protected readonly compte = signal<CompteTest | null>(null);
  protected readonly envoi = signal(false);
  protected readonly message = signal<{ texte: string; erreur: boolean } | null>(null);

  protected choisir(identifiant: string): void {
    this.identifiant.set(identifiant);
    this.message.set(null);
    this.compte.set(null);
    this.charger();
  }

  protected simuler(evenement: Event, montant: string, emetteur: string, libelle: string): void {
    evenement.preventDefault();
    const montantCentimes = montantEnCentimes(montant);
    if (montantCentimes === null) {
      this.message.set({ texte: 'Montant invalide', erreur: true });
      return;
    }
    this.envoi.set(true);
    this.message.set(null);
    this.entrants.simuler({ identifiant: this.identifiant(), montantCentimes, emetteur, libelle }).subscribe({
      next: (resultat) => {
        this.envoi.set(false);
        this.message.set({ texte: resultat.message, erreur: resultat.resultat !== 'CREDITE' });
        this.charger();
      },
      error: (erreur: HttpErrorResponse) => this.refus(erreur),
    });
  }

  protected refuser(virementId: number): void {
    this.envoi.set(true);
    this.message.set(null);
    this.virements.simulerRefus(virementId, MOTIF_REFUS_BANQUE).subscribe({
      next: (resultat) => {
        this.envoi.set(false);
        this.message.set({ texte: resultat.message, erreur: false });
        this.charger();
      },
      error: (erreur: HttpErrorResponse) => this.refus(erreur),
    });
  }

  private charger(): void {
    this.recette.compte(this.identifiant()).subscribe({
      next: (c) => this.compte.set(c),
      error: (refus: HttpErrorResponse) => this.message.set({ texte: messageRefus(refus), erreur: true }),
    });
  }

  private refus(erreur: HttpErrorResponse): void {
    this.envoi.set(false);
    const texte: unknown = erreur.error?.message;
    this.message.set({ texte: typeof texte === 'string' ? texte : 'La simulation n’a pas pu aboutir. Veuillez réessayer.', erreur: true });
  }
}
