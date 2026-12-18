import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { montant } from '../suivi/suivi';
import { scenarioChoisi } from '../outils-test/scenarios';
import { CAS_BANQUE_DE_FRANCE, DemandeCredit, FicheCredit, OffrePret, SimulateurCreditService } from './simulateur-credit';

export const DEMANDE_IMPOSSIBLE = 'La demande n’a pas pu être envoyée. Réessayez.';
export const SIGNATURE_IMPOSSIBLE = 'La signature n’a pas pu être traitée. Réessayez.';
const OUVERTURE_IMPOSSIBLE = 'La fiche d’information n’a pas pu être ouverte. Réessayez.';
const LECTURE_IMPOSSIBLE = 'La case n’a pas pu être enregistrée. Réessayez.';

const pct = (taux: number): string => `${taux.toFixed(2).replace('.', ',')} %`;

/** « 15/12/2026 à 10:30 », heure de Paris. */
export function dateHeure(iso: string): string {
  const d = new Date(iso);
  const jour = d.toLocaleDateString('fr-FR', { timeZone: 'Europe/Paris' });
  const heure = d.toLocaleTimeString('fr-FR', { timeZone: 'Europe/Paris', hour: '2-digit', minute: '2-digit' });
  return `${jour} à ${heure}`;
}

