import { Injectable } from '@angular/core';
import { ActivatedRouteSnapshot, BaseRouteReuseStrategy } from '@angular/router';

// CU-579 : Angular garde la même page quand seul un paramètre de l'adresse change. Une route avec la donnée
// « recreerSi » (nom du paramètre) est recréée quand il change : saisie, messages et réponses en retard du contrat
// précédent disparaissent avec l'ancienne page. Le gabarit de l'espace (menu, en-tête, minuterie) est gardé.
@Injectable()
export class RecreerPage extends BaseRouteReuseStrategy {
  override shouldReuseRoute(future: ActivatedRouteSnapshot, actuelle: ActivatedRouteSnapshot): boolean {
    const parametre: string | undefined = future.data['recreerSi'];
    return super.shouldReuseRoute(future, actuelle)
      && (!parametre || future.queryParamMap.get(parametre) === actuelle.queryParamMap.get(parametre));
  }
}
