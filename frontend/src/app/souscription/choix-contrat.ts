import { Component, Injectable, computed, inject, input, output } from '@angular/core';
import { NavigationEnd, Router } from '@angular/router';
import { BoutonFonctionnalite } from '../fonctionnalites/bouton-fonctionnalite';
import { nomContrat } from '../gestion/gestion';
import { eurosAuCentime } from '../livret-a/parametres';
import { AbandonSouscription } from './abandon-souscription';
import { EtatSouscription, Produit } from './souscription';

/** CU-705 : choix fait par la cliente, en mémoire seulement ; redemandé dès qu'elle quitte les pages du tunnel. */
@Injectable({ providedIn: 'root' })
export class ChoixSouscription {
  private choisi: Produit | null = null;

  constructor() {
    inject(Router).events.subscribe((e) => {
      if (e instanceof NavigationEnd && !/^\/(profil|decouvrir|souscrire)(\?|$)/.test(e.urlAfterRedirects)) {
        this.oublier();
      }
    });
  }

  retenir(produit: Produit): void {
    this.choisi = produit;
  }

  oublier(): void {
    this.choisi = null;
  }

  /** Vrai si la cliente a déjà un contrat de ce produit et n'a pas encore choisi. */
  aFaire(etat: EtatSouscription): boolean {
    return etat.etape !== 'SIGNEE' && !!etat.contrats?.length && this.choisi !== etat.produit;
  }
}

// CU-705 : cliente qui a déjà un contrat du produit : verser dessus, ou ouvrir un nouveau contrat (reprendre ou abandonner
// la souscription non signée s'il y en a une). Affiché avant les documents et le versement, par Découvrir et Souscrire.
@Component({
  selector: 'app-choix-contrat',
  imports: [BoutonFonctionnalite, AbandonSouscription],
  template: `
    <h1>{{ titre() }}</h1>
    <ul class="contrats" data-test="contrats-existants">
      @for (c of etat().contrats; track c.numeroContrat) {
        <li class="carte">
          <span>{{ nomContrat(c) }}</span>
          <app-bouton-fonctionnalite cle="versement-libre" classe="btn o" [parametres]="{ contrat: c.numeroContrat }">Verser sur mon contrat<span class="sr-only"> n° {{ c.numeroContrat }}</span></app-bouton-fonctionnalite>
        </li>
      }
    </ul>
    <section class="carte" data-test="nouveau-contrat">
      @if (etat().souscriptionId; as id) {
        <p>Vous avez une souscription non signée de {{ eurosAuCentime(etat().montant!) }}, commencée le {{ commenceeLe() }}.</p>
        <p><button class="btn p" type="button" data-test="reprendre" (click)="continuer.emit()">Reprendre ma souscription</button></p>
        @if (!etat().messageControle) {
          <app-abandon-souscription [produit]="etat().produit" [souscriptionId]="id" (abandonnee)="abandonnee.emit($event)" />
        }
      } @else {
        <p>Vous pouvez aussi ouvrir un autre contrat. Vous relirez les documents et signerez de nouveau.</p>
        <button class="btn p" type="button" data-test="nouveau" (click)="continuer.emit()">Ouvrir un nouveau contrat</button>
      }
    </section>
  `,
  styles: `
    .contrats { list-style: none; margin: 0 0 16px; padding: 0; display: grid; gap: 12px; }
    .contrats li { display: flex; flex-wrap: wrap; gap: 12px; align-items: center; justify-content: space-between; margin: 0; }
    .contrats span { min-width: 0; overflow-wrap: anywhere; }
  `,
})
export class ChoixContrat {
  readonly etat = input.required<EtatSouscription>();
  /** Nouveau contrat, ou reprise de la souscription non signée. */
  readonly continuer = output();
  readonly abandonnee = output<EtatSouscription>();
  protected readonly nomContrat = nomContrat;
  protected readonly eurosAuCentime = eurosAuCentime;
  protected readonly titre = computed(() => {
    const nombre = this.etat().contrats!.length;
    if (this.etat().produit === 'PER') {
      return nombre === 1 ? 'Vous avez déjà un PER' : `Vous avez déjà ${nombre} PER`;
    }
    return nombre === 1 ? 'Vous avez déjà une assurance vie' : `Vous avez déjà ${nombre} assurances vie`;
  });
  protected readonly commenceeLe = computed(() => new Date(this.etat().commenceeLe!).toLocaleDateString('fr-FR', { timeZone: 'Europe/Paris' }));
}
