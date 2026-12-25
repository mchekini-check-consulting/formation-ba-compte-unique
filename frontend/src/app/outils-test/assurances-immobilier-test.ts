import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { montantSaisi } from '../dossier-immo/champs';
import { DemandeAssuranceTest, RecetteService, ReponseAssureur, STYLE_TEST, leDate, messageRefus } from './recette';
import { SaisieCliente } from './saisie-cliente';

// CU-619 partie 2 : page /test/assurances-pret-immobilier (local, dev et qualif) : réponse simulée de l'assureur arrivée plus
// tard, et étude simulée d'un contrat en attendant CU-608. Aucune donnée de santé.
@Component({
  selector: 'app-assurances-immobilier-test',
  imports: [RouterLink, SaisieCliente],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Assurances du prêt immobilier : réponses simulées</h1>
      <p class="aide">
        Demandes en attente de l’assureur et contrats en étude. La cliente voit la réponse dans son dossier et reçoit un
        <a routerLink="/test/emails">e-mail</a> sans détail. Prochaine réponse de l’assureur : <a routerLink="/test/scenarios" fragment="assureur-simule">scénarios</a>.
      </p>
      <app-saisie-cliente (cliente)="lire($event)" />
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
      @for (d of demandes(); track d.numero) {
        <section [attr.data-test]="'demande-' + d.numero" [attr.aria-labelledby]="'titre-' + d.numero">
          <h2 [id]="'titre-' + d.numero">Dossier n° {{ d.dossier }} : {{ d.etat === 'EN_ETUDE' ? 'contrat d’un autre assureur, en étude' : 'demande en attente de l’assureur' }}</h2>
          <p class="aide">Depuis le {{ date(d.le) }}</p>
          @if (d.etat === 'EN_ETUDE') {
            <button type="button" [attr.data-test]="'accepter-' + d.numero" [disabled]="envoi()" (click)="etudier(d, null, '')">Accepter le contrat</button>
            <form [attr.data-test]="'refuser-' + d.numero" (submit)="refuser($event, d, texte.value)">
              <fieldset>
                <legend>Refuser : garanties manquantes</legend>
                @for (g of d.garanties; track g.code) {
                  <label class="choix"><input type="checkbox" name="garantie" [value]="g.code" /> {{ g.libelle }}</label>
                }
                <label>Raison du refus, montrée à la cliente
                  <textarea #texte rows="3" maxlength="500" [attr.aria-describedby]="'sante-' + d.numero"></textarea>
                </label>
                <p class="aide" [id]="'sante-' + d.numero">500 caractères au plus. N’écrivez aucune information de santé, même fictive, ni aucun nom.</p>
                <button type="submit" class="secondaire" [disabled]="envoi()">Refuser le contrat</button>
              </fieldset>
            </form>
          } @else {
            <div class="ligne">
              <button type="button" [attr.data-test]="'accepter-' + d.numero" [disabled]="envoi()" (click)="repondre(d, 'ACCEPTEE', '')">Acceptée</button>
              <button type="button" class="secondaire" [attr.data-test]="'refuser-' + d.numero" [disabled]="envoi()" (click)="repondre(d, 'REFUSEE', '')">Refusée</button>
              <label>Nouveau prix, en % par an <input #prix class="court" inputmode="decimal" autocomplete="off" [attr.data-test]="'prix-' + d.numero" /></label>
              <button type="button" class="secondaire" [attr.data-test]="'conditions-' + d.numero" [disabled]="envoi()" (click)="repondre(d, 'AVEC_CONDITIONS', prix.value)">Acceptée avec conditions</button>
            </div>
          }
        </section>
      }
      @if (demandes()?.length === 0) {
        <p class="aide" data-test="aucune">Aucune demande en attente ni contrat en étude pour cette cliente.</p>
      }
    </main>
  `,
  styles: [STYLE_TEST, `
    fieldset { border: 1px dashed #b7c3d9; border-radius: 12px; padding: 12px 16px; margin: 12px 0; display: grid; gap: 8px; justify-items: start; }
    .choix { display: flex; gap: 8px; font-weight: 400; align-items: center; }
    legend { font-weight: 700; padding: 0 6px; }
    textarea { width: min(60ch, 100%); font: inherit; font-weight: 400; box-sizing: border-box; }
  `],
})
export class AssurancesImmobilierTest {
  private readonly service = inject(RecetteService);
  private identifiant = '';
  protected readonly date = leDate;
  protected readonly demandes = signal<DemandeAssuranceTest[] | null>(null);
  protected readonly message = signal('');
  protected readonly erreur = signal('');
  protected readonly envoi = signal(false);

  protected lire(identifiant: string): void {
    this.identifiant = identifiant;
    this.demandes.set(null);
    this.debut();
    this.service.assurancesImmobilier(identifiant).subscribe({
      next: (d) => this.demandes.set(d),
      error: (r: HttpErrorResponse) => this.erreur.set(messageRefus(r)),
    });
  }

  protected repondre(d: DemandeAssuranceTest, reponse: ReponseAssureur, prix: string): void {
    this.envoyer(this.service.repondreAssurance(d.numero, this.identifiant, reponse, montantSaisi(prix)));
  }

  protected refuser(evenement: Event, d: DemandeAssuranceTest, texte: string): void {
    evenement.preventDefault();
    const cochees = (evenement.target as HTMLElement).querySelectorAll<HTMLInputElement>('input:checked');
    this.etudier(d, [...cochees].map((c) => c.value), texte);
  }

  /** Sans liste de garanties : accepté. */
  protected etudier(d: DemandeAssuranceTest, garanties: string[] | null, texte: string): void {
    this.envoyer(this.service.etudierContrat(d.numero, this.identifiant, garanties, texte));
  }

  private envoyer(appel: Observable<DemandeAssuranceTest[]>): void {
    this.debut();
    this.envoi.set(true);
    appel.subscribe({
      next: (d) => {
        this.envoi.set(false);
        this.demandes.set(d);
        this.message.set('Réponse simulée enregistrée. Un e-mail est envoyé à la cliente.');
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