// CU-357 : fiche d'information d'une simulation de crédit. « Lire la fiche d'information » l'ouvre (ouverture
// enregistrée) ; la case « J'ai lu la fiche d'information » ne peut être cochée qu'ensuite ; « Faire une demande »
// reste désactivé tant qu'elle n'est pas cochée. Le simulateur recrée ce composant à chaque nouvelle simulation : la
// case repart décochée (critère 3).
// CU-366 : « Faire une demande » vérifie d'abord que la demande est possible (compte courant ouvert, situation
// financière à jour), puis affiche un récapitulatif ; « Valider ma demande » l'enregistre (BA, 15/12/2026). Une
// demande déjà faite depuis cette simulation est réaffichée.
@Component({
  selector: 'app-fiche-credit',
  imports: [RouterLink],
  template: `
    <section class="fiche" data-test="fiche-credit" aria-labelledby="titre-fiche">
      <h3 id="titre-fiche">Fiche d'information</h3>
      @if (fiche(); as f) {
        <article data-test="contenu-fiche">
          <dl>
            @for (r of rubriques(); track r[0]) {
              <dt>{{ r[0] }}</dt><dd>{{ r[1] }}</dd>
            }
          </dl>
          <ul>
            @for (m of f.mentions; track m) {
              <li>{{ m }}</li>
            }
          </ul>
          <p class="aide" data-test="version-fiche">Version {{ f.version }}, ouverte le {{ quand(f.ouverteLe) }}.</p>
        </article>
      } @else {
        <button class="btn" type="button" data-test="lire-fiche" [disabled]="envoi()" (click)="ouvrir()">Lire la fiche d'information</button>
      }
      <label class="case">
        <input type="checkbox" data-test="case-fiche" [checked]="lue()" [disabled]="!fiche() || lue() || envoi()" (change)="cocher()" />
        J'ai lu la fiche d'information
      </label>
      @if (!fiche()) {
        <p class="aide" data-test="aide-case">Ouvrez la fiche pour pouvoir cocher la case.</p>
      }
      @if (erreur()) {
        <p class="alerte" role="alert" data-test="erreur-fiche">{{ erreur() }}</p>
      }
      @if (demandeFaite(); as d) {
        <p class="info" role="status" data-test="demande-enregistree">
          @switch (d.statut) {
            @case ('Acceptée') {
              Votre demande de crédit est acceptée. Taux d'endettement : {{ taux(d.tauxEndettementPct) }} (seuil : {{ taux(d.seuilEndettementPct) }}).
            }
            @case ('Refusée') {
              Votre demande de crédit est refusée. Motif : {{ d.motif }}.
            }
            @default {
              Votre demande de crédit a bien été enregistrée. Statut : {{ d.statut }}. {{ d.message ?? 'Vous serez informée de la décision.' }}
            }
          }
        </p>
        @if (d.statut === 'Acceptée') {
          @if (d.offre; as o) {
            <section class="offre" data-test="offre-pret" aria-labelledby="titre-offre">
              <h4 id="titre-offre">Mon offre de prêt</h4>
              @if (o.statut === 'Bloquée') {
                <p class="info" role="status" data-test="offre-message">{{ o.message }}</p>
              } @else {
                <dl>
                  <dt>Montant du crédit</dt><dd>{{ euros(o.montant!) }}</dd>
                  <dt>Durée</dt><dd>{{ o.dureeMois }} mois, soit {{ o.dureeMois }} mensualités</dd>
                  <dt>Mensualité</dt><dd>{{ euros(o.mensualite!) }}, assurance comprise</dd>
                  <dt>Taux débiteur fixe</dt><dd>{{ pourcent(o.tauxNominalPct!) }} par an</dd>
                  <dt>TAEG</dt><dd>{{ pourcent(o.taegPct!) }}</dd>
                  <dt>Coût total du crédit</dt><dd>{{ euros(o.coutTotal!) }}</dd>
                  <dt>Montant total dû</dt><dd>{{ euros(o.montantTotalDu!) }}</dd>
                  <dt>Envoyée le</dt><dd>{{ quand(o.envoyeeLe!) }}</dd>
                  <dt>Valable jusqu'au</dt><dd>{{ quand(o.expireLe!) }}</dd>
                </dl>
                <p class="aide" data-test="offre-retractation">Droit de rétractation : {{ o.retractation }}</p>
                @if (o.message) {
                  <p class="alerte" role="alert" data-test="offre-message">{{ o.message }}</p>
                } @else {
                  <p class="aide" data-test="offre-document">
                    Une copie de votre offre est disponible dans <a routerLink="/espace" fragment="documents">Mes documents</a>.
                  </p>
                }
                @if (o.statut === 'Acceptée') {
                  <p class="info" role="status" data-test="offre-acceptee">
                    Votre offre est acceptée le {{ quand(o.accepteeLe!) }}. Vous disposez de 14 jours calendaires pour vous rétracter.
                  </p>
                } @else if (o.statut === 'Envoyée') {
                  @if (o.codeEnvoyeLe) {
                    <div class="signature" data-test="signature-offre">
                      <label for="code-offre">Code reçu par SMS (valable 5 minutes)</label>
                      <input id="code-offre" type="text" inputmode="numeric" autocomplete="one-time-code" maxlength="6"
                        data-test="code-signature" [value]="code()" (input)="code.set($any($event.target).value)" />
                      <div class="actions">
                        <button class="btn p" type="button" data-test="signer-offre" [disabled]="envoi()" (click)="signer()">Signer</button>
                        <button class="btn" type="button" data-test="nouveau-code-offre" [disabled]="envoi()" (click)="envoyerCode()">Recevoir un nouveau code</button>
                      </div>
                    </div>
                  } @else {
                    <button class="btn p" type="button" data-test="accepter-offre" [disabled]="envoi()" (click)="envoyerCode()">Accepter et signer mon offre</button>
                  }
                }
                @if (erreurSignature()) {
                  <p class="alerte" role="alert" data-test="erreur-signature">{{ erreurSignature() }}</p>
                }
                <p class="aide">Version {{ o.version }} : document provisoire.</p>
              }
            </section>
          } @else {
            <button class="btn p" type="button" data-test="recevoir-offre" [disabled]="envoi()" (click)="demander()">Recevoir mon offre de prêt</button>
          }
        } @else if (d.statut === 'Demandée') {
          <button class="btn p" type="button" data-test="obtenir-decision" [disabled]="envoi()" (click)="demander()">Obtenir la décision</button>
        } @else if (d.statut === 'Refusée') {
          @if (d.explicationDemandee) {
            <p class="aide" data-test="explication-deposee">
              Votre explication écrite est disponible dans <a routerLink="/espace" fragment="documents">Mes documents</a>.
            </p>
          } @else {
            <button class="btn" type="button" data-test="demander-explication" [disabled]="envoi()" (click)="expliquer()">Demander une explication écrite</button>
          }
        }
      } @else {
        <button class="btn p" type="button" data-test="faire-demande" [disabled]="!lue() || envoi()" (click)="preparer()">Faire une demande</button>
        @if (recapitulatif() && fiche(); as f) {
          <section class="recap" data-test="recap-demande" aria-labelledby="titre-recap">
            <h4 id="titre-recap">Ma demande de crédit</h4>
            <dl>
              <dt>Montant</dt><dd>{{ euros(f.montant) }}</dd>
              <dt>Durée</dt><dd>{{ f.dureeMois }} mois</dd>
              <dt>Mensualité</dt><dd>{{ euros(f.mensualite) }}</dd>
              <dt>TAEG</dt><dd>{{ pourcent(f.taegPct) }}</dd>
            </dl>
            <button class="btn p" type="button" data-test="valider-demande" [disabled]="envoi()" (click)="demander()">Valider ma demande</button>
          </section>
        }
      }
      @if (refusDemande(); as r) {
        <p class="alerte" role="alert" data-test="refus-demande">
          {{ r.message }}
          @if (r.lien === 'situation-financiere' && fiche(); as f) {
            <a routerLink="/situation-financiere" [queryParams]="{ montant: f.montant, duree: f.dureeMois }" data-test="lien-situation">Déclarer mes revenus et mes charges</a>
          }
        </p>
      }
    </section>
  `,
  styles: `
    .fiche { display: grid; gap: 12px; justify-items: start; padding-top: 12px; border-top: 1px solid #eaecf0; }
    h3 { margin: 0; }
    dl { display: grid; grid-template-columns: max-content 1fr; gap: 6px 16px; margin: 0; }
    dt { font-weight: 700; }
    dd { margin: 0; }
    ul { margin: 8px 0 0; padding-left: 20px; display: grid; gap: 4px; }
    .case { display: flex; gap: 8px; align-items: center; font-weight: 700; }
    .aide { font-size: 13px; color: #475467; margin: 0; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .info { padding: 10px 14px; border-radius: 10px; background: #eef6ff; }
    .recap { display: grid; gap: 8px; justify-items: start; }
    .offre { display: grid; gap: 8px; justify-items: start; padding: 14px 16px; border: 1px solid #e5eaf3; border-radius: 12px; background: #fff; }
    .signature { display: grid; gap: 6px; }
    .signature input { font: inherit; padding: 9px 11px; border: 1px solid #b9c4d6; border-radius: 8px; max-width: 160px; }
    .actions { display: flex; flex-wrap: wrap; gap: 8px; }
    h4 { margin: 0; }
    @media (max-width: 560px) { dl { grid-template-columns: 1fr; } }
  `,
})
export class FicheCreditComponent {
  private readonly service = inject(SimulateurCreditService);

