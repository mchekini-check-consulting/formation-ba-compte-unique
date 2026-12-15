import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';
import { formaterSolde } from '../comptes/comptes';
import { SuiviSession } from '../session/suivi-session';
import { MonLivretA, SOLDE_INDISPONIBLE } from './livret-a';
import { MonLivretAPage, SANS_LIVRET_A } from './mon-livret-a';

const MON_LIVRET = '/api/backend/livret-a/mon-livret';

const LIVRET: MonLivretA = {
  numero: 'LA-0000ABCD',
  soldeCentimes: 124050,
  soldeMisAJourLe: '2026-12-04T09:00:00Z',
  ouvertLe: '2026-12-04T09:00:00Z',
  tauxPct: 1.7,
  tauxDateEffet: '2026-08-01',
  interetsAcquisCentimes: 176,
  interetsDepuis: '2026-01-01',
  plafondCentimes: 2295000,
  versableCentimes: 2170950,
  plafondAtteint: false,
};

describe('MonLivretAPage (CU-37)', () => {
  let http: HttpTestingController;
  const suivi = { ouvrir: vi.fn(() => of({ identifiant: 'ABC', expireDansSecondes: 600 })), arreter: vi.fn() };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [MonLivretAPage],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: SuiviSession, useValue: suivi }],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function afficher(reponse: unknown, options?: { status: number; statusText: string }) {
    const fixture = TestBed.createComponent(MonLivretAPage);
    const requete = http.expectOne(MON_LIVRET);
    expect(requete.request.withCredentials).toBe(true);
    requete.flush(reponse as never, options);
    await fixture.whenStable();
    fixture.detectChanges();
    return { fixture, page: fixture.nativeElement as HTMLElement };
  }

  it('affiche le solde en euros, sa mise à jour, le taux, les intérêts acquis et le versable avant le plafond', async () => {
    const { page } = await afficher(LIVRET);
    expect(page.querySelector('[data-test="solde"]')?.textContent).toBe(formaterSolde(124050));
    expect(page.textContent).toContain('Mis à jour le 04/12/2026 à 10:00');
    expect(page.querySelector('[data-test="taux"]')?.textContent?.trim()).toBe('1,70 % net depuis le 1er août 2026');
    const interets = page.querySelector('[data-test="interets"]')!.textContent!;
    expect(interets).toContain(formaterSolde(176));
    expect(interets).toContain('versés au 31 décembre');
    expect(page.textContent).toContain('Intérêts acquis depuis le 1er janvier 2026');
    const plafond = page.querySelector('[data-test="plafond"]')!.textContent!.replace(/\s+/g, ' ');
    expect(plafond).toContain(`Vous pouvez encore verser ${formaterSolde(2170950)} avant le plafond de ${formaterSolde(2295000)}.`.replace(/\s+/g, ' '));
    expect(plafond).toContain('Les intérêts capitalisés peuvent faire dépasser ce plafond.');
    expect(plafond).toContain('Un retrait libère de la place pour de nouveaux versements.');
    expect(suivi.ouvrir).toHaveBeenCalled();
  });

  it('CU-41 : virement effectué → le Livret A est relu (nouveau solde)', async () => {
    const { fixture, page } = await afficher(LIVRET);
    expect(page.querySelector('[data-test="ouvrir-virement"]')).not.toBeNull();
    const virement = fixture.debugElement.query((d) => d.name === 'app-virement-livret-a');
    virement.triggerEventHandler('effectue', {});
    http.expectOne(MON_LIVRET).flush({ ...LIVRET, soldeCentimes: 139100 });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(page.querySelector('[data-test="solde"]')?.textContent).toBe(formaterSolde(139100));
  });

  it('plafond atteint : plus de versement possible', async () => {
    const { page } = await afficher({ ...LIVRET, soldeCentimes: 2295000, versableCentimes: 0, plafondAtteint: true });
    expect(page.querySelector('[data-test="ouvrir-virement"]')).toBeNull();
    expect(page.querySelector('[data-test="plafond"]')?.textContent).toContain(
      'Plafond atteint : vous ne pouvez plus effectuer de versement.',
    );
    expect(page.textContent).not.toContain('Vous pouvez encore verser');
  });

  it('sans Livret A : invitation à en ouvrir un depuis l’espace', async () => {
    const { page } = await afficher({ message: 'x', termine: true }, { status: 404, statusText: 'Not Found' });
    expect(page.querySelector('[data-test="erreur"]')?.textContent).toBe(SANS_LIVRET_A);
    expect(page.querySelector('a.btn')?.getAttribute('href')).toBe('/livret-a?depuis=espace');
    expect(page.querySelector('[data-test="mon-livret-a"]')).toBeNull();
  });

  it('erreur de lecture : message simple, aucune valeur affichée', async () => {
    const { page } = await afficher(null, { status: 503, statusText: 'Indisponible' });
    expect(page.querySelector('[data-test="erreur"]')?.textContent).toBe(SOLDE_INDISPONIBLE);
    expect(page.textContent).not.toContain('€');
    expect(page.querySelector('a.btn')).toBeNull();
  });

  it('session fermée (401) : rien n’est affiché, l’intercepteur renvoie à la connexion', async () => {
    const { page } = await afficher(null, { status: 401, statusText: 'Unauthorized' });
    expect(page.textContent).toContain('Chargement…');
    expect(page.querySelector('[data-test="erreur"]')).toBeNull();
  });
});
