import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { RecetteService, ResultatControle, STYLE_TEST, messageRefus } from './recette';
import { SaisieCliente } from './saisie-cliente';

const RESULTATS: { code: ResultatControle; libelle: string }[] = [
  { code: 'NORMAL', libelle: 'Normal (selon l’identité)' },
  { code: 'PPE', libelle: 'PPE' },
  { code: 'GEL', libelle: 'Gel des avoirs' },
  { code: 'SANS_REPONSE', libelle: 'Sans réponse (environ 20 secondes)' },
];

// CU-494 : résultat du prochain contrôle gel des avoirs / PPE d'une cliente (souscription PER et assurance vie,
// proposition de supports, Livret A), enregistré en base, puis remis à « normal » après usage.
@Component({
  selector: 'app-controle-ppe',
  imports: [RouterLink, SaisieCliente],
  template: `
    <section>
      <p class="aide">
        Enregistré sur le serveur pour cette cliente, puis remis à « normal » après un contrôle. Souscription : le contrôle est fait quand
        elle demande le code de signature. Décision d’un responsable : <a routerLink="/test/ppe">demandes PPE</a>.
      </p>
      <app-saisie-cliente (cliente)="lire($event)" />
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (resultat(); as actuel) {
        <fieldset data-test="resultats">
          <legend>Prochain contrôle de la cliente {{ identifiant() }}</legend>
          @for (r of resultats; track r.code) {
            <label><input type="radio" name="resultat-controle" [value]="r.code" [checked]="actuel === r.code" (change)="choisir(r.code)" /> {{ r.libelle }}</label>
          }
        </fieldset>
      }
      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
    </section>
  `,
  styles: [STYLE_TEST, `
    fieldset { border: 1px dashed #b7c3d9; border-radius: 12px; padding: 12px 16px; }
    fieldset label { display: flex; gap: 8px; font-weight: 400; align-items: center; }
    legend { font-weight: 700; padding: 0 6px; }
  `],
})
export class ControlePpe {
  private readonly service = inject(RecetteService);
  protected readonly resultats = RESULTATS;
  protected readonly identifiant = signal('');
  protected readonly resultat = signal<ResultatControle | null>(null);
  protected readonly message = signal('');
  protected readonly erreur = signal('');

  protected lire(identifiant: string): void {
    this.debut();
    this.resultat.set(null);
    this.identifiant.set(identifiant);
    this.service.controlePpe(identifiant).subscribe({
      next: (r) => this.resultat.set(r.resultat),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  protected choisir(resultat: ResultatControle): void {
    this.debut();
    this.service.choisirControlePpe(this.identifiant(), resultat).subscribe({
      next: (r) => {
        this.resultat.set(r.resultat);
        this.message.set('Choix enregistré pour le prochain contrôle.');
      },
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  private debut(): void {
    this.message.set('');
    this.erreur.set('');
  }
}
