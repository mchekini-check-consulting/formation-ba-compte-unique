import { ErreurChamp } from '../pedagogie/erreur-champ';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, linkedSignal, output, signal } from '@angular/core';
import { ChampDate } from '../champ-date/champ-date';
import { RouterLink } from '@angular/router';
import { map, switchMap } from 'rxjs';
import { scenarioChoisi } from '../outils-test/scenarios';
import { BouchonsIdentiteService, CasDeTest } from './bouchons-identite';
import { Controles, DossierService, MESSAGE_REPRISE_INDISPONIBLE, RefusOuverture, RepriseOuverture, controlesDe } from './dossier';
import {
  CHAMPS_CONTROLES_EN_DIRECT,
  ChampIdentite,
  DEPENDANCES,
  Erreurs,
  Identite,
  MESSAGE_ANNULATION,
  NATIONALITES,
  PAYS_ADRESSE,
  PAYS_NAISSANCE,
  TYPES_PIECE,
  bornesNaissance,
  erreurEnDirect,
  expirationAcceptee,
  jourJ,
  sansErreur,
  saisieComplete,
  validerIdentite,
  versIso,
} from './regles';

const VIDE: Identite = {
  civilite: 'Mme',
  nomNaissance: '',
  nomUsage: '',
  prenoms: '',
  dateNaissance: '',
  communeNaissance: '',
  paysNaissance: 'FRANCE',
  nationalite: 'FRANCE',
  voie: '',
  complement: '',
  codePostal: '',
  ville: '',
  paysAdresse: 'France',
  email: '',
  mobile: '',
  fixe: '',
  typePiece: 'CARTE_NATIONALE_IDENTITE',
  numeroPiece: '',
  dateExpiration: '',
};

/** Annulation par le contrôle sanctions ou PEP : message générique et résultat de chaque contrôle. */
export interface AnnulationControles {
  message: string;
  controles: Controles;
  /** CU-573 : reprise refusée, le dossier existant n'a pas changé. */
  dossierInchange?: boolean;
}

const INDISPONIBLE = "Vérification impossible, réessayez plus tard. Rien n'a été créé ni débité.";

/** Cas de test du bouchon US-B7 (maquette, écran 5). */
export const CAS_DE_TEST: { code: CasDeTest; libelle: string }[] = [
  { code: 'CONFORME', libelle: 'Test Conforme' },
  { code: 'SANCTIONNE', libelle: 'Test Sanctionné' },
  { code: 'PEP', libelle: 'Test PEP' },
  { code: 'INDISPONIBLE', libelle: 'Mode indisponible' },
];

// Écran « Mon identité » (CUB-8, maquette écrans 1, 4 et 5) : contrôles de saisie,
// enregistrement du dossier (backend), contrôle sanctions et PEP (bouchon US-B7), puis
// enregistrement du résultat des contrôles et du statut du dossier (backend).
@Component({
  selector: 'app-etape-identite',
  imports: [RouterLink, ErreurChamp, ChampDate],
  templateUrl: './etape-identite.html',
})
export class EtapeIdentite {
  private readonly bouchons = inject(BouchonsIdentiteService);
  private readonly dossiers = inject(DossierService);

  readonly dossierId = input.required<string>();
  /** Saisie déjà validée, reprise quand la cliente revient à cette étape. */
  readonly initiale = input<Identite | null>(null);
  readonly valide = output<Identite>();
  readonly annule = output<AnnulationControles>();
  readonly retour = output<void>();
  /** CU-9 : la cliente reprend son dossier en cours (référence et étape où le reprendre). */
  readonly reprise = output<RepriseOuverture>();
  /** La cliente a saisi ou changé une information (le parcours demande alors confirmation avant de quitter). */
  readonly modifiee = output<void>();

  protected readonly paysNaissance = PAYS_NAISSANCE;
  protected readonly nationalites = NATIONALITES;
  protected readonly typesPiece = TYPES_PIECE;
  protected readonly paysAdresse = PAYS_ADRESSE;

  protected readonly identite = linkedSignal<Identite>(() => ({ ...(this.initiale() ?? VIDE) }));
  protected readonly erreurs = signal<Erreurs>({});
  protected readonly resultat = signal<string | null>(null);
  protected readonly enCours = signal(false);
  /** Écran 4 : le contrôle sanctions/PEP ou l'enregistrement n'a pas répondu. */
  protected readonly indisponible = signal<string | null>(null);
  /** CU-9 : nouvelle ouverture refusée, la personne est déjà connue (réponse du backend). */
  protected readonly refus = signal<RefusOuverture | null>(null);
  /** D4 : cas du bouchon US-B7 choisi sur /test/scenarios, lu à l'envoi (jamais affiché à la cliente). */
  private readonly cas = (): CasDeTest => scenarioChoisi('ouverture.identite', CAS_DE_TEST);

