import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal, output } from '@angular/core';
import { toObservable, toSignal } from '@angular/core/rxjs-interop';
import { Observable, catchError, concat, map, of, switchMap, timer } from 'rxjs';
import { eurosAuCentime } from '../livret-a/parametres';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { AchatImmo, SimulateurImmoService } from '../simulateur-immo/simulateur-immo';
import { ChampSaisie, MONTANT_INVALIDE, montantSaisi, saisieModifiee } from './champs';
import { Cout, Dossier, texteMontant } from './dossier-immo';

const NOTAIRE_A_SAISIR = 'Indiquez le montant donné par votre notaire, ou revenez à l’estimation';
const ESTIMATION_IMPOSSIBLE = 'L’estimation n’a pas pu être calculée. Saisissez le montant de votre notaire.';
const ATTENTE_MS = 300;
const MONTANTS = ['prix', 'travaux', 'fraisAgence', 'fraisNotaire'] as const;
type Champ = (typeof MONTANTS)[number];
type Estimation = { etat: 'vide' | 'calcul' } | { etat: 'estimee'; total: number } | { etat: 'impossible'; message: string };

// CU-600, étape 2 : mêmes règles que le simulateur (CU-590). L'estimation affichée est refaite par le serveur à
// l'enregistrement, avec les taux du jour.
@Component({
  selector: 'app-etape-cout',
  imports: [ChampSaisie],
  template: `
    <form (submit)="valider($event)" novalidate data-test="formulaire">
      @if (dossier().fraisACompleter) {
        <p class="info" data-test="frais-a-completer">Votre ancienne simulation ne contient pas le détail des frais : vérifiez les frais d’agence et de notaire.</p>
      }
      <app-champ-saisie cle="prix" [libelle]="construction() ? 'Prix du terrain et de la construction (€)' : 'Prix du bien (€)'" [valeur]="saisies().prix" [erreur]="erreurs()['prix']" (changement)="saisir('prix', $event)" />
      <app-champ-saisie cle="travaux" libelle="Travaux (€), facultatif" [valeur]="saisies().travaux" [erreur]="erreurs()['travaux']" (changement)="saisir('travaux', $event)" />
      <app-champ-saisie cle="fraisAgence" libelle="Frais d’agence à votre charge (€), facultatif" aide="Laissez vide s’ils sont déjà compris dans le prix." [valeur]="saisies().fraisAgence" [erreur]="erreurs()['fraisAgence']" (changement)="saisir('fraisAgence', $event)" />

      @if (premierAchatPossible()) {
        <fieldset data-test="premier-achat" aria-describedby="aide-premier-achat">
          <legend>Avez-vous été propriétaire de votre résidence principale au cours des 2 dernières années ?</legend>
          <label class="choix"><input type="radio" name="proprietaire" [checked]="proprietaireRecent() === true" (change)="proprietaireRecent.set(true)" data-test="proprietaire-oui" /> Oui</label>
          <label class="choix"><input type="radio" name="proprietaire" [checked]="proprietaireRecent() === false" (change)="proprietaireRecent.set(false)" data-test="proprietaire-non" /> Non</label>
          <p class="aide" id="aide-premier-achat">Sans réponse, nous utilisons le taux normal.</p>
        </fieldset>
      }

      @let e = estimation();
      @if (notaireSaisi()) {
        <app-champ-saisie cle="fraisNotaire" libelle="Frais de notaire (€)" [aide]="construction() ? 'Les taxes dépendent du prix du terrain : demandez une estimation à votre notaire.' : ''" [valeur]="saisies().fraisNotaire" [erreur]="erreurs()['fraisNotaire']" (changement)="saisir('fraisNotaire', $event)" />
        @if (e.etat === 'impossible') { <p class="info" role="status" data-test="non-estimes">{{ e.message }}</p> }
        @if (!construction() && e.etat !== 'impossible') {
          <button type="button" class="lien" data-test="revenir-estimation" (click)="notaireRemplace.set(false)">Revenir à l’estimation</button>
        }
      } @else {
        <div class="info" role="status" data-test="estimation">
          @if (e.etat === 'estimee') {
            Frais de notaire estimés : <strong>{{ euros(e.total) }}</strong>. Seul votre notaire peut vous donner le montant exact.
          } @else if (e.etat === 'calcul') { Estimation des frais de notaire en cours… } @else { Les frais de notaire sont estimés dès que le prix est rempli. }
        </div>
        <button type="button" class="lien" data-test="saisir-notaire" (click)="notaireRemplace.set(true)">Saisir le montant de mon notaire</button>
      }
      @if (total(); as t) { <p class="info" data-test="cout-total">Coût total du projet : <strong>{{ euros(t) }}</strong></p> }
      <ng-content />
    </form>
  `,
  styles: STYLE_SIMULATEUR,
})
export class EtapeCout {
  private readonly simulateur = inject(SimulateurImmoService);
  readonly dossier = input.required<Dossier>();
  readonly refus = input<Record<string, string>>({});
  readonly enregistrer = output<{ cout: Cout }>();
  readonly erreurLocale = output<void>();

