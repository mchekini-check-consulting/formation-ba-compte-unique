import { Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { EtatsFonctionnalites, FonctionnalitesService } from './fonctionnalites';

// Lot 3 : page /test/fonctionnalites (dev et qualif) : état de chaque interrupteur de l'environnement.
@Component({
  selector: 'app-fonctionnalites-test',
  imports: [RouterLink],
  template: `
    <main class="fonctionnalites-test">
      <a routerLink="/test">← Outils de recette</a>
      <h1>Interrupteurs des fonctionnalités</h1>
      <p>« Disponible » : le bouton mène à la fonctionnalité ; « Bientôt » : bouton désactivé. Réglés dans helm.yaml (FONCTIONNALITE_*).</p>
      <table data-test="interrupteurs">
        <thead><tr><th scope="col">Fonctionnalité</th><th scope="col">État</th></tr></thead>
        <tbody>
          @for (e of etats(); track e.cle) {
            <tr><td>{{ e.cle }}</td><td [class.actif]="e.active">{{ e.active ? 'Disponible' : 'Bientôt' }}</td></tr>
          } @empty {
            <tr><td colspan="2">Interrupteurs indisponibles.</td></tr>
          }
        </tbody>
      </table>
    </main>
  `,
  styles: `
    .fonctionnalites-test { max-width: 900px; margin: 0 auto; padding: 40px 16px; font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; color: #0f1b33; }
    a { color: #0b2545; font-weight: 700; }
    table { border-collapse: collapse; width: 100%; }
    th, td { text-align: left; padding: 8px 10px; border-bottom: 1px solid #e5eaf3; }
    .actif { color: #067647; font-weight: 700; }
    li { margin: 6px 0; }
  `,
})
export class FonctionnalitesTest {
  private readonly brut = toSignal(inject(FonctionnalitesService).etats(), { initialValue: {} as EtatsFonctionnalites });
  protected etats() {
    return Object.entries(this.brut()).map(([cle, active]) => ({ cle, active }));
  }
}
