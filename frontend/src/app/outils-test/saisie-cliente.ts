import { Component, input, output } from '@angular/core';
import { STYLE_TEST } from './recette';

// Cliente sur laquelle une page de test agit : identifiant saisi (PO, 30/11/2026 : jamais de liste des clientes).
@Component({
  selector: 'app-saisie-cliente',
  template: `
    <form class="ligne" data-test="cliente" (submit)="valider($event, identifiant.value)">
      <label>Identifiant de la cliente
        <input #identifiant name="identifiant-cliente" autocomplete="off" maxlength="20" />
      </label>
      <button type="submit">{{ libelle() }}</button>
    </form>
  `,
  styles: STYLE_TEST,
})
export class SaisieCliente {
  readonly libelle = input('Afficher');
  readonly cliente = output<string>();

  protected valider(evenement: Event, identifiant: string): void {
    evenement.preventDefault();
    if (identifiant.trim()) {
      this.cliente.emit(identifiant.trim());
    }
  }
}
