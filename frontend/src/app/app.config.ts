import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { RouteReuseStrategy, provideRouter, withInMemoryScrolling } from '@angular/router';
import { routes } from './app.routes';
import { RecreerPage } from './recreer-page';
import { envoiSuivi } from './dossier-immo/envoi-suivi';
import { erreurInattendue } from './erreurs/erreur-inattendue';
import { sessionFermee } from './session/session-fermee';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // Liens vers une section de page (ex. bouchons du Livret A sur /test/scenarios#livret-a).
    provideRouter(routes, withInMemoryScrolling({ anchorScrolling: 'enabled' })),
    { provide: RouteReuseStrategy, useClass: RecreerPage },
    // Appels aux backends ; CU-169 : un 401 renvoie vers la connexion (« Session expirée ») ;
    // CU-543 : une erreur inattendue (500) porte le message « Une erreur est survenue, réessayez plus tard. ».
    provideHttpClient(withFetch(), withInterceptors([sessionFermee, erreurInattendue, envoiSuivi]))
  ]
};
