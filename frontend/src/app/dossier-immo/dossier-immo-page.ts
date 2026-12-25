import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, ElementRef, Injector, Signal, afterNextRender, computed, effect, inject, signal, viewChild } from '@angular/core';
import { dateLongue, eurosAuCentime, pourcentage } from '../livret-a/parametres';
import { ErreurChamp, idErreur } from '../pedagogie/erreur-champ';
import { SaisiesEnCours } from '../session/saisies-en-cours';
import { STYLE_SIMULATEUR } from '../simulateurs/style-simulateur';
import { USAGES } from '../simulateur-immo/simulateur-immo-page';
import { AVANCEMENTS, AccueilDossiers, CleEtape, DPES, Dossier, DossierImmoService, ETAPES, EtapeProjetImmo, NATURES_BIEN, ORIGINES_APPORT, libelle, texteMontant } from './dossier-immo';
import { Documents } from './documents';
import { siEstimation } from './assurance';
import { EtapeAssurance } from './etape-assurance';
import { EtapeCharges } from './etape-charges';
import { EtapeCout } from './etape-cout';
import { EtapeDocuments } from './etape-documents';
import { EtapeEpargne } from './etape-epargne';
import { EtapeFinancement } from './etape-financement';
import { EtapePlan } from './etape-plan';
import { EtapeProjet } from './etape-projet';
import { EtapeRevenus } from './etape-revenus';
import { RecapSituation } from './recap-situation';
import { PartieSituation, Situation } from './situation';

const SANS_SITUATION: CleEtape[] = ['PROJET', 'COUT', 'FINANCEMENT', 'DOCUMENTS', 'PLAN', 'ASSURANCE'];
/** Après la confirmation : jamais marquées comme faites. */
const APRES_CONFIRMATION: CleEtape[] = ['DOCUMENTS', 'PLAN', 'ASSURANCE'];
const IMPOSSIBLE = 'Votre demande n’a pas pu aboutir. Réessayez dans un instant.';