  readonly simulationId = input.required<number>();

  protected readonly fiche = signal<FicheCredit | null>(null);
  protected readonly lue = computed(() => this.fiche()?.lue ?? false);
  protected readonly envoi = signal(false);
  protected readonly erreur = signal('');
  protected readonly recapitulatif = signal(false);
  protected readonly demandeFaite = signal<DemandeCredit | null>(null);
  protected readonly refusDemande = signal<{ message: string; lien: string | null } | null>(null);
  protected readonly code = signal('');
  protected readonly erreurSignature = signal('');
  protected readonly quand = dateHeure;
  protected readonly euros = montant;
  protected readonly pourcent = pct;

  protected readonly rubriques = computed((): [string, string][] => {
    const f = this.fiche();
    if (!f) {
      return [];
    }
    return [
      ['Prêteur', f.preteur],
      ['Type de crédit', f.typeCredit],
      ['Montant du crédit', montant(f.montant)],
      ['Durée', `${f.dureeMois} mois`],
      ['Taux débiteur fixe', `${pct(f.tauxNominalPct)} par an`],
      ['TAEG', `${pct(f.taegPct)}, assurance emprunteur incluse`],
      ['Mensualité', `${montant(f.mensualite)}, dont ${montant(f.assuranceMensuelle)} d'assurance`],
      ['Assurance emprunteur', `${pct(f.tauxAssurancePct)} par an du montant emprunté`],
      ['Coût total du crédit', montant(f.coutTotal)],
      ['Montant total dû', montant(f.montantTotalDu)],
    ];
  });

