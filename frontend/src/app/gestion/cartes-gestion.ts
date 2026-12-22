import { Component, input, model } from '@angular/core';
import { euros } from '../livret-a/parametres';
import { InfoBulle, Terme } from '../pedagogie/info-bulle';
import { ModeGestion, PROFILS, ProfilGestion } from './gestion';

export const MODES: { code: ModeGestion; titre: string; texte: string; terme?: Terme }[] = [
  { code: 'PILOTEE', titre: 'Gestion pilotée', texte: 'Nous répartissons votre épargne selon votre profil de gestion.', terme: 'gestion-pilotee' },
  { code: 'LIBRE', titre: 'Gestion libre', texte: 'Vous choisissez vous-même vos supports.', terme: 'gestion-libre' },
  { code: 'MANDAT', titre: 'Gestion sous mandat', texte: 'Un gérant décide pour vous, dans le cadre de votre profil.' },
];

// Choix du mode et du profil de gestion : partagé par la page /gestion (CU-314, CU-338) et la souscription (CU-528).
// Les conditions du mandat s'affichent dès sa sélection. Contenu projeté : juste sous les cartes.
@Component({
  selector: 'app-cartes-gestion',
  imports: [InfoBulle],
  template: `
    <fieldset>
      <legend>Mode de gestion</legend>
      <!-- Lot 5 : trois cartes côte à côte (pilotée, libre, sous mandat). -->
      <div class="cartes-modes">
        @for (m of modes; track m.code) {
          <label class="option carte-mode" [class.choisie]="mode() === m.code">
            <input type="radio" name="mode" [value]="m.code" [checked]="mode() === m.code" (change)="mode.set(m.code)" />
            <span><strong>{{ m.titre }}</strong>@if (m.terme) {<app-info [terme]="m.terme" />}<br />{{ m.texte }}</span>
          </label>
        }
      </div>
    </fieldset>
    <ng-content />
    @if (mode() !== 'LIBRE') {
      <label class="profil">
        Profil de gestion
        <select name="profil" (change)="profil.set(profilDe($event))">
          @for (p of profils; track p) {
            <option [value]="p" [selected]="profil() === p">{{ libelleProfil(p) }}</option>
          }
        </select>
      </label>
      @if (profilInvestisseur(); as p) {
        <p class="detail">Votre profil investisseur : {{ libelleProfil(p) }}. Votre profil de gestion ne peut pas le dépasser.</p>
      }
    }
    @if (mode() === 'MANDAT') {
      <div class="mandat" data-test="conditions-mandat">
        <p><strong>Taux de frais tout compris : {{ pourcent(mandat().tauxToutComprisPct) }} par an.</strong> Il couvre les frais de mandat et les frais de gestion des supports.</p>
        <p><strong>Montant minimum du mandat : {{ euros(mandat().montantMinimum) }}.</strong></p>
        <p>Vous pouvez sortir du mandat à tout moment, sans préavis.</p>
      </div>
    }
  `,
  styles: `
    :host { display: contents; }
    .cartes-modes { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 170px), 1fr)); gap: 12px; }
    .carte-mode { display: flex; gap: 8px; align-items: flex-start; padding: 14px; border: 1px solid #d9dee6; border-radius: 14px; background: #fff; cursor: pointer; }
    .carte-mode.choisie { border-color: #0b2545; box-shadow: 0 0 0 2px #0b2545 inset; }
    .detail { line-height: 1.6; color: #5d6887; }
    .profil { display: grid; gap: 4px; font-weight: 700; max-width: 260px; }
    .mandat { padding: 12px; border-radius: 10px; background: #f4f6fa; }
    .mandat p { margin: 0 0 4px; }
  `,
})
export class CartesGestion {
  readonly mode = model.required<ModeGestion>();
  readonly profil = model.required<ProfilGestion>();
  readonly profilInvestisseur = input<ProfilGestion | null>(null);
  readonly mandat = input.required<{ tauxToutComprisPct: number; montantMinimum: number }>();

  protected readonly modes = MODES;
  protected readonly profils = Object.keys(PROFILS) as ProfilGestion[];
  protected readonly euros = euros;

  protected libelleProfil(profil: ProfilGestion): string {
    return PROFILS[profil];
  }

  protected pourcent(valeur: number): string {
    return `${String(valeur).replace('.', ',')} %`;
  }

  protected profilDe(event: Event): ProfilGestion {
    const valeur = (event.target as HTMLSelectElement).value as ProfilGestion;
    return valeur in PROFILS ? valeur : 'EQUILIBRE';
  }
}
