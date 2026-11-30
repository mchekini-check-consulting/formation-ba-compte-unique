import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { LigneJournal, RecetteService, STYLE_TEST, leDate, messageRefus } from './recette';

// Outils de recette : page /test/journal, modifications faites depuis les pages /test/... (valeur avant et après).
@Component({
  selector: 'app-journal-recette',
  imports: [RouterLink],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Journal des modifications</h1>
      <p class="aide">
        Les 100 dernières modifications faites depuis les outils de recette. La date métier, les retraits d’ordres, le catalogue
        et la sécurité ont leur propre journal, sur leur page.
      </p>
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (lignes(); as l) {
        @if (l.length === 0) {
          <p class="aide">Aucune modification.</p>
        } @else {
          <div class="tableau">
            <table data-test="journal">
              <thead><tr><th scope="col">Date métier</th><th scope="col">Page</th><th scope="col">Objet</th><th scope="col">Avant</th><th scope="col">Après</th></tr></thead>
              <tbody>
                @for (m of l; track $index) {
                  <tr><td>{{ date(m.modifieeLe) }}</td><td>{{ m.page }}</td><td>{{ m.objet }}</td><td>{{ m.avant ?? '—' }}</td><td>{{ m.apres ?? '—' }}</td></tr>
                }
              </tbody>
            </table>
          </div>
        }
      }
    </main>
  `,
  styles: STYLE_TEST,
})
export class JournalRecettePage {
  protected readonly date = leDate;
  protected readonly lignes = signal<LigneJournal[] | null>(null);
  protected readonly erreur = signal('');

  constructor() {
    inject(RecetteService).journal().subscribe({
      next: (l) => this.lignes.set(l),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }
}
