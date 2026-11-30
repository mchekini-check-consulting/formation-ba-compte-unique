import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { afficherDate } from '../date-metier-test/date-metier';
import { jourSeul, montantEnEuros, nombreDeParts } from '../execution-test/execution';
import { AccueilPositions, ContratRegistre, MouvementRegistre, PositionsTestService, Recalcul } from './positions';

type Etat = 'chargement' | 'affiche' | 'indisponible';

const LIBELLES: Record<string, string> = {
  VERSEMENT: 'Versement',
  RACHAT: 'Rachat',
  ARBITRAGE: 'Arbitrage',
  ANNULATION: 'Annulation',
  REPRISE_TEST: 'Reprise de test',
  ACHAT: 'Achat',
  VENTE: 'Vente',
};

// CU-378 (TECH-10) : page /test/positions. Pour un contrat : positions, prix moyen, primes nettes, mouvements (une erreur
// se corrige par une annulation et un nouveau mouvement), instantané du jour et comparaison avec un recalcul complet
// depuis les mouvements. Absente en preprod et prod.
@Component({
  selector: 'app-positions-test',
  imports: [RouterLink],
  template: `
    <main class="positions-test">
      <a routerLink="/">← Retour au site</a>
      <h1>Registre et positions (test)</h1>
      @switch (etat()) {
        @case ('chargement') {
          <p>Chargement…</p>
        }
        @case ('indisponible') {
          <p class="vide" role="status">Page de test indisponible dans cet environnement ou pour le moment.</p>
        }
        @case ('affiche') {
          <p class="vide">
            <a routerLink="/test/execution">Exécution des ordres</a> · <a routerLink="/test/ordres">Ordres et positions de test</a> ·
            <a routerLink="/test/evenements">Événements Kafka</a>
          </p>
          <form class="ligne" data-test="choix" (submit)="choisir($event)">
            <label>Contrat
              <input id="contrat" name="contrat" maxlength="30" list="contrats" [value]="numero()" (change)="numero.set(valeur($event))" />
            </label>
            <datalist id="contrats">
              @for (c of accueil()!.contrats; track c) {
                <option [value]="c"></option>
              }
            </datalist>
            <button type="submit">Afficher</button>
          </form>
          @if (message()) {
            <p class="succes" role="status">{{ message() }}</p>
          }
          @if (erreur()) {
            <p class="erreur" role="alert">{{ erreur() }}</p>
          }

          @if (contrat(); as c) {
            <h2>Positions de {{ c.numeroContrat }}</h2>
            @if (c.positions.length === 0) {
              <p class="vide">Aucune position.</p>
            } @else {
              <div class="tableau">
                <table>
                  <thead>
                    <tr>
                      <th scope="col">Support</th><th scope="col">Parts</th><th scope="col">Prix moyen d’achat</th>
                      <th scope="col">Montant investi</th><th scope="col">Dernière VL</th><th scope="col">Valorisation</th>
                    </tr>
                  </thead>
                  <tbody data-test="positions">
                    @for (p of c.positions; track p.support) {
                      <tr>
                        <td>{{ p.support }}</td>
                        <td>{{ parts(p.nombreParts) }}</td>
                        <td>{{ p.prixMoyen === null ? '—' : euros(p.prixMoyen) }}</td>
                        <td>{{ euros(p.montantInvesti) }}</td>
                        <td>{{ parts(p.valeurLiquidative) }}</td>
                        <td>{{ p.valorisation === null ? '—' : euros(p.valorisation) }}</td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            }
            <p data-test="primes">Primes nettes : <strong>{{ euros(c.primesNettes) }}</strong></p>

            <h2>Instantané du jour</h2>
            @if (c.instantane; as i) {
              <p class="vide">Instantané du {{ jour(i.dateMetier) }}, calculé le {{ afficher(i.calculeLe) }}.</p>
              @if (i.positions.length > 0) {
                <ul data-test="instantane">
                  @for (p of i.positions; track p.support) {
                    <li>{{ p.support }} : {{ p.nombreParts === null ? euros(p.montantInvesti) : parts(p.nombreParts) + ' parts au prix moyen de ' + euros(p.prixMoyen!) }}</li>
                  }
                </ul>
              } @else {
                <p class="vide">Aucune position de ce contrat dans l’instantané.</p>
              }
            } @else {
              <p class="vide">Aucun instantané calculé pour le moment.</p>
            }
            <button type="button" data-test="recalculer" (click)="recalculer()">Recalculer depuis les mouvements</button>
            @if (recalcul(); as r) {
              <p [class]="r.identique ? 'succes' : 'erreur'" role="status" data-test="comparaison">
                {{ r.identique ? 'Identique' : 'Différent' }} : recalcul de {{ r.recalcul.length }} position(s), instantané du
                {{ jour(r.dateInstantane) }} de {{ r.instantane.length }} position(s).
                @if (r.mouvementsDepuis) {
                  Des mouvements ont été enregistrés depuis cet instantané : ils compteront dans le prochain.
                }
              </p>
            }

            <h2>Mouvements</h2>
            @if (c.mouvements.length === 0) {
              <p class="vide">Aucun mouvement.</p>
            } @else {
              <div class="tableau">
                <table>
                  <thead>
                    <tr>
                      <th scope="col">Date de valeur</th><th scope="col">Support</th><th scope="col">Type</th><th scope="col">Sens</th>
                      <th scope="col">Parts</th><th scope="col">VL</th><th scope="col">Montant</th><th scope="col">Origine</th><th scope="col">Correction</th>
                    </tr>
                  </thead>
                  <tbody data-test="mouvements">
                    @for (m of c.mouvements; track m.id) {
                      <tr [class.annule]="m.annule">
                        <td>{{ jour(m.dateValeur) }}</td>
                        <td>{{ m.support }}</td>
                        <td>{{ libelle(m.type) }}{{ m.annule ? ' (annulé)' : '' }}</td>
                        <td>{{ libelle(m.sens) }}</td>
                        <td>{{ parts(m.nombreParts) }}</td>
                        <td>{{ parts(m.valeurLiquidative) }}</td>
                        <td>{{ euros(m.montant) }}</td>
                        <td>{{ origine(m) }}</td>
                        <td>
                          @if (m.type !== 'ANNULATION' && !m.annule) {
                            <form class="ligne" data-test="correction" (submit)="corriger($event, m)">
                              <input name="quantite" inputmode="decimal" [attr.aria-label]="m.nombreParts === null ? 'Bon montant en euros' : 'Bon nombre de parts'" [placeholder]="m.nombreParts === null ? 'Euros' : 'Parts'" />
                              <button type="submit" class="secondaire">Corriger</button>
                            </form>
                          }
                        </td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            }
          }

          <h2>Purges de test</h2>
          @if (accueil()!.purges.length === 0) {
            <p class="vide">Aucune purge.</p>
          } @else {
            <ul data-test="purges">
              @for (p of accueil()!.purges; track $index) {
                <li>{{ afficher(p.purgeLe) }} : {{ p.mouvements }} mouvement(s) supprimé(s), contrats {{ p.contrats }}</li>
              }
            </ul>
          }
        }
      }
    </main>
  `,
  styles: `
    .positions-test { max-width: 1200px; margin: 0 auto; padding: 40px 16px; font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; color: #0f1b33; }
    a { color: #0b2545; font-weight: 700; }
    h1 { color: #0b2545; margin: 24px 0 12px; }
    h2 { color: #0b2545; margin: 32px 0 12px; font-size: 20px; }
    .vide { color: #5d6887; line-height: 1.6; }
    .erreur { color: #b42318; font-weight: 700; }
    .succes { color: #067647; font-weight: 700; }
    .ligne { display: flex; flex-wrap: wrap; gap: 8px; align-items: flex-end; }
    label { display: flex; flex-direction: column; gap: 6px; font-weight: 700; font-size: 14px; }
    input { padding: 9px 12px; border: 1px solid #d9dee6; border-radius: 10px; font: inherit; font-weight: 400; min-width: 0; }
    td input { width: 90px; padding: 6px 8px; }
    button { padding: 10px 18px; border-radius: 10px; border: 1px solid #0b2545; background: #0b2545; color: #fff; font-weight: 700; cursor: pointer; }
    button.secondaire { background: #fff; color: #0b2545; padding: 6px 12px; }
    .tableau { overflow-x: auto; border: 1px solid #eef1f5; border-radius: 8px; }
    table { border-collapse: collapse; width: 100%; font-size: 14px; }
    th, td { text-align: left; padding: 8px 12px; border-bottom: 1px solid #eef1f5; }
    th { background: #f4f6fa; white-space: nowrap; }
    .annule td { color: #5d6887; text-decoration: line-through; }
  `,
})
export class PositionsTest {
  private readonly service = inject(PositionsTestService);
  protected readonly etat = signal<Etat>('chargement');
  protected readonly accueil = signal<AccueilPositions | null>(null);
  protected readonly numero = signal('');
  protected readonly contrat = signal<ContratRegistre | null>(null);
  protected readonly recalcul = signal<Recalcul | null>(null);
  protected readonly message = signal<string | null>(null);
  protected readonly erreur = signal<string | null>(null);
  protected readonly afficher = afficherDate;
  protected readonly euros = montantEnEuros;
  protected readonly parts = nombreDeParts;
  protected readonly jour = jourSeul;

