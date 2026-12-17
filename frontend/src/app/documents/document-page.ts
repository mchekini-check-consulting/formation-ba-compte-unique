import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { SuiviSession } from '../session/suivi-session';
import { DocumentSigne, DocumentsService, jourDeSignature, libelleDate } from './documents';

export const INTROUVABLE = 'Ce document n’est pas accessible.';
export const INDISPONIBLE = 'Vos documents sont momentanément indisponibles. Veuillez réessayer plus tard.';

// CU-34 : copie d'un document signé (« Consulter » dans « Mes documents »), telle qu'elle a été signée. Un document
// d'une autre cliente ou inexistant affiche le même message, sans rien en montrer. Impression ou PDF par le navigateur.
@Component({
  selector: 'app-document-page',
  imports: [RouterLink],
  template: `
    <div class="page">
      <section class="block">
        <div class="wrap">
          <a class="go" routerLink="/espace" fragment="documents">← Mes documents</a>
          @if (erreur(); as e) {
            <p class="lead refus" role="alert">{{ e }}</p>
          } @else if (document(); as d) {
            <div class="eyebrow">Mes documents</div>
            <h1 class="titre">{{ d.titre }}</h1>
            <p class="lead">{{ libelle(d.type) }} le {{ jour(d.signeLe) }} · version {{ d.version }}</p>
            <pre class="contenu">{{ d.contenu }}</pre>
            <p class="empreinte">Empreinte du document (SHA-256) : {{ d.empreinte }}</p>
            <button type="button" class="btn p sm" (click)="imprimer()">Imprimer ou enregistrer en PDF</button>
          }
        </div>
      </section>
    </div>
  `,
  styles: `
    .refus { margin-top: 24px; }
    .contenu { white-space: pre-wrap; font: inherit; font-size: 14px; line-height: 1.55; color: #0f1b33; background: #fff; border: 1px solid #d5ddeb; border-radius: 12px; padding: 20px; margin: 16px 0; max-width: 760px; }
    .empreinte { font-size: 12px; color: #5d6887; word-break: break-all; max-width: 760px; }
    @media print { .go, button { display: none; } }
  `,
})
export class DocumentPage {
  private readonly fenetre = inject(DOCUMENT).defaultView;
  protected readonly document = signal<DocumentSigne | null>(null);
  protected readonly erreur = signal<string | null>(null);
  protected readonly jour = jourDeSignature;
  protected readonly libelle = libelleDate;

  constructor() {
    // CU-17 : ouvrir la page est une action de la cliente ; le suivi s'arrête quand elle la quitte.
    const suivi = inject(SuiviSession);
    suivi.ouvrir().subscribe({ error: () => undefined });
    inject(DestroyRef).onDestroy(() => suivi.arreter());
    const reference = inject(ActivatedRoute).snapshot.paramMap.get('reference') ?? '';
    inject(DocumentsService)
      .lire(reference)
      .subscribe({
        next: (document) => this.document.set(document),
        error: (erreur: HttpErrorResponse) => {
          // 401 : retour à la connexion par l'intercepteur sessionFermee (CU-169).
          if (erreur.status !== 401) {
            this.erreur.set(erreur.status === 404 ? INTROUVABLE : INDISPONIBLE);
          }
        },
      });
  }

  protected imprimer(): void {
    this.fenetre?.print();
  }
}
