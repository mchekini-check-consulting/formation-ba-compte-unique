import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Route, provideRouter } from '@angular/router';
import { Espace } from '../espace/espace';
import { MENU, menuDeLEspace } from '../espace/gabarit-espace';
import { PAGES_PUBLIQUES, routes } from '../app.routes';
import { FONCTIONNALITES, Fonctionnalite } from './fonctionnalites';

// Lot 3 (PO, 27/11/2026) : test automatique des liens, dans la chaîne d'intégration (un échec bloque la fusion).
// Il échoue si un bouton « Disponible » ne mène à aucune page (« Cette page n'existe pas », CU-711), si une page de la
// cliente n'est reliée à aucun bouton du menu, ou si un bouton reste « Bientôt » alors que sa fonctionnalité est livrée.

const ESPACE = routes.find((r) => r.children)!;
// CU-711 : « ** » est l'adresse inconnue, pas une page.
const PAGES_CLIENTE = ESPACE.children!.map((r) => r.path!).filter((p) => p !== '**');
const DEFINIES = [...PAGES_PUBLIQUES.map((r: Route) => r.path!), ...PAGES_CLIENTE];

/** Une adresse mène à une page définie (et non à « Cette page n'existe pas »). */
function pageDefinie(adresse: string): boolean {
  const chemin = adresse.split(/[?#]/)[0].replace(/^\//, '');
  return DEFINIES.some((p) => p === chemin || new RegExp(`^${p.replace(/:[^/]+/g, '[^/]+')}$`).test(chemin));
}

/** Fonctionnalités sans page à ce jour : leur bouton reste « Bientôt » même si leur interrupteur était activé. */
const SANS_PAGE = Object.entries(FONCTIONNALITES as Record<string, Fonctionnalite>).filter(([, f]) => !f.lien).map(([cle]) => cle);

describe('Liens et boutons des pages connectées (lot 3)', () => {
  it('chaque entrée du menu unique mène à une page définie', () => {
    for (const entree of MENU.flatMap((r) => (r.lien ? [r.lien] : (r.entrees ?? [])))) {
      expect(pageDefinie(entree.lien), entree.libelle).toBe(true);
    }
  });

  it('chaque page de la cliente est reliée au menu (sauf le détail d’un compte, ouvert depuis Mes comptes, le parcours de souscription et la copie d’un document signé)', () => {
    // CU-354 : « Mon patrimoine » mène à /patrimoine quand son interrupteur est activé.
    const relies = new Set(menuDeLEspace(true).flatMap((r) => (r.lien ? [r.lien] : (r.entrees ?? []))).map((e) => e.lien.replace(/^\//, '')));
    // Parcours : Découvrir puis Souscrire s'ouvrent depuis les cartes « Souscrire » de Produits à souscrire.
    // AV-09 / PER-10 : « Suivre mon contrat » s'ouvre depuis la ligne du contrat (Mes contrats).
    // AV-03 / PER-05 : « Verser » s'ouvre depuis la ligne du contrat, l'action rapide « Verser » et /gestion.
    // CU-34 : la copie d'un document signé s'ouvre depuis « Consulter » dans Mes documents (rubrique du menu).
    // PER-08 : « Ma situation fiscale » s'ouvre depuis le suivi d'un PER, les récapitulatifs et « Mon profil ».
    // CU-355 : « Simuler un crédit » s'ouvre depuis les boutons de la rubrique Simulateurs et de la carte Crédits.
    // Menu Livret A (16/12/2026) : le parcours d'ouverture s'ouvre depuis « Livret A » (présentation) et les cartes de l'accueil.
    // CU-548 : « Simuler mon assurance vie » s'ouvre depuis la rubrique Simulateurs et le lien « Simuler » de Découvrir.
    // AV-08 / PER-12 : « Arbitrer » s'ouvre depuis la ligne du contrat (Mes contrats).
    // AV-11 : « Racheter » s'ouvre depuis la ligne d'une assurance vie (Mes contrats).
    // CU-343 / CU-620 : « Bénéficiaires en cas de décès » s'ouvre depuis la ligne du contrat (Mes contrats).
    // CU-589 : « Simuler mon prêt immobilier » s'ouvre depuis la rubrique Simulateurs.
    // CU-599 : « Découvrir le prêt immobilier » s'ouvre depuis la carte « Crédit immobilier » de la rubrique Crédits.
    // CU-600 : le dossier de prêt immobilier s'ouvre depuis la même carte et depuis « Découvrir le prêt immobilier ».
    const horsMenu = ['dossier-pret-immobilier', 'decouvrir-pret-immobilier', 'comptes/:id', 'produit', 'decouvrir', 'souscrire', 'suivi', 'versement-libre', 'arbitrage', 'rachat', 'beneficiaires-deces', 'documents/:reference', 'situation-fiscale', 'mon-livret-a', 'livret-a', 'simulateur-credit', 'situation-financiere', 'simulateur-assurance-vie', 'simulateur-per', 'simulateur-credit-immobilier'];
    for (const page of PAGES_CLIENTE.filter((p) => !horsMenu.includes(p))) {
      expect(relies.has(page), `/${page}`).toBe(true);
    }
  });

  it('une fonctionnalité livrée mène à une page définie ; les fonctionnalités sans page sont connues', () => {
    for (const [cle, f] of Object.entries(FONCTIONNALITES as Record<string, Fonctionnalite>)) {
      if (f.lien) {
        expect(pageDefinie(f.lien), cle).toBe(true);
      }
    }
    expect(SANS_PAGE).toHaveLength(19);
  });

  describe('accueil de l’espace', () => {
    async function ouvrir(etats: Record<string, boolean>) {
      TestBed.configureTestingModule({
        imports: [Espace],
        providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
      });
      const fixture = TestBed.createComponent(Espace);
      const http = TestBed.inject(HttpTestingController);
      http.expectOne({ method: 'POST', url: '/api/backend/connexion/session/activite' }).flush({ identifiant: 'ABC', expireDansSecondes: 600 });
      http.expectOne('/api/backend/comptes').flush([]);
      http.expectOne('/api/backend/profil').flush({ statut: 'VALIDE', profil: null });
      http.expectOne('/api/backend/catalogue/parametres-publics').flush({ fraisUcPct: {}, fondsEurosAv: { tauxBrutVisePct: null, dateMiseAJour: null, fraisGestionPct: null } });
      http.expectOne('/api/backend/gestion/contrats').flush([{ produit: 'PER', numeroContrat: 'PER-1', ouvertLe: '2026-11-27T10:00:00Z', mode: 'PILOTEE', profil: 'PRUDENT' }]);
      http.expectOne('/api/backend/livret-a/demande').flush({ demande: null });
      http.expectOne('/api/backend/suivi/contrats').flush([]);
      fixture.detectChanges();
      await fixture.whenStable();
      http.expectOne('/api/backend/fonctionnalites').flush(etats);
      fixture.detectChanges();
      await fixture.whenStable();
      return fixture.nativeElement as HTMLElement;
    }

    it('tous les liens mènent à une page définie ou à une rubrique de la page ; aucun bouton ne reste sans action', async () => {
      const page = await ouvrir({});
      for (const lien of page.querySelectorAll<HTMLAnchorElement>('a[href]')) {
        const href = lien.getAttribute('href')!;
        if (href.startsWith('#')) {
          expect(page.querySelector(href), href).not.toBeNull();
        } else {
          expect(pageDefinie(href), href).toBe(true);
        }
      }
      // Un bouton est soit un bouton de fonctionnalité « Bientôt », soit un bouton d'action de la page.
      for (const bouton of page.querySelectorAll('button')) {
        expect(bouton.getAttribute('data-etat') ?? 'action', bouton.textContent ?? '').not.toBe('');
      }
    });

    it('interrupteurs désactivés : tous les boutons de fonctionnalité sont « Bientôt », désactivés, sans lien', async () => {
      const page = await ouvrir({});
      const boutons = [...page.querySelectorAll<HTMLElement>('[data-fonctionnalite]')];
      expect(boutons.length).toBeGreaterThanOrEqual(20);
      for (const b of boutons) {
        expect(b.getAttribute('data-etat'), b.getAttribute('data-fonctionnalite')!).toBe('bientot');
        expect(b.getAttribute('aria-disabled')).toBe('true');
        expect(b.tagName).toBe('BUTTON');
        expect(b.textContent).toContain('Bientôt');
      }
    });

    it('CU-589 : « Simuler mon projet » du crédit immobilier suit simulateur-credit-immo, les deux autres cartes simulateur-credit', async () => {
      const cartes = async (etats: Record<string, boolean>) => {
        TestBed.resetTestingModule();
        const page = await ouvrir(etats);
        const boutons = [...page.querySelectorAll('#credits .card')].map((c) => [...c.querySelectorAll('[data-fonctionnalite]')].find((b) => b.textContent!.includes('Simuler mon projet'))!);
        const rubrique = page.querySelector('#simulateurs [data-fonctionnalite="simulateur-credit-immo"]')!;
        return [...boutons, rubrique].map((b) => b.getAttribute('href') ?? b.getAttribute('data-etat'));
      };
      expect(await cartes({ 'simulateur-credit-immo': true })).toEqual(['/simulateur-credit-immobilier', 'bientot', 'bientot', '/simulateur-credit-immobilier']);
      expect(await cartes({ 'simulateur-credit': true })).toEqual(['bientot', '/simulateur-credit', '/simulateur-credit', 'bientot']);
    });

    it('CU-599 : « Découvrir » sur la seule carte « Crédit immobilier », « Bientôt » si l’interrupteur est désactivé', async () => {
      const liens = async (etats: Record<string, boolean>) => {
        TestBed.resetTestingModule();
        const page = await ouvrir(etats);
        return [...page.querySelectorAll('#credits [data-fonctionnalite]')].filter((b) => b.textContent!.trim().startsWith('Découvrir')).map((b) => b.getAttribute('href') ?? b.getAttribute('data-etat'));
      };
      expect(await liens({ 'simulateur-credit-immo': true })).toEqual(['/decouvrir-pret-immobilier']);
      expect(await liens({})).toEqual(['bientot']);
    });

    it('interrupteurs activés : un bouton n’est « Bientôt » que si sa fonctionnalité n’a pas encore de page', async () => {
      const page = await ouvrir(Object.fromEntries(Object.keys(FONCTIONNALITES).map((cle) => [cle, true])));
      for (const b of page.querySelectorAll<HTMLElement>('[data-fonctionnalite]')) {
        const cle = b.getAttribute('data-fonctionnalite')!;
        expect(b.getAttribute('data-etat'), cle).toBe(SANS_PAGE.includes(cle) ? 'bientot' : 'disponible');
      }
    });
  });
});