  /** Dates possibles dans les calendriers (PO, 13/12/2026) ; date du jour figée à l'ouverture de l'écran. */
  protected readonly aujourdhui = new Date();
  protected readonly naissance = bornesNaissance(this.aujourdhui);
  protected readonly naissanceParDefaut = jourJ(this.aujourdhui, -30);
  protected readonly naissanceSelectionnable = (date: Date): boolean =>
    date >= this.naissance.min && date <= this.naissance.max;
  protected readonly expirationSelectionnable = (date: Date): boolean =>
    expirationAcceptee(date, this.identite(), this.aujourdhui);
  /** Dès 2014 : les cartes d'identité prolongées de 5 ans ont une date imprimée entre 2014 et 2023. */
  protected readonly expirationAnneeMin = 2014;
  protected readonly expirationAnneeMax = this.aujourdhui.getFullYear() + 20;
  /** Code postal ou date complète invalides : « Continuer » est bloqué. */
  protected readonly bloque = computed(() =>
    CHAMPS_CONTROLES_EN_DIRECT.some((champ) => erreurEnDirect(champ, this.identite(), this.aujourdhui)),
  );

  protected maj(champ: ChampIdentite, event: Event): void {
    this.majValeur(champ, (event.target as HTMLInputElement | HTMLSelectElement).value);
  }

  /**
   * Enregistre la valeur et contrôle tout de suite le code postal et les dates (et ceux qui en dépendent : le pays
   * pour le code postal ; la date de naissance, le type de pièce et la nationalité pour l'exception des cartes
   * d'identité prolongées).
   */
  protected majValeur(champ: ChampIdentite, valeur: string): void {
    this.identite.update((i) => ({ ...i, [champ]: valeur }));
    this.modifiee.emit();
    const identite = this.identite();
    this.erreurs.update((erreurs) => {
      const suite = { ...erreurs };
      for (const controle of CHAMPS_CONTROLES_EN_DIRECT) {
        // Le champ modifié : son erreur suit la saisie (effacée tant qu'elle est incomplète). Un champ qui en dépend :
        // recontrôlé seulement s'il est complet (une erreur « obligatoire » déjà affichée reste).
        const concerne = controle === champ || (DEPENDANCES[controle].includes(champ) && saisieComplete(controle, identite));
        if (concerne) {
          const erreur = erreurEnDirect(controle, identite, this.aujourdhui);
          if (erreur) {
            suite[controle] = erreur;
          } else {
            delete suite[controle];
          }
        }
      }
      return suite;
    });
  }

  protected continuer(event: Event): void {
    event.preventDefault();
    this.envoyer();
  }

  /**
   * CU-9 critère 4 : « Reprendre » le dossier en cours de la même personne, sans nouveau dossier. CU-573 : accès direct
   * à la signature, ou reprise. La saisie d'une reprise est déjà gardée par le serveur, à part du dossier ; il lance les
   * contrôles, puis viennent la pièce et le selfie.
   */
  protected reprendre(): void {
    const reprise = this.refus()?.reprise;
    if (!reprise) {
      return;
    }
    if (reprise.etape === 'SIGNATURE') {
      this.reprise.emit(reprise);
      return;
    }
    this.enCours.set(true);
    this.dossiers.controlerReprise(reprise.reference, this.cas()).subscribe({
      next: (reponse) => {
        this.enCours.set(false);
        if (reponse.suite === 'ANNULER') {
          this.annule.emit({
            message: reponse.message ?? MESSAGE_ANNULATION,
            controles: reponse.controles!,
            dossierInchange: !reponse.dossierAnnule,
          });
          return;
        }
        this.reprise.emit(reprise);
        this.valide.emit(this.identite());
      },
      error: () => {
        this.enCours.set(false);
        this.refus.set(null);
        this.indisponible.set(MESSAGE_REPRISE_INDISPONIBLE);
      },
    });
  }

  private envoyer(): void {
    const identite = this.identite();
    const erreurs = validerIdentite(identite, this.aujourdhui);
    this.erreurs.set(erreurs);
    if (!sansErreur(erreurs)) {
      this.resultat.set('Corrigez les champs signalés pour continuer.');
      const premier = Object.keys(erreurs)[0];
      document.getElementById(`id-${premier}`)?.focus();
      return;
    }
    this.resultat.set(null);
    this.enCours.set(true);
    const reference = this.dossierId();
    this.dossiers
      .enregistrerIdentite(reference, identite)
      .pipe(
        switchMap(() =>
          this.bouchons.controlerSanctions({
            nomNaissance: identite.nomNaissance.trim(),
            prenoms: identite.prenoms.trim(),
            dateNaissance: versIso(identite.dateNaissance),
            nationalite: identite.nationalite,
            casDeTest: this.cas(),
          }),
        ),
        switchMap((reponse) => {
          const controles = controlesDe(reponse.resultat);
          return this.dossiers
            .enregistrerControles(reference, controles)
            .pipe(map(() => ({ reponse, controles })));
        }),
      )
      .subscribe({
        next: ({ reponse, controles }) => {
          this.enCours.set(false);
          if (reponse.suite === 'ANNULER') {
            this.annule.emit({ message: reponse.message ?? MESSAGE_ANNULATION, controles });
          } else {
            this.valide.emit(identite);
          }
        },
        error: (erreur: HttpErrorResponse) => {
          this.enCours.set(false);
          const refus = erreur.error as RefusOuverture | null;
          if (erreur.status === 409 && refus?.code && refus.message) {
            // CU-9 : la personne est déjà connue ; rien n'est révélé du profil ou du dossier existant.
            this.refus.set(refus);
            window.scrollTo(0, 0);
            return;
          }
          // CUB-8 : pas de relance automatique, le dossier reste « En cours de vérification ».
          this.indisponible.set(INDISPONIBLE);
        },
      });
  }
}
