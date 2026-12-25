import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { AcceptationTest, ProduitTest, RecetteService, STYLE_TEST, TYPES_FRAIS, TauxDuContrat, enJour, enTaux, messageRefus } from './recette';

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
        Chaque clic crée un contrat de plus, même si la cliente en a déjà un du même produit. Les documents déjà lus ne comptent
        plus pour le contrat suivant. Le contrat démarre en gestion pilotée, profil équilibré (prudent si le profil investisseur est prudent). Ses encours se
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
      <h2>Taux de frais du contrat</h2>
      <p class="aide">
        Les taux enregistrés avec le contrat à sa création (CU-529) : ils ne changent plus. Ceux des produits se modifient sur la
        <a routerLink="/test/parametres">page des paramètres</a>, pour les nouvelles souscriptions.
      </p>
      <form class="ligne" data-test="taux" (submit)="$event.preventDefault(); lireTaux(numero.value)">
        <label>Numéro de contrat <input #numero data-test="numero" autocomplete="off" maxlength="30" /></label>
        <button type="submit" [disabled]="envoi()">Afficher les taux</button>
        <button type="button" class="secondaire" data-test="reprise" [disabled]="envoi()" (click)="reprendre()">Relancer la reprise des contrats existants</button>
      </form>
      @if (taux().length) {
        <div class="tableau">
          <table data-test="taux-contrat">
            <caption class="masque">Taux de frais du contrat {{ contratLu() }}</caption>
            <thead><tr><th scope="col">Frais de {{ contratLu() }}</th><th scope="col">Taux par an</th><th scope="col">Conditions tarifaires</th><th scope="col">Date d’effet</th><th scope="col">Origine</th></tr></thead>
            <tbody>
              @for (t of taux(); track t.type) {
                <tr><td>{{ types[t.type] }}</td><td>{{ enTaux(t.tauxPct) }}</td><td>{{ t.version }}</td><td>{{ enJour(t.dateEffet) }}</td><td>{{ t.origine === 'REPRISE' ? 'Reprise' : 'Souscription' }}</td></tr>
              }
            </tbody>
          </table>
        </div>
      }
      <h2>Acceptation d’un bénéficiaire en cas de décès</h2>
      <p class="aide">
        Un bénéficiaire nommé qui a accepté bloque la modification de la clause. Les bénéficiaires sont désignés par leur
        ordre dans la clause en vigueur, sans leur nom.
      </p>
      <form class="ligne" data-test="clause" (submit)="$event.preventDefault(); lireClause(contratClause.value)">
        <label>Numéro de contrat <input #contratClause data-test="contrat-clause" autocomplete="off" maxlength="30" /></label>
        <button type="submit" [disabled]="envoi()">Afficher les bénéficiaires</button>
      </form>
      @if (clauseLue()) {
        <ul data-test="acceptations">
          @for (b of acceptations(); track b.rang) {
            <li class="ligne">Bénéficiaire {{ b.rang }} ({{ b.quotePartPct }} %) : {{ b.accepte ? 'a accepté' : 'n’a pas accepté' }}
              <button type="button" [attr.data-test]="'acceptation-' + b.rang" [disabled]="envoi()" (click)="accepter(b)">
                {{ b.accepte ? 'Annuler l’acceptation' : 'Marquer comme accepté' }}<span class="masque"> du bénéficiaire {{ b.rang }}</span></button></li>
          } @empty {
            <li>Aucune personne nommée dans la clause en vigueur de {{ clauseLue() }}.</li>
          }
        </ul>
      }
    </main>
  `,
  styles: STYLE_TEST,
})
export class ContratsTest {
  private readonly service = inject(RecetteService);
  protected readonly envoi = signal(false);
  protected readonly message = signal('');
  protected readonly erreur = signal('');
  protected readonly taux = signal<TauxDuContrat[]>([]);
  protected readonly contratLu = signal('');
  protected readonly acceptations = signal<AcceptationTest[]>([]);
  protected readonly clauseLue = signal('');
  protected readonly types = TYPES_FRAIS;
  protected readonly enTaux = enTaux;
  protected readonly enJour = enJour;

  protected lireTaux(saisie: string): void {
    this.effacer();
    const numero = saisie.trim();
    if (!numero) {
      this.erreur.set('Saisissez le numéro du contrat.');
      return;
    }
    this.envoi.set(true);
    this.service.tauxDuContrat(numero).subscribe({
      next: (taux) => {
        this.envoi.set(false);
        this.contratLu.set(numero);
        this.taux.set(taux);
      },
      error: (refus: HttpErrorResponse) => this.refuser(refus, 'Lecture impossible pour le moment.'),
    });
  }

  protected lireClause(saisie: string): void {
    this.effacer();
    this.clauseLue.set('');
    const numero = saisie.trim();
    if (!numero) {
      this.erreur.set('Saisissez le numéro du contrat.');
      return;
    }
    this.afficherClause(numero, this.service.acceptations(numero));
  }

  protected accepter(b: AcceptationTest): void {
    this.effacer();
    this.afficherClause(this.clauseLue(), this.service.choisirAcceptation(this.clauseLue(), b.rang, !b.accepte));
  }

  private afficherClause(numero: string, appel: Observable<AcceptationTest[]>): void {
    this.envoi.set(true);
    appel.subscribe({
      next: (acceptations) => {
        this.envoi.set(false);
        this.clauseLue.set(numero);
        this.acceptations.set(acceptations);
      },
      error: (refus: HttpErrorResponse) => this.refuser(refus, 'Clause indisponible pour le moment.'),
    });
  }

  protected reprendre(): void {
    this.effacer();
    this.envoi.set(true);
    this.service.reprendreTaux().subscribe({
      next: (r) => {
        this.envoi.set(false);
        this.message.set(`Contrats repris : ${r.repris.length ? r.repris.join(', ') : 'aucun'}. Déjà renseignés : ${r.dejaRenseignes}.`);
      },
      error: (refus: HttpErrorResponse) => this.refuser(refus, 'Reprise impossible pour le moment.'),
    });
  }

  private effacer(): void {
    this.message.set('');
    this.erreur.set('');
    this.taux.set([]);
  }

  private refuser(refus: HttpErrorResponse, parDefaut: string): void {
    this.envoi.set(false);
    this.erreur.set(messageRefus(refus, parDefaut));
  }

  protected creer(identifiant: string, produit: ProduitTest): void {
    if (this.envoi()) {
      return; // double clic avant que le bouton soit grisé
    }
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
        this.message.set(`Contrat de test ${contrat.numeroContrat} créé pour cette cliente.`);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus, 'Création impossible pour le moment.'));
      },
    });
  }
}
