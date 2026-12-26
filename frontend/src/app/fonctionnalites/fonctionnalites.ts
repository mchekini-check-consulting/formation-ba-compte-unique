import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, of, shareReplay } from 'rxjs';
import { apiBase } from '../api';

/** Une fonctionnalité portée par un bouton : sa page (une fois développée) et sa phrase « Bientôt ». */
export interface Fonctionnalite {
  /** Page de la fonctionnalité ; absente tant qu'elle n'est pas développée (le bouton reste « Bientôt »). */
  lien?: string;
  phrase: string;
}

/**
 * Lot 3 (PO, 27/11/2026) : fonctionnalités portées par un bouton, avec leur interrupteur (helm.yaml,
 * FONCTIONNALITE_*). Livrer une fonctionnalité = ajouter sa page (lien) et passer son interrupteur à true ; l'écran
 * qui porte le bouton ne change pas. Un bouton n'est « Bientôt » que si sa fonctionnalité n'existe pas (rapprochement
 * du lot 0, décisions D2 et D3).
 */
export const FONCTIONNALITES = {
  messagerie: { phrase: 'Échangez avec votre banque depuis votre espace : disponible prochainement.' },
  'ajout-compte-externe': { phrase: 'Ajoutez le compte d’une autre banque, à votre nom : disponible prochainement.' },
  'virement-programme': { phrase: 'Programmez une épargne automatique : disponible prochainement.' },
  'cloture-compte': { phrase: 'Demandez la clôture de votre compte en ligne : disponible prochainement.' },
  ldds: { phrase: 'Ouvrez votre LDDS en ligne : disponible prochainement.' },
  cel: { phrase: 'Ouvrez votre CEL en ligne : disponible prochainement.' },
  // CU-355 : page /simulateur-credit (BA, 14/12/2026).
  'simulateur-credit': { lien: '/simulateur-credit', phrase: 'Simulez votre crédit avant de vous engager : disponible prochainement.' },
  // CU-589 : page /simulateur-credit-immobilier (PO, 23/12/2026).
  'simulateur-credit-immo': { lien: '/simulateur-credit-immobilier', phrase: 'Simulez votre prêt immobilier : disponible prochainement.' },
  'demande-credit-conso': { phrase: 'Faites votre demande de crédit en ligne : disponible prochainement.' },
  // CU-600 : page /dossier-pret-immobilier (PO, 24/12/2026).
  'demande-credit-immo': { lien: '/dossier-pret-immobilier', phrase: 'Faites votre demande de crédit immobilier en ligne : disponible prochainement.' },
  // CU-604 : dernière étape du dossier, pas encore développée ; sans interrupteur, le bouton reste « Bientôt ».
  'envoi-dossier-immo': { phrase: 'Envoyez votre dossier à la banque : disponible prochainement.' },
  'demande-rachat-credits': { phrase: 'Faites votre demande de rachat de crédits en ligne : disponible prochainement.' },
  // CU-555 à CU-557 : page /simulateur-per (BA, 17/12/2026).
  'simulateur-per': { lien: '/simulateur-per', phrase: 'Simulez votre PER avant de souscrire : disponible prochainement.' },
  // CU-548 / CU-549 : page /simulateur-assurance-vie (BA, 17/12/2026).
  'simulateur-av': { lien: '/simulateur-assurance-vie', phrase:'Simulez votre assurance vie avant de souscrire : disponible prochainement.' },
  'document-convention': { phrase: 'Consultez votre convention en ligne : disponible prochainement.' },
  'document-releve': { phrase: 'Consultez vos relevés en ligne : disponible prochainement.' },
  'document-attestation-livret-a': { phrase: 'Consultez votre attestation en ligne : disponible prochainement.' },
  'contact-conseiller': { phrase: 'Écrivez à votre conseiller depuis votre espace : disponible prochainement.' },
  // CU-526 SEC-01 (PO 28/11).
  'changer-mot-de-passe': { phrase: 'Changez votre mot de passe depuis votre espace : disponible prochainement.' },
  // Lot 4 : actions d'un contrat PER ou assurance vie et action rapide « Verser » ; bouton « Verser » de /gestion (PO,
  // 30/11/2026). Rapprochement : PER-05 (CU-350) et AV-03 (CU-332).
  // Page /versement-libre?contrat=<numéro> (PO, 02/12/2026, V14).
  'versement-libre': { lien: '/versement-libre', phrase: 'Versez sur votre Livret A, votre PER ou votre assurance vie : disponible prochainement.' },
  'operations-contrat': { phrase: 'Suivez les opérations de votre contrat : disponible prochainement.' },
  // AV-09 (CU-334) / PER-10 (CU-317) : page /suivi?contrat=<numéro> (PO, 02/12/2026).
  'suivi-contrat': { lien: '/suivi', phrase: 'Suivez la valeur, les gains et les frais de votre contrat : disponible prochainement.' },
  // Lot 5 : versements programmés sur un PER ou une assurance vie (PER-13, AV-04), proposés à l'étape du versement.
  'versements-programmes': { phrase: 'Programmez vos versements sur votre contrat : disponible prochainement.' },
  // Lot 6 (D7) : document d'informations par support, sur la fiche d'un support.
  'document-support': { phrase: 'Consultez le document d’informations du support : disponible prochainement.' },
  // CU-525 GL-01 (PO 28/11) : panneau « Ma répartition » de l'étape « Mes supports », en gestion libre.
  'repartition-gestion-libre': { phrase: 'Répartissez vos versements entre les supports de votre choix : disponible prochainement.' },
  // PER-08 (CU-315) : page /situation-fiscale (PO, 04/12/2026), liens du suivi d'un PER et de « Mon profil ».
  'situation-fiscale': { lien: '/situation-fiscale', phrase: 'Renseignez votre plafond d’épargne retraite et votre TMI : disponible prochainement.' },
  // PER-12 (CU-319) et AV-08 (CU-339) : arbitrer entre fonds en euros et unités de compte, page
  // /arbitrage?contrat=<numéro> (BA, 21/12/2026).
  arbitrage: { lien: '/arbitrage', phrase: 'Arbitrez entre fonds en euros et unités de compte : disponible prochainement.' },
  // AV-11 (CU-340) : rachat partiel, page /rachat?contrat=<numéro> (PO, 22/12/2026) ; rien à voir avec le rachat de crédits.
  rachat: { lien: '/rachat', phrase: 'Retirez une partie de votre assurance vie : disponible prochainement.' },
  // AV-14 (CU-343) / PER-33 (CU-620) : page /beneficiaires-deces?contrat=<numéro> (PO, 23/12/2026) ; rien à voir avec
  // « Mes bénéficiaires » (virements).
  'beneficiaires-deces': { lien: '/beneficiaires-deces', phrase: 'Consultez et modifiez vos bénéficiaires en cas de décès : disponible prochainement.' },
  // AV-12 (CU-341) : rachat total, proposé quand il resterait moins de 60 € sur le contrat.
  'cloture-assurance-vie': { phrase: 'Rachetez la totalité et fermez votre contrat : disponible prochainement.' },
  // CU-354 : page /patrimoine (vue 360, lot V1, BA 18/12/2026), entrée « Mon patrimoine » du menu.
  patrimoine: { lien: '/patrimoine', phrase: 'Voyez tout votre patrimoine sur une seule page : disponible prochainement.' },
  // D4 : outils de test (dev et qualif), portés par l'entrée « Outils de test » du menu.
  'outils-test': { lien: '/test', phrase: 'Outils de test : réservés aux environnements de test.' },
} satisfies Record<string, Fonctionnalite>;

export type CleFonctionnalite = keyof typeof FONCTIONNALITES;

/** État des interrupteurs : true = fonctionnalité livrée dans cet environnement. */
export type EtatsFonctionnalites = Record<string, boolean>;

// Lot 3 : GET /fonctionnalites (sans connexion), lu une fois par chargement de l'application. Sans réponse, toutes
// les fonctionnalités restent « Bientôt » : un bouton ne mène jamais à une page qui n'est pas livrée.
@Injectable({ providedIn: 'root' })
export class FonctionnalitesService {
  private readonly http = inject(HttpClient);
  private readonly etats$ = this.http
    .get<EtatsFonctionnalites>(`${apiBase('backend')}/fonctionnalites`)
    .pipe(catchError(() => of({} as EtatsFonctionnalites)), shareReplay(1));

  etats(): Observable<EtatsFonctionnalites> {
    return this.etats$;
  }
}
