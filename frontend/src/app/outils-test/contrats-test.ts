import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ProduitTest, RecetteService, STYLE_TEST, messageRefus } from './recette';

// CU-314 / CU-338 : page /test/contrats (local, dev et qualif), sans session. Crée un contrat de test PER ou assurance vie pour
// la cliente dont l'identifiant est saisi, sans passer par la souscription : il démarre en gestion pilotée, profil équilibré
// (prudent si le profil investisseur est prudent). Le backend refuse hors environnement de test.
@Component({
  selector: 'app-contrats-test',
  imports: [RouterLink],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Contrats de test</h1>
      <p class="aide">
        Le contrat démarre en gestion pilotée, profil équilibré (prudent si le profil investisseur est prudent). Ses encours se
        saisissent sur la <a routerLink="/test/ordres">page des ordres</a>.
      </p>
      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      <p class="ligne">
        <label>Identifiant de la cliente <input #identifiant data-test="identifiant" autocomplete="off" maxlength="20" /></label>
        <button type="button" data-test="creer-PER" [disabled]="envoi()" (click)="creer(identifiant.value, 'PER')">Créer un contrat de test PER</button>
        <button type="button" data-test="creer-AV" [disabled]="envoi()" (click)="creer(identifiant.value, 'AV')">Créer un contrat de test assurance vie</button>
      </p>
    </main>
  `,
  styles: STYLE_TEST,
})
export class ContratsTest {
  private readonly service = inject(RecetteService);
  protected readonly envoi = signal(false);
  protected readonly message = signal('');
  protected readonly erreur = signal('');

  protected creer(identifiant: string, produit: ProduitTest): void {
    this.message.set('');
    this.erreur.set('');
    if (!identifiant.trim()) {
      this.erreur.set('Saisissez l’identifiant de la cliente.');
      return;
    }
    this.envoi.set(true);
    this.service.creerContrat(identifiant.trim(), produit).subscribe({
      next: (contrat) => {
        this.envoi.set(false);
        this.message.set(`Contrat de test ${contrat.numeroContrat} en place pour cette cliente.`);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus, 'Création impossible pour le moment.'));
      },
    });
  }
}
