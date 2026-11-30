import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { PROFILS_TEST, RecetteService, STYLE_TEST, SignalementTest, enEuros, leDate, messageRefus } from './recette';

// CU-476 : page /test/back-office (local, dev et qualif), en attendant un écran back-office : supports non cotés dont le
// niveau de risque dépasse le maximum du profil de gestion (prudent 3, équilibré 4, dynamique 6).
@Component({
  selector: 'app-back-office-test',
  imports: [RouterLink],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Back-office : supports non cotés signalés</h1>
      <p class="aide">
        Signalés au passage en gestion pilotée et à chaque changement de profil en gestion pilotée, quand le niveau de risque
        dépasse le maximum du profil (prudent 3, équilibré 4, dynamique 6). Les 50 derniers.
      </p>
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (signalements(); as lignes) {
        @if (lignes.length === 0) {
          <p class="aide">Aucun signalement.</p>
        } @else {
          <div class="tableau">
            <table data-test="signalements">
              <thead>
                <tr>
                  <th scope="col">Contrat</th><th scope="col">Support</th><th scope="col" class="droite">Montant</th>
                  <th scope="col">Niveau de risque</th><th scope="col">Profil de gestion</th><th scope="col">Signalé le</th><th scope="col">Statut</th>
                </tr>
              </thead>
              <tbody>
                @for (s of lignes; track $index) {
                  <tr>
                    <td>{{ s.numeroContrat }}</td><td>{{ s.support ?? 'Support retiré du catalogue' }} ({{ s.codeIsin }})</td>
                    <td class="droite">{{ euros(s.montant) }}</td><td>{{ s.niveauRisque }}</td><td>{{ profils[s.profil] }}</td>
                    <td>{{ date(s.signaleLe) }}</td><td><span class="etiquette">{{ s.statut === 'A_TRAITER' ? 'À traiter' : s.statut }}</span></td>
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
export class BackOfficeTest {
  protected readonly profils = PROFILS_TEST;
  protected readonly euros = enEuros;
  protected readonly date = leDate;
  protected readonly signalements = signal<SignalementTest[] | null>(null);
  protected readonly erreur = signal('');

  constructor() {
    inject(RecetteService).signalements().subscribe({
      next: (s) => this.signalements.set(s),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }
}
