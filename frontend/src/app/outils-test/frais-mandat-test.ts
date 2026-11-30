import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { FraisMandatTest, PRODUITS_TEST, RecetteService, STYLE_TEST, enEuros, enPourcent, leDate, messageRefus } from './recette';

// CU-470 et CU-480 : page /test/frais-mandat (local, dev et qualif). Calculs enregistrés, jamais prélevés ici (PER-24,
// AV-16). Le calcul annuel se fait au 31/12 de la date métier ; celui du bouton est marqué « test ».
@Component({
  selector: 'app-frais-mandat-test',
  imports: [RouterLink],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Frais du mandat</h1>
      <p class="aide">
        Calcul annuel : automatique (dans la minute) quand la <a routerLink="/test/date-metier">date métier</a> atteint ou
        dépasse le 31/12, une seule fois par contrat et par année. Le bouton enregistre un calcul « test », remplacé à chaque
        clic, qui n’empêche pas le calcul annuel. Aucun prélèvement.
      </p>
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (donnees(); as d) {
        <p class="ligne"><button type="button" data-test="calculer" [disabled]="envoi() || d.contratsSousMandat.length === 0" (click)="calculer()">Calculer les frais de l’année</button></p>
        <h2>Contrats sous mandat</h2>
        @if (d.contratsSousMandat.length === 0) {
          <p class="aide" data-test="aucun">Aucun contrat sous mandat : la cliente doit d’abord choisir la gestion sous mandat.</p>
        } @else {
          <ul data-test="contrats">
            @for (c of d.contratsSousMandat; track c.numeroContrat) {
              <li>{{ c.numeroContrat }} ({{ produits[c.produit] }})</li>
            }
          </ul>
        }
        <h2>Calculs enregistrés</h2>
        <p class="aide">« Supprimer » efface tous les calculs d’un contrat de test (jamais d’un contrat souscrit), après confirmation. Définitif et journalisé.</p>
        @if (d.frais.length === 0) {
          <p class="aide">Aucun calcul.</p>
        } @else {
          <div class="tableau">
            <table data-test="frais">
              <thead>
                <tr>
                  <th scope="col">Contrat</th><th scope="col">Année</th><th scope="col">Calcul</th>
                  <th scope="col" class="droite">Encours</th><th scope="col" class="droite">Frais réels des supports</th>
                  <th scope="col" class="droite">Frais de la cliente</th><th scope="col" class="droite">Part de l’établissement</th>
                  <th scope="col">Calculé le (date métier)</th><th scope="col"><span class="masque">Action</span></th>
                </tr>
              </thead>
              <tbody>
                @for (f of d.frais; track $index) {
                  <tr>
                    <td>{{ f.numeroContrat }}</td><td>{{ f.annee }}</td>
                    <td><span class="etiquette">{{ f.nature === 'TEST' ? 'Test' : 'Annuel' }}</span></td>
                    <td class="droite">{{ euros(f.encours) }}</td><td class="droite">{{ euros(f.coutReelSupports) }}</td>
                    <td class="droite">{{ euros(f.fraisCliente) }} ({{ pourcent(f.tauxToutComprisPct) }})</td>
                    <td class="droite">{{ euros(f.ecartEtablissement) }}</td><td>{{ date(f.calculeLe) }}</td>
                    <td>
                      @if (aSupprimer() === f.numeroContrat) {
                        <button type="button" data-test="confirmer-suppression" [disabled]="envoi()" (click)="supprimer(f.numeroContrat)">Confirmer</button>
                        <button type="button" class="secondaire" data-test="annuler-suppression" (click)="aSupprimer.set('')">Annuler</button>
                      } @else {
                        <button type="button" class="secondaire" data-test="supprimer" [disabled]="envoi()" (click)="aSupprimer.set(f.numeroContrat)">Supprimer</button>
                      }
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
export class FraisMandatTestPage {
  private readonly service = inject(RecetteService);
  protected readonly produits = PRODUITS_TEST;
  protected readonly euros = enEuros;
  protected readonly pourcent = enPourcent;
  protected readonly date = leDate;
  protected readonly donnees = signal<FraisMandatTest | null>(null);
  protected readonly erreur = signal('');
  protected readonly envoi = signal(false);
  /** Contrat dont la suppression des calculs attend une confirmation. */
  protected readonly aSupprimer = signal('');

  constructor() {
    this.lire(this.service.fraisMandat());
  }

  protected calculer(): void {
    this.lire(this.service.calculerFrais());
  }

  protected supprimer(contrat: string): void {
    this.aSupprimer.set('');
    this.lire(this.service.supprimerFrais(contrat));
  }

  private lire(appel: Observable<FraisMandatTest>): void {
    this.envoi.set(true);
    this.erreur.set('');
    appel.subscribe({
      next: (d) => {
        this.envoi.set(false);
        this.donnees.set(d);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus));
      },
    });
  }
}
