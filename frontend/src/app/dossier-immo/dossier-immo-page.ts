import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, ElementRef, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { dateLongue, eurosAuCentime } from '../livret-a/parametres';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { USAGES } from '../simulateur-immo/simulateur-immo-page';
import { AVANCEMENTS, AccueilDossiers, CleEtape, DPES, Dossier, DossierImmoService, ETAPES, NATURES_BIEN, ORIGINES_APPORT, libelle, texteMontant } from './dossier-immo';
import { EtapeCout } from './etape-cout';
import { EtapeFinancement } from './etape-financement';
import { EtapeProjet } from './etape-projet';

const IMPOSSIBLE = 'Votre demande n’a pas pu aboutir. Réessayez dans un instant.';

// CU-600 : /dossier-pret-immobilier, dans l'espace de la cliente. Un seul dossier : il s'ouvre à l'étape où elle s'était
// arrêtée ; plusieurs : elle choisit dans la liste. Le numéro du dossier n'est pas dans l'adresse de la page.
@Component({
  selector: 'app-dossier-immo-page',
  imports: [EtapeCout, EtapeFinancement, EtapeProjet, NgTemplateOutlet],
  templateUrl: './dossier-immo-page.html',
  styles: STYLE_SIMULATEUR + `
    .actions { display: flex; flex-wrap: wrap; gap: 12px; margin-top: 8px; }
    .btn { max-width: 100%; }
    h2 { margin-top: 0; } h2:focus { outline: none; } h3 { margin: 18px 0 6px; } .carte > p { margin: 0 0 10px; }
    @media (max-width: 420px) { dl { grid-template-columns: minmax(0, 1fr); gap: 2px; } dd { margin-bottom: 8px; } }
    .lien { font: inherit; font-weight: 700; }
    .dossiers { list-style: none; margin: 0; padding: 0; display: grid; gap: 12px; }
    .dossiers li { display: flex; flex-wrap: wrap; gap: 8px 16px; justify-content: space-between; align-items: center; border: 1px solid #e5eaf3; border-radius: 12px; padding: 12px 14px; }
    .dossiers li > div { min-width: 0; overflow-wrap: anywhere; }
  `,
})
export class DossierImmoPage {
  private readonly service = inject(DossierImmoService);
  private readonly hote = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly etapes = ETAPES;
  protected readonly avancements = AVANCEMENTS;
  protected readonly natures = NATURES_BIEN;
  protected readonly usages = USAGES;
  protected readonly dpes = DPES;
  protected readonly libelle = libelle;
  protected readonly euros = eurosAuCentime;
  protected readonly texte = texteMontant;
  protected readonly montant = (n: number | null) => (n === null ? 'Non renseigné' : eurosAuCentime(n));
  protected readonly jour = (date: string) => dateLongue(date.slice(0, 10));

  protected readonly chargement = signal(true);
  protected readonly envoi = signal(false);
  protected readonly accueil = signal<AccueilDossiers | null>(null);
  protected readonly dossier = signal<Dossier | null>(null);
  protected readonly etape = signal<CleEtape>('PROJET');
  protected readonly refus = signal<Record<string, string>>({});
  protected readonly message = signal('');
  /** Une version plus récente existe : rien n'est enregistré tant qu'elle n'est pas affichée. */
  protected readonly conflit = signal(false);
  protected readonly autreProjet = signal(false);
  protected readonly suppression = signal(false);
  protected readonly supprime = signal(false);

  protected readonly numero = computed(() => ETAPES.findIndex((e) => e.cle === this.etape()) + 1);
  protected readonly formulaireOuvert = computed(() => !this.dossier()?.compteRequis && this.etape() !== 'RECAPITULATIF');

  constructor() {
    this.charger(true);
  }

  /** ouvrirSeul : un seul dossier en cours s'ouvre directement. */
  protected charger(ouvrirSeul: boolean): void {
    this.reinitialiser();
    this.dossier.set(null);
    this.autreProjet.set(false);
    this.chargement.set(true);
    this.service.accueil().subscribe({
      next: (a) => {
        this.accueil.set(a);
        if (ouvrirSeul && a.dossiers.length === 1) {
          this.ouvrir(a.dossiers[0].id);
        } else {
          this.chargement.set(false);
          if (!ouvrirSeul) {
            this.viser('[data-test="titre-etape"]');
          }
        }
      },
      error: (r: HttpErrorResponse) => this.echec(r),
    });
  }

