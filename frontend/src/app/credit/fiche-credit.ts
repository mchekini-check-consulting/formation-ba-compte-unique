import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, signal } from '@angular/core';
import { montant } from '../suivi/suivi';
import { FicheCredit, SimulateurCreditService } from './simulateur-credit';

export const DEMANDE_BIENTOT = 'La demande de crédit sera bientôt disponible.';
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
// case repart décochée (critère 3). La demande elle-même viendra avec CU-366 (BA, 15/12/2026).
@Component({
  selector: 'app-fiche-credit',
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
      <button class="btn p" type="button" data-test="faire-demande" [disabled]="!lue()" (click)="demande.set(true)">Faire une demande</button>
      @if (demande()) {
        <p class="info" role="status" data-test="demande-bientot">{{ bientot }}</p>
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
  protected readonly demande = signal(false);
  protected readonly bientot = DEMANDE_BIENTOT;
  protected readonly quand = dateHeure;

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
