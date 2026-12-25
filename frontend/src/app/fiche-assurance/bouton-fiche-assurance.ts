import { HttpClient } from '@angular/common/http';
import { Component, inject, input, output, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { apiBase } from '../api';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { telechargerContenu } from './telecharger';

/** Texte de la fiche, écrit par le serveur. mention : vide en production. */
export interface FicheAssurance {
  titre: string;
  mention: string | null;
  parties: { titre: string; paragraphes: string[] }[];
}

// CU-606 : fiche d'information sur l'assurance emprunteur, dans les simulateurs (rien n'est enregistré) et dans le dossier (la
// première ouverture est enregistrée). Le PDF est fabriqué dans le navigateur ; son outil n'est chargé qu'au clic.
@Component({
  selector: 'app-bouton-fiche-assurance',
  template: `
    <button type="button" class="btn o" data-test="fiche-assurance" [attr.aria-disabled]="creation()" (click)="telecharger()">Fiche d’information sur l’assurance (PDF)</button>
    @if (erreur()) { <p class="alerte" role="alert" data-test="erreur-fiche">La fiche n’a pas pu être téléchargée. Réessayez.</p> }
    <p role="status" class="visuellement-cache">{{ annonce() }}</p>
  `,
  styles: STYLE_SIMULATEUR + ':host { display: block; } .btn { max-width: 100%; } p.alerte { margin: 8px 0 0; }',
})
export class BoutonFicheAssurance {
  private readonly http = inject(HttpClient);

  /** Dossier de la cliente ; vide dans un simulateur. */
  readonly dossierId = input<number | null>(null);
  readonly ouverte = output<void>();

  protected readonly creation = signal(false);
  protected readonly erreur = signal(false);
  protected readonly annonce = signal('');

  protected async telecharger(): Promise<void> {
    if (this.creation()) {
      return;
    }
    this.creation.set(true);
    this.erreur.set(false);
    this.annonce.set('');
    try {
      const [base, id] = [apiBase('backend'), this.dossierId()];
      const fiche = await firstValueFrom(
        id === null
          ? this.http.get<FicheAssurance>(`${base}/fiche-assurance-emprunteur`)
          : this.http.post<FicheAssurance>(`${base}/dossiers-credit-immo/${id}/assurance/fiche`, null, { withCredentials: true }),
      );
      const { creerFiche } = await import('../decouverte-immo/informations-pdf');
      telechargerContenu(new Blob([await creerFiche(fiche)], { type: 'application/pdf' }), 'fiche-assurance-emprunteur.pdf');
      this.annonce.set('La fiche est téléchargée.');
      this.ouverte.emit();
    } catch {
      this.erreur.set(true);
    } finally {
      this.creation.set(false);
    }
  }
}
