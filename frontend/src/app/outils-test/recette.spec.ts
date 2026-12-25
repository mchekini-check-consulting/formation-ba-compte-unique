import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Type } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { routes } from '../app.routes';
import { FonctionnalitesService } from '../fonctionnalites/fonctionnalites';
import { AdequationTest } from './adequation-test';
import { BackOfficeTest } from './back-office-test';
import { ClientesTest } from './clientes-test';
import { ControlePpe } from './controle-ppe';
import { FraisMandatTestPage } from './frais-mandat-test';
import { JournalRecettePage } from './journal-recette';
import { PanneVersement } from './panne-versement';
import { ParametresTestPage } from './parametres-test';
import { PpeTest } from './ppe-test';
import { enEuros, nombreSaisi } from './recette';
import { PAGES_DE_TEST, SommaireTest } from './sommaire-test';
import { VersementRepartiTest } from './versement-reparti';

const T = '/api/backend/test';

async function ouvrir<C>(composant: Type<C>) {
  TestBed.configureTestingModule({ imports: [composant], providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(composant);
  const rafraichir = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };
  await rafraichir();
  const page = fixture.nativeElement as HTMLElement;
  const http = TestBed.inject(HttpTestingController);
  // CU-545 : /test/parametres affiche aussi le barème de l'impôt (testé dans fiscalite-test.spec.ts).
  const baremes = http.match((q) => q.url === T + '/fiscalite/bareme');
  baremes.forEach((r) => r.flush([]));
  // CU-374 : /test/parametres affiche aussi le taux d'usure (testé dans taux-usure-test.spec.ts).
  const usure = http.match((q) => q.url === T + '/taux-usure');
  usure.forEach((r) => r.flush({ tauxPct: 8, tauxOfficielPct: 8, tauxDeTest: false, modifiable: true }));
  // CU-355 : et les taux du crédit (testés dans taux-credit-test.spec.ts).
  const credit = http.match((q) => q.url === T + '/taux-credit');
  credit.forEach((r) => r.flush({ enVigueur: { tauxNominalPct: 5.5, tauxAssurancePct: 0.3 }, produit: { tauxNominalPct: 5.5, tauxAssurancePct: 0.3 }, tauxDeTest: false, modifiable: true }));
  // CU-584 : et les barèmes de crédit (testés dans baremes-credit-test.spec.ts).
  const baremesCredit = http.match((q) => q.url === T + '/baremes-credit');
  baremesCredit.forEach((r) => r.flush([]));
  // TECH-18 : et le calendrier des jours non ouvrés (testé dans jours-non-ouvres-test.spec.ts).
  const calendrier = http.match((q) => q.url === T + '/calendrier');
  calendrier.forEach((r) => r.flush([]));
  // CU-548 / CU-549 : et les paramètres datés du simulateur d'assurance vie (testés dans simulateur-av-test.spec.ts).
  const simulateurAv = http.match((q) => q.url === T + '/simulateur-av' || q.url === T + '/simulateur-per');
  simulateurAv.forEach((r) => r.flush({ fiscalite: [], simulateur: [] }));
  if (baremes.length || usure.length || credit.length || calendrier.length || simulateurAv.length) {
    await rafraichir();
  }
  const repondre = async (url: string, corps: object, statut = 200) => {
    const r = http.expectOne((q) => q.url === T + url);
    expect(r.request.withCredentials).toBe(false);
    r.flush(corps, statut === 200 ? undefined : { status: statut, statusText: 'Refus' });
    await rafraichir();
    return r.request;
  };
  const cliquer = async (selecteur: string) => {
    page.querySelector<HTMLElement>(selecteur)!.click();
    await rafraichir();
  };
  const cliente = async (identifiant: string) => {
    page.querySelector<HTMLInputElement>('[data-test="cliente"] input')!.value = identifiant;
    page.querySelector('[data-test="cliente"]')!.dispatchEvent(new Event('submit'));
    await rafraichir();
  };
  const alerte = () => page.querySelector('[role=alert]')?.textContent?.trim();
  return { fixture, page, http, repondre, cliquer, cliente, rafraichir, alerte };
}

// Outils de recette (PO, 30/11/2026), sans session.
describe('Outils de recette', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());

  it('sommaire /test : 12 parcours ; chaque lien est une page existante', async () => {
    const { page } = await ouvrir(SommaireTest);
    expect([...page.querySelectorAll('[data-test="pages"] h2')].map((h) => h.textContent)).toEqual([
      'Ouverture de compte', 'Connexion', 'Livret A', 'Virements et bénéficiaires', 'Souscription PER et assurance vie', 'Mon patrimoine',
      'Prêt immobilier', 'Gestion et supports', 'Situation fiscale (PER)', 'Placements (ordres, exécution, positions)', 'Paramètres et date métier', 'Journaux',
    ]);
    const chemins = routes.map((r) => '/' + r.path);
    for (const p of PAGES_DE_TEST.flatMap((g) => g.pages)) {
      expect(chemins).toContain(p.lien);
    }
  });

  it('chaque page /test, sommaire compris, est gardée par « Outils de test »', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), { provide: FonctionnalitesService, useValue: { etats: () => of({}) } }] });
    const pages = routes.filter((r) => r.path === 'test' || r.path?.startsWith('test/'));
    expect(pages.length).toBeGreaterThan(18);
    expect(pages.every((r) => r.canActivate?.length === 1)).toBe(true);
  });

  it.each(routes.filter((r) => r.path === 'test' || r.path?.startsWith('test/')).map((r) => ['/' + r.path, r] as const))(
    '%s s’ouvre sans session : aucun appel de session, aucun cookie envoyé',
    async (_, route) => {
      const composant = (route.component ?? (await route.loadComponent!())) as Type<unknown>;
      const data = route.data ?? {};
      TestBed.configureTestingModule({
        imports: [composant],
        providers: [
          provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
          { provide: ActivatedRoute, useValue: { data: of(data), fragment: of(null), snapshot: { data, fragment: null } } },
        ],
      });
      const fixture = TestBed.createComponent(composant);
      fixture.detectChanges();
      await fixture.whenStable();
      expect((fixture.nativeElement as HTMLElement).querySelector('h1')).not.toBeNull();
      for (const r of TestBed.inject(HttpTestingController).match(() => true)) {
        expect(r.request.url).not.toContain('/connexion');
        expect(r.request.withCredentials).toBe(false);
      }
    },
  );

  it('CU-467 : grille et quota modifiés, saisie invalide refusée, retour aux valeurs par défaut', async () => {
    const donnees = {
      grille: [
        { id: 12, profil: 'DYNAMIQUE', anneesMin: 10, partMinFaibleRisquePct: 10, partMinNonCotePct: 8, partFondsEurosPct: 25, defautFaibleRisquePct: 10, defautNonCotePct: 8, defautFondsEurosPct: 25 },
        { id: 13, profil: 'PRUDENT', anneesMin: 0, partMinFaibleRisquePct: 90, partMinNonCotePct: 0, partFondsEurosPct: 75, defautFaibleRisquePct: null, defautNonCotePct: null, defautFondsEurosPct: null },
      ],
      quotas: [{ profil: 'DYNAMIQUE', partMinNonCotePct: 8, partFondsEurosPct: 25, defautNonCotePct: 8, defautFondsEurosPct: 25 }, { profil: 'PRUDENT', partMinNonCotePct: 0, partFondsEurosPct: 75, defautNonCotePct: null, defautFondsEurosPct: null }],
    };
    const { page, http, repondre, cliquer, alerte } = await ouvrir(ParametresTestPage);
    await repondre('/tarifs', []);
    await repondre('/gestion', donnees);
    expect(page.querySelector('[data-test="grille"] tbody tr')!.textContent).toContain('10 % et 8 %, fonds en euros 25 %');
    // CU-544 scénario 6 : part du fonds en euros lue et modifiable (PER et assurance vie).
    expect(page.querySelector<HTMLInputElement>('[data-test="grille"] input[aria-label="Fonds en euros, Dynamique, 10 ans"]')?.value).toBe('25');
    expect(page.querySelector<HTMLInputElement>('[data-test="quotas"] input[aria-label="Fonds en euros, Prudent"]')?.value).toBe('75');
    expect(page.querySelector('[data-test="quotas"] tbody tr')!.textContent).toContain('8 %, fonds en euros 25 %');
    const champ = (n: number) => page.querySelectorAll<HTMLInputElement>('[data-test="grille"] input')[n];
    champ(0).value = 'abc';
    await cliquer('[data-test="grille"] button');
    expect(alerte()).toContain('pourcentage entre 0 et 100');
    champ(0).value = '25';
    champ(1).value = '12,5';
    champ(2).value = '30';
    await cliquer('[data-test="grille"] button');
    expect((await repondre('/gestion/grille/12', {})).body).toEqual({ partMinFaibleRisquePct: 25, partMinNonCotePct: 12.5, partFondsEurosPct: 30 });
    await repondre('/tarifs', []);
    await repondre('/gestion', donnees);
    expect(page.querySelector('[role=status]')?.textContent).toContain('Grille modifiée');
    page.querySelector<HTMLInputElement>('[data-test="quotas"] input')!.value = 'x';
    await cliquer('[data-test="quotas"] button');
    expect(alerte()).toContain('pourcentage');
    page.querySelector<HTMLInputElement>('[data-test="quotas"] input')!.value = '10';
    await cliquer('[data-test="quotas"] button');
    expect((await repondre('/gestion/quotas/DYNAMIQUE', { message: 'Refus du serveur' }, 400)).body).toEqual({ partMinNonCotePct: 10, partFondsEurosPct: 25 });
    expect(alerte()).toBe('Refus du serveur');
    await cliquer('[data-test="defaut"]');
    await repondre('/gestion/valeurs-par-defaut', donnees);
    await repondre('/tarifs', []);
    await repondre('/gestion', donnees);
    expect(page.querySelector('[role=status]')?.textContent).toContain('valeurs par défaut');
    http.verify();
  });

  it('GL-01 (CU-525) : minimum par support de la gestion libre modifié sans changer le code, saisie invalide refusée', async () => {
    const donnees = { grille: [], quotas: [], gestionLibre: { minimumParSupport: 50, defautMinimumParSupport: 50 } };
    const { page, http, repondre, cliquer, alerte } = await ouvrir(ParametresTestPage);
    await repondre('/tarifs', []);
    await repondre('/gestion', donnees);
    expect(page.querySelector('[data-test="minimum-par-support"]')?.textContent).toContain('valeur par défaut : 50 €');
    const champ = page.querySelector<HTMLInputElement>('[data-test="minimum-par-support"] input')!;
    champ.value = 'cinquante';
    await cliquer('[data-test="minimum-par-support"] button');
    expect(alerte()).toContain('montant en euros');
    champ.value = '70';
    await cliquer('[data-test="minimum-par-support"] button');
    expect((await repondre('/gestion/gestion-libre', {})).body).toEqual({ minimumParSupport: 70 });
    await repondre('/tarifs', []);
    await repondre('/gestion', donnees);
    expect(page.querySelector('[role=status]')?.textContent).toContain('Minimum par support modifié');
    http.verify();
  });

  it('CU-467 : page indisponible', async () => {
    const { repondre, alerte } = await ouvrir(ParametresTestPage);
    await repondre('/tarifs', {}, 404);
    await repondre('/gestion', {}, 404);
    expect(alerte()).toContain('indisponible');
  });

  it('CU-529 : taux d’un produit modifié pour les nouvelles souscriptions, saisie refusée, retour aux taux initiaux', async () => {
    const tarifs = [
      { produit: 'AV', version: 'AV-2026-11-25', dateEffet: '2026-11-25', taux: [{ type: 'UNITES_DE_COMPTE', tauxPct: 0.65 }, { type: 'FONDS_EUROS', tauxPct: null }] },
    ];
    const { page, repondre, cliquer, alerte } = await ouvrir(ParametresTestPage);
    const charger = async () => {
      await repondre('/tarifs', tarifs);
      await repondre('/gestion', { grille: [], quotas: [] });
    };
    await charger();
    expect(page.querySelector('h3')?.textContent).toContain('AV-2026-11-25, en vigueur depuis le 25/11/2026');
    const table = page.querySelector('[data-test="tarifs-AV"]')!;
    expect([...table.querySelectorAll('tbody tr td:nth-child(2)')].map((c) => c.textContent?.replace(/\s/g, ' '))).toEqual(['0,65 %', 'Non renseigné']);
    const champ = page.querySelector<HTMLInputElement>('[data-test="taux-AV-UNITES_DE_COMPTE"]')!;
    champ.value = 'abc';
    await cliquer('[data-test="tarifs-AV"] button');
    expect(alerte()).toContain('par exemple 0,70');
    champ.value = '0,70';
    await cliquer('[data-test="tarifs-AV"] button');
    const appel = await repondre('/tarifs/AV/UNITES_DE_COMPTE', {});
    expect([appel.method, appel.body]).toEqual(['PUT', { tauxPct: 0.7 }]);
    await charger();
    expect(page.querySelector('[role=status]')?.textContent?.replace(/\s/g, ' ')).toContain('0,70 % pour les nouvelles souscriptions');
    await cliquer('[data-test="taux-initiaux"]');
    expect((await repondre('/tarifs/valeurs-initiales', [])).method).toBe('POST');
    await charger();
    expect(page.querySelector('[role=status]')?.textContent).toContain('valeurs initiales');
  });

  it('CU-470 / CU-480 : encours, frais réels, 1,5 % à la cliente, écart à l’établissement ; calcul « test »', async () => {
    const { page, repondre } = await ouvrir(FraisMandatTestPage);
    await repondre('/gestion/frais', { contratsSousMandat: [], frais: [] });
    expect(page.querySelector('[data-test="aucun"]')).not.toBeNull();
    expect(page.querySelector<HTMLButtonElement>('[data-test="calculer"]')!.disabled).toBe(true);
    TestBed.resetTestingModule();
    const avec = await ouvrir(FraisMandatTestPage);
    const contratsSousMandat = [{ numeroContrat: 'PER-TEST-F2427778', produit: 'PER', mode: 'MANDAT', profil: 'EQUILIBRE' }];
    await avec.repondre('/gestion/frais', { contratsSousMandat, frais: [] });
    await avec.cliquer('[data-test="calculer"]');
    const calcul = { numeroContrat: 'PER-TEST-F2427778', annee: 2026, calculeLe: '2026-12-31T08:00:00+01:00', encours: 55000, tauxToutComprisPct: 1.5, fraisCliente: 825, coutReelSupports: 1450, ecartEtablissement: 625 };
    await avec.repondre('/gestion/frais/annee', { contratsSousMandat, frais: [{ ...calcul, nature: 'TEST' }, { ...calcul, nature: 'ANNUEL' }] });
    const cellules = [...avec.page.querySelectorAll('[data-test="frais"] tbody tr:first-child td')].map((c) => c.textContent);
    expect(cellules.slice(0, 7)).toEqual(['PER-TEST-F2427778', '2026', 'Test', '55 000,00 €', '1 450,00 €', '825,00 € (1,5 %)', '625,00 €']);
    expect(avec.page.querySelector('[data-test="frais"] tbody tr:last-child')!.textContent).toContain('Annuel');
    await avec.cliquer('[data-test="supprimer"]');
    await avec.cliquer('[data-test="annuler-suppression"]');
    await avec.cliquer('[data-test="supprimer"]');
    await avec.cliquer('[data-test="confirmer-suppression"]');
    const suppression = await avec.repondre('/gestion/frais', { contratsSousMandat, frais: [] });
    expect([suppression.method, suppression.params.get('contrat')]).toEqual(['DELETE', 'PER-TEST-F2427778']);
    expect(avec.page.querySelector('[data-test="frais"]')).toBeNull();
    await avec.cliquer('[data-test="calculer"]');
    await avec.repondre('/gestion/frais/annee', {}, 500);
    expect(avec.alerte()).toContain('indisponible');
  });

  it('cliente de test : créée avec le profil choisi, identifiant affiché, mot de passe effacé et jamais affiché ; refus', async () => {
    const { page, repondre, cliquer, alerte } = await ouvrir(ClientesTest);
    const secret = `Aa1!${crypto.randomUUID()}`;
    const champ = (nom: string) => page.querySelector<HTMLInputElement>(`[data-test="${nom}"]`)!;
    expect(champ('secret').type).toBe('password');
    page.querySelector<HTMLSelectElement>('[data-test="profil"]')!.value = 'EQUILIBRE';
    champ('secret').value = secret;
    champ('confirmation').value = 'autre';
    await cliquer('[data-test="creer"] button');
    await repondre('/clientes', { message: 'Les deux mots de passe ne correspondent pas.' }, 400);
    expect(alerte()).toContain('ne correspondent pas');
    champ('confirmation').value = secret;
    await cliquer('[data-test="creer"] button');
    const appel = await repondre('/clientes', { identifiant: '12345678', profil: 'EQUILIBRE', soldeCentimes: 500000 });
    expect(appel.body).toEqual({ profil: 'EQUILIBRE', motDePasse: secret, confirmation: secret });
    expect(page.querySelector('[data-test="creee"]')!.textContent).toContain('12345678');
    expect(page.querySelector('[data-test="creee"]')!.textContent).toContain('5 000,00 €');
    expect(champ('secret').value + champ('confirmation').value).toBe('');
    expect(page.textContent).not.toContain(secret);
    champ('naissance').value = '1987-04-01';
    await cliquer('[data-test="creer"] button');
    expect((await repondre('/clientes', { identifiant: '12345679', profil: 'EQUILIBRE', soldeCentimes: 500000 })).body.dateNaissance).toBe('1987-04-01');
  });

  it('CU-476 : signalements des supports non cotés', async () => {
    const { page, repondre } = await ouvrir(BackOfficeTest);
    await repondre('/gestion/signalements', [
      { numeroContrat: 'AV-TEST-17770FD7', codeIsin: 'QZ0000000868', support: 'Capital Croissance Europe', montant: 1500, niveauRisque: 6, profil: 'PRUDENT', signaleLe: '2026-11-26T21:44:05+01:00', statut: 'A_TRAITER' },
      { numeroContrat: 'AV-1', codeIsin: 'X', support: null, montant: 1, niveauRisque: 6, profil: 'PRUDENT', signaleLe: '2026-11-26T21:44:05+01:00', statut: 'TRAITE' },
    ]);
    const cellules = [...page.querySelectorAll('[data-test="signalements"] tbody tr:first-child td')].map((c) => c.textContent);
    expect(cellules).toEqual(['AV-TEST-17770FD7', 'Capital Croissance Europe (QZ0000000868)', '1 500,00 €', '6', 'Prudent', '26/11/2026 21:44', 'À traiter']);
    TestBed.resetTestingModule();
    const vide = await ouvrir(BackOfficeTest);
    await vide.repondre('/gestion/signalements', []);
    expect(vide.page.textContent).toContain('Aucun signalement');
    TestBed.resetTestingModule();
    const refusee = await ouvrir(BackOfficeTest);
    await refusee.repondre('/gestion/signalements', {}, 404);
    expect(refusee.alerte()).toContain('indisponible');
  });

  it('CU-491 : rapports d’adéquation d’une cliente', async () => {
    const { page, repondre, cliente, alerte } = await ouvrir(AdequationTest);
    await cliente('  ');
    await cliente('29559120');
    const supports = [{ codeIsin: 'A', nom: 'Support A', niveauRisque: 3 }, { codeIsin: 'B', nom: null, niveauRisque: null }];
    const requete = await repondre('/adequation', [{ proposeLe: '2026-11-30T12:00:00+01:00', produit: 'PER', profil: 'PRUDENT', nombre: 31, niveauMaximum: 3, supports }, { proposeLe: '2026-11-30T12:00:00+01:00', produit: 'AV', profil: 'AUTRE', nombre: 0, niveauMaximum: null, supports: [] }]);
    expect(requete.params.get('identifiant')).toBe('29559120');
    const ligne = page.querySelector('[data-test="rapports"] tbody tr')!.textContent;
    expect(ligne).toContain('31 supports, niveau de risque maximum 3');
    expect(ligne).toContain('Prudent');
    expect(ligne).toContain('B (retiré du catalogue)');
    await cliente('1');
    await repondre('/adequation', { message: 'Aucune cliente' }, 404);
    expect(alerte()).toBe('Aucune cliente');
    await cliente('2');
    await repondre('/adequation', []);
    expect(page.textContent).toContain('Aucun rapport');
  });

  it('CU-494 : prochain contrôle d’une cliente, par identifiant saisi', async () => {
    const { page, repondre, cliente, cliquer, alerte } = await ouvrir(ControlePpe);
    await cliente('29559120');
    await repondre('/controle-ppe', { resultat: 'NORMAL' });
    expect(page.querySelector<HTMLInputElement>('input[value="NORMAL"]')!.checked).toBe(true);
    await cliquer('input[value="PPE"]');
    expect((await repondre('/controle-ppe', { resultat: 'PPE' })).body).toEqual({ identifiant: '29559120', resultat: 'PPE' });
    expect(page.querySelector('[role=status]')?.textContent).toContain('Choix enregistré');
    await cliquer('input[value="GEL"]');
    await repondre('/controle-ppe', {}, 500);
    expect(alerte()).toContain('indisponible');
    await cliente('1');
    await repondre('/controle-ppe', { message: 'Aucune cliente' }, 404);
    expect(alerte()).toBe('Aucune cliente');
  });

  it('CU-543 : panne du prochain versement libre d’une cliente, affichée, armée puis annulée', async () => {
    const { page, repondre, cliente, cliquer, alerte } = await ouvrir(PanneVersement);
    await cliente('00000001');
    await repondre('/panne-versement', { armee: false });
    expect(page.querySelector('[data-test="etat-panne"]')?.textContent).toContain('aucune panne');
    await cliquer('[data-test="armer-panne"]');
    expect((await repondre('/panne-versement', { armee: true })).body).toEqual({ identifiant: '00000001', armee: true });
    expect(page.querySelector('[data-test="etat-panne"]')?.textContent).toContain('panne armée');
    expect(page.querySelector('[role=status]')?.textContent).toContain('Panne armée');
    await cliquer('[data-test="annuler-panne"]');
    expect((await repondre('/panne-versement', { armee: false })).body).toEqual({ identifiant: '00000001', armee: false });
    expect(page.querySelector('[role=status]')?.textContent).toContain('Panne annulée');
    await cliquer('[data-test="armer-panne"]');
    await repondre('/panne-versement', {}, 404);
    expect(alerte()).toContain('indisponible');
    await cliente('2');
    await repondre('/panne-versement', { message: 'Aucune cliente' }, 404);
    expect(alerte()).toBe('Aucune cliente');
  });

  it('/test/ppe : accorder, refuser, accord du Livret A, clôture d’une demande suspendue', async () => {
    const demande = (id: number, statut: string, plus = {}) => ({ id, cliente: '•••••120', operation: 'SOUSCRIPTION', produit: 'PER', statut, essais: 1, controleLe: '2026-11-30T12:00:00+01:00', alerteConformiteLe: null, conseillerAlerteLe: null, responsable: null, motif: null, decideLe: null, informeeLe: null, ...plus });
    const etat = {
      arretees: [demande(1, 'ATTENTE_RESPONSABLE'), demande(2, 'BLOQUE', { alerteConformiteLe: '2026-11-30T12:00:00+01:00' }), demande(3, 'EN_ATTENTE', { operation: 'PROPOSITION', conseillerAlerteLe: '2026-11-30T12:00:00+01:00', essais: 4 })],
      decisions: [demande(4, 'ACCORDE', { responsable: 'R. Test', motif: 'Fonds vérifiés', decideLe: '2026-11-30T12:05:00+01:00' })],
    };
    const { page, repondre, cliquer, alerte, rafraichir } = await ouvrir(PpeTest);
    const charger = async (e: object = etat, l: object = [{ reference: 'ci-1', cliente: '•••••277', demandeeLe: '2026-11-30T12:00:00+01:00' }]) => {
      await repondre('/ppe', e);
      await repondre('/livret-a/identite', l);
    };
    await charger();
    expect(page.querySelector('[data-test="suspendues"]')!.textContent).toContain('Bloquée (gel des avoirs)');
    expect(page.querySelector('[data-test="suspendues"]')!.textContent).toContain('Conformité');
    expect(page.querySelector('[data-test="suspendues"]')!.textContent).toContain('Conseiller');
    expect(page.querySelector('[data-test="decisions"]')!.textContent).toContain('R. Test');
    const saisir = (champ: string, valeur: string) => {
      const i = page.querySelector<HTMLInputElement>(`[data-test="${champ}"]`)!;
      i.value = valeur;
      i.dispatchEvent(new Event('input'));
    };
    saisir('responsable', 'Resp. Test');
    saisir('motif', 'Origine vérifiée');
    await rafraichir();
    await cliquer('[data-test="accorder"]');
    expect((await repondre('/ppe/1/decision', {})).body).toEqual({ accord: true, responsable: 'Resp. Test', motif: 'Origine vérifiée' });
    await charger();
    expect(page.querySelector('[role=status]')?.textContent).toBe('Demande accordée.');
    await cliquer('[data-test="refuser"]');
    await repondre('/ppe/1/decision', { message: 'Motif obligatoire' }, 400);
    expect(alerte()).toBe('Motif obligatoire');
    await cliquer('[data-test="accorder-livret-a"]');
    TestBed.inject(HttpTestingController).expectOne(T + '/livret-a/identite/ci-1/validation-responsable').flush({});
    await rafraichir();
    await charger();
    await cliquer('[data-test="clore"]');
    await repondre('/ppe/2/cloture', {});
    await charger({ arretees: [], decisions: [] }, []);
    expect(page.querySelector('[data-test="aucune"]')).not.toBeNull();
    TestBed.resetTestingModule();
    const absente = await ouvrir(PpeTest);
    await absente.repondre('/ppe', {}, 404);
    TestBed.inject(HttpTestingController).match(() => true);
    expect(absente.alerte()).toContain('indisponible');
  });

  it('/test/journal : valeurs avant et après', async () => {
    const { page, repondre } = await ouvrir(JournalRecettePage);
    await repondre('/journal', [{ modifieeLe: '2026-11-30T12:00:00+01:00', page: '/test/parametres', objet: 'Quota', avant: '8 %', apres: null }]);
    expect([...page.querySelectorAll('[data-test="journal"] tbody td')].map((c) => c.textContent)).toEqual(['30/11/2026 12:00', '/test/parametres', 'Quota', '8 %', '—']);
    TestBed.resetTestingModule();
    const vide = await ouvrir(JournalRecettePage);
    await vide.repondre('/journal', []);
    expect(vide.page.textContent).toContain('Aucune modification');
    TestBed.resetTestingModule();
    const absent = await ouvrir(JournalRecettePage);
    await absent.repondre('/journal', {}, 404);
    expect(absent.alerte()).toContain('indisponible');
  });

  it('versement réparti sur un contrat de test (CU-338)', async () => {
    const { fixture, page, repondre, rafraichir, alerte } = await ouvrir(VersementRepartiTest);
    let verse = 0;
    fixture.componentInstance.verse.subscribe(() => verse++);
    const envoyer = async (contrat: string, montant: string) => {
      const [c, m] = page.querySelectorAll<HTMLInputElement>('input');
      c.value = contrat;
      m.value = montant;
      page.querySelector('form')!.dispatchEvent(new Event('submit'));
      await rafraichir();
    };
    await envoyer('AV-TEST-1', '0');
    expect(alerte()).toContain('montant positif');
    await envoyer(' AV-TEST-1 ', '1234,56');
    const requete = await repondre('/gestion/versements', { repartition: [{ codeIsin: 'NC', montant: 98.77 }] });
    expect(requete.body).toMatchObject({ numeroContrat: 'AV-TEST-1', montant: 1234.56 });
    expect(page.querySelector('[data-test="repartition"]')!.textContent).toContain('98,77 €');
    expect(verse).toBe(1);
    await envoyer('AV-20288744', '10');
    await repondre('/gestion/versements', { message: 'Le versement réparti est réservé aux contrats de test.' }, 400);
    expect(alerte()).toContain('réservé aux contrats de test');
  });

  it('nombres et montants', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    expect([nombreSaisi('12,5'), nombreSaisi('1 000'), nombreSaisi('-1'), nombreSaisi('1,234')]).toEqual([12.5, 1000, null, null]);
    expect(enEuros(1234.5)).toBe('1 234,50 €');
  });
});
