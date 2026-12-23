import { Router } from '@angular/router';
import { SaisiesEnCours } from './saisies-en-cours';

/**
 * CU-577 : session fermée, retour à la connexion. Plusieurs demandes peuvent voir la fermeture en même temps : seule la
 * première redirige. La page affichée (ou en cours d'ouverture) est retenue, sauf après une déconnexion volontaire.
 */
export function versLaConnexion(router: Router, saisies: SaisiesEnCours, motif: string | null): void {
  const page = router.currentNavigation()?.extractedUrl.toString() ?? router.url;
  if (/^\/connexion(\?|$)/.test(page)) {
    return;
  }
  if (motif) {
    saisies.retenirPage(page, true);
  } else {
    saisies.oublierPage();
  }
  void router.navigate(['/connexion'], motif ? { queryParams: { motif } } : {});
}
