import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Categorie, TITRES } from '../patrimoine/patrimoine';
import { PannesPatrimoine, RecetteService, STYLE_TEST, messageRefus } from './recette';
import { SaisieCliente } from './saisie-cliente';

const SOURCES: Categorie[] = ['COMPTE_COURANT', 'EPARGNE', 'PLACEMENTS', 'CREDITS'];

// CU-354 : rend une source de Mon patrimoine et de Mes comptes indisponible pour une cliente (compte courant, Livret A,
// placements, crédits) ou, CU-709, un seul de ses contrats, pour recetter « Montant momentanément indisponible » et « Total momentanément indisponible ». La panne
// dure jusqu'à son annulation ; gardée en mémoire du serveur, un redémarrage l'annule.
@Component({
  selector: 'app-panne-patrimoine',
  imports: [RouterLink, SaisieCliente],
  template: `
    <section>
      <p class="aide">
        La source ou le contrat choisi ne peut plus être lu dans <a routerLink="/patrimoine">Mon patrimoine</a> et
        <a routerLink="/comptes">Mes comptes</a> de cette cliente, jusqu’à ce que vous le rétablissiez.
      </p>
      <app-saisie-cliente (cliente)="lire($event)" />
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (etat(); as e) {
        @let pannes = e.sources;
        <ul data-test="sources">
          @for (s of sources; track s) {
            <li>
              {{ titres[s] }} : <strong>{{ pannes.includes(s) ? 'indisponible' : 'disponible' }}</strong>
              <button type="button" [attr.data-test]="'source-' + s" (click)="choisir(s, !pannes.includes(s))">
                {{ pannes.includes(s) ? 'Rétablir' : 'Rendre indisponible' }}
              </button>
            </li>
          }
          @for (c of e.contrats; track c.numeroContrat) {
            <li>
              Contrat {{ c.numeroContrat }} : <strong>{{ c.enPanne ? 'indisponible' : 'disponible' }}</strong>
              <button type="button" [attr.data-test]="'contrat-' + c.numeroContrat" (click)="choisirContrat(c.numeroContrat, !c.enPanne)">
                {{ c.enPanne ? 'Rétablir' : 'Rendre indisponible' }}
              </button>
            </li>
          }
        </ul>
      }
      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
    </section>
  `,
  styles: [STYLE_TEST],
})
export class PannePatrimoine {
  private readonly service = inject(RecetteService);
  protected readonly sources = SOURCES;
  protected readonly titres = TITRES;
  protected readonly identifiant = signal('');
  protected readonly etat = signal<PannesPatrimoine | null>(null);
  protected readonly message = signal('');
  protected readonly erreur = signal('');

  protected lire(identifiant: string): void {
    this.debut();
    this.etat.set(null);
    this.identifiant.set(identifiant);
    this.service.pannesPatrimoine(identifiant).subscribe({
      next: (r) => this.etat.set(r),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  protected choisir(source: Categorie, enPanne: boolean): void {
    this.debut();
    this.service.choisirPannePatrimoine(this.identifiant(), source, enPanne).subscribe({
      next: (r) => {
        this.etat.set(r);
        this.message.set(`${TITRES[source]} : ${enPanne ? 'source indisponible' : 'source rétablie'}.`);
      },
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  protected choisirContrat(numero: string, enPanne: boolean): void {
    this.debut();
    this.service.choisirPanneContrat(this.identifiant(), numero, enPanne).subscribe({
      next: (r) => {
        this.etat.set(r);
        this.message.set(`Contrat ${numero} : ${enPanne ? 'indisponible' : 'rétabli'}.`);
      },
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  private debut(): void {
    this.message.set('');
    this.erreur.set('');
  }
}
