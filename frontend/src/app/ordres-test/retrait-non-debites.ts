import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { DetailRetrait, OrdresTestService } from './ordres';

// Décision PO du 30/11/2026 : sur /test/ordres (local, dev et qualif), retire d'un contrat souscrit les versements qui
// n'ont pas débité le compte courant. Le détail est toujours relu avant de confirmer ; chaque retrait est journalisé.
@Component({
  selector: 'app-retrait-non-debites',
  template: `
    <h2>Versements non débités d’un contrat souscrit</h2>
    <form class="ligne" data-test="non-debites" (submit)="voir($event)">
      <label>Contrat <input id="contrat-non-debites" maxlength="30" [value]="contrat()" (change)="changer($event)" /></label>
      <button type="submit" class="secondaire">Voir le détail</button>
    </form>
    @if (erreur()) {
      <p class="erreur" role="alert">{{ erreur() }}</p>
    }
    @if (message()) {
      <p class="succes" role="status">{{ message() }}</p>
    }
    @if (detail(); as d) {
      <ul data-test="detail-non-debites">
        <li>Débité à la signature : {{ euros(d.montantSouscription) }}</li>
        <li>Gardés : {{ d.gardes }} ordre(s), {{ euros(d.montantGarde) }}</li>
        <li>Retirés : {{ d.retires }} ordre(s), {{ euros(d.montantRetire) }}</li>
        <li>Autres ordres, non touchés : {{ d.autres }}</li>
      </ul>
      @if (!d.coherent) {
        <p class="erreur">Les ordres gardés ne font pas le montant débité : le retrait est refusé.</p>
      } @else if (d.retires > 0) {
        <button type="button" class="danger" data-test="retirer" (click)="retirer()">Retirer ces {{ d.retires }} ordre(s)</button>
      }
    }
  `,
  styles: `
    h2 { color: #0b2545; margin: 32px 0 12px; font-size: 20px; }
    .ligne { display: flex; flex-wrap: wrap; gap: 8px; align-items: flex-end; }
    label { display: flex; flex-direction: column; gap: 6px; font-weight: 700; font-size: 14px; }
    input { padding: 9px 12px; border: 1px solid #d9dee6; border-radius: 10px; font: inherit; font-weight: 400; min-width: 0; }
    button { padding: 10px 18px; border-radius: 10px; border: 1px solid #0b2545; background: #fff; color: #0b2545; font-weight: 700; cursor: pointer; }
    button.danger { background: #b42318; border-color: #b42318; color: #fff; }
    .erreur { color: #b42318; font-weight: 700; }
    .succes { color: #067647; font-weight: 700; }
  `,
})
export class RetraitNonDebites {
  private readonly service = inject(OrdresTestService);
  protected readonly contrat = signal('');
  protected readonly detail = signal<DetailRetrait | null>(null);
  protected readonly erreur = signal('');
  protected readonly message = signal('');

  protected changer(event: Event): void {
    this.contrat.set((event.target as HTMLInputElement).value);
    this.detail.set(null);
  }

  protected euros(montant: number): string {
    return `${montant.toLocaleString('fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).replace(/\s/g, ' ')} €`;
  }

  protected voir(event: Event): void {
    event.preventDefault();
    this.effacer();
    this.service.apercuNonDebites(this.contrat().trim()).subscribe({
      next: (detail) => this.detail.set(detail),
      error: (refus: HttpErrorResponse) => this.erreur.set(refus.error?.message ?? 'Le détail n’a pas pu être lu : rien n’est retiré.'),
    });
  }

  protected retirer(): void {
    const contrat = this.detail()!.numeroContrat;
    this.effacer();
    this.service.retirerNonDebites(contrat).subscribe({
      next: (d) => this.message.set(`${d.retires} ordre(s) retiré(s), ${this.euros(d.montantRetire)} ; ${d.gardes} gardé(s), ${this.euros(d.montantGarde)}.`),
      error: (refus: HttpErrorResponse) => this.erreur.set(refus.error?.message ?? 'Le retrait n’a pas abouti. Réessayez.'),
    });
  }

  private effacer(): void {
    this.erreur.set('');
    this.message.set('');
    this.detail.set(null);
  }
}
