import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { RecetteService, STYLE_TEST, messageRefus } from './recette';
import { SaisieCliente } from './saisie-cliente';

// CU-543 (US-LOG-04) scénario 3 (PO 09/12/2026) : panne simulée du prochain versement libre d'une cliente, pour voir
// une erreur inattendue en error dans Grafana « Logs métier » et le message générique à l'écran. La panne arrive avant
// le débit (ni débit, ni versement signé), ne vaut qu'une fois, puis s'arrête toute seule. Gardée en mémoire du
// serveur : un redémarrage l'annule.
@Component({
  selector: 'app-panne-versement',
  imports: [RouterLink, SaisieCliente],
  template: `
    <section>
      <p class="aide">
        Le prochain <a routerLink="/versement-libre">versement libre</a> signé par cette cliente échoue sur une erreur inattendue,
        avant le débit : rien n’est débité ni enregistré. La panne s’arrête ensuite toute seule.
      </p>
      <app-saisie-cliente (cliente)="lire($event)" />
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (armee() !== null) {
        <p data-test="etat-panne">
          Prochain versement libre de la cliente {{ identifiant() }} :
          <strong>{{ armee() ? 'panne armée' : 'aucune panne' }}</strong>
        </p>
        @if (armee()) {
          <button type="button" data-test="annuler-panne" (click)="choisir(false)">Annuler la panne</button>
        } @else {
          <button type="button" data-test="armer-panne" (click)="choisir(true)">Armer la panne</button>
        }
      }
      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
    </section>
  `,
  styles: [STYLE_TEST],
})
export class PanneVersement {
  private readonly service = inject(RecetteService);
  protected readonly identifiant = signal('');
  protected readonly armee = signal<boolean | null>(null);
  protected readonly message = signal('');
  protected readonly erreur = signal('');

  protected lire(identifiant: string): void {
    this.debut();
    this.armee.set(null);
    this.identifiant.set(identifiant);
    this.service.panneVersement(identifiant).subscribe({
      next: (r) => this.armee.set(r.armee),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  protected choisir(armer: boolean): void {
    this.debut();
    this.service.choisirPanneVersement(this.identifiant(), armer).subscribe({
      next: (r) => {
        this.armee.set(r.armee);
        this.message.set(r.armee ? 'Panne armée pour le prochain versement libre.' : 'Panne annulée.');
      },
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  private debut(): void {
    this.message.set('');
    this.erreur.set('');
  }
}
