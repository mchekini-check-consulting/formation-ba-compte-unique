import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { jourDeSignature } from '../documents/documents';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { lireMontant } from '../souscription/souscription-page';
import { EtatSituation, SituationFinanciereService } from './situation-financiere';

// Texte de la story CU-363, mot pour mot ; autres montants : contrôle ajouté (0 € à 1 000 000 €).
export const REVENUS_MANQUANTS = 'Indiquez vos revenus mensuels';
export const MONTANT_INVALIDE = 'Indiquez un montant mensuel en euros, de 0 € à 1 000 000 €';
const CHARGEMENT_IMPOSSIBLE = 'Votre situation financière n’a pas pu être chargée. Réessayez.';
const ENREGISTREMENT_IMPOSSIBLE = 'Vos montants n’ont pas pu être enregistrés. Réessayez.';

type Champ = 'revenusNets' | 'loyerOuCreditImmobilier' | 'creditsEnCours';

/** Montant pré-rempli : 2500 → « 2500,00 ». */
const saisie = (valeur: number | null): string => (valeur === null ? '' : valeur.toFixed(2).replace('.', ','));

// CU-363 : déclarer ses revenus, ses charges et ses crédits en cours, depuis le simulateur de crédit (BA, 15/12/2026).
// Montants pré-remplis avec la date de leur dernière déclaration ; au-delà de 12 mois, ils sont à revalider. Après
// validation, retour au simulateur avec le montant et la durée de la simulation en cours (?montant=&duree=).
@Component({
  selector: 'app-situation-financiere-page',
  imports: [ErreurChamp, RouterLink],
  template: `
    <div class="page situation-financiere">
      <h1>Ma situation financière</h1>
      @if (chargement()) {
        <p data-test="chargement">Chargement…</p>
      } @else if (!etat()) {
        <section class="carte">
          <p class="alerte" role="alert" data-test="erreur-page">{{ erreurPage() }}</p>
          <button class="btn p" type="button" data-test="reessayer" (click)="charger()">Réessayer</button>
        </section>
      } @else if (etat(); as e) {
        <section class="carte">
          <p>Indiquez vos montants mensuels. Ils permettent de calculer votre taux d'endettement et de vérifier votre capacité à rembourser.</p>
          @if (e.declareeLe) {
            <p data-test="date">Montants déclarés le {{ jour(e.declareeLe) }}.</p>
          }
          @if (e.message) {
            <p class="avertissement" role="status" data-test="a-verifier">{{ e.message }}</p>
          }
          <form (submit)="$event.preventDefault(); valider()" novalidate data-test="formulaire">
            @for (c of champs; track c.cle) {
              <label [for]="c.cle">{{ c.libelle }}
                <span class="aide">{{ c.aide }}</span>
                <input [id]="c.cle" [name]="c.cle" type="text" inputmode="decimal" autocomplete="off" [attr.data-test]="'saisie-' + c.cle"
                  [value]="saisies()[c.cle]" (input)="saisir(c.cle, $event)"
                  [attr.aria-invalid]="!!erreurs()[c.cle]" [attr.aria-describedby]="erreurs()[c.cle] ? id(c.cle) : null" />
              </label>
              <app-erreur-champ [pour]="c.cle" [attr.data-test]="'erreur-' + c.cle" [message]="erreurs()[c.cle]" />
            }
            @if (erreurPage()) {
              <p class="alerte" role="alert" data-test="erreur-page">{{ erreurPage() }}</p>
            }
            <div class="actions">
              <button class="btn p" type="submit" data-test="valider" [disabled]="envoi()">Valider</button>
              <a class="btn" routerLink="/simulateur-credit" [queryParams]="retour" data-test="annuler">Revenir au simulateur</a>
            </div>
          </form>
        </section>
      }
    </div>
  `,
  styles: `
    .situation-financiere { display: grid; gap: 16px; }
    .carte, form { display: grid; gap: 12px; justify-items: start; }
    label { display: grid; gap: 4px; font-weight: 700; }
    .aide { font-size: 13px; font-weight: 400; color: #475467; }
    .actions { display: flex; flex-wrap: wrap; gap: 12px; }
    .alerte { padding: 10px 14px; border-radius: 10px; background: #fef3f2; color: #b42318; font-weight: 700; }
    .avertissement { padding: 10px 14px; border-radius: 10px; background: #fffaeb; color: #93370d; font-weight: 700; }
  `,
})
export class SituationFinancierePage implements OnInit {
  private readonly service = inject(SituationFinanciereService);
  private readonly router = inject(Router);
  private readonly parametres = inject(ActivatedRoute).snapshot.queryParamMap;

