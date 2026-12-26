import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { of } from 'rxjs';
import { sessionFermee } from '../session/session-fermee';
import { SuiviSession } from '../session/suivi-session';
import { MesComptes } from './mes-comptes';

describe('MesComptes', () => {
  let http: HttpTestingController;
  // CU-17 : suivi de la session simulé (testé dans suivi-session.spec.ts).
  const suivi = {
    ouvrir: vi.fn(() => of({ identifiant: 'ABC', expireDansSecondes: 600 })),
    arreter: vi.fn(),
    deconnecter: vi.fn(),
    restant: signal<number | null>(600),
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [MesComptes],
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([sessionFermee])),
        provideHttpClientTesting(),
        { provide: SuiviSession, useValue: suivi },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function afficher(reponse: unknown, options?: { status: number; statusText: string }, suiviActif = true) {
    const fixture = TestBed.createComponent(MesComptes);
    http.expectOne('/api/backend/fonctionnalites').flush({ 'suivi-contrat': suiviActif });
    const requete = http.expectOne('/api/backend/mes-comptes');
    expect(requete.request.withCredentials).toBe(true);
    requete.flush(reponse as never, options);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  const carte = (type: string, id: string, modif: object = {}) => ({
    type, id, reference: id, montant: 0, statut: null, misAJourLe: null, dateValeur: null, enCoursInvestissement: null, ouvertLe: null, ...modif,
  });
  const COURANT = carte('COMPTE_COURANT', '5', { reference: 'FR76 •••• •••• 0105', statut: 'ACTIF', montant: 1240.5, misAJourLe: '2026-12-18T23:30:00Z' });
  const LIVRET = carte('LIVRET_A', 'LA-1', { montant: 4000, misAJourLe: '2026-12-18T08:05:00Z' });
  const contrat = (type: string, id: string, modif: object = {}) => carte(type, id, { montant: 250, dateValeur: '2026-12-17', ouvertLe: '2026-12-03', ...modif });
  const vue = (cartes: object[], modif: object = {}) => ({ cartes, livretAIndisponible: false, contratsIndisponibles: false, ...modif });
  const lire = (e: Element | null) => e?.textContent?.replace(/[\s ]+/g, ' ').trim();
  const cartes = (page: HTMLElement) => [...page.querySelectorAll('.card.compte')];

  it('CU-709 : une carte par produit, deux assurances vie comprises, avec numéro, montant, date et lien vers sa page', async () => {
    const page = await afficher(vue([COURANT, LIVRET, contrat('AV', 'AV-1'), contrat('AV', 'AV-2', { montant: 700, enCoursInvestissement: 100 }), contrat('PER', 'PER-1', { montant: 2000 })]));
    expect(cartes(page).map((c) => lire(c.querySelector('h2')))).toEqual(['Compte courant', 'Livret A', 'Assurance vie', 'Assurance vie', 'Plan d’épargne retraite (PER)']);
    expect(cartes(page).map((c) => c.getAttribute('href'))).toEqual([
      '/comptes/5?comptes=produit-COMPTE_COURANT-5', '/mon-livret-a?comptes=produit-LIVRET_A-LA-1', '/suivi?contrat=AV-1&comptes=produit-AV-AV-1',
      '/suivi?contrat=AV-2&comptes=produit-AV-AV-2', '/suivi?contrat=PER-1&comptes=produit-PER-PER-1',
    ]);
    expect(cartes(page).map((c) => lire(c.querySelector('[data-test="montant"]')))).toEqual(['1 240,50 €', '4 000,00 €', '250,00 €', '700,00 €', '2 000,00 €']);
    expect(cartes(page).map((c) => lire(c.querySelector('[data-test="date"]')))).toEqual([
      'Mis à jour le 19/12/2026 à 00:30', 'Mis à jour le 18/12/2026 à 09:05', 'valeur au 17/12', 'valeur au 17/12', 'valeur au 17/12',
    ]);
    expect(lire(cartes(page)[0].querySelector('.reference'))).toBe('FR76 •••• •••• 0105');
    expect(lire(cartes(page)[2].querySelector('.reference'))).toBe('AV-1, ouverte le 03/12/2026');
    expect(lire(cartes(page)[4].querySelector('.reference'))).toBe('PER-1, ouvert le 03/12/2026');
    expect(cartes(page).map((c) => lire(c.querySelector('[data-test="en-cours"]')))).toEqual([undefined, undefined, undefined, '+ 100,00 € en cours d’investissement', undefined]);
    expect(page.querySelector('[role="alert"]')).toBeNull();
  });

  it('CU-709 : compte courant seul à 0 € : une carte, aucun autre produit', async () => {
    const page = await afficher(vue([{ ...COURANT, montant: 0 }]));
    expect(cartes(page)).toHaveLength(1);
    expect(lire(page.querySelector('[data-test="montant"]'))).toBe('0,00 €');
    expect(page.textContent).not.toMatch(/Livret A|PER|Assurance vie/);
  });

  it('CU-709 : un seul PER illisible : sa carte garde son numéro et son lien, les autres leur montant', async () => {
    const page = await afficher(vue([COURANT, contrat('AV', 'AV-1'), contrat('PER', 'PER-1', { montant: null, dateValeur: null })]));
    expect(page.querySelectorAll('[data-test="montant-indisponible"]')).toHaveLength(1);
    const per = cartes(page)[2];
    expect(lire(per.querySelector('[data-test="montant-indisponible"]'))).toBe('Montant momentanément indisponible');
    expect(lire(per)).toContain('PER-1, ouvert le 03/12/2026');
    expect(per.querySelector('[data-test="montant"], [data-test="date"]')).toBeNull();
    expect(per.getAttribute('href')).toContain('/suivi?contrat=PER-1');
  });

  it('CU-709 : Livret A ou contrats illisibles : message, sans dire que la cliente en a ; les autres cartes restent', async () => {
    const page = await afficher(vue([COURANT], { livretAIndisponible: true, contratsIndisponibles: true }));
    expect(lire(page.querySelector('[data-test="livret-indisponible"]'))).toBe('Les informations du Livret A sont momentanément indisponibles.');
    expect(lire(page.querySelector('[data-test="contrats-indisponibles"]'))).toBe("Vos contrats d'assurance vie et PER sont momentanément indisponibles.");
    expect(cartes(page)).toHaveLength(1);
  });

  it('CU-709 : suivi du contrat désactivé : carte du contrat sans lien, le compte garde le sien', async () => {
    const page = await afficher(vue([COURANT, contrat('AV', 'AV-1')]), undefined, false);
    expect(cartes(page).map((c) => c.tagName)).toEqual(['A', 'DIV']);
    expect(lire(cartes(page)[1])).toContain('250,00 €');
  });

  it("s'affiche comme une page du gabarit de l'espace (lot 2)", async () => {
    const page = await afficher(vue([COURANT]));
    expect(page.querySelector('.page h1.titre')?.textContent).toBe('Mes comptes');
    expect(page.querySelector('.card.compte .tag')?.className).toContain('t-mint');
  });

  it('distingue un compte clôturé, à 0 € et sans date', async () => {
    const page = await afficher(vue([{ ...COURANT, statut: 'CLOTURE', montant: 0, misAJourLe: null }]));
    expect(page.querySelector('.card.compte .tag')?.className).toContain('t-blue');
    expect(lire(page.querySelector('[data-test="montant"]'))).toBe('0,00 €');
    expect(page.querySelector('[data-test="date"]')).toBeNull();
  });

  it("invite à ouvrir un compte quand la cliente n'en a pas, sans message d'erreur", async () => {
    const page = await afficher(vue([]));
    expect(page.textContent).toContain("Vous n'avez pas encore de compte.");
    expect(page.textContent).toContain('Ouvrir mon compte');
    expect(page.querySelector('[role="alert"]')).toBeNull();
  });

  it('renvoie vers la connexion si la cliente n’est pas connectée', async () => {
    const navigation = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const page = await afficher('', { status: 401, statusText: 'Unauthorized' });
    expect(navigation).toHaveBeenCalledWith(['/connexion'], {});
    expect(page.textContent).not.toContain('momentanément indisponibles');
  });

  // CU-169 : session révoquée ou expirée côté serveur.
  it('renvoie vers la connexion avec « Session expirée » si la session a été fermée', async () => {
    const navigation = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    await afficher({ motif: 'EXPIREE' }, { status: 401, statusText: 'Unauthorized' });
    expect(navigation).toHaveBeenCalledWith(['/connexion'], { queryParams: { motif: 'session_expiree' } });
  });

  it('affiche un message en cas de panne, sans renvoyer vers la connexion', async () => {
    const navigation = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const page = await afficher('', { status: 500, statusText: 'Erreur' });
    expect(page.textContent).toContain('Vos comptes sont momentanément indisponibles.');
    expect(navigation).not.toHaveBeenCalled();
  });

  it("compte l'ouverture de la page comme une action et arrête le suivi en la quittant (CU-17)", async () => {
    suivi.ouvrir.mockClear();
    suivi.arreter.mockClear();
    const fixture = TestBed.createComponent(MesComptes);
    http.expectOne('/api/backend/fonctionnalites').flush({});
    http.expectOne('/api/backend/mes-comptes').flush(vue([]));
    expect(suivi.ouvrir).toHaveBeenCalledTimes(1);
    fixture.destroy();
    expect(suivi.arreter).toHaveBeenCalledTimes(1);
  });
});
