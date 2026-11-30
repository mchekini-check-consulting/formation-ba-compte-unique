import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, output, signal } from '@angular/core';
import { RecetteService, STYLE_TEST, VersementReparti as Resultat, enEuros, messageRefus, nombreSaisi } from './recette';

// Décision PO du 30/11/2026 : « Verser » de /gestion étant « Bientôt », un versement réparti par la gestion pilotée se passe
// ici, sur un contrat de test seulement (critères de CU-338 : 80 € et 98,77 € de non coté).
@Component({
  selector: 'app-versement-reparti',
  template: `
    <h2>Versement réparti (contrat de test en gestion pilotée)</h2>
    <form class="ligne" data-test="versement-reparti" (submit)="verser($event, contrat.value, montant.value)">
      <label>Contrat de test <input #contrat maxlength="30" autocomplete="off" placeholder="AV-TEST-…" /></label>
      <label>Montant (€) <input #montant class="court" inputmode="decimal" autocomplete="off" /></label>
      <button type="submit" [disabled]="envoi()">Verser</button>
    </form>
    @if (erreur()) {
      <p class="erreur" role="alert">{{ erreur() }}</p>
    }
    @if (resultat(); as r) {
      <p class="succes" role="status">Versement réparti : un ordre « demandé » par support.</p>
      <ul data-test="repartition">
        @for (l of r.repartition; track l.codeIsin) {
          <li>{{ l.codeIsin }} : {{ euros(l.montant) }}</li>
        }
      </ul>
    }
  `,
  styles: STYLE_TEST,
})
export class VersementRepartiTest {
  private readonly service = inject(RecetteService);
  readonly verse = output<void>();
  protected readonly euros = enEuros;
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  protected readonly resultat = signal<Resultat | null>(null);

  protected verser(evenement: Event, contrat: string, saisie: string): void {
    evenement.preventDefault();
    this.resultat.set(null);
    this.erreur.set('');
    const montant = nombreSaisi(saisie);
    if (!contrat.trim() || !montant) {
      this.erreur.set('Indiquez un contrat de test et un montant positif, par exemple 1000 ou 1234,56.');
      return;
    }
    this.envoi.set(true);
    this.service.verser(contrat.trim(), montant).subscribe({
      next: (r) => {
        this.envoi.set(false);
        this.resultat.set(r);
        this.verse.emit();
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus, 'Le versement n’a pas pu être enregistré.'));
      },
    });
  }
}
