import { Component, effect, inject, signal } from '@angular/core';
import { ExecutionTestService, REPONSES_SOCIETE, ReponseSociete } from './execution';

// CU-377 (décision PO D8) : réponse simulée de la société de gestion, présentée comme les autres bouchons de
// /test/scenarios, mais enregistrée en base (l'exécution de nuit ne lit pas le navigateur). Local, dev et qualif.
@Component({
  selector: 'app-scenario-societe',
  template: `
    @if (service.scenario(); as actif) {
      <fieldset data-test="societe-de-gestion">
        <legend>Société de gestion : réponse à l’ordre net (CU-377)</legend>
        @for (r of reponses; track r.code) {
          <label>
            <input type="radio" name="societe-de-gestion" [value]="r.code" [checked]="actif.reponse === r.code" (change)="choisir(r.code)" />
            {{ r.libelle }}
          </label>
        }
        <label class="isin">Support suspendu (code ISIN, vide : tous les supports)
          <input id="isin-suspendu" maxlength="12" [value]="isin()" (change)="changerIsin($event)" />
        </label>
        @if (erreur()) {
          <p class="erreur" role="alert">{{ erreur() }}</p>
        }
      </fieldset>
    }
  `,
  styles: `
    fieldset { border: 1px dashed #b7c3d9; border-radius: 12px; padding: 12px 16px; margin: 12px 0; display: grid; gap: 6px; }
    legend { font-weight: 700; padding: 0 6px; }
    .isin { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
    .isin input { padding: 7px 10px; border: 1px solid #d9dee6; border-radius: 10px; font: inherit; min-width: 0; }
    .erreur { color: #b42318; font-weight: 700; }
  `,
})
export class ScenarioSocieteDeGestion {
  protected readonly service = inject(ExecutionTestService);
  protected readonly reponses = REPONSES_SOCIETE;
  protected readonly isin = signal('');
  protected readonly erreur = signal<string | null>(null);

  constructor() {
    this.service.chargerScenario();
    effect(() => this.isin.set(this.service.scenario()?.codeIsin ?? ''));
  }

  protected choisir(reponse: ReponseSociete): void {
    this.envoyer(reponse, reponse === 'ACCEPTATION' ? '' : this.isin());
  }

  protected changerIsin(event: Event): void {
    this.isin.set((event.target as HTMLInputElement).value);
    this.envoyer(this.service.scenario()!.reponse, this.isin());
  }

  private envoyer(reponse: ReponseSociete, isin: string): void {
    this.erreur.set(null);
    this.service.choisirScenario(reponse, isin).subscribe({
      error: () => this.erreur.set('Le scénario n’a pas pu être enregistré. Réessayez.'),
    });
  }
}
