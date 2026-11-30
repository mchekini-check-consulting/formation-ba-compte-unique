import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { PRODUITS_TEST, PROFILS_TEST, RapportTest, RecetteService, STYLE_TEST, leDate, messageRefus } from './recette';
import { SaisieCliente } from './saisie-cliente';

// CU-491 : page /test/adequation (local, dev et qualif) : rapports d'adéquation enregistrés à chaque proposition.
@Component({
  selector: 'app-adequation-test',
  imports: [RouterLink, SaisieCliente],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Rapports d’adéquation</h1>
      <p class="aide">Un rapport est enregistré chaque fois que la liste des supports est proposée à une cliente au profil validé. Les 50 derniers.</p>
      <app-saisie-cliente (cliente)="afficher($event)" />
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (rapports(); as lignes) {
        @if (lignes.length === 0) {
          <p class="aide">Aucun rapport pour cette cliente.</p>
        } @else {
          <div class="tableau">
            <table data-test="rapports">
              <thead>
                <tr><th scope="col">Date</th><th scope="col">Cliente</th><th scope="col">Produit</th><th scope="col">Profil utilisé</th><th scope="col">Supports proposés</th></tr>
              </thead>
              <tbody>
                @for (r of lignes; track $index) {
                  <tr>
                    <td>{{ date(r.proposeLe) }}</td><td>{{ identifiant() }}</td><td>{{ produits[r.produit] }}</td><td>{{ profil(r.profil) }}</td>
                    <td>
                      <details>
                        <summary>{{ r.nombre }} supports, niveau de risque maximum {{ r.niveauMaximum ?? '—' }}</summary>
                        <ul>
                          @for (s of r.supports; track s.codeIsin) {
                            <li>{{ s.codeIsin }} {{ s.nom ?? '(retiré du catalogue)' }}{{ s.niveauRisque === null ? '' : ', niveau ' + s.niveauRisque }}</li>
                          }
                        </ul>
                      </details>
                    </td>
                  </tr>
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
export class AdequationTest {
  private readonly service = inject(RecetteService);
  protected readonly produits = PRODUITS_TEST;
  protected readonly date = leDate;
  protected readonly identifiant = signal('');
  protected readonly rapports = signal<RapportTest[] | null>(null);
  protected readonly erreur = signal('');

  protected profil(code: string): string {
    return (PROFILS_TEST as Record<string, string>)[code] ?? code;
  }

  protected afficher(identifiant: string): void {
    this.erreur.set('');
    this.rapports.set(null);
    this.identifiant.set(identifiant);
    this.service.adequation(identifiant).subscribe({
      next: (r) => this.rapports.set(r),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }
}
