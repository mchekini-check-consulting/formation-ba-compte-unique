import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { telechargerJustificatif } from '../versement/virements';
import { RecetteService, STYLE_TEST, TotauxVirements, VirementAValider, VirementsAValider, enEuros, leDate, messageRefus } from './recette';

const SEUILS: Record<VirementAValider['seuil'], string> = { JOUR: 'par jour', SEMAINE: 'par semaine', MOIS: 'par mois' };
const STATUTS: Record<VirementAValider['statut'], string> = {
  BLOQUE: 'En attente', AUTORISE: 'Autorisé, pas encore signé', REFUSE: 'Refusé', ANNULE: 'Annulé par la cliente', EXECUTE: 'Autorisé et signé',
};

// CU-707 : page /test/virements-a-valider (local, dev et qualif), en attendant l'outil des conseillers.
@Component({
  selector: 'app-virements-a-valider-test',
  imports: [RouterLink],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Gros virements : réponse du conseiller</h1>
      <p class="aide">Ouvrez le justificatif, écrivez le motif de votre décision, puis autorisez ou refusez. La cliente est prévenue sur la <a routerLink="/test/emails">page des e-mails</a>.</p>
      @if (message()) { <p class="succes" role="status">{{ message() }}</p> }
      @if (erreur()) { <p class="erreur" role="alert">{{ erreur() }}</p> }

      @if (etat(); as e) {
        <h2>En attente d’une réponse</h2>
        @if (e.enAttente.length === 0) {
          <p class="aide" data-test="aucune">Aucune demande en attente.</p>
        } @else {
          <form class="ligne" (submit)="$event.preventDefault()">
            <label>Motif de la décision <input data-test="motif" maxlength="300" size="40" autocomplete="off" [value]="motif()" (input)="motif.set(valeur($event))" /></label>
          </form>
          <div class="tableau">
            <table data-test="attente">
              <thead><tr><th scope="col">Cliente</th><th scope="col">Virement</th><th scope="col">Seuil atteint</th><th scope="col">Motif de la cliente</th><th scope="col">Réponse avant le</th><th scope="col">Conseiller</th><th scope="col">Décision</th></tr></thead>
              <tbody>
                @for (d of e.enAttente; track d.id) {
                  <tr>
                    <td>{{ d.cliente }}</td>
                    <td>{{ euros(d.montantCentimes) }}<br />{{ d.nomBeneficiaire }}<br />{{ d.ibanMasque }}</td>
                    <td>{{ euros(d.seuilCentimes) }} {{ seuils[d.seuil] }}<br />Total : {{ euros(d.totalCentimes) }}</td>
                    <td>{{ d.motif }}</td><td>{{ date(d.echeance) }}</td><td>{{ d.conseiller }}</td>
                    <td class="ligne">
                      <button type="button" class="secondaire" data-test="justificatif" [disabled]="envoi()" (click)="ouvrir(d)">{{ d.justificatifOuvert ? 'Rouvrir le justificatif' : 'Ouvrir le justificatif' }}</button>
                      <button type="button" data-test="autoriser" [disabled]="envoi() || !d.justificatifOuvert" (click)="decider(d, true)">Autoriser</button>
                      <button type="button" class="secondaire" data-test="refuser" [disabled]="envoi() || !d.justificatifOuvert" (click)="decider(d, false)">Refuser</button>
                      <button type="button" class="secondaire" data-test="retard" [disabled]="envoi()" (click)="retarder(d)">Simuler le délai dépassé</button>
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }

        <h2>Demandes terminées</h2>
        @if (e.decidees.length === 0) {
          <p class="aide">Aucune.</p>
        } @else {
          <div class="tableau">
            <table data-test="decidees">
              <thead><tr><th scope="col">Cliente</th><th scope="col">Montant</th><th scope="col">État</th><th scope="col">Conseiller</th><th scope="col">Motif de la décision</th><th scope="col">Décidée le</th></tr></thead>
              <tbody>
                @for (d of e.decidees; track d.id) {
                  <tr><td>{{ d.cliente }}</td><td>{{ euros(d.montantCentimes) }}</td><td>{{ statuts[d.statut] }}</td><td>{{ d.decidePar ?? '—' }}</td><td>{{ d.motifDecision ?? '—' }}</td><td>{{ date(d.decideLe) }}</td></tr>
                }
              </tbody>
            </table>
          </div>
        }
      }

      <h2>Virements passés fictifs</h2>
      <p class="aide">Pour essayer les seuils de la semaine et du mois sans attendre ni changer la date. Ils comptent dans les totaux, sans changer le solde ni les mouvements. Ils sont enregistrés vers le premier bénéficiaire de la cliente.</p>
      <form class="ligne" (submit)="$event.preventDefault()">
        <label>Identifiant de la cliente <input #identifiant data-test="identifiant" autocomplete="off" maxlength="20" /></label>
        <label>Date et heure de Paris <input #le data-test="le" type="datetime-local" /></label>
        <label>Montant (€) <input #montant class="court" data-test="montant" inputmode="decimal" autocomplete="off" /></label>
        <button type="button" data-test="ajouter" [disabled]="envoi()" (click)="fictif(service.ajouterVirementFictif(identifiant.value.trim(), le.value, montant.value), 'Virement fictif ajouté.')">Ajouter</button>
        <button type="button" class="secondaire" data-test="totaux-lire" [disabled]="envoi()" (click)="fictif(service.totauxVirements(identifiant.value.trim()), '')">Voir les totaux</button>
        <button type="button" class="secondaire" data-test="effacer" [disabled]="envoi()" (click)="fictif(service.effacerVirementsFictifs(identifiant.value.trim()), 'Virements fictifs effacés.')">Effacer les virements fictifs</button>
      </form>
      @if (totaux(); as t) {
        <p data-test="totaux">Totaux comptés aujourd’hui : {{ euros(t.jourCentimes) }} dans la journée, {{ euros(t.semaineCentimes) }} dans la semaine, {{ euros(t.moisCentimes) }} dans le mois. Virements fictifs : {{ t.fictifs }}.</p>
      }
    </main>
  `,
  styles: `${STYLE_TEST} label { min-width: 0; max-width: 100%; } input { max-width: 100%; min-width: 0; box-sizing: border-box; }`,
})
export class VirementsAValiderTest {
  protected readonly service = inject(RecetteService);
  protected readonly seuils = SEUILS;
  protected readonly statuts = STATUTS;
  protected readonly date = leDate;
  protected readonly etat = signal<VirementsAValider | null>(null);
  protected readonly totaux = signal<TotauxVirements | null>(null);
  protected readonly motif = signal('');
  protected readonly message = signal('');
  protected readonly erreur = signal('');
  protected readonly envoi = signal(false);

  constructor() {
    this.appeler(this.service.virementsAValider(), '', (e) => this.etat.set(e));
  }

  protected valeur(evenement: Event): string {
    return (evenement.target as HTMLInputElement).value;
  }

  protected euros(centimes: number): string {
    return enEuros(centimes / 100);
  }

  protected ouvrir(d: VirementAValider): void {
    this.appeler(this.service.ouvrirJustificatif(d.id), 'Justificatif ouvert : vous pouvez décider.', (contenu) => {
      telechargerJustificatif(d.id, contenu);
      this.etat.update((e) => e && { ...e, enAttente: e.enAttente.map((v) => (v.id === d.id ? { ...v, justificatifOuvert: true } : v)) });
    });
  }

  protected decider(d: VirementAValider, accord: boolean): void {
    this.appeler(this.service.deciderVirement(d.id, accord, this.motif()), accord ? 'Virement autorisé.' : 'Virement refusé.', (e) => {
      this.etat.set(e);
      this.motif.set('');
    });
  }

  protected retarder(d: VirementAValider): void {
    this.appeler(this.service.retarderVirement(d.id), 'Demande confiée à un autre conseiller. Le virement reste bloqué.', (e) => this.etat.set(e));
  }

  protected fictif(appel: Observable<TotauxVirements>, texte: string): void {
    this.appeler(appel, texte, (t) => this.totaux.set(t));
  }

  private appeler<T>(appel: Observable<T>, texte: string, suite: (resultat: T) => void): void {
    this.envoi.set(true);
    this.erreur.set('');
    this.message.set('');
    appel.subscribe({
      next: (resultat) => {
        this.envoi.set(false);
        this.message.set(texte);
        suite(resultat);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus));
      },
    });
  }
}
