import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { MessageAbandon } from '../souscription/abandon-souscription';
import { ChoixContrat, ChoixSouscription } from '../souscription/choix-contrat';
import { EtatSouscription, SouscriptionService } from '../souscription/souscription';
import { BrouillonSouscription } from '../tunnel/brouillon';
import { Tunnel, pageSuivante } from '../tunnel/tunnel';
import { TauxFondsEuros } from '../supports/taux-fonds-euros';
import { Observable, catchError, of } from 'rxjs';
import { CodeDocument, DecouverteService, EtatDecouverte, Produit } from './decouverte';

type Etat = 'chargement' | 'affiche' | 'indisponible';

interface Presentation {
  nom: string;
  accroche: string;
  regles: { titre: string; texte: string }[];
}

/** Présentation du PER et de l'assurance vie, reprise par la page d'entrée du tunnel (lot 5). */
export const PRESENTATIONS: Record<Produit, Presentation> = {
  PER: {
    nom: 'le PER',
    accroche: 'Le plan d’épargne retraite prépare vos revenus de demain, avec un avantage fiscal dès aujourd’hui.',
    regles: [
      {
        titre: 'Blocage jusqu’à la retraite',
        texte:
          'L’épargne est disponible au départ à la retraite, en capital ou en rente. Déblocage anticipé possible pour l’achat de la résidence principale ou en cas d’accident de la vie.',
      },
      {
        titre: 'Fiscalité',
        texte:
          'Les versements volontaires sont déductibles de votre revenu imposable, dans la limite de votre plafond. Ils sont imposés à la sortie.',
      },
    ],
  },
  AV: {
    nom: 'l’assurance vie',
    accroche: 'L’assurance vie fait fructifier votre épargne, disponible à tout moment, et prépare sa transmission.',
    regles: [
      {
        titre: 'Rachat',
        texte: 'Votre épargne reste disponible : vous pouvez faire un rachat partiel ou total à tout moment.',
      },
      {
        titre: 'Fiscalité',
        texte: 'Seuls les gains sont imposés lors d’un rachat, avec un abattement annuel après 8 ans de détention.',
      },
    ],
  },
};

// CU-311 (PER-02) et CU-331 (AV-02) : présentation du PER ou de l'assurance vie avant de s'engager (?produit=PER|AV).
// Chaque document s'ouvre dans la page (ouverture enregistrée par le backend) ; sa case « J'ai pris connaissance »
// reste désactivée tant qu'il n'est pas ouvert, et « Continuer » tant que les deux cases ne sont pas cochées.
// CU-705 : cliente qui a déjà un contrat du produit : le choix d'abord. &lecture=1 (confirmation) : documents affichés
// sans rien enregistrer.
@Component({
  selector: 'app-decouverte-page',
  imports: [Tunnel, TauxFondsEuros, BoutonFonctionnalite, ChoixContrat, MessageAbandon],
  template: `
    <div class="page decouverte">
      @if (choix()) {
        @if (abandonnee()) {
          <app-message-abandon />
        }
        <app-choix-contrat [etat]="souscription()!" (continuer)="suivre()" (abandonnee)="abandon($event)" />
      } @else {
      <app-tunnel [produit]="produit" etape="documents" [actif]="!lecture" [etat]="souscription()" [autonome]="false">
      <h1>Découvrir {{ presentation.nom }}</h1>
      <p class="lead">{{ presentation.accroche }}</p>

      <div class="regles">
        @for (r of presentation.regles; track r.titre) {
          <section class="carte">
            <h2>{{ r.titre }}</h2>
            <p>{{ r.texte }}</p>
          </section>
        }
      </div>
      <!-- PO 28/11 : taux du fonds en euros et garantie du capital (paramètres). -->
      <app-taux-fonds-euros [produit]="produit" />
      @if (produit === 'AV') {
        <!-- CU-548 (BA, 17/12/2026) : ouvre le simulateur d'assurance vie (« Bientôt » tant qu'il n'est pas livré). -->
        <p data-test="simuler"><app-bouton-fonctionnalite cle="simulateur-av" classe="lien">Simuler</app-bouton-fonctionnalite></p>
      } @else {
        <!-- CU-555 (BA, 17/12/2026) : ouvre le simulateur PER (« Bientôt » tant qu'il n'est pas livré). -->
        <p data-test="simuler"><app-bouton-fonctionnalite cle="simulateur-per" classe="lien">Simuler</app-bouton-fonctionnalite></p>
      }

      <h2>{{ lecture ? 'Vos documents' : 'Documents à lire avant de souscrire' }}</h2>
      @switch (etat()) {
        @case ('chargement') {
          <p>Chargement…</p>
        }
        @case ('indisponible') {
          <p class="erreur" role="alert">Les documents sont momentanément indisponibles. Réessayez plus tard.</p>
        }
        @case ('affiche') {
          @for (d of donnees()!.documents; track d.code) {
            <section class="carte document" [attr.data-test]="'document-' + d.code">
              <div class="entete">
                <h3>{{ d.titre }}</h3>
                <span class="version">Version {{ d.version }}</span>
              </div>
              @if (lecture || ouverts().includes(d.code)) {
                <p class="contenu" data-test="contenu">{{ d.contenu }}</p>
              } @else {
                <button class="btn o" type="button" data-test="ouvrir" [disabled]="envoi()" (click)="ouvrir(d.code)">
                  Ouvrir le document
                </button>
              }
              @if (!lecture) {
              <label class="case" [class.inactive]="!d.ouvert">
                <input
                  type="checkbox"
                  data-test="case"
                  [checked]="d.lu"
                  [disabled]="!d.ouvert || d.lu || envoi()"
                  [attr.aria-describedby]="d.luLe ? 'lu-' + d.code : null"
                  (change)="cocher(d.code, $event)"
                />
                J'ai pris connaissance {{ d.code === 'DIC' ? 'du document d’informations clés' : 'de la fiche produit' }}
              </label>
              @if (d.luLe) {
                <!-- CU-711 : la case a été cochée par la cliente, ce jour-là (heure de Paris). -->
                <p class="lu" [id]="'lu-' + d.code" data-test="lu-le">Lu le {{ jourDeParis(d.luLe) }}</p>
              }
              }
            </section>
          }
          @if (erreur()) {
            <p class="erreur" role="alert">{{ erreur() }}</p>
          }
          @if (!lecture) {
          <button class="btn p" type="button" data-test="continuer" [disabled]="!donnees()!.peutContinuer" (click)="continuer()">
            Continuer
          </button>
          }
        }
      }
      </app-tunnel>
      }
    </div>
  `,
  styles: `
    h3 { margin: 0; font-size: 17px; }
    .regles { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 260px), 1fr)); gap: 16px; margin-bottom: 24px; }
    .regles h2 { margin: 0 0 4px; font-size: 18px; }
    .document { margin-bottom: 16px; display: grid; gap: 12px; }
    .entete { display: flex; justify-content: space-between; flex-wrap: wrap; gap: 8px; align-items: baseline; }
    .version { font-size: 12px; color: #5d6887; }
    .contenu { margin: 0; padding: 12px; border-radius: 10px; background: #f4f6fa; }
    .case { display: flex; gap: 8px; align-items: center; font-weight: 700; }
    .case.inactive { color: #98a2b3; }
    .lu { margin: 0; font-size: 14px; color: #5d6887; }
  `,
})
export class DecouvertePage {
  private readonly service = inject(DecouverteService);
  private readonly router = inject(Router);
  private readonly souscriptions = inject(SouscriptionService);
  private readonly brouillons = inject(BrouillonSouscription);
  private readonly choixFait = inject(ChoixSouscription);
  private readonly parametres = inject(ActivatedRoute).snapshot.queryParamMap;
  protected readonly produit: Produit = this.parametres.get('produit') === 'PER' ? 'PER' : 'AV';
  /** Documents d'un contrat déjà signé : lecture seule, hors tunnel. */
  protected readonly lecture = this.parametres.get('lecture') !== null;
  protected readonly souscription = signal<EtatSouscription | null>(null);
  protected readonly choix = signal(false);
  protected readonly abandonnee = signal(false);
  protected readonly presentation = PRESENTATIONS[this.produit];
  protected readonly etat = signal<Etat>('chargement');
  protected readonly donnees = signal<EtatDecouverte | null>(null);
  /** Documents dont le contenu est affiché dans cette visite (chaque ouverture est enregistrée). */
  protected readonly ouverts = signal<CodeDocument[]>([]);
  protected readonly envoi = signal(false);
  /** PO 28/11 : souscription refusée par le serveur faute de documents lus : le message suit la cliente ici. */
  protected readonly erreur = signal<string>((typeof history !== 'undefined' && history.state?.refus) || '');