  protected ouvrir(): void {
    this.appeler(this.service.ouvrirFiche(this.simulationId()), OUVERTURE_IMPOSSIBLE);
  }

  protected cocher(): void {
    this.appeler(this.service.cocherFiche(this.simulationId()), LECTURE_IMPOSSIBLE);
  }

  /** CU-366 : « Faire une demande » : demande déjà faite, récapitulatif, ou raison du refus. */
  protected preparer(): void {
    this.envoyerDemande(this.service.preparerDemande(this.simulationId()), (d) => {
      this.demandeFaite.set(d);
      this.recapitulatif.set(!d);
    });
  }

  /** CU-366 : « Valider ma demande » ; CU-367 : décision, ou « Obtenir la décision » d'une demande restée « Demandée ». */
  protected demander(): void {
    const cas = scenarioChoisi('credit.banque-de-france', CAS_BANQUE_DE_FRANCE);
    this.envoyerDemande(this.service.demander(this.simulationId(), cas), (d) => this.demandeFaite.set(d));
  }

  /** CU-367 critère 5 : explication écrite d'un refus, déposée dans « Mes documents ». */
  protected expliquer(): void {
    this.envoyerDemande(this.service.demanderExplication(this.simulationId()), (d) => this.demandeFaite.set(d));
  }

  /** CU-369 : « Accepter et signer mon offre » ou « Recevoir un nouveau code ». */
  protected envoyerCode(): void {
    this.code.set('');
    this.signature(this.service.envoyerCodeOffre(this.simulationId()));
  }

  /** CU-369 : « Signer » avec le code reçu par SMS. */
  protected signer(): void {
    this.signature(this.service.signerOffre(this.simulationId(), this.code()));
  }

  private signature(appel: Observable<OffrePret>): void {
    this.envoi.set(true);
    this.erreurSignature.set('');
    appel.subscribe({
      next: (offre) => {
        this.envoi.set(false);
        this.demandeFaite.update((d) => (d ? { ...d, offre } : d));
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreurSignature.set(refus.error?.message ?? SIGNATURE_IMPOSSIBLE);
      },
    });
  }

  /** « 27,9 % », « 35 % ». */
  protected taux(valeur: number | null | undefined): string {
    if (valeur === null || valeur === undefined) {
      return 'non calculé';
    }
    const texte = Number.isInteger(valeur) ? String(valeur) : valeur.toFixed(1).replace('.', ',');
    return `${texte} %`;
  }

  private envoyerDemande(appel: ReturnType<SimulateurCreditService['preparerDemande']>, suite: (d: DemandeCredit | null) => void): void {
    this.envoi.set(true);
    this.refusDemande.set(null);
    appel.subscribe({
      next: (d) => {
        this.envoi.set(false);
        suite(d);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.recapitulatif.set(false);
        this.refusDemande.set({ message: refus.error?.message ?? DEMANDE_IMPOSSIBLE, lien: refus.error?.lien ?? null });
      },
    });
  }

  private appeler(appel: ReturnType<SimulateurCreditService['ouvrirFiche']>, echec: string): void {
    this.envoi.set(true);
    this.erreur.set('');
    appel.subscribe({
      next: (f) => {
        this.envoi.set(false);
        this.fiche.set(f);
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        this.erreur.set(refus.error?.message ?? echec);
      },
    });
  }
}
