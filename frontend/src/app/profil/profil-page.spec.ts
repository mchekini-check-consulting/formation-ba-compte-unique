import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { EMPTY, of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { FonctionnalitesService } from '../fonctionnalites/fonctionnalites';
import { SuiviSession } from '../session/suivi-session';
import { EtatProfil, Profil, ProfilService, Reponses } from './profil';
import { ProfilPage } from './profil-page';
import { SupportsService } from '../supports/supports';
import { FiscaliteService, Situation } from '../fiscalite/fiscalite';
import { BrouillonProfil } from './brouillon-profil';
import { SouscriptionService } from '../souscription/souscription';

const REPONSES: Reponses = {
  statutMatrimonial: 'VEUF',
  situationProfessionnelle: 'RETRAITE',
  patrimoine: 'PLUS_100K',
  produitsDetenus: 'AV_EUROS',
  objectif: 'TRANSMETTRE',
  horizon: 'PLUS_8_ANS',
  reactionBaisse: 'RETIRER',
  perteAcceptable: 'AUCUNE',
  financeDurable: 'AUCUNE',
  plafondRetraiteEuros: 52000,
  plafondRetraiteAnnee: 2026,
  tmi: 30,
  anneeDepartRetraite: 2030,
};

const PROFIL: Profil = {
  version: 1,
  valideLe: '2025-11-01T09:00:00Z',
  revaliderLe: '2026-11-01T09:00:00Z',
  reponses: REPONSES,
  profilInvestisseur: 'PRUDENT',
  scoreInvestisseur: 1,
};

/** Situation fiscale lue par l'écran : avis importé le 12/12/2026 (4 710,60 €, 2026, 30 %). */
const AVIS: Situation = { id: 7, plafondEuros: 4710.6, anneePlafond: 2026, tmi: 30, saisieLe: '2026-12-12T09:00:00Z', origine: 'AVIS_IMPOSITION', methode: 'TEXTE' };
const fiscale = (enVigueur: Situation | null) => of({ enVigueur });

const refus = (status: number, error: unknown) => throwError(() => new HttpErrorResponse({ status, error }));

describe('ProfilPage (CU-10)', () => {
  const service = { lire: vi.fn(), valider: vi.fn(), versions: vi.fn() };
  const fiscalite = { situation: vi.fn() };
  const suivi = {
    ouvrir: vi.fn(() => of({ identifiant: 'ABC', expireDansSecondes: 600 })),
    arreter: vi.fn(),
    restant: signal<number | null>(600),
    deconnecter: vi.fn(),
  };

  beforeEach(async () => {
    for (const appel of Object.values(service)) {
      appel.mockReset();
    }
    service.lire.mockReturnValue(of<EtatProfil>({ statut: 'A_COMPLETER', profil: null }));
    service.versions.mockReturnValue(of([]));
    fiscalite.situation.mockReset().mockReturnValue(fiscale(null));
    await TestBed.configureTestingModule({
      imports: [ProfilPage],
      providers: [
        provideRouter([]),
        { provide: ProfilService, useValue: service },
        { provide: SuiviSession, useValue: suivi },
        { provide: FiscaliteService, useValue: fiscalite },
        // Lot 7 : info-bulle du plafond épargne retraite (paramètres publics).
        { provide: SupportsService, useValue: { parametresPublics: () => of({}) } },
      ],
    }).compileComponents();
  });

  async function afficher() {
    const fixture = TestBed.createComponent(ProfilPage);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const envoyer = async () => {
      page.querySelector('form')!.dispatchEvent(new Event('submit'));
      await fixture.whenStable();
    };
    return { page, envoyer, fixture };
  }

  const champ = (page: HTMLElement, id: string) => page.querySelector<HTMLInputElement | HTMLSelectElement>(`#${id}`)!;
  const fiscaux = (page: HTMLElement) => ['plafondRetraiteEuros', 'plafondRetraiteAnnee', 'tmi'].map((id) => champ(page, id).value);
  const mention = (page: HTMLElement) => page.querySelector('[data-test="origine-fiscale"]')?.textContent?.trim();

  it('CU-545 : « Importer mon avis d’imposition (PDF) » ouvre « Ma situation fiscale » sur l’import', async () => {
    TestBed.overrideProvider(FonctionnalitesService, { useValue: { etats: () => of({ 'situation-fiscale': true }) } });
    const { page } = await afficher();
    const lien = page.querySelector<HTMLAnchorElement>('[data-test="importer-avis"] a')!;
    expect(lien.textContent?.trim()).toBe("Importer mon avis d'imposition (PDF)");
    expect(lien.getAttribute('href')).toBe('/situation-fiscale?import=avis');
  });

  it('sans profil : statut « À compléter », questionnaire vide et toutes les questions affichées', async () => {
    const { page } = await afficher();

    expect(page.querySelector('[data-test="statut"]')?.textContent).toContain('À compléter');
    expect(page.querySelectorAll('select, input[type="number"]')).toHaveLength(13);
    expect((page.querySelector('#statutMatrimonial') as HTMLSelectElement).value).toBe('');
  });

  it('profil de plus de 12 mois : « À revalider » et réponses pré-remplies', async () => {
    service.lire.mockReturnValue(of<EtatProfil>({ statut: 'A_REVALIDER', profil: PROFIL }));
    service.versions.mockReturnValue(of([PROFIL]));

    const { page } = await afficher();

    expect(page.querySelector('[data-test="statut"]')?.textContent).toContain('À revalider');
    expect((page.querySelector('#statutMatrimonial') as HTMLSelectElement).value).toBe('VEUF');
    expect((page.querySelector('#plafondRetraiteEuros') as HTMLInputElement).value).toBe('52000');
    expect(page.querySelector('summary')?.textContent).toContain('Version 1 du 01/11/2025');
    expect(page.querySelector('details li')?.textContent).toBe('Statut matrimonial : Veuf(ve)');
  });

  it('valide le questionnaire, affiche le profil calculé et relit le statut', async () => {
    service.valider.mockReturnValue(of({ ...PROFIL, revaliderLe: '2027-11-24T09:00:00Z' }));
    const { page, envoyer } = await afficher();
    (page.querySelector('#statutMatrimonial') as HTMLSelectElement).value = 'MARIE';
    (page.querySelector('#consentement') as HTMLInputElement).checked = true;

    await envoyer();

    const [reponses, consentement] = service.valider.mock.calls[0];
    expect(reponses.statutMatrimonial).toBe('MARIE');
    expect(consentement).toBe(true);
    expect(page.querySelector('.message')?.textContent).toBe('Profil validé : Prudent. À revalider avant le 24/11/2027.');
    expect(service.lire).toHaveBeenCalledTimes(2);
  });

  it('affiche le refus du backend sous chaque question concernée', async () => {
    service.valider.mockReturnValue(
      refus(400, {
        message: 'Votre profil est à compléter',
        champs: { plafondRetraiteEuros: 'Saisissez le montant indiqué sur votre avis d\'imposition', consentement: 'Cochez cette case' },
      }),
    );
    const { page, envoyer } = await afficher();

    await envoyer();

    expect(page.querySelector('[role="alert"]')?.textContent).toBe('Votre profil est à compléter');
    expect(page.querySelector('#plafondRetraiteEuros')?.getAttribute('aria-invalid')).toBe('true');
    expect(page.textContent).toContain('Saisissez le montant indiqué sur votre avis d\'imposition');
    expect(page.textContent).toContain('Cochez cette case');
  });

  it('CU-570 : après un import, plafond (à l’euro inférieur), année et TMI pré-remplis avec l’origine et la date', async () => {
    fiscalite.situation.mockReturnValue(fiscale(AVIS));
    const { page, envoyer } = await afficher();
    expect(fiscaux(page)).toEqual(['4710', '2026', '30']);
    expect(mention(page)).toBe("Repris de votre avis d'imposition du 12/12/2026");
    expect(champ(page, 'anneeDepartRetraite').value).toBe('');
    service.valider.mockReturnValue(of(PROFIL));
    await envoyer();
    expect(service.valider.mock.calls[0][2]).toEqual({ id: 7 });
  });

  it('CU-570 : après une saisie manuelle, mention de la situation fiscale', async () => {
    fiscalite.situation.mockReturnValue(fiscale({ ...AVIS, origine: 'SAISIE', methode: null }));
    expect(mention((await afficher()).page)).toBe('Repris de votre situation fiscale du 12/12/2026');
  });

  it('CU-570 : profil à revalider, l’avis passe avant les anciennes réponses pour ces trois champs seulement', async () => {
    service.lire.mockReturnValue(of<EtatProfil>({ statut: 'A_REVALIDER', profil: { ...PROFIL, reponses: { ...REPONSES, plafondRetraiteEuros: 3000, tmi: 11 } } }));
    fiscalite.situation.mockReturnValue(fiscale(AVIS));
    const { page } = await afficher();
    expect(fiscaux(page)).toEqual(['4710', '2026', '30']);
    expect(champ(page, 'statutMatrimonial').value).toBe('VEUF');
    expect(champ(page, 'anneeDepartRetraite').value).toBe('2030');
  });

  it('CU-570 : questionnaire seul, sans situation enregistrée : fonctionnement inchangé, aucune mention', async () => {
    service.lire.mockReturnValue(of<EtatProfil>({ statut: 'VALIDE', profil: PROFIL }));
    fiscalite.situation.mockReturnValue(fiscale({ ...AVIS, id: null, origine: 'QUESTIONNAIRE' }));
    service.valider.mockReturnValue(of(PROFIL));
    const { page, envoyer } = await afficher();
    expect(fiscaux(page)).toEqual(['52000', '2026', '30']);
    expect(mention(page)).toBeUndefined();
    await envoyer();
    expect(service.valider.mock.calls[0][2]).toEqual({ id: null });
  });

  it('CU-570 : situation fiscale désactivée ou en erreur : profil utilisable, validé seul avec le message', async () => {
    fiscalite.situation.mockReturnValue(refus(409, { message: 'bientôt' }));
    service.valider.mockReturnValue(of({ ...PROFIL, information: "Votre situation fiscale n'a pas été mise à jour." }));
    const { page, envoyer } = await afficher();
    expect(fiscaux(page)).toEqual(['', '', '']);
    await envoyer();
    expect(service.valider.mock.calls[0][2]).toBeNull();
    expect(page.querySelector('.message')?.textContent).toContain('Profil validé : Prudent.');
    expect(page.querySelector('[data-test="information"]')?.textContent?.trim()).toBe("Votre situation fiscale n'a pas été mise à jour.");
  });

  it('CU-570 : situation changée depuis l’ouverture : message, nouvelles valeurs affichées, autres réponses gardées', async () => {
    fiscalite.situation.mockReturnValue(fiscale(AVIS));
    const message = "Votre situation fiscale a changé depuis l'ouverture de cette page. Vérifiez les valeurs, puis validez à nouveau.";
    service.valider.mockReturnValue(refus(409, { message, champs: {} }));
    const { page, envoyer } = await afficher();
    champ(page, 'statutMatrimonial').value = 'MARIE';
    champ(page, 'tmi').value = '41';
    fiscalite.situation.mockReturnValue(fiscale({ ...AVIS, id: 8, plafondEuros: 6000 }));
    await envoyer();
    expect(page.querySelector('[role="alert"]')?.textContent).toBe(message);
    expect(fiscaux(page)).toEqual(['6000', '2026', '30']);
    expect(champ(page, 'statutMatrimonial').value).toBe('MARIE');
    service.valider.mockReturnValue(of(PROFIL));
    await envoyer();
    expect(service.valider.mock.calls[1][2]).toEqual({ id: 8 });
  });

  describe('CU-570 : réponses commencées avant un import', () => {
    async function commencerPuisImporter() {
      const { page, fixture } = await afficher();
      champ(page, 'objectif').value = 'RETRAITE';
      champ(page, 'plafondRetraiteEuros').value = '1500';
      page.querySelector('[data-test="importer-avis"]')!.dispatchEvent(new Event('click', { bubbles: true }));
      fixture.destroy();
    }

    it('avis enregistré : réponses gardées, valeurs de l’avis dans les trois champs, consentement à recocher', async () => {
      await commencerPuisImporter();
      fiscalite.situation.mockReturnValue(fiscale(AVIS));
      const { page } = await afficher();
      expect(champ(page, 'objectif').value).toBe('RETRAITE');
      expect(fiscaux(page)).toEqual(['4710', '2026', '30']);
      expect((page.querySelector('#consentement') as HTMLInputElement).checked).toBe(false);
    });

    it('aucun avis enregistré : les trois champs gardent la saisie, sans mention', async () => {
      fiscalite.situation.mockReturnValue(fiscale(AVIS));
      await commencerPuisImporter();
      const { page } = await afficher();
      expect(fiscaux(page)).toEqual(['1500', '2026', '30']);
      expect(mention(page)).toBeUndefined();
    });

    it('profil validé ensuite : le brouillon est oublié', async () => {
      const { page, envoyer } = await afficher();
      page.querySelector('[data-test="importer-avis"]')!.dispatchEvent(new Event('click', { bubbles: true }));
      service.valider.mockReturnValue(of(PROFIL));
      await envoyer();
      expect(TestBed.inject(BrouillonProfil).reprendre('ABC')).toBeNull();
    });

    it('autre cliente, ou brouillon effacé : rien n’est repris', async () => {
      await commencerPuisImporter();
      suivi.ouvrir.mockReturnValueOnce(of({ identifiant: 'AUTRE', expireDansSecondes: 600 }));
      expect(champ((await afficher()).page, 'objectif').value).toBe('');
      await commencerPuisImporter();
      TestBed.inject(BrouillonProfil).oublier();
      expect(champ((await afficher()).page, 'objectif').value).toBe('');
    });
  });

  it('CU-570 : pendant une souscription, le lien d’import garde le produit ; validé seul, la cliente lit le message puis continue', async () => {
    TestBed.overrideProvider(ActivatedRoute, { useValue: { snapshot: { queryParamMap: convertToParamMap({ produit: 'PER' }) } } });
    TestBed.overrideProvider(FonctionnalitesService, { useValue: { etats: () => of({ 'situation-fiscale': true }) } });
    TestBed.overrideProvider(SouscriptionService, { useValue: { etat: () => EMPTY } });
    service.valider.mockReturnValue(of({ ...PROFIL, information: 'Non mise à jour.' }));
    const { page, envoyer } = await afficher();
    expect(page.querySelector('[data-test="importer-avis"] a')?.getAttribute('href')).toBe('/situation-fiscale?import=avis&produit=PER');
    const aller = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    await envoyer();
    expect(aller).not.toHaveBeenCalled();
    expect(page.querySelector('[data-test="continuer"]')?.getAttribute('href')).toBe('/decouvrir?produit=PER');
    service.valider.mockReturnValue(of(PROFIL));
    await envoyer();
    expect(aller).toHaveBeenCalledWith(['/decouvrir'], { queryParams: { produit: 'PER' } });
  });

  it('message compréhensible si le service ne répond pas', async () => {
    service.valider.mockReturnValue(refus(500, null));
    const { page, envoyer } = await afficher();
    await envoyer();
    expect(page.querySelector('[role="alert"]')?.textContent).toContain('momentanément indisponible');

    service.lire.mockReturnValue(refus(503, null));
    const { page: indisponible } = await afficher();
    expect(indisponible.querySelector('form')).toBeNull();
    expect(indisponible.textContent).toContain('momentanément indisponible');
  });
});
