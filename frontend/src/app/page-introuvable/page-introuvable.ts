import { Component, inject } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';

// CU-711 : adresse qui n'existe pas (app.routes.ts). Visiteur : page publique ; cliente connectée : dans l'espace, avec son
// menu (donnée de route « dansEspace »). L'adresse tapée n'est jamais affichée.
@Component({
  selector: 'app-page-introuvable',
  imports: [RouterLink],
  template: `
    @if (dansEspace) {
      <div class="page" data-test="page-introuvable">
        <h1>Cette page n'existe pas</h1>
        <p class="lead">L'adresse demandée ne correspond à aucune page du site.</p>
        <a class="btn p" routerLink="/espace">Retour à mon espace</a>
      </div>
    } @else {
      <main class="publique" data-test="page-introuvable">
        <h1>Cette page n'existe pas</h1>
        <p>L'adresse demandée ne correspond à aucune page du site.</p>
        <a routerLink="/">Retour à l'accueil</a>
      </main>
    }
  `,
  styles: `
    .publique { max-width: 760px; margin: 0 auto; padding: 40px 20px; font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; color: #0f1b33; }
    .publique a { color: #0b2545; font-weight: 700; }
    .publique h1 { color: #0b2545; margin: 24px 0 12px; }
    .publique p { color: #5d6887; line-height: 1.6; }
  `,
})
export class PageIntrouvable {
  protected readonly dansEspace = !!inject(ActivatedRoute).snapshot.data['dansEspace'];
}
