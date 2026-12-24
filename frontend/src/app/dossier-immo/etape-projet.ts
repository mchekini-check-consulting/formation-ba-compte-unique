import { Component, computed, input, linkedSignal, output } from '@angular/core';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { USAGES } from '../simulateur-immo/simulateur-immo-page';
import { Departement } from '../simulateur-immo/simulateur-immo';
import { ChampChoix, ChampJour, ChampSaisie, DATE_INVALIDE, MONTANT_INVALIDE, dateSaisie, montantSaisi, saisieModifiee, texteDate } from './champs';
import { AVANCEMENTS, Bien, DPES, Dossier, NATURES_BIEN, texteMontant } from './dossier-immo';

const SURFACE_INVALIDE = 'Indiquez une surface en m², par exemple 72 ou 72,5';

// CU-600, étape 1 : avancement, bien et usage. Les champs affichés suivent les réponses.
@Component({
  selector: 'app-etape-projet',
  imports: [ChampChoix, ChampJour, ChampSaisie],
  template: `
    <form (submit)="valider($event)" novalidate data-test="formulaire">
      <app-champ-choix cle="avancement" libelle="Où en êtes-vous ?" [options]="avancements" [valeur]="bien().avancement" [erreur]="erreurs()['avancement']" (changement)="changer('avancement', $event)" />
      @if (bien().avancement === 'SIGNE') {
        <app-champ-jour cle="dateLimite" libelle="Date limite pour obtenir votre prêt" nom="date limite pour obtenir votre prêt" aide="Elle est écrite dans votre promesse de vente ou votre contrat de réservation."
          [valeur]="dateLimite()" [erreur]="erreurs()['dateLimite']" [anneeMin]="annee()" [anneeMax]="annee() + 3" (changement)="dateLimite.set($event)" />
      }
      <app-champ-choix cle="natureBien" libelle="Type de bien" [options]="natures" [valeur]="bien().natureBien" [erreur]="erreurs()['natureBien']" (changement)="changer('natureBien', $event)" />
      <app-champ-choix cle="usage" libelle="Ce logement sera" [options]="usages" [valeur]="bien().usage" [erreur]="erreurs()['usage']" (changement)="changer('usage', $event)" />
      @if (bien().usage === 'LOCATION') {
        <app-champ-saisie cle="loyerPrevu" libelle="Loyer mensuel prévu (€)" aide="Ce loyer est enregistré, mais il n’est pas compté dans votre taux d’effort." [valeur]="loyerPrevu()" [erreur]="erreurs()['loyerPrevu']" (changement)="loyerPrevu.set($event)" />
      }
      @if (bien().natureBien === 'ANCIEN') {
        <app-champ-choix cle="departement" libelle="Département du bien" [options]="listeDepartements()" [valeur]="bien().departement" [erreur]="erreurs()['departement']" (changement)="changer('departement', $event)" />
      }
      <app-champ-saisie cle="commune" mode="text" [libelle]="'Commune ou adresse du bien' + facultatif()" [valeur]="bien().commune ?? ''" [erreur]="erreurs()['commune']" (changement)="changer('commune', $event)" />
      <app-champ-saisie cle="surface" [libelle]="'Surface (m²)' + facultatif()" [valeur]="surface()" [erreur]="erreurs()['surface']" (changement)="surface.set($event)" />
      @if (bien().natureBien === 'ANCIEN') {
        <app-champ-choix cle="dpe" libelle="Classe énergie du DPE (diagnostic de performance énergétique), facultatif" [options]="dpes" [valeur]="bien().dpe" (changement)="changer('dpe', $event)" />
      }
      <ng-content />
    </form>
  `,
  styles: STYLE_SIMULATEUR,
})
export class EtapeProjet {
  readonly dossier = input.required<Dossier>();
  readonly departements = input.required<Departement[]>();
  /** Erreurs du serveur, par champ. */
  readonly refus = input<Record<string, string>>({});
  readonly enregistrer = output<{ bien: Bien }>();
  readonly erreurLocale = output<void>();

  protected readonly avancements = AVANCEMENTS;
  protected readonly natures = NATURES_BIEN;
  protected readonly usages = USAGES;
  protected readonly dpes = DPES;
  protected readonly bien = linkedSignal(() => this.dossier().bien);
  protected readonly surface = linkedSignal(() => texteMontant(this.dossier().bien.surface));
  protected readonly loyerPrevu = linkedSignal(() => texteMontant(this.dossier().bien.loyerPrevu));
  protected readonly dateLimite = linkedSignal(() => texteDate(this.dossier().bien.dateLimite));
  protected readonly erreurs = linkedSignal(() => this.refus());
  /** Année de la dernière modification : suit la date de l'application, pas celle du poste. */
  protected readonly annee = computed(() => Number(this.dossier().modifieLe.slice(0, 4)));
  protected readonly listeDepartements = computed(() => this.departements().map((d) => ({ code: d.code, libelle: `${d.code} ${d.nom}` })));
  protected readonly facultatif = computed(() => (this.bien().avancement === 'JE_CHERCHE' ? ', facultatif' : ''));
  readonly modifiee = saisieModifiee(() => this.dossier(), () => [this.bien(), this.surface(), this.loyerPrevu(), this.dateLimite()]);

  protected changer(champ: keyof Bien, valeur: string): void {
    this.bien.update((b) => ({ ...b, [champ]: valeur || null }));
  }

  protected valider(event: Event): void {
    event.preventDefault();
    const b = this.bien();
    const surface = montantSaisi(this.surface());
    const loyerPrevu = b.usage === 'LOCATION' ? montantSaisi(this.loyerPrevu()) : null;
    const dateLimite = b.avancement === 'SIGNE' ? dateSaisie(this.dateLimite()) : null;
    const erreurs: Record<string, string> = {};
    if (Number.isNaN(surface)) {
      erreurs['surface'] = SURFACE_INVALIDE;
    }
    if (Number.isNaN(loyerPrevu)) {
      erreurs['loyerPrevu'] = MONTANT_INVALIDE;
    }
    if (dateLimite === '') {
      erreurs['dateLimite'] = DATE_INVALIDE;
    }
    this.erreurs.set(erreurs);
    if (Object.keys(erreurs).length) {
      this.erreurLocale.emit();
    } else {
      this.enregistrer.emit({ bien: { ...b, surface, loyerPrevu, dateLimite } });
    }
  }
}