  constructor() {
    this.service.accueil().subscribe({
      next: (accueil) => {
        this.accueil.set(accueil);
        this.etat.set('affiche');
      },
      error: () => this.etat.set('indisponible'),
    });
  }

  protected valeur(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected libelle(code: string): string {
    return LIBELLES[code] ?? code;
  }

  protected origine(m: MouvementRegistre): string {
    if (m.mouvementAnnule) {
      return 'Annule un mouvement';
    }
    return m.evenementOrigine ? 'Ordre exécuté' : m.type === 'REPRISE_TEST' ? 'Position de test' : 'Correction';
  }

  protected choisir(event: Event): void {
    event.preventDefault();
    this.effacer();
    const numero = this.numero().trim();
    if (numero === '') {
      this.erreur.set('Indiquez un numéro de contrat.');
      return;
    }
    this.service.contrat(numero).subscribe({
      next: (contrat) => this.contrat.set(contrat),
      error: () => this.erreur.set('Le contrat n’a pas pu être lu. Réessayez.'),
    });
  }

  protected recalculer(): void {
    this.effacer();
    this.service.recalculer(this.contrat()!.numeroContrat).subscribe({
      next: (recalcul) => this.recalcul.set(recalcul),
      error: (refus: HttpErrorResponse) => this.erreur.set(refus.error?.message ?? 'Le recalcul n’a pas abouti. Réessayez.'),
    });
  }

  protected corriger(event: Event, mouvement: MouvementRegistre): void {
    event.preventDefault();
    this.effacer();
    const saisie = new FormData(event.target as HTMLFormElement).get('quantite') as string;
    const quantite = Number(saisie.trim().replace(/\s/g, '').replace(',', '.'));
    if (!Number.isFinite(quantite) || quantite <= 0) {
      this.erreur.set('Quantité invalide : indiquez un nombre positif.');
      return;
    }
    this.service.corriger(mouvement.id, quantite).subscribe({
      next: (contrat) => {
        this.contrat.set(contrat);
        this.message.set('Corrigé : un mouvement d’annulation et un nouveau mouvement sont ajoutés.');
      },
      error: (refus: HttpErrorResponse) => this.erreur.set(refus.error?.message ?? 'La correction n’a pas abouti. Réessayez.'),
    });
  }

  private effacer(): void {
    this.message.set(null);
    this.erreur.set(null);
    this.recalcul.set(null);
  }
}
