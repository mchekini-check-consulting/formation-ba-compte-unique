import { Injectable, inject } from '@angular/core';
import { BrouillonProfil } from '../profil/brouillon-profil';
import { effacerSimulation } from '../simulateur-av/simulateur-av';
import { effacerSimulationPer } from '../simulateur-per/simulateur-per';
import { BrouillonSouscription } from '../tunnel/brouillon';

// CU-571 : seul endroit qui efface les saisies en cours quand la session se ferme (bouton, inactivité, autre onglet,
// refus 401). Les simulateurs sont publics : sans session ouverte dans cet onglet, rien n'est effacé, pour qu'une
// visiteuse renvoyée vers la connexion retrouve sa simulation à la souscription.
// shortcut: session expirée pendant que l'onglet est fermé ou rechargé : la simulation reste 24 h au plus ; lier la
// simulation à la cliente si ce cas doit être couvert.
@Injectable({ providedIn: 'root' })
export class SaisiesEnCours {
  private readonly profil = inject(BrouillonProfil);
  private readonly souscription = inject(BrouillonSouscription);
  private identifiant: string | null = null;
  /** CU-577 : dernière cliente connue de l'onglet, même après la fermeture de sa session. */
  private derniere: string | null = null;
  /** CU-577 : page à rouvrir après la connexion ; cliente null (lien reçu) : pour toute cliente. */
  private page: { adresse: string; cliente: string | null } | null = null;

  /** Cliente connectée, d'après la dernière réponse du serveur ; null sans session. */
  get cliente(): string | null {
    return this.identifiant;
  }

  sessionOuverte(identifiant: string): void {
    this.identifiant = identifiant;
    this.derniere = identifiant;
  }

  /** CU-577 : session expirée d'une cliente inconnue (site rechargé) : rien n'est retenu, elle arrivera sur son accueil. */
  retenirPage(adresse: string, expiree: boolean): void {
    this.page = adresse !== '/espace' && (this.derniere || !expiree) ? { adresse, cliente: this.derniere } : null;
  }

  oublierPage(): void {
    this.page = null;
  }

  /** Page à ouvrir pour la cliente qui se connecte, null si aucune n'est pour elle ; elle n'est rendue qu'une fois. */
  reprendrePage(identifiant: string): string | null {
    const page = this.page;
    this.page = null;
    return page && (page.cliente === null || page.cliente === identifiant) ? page.adresse : null;
  }

  sessionFermee(): void {
    if (this.identifiant === null) {
      return;
    }
    this.identifiant = null;
    this.profil.oublier();
    this.souscription.oublierTout();
    effacerSimulation();
    effacerSimulationPer();
  }
}
