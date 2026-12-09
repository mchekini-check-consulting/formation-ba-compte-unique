import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { catchError, throwError } from 'rxjs';

/** CU-543 (US-LOG-04), scénario 3 : message montré à la cliente quand le serveur rencontre une erreur inattendue. */
export const MESSAGE_ERREUR_INATTENDUE = 'Une erreur est survenue, réessayez plus tard.';

// CU-543 (PO 09/12/2026) : une réponse 500 (erreur inattendue du serveur, jamais voulue par le code) porte le message
// générique, à la place du corps technique de Spring. Chaque écran l'affiche là où il montre déjà le message du
// serveur, sans rien effacer de la saisie. Les autres réponses (refus métier 4xx, pannes prévues par une story en 503
// avec leur propre message) ne changent pas.
export const erreurInattendue: HttpInterceptorFn = (requete, suivant) =>
  suivant(requete).pipe(
    catchError((erreur: unknown) => {
      if (erreur instanceof HttpErrorResponse && erreur.status === 500) {
        return throwError(
          () =>
            new HttpErrorResponse({
              error: { message: MESSAGE_ERREUR_INATTENDUE },
              headers: erreur.headers,
              status: erreur.status,
              statusText: erreur.statusText,
              url: erreur.url ?? undefined,
            }),
        );
      }
      return throwError(() => erreur);
    }),
  );
