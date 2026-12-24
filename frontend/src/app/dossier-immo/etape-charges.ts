import { Component, ElementRef, Injector, afterNextRender, computed, inject, input, linkedSignal, output } from '@angular/core';
import { dateLongue, eurosAuCentime } from '../livret-a/parametres';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { ChampChoix, ChampJour, ChampSaisie, DATE_INVALIDE, dateSaisie, illisibles, montantSaisi, saisieModifiee, texteDate } from './champs';
import { texteMontant } from './dossier-immo';
import { Situation, TYPES_CREDIT } from './situation';

interface LigneCredit {
  id: number | null;
  type: string;
  mensualite: string;
  capitalRestant: string;
  dateFin: string;
  banque: string;
  solde: string;
}
const VIDE: LigneCredit = { id: null, type: '', mensualite: '', capitalRestant: '', dateFin: '', banque: '', solde: '' };

// CU-602, étape 5 : crédits un par un, loyer et pension versée. Les crédits signés chez nous s'affichent sans saisie.
@Component({
  selector: 'app-etape-charges',
  imports: [ChampChoix, ChampJour, ChampSaisie, ErreurChamp],
  template: `
    <form (submit)="valider($event)" novalidate data-test="formulaire">
      @if (charges().declaration.aVerifier) {
        <p class="alerte" data-test="a-verifier">Vous avez rempli cette partie le {{ jour(charges().declaration.le!) }}, il y a plus de 12 mois. Vérifiez vos réponses avant de les enregistrer.</p>
      } @else if (charges().declaration.le) {
        <p class="info" data-test="reprise">Réponses reprises de votre déclaration du {{ jour(charges().declaration.le!) }}. Elles sont communes à tous vos dossiers.</p>
      }
      <h3>Mes crédits en cours</h3>
      @if (situation().messageCredits) { <p class="alerte" data-test="message-credits">{{ situation().messageCredits }}</p> }
      @if (situation().creditsBanque.length) {
        <div class="info" data-test="credits-banque">
          <p>Vos crédits signés chez nous sont déjà comptés. Ne les ajoutez pas une deuxième fois.</p>
          <ul>
            @for (c of situation().creditsBanque; track c.reference) {
              <li>Crédit n° {{ c.reference }}, {{ euros(c.montant) }}{{ c.mensualite === null ? '' : ' : ' + euros(c.mensualite) + ' par mois' }}</li>
            }
          </ul>
        </div>
      }
      <label class="choix"><input type="checkbox" id="credits" data-test="aucun-credit" [checked]="aucun()" (change)="basculerAucun()" [attr.aria-invalid]="!!erreurs()['credits']" [attr.aria-describedby]="erreurs()['credits'] ? id('credits') : null" /> Je n’ai aucun {{ situation().creditsBanque.length ? 'autre ' : '' }}crédit</label>
      <app-erreur-champ pour="credits" [message]="erreurs()['credits']" />
      @if (!aucun()) {
        @for (c of credits(); track $index; let i = $index) {
          <fieldset [attr.data-test]="'credit-' + i">
            <legend>Crédit {{ i + 1 }}</legend>
            <app-champ-choix [cle]="'credits-' + i + '-type'" libelle="Type de crédit" [options]="types" [valeur]="c.type" [erreur]="erreurs()['credits-' + i + '-type']" (changement)="changer(i, 'type', $event)" />
            <app-champ-saisie [cle]="'credits-' + i + '-mensualite'" libelle="Mensualité, assurance comprise (€)" [valeur]="c.mensualite" [erreur]="erreurs()['credits-' + i + '-mensualite']" (changement)="changer(i, 'mensualite', $event)" />
            <app-champ-saisie [cle]="'credits-' + i + '-capitalRestant'" libelle="Capital restant dû (€)" aide="La somme qu’il vous reste à rembourser, sans les intérêts." [valeur]="c.capitalRestant" [erreur]="erreurs()['credits-' + i + '-capitalRestant']" (changement)="changer(i, 'capitalRestant', $event)" />
            <app-champ-jour [cle]="'credits-' + i + '-dateFin'" libelle="Date de fin" nom="date de fin du crédit" [valeur]="c.dateFin" [erreur]="erreurs()['credits-' + i + '-dateFin']" [anneeMin]="situation().annee" [anneeMax]="situation().annee + 35" (changement)="changer(i, 'dateFin', $event)" />
            @if (finitAvant(c)) { <p class="info" role="status" [attr.data-test]="'finit-avant-' + i">Se termine avant votre prêt : premier remboursement estimé le {{ jour(situation().premierRemboursement) }}. Ce crédit reste compté.</p> }
            <app-champ-saisie [cle]="'credits-' + i + '-banque'" mode="text" libelle="Banque, facultatif" [valeur]="c.banque" [erreur]="erreurs()['credits-' + i + '-banque']" (changement)="changer(i, 'banque', $event)" />
            <app-champ-choix [cle]="'credits-' + i + '-solde'" libelle="Ce crédit sera soldé avec ce projet" [options]="ouiNon" [valeur]="c.solde" [erreur]="erreurs()['credits-' + i + '-solde']" (changement)="changer(i, 'solde', $event)" />
            <p class="aide">Soldé : remboursé en entier avec ce projet. Il n’est alors plus compté pour ce dossier.</p>
            <button type="button" class="lien" [attr.data-test]="'retirer-credit-' + i" (click)="retirer(i)">Retirer ce crédit de ma situation</button>
          </fieldset>
        }
        <button type="button" class="btn o" data-test="ajouter-credit" (click)="ajouter()">Ajouter un crédit</button>
      }
      <h3>Mon logement et ma pension versée</h3>
      <app-champ-saisie cle="loyerActuel" libelle="Loyer que vous payez, par mois (€), facultatif" [aide]="charges().loyerCompte ? 'Ce projet n’est pas votre résidence principale : vous continuerez à payer ce loyer, il est donc compté.' : 'Vous achetez votre résidence principale : ce loyer s’arrêtera, il n’est donc pas compté.'" [valeur]="loyer()" [erreur]="erreurs()['loyerActuel']" (changement)="loyer.set($event)" />
      <app-champ-saisie cle="pensionVersee" libelle="Pension que vous versez, par mois (€), facultatif" aide="Elle est déduite de vos revenus." [valeur]="pension()" [erreur]="erreurs()['pensionVersee']" (changement)="pension.set($event)" />
      <ng-content />
    </form>
  `,
  styles: STYLE_SIMULATEUR + '.btn { justify-self: start; } .lien { text-align: left; } h3 { margin: 10px 0 0; } p { margin: 0; }',
})
export class EtapeCharges {
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  readonly situation = input.required<Situation>();
  readonly refus = input<Record<string, string>>({});
  readonly enregistrer = output<object>();
  readonly erreurLocale = output<void>();

