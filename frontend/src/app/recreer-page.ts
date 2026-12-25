import { Injectable } from '@angular/core';
import { ActivatedRouteSnapshot, BaseRouteReuseStrategy } from '@angular/router';

// CU-579 : Angular garde la même page quand seul un paramètre de l'adresse change. Une route avec la donnée
// « recreerSi » (noms des paramètres) est recréée quand l'un d'eux change (CU-706 : produit ou contrat) : saisie, messages et réponses en retard du contrat
// précédent disparaissent avec l'ancienne page. Le gabarit de l'espace (menu, en-tête, minuterie) est gardé.
@Injectable()
export class RecreerPage extends BaseRouteReuseStrategy {
  override shouldReuseRoute(future: ActivatedRouteSnapshot, actuelle: ActivatedRouteSnapshot): boolean {
    const parametres: string[] = future.data['recreerSi'] ?? [];
    return super.shouldReuseRoute(future, actuelle)
      && parametres.every((p) => future.queryParamMap.get(p) === actuelle.queryParamMap.get(p));
  }
}
