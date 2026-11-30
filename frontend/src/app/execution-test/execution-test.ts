import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { afficherDate } from '../date-metier-test/date-metier';
import { EtatExecution, ExecutionTestService, jourSeul, montantEnEuros, nombreDeParts } from './execution';
import { ScenarioSocieteDeGestion } from './scenario-societe';

type Etat = 'chargement' | 'affiche' | 'indisponible';

const LIBELLES: Record<string, string> = {
  VERSEMENT: 'Versement',
  RACHAT: 'Rachat',
  ARBITRAGE: 'Arbitrage',
  ACHAT: 'Achat',
  VENTE: 'Vente',
  NUL: 'Achats et ventes égaux',
  ACCEPTE: 'Accepté',
  REJETE: 'Rejeté',
  NON_TRANSMIS: 'Non transmis',
  EN_COURS: 'En cours',
  EN_ATTENTE_DE_DECISION: 'En attente de décision',
};

// CU-377 (TECH-09) : page /test/execution. Lance la chaîne de nuit pour la date métier du jour (« catalogue mis à
// jour »), montre les ordres exécutés, rejetés ou restés en cours, les ordres nets transmis et les arbitrages en
// attente de décision, et choisit la réponse simulée de la société de gestion. Absente en preprod et prod.
@Component({
  selector: 'app-execution-test',
  imports: [RouterLink, ScenarioSocieteDeGestion],
  template: `
    <main class="execution-test">
      <a routerLink="/test">← Outils de recette</a>
      <h1>Exécution des ordres (test)</h1>
      @switch (etat()) {
        @case ('chargement') {
          <p>Chargement…</p>
        }
        @case ('indisponible') {
          <p class="vide" role="status">Page de test indisponible dans cet environnement ou pour le moment.</p>
        }
        @case ('affiche') {
          <p class="vide">
            Date métier : <strong>{{ jour(donnees()!.dateMetier) }}</strong>.
            <a routerLink="/test/date-metier">Changer la date métier</a> ·
            <a routerLink="/test/ordres">Ordres</a> · <a routerLink="/test/catalogue">Catalogue</a> ·
            <a routerLink="/test/evenements">Événements Kafka</a>
          </p>
          <p class="vide">
            Un ordre est exécuté une fois passée l’heure limite (12 h) de son jour d’exécution prévu, à la première valeur
            liquidative datée de ce jour ou d’un jour suivant. Une seule exécution par date métier.
          </p>

          <h2>Réponse de la société de gestion</h2>
          <app-scenario-societe />

          <h2>Lancer la chaîne</h2>
          <div class="ligne">
            <button type="button" data-test="lancer" [disabled]="donnees()!.suspendue === true" (click)="lancer()">Publier « catalogue mis à jour »</button>
            <button type="button" class="secondaire" data-test="actualiser" (click)="charger()">Actualiser</button>
          </div>
          @if (donnees()!.suspendue) {
            <p class="erreur" data-test="suspendue">Chaîne suspendue dans cet environnement : aucun ordre n’est exécuté.</p>
          }
          @if (donnees()!.executeeAujourdhui) {
            <p class="vide" data-test="deja">Les ordres de cette date métier sont déjà exécutés : relancer n’aura pas d’effet. Avancez la date métier pour rejouer.</p>
          }
          @if (message()) {
            <p class="succes" role="status">{{ message() }}</p>
          }
          @if (erreur()) {
            <p class="erreur" role="alert">{{ erreur() }}</p>
          }

          @if (donnees()!.enAttente.length > 0) {
            <h2>Arbitrages en attente de décision</h2>
            <div class="tableau" data-test="en-attente">
              <table>
                <thead>
                  <tr>
                    <th scope="col">Contrat</th>
                    <th scope="col">Vendu → à acheter</th>
                    <th scope="col">Montant de la vente</th>
                    <th scope="col">Statut</th>
                    <th scope="col">Motif</th>
                    <th scope="col">Depuis</th>
                  </tr>
                </thead>
                <tbody>
                  @for (a of donnees()!.enAttente; track a.ordreId) {
                    <tr>
                      <td>{{ a.numeroContrat }}</td>
                      <td>{{ a.supportDepart }} → {{ a.supportArrivee }}</td>
                      <td>{{ euros(a.montant) }}</td>
                      <td>{{ libelle(a.statut) }}</td>
                      <td>{{ a.motif }}</td>
                      <td>{{ afficher(a.depuis) }}</td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }

          @if (donnees()!.jours.length === 0) {
            <p class="vide">Aucune exécution.</p>
          }
          @for (j of donnees()!.jours; track j.dateMetier) {
            <section [attr.data-test]="'jour-' + j.dateMetier">
              <h2>Exécution du {{ jour(j.dateMetier) }}</h2>
              <p>
                {{ j.executes }} exécution(s) · {{ j.rejetes }} ordre(s) rejeté(s) · {{ j.restesEnCours }} ordre(s) en cours ·
                {{ j.fin ? 'terminée le ' + afficher(j.fin) : 'en cours' }}
              </p>
              <h3>Ordres nets transmis</h3>
              @if (j.nets.length === 0) {
                <p class="vide">Aucun.</p>
              } @else {
                <div class="tableau">
                  <table>
                    <thead>
                      <tr><th scope="col">Support</th><th scope="col">Sens</th><th scope="col">Montant net</th><th scope="col">Réponse</th><th scope="col">Motif</th></tr>
                    </thead>
                    <tbody data-test="nets">
                      @for (n of j.nets; track n.support) {
                        <tr>
                          <td>{{ n.support }}</td>
                          <td>{{ libelle(n.sens) }}</td>
                          <td>{{ euros(n.montant) }}</td>
                          <td>{{ libelle(n.reponse) }}</td>
                          <td>{{ n.motif ?? '—' }}</td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>
              }
              <h3>Ordres exécutés</h3>
              @if (j.ordres.length === 0) {
                <p class="vide">Aucun.</p>
              } @else {
                <div class="tableau">
                  <table>
                    <thead>
                      <tr>
                        <th scope="col">Contrat</th><th scope="col">Ordre</th><th scope="col">Sens</th><th scope="col">Support</th>
                        <th scope="col">Parts</th><th scope="col">VL</th><th scope="col">VL du</th><th scope="col">Montant réel</th><th scope="col">Date de valeur</th>
                      </tr>
                    </thead>
                    <tbody data-test="executes">
                      @for (o of j.ordres; track $index) {
                        <tr>
                          <td>{{ o.numeroContrat }}{{ o.produit ? ' (' + o.produit + ')' : '' }}</td>
                          <td>{{ libelle(o.type) }}</td>
                          <td>{{ libelle(o.sens) }}</td>
                          <td>{{ o.support }}</td>
                          <td>{{ parts(o.nombreParts) }}</td>
                          <td>{{ parts(o.valeurLiquidative) }}</td>
                          <td>{{ jour(o.dateVl) }}</td>
                          <td>{{ euros(o.montant) }}</td>
                          <td>{{ jour(o.dateValeur) }}</td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>
              }
              <h3>Ordres rejetés ou en cours</h3>
              @if (j.nonExecutes.length === 0) {
                <p class="vide">Aucun.</p>
              } @else {
                <div class="tableau">
                  <table>
                    <thead>
                      <tr><th scope="col">Contrat</th><th scope="col">Ordre</th><th scope="col">Résultat</th><th scope="col">Motif</th></tr>
                    </thead>
                    <tbody data-test="non-executes">
                      @for (o of j.nonExecutes; track $index) {
                        <tr>
                          <td>{{ o.numeroContrat }}</td>
                          <td>{{ libelle(o.type) }}</td>
                          <td>{{ libelle(o.resultat) }}</td>
                          <td>{{ o.motif }}</td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>
              }
            </section>
          }
        }
      }
    </main>
  `,
  styles: `
    .execution-test { max-width: 1200px; margin: 0 auto; padding: 40px 16px; font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; color: #0f1b33; }
    a { color: #0b2545; font-weight: 700; }
    h1 { color: #0b2545; margin: 24px 0 12px; }
    h2 { color: #0b2545; margin: 32px 0 12px; font-size: 20px; }
    h3 { color: #0b2545; margin: 20px 0 8px; font-size: 16px; }
    .vide { color: #5d6887; line-height: 1.6; }
    .erreur { color: #b42318; font-weight: 700; }
    .succes { color: #067647; font-weight: 700; }
    .ligne { display: flex; flex-wrap: wrap; gap: 8px; }
    button { padding: 10px 18px; border-radius: 10px; border: 1px solid #0b2545; background: #0b2545; color: #fff; font-weight: 700; cursor: pointer; }
    button:disabled { opacity: 0.6; cursor: not-allowed; }
    button.secondaire { background: #fff; color: #0b2545; }
    .tableau { overflow-x: auto; border: 1px solid #eef1f5; border-radius: 8px; }
    table { border-collapse: collapse; width: 100%; font-size: 14px; }
    th, td { text-align: left; padding: 8px 12px; border-bottom: 1px solid #eef1f5; }
    th { background: #f4f6fa; white-space: nowrap; }
  `,
})
export class ExecutionTest {
  private readonly service = inject(ExecutionTestService);
  protected readonly etat = signal<Etat>('chargement');
  protected readonly donnees = signal<EtatExecution | null>(null);
  protected readonly message = signal<string | null>(null);
  protected readonly erreur = signal<string | null>(null);
  protected readonly afficher = afficherDate;
  protected readonly euros = montantEnEuros;
  protected readonly parts = nombreDeParts;
  protected readonly jour = jourSeul;

  constructor() {
    this.charger();
  }

  protected libelle(code: string): string {
    return LIBELLES[code] ?? code;
  }

  protected charger(): void {
    this.service.etat().subscribe({
      next: (donnees) => {
        this.donnees.set(donnees);
        this.etat.set('affiche');
      },
      error: () => this.etat.set('indisponible'),
    });
  }

  protected lancer(): void {
    this.message.set(null);
    this.erreur.set(null);
    this.service.lancer().subscribe({
      next: () => this.message.set('« Catalogue mis à jour » publié : l’exécution démarre (quelques secondes). Actualisez.'),
      error: () => this.erreur.set('L’événement n’a pas pu être publié. Réessayez.'),
    });
  }
}
