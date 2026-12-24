import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { RecetteService, ResultatAntivirus, STYLE_TEST, messageRefus } from './recette';
import { SaisieCliente } from './saisie-cliente';

const RESULTATS: { code: ResultatAntivirus; libelle: string }[] = [
  { code: 'AUCUN_VIRUS', libelle: 'Aucun virus' },
  { code: 'VIRUS_TROUVE', libelle: 'Virus trouvé' },
  { code: 'INDISPONIBLE', libelle: 'Antivirus indisponible' },
];

// CU-619 : résultat du prochain contrôle antivirus d'une cliente (justificatifs du prêt immobilier), remis à « aucun virus »
// après un dépôt.
@Component({
  selector: 'app-antivirus-documents',
  imports: [RouterLink, SaisieCliente],
  template: `
    <section>
      <p class="aide">
        Enregistré sur le serveur pour cette cliente. Le résultat sert au prochain dépôt d’un document, puis revient à « Aucun virus ».
        Accepter un document ou le faire remplacer : <a routerLink="/test/documents-pret-immobilier">documents du prêt immobilier</a>.
      </p>
      <app-saisie-cliente (cliente)="lire($event)" />
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (resultat(); as actuel) {
        <fieldset data-test="resultats-antivirus">
          <legend>Prochain contrôle antivirus de la cliente {{ identifiant() }}</legend>
          @for (r of resultats; track r.code) {
            <label><input type="radio" name="resultat-antivirus" [value]="r.code" [checked]="actuel === r.code" (change)="choisir(r.code)" /> {{ r.libelle }}</label>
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
export class AntivirusDocuments {
  private readonly service = inject(RecetteService);
  protected readonly resultats = RESULTATS;
  protected readonly identifiant = signal('');
  protected readonly resultat = signal<ResultatAntivirus | null>(null);
  protected readonly message = signal('');
  protected readonly erreur = signal('');

  protected lire(identifiant: string): void {
    this.debut();
    this.resultat.set(null);
    this.identifiant.set(identifiant);
    this.service.antivirus(identifiant).subscribe({
      next: (r) => this.resultat.set(r.resultat),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  protected choisir(resultat: ResultatAntivirus): void {
    this.debut();
    this.service.choisirAntivirus(this.identifiant(), resultat).subscribe({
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
