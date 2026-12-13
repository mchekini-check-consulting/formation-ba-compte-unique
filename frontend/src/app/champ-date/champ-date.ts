import { Component, ElementRef, Injector, afterNextRender, computed, inject, input, output, signal } from '@angular/core';
import { lireDate } from '../identification/regles';
import { ecrireDate, formaterDate, memeJour, plusJours, plusMois, positionCurseur, semainesDuMois } from './saisie-date';

export const MOIS = [
  'janvier', 'février', 'mars', 'avril', 'mai', 'juin',
  'juillet', 'août', 'septembre', 'octobre', 'novembre', 'décembre',
];
const JOURS = [
  { court: 'L', long: 'lundi' },
  { court: 'M', long: 'mardi' },
  { court: 'M', long: 'mercredi' },
  { court: 'J', long: 'jeudi' },
  { court: 'V', long: 'vendredi' },
  { court: 'S', long: 'samedi' },
  { court: 'D', long: 'dimanche' },
];

/** Déplacements au clavier dans la grille des jours (RGAA : flèches, pages, début et fin de semaine). */
const DEPLACEMENTS: Record<string, (d: Date) => Date> = {
  ArrowLeft: (d) => plusJours(d, -1),
  ArrowRight: (d) => plusJours(d, 1),
  ArrowUp: (d) => plusJours(d, -7),
  ArrowDown: (d) => plusJours(d, 7),
  PageUp: (d) => plusMois(d, -1),
  PageDown: (d) => plusMois(d, 1),
  Home: (d) => plusJours(d, -((d.getDay() + 6) % 7)),
  End: (d) => plusJours(d, 6 - ((d.getDay() + 6) % 7)),
};

// Champ de date JJ/MM/AAAA (PO, 13/12/2026) : saisie au clavier guidée (chiffres seuls, « / » automatiques) et
// calendrier. Le calendrier grise les dates refusées par la règle de l'écran (selectionnable) ; les listes
// déroulantes choisissent directement le mois et l'année. Accessible : flèches, Page précédente/suivante, Début/Fin,
// Entrée pour choisir, Échap pour fermer ; chaque jour porte sa date complète pour les lecteurs d'écran.
// Le contrôle et le message d'erreur restent ceux de l'écran (la date peut aussi être tapée).
@Component({
  selector: 'app-champ-date',
  templateUrl: './champ-date.html',
  host: { class: 'champ-date', '(document:click)': 'clicAilleurs($event)' },
})
export class ChampDate {
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** id du champ de saisie (le libellé de l'écran pointe dessus). */
  readonly idChamp = input.required<string>();
  /** Nom de la date, lu par les lecteurs d'écran (ex. « date de naissance »). */
  readonly libelle = input.required<string>();
  readonly valeur = input('');
  readonly invalide = input(false);
  readonly decritPar = input<string | null>(null);
  /** Règle de l'écran : les autres dates sont grisées et ne peuvent pas être choisies. */
  readonly selectionnable = input<(date: Date) => boolean>(() => true);
  readonly anneeMin = input.required<number>();
  readonly anneeMax = input.required<number>();
  /** Mois montré à l'ouverture quand le champ est vide ou incomplet. */
  readonly moisParDefaut = input<Date>(new Date());
  readonly changement = output<string>();

  protected readonly mois = MOIS;
  protected readonly jours = JOURS;
  protected readonly ouvert = signal(false);
  /** Jour qui a le focus du clavier ; le mois affiché est le sien. */
  protected readonly focus = signal(new Date());
  protected readonly semaines = computed(() => semainesDuMois(this.focus().getFullYear(), this.focus().getMonth()));
  protected readonly annees = computed(() =>
    Array.from({ length: this.anneeMax() - this.anneeMin() + 1 }, (_, i) => this.anneeMin() + i),
  );
  protected readonly titre = computed(() => `${MOIS[this.focus().getMonth()]} ${this.focus().getFullYear()}`);
  protected readonly idCalendrier = computed(() => `${this.idChamp()}-calendrier`);
  protected readonly aujourdhui = new Date();
  protected readonly memeJour = memeJour;
  protected readonly cle = ecrireDate;

  protected saisir(event: Event): void {
    const champ = event.target as HTMLInputElement;
    const effacement = (event as InputEvent).inputType?.startsWith('delete') ?? false;
    const brut = champ.value;
    const texte = formaterDate(brut, effacement);
    const curseur = positionCurseur(brut, champ.selectionStart ?? brut.length, texte, effacement);
    champ.value = texte;
    champ.setSelectionRange(curseur, curseur);
    this.changement.emit(texte);
  }

  protected basculer(): void {
    if (this.ouvert()) {
      this.fermer();
      return;
    }
    this.focus.set(this.borner(lireDate(this.valeur()) ?? this.moisParDefaut()));
    this.ouvert.set(true);
    this.focaliserJour();
  }

  protected choisir(date: Date): void {
    if (!this.selectionnable()(date)) {
      return;
    }
    this.changement.emit(ecrireDate(date));
    this.fermer();
    this.hote.nativeElement.querySelector<HTMLInputElement>('input')?.focus();
  }

  protected clavier(event: KeyboardEvent): void {
    const deplacement = DEPLACEMENTS[event.key];
    if (deplacement) {
      event.preventDefault();
      this.focus.set(this.borner(deplacement(this.focus())));
      this.focaliserJour();
    } else if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      this.choisir(this.focus());
    }
  }

  /** Échap ferme le calendrier, où que soit le focus, et le rend au bouton du calendrier. */
  protected echap(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      this.fermer();
      this.hote.nativeElement.querySelector<HTMLButtonElement>('.bouton-calendrier')?.focus();
    }
  }

  protected decaler(mois: number): void {
    this.focus.set(this.borner(plusMois(this.focus(), mois)));
  }

  protected changerMois(event: Event): void {
    const mois = Number((event.target as HTMLSelectElement).value);
    this.decaler(mois - this.focus().getMonth());
  }

  protected changerAnnee(event: Event): void {
    const annee = Number((event.target as HTMLSelectElement).value);
    this.decaler((annee - this.focus().getFullYear()) * 12);
  }

  protected libelleJour(date: Date): string {
    const texte = date.toLocaleDateString('fr-FR', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' });
    return this.selectionnable()(date) ? texte : `${texte}, non disponible`;
  }

  protected choisie(date: Date): boolean {
    const valeur = lireDate(this.valeur());
    return !!valeur && memeJour(valeur, date);
  }

  protected clicAilleurs(event: MouseEvent): void {
    if (this.ouvert() && !this.hote.nativeElement.contains(event.target as Node)) {
      this.fermer();
    }
  }

  protected fermer(): void {
    this.ouvert.set(false);
  }

  private borner(date: Date): Date {
    const min = new Date(this.anneeMin(), 0, 1);
    const max = new Date(this.anneeMax(), 11, 31);
    if (date < min) {
      return min;
    }
    return date > max ? max : date;
  }

  private focaliserJour(): void {
    const cle = ecrireDate(this.focus());
    afterNextRender(
      () => this.hote.nativeElement.querySelector<HTMLButtonElement>(`[data-jour="${cle}"]`)?.focus(),
      { injector: this.injector },
    );
  }
}