// CU-600 et CU-602 : /dossier-pret-immobilier, dans l'espace de la cliente. Un seul dossier : il s'ouvre à l'étape où elle s'était
// arrêtée ; plusieurs : elle choisit dans la liste. Le numéro du dossier n'est pas dans l'adresse de la page.
@Component({
  selector: 'app-dossier-immo-page',
  imports: [ErreurChamp, EtapeAssurance, EtapeCharges, EtapeCout, EtapeDocuments, EtapeEpargne, EtapeFinancement, EtapePlan, EtapeProjet, EtapeRevenus, NgTemplateOutlet, RecapSituation],
  templateUrl: './dossier-immo-page.html',
  host: { '(document:keydown.escape)': 'repondreSortie(false)', '(window:beforeunload)': 'avantDeFermer($event)' },
  styles: STYLE_SIMULATEUR + `
    .actions { display: flex; flex-wrap: wrap; gap: 12px; margin-top: 8px; }
    .btn { max-width: 100%; }
    h2 { margin-top: 0; } h2:focus { outline: none; } h3 { margin: 18px 0 6px; } .carte > p { margin: 0 0 10px; }
    @media (max-width: 420px) { dl { grid-template-columns: minmax(0, 1fr); gap: 2px; } dd { margin-bottom: 8px; } }
    .lien { font: inherit; font-weight: 700; } .confirmation { display: grid; gap: 10px; margin-top: 16px; } .confirmation .btn { justify-self: start; }
    .fond-dialogue { position: fixed; inset: 0; z-index: 50; display: grid; place-items: center; background: rgba(11, 37, 69, .45); padding: 16px; }
    .dialogue-sortie { background: #fff; border-radius: 16px; padding: 22px; max-width: 440px; box-shadow: 0 18px 40px rgba(11, 37, 69, .25); }
    .dialogue-sortie p { margin: 0 0 16px; font-weight: 700; } .dialogue-sortie .actions { justify-content: flex-end; }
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
  protected readonly taux = pourcentage;
  protected readonly estimation = siEstimation;
  protected readonly texte = texteMontant;
  protected readonly montant = (n: number | null) => (n === null ? 'Non renseigné' : eurosAuCentime(n));
  protected readonly jour = (date: string) => dateLongue(date.slice(0, 10));

  protected readonly chargement = signal(true);
  protected readonly envoi = signal(false);
  protected readonly accueil = signal<AccueilDossiers | null>(null);
  protected readonly dossier = signal<Dossier | null>(null);
  /** CU-602 : lue à partir de l'étape des revenus ; relue quand le projet change (le taux d'effort en dépend). */
  protected readonly situation = signal<Situation | null>(null);
  /** CU-604 : documents du dossier, vides tant qu'ils ne sont pas lus. */
  protected readonly documents = signal<Documents | null>(null);
  protected readonly exact = signal(false);
  protected readonly id = idErreur;
  protected readonly etape = signal<CleEtape>('PROJET');
  protected readonly refus = signal<Record<string, string>>({});
  protected readonly message = signal('');
  /** Une version plus récente existe : rien n'est enregistré tant qu'elle n'est pas affichée. */
  protected readonly conflit = signal(false);
  protected readonly autreProjet = signal(false);
  protected readonly suppression = signal(false);
  protected readonly supprime = signal(false);

  private readonly saisies = inject(SaisiesEnCours);
  private readonly ouverte = viewChild<{ modifiee: Signal<boolean> }>('ouverte');
  /** Sortie en attente de la réponse de la cliente (« Rester » ou « Quitter sans enregistrer »). */
  protected readonly sortie = signal<((quitter: boolean) => void) | null>(null);
  private declencheur: Element | null = null;

  protected readonly numero = computed(() => ETAPES.findIndex((e) => e.cle === this.etape()) + 1);
  protected readonly formulaireOuvert = computed(() => !this.dossier()?.compteRequis && !['RECAPITULATIF', ...APRES_CONFIRMATION].includes(this.etape()));

  /** Un fichier part : la question avant de quitter n'est pas celle d'une saisie non enregistrée. */
  protected readonly envoiFichier = computed(() => this.etape() === 'DOCUMENTS' && !!this.ouverte()?.modifiee());

  constructor() {
    // Envoi terminé pendant la question : elle se ferme et la cliente reste ; l'étape place elle-même le focus.
    effect(() => {
      const repondre = this.sortie();
      if (repondre && this.etape() === 'DOCUMENTS' && !this.envoiFichier()) {
        this.sortie.set(null);
        repondre(false);
      }
    });
    this.charger(true);
  }

  /** Lien, menu ou retour du navigateur (canDeactivate). Session fermée : jamais de question, la page se ferme. */
  peutQuitter(): boolean | Promise<boolean> {
    if (this.saisies.cliente === null) {
      return true;
    }
    return new Promise((repondre) => this.avantDeQuitter(() => repondre(true), () => repondre(false)));
  }

  /** Une saisie n'est jamais perdue sans l'accord de la cliente ; sans modification, la sortie a lieu tout de suite. */
  protected avantDeQuitter(sortir: () => void, rester: () => void = () => undefined): void {
    if (!this.ouverte()?.modifiee()) {
      sortir();
      return;
    }
    this.declencheur = document.activeElement;
    this.sortie.set((quitter) => (quitter ? sortir() : rester()));
    this.viser('[data-test="rester"]');
  }

  protected repondreSortie(quitter: boolean): void {
    const repondre = this.sortie();
    if (!repondre) {
      return;
    }
    this.sortie.set(null);
    if (!quitter && this.declencheur instanceof HTMLElement) {
      this.declencheur.focus();
    }
    repondre(quitter);
  }

  /** Tab reste entre les deux boutons de la fenêtre (RGAA). */
  protected autreBouton(event: Event): void {
    event.preventDefault();
    const boutons = [...this.hote.nativeElement.querySelectorAll<HTMLElement>('.dialogue-sortie button')];
    boutons.find((b) => b !== document.activeElement)?.focus();
  }

  /** Fermeture ou rechargement de l'onglet : le navigateur affiche son propre avertissement (texte non modifiable). */
  protected avantDeFermer(event: BeforeUnloadEvent): void {
    if (this.ouverte()?.modifiee()) {
      event.preventDefault();
    }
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
    // Informations confirmées : la suite est le dépôt des documents.
    this.service.lire(id).subscribe({ next: (d) => this.afficher(d.confirmeLe ? { ...d, etape: 'DOCUMENTS' } : d), error: (r: HttpErrorResponse) => this.echec(r) });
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
    this.chargerSituation();
    this.chargerDocuments();
    this.viser('[data-test="titre-etape"]');
  }

  protected enregistrer(etape: EtapeProjetImmo, saisie: object): void {
    const d = this.dossier()!;
    if (this.envoi()) {
      return;
    }
    this.reinitialiser();
    this.envoi.set(true);
    this.service.enregistrer(d.id, etape, { version: d.version, ...saisie }).subscribe({ next: (n) => this.afficher(n), error: (r: HttpErrorResponse) => this.echec(r) });
  }

  protected declarer(partie: PartieSituation, saisie: object): void {
    const [d, s] = [this.dossier()!, this.situation()!];
    if (this.envoi()) {
      return;
    }
    this.reinitialiser();
    this.envoi.set(true);
    this.service.declarer(d.id, partie, { version: d.version, versionSituation: s.version, ...saisie }).subscribe({ next: (e) => this.afficher(e.dossier, e.situation), error: (r: HttpErrorResponse) => this.echec(r) });
  }

  protected confirmer(event: Event): void {
    event.preventDefault();
    const [d, s] = [this.dossier()!, this.situation()!];
    const exact = this.exact();
    if (this.envoi()) {
      return;
    }
    this.reinitialiser();
    this.envoi.set(true);
    this.service.confirmer(d.id, d.version, s.version, exact).subscribe({
      next: (e) => {
        this.afficher(e.dossier, e.situation);
        this.etape.set('RECAPITULATIF');
        this.viser('[data-test="confirme"]');
      },
      error: (r: HttpErrorResponse) => this.echec(r),
    });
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

  /** Un dépôt repousse la date d'effacement : seul le suivi du dossier est relu. */
  protected actualiser(id: number): void {
    this.service.lire(id).subscribe({
      next: (n) => this.dossier.update((d) => (d?.id === id ? { ...d, modifieLe: n.modifieLe, effaceLe: n.effaceLe } : d)),
      error: () => undefined,
    });
  }

  /**
   * CU-605 et CU-606 : la durée, la version, les montants et les dates suivent le plan et l'assurance. La situation est relue avec cette version, sinon une ancienne
   * réponse affichée ici pourrait écraser celle d'un autre onglet.
   */
  protected suivrePlan(d: Dossier): void {
    this.dossier.set(d);
    this.situation.set(null);
  }

  /** Confirmés au moins une fois : les documents déposés et le plan restent accessibles même si la confirmation est à refaire. */
  protected documentsOuverts(d: Dossier): boolean {
    return d.confirmeLe !== null || d.confirmationARefaire;
  }

  /** Liste pas encore lue : la question avant de supprimer cite les documents, par prudence. */
  protected avecDocuments(d: Dossier): boolean {
    const lus = this.documents();
    return this.envoiFichier() || (lus ? lus.documents.some((x) => x.fichiers.length > 0) : this.documentsOuverts(d));
  }

  /** Tout ce qui part avec le dossier est cité avant de le supprimer. */
  protected texteSuppression(d: Dossier): string {
    const effaces = ['Vos réponses sur ce projet', this.avecDocuments(d) ? 'vos documents déposés' : '', d.assurance.contratDepose ? 'votre contrat d’assurance déposé' : ''].filter(Boolean);
    return effaces.length === 1 ? `${effaces[0]} seront effacées.` : `${effaces.slice(0, -1).join(', ')} et ${effaces.at(-1)} seront effacés.`;
  }

  protected faite(d: Dossier, cle: CleEtape): boolean {
    return cle === 'RECAPITULATIF' ? d.confirmeLe !== null : !APRES_CONFIRMATION.includes(cle) && !d.aCompleter.includes(cle);
  }

  /** Une étape s'ouvre quand toutes les précédentes sont remplies. */
  protected accessible(d: Dossier, cle: CleEtape): boolean {
    if (APRES_CONFIRMATION.includes(cle)) {
      return this.documentsOuverts(d) && (cle !== 'ASSURANCE' || d.assurance.ouverte);
    }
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

  private afficher(d: Dossier, situation: Situation | null = null): void {
    this.reinitialiser();
    this.chargement.set(false);
    this.dossier.set(d);
    this.etape.set(d.etape);
    this.situation.set(situation);
    this.exact.set(false);
    this.documents.set(null);
    this.chargerSituation();
    this.chargerDocuments();
    this.viser('[data-test="titre-etape"]');
  }

  private chargerSituation(): void {
    const d = this.dossier();
    if (!d || this.situation() || (!d.compteRequis && SANS_SITUATION.includes(this.etape()))) {
      return;
    }
    this.service.situation(d.id).subscribe({
      next: (s) => {
        if (this.dossier() === d) {
          this.situation.set(s);
        }
      },
      error: (r: HttpErrorResponse) => this.echec(r),
    });
  }

  /** À l'étape 8 et pour un compte clôturé, la liste vient de l'étape affichée. Illisible : les textes par défaut restent. */
  private chargerDocuments(): void {
    const d = this.dossier();
    if (!d || d.compteRequis || this.etape() === 'DOCUMENTS' || !this.documentsOuverts(d)) {
      return;
    }
    this.service.documents(d.id).subscribe({
      next: (v) => {
        if (this.dossier()?.id === d.id) {
          this.documents.set(v);
        }
      },
      error: () => undefined,
    });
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
    // Réponse du serveur arrivée pendant la question : l'étape change, la question n'a plus d'objet.
    this.sortie()?.(false);
    this.sortie.set(null);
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
