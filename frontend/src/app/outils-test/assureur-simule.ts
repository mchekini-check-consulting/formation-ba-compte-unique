import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { montantSaisi } from '../dossier-immo/champs';
import { RecetteService, ReponseAssureur, STYLE_TEST, ScenarioAssureurTest, messageRefus } from './recette';
import { SaisieCliente } from './saisie-cliente';

const REPONSES: { code: ReponseAssureur; libelle: string }[] = [
  { code: 'ACCEPTEE', libelle: 'Acceptée' },
  { code: 'AVEC_CONDITIONS', libelle: 'Acceptée avec conditions (nouveau prix)' },
  { code: 'REFUSEE', libelle: 'Refusée' },
  { code: 'EN_ATTENTE', libelle: 'En attente' },
  { code: 'INDISPONIBLE', libelle: 'Assureur indisponible' },
];

// CU-619 partie 2 : prochaine réponse simulée de l'assureur de la banque à une cliente, remise à « acceptée » après une demande.
@Component({
  selector: 'app-assureur-simule',
  imports: [RouterLink, SaisieCliente],
  template: `
    <section>
      <p class="aide">
        Enregistré sur le serveur pour cette cliente. La réponse sert à sa prochaine demande, puis revient à « Acceptée ». Sans
        question de santé (200 000 € au plus et prêt terminé avant 60 ans), rien n’est demandé à l’assureur : la réponse choisie n’est
        pas utilisée et reste disponible. Répondre plus tard, ou étudier un contrat :
        <a routerLink="/test/assurances-pret-immobilier">assurances du prêt immobilier</a>.
      </p>
      <app-saisie-cliente (cliente)="lire($event)" />
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (choix(); as actuel) {
        <form data-test="reponses-assureur" (submit)="enregistrer($event, prix.value)">
          <fieldset>
            <legend>Prochaine réponse de l’assureur à la cliente {{ identifiant() }}</legend>
            @for (r of reponses; track r.code) {
              <label class="choix"><input type="radio" name="reponse-assureur" [value]="r.code" [checked]="actuel.reponse === r.code" (change)="reponse.set(r.code)" /> {{ r.libelle }}</label>
            }
            <label [hidden]="reponse() !== 'AVEC_CONDITIONS'">Nouveau prix, en % par an
              <input #prix class="court" data-test="nouveau-prix" inputmode="decimal" autocomplete="off" [value]="actuel.nouveauTarif ?? ''" />
            </label>
            <button type="submit" data-test="enregistrer-reponse">Enregistrer</button>
          </fieldset>
        </form>
      }
      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
    </section>
  `,
  styles: [STYLE_TEST, `
    fieldset { border: 1px dashed #b7c3d9; border-radius: 12px; padding: 12px 16px; display: grid; gap: 8px; justify-items: start; }
    .choix { display: flex; gap: 8px; font-weight: 400; align-items: center; }
    label[hidden] { display: none; }
    legend { font-weight: 700; padding: 0 6px; }
  `],
})
export class AssureurSimule {
  private readonly service = inject(RecetteService);
  protected readonly reponses = REPONSES;
  protected readonly identifiant = signal('');
  protected readonly choix = signal<ScenarioAssureurTest | null>(null);
  protected readonly reponse = signal<ReponseAssureur>('ACCEPTEE');
  protected readonly message = signal('');
  protected readonly erreur = signal('');

  protected lire(identifiant: string): void {
    this.debut();
    this.choix.set(null);
    this.identifiant.set(identifiant);
    this.service.assureur(identifiant).subscribe({
      next: (c) => this.afficher(c),
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  protected enregistrer(evenement: Event, prix: string): void {
    evenement.preventDefault();
    this.debut();
    this.service.choisirAssureur(this.identifiant(), this.reponse(), montantSaisi(prix)).subscribe({
      next: (c) => {
        this.afficher(c);
        this.message.set('Choix enregistré pour la prochaine demande.');
      },
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }

  private afficher(c: ScenarioAssureurTest): void {
    this.choix.set(c);
    this.reponse.set(c.reponse);
  }

  private debut(): void {
    this.message.set('');
    this.erreur.set('');
  }
}
