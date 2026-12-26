import { HttpErrorResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { CanActivateFn, CanMatchFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { ConnexionService } from '../connexion';
import { SaisiesEnCours } from './saisies-en-cours';
import { MOTIF_EXPIREE } from './suivi-session';

// CU-18 : protection des pages de l'espace (accueil, compte courant, épargne, crédits, patrimoine,
// optimisation, simulateurs, documents, informations et sécurité : sections de /espace ; mes comptes).
// La session est vérifiée auprès du backend AVANT d'afficher la page : sans session valide, rien
// n'apparaît, même brièvement. La lecture ne prolonge pas la session (CU-17). Le backend refuse
// de toute façon chaque demande de données sans session : cette garde ne fait que l'affichage.

/**
 * CU-27 critère 7 : page où revenir après la connexion (paramètre « suite »). Seule une page du
 * site est acceptée (chemin commençant par un seul « / ») : jamais une adresse extérieure.
 */
export function destinationApresConnexion(suite: string | null): string {
  const pageDuSite = !!suite && /^\/(?![/\\])/.test(suite) && !suite.startsWith('/connexion');
  return pageDuSite ? suite : '/espace';
}

/**
 * Pages protégées : sans session, retour à la connexion (« Session expirée » si elle a expiré).
 * CU-27 : la page demandée (autre que l'accueil de l'espace) est rouverte une fois la cliente connectée.
 * CU-577 : elle est retenue en mémoire, jamais dans l'adresse, et seulement pour la même cliente.
 */
export const espaceProtege: CanActivateFn = (_route, etat) => {
  const router = inject(Router);
  const saisies = inject(SaisiesEnCours);
  return inject(ConnexionService)
    .session()
    .pipe(
      map(() => true),
      catchError((erreur: HttpErrorResponse) => {
        const expiree = erreur.status === 401 && erreur.error?.motif === 'EXPIREE';
        saisies.retenirPage(etat.url, expiree);
        return of(router.createUrlTree(['/connexion'], expiree ? { queryParams: { motif: MOTIF_EXPIREE } } : {}));
      }),
    );
};

/**
 * Menu Livret A (PO, 16/12/2026) : version publique d'une page qui existe aussi dans l'espace (/epargne/livret-a).
 * Elle ne s'applique qu'aux visiteurs sans session ; une cliente connectée obtient la version de l'espace.
 */
export const visiteur: CanMatchFn = () =>
  inject(ConnexionService)
    .session()
    .pipe(
      map(() => false),
      catchError(() => of(true)),
    );

/** CU-711 : version de l'espace d'une page qui existe aussi pour les visiteurs (adresse inconnue). */
export const connectee: CanMatchFn = () =>
  inject(ConnexionService)
    .session()
    .pipe(
      map(() => true),
      catchError(() => of(false)),
    );

/** CU-18 critère 6 : déjà connectée, la page de connexion renvoie vers l'espace (CU-27 : ou vers la page demandée). */
export const connexionPublique: CanActivateFn = (route) => {
  const router = inject(Router);
  const saisies = inject(SaisiesEnCours);
  const suite = route.queryParamMap.get('suite');
  return inject(ConnexionService)
    .session()
    .pipe(
      map(({ identifiant }) => router.parseUrl(destinationApresConnexion(suite ?? saisies.reprendrePage(identifiant)))),
      catchError(() => of(true)),
    );
};