  protected jourDeParis(iso: string): string {
    return new Date(iso).toLocaleDateString('fr-FR', { timeZone: 'Europe/Paris' });
  }

  constructor() {
    if (this.lecture) {
      this.charger();
      return;
    }
    // Souscription illisible : les documents restent accessibles, le choix sera demandé par la page Souscrire.
    this.souscriptions.etat(this.produit).pipe(catchError(() => of(null))).subscribe((etat) => {
      this.souscription.set(etat);
      if (etat && this.choixFait.aFaire(etat)) {
        this.choix.set(true);
      } else {
        this.charger();
      }
    });
  }

  /** CU-705 : nouveau contrat : les documents ; souscription non signée : elle garde ses lectures. */
  protected suivre(): void {
    this.choixFait.retenir(this.produit);
    if (this.souscription()?.souscriptionId) {
      this.continuer();
      return;
    }
    this.choix.set(false);
    this.charger();
  }

  protected abandon(etat: EtatSouscription): void {
    this.brouillons.oublier(this.produit);
    this.souscription.set(etat);
    this.abandonnee.set(true);
  }

  private charger(): void {
    this.service.etat(this.produit).subscribe({
      next: (donnees) => {
        this.donnees.set(donnees);
        this.etat.set('affiche');
      },
      error: () => this.etat.set('indisponible'),
    });
  }

  protected ouvrir(document: CodeDocument): void {
    this.envoyer(this.service.ouvrir(this.produit, document), () => this.ouverts.update((o) => [...o, document]));
  }

  protected cocher(document: CodeDocument, event: Event): void {
    const caseACocher = event.target as HTMLInputElement;
    // Case non enregistrée : elle redevient décochée.
    this.envoyer(this.service.cocher(this.produit, document), undefined, () => (caseACocher.checked = false));
  }

  // CU-312 et CU-330 : étape suivante, la souscription du produit (PER-04, AV-01).
  protected continuer(): void {
    void this.router.navigate([pageSuivante('documents')], { queryParams: { produit: this.produit } });
  }

  private envoyer(
    appel: Observable<EtatDecouverte>,
    ensuite: () => void = () => undefined,
    siEchec: () => void = () => undefined,
  ): void {
    this.envoi.set(true);
    this.erreur.set('');
    appel.subscribe({
      next: (donnees) => {
        this.donnees.set(donnees);
        this.envoi.set(false);
        ensuite();
      },
      error: () => {
        this.envoi.set(false);
        this.erreur.set('Votre action n’a pas pu être enregistrée. Réessayez.');
        siEchec();
      },
    });
  }
}