  protected readonly jour = (date: string) => dateLongue(date.slice(0, 10));
  protected readonly erreurs = linkedSignal(() => this.refus());
  protected readonly charges = computed(() => this.situation().charges);
  protected readonly types = TYPES_CREDIT;
  protected readonly ouiNon = [{ code: 'oui', libelle: 'Oui' }, { code: 'non', libelle: 'Non' }];
  protected readonly euros = eurosAuCentime;
  protected readonly id = idErreur;
  protected readonly aucun = linkedSignal(() => this.charges().aucunCredit === true);
  protected readonly credits = linkedSignal<LigneCredit[]>(() => this.charges().credits.map((c) => ({
    id: c.id, type: c.type, mensualite: texteMontant(c.mensualite), capitalRestant: texteMontant(c.capitalRestant), dateFin: texteDate(c.dateFin),
    banque: c.banque ?? '', solde: c.solde === null ? '' : c.solde ? 'oui' : 'non',
  })));
  protected readonly loyer = linkedSignal(() => texteMontant(this.charges().loyerActuel));
  protected readonly pension = linkedSignal(() => texteMontant(this.charges().pensionVersee));
  readonly modifiee = saisieModifiee(() => this.situation(), () => [this.aucun(), this.credits(), this.loyer(), this.pension()]);

  protected finitAvant(c: LigneCredit): boolean {
    const fin = dateSaisie(c.dateFin);
    return !!fin && fin < this.situation().premierRemboursement;
  }

  protected changer(i: number, champ: keyof LigneCredit, valeur: string): void {
    this.credits.update((l) => l.map((c, n) => (n === i ? { ...c, [champ]: valeur } : c)));
  }

  protected basculerAucun(): void {
    this.aucun.update((a) => !a);
    this.erreurs.set({});
  }

  protected ajouter(): void {
    this.credits.update((l) => [...l, VIDE]);
    this.viser(`credits-${this.credits().length - 1}-type`);
  }

  protected retirer(i: number): void {
    this.credits.update((l) => l.filter((_, n) => n !== i));
    this.viser('ajouter-credit');
  }

  protected valider(event: Event): void {
    event.preventDefault();
    const credits = (this.aucun() ? [] : this.credits()).map((c) => ({
      id: c.id, type: c.type || null, mensualite: montantSaisi(c.mensualite), capitalRestant: montantSaisi(c.capitalRestant),
      dateFin: dateSaisie(c.dateFin), banque: c.banque.trim() || null, solde: c.solde ? c.solde === 'oui' : null,
    }));
    const [loyerActuel, pensionVersee] = [montantSaisi(this.loyer()), montantSaisi(this.pension())];
    const erreurs = illisibles({
      ...Object.fromEntries(credits.flatMap((c, i) => [[`credits-${i}-mensualite`, c.mensualite], [`credits-${i}-capitalRestant`, c.capitalRestant]])),
      loyerActuel, pensionVersee,
    });
    credits.forEach((c, i) => {
      if (c.dateFin === '') {
        erreurs[`credits-${i}-dateFin`] = DATE_INVALIDE;
      }
    });
    this.envoyer(erreurs, () => ({ aucunCredit: this.aucun(), credits, loyerActuel, pensionVersee }));
  }

  private envoyer(erreurs: Record<string, string>, saisie: () => object): void {
    this.erreurs.set(erreurs);
    if (Object.keys(erreurs).length) {
      this.erreurLocale.emit();
    } else {
      this.enregistrer.emit(saisie());
    }
  }

  /** Une ligne ajoutée ou retirée : les erreurs, rangées par numéro de ligne, ne correspondent plus. */
  private viser(id: string): void {
    this.erreurs.set({});
    afterNextRender(() => this.hote.nativeElement.querySelector<HTMLElement>(`[data-test="${id}"]`)?.focus(), { injector: this.injector });
  }
}
