import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { LivretAService } from '../livret-a/livret-a';
import { DemarcheLivretA, RecetteService } from './recette';
import { LivretATest, MOTIF_REFUS_TEST } from './livret-a-test';

const DEMANDE: NonNullable<DemarcheLivretA['demande']> = {
  reference: 'ref-1',
  statut: 'EN_COURS_DE_VERIFICATION',
  message: 'Votre demande est en cours de vérification.',
  interrogationLe: '2026-11-12T09:00:00Z',
  retard: false,
};
const ATTENTE = { reference: 'ci-1', statut: 'ATTENTE_RESPONSABLE', message: 'En cours d’examen.' };
const refus = (status: number, error: unknown) => throwError(() => new HttpErrorResponse({ status, error }));

// D4 : simulations de CU-28 (critère 9), CU-295 (critère 5) et CU-296, sorties de la page Livret A de la cliente.
describe('LivretATest (/test/livret-a)', () => {
  const service = {
    simulerValidationResponsable: vi.fn(),
    simulerExpirationDelai: vi.fn(),
    simulerValidationCertificat: vi.fn(),
    simulerRefusCertificat: vi.fn(),
  };

  const recette = { livretA: vi.fn() };

  beforeEach(() => {
    Object.values(service).forEach((f) => f.mockReset());
    recette.livretA.mockReset().mockReturnValue(of({ demande: DEMANDE, controle: ATTENTE }));
    TestBed.configureTestingModule({
      imports: [LivretATest],
      providers: [provideRouter([]), { provide: LivretAService, useValue: service }, { provide: RecetteService, useValue: recette }],
    });
  });

  async function afficher() {
    const fixture = TestBed.createComponent(LivretATest);
    fixture.detectChanges();
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    page.querySelector<HTMLInputElement>('[data-test="cliente"] input')!.value = ' 29559120 ';
    page.querySelector('[data-test="cliente"]')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    await fixture.whenStable();
    const cliquer = async (test: string) => {
      page.querySelector<HTMLButtonElement>(`[data-test="${test}"]`)!.click();
      fixture.detectChanges();
      await fixture.whenStable();
    };
    return { page, cliquer };
  }

  it('PPE en attente : « Simuler la validation du responsable » (CU-28 critère 9), puis relecture', async () => {
    service.simulerValidationResponsable.mockReturnValue(of({ ...ATTENTE, statut: 'VALIDE', utilisable: true }));
    const { page, cliquer } = await afficher();
    expect(page.querySelector('[data-test="controle"]')?.textContent).toBe('En cours d’examen.');
    await cliquer('responsable');
    expect(service.simulerValidationResponsable).toHaveBeenCalledWith('ci-1');
    expect(recette.livretA).toHaveBeenCalledTimes(2);
    expect(recette.livretA).toHaveBeenCalledWith('29559120');
    expect(page.querySelector('[role=status]')?.textContent).toContain('Ouvrir mon Livret A');
  });

  it('demande interrogée sans réponse : expiration du délai simulée (CU-295 critère 5) ; refus sans message', async () => {
    service.simulerExpirationDelai.mockReturnValueOnce(of({ ...DEMANDE, retard: true })).mockReturnValueOnce(refus(404, null));
    const { page, cliquer } = await afficher();
    await cliquer('expiration');
    expect(service.simulerExpirationDelai).toHaveBeenCalledWith('ref-1');
    await cliquer('expiration');
    expect(page.querySelector('[role=alert]')?.textContent).toBe('La simulation n’a pas pu aboutir.');
  });

  it('certificat à vérifier : refus avec motif puis validation par un conseiller (CU-296)', async () => {
    recette.livretA.mockReturnValue(of({ demande: { ...DEMANDE, statut: 'CERTIFICAT_A_VERIFIER' }, controle: null }));
    service.simulerRefusCertificat.mockReturnValue(refus(409, { message: 'Pas de certificat.' }));
    service.simulerValidationCertificat.mockReturnValue(of(DEMANDE));
    const { page, cliquer } = await afficher();
    expect(page.querySelector('[data-test="expiration"]')).toBeNull();
    await cliquer('refuser-certificat');
    expect(service.simulerRefusCertificat).toHaveBeenCalledWith('ref-1', MOTIF_REFUS_TEST);
    expect(page.querySelector('[role=alert]')?.textContent).toBe('Pas de certificat.');
    await cliquer('valider-certificat');
    expect(service.simulerValidationCertificat).toHaveBeenCalledWith('ref-1');
  });

  it('sans démarche ni contrôle : rien à simuler ; identifiant inconnu : message', async () => {
    recette.livretA.mockReturnValue(of({ demande: null, controle: null }));
    const { page } = await afficher();
    expect(page.textContent).toContain('Aucune demande de Livret A en cours.');
    expect(page.querySelectorAll('button').length).toBe(1);

    recette.livretA.mockReturnValue(refus(404, { message: 'Aucune cliente' }));
    const inconnue = await afficher();
    expect(inconnue.page.querySelector('[role=alert]')?.textContent).toContain('Aucune cliente');
  });
});
