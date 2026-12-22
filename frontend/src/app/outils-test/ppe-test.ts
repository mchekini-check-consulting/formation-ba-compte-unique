import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable, forkJoin } from 'rxjs';
import { LivretAService } from '../livret-a/livret-a';
import { DemandePpe, EtatPpe, PRODUITS_TEST, PpeLivretA, RecetteService, STYLE_TEST, leDate, messageRefus } from './recette';

const OPERATIONS: Record<DemandePpe['operation'], string> = { SOUSCRIPTION: 'Souscription', PROPOSITION: 'Proposition de supports', RACHAT: 'Rachat' };
const STATUTS: Record<DemandePpe['statut'], string> = {
  ATTENTE_RESPONSABLE: 'En attente d’un responsable',
  ACCORDE: 'Accordée',
  REFUSE: 'Refusée',
  BLOQUE: 'Bloquée (gel des avoirs)',
  EN_ATTENTE: 'En attente (service sans réponse)',
  CLOS: 'Close',
  VALIDE: 'Validée',
};

// CU-10, CU-28 : page /test/ppe (local, dev et qualif), en attendant un écran pour les responsables. PER et assurance vie :
// accord ou refus (nom et motif enregistrés, cliente informée par e-mail). Livret A : accord seul (CU-28).
@Component({
  selector: 'app-ppe-test',
  imports: [RouterLink],
  template: `
    <main>
      <a routerLink="/test">← Outils de recette</a>
      <h1>Demandes PPE : décision du responsable</h1>
      <p class="aide">
        Pour créer une demande : choisissez « PPE » pour la cliente dans les
        <a routerLink="/test/scenarios" fragment="controle-ppe">scénarios</a>, puis demandez le code de signature ou affichez les
        supports avec elle. Elle est informée sur la <a routerLink="/test/emails">page des e-mails</a>.
      </p>
      @if (message()) {
        <p class="succes" role="status">{{ message() }}</p>
      }
      @if (erreur()) {
        <p class="erreur" role="alert">{{ erreur() }}</p>
      }
      @if (etat(); as e) {
        <form class="ligne" (submit)="$event.preventDefault()">
          <label>Nom du responsable de test <input data-test="responsable" maxlength="100" autocomplete="off" [value]="responsable()" (input)="responsable.set(valeur($event))" /></label>
          <label>Motif <input data-test="motif" maxlength="300" size="40" autocomplete="off" [value]="motif()" (input)="motif.set(valeur($event))" /></label>
        </form>

        <h2>PER et assurance vie : en attente d’une décision</h2>
        @if (enAttente().length === 0) {
          <p class="aide" data-test="aucune">Aucune demande en attente.</p>
        } @else {
          <div class="tableau">
            <table data-test="attente">
              <thead><tr><th scope="col">Demande</th><th scope="col">Cliente</th><th scope="col">Contrôle du</th><th scope="col">Décision</th></tr></thead>
              <tbody>
                @for (d of enAttente(); track d.id) {
                  <tr>
                    <td>{{ demande(d) }}</td><td>{{ d.cliente }}</td><td>{{ date(d.controleLe) }}</td>
                    <td class="ligne">
                      <button type="button" data-test="accorder" [disabled]="envoi()" (click)="decider(d, true)">Accorder</button>
                      <button type="button" class="secondaire" data-test="refuser" [disabled]="envoi()" (click)="decider(d, false)">Refuser</button>
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }

        <h2>Livret A : en attente d’un accord</h2>
        @if (livretA().length === 0) {
          <p class="aide">Aucune démarche en attente.</p>
        } @else {
          <div class="tableau">
            <table data-test="livret-a">
              <thead><tr><th scope="col">Cliente</th><th scope="col">Demandée le</th><th scope="col">Décision</th></tr></thead>
              <tbody>
                @for (l of livretA(); track l.reference) {
                  <tr><td>{{ l.cliente }}</td><td>{{ date(l.demandeeLe) }}</td>
                    <td><button type="button" data-test="accorder-livret-a" [disabled]="envoi()" (click)="accorderLivretA(l)">Accorder</button></td></tr>
                }
              </tbody>
            </table>
          </div>
        }

        <h2>Demandes bloquées ou sans réponse</h2>
        @if (suspendues().length === 0) {
          <p class="aide">Aucune.</p>
        } @else {
          <div class="tableau">
            <table data-test="suspendues">
              <thead><tr><th scope="col">Demande</th><th scope="col">Cliente</th><th scope="col">État</th><th scope="col">Essais</th><th scope="col">Alerte</th><th scope="col"><span class="masque">Action</span></th></tr></thead>
              <tbody>
                @for (d of suspendues(); track d.id) {
                  <tr>
                    <td>{{ demande(d) }}</td><td>{{ d.cliente }}</td><td><span class="etiquette alerte">{{ statuts[d.statut] }}</span></td><td>{{ d.essais }}</td>
                    <td>{{ d.alerteConformiteLe ? 'Conformité, ' + date(d.alerteConformiteLe) : 'Conseiller, ' + date(d.conseillerAlerteLe) }}</td>
                    <td><button type="button" class="secondaire" data-test="clore" [disabled]="envoi()" (click)="clore(d)">Clore (pour rejouer le test)</button></td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }

        <h2>Décisions</h2>
        @if (e.decisions.length === 0) {
          <p class="aide">Aucune décision.</p>
        } @else {
          <div class="tableau">
            <table data-test="decisions">
              <thead>
                <tr><th scope="col">Demande</th><th scope="col">Cliente</th><th scope="col">Décision</th><th scope="col">Responsable</th><th scope="col">Motif</th><th scope="col">Décidée le</th><th scope="col">Cliente informée le</th></tr>
              </thead>
              <tbody>
                @for (d of e.decisions; track d.id) {
                  <tr><td>{{ demande(d) }}</td><td>{{ d.cliente }}</td><td>{{ statuts[d.statut] }}</td><td>{{ d.responsable }}</td><td>{{ d.motif }}</td><td>{{ date(d.decideLe) }}</td><td>{{ date(d.informeeLe) }}</td></tr>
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
export class PpeTest {
  private readonly service = inject(RecetteService);
  private readonly livrets = inject(LivretAService);
  protected readonly statuts = STATUTS;
  protected readonly date = leDate;
  protected readonly etat = signal<EtatPpe | null>(null);
  protected readonly livretA = signal<PpeLivretA[]>([]);
  protected readonly responsable = signal('Responsable de test');
  protected readonly motif = signal('');
  protected readonly message = signal('');
  protected readonly erreur = signal('');
  protected readonly envoi = signal(false);
  protected readonly enAttente = computed(() => this.etat()?.arretees.filter((d) => d.statut === 'ATTENTE_RESPONSABLE') ?? []);
  protected readonly suspendues = computed(() => this.etat()?.arretees.filter((d) => d.statut !== 'ATTENTE_RESPONSABLE') ?? []);

  constructor() {
    this.charger();
  }

  protected valeur(evenement: Event): string {
    return (evenement.target as HTMLInputElement).value;
  }

  protected demande(d: DemandePpe): string {
    return `${OPERATIONS[d.operation]} ${PRODUITS_TEST[d.produit]}`;
  }

  protected decider(d: DemandePpe, accord: boolean): void {
    this.appeler(this.service.deciderPpe(d.id, accord, this.responsable(), this.motif()), accord ? 'Demande accordée.' : 'Demande refusée.');
  }

  protected accorderLivretA(l: PpeLivretA): void {
    this.appeler(this.livrets.simulerValidationResponsable(l.reference), 'Démarche de Livret A accordée.');
  }

  protected clore(d: DemandePpe): void {
    this.appeler(this.service.clorePpe(d.id), 'Demande close : le parcours peut être rejoué.');
  }

  private appeler(appel: Observable<unknown>, texte: string): void {
    this.envoi.set(true);
    this.erreur.set('');
    this.message.set('');
    appel.subscribe({
      next: () => {
        this.envoi.set(false);
        this.message.set(texte);
        this.charger();
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(messageRefus(refus, 'La décision n’a pas pu être enregistrée.'));
      },
    });
  }

  private charger(): void {
    forkJoin({ ppe: this.service.ppe(), livretA: this.service.ppeLivretA() }).subscribe({
      next: ({ ppe, livretA }) => {
        this.etat.set(ppe);
        this.livretA.set(livretA);
      },
      error: (refus: HttpErrorResponse) => this.erreur.set(messageRefus(refus)),
    });
  }
}
