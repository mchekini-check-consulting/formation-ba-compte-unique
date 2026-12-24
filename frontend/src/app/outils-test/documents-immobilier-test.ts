import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ETATS } from '../dossier-immo/documents';
import { DocumentTest, DossierDocumentsTest, RaisonRemplacement, RecetteService, STYLE_TEST, leDate, messageRefus } from './recette';
import { SaisieCliente } from './saisie-cliente';

const RAISONS: Record<RaisonRemplacement, string> = {
  ILLISIBLE: 'Illisible',
  INCOMPLET: 'Incomplet',
  TROP_ANCIEN: 'Trop ancien',
  MAUVAIS_DOCUMENT: 'Mauvais document',
};

// CU-619 : page /test/documents-pret-immobilier (local, dev et qualif), en attendant un écran pour les conseillers : décision
// simulée sur les documents déposés par une cliente. Ni nom ni contenu de fichier.
@Component({
  selector: 'app-documents-immobilier-test',
  imports: [RouterLink, SaisieCliente],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Documents du prêt immobilier : décision simulée</h1>
      <p class="aide">
        Documents déposés par la cliente, sans nom de fichier. « À remplacer » : elle voit la raison dans son dossier et reçoit un
        <a routerLink="/test/emails">e-mail</a>. Résultat du prochain contrôle antivirus : <a routerLink="/test/scenarios" fragment="antivirus-documents">scénarios</a>.
      </p>
      <app-saisie-cliente (cliente)="lire($event)" />
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
      @if (dossiers(); as liste) {
        @for (d of liste; track d.id) {
          <h2>Dossier n° {{ d.id }}</h2>
          @if (d.documents.length) {
            <div class="tableau" tabindex="0" role="region" [attr.aria-label]="'Documents du dossier n° ' + d.id">
              <table [attr.data-test]="'dossier-' + d.id">
                <thead><tr><th scope="col">Document</th><th scope="col">État</th><th scope="col">Depuis le</th><th scope="col">Décision</th></tr></thead>
                <tbody>
                  @for (x of d.documents; track x.id) {
                    <tr>
                      <td>{{ x.type }}</td>
                      <td data-test="etat">{{ etats[x.etat] }}@if (x.raison) { : {{ raisons[x.raison] }}}</td>
                      <td>{{ date(x.le) }}</td>
                      <td>
                        @if (x.etat === 'RECU') {
                          <div class="ligne">
                            <button type="button" [attr.data-test]="'accepter-' + x.id" [attr.aria-label]="'Accepter : ' + x.type" [disabled]="envoi()" (click)="decider(x, null)">Accepter</button>
                            <label>Raison
                              <select #raison [attr.data-test]="'raison-' + x.id" [attr.aria-label]="'Raison : ' + x.type">
                                <option value="">Choisissez</option>
                                @for (c of codes; track c) { <option [value]="c">{{ raisons[c] }}</option> }
                              </select>
                            </label>
                            <button type="button" class="secondaire" [attr.data-test]="'remplacer-' + x.id" [attr.aria-label]="'À remplacer : ' + x.type" [disabled]="envoi()" (click)="remplacer(x, raison.value)">À remplacer</button>
                          </div>
                        } @else { Aucune : seul un document « Reçu » attend une décision. }
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          } @else { <p class="aide">Aucun document déposé.</p> }
        } @empty { <p class="aide" data-test="aucun">Aucun dossier de prêt immobilier pour cette cliente.</p> }
      }
    </main>
  `,
  styles: STYLE_TEST,
})
export class DocumentsImmobilierTest {
  private readonly service = inject(RecetteService);
  private identifiant = '';
  protected readonly etats = ETATS;
  protected readonly raisons = RAISONS;
  protected readonly codes = Object.keys(RAISONS) as RaisonRemplacement[];
  protected readonly date = leDate;
  protected readonly dossiers = signal<DossierDocumentsTest[] | null>(null);
  protected readonly message = signal('');
  protected readonly erreur = signal('');
  protected readonly envoi = signal(false);

  protected lire(identifiant: string): void {
    this.identifiant = identifiant;
    this.dossiers.set(null);
    this.debut();
    this.service.documentsImmobilier(identifiant).subscribe({
      next: (d) => this.dossiers.set(d),
      error: (r: HttpErrorResponse) => this.erreur.set(messageRefus(r)),
    });
  }

  protected remplacer(x: DocumentTest, raison: string): void {
    if (raison) {
      this.decider(x, raison as RaisonRemplacement);
    } else {
      this.debut();
      this.erreur.set('Choisissez une raison.');
    }
  }

  protected decider(x: DocumentTest, raison: RaisonRemplacement | null): void {
    this.debut();
    this.envoi.set(true);
    this.service.deciderDocument(x.id, this.identifiant, raison).subscribe({
      next: (d) => {
        this.envoi.set(false);
        this.dossiers.set(d);
        this.message.set(raison ? `${x.type} : à remplacer. Un e-mail est envoyé à la cliente.` : `${x.type} : accepté.`);
      },
      error: (r: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(r));
      },
    });
  }

  private debut(): void {
    this.message.set('');
    this.erreur.set('');
  }
}