  protected readonly champs: { cle: Champ; libelle: string; aide: string }[] = [
    { cle: 'revenusNets', libelle: 'Revenus nets mensuels (€)', aide: 'Salaires, pensions et autres revenus réguliers, après impôt à la source.' },
    { cle: 'loyerOuCreditImmobilier', libelle: 'Loyer ou mensualité de crédit immobilier (€)', aide: 'Indiquez 0 si vous n’en avez pas.' },
    { cle: 'creditsEnCours', libelle: 'Mensualités de vos crédits en cours (€)', aide: 'Crédits à la consommation, crédits auto… Indiquez 0 si vous n’en avez pas.' },
  ];
  /** Montant et durée de la simulation en cours, rendus au simulateur. */
  protected readonly retour = {
    montant: this.parametres.get('montant') ?? undefined,
    duree: this.parametres.get('duree') ?? undefined,
  };

  protected readonly chargement = signal(true);
  protected readonly etat = signal<EtatSituation | null>(null);
  protected readonly saisies = signal<Record<Champ, string>>({ revenusNets: '', loyerOuCreditImmobilier: '', creditsEnCours: '' });
  protected readonly erreurs = signal<Record<string, string>>({});
  protected readonly erreurPage = signal('');
  protected readonly envoi = signal(false);
  protected readonly jour = jourDeSignature;
  protected readonly id = idErreur;

  ngOnInit(): void {
    this.charger();
  }

  protected charger(): void {
    this.chargement.set(true);
    this.erreurPage.set('');
    this.service.consulter().subscribe({
      next: (e) => {
        this.etat.set(e);
        this.saisies.set({
          revenusNets: saisie(e.revenusNets),
          loyerOuCreditImmobilier: saisie(e.loyerOuCreditImmobilier),
          creditsEnCours: saisie(e.creditsEnCours),
        });
        this.chargement.set(false);
      },
      error: (refus: HttpErrorResponse) => {
        this.erreurPage.set(refus.error?.message ?? CHARGEMENT_IMPOSSIBLE);
        this.chargement.set(false);
      },
    });
  }

  protected saisir(champ: Champ, event: Event): void {
    const valeur = (event.target as HTMLInputElement).value;
    this.saisies.update((s) => ({ ...s, [champ]: valeur }));
  }

  protected valider(): void {
    this.erreurPage.set('');
    const s = this.saisies();
    const revenus = lireMontant(s.revenusNets);
    const loyer = lireMontant(s.loyerOuCreditImmobilier);
    const credits = lireMontant(s.creditsEnCours);
    const erreurs: Record<string, string> = {};
    if (!(revenus > 0)) {
      erreurs['revenusNets'] = s.revenusNets.trim() === '' || revenus === 0 ? REVENUS_MANQUANTS : MONTANT_INVALIDE;
    } else if (revenus > 1_000_000) {
      erreurs['revenusNets'] = MONTANT_INVALIDE;
    }
    for (const [cle, valeur] of [['loyerOuCreditImmobilier', loyer], ['creditsEnCours', credits]] as const) {
      if (!(valeur >= 0 && valeur <= 1_000_000)) {
        erreurs[cle] = MONTANT_INVALIDE;
      }
    }
    this.erreurs.set(erreurs);
    if (Object.keys(erreurs).length) {
      return;
    }
    this.envoi.set(true);
    this.service.declarer({ revenusNets: revenus, loyerOuCreditImmobilier: loyer, creditsEnCours: credits }).subscribe({
      next: () => {
        this.envoi.set(false);
        void this.router.navigate(['/simulateur-credit'], { queryParams: this.retour });
      },
      error: (refus: HttpErrorResponse) => {
        this.envoi.set(false);
        const champs = refus.error?.champs ?? {};
        this.erreurs.set(champs);
        if (!Object.keys(champs).length) {
          this.erreurPage.set(refus.error?.message ?? ENREGISTREMENT_IMPOSSIBLE);
        }
      },
    });
  }
}