  protected ouvrir(id: number): void {
    this.reinitialiser();
    this.service.lire(id).subscribe({ next: (d) => this.afficher(d), error: (r: HttpErrorResponse) => this.echec(r) });
  }

  protected commencer(depuisSimulation: boolean): void {
    this.reinitialiser();
    this.envoi.set(true);
    this.service.commencer(depuisSimulation, this.autreProjet()).subscribe({ next: (d) => this.afficher(d), error: (r: HttpErrorResponse) => this.echec(r) });
  }

  protected confirmerAutreProjet(): void {
    this.autreProjet.set(true);
    this.viser('[data-test="titre-etape"]');
  }

  protected aller(etape: CleEtape): void {
    this.reinitialiser();
    this.etape.set(etape);
    this.viser('[data-test="titre-etape"]');
  }

  protected enregistrer(etape: 'projet' | 'cout' | 'financement', saisie: object): void {
    const d = this.dossier()!;
    if (this.envoi()) {
      return;
    }
    this.reinitialiser();
    this.envoi.set(true);
    this.service.enregistrer(d.id, etape, { version: d.version, ...saisie }).subscribe({ next: (n) => this.afficher(n), error: (r: HttpErrorResponse) => this.echec(r) });
  }

  protected demanderSuppression(): void {
    this.suppression.set(true);
    this.viser('[data-test="garder"]');
  }

  protected annulerSuppression(): void {
    this.suppression.set(false);
    this.viser('[data-test="supprimer"]');
  }

  protected supprimer(id: number): void {
    this.envoi.set(true);
    this.service.supprimer(id).subscribe({
      next: () => {
        this.charger(false);
        this.supprime.set(true);
      },
      error: (r: HttpErrorResponse) => this.echec(r),
    });
  }

  protected faite(d: Dossier, cle: CleEtape): boolean {
    return cle !== 'RECAPITULATIF' && !d.aCompleter.includes(cle);
  }

  /** Une étape s'ouvre quand toutes les précédentes sont remplies. */
  protected accessible(d: Dossier, cle: CleEtape): boolean {
    return ETAPES.slice(0, ETAPES.findIndex((e) => e.cle === cle)).every((e) => this.faite(d, e.cle));
  }

  protected nomsACompleter(d: Dossier): string {
    return ETAPES.filter((e) => d.aCompleter.includes(e.cle)).map((e) => `« ${e.libelle} »`).join(', ');
  }

  protected listeOrigines(d: Dossier): string {
    return ORIGINES_APPORT.filter((o) => d.origines.includes(o.code)).map((o) => o.libelle.toLowerCase()).join(', ');
  }

  protected departement(code: string): string {
    return `${code} ${this.accueil()?.departements.find((d) => d.code === code)?.nom ?? ''}`.trim();
  }

  protected viserErreur(): void {
    this.viser('[aria-invalid="true"]');
  }

  private afficher(d: Dossier): void {
    this.reinitialiser();
    this.chargement.set(false);
    this.dossier.set(d);
    this.etape.set(d.etape);
    this.viser('[data-test="titre-etape"]');
  }

  private echec(r: HttpErrorResponse): void {
    this.envoi.set(false);
    this.chargement.set(false);
    this.suppression.set(false);
    const champs = r.error?.champs ?? {};
    this.refus.set(champs);
    if (Object.keys(champs).length) {
      this.viserErreur();
      return;
    }
    this.conflit.set(r.status === 412);
    this.message.set(r.error?.message ?? IMPOSSIBLE);
  }

  private reinitialiser(): void {
    this.envoi.set(false);
    this.refus.set({});
    this.message.set('');
    this.conflit.set(false);
    this.suppression.set(false);
    this.supprime.set(false);
  }

  private viser(selecteur: string): void {
    afterNextRender(() => this.hote.nativeElement.querySelector<HTMLElement>(selecteur)?.focus(), { injector: this.injector });
  }
}
