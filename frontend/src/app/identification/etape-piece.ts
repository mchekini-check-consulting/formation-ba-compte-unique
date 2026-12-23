import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, output, signal } from '@angular/core';
import { Observable } from 'rxjs';
import { scenarioChoisi } from '../outils-test/scenarios';
import { BouchonsIdentiteService, Suite } from './bouchons-identite';
import { DossierService, messageSansReponse } from './dossier';
import {
  Identite,
  MESSAGE_ANNULATION,
  MESSAGE_INDISPONIBLE,
  refusFichier,
  tailleLisible,
  versIso,
} from './regles';

interface FichierChoisi {
  nom: string;
  taille: string;
  refus: string | null;
}

/** Pièces de test du bouchon Stripe Identity (bouchons-identite/README.md). */
export const SCENARIOS_PIECE = [
  { code: 'PIECE_CONFORME_A_LA_SAISIE', libelle: 'Pièce valide, conforme à votre saisie' },
  { code: 'PIECE_VALIDE', libelle: 'Pièce valide (Dupont Marie Claire, 14/05/1990, expire le 30/06/2031)' },
  { code: 'PIECE_VALIDE_AUTRE_PERSONNE', libelle: "Pièce valide d'une autre personne" },
  { code: 'PIECE_EXPIREE', libelle: 'Pièce expirée' },
  { code: 'IMAGE_ILLISIBLE', libelle: 'Image illisible' },
  { code: 'ERREUR_TECHNIQUE', libelle: 'Erreur technique' },
  { code: 'SERVICE_INDISPONIBLE', libelle: 'Service indisponible' },
];

// Écran « Ma pièce d'identité » (CUB-9, maquette écran 1) : le fichier est contrôlé dans
// le navigateur (format, taille), puis la vérification est demandée au bouchon Stripe
// Identity. Le bouchon ne reçoit pas l'image : le scénario de test choisi la remplace.
@Component({
  selector: 'app-etape-piece',
  templateUrl: './etape-piece.html',
})
export class EtapePiece {
  private readonly bouchons = inject(BouchonsIdentiteService);
  private readonly dossiers = inject(DossierService);

  readonly dossierId = input.required<string>();
  readonly identite = input.required<Identite>();
  /** CU-573 : reprise d'un dossier ; la pièce est vérifiée par le serveur, avec la saisie qu'il a gardée. */
  readonly reprise = input(false);
  readonly valide = output<void>();
  readonly annule = output<string>();
  readonly retour = output<void>();

  /** D4 : résultat simulé choisi sur /test/scenarios, lu à l'envoi (jamais affiché à la cliente). */
  private readonly scenario = () => scenarioChoisi('ouverture.piece', SCENARIOS_PIECE);
  /** PO, 13/12/2026 : un seul fichier, remplaçable ou supprimable tant que l'étape n'est pas validée. */
  protected readonly fichier = signal<FichierChoisi | null>(null);
  protected readonly message = signal<{ type: 'err' | 'warn'; texte: string } | null>(null);
  protected readonly enCours = signal(false);
  protected readonly survol = signal(false);
  /** Annonce aux lecteurs d'écran (fichier choisi, remplacé ou supprimé). */
  protected readonly annonce = signal('');

  protected fichierValide(): boolean {
    const choisi = this.fichier();
    return !!choisi && choisi.refus === null;
  }

  /** « Supprimer » vide le champ : l'envoi est de nouveau bloqué. */
  protected supprimer(): void {
    const nom = this.fichier()?.nom;
    this.fichier.set(null);
    this.message.set(null);
    this.annonce.set(`Fichier ${nom} supprimé.`);
  }

  protected choisir(event: Event): void {
    const champ = event.target as HTMLInputElement;
    this.ajouter(champ.files?.[0]);
    champ.value = '';
  }

  protected deposer(event: DragEvent): void {
    event.preventDefault();
    this.survol.set(false);
    this.ajouter(event.dataTransfer?.files[0]);
  }

  protected survoler(event: DragEvent, actif: boolean): void {
    event.preventDefault();
    this.survol.set(actif);
  }

  private ajouter(fichier: File | undefined): void {
    if (!fichier) {
      return;
    }
    this.message.set(null);
    // Le fichier de remplacement passe les mêmes contrôles (format, taille) que le premier.
    const remplace = this.fichier() !== null;
    this.fichier.set({ nom: fichier.name, taille: tailleLisible(fichier.size), refus: refusFichier(fichier) });
    this.annonce.set(`Fichier ${fichier.name} ${remplace ? 'choisi en remplacement' : 'choisi'}.`);
  }

  protected envoyer(): void {
    if (!this.fichierValide()) {
      this.message.set({ type: 'err', texte: "Choisissez d'abord un fichier accepté." });
      return;
    }
    const identite = this.identite();
    this.enCours.set(true);
    this.message.set(null);
    const verification: Observable<{ suite: Suite; motif: string | null; message: string | null }> = this.reprise()
      ? this.dossiers.verifierPieceReprise(this.dossierId(), this.scenario())
      : this.bouchons.verifierDocument(this.dossierId(), this.scenario(), {
          nomNaissance: identite.nomNaissance.trim(),
          prenoms: identite.prenoms.trim(),
          dateNaissance: versIso(identite.dateNaissance),
          dateExpiration: versIso(identite.dateExpiration),
          typePiece: identite.typePiece,
          nationalite: identite.nationalite,
        });
    verification.subscribe({
      next: (reponse) => {
        this.enCours.set(false);
        switch (reponse.suite) {
          case 'POURSUIVRE':
            this.valide.emit();
            break;
          case 'ANNULER':
            this.annule.emit(
              (reponse.motif ? `Motif : ${reponse.motif}. ` : '') + (reponse.message ?? MESSAGE_ANNULATION),
            );
            break;
          default:
            this.message.set({
              type: 'warn',
              texte: reponse.message ?? reponse.motif ?? MESSAGE_INDISPONIBLE,
            });
        }
      },
      error: (erreur: HttpErrorResponse) => {
        this.enCours.set(false);
        this.message.set({ type: 'warn', texte: messageSansReponse(erreur, this.reprise()) });
      },
    });
  }
}
