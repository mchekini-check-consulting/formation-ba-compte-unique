import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ClienteDeTest, PROFILS_TEST, ProfilTest, RecetteService, STYLE_TEST, enEuros, messageRefus } from './recette';

// Page /test/clientes (PO, 30/11/2026 ; local, dev et qualif) : crée une cliente de test prête à souscrire. Le mot de passe
// est choisi par la testeuse : jamais affiché, gardé ni enregistré par cette page.
@Component({
  selector: 'app-clientes-test',
  imports: [RouterLink],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Créer une cliente de test</h1>
      <p class="aide">
        Identité « Test Conforme », compte courant ouvert et activé, virement entrant simulé de 5 000 €, profil investisseur
        validé, aucun contrat. Notez le mot de passe : il n’est affiché nulle part.
      </p>
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (cliente(); as c) {
        <p class="succes" role="status" data-test="creee">
          Cliente créée : identifiant {{ c.identifiant }}, profil {{ profils[c.profil] }}, {{ euros(c.soldeCentimes / 100) }}.
          <a routerLink="/connexion">Se connecter</a>
        </p>
      }
      <form class="ligne" data-test="creer" (submit)="creer($event, profil.value, secret, confirmation, naissance.value)">
        <label>Profil investisseur
          <select #profil data-test="profil">
            @for (p of codes; track p) {
              <option [value]="p">{{ profils[p] }}</option>
            }
          </select>
        </label>
        <label>Mot de passe <input #secret type="password" data-test="secret" autocomplete="new-password" /></label>
        <label>Confirmation <input #confirmation type="password" data-test="confirmation" autocomplete="new-password" /></label>
        <label>Date de naissance (facultative) <input #naissance type="date" data-test="naissance" /></label>
        <button type="submit" [disabled]="envoi()">Créer la cliente</button>
      </form>
      <p class="aide">12 caractères au moins, avec majuscule, minuscule, chiffre et caractère spécial. Sans date de naissance, elle est tirée au hasard.</p>
    </main>
  `,
  styles: STYLE_TEST,
})
export class ClientesTest {
  private readonly service = inject(RecetteService);
  protected readonly profils = PROFILS_TEST;
  protected readonly codes = Object.keys(PROFILS_TEST) as ProfilTest[];
  protected readonly euros = enEuros;
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  protected readonly cliente = signal<ClienteDeTest | null>(null);

  protected creer(event: Event, profil: string, secret: HTMLInputElement, confirmation: HTMLInputElement, naissance: string): void {
    event.preventDefault();
    this.erreur.set('');
    this.cliente.set(null);
    this.envoi.set(true);
    this.service.creerCliente(profil as ProfilTest, secret.value, confirmation.value, naissance).subscribe({
      next: (c) => {
        this.envoi.set(false);
        secret.value = '';
        confirmation.value = '';
        this.cliente.set(c);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus, 'Création impossible pour le moment.'));
      },
    });
  }
}
