import { HttpInterceptorFn, HttpXhrBackend } from '@angular/common/http';
import { inject } from '@angular/core';

// CU-604 : l'application envoie ses demandes avec fetch, qui ne donne pas l'avancement d'un envoi. Une demande qui le veut
// (dépôt d'un justificatif) passe par XMLHttpRequest ; les autres ne changent pas. Toujours en dernier dans la liste.
export const envoiSuivi: HttpInterceptorFn = (requete, suivant) => (requete.reportUploadProgress ? inject(HttpXhrBackend).handle(requete) : suivant(requete));