  protected readonly euros = eurosAuCentime;
  protected readonly saisies = linkedSignal<Record<Champ, string>>(() => {
    const { cout, fraisNotaireOrigine } = this.dossier();
    return {
      prix: texteMontant(cout.prix), travaux: texteMontant(cout.travaux || null), fraisAgence: texteMontant(cout.fraisAgence || null),
      fraisNotaire: fraisNotaireOrigine === 'SAISIS' ? texteMontant(cout.fraisNotaire) : '',
    };
  });
  protected readonly notaireRemplace = linkedSignal(() => this.dossier().fraisNotaireOrigine === 'SAISIS');
  protected readonly proprietaireRecent = linkedSignal(() => this.dossier().cout.proprietaireRecent);
  protected readonly erreurs = linkedSignal(() => this.refus());
  protected readonly construction = computed(() => this.dossier().bien.natureBien === 'CONSTRUCTION');
  protected readonly premierAchatPossible = computed(() => this.dossier().bien.natureBien === 'ANCIEN' && this.dossier().bien.usage === 'RESIDENCE_PRINCIPALE');

  private readonly achat = computed<AchatImmo | null>(() => {
    const { natureBien, usage, departement } = this.dossier().bien;
    const prix = montantSaisi(this.saisies().prix);
    if (!natureBien || natureBien === 'CONSTRUCTION' || !prix) {
      return null;
    }
    return { typeBien: natureBien === 'SUR_PLAN' ? 'NEUF' : natureBien, usage, prix, departement, proprietaireRecent: this.proprietaireRecent() };
  }, { equal: (a, b) => JSON.stringify(a) === JSON.stringify(b) });

  protected readonly estimation = toSignal(toObservable(this.achat).pipe(switchMap((a) => (a ? this.estimer(a) : of<Estimation>({ etat: 'vide' })))), {
    initialValue: { etat: 'vide' } as Estimation,
  });
  protected readonly notaireSaisi = computed(() => this.construction() || this.notaireRemplace() || this.estimation().etat === 'impossible');
  protected readonly total = computed(() => {
    const [prix, travaux, agence, saisi] = MONTANTS.map((c) => montantSaisi(this.saisies()[c]));
    const e = this.estimation();
    const notaire = this.notaireSaisi() ? saisi : e.etat === 'estimee' ? e.total : null;
    return prix && notaire !== null ? prix + (travaux ?? 0) + (agence ?? 0) + notaire || null : null;
  });
  readonly modifiee = saisieModifiee(() => this.dossier(), () => [this.saisies(), this.notaireRemplace(), this.proprietaireRecent()]);

  protected saisir(champ: Champ, valeur: string): void {
    this.saisies.update((s) => ({ ...s, [champ]: valeur }));
  }

  protected valider(event: Event): void {
    event.preventDefault();
    const [prix, travaux, fraisAgence, notaire] = MONTANTS.map((c) => montantSaisi(this.saisies()[c]));
    const fraisNotaire = this.notaireSaisi() ? notaire : null;
    const erreurs: Record<string, string> = {};
    for (const [champ, valeur] of Object.entries({ prix, travaux, fraisAgence, fraisNotaire })) {
      if (Number.isNaN(valeur)) {
        erreurs[champ] = MONTANT_INVALIDE;
      }
    }
    if (this.notaireRemplace() && !this.construction() && notaire === null) {
      erreurs['fraisNotaire'] = NOTAIRE_A_SAISIR;
    }
    this.erreurs.set(erreurs);
    if (Object.keys(erreurs).length) {
      this.erreurLocale.emit();
    } else {
      this.enregistrer.emit({ cout: { prix, travaux, fraisAgence, fraisNotaire, proprietaireRecent: this.premierAchatPossible() ? this.proprietaireRecent() : null } });
    }
  }

  private estimer(achat: AchatImmo): Observable<Estimation> {
    return concat(of<Estimation>({ etat: 'calcul' }), timer(ATTENTE_MS).pipe(
      switchMap(() => this.simulateur.estimerFraisNotaire(achat)),
      map((f): Estimation => ({ etat: 'estimee', total: f.total })),
      catchError((r: HttpErrorResponse) => of<Estimation>(r.status === 400 ? { etat: 'vide' } : { etat: 'impossible', message: r.error?.message ?? ESTIMATION_IMPOSSIBLE })),
    ));
  }
}
