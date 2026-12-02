import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { DemandeLivretA, LivretAService } from './livret-a';
import { CODE_A_SAISIR, CODE_ENVOYE, CONVENTION_INDISPONIBLE, SignatureLivretA } from './signature-livret-a';

const AVEC_VERSEMENT: DemandeLivretA = {
  reference: 'ref-1',
  statut: 'OUVERTURE_VALIDEE',
  message: 'Versement enregistré.',
  attestationLe: '2026-12-01T09:00:00Z',
  partageDetailAutorise: true,
  choixPartageLe: '2026-12-01T09:00:00Z',
  interrogationLe: '2026-12-01T09:00:00Z',
  reponseFiscale: 'AUCUN_LIVRET_A',
  retard: false,
  delai: '2 jours ouvrés',
  transmission: null,
  versementInitialCentimes: 15050,
  signature: { codeEnvoyeLe: null, bloqueeJusquAu: null, signeeLe: null },
};
const CODE_DEMANDE: DemandeLivretA = {
  ...AVEC_VERSEMENT,
  signature: { codeEnvoyeLe: '2026-12-02T10:00:00Z', bloqueeJusquAu: null, signeeLe: null },
};
const SIGNEE: DemandeLivretA = {
  ...AVEC_VERSEMENT,
  statut: 'SIGNEE',
  signature: { codeEnvoyeLe: null, bloqueeJusquAu: null, signeeLe: '2026-12-02T10:01:00Z' },
  livret: { numero: 'LA-ABCDEF12', soldeCentimes: 15050, ouvertLe: '2026-12-02T10:01:00Z' },
};

const refus = (status: number, error: unknown) => throwError(() => new HttpErrorResponse({ status, error }));
/** Montants affichés avec des espaces insécables : ramenés à des espaces simples pour la comparaison. */
const espaces = (texte: string) => texte.replace(/[  ]/g, ' ');

// CU-34 : signature de la convention du Livret A par code SMS.
describe('SignatureLivretA (CU-34)', () => {
  const service = { convention: vi.fn(), envoyerCodeSignature: vi.fn(), signer: vi.fn() };
  let fixture: ComponentFixture<SignatureLivretA>;
  let page: HTMLElement;
  let emises: DemandeLivretA[];

  beforeEach(() => {
    Object.values(service).forEach((appel) => appel.mockReset());
    service.convention.mockReturnValue(of({ version: 'V1', texte: 'Convention de Livret A Hi-Tech Bank.' }));
    service.envoyerCodeSignature.mockReturnValue(of(CODE_DEMANDE));
    service.signer.mockReturnValue(of(SIGNEE));
    TestBed.configureTestingModule({
      imports: [SignatureLivretA],
      providers: [{ provide: LivretAService, useValue: service }],
    });
  });

  async function afficher(demande: DemandeLivretA = AVEC_VERSEMENT) {
    fixture = TestBed.createComponent(SignatureLivretA);
    fixture.componentRef.setInput('demande', demande);
    emises = [];
    fixture.componentInstance.demandeChange.subscribe((d) => emises.push(d));
    page = fixture.nativeElement;
    await fixture.whenStable();
  }

  const bouton = (texte: string) =>
    Array.from(page.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === texte)!;
  const saisir = async (valeur: string) => {
    const champ = page.querySelector<HTMLInputElement>('input[name=code]')!;
    champ.value = valeur;
    champ.dispatchEvent(new Event('input'));
    await fixture.whenStable();
  };
  const signer = async () => {
    page.querySelector('form')!.dispatchEvent(new Event('submit'));
    await fixture.whenStable();
  };

  it('affiche la convention et le montant débité à la signature ; pas encore de champ de code', async () => {
    await afficher();
    expect(page.querySelector('.convention')?.textContent).toBe('Convention de Livret A Hi-Tech Bank.');
    expect(espaces(page.textContent!)).toContain('150,50 €');
    expect(page.querySelector('input[name=code]')).toBeNull();
    expect(bouton('Recevoir mon code par SMS')).toBeDefined();
  });

  it('demande de code : envoyée au backend, demande mise à jour émise, message de confirmation', async () => {
    await afficher();
    bouton('Recevoir mon code par SMS').click();
    await fixture.whenStable();
    expect(service.envoyerCodeSignature).toHaveBeenCalledWith('ref-1');
    expect(emises).toEqual([CODE_DEMANDE]);
    expect(page.querySelector('[role=status]')?.textContent).toBe(CODE_ENVOYE);
  });

  it('code demandé : champ de code, nouveau code possible', async () => {
    await afficher(CODE_DEMANDE);
    expect(page.querySelector('input[name=code]')).not.toBeNull();
    bouton('Recevoir un nouveau code').click();
    await fixture.whenStable();
    expect(service.envoyerCodeSignature).toHaveBeenCalledWith('ref-1');
  });

  it('code mal saisi : message, rien n’est envoyé', async () => {
    await afficher(CODE_DEMANDE);
    await saisir('12a45');
    await signer();
    expect(page.querySelector('#err-code')?.textContent).toBe(CODE_A_SAISIR);
    expect(service.signer).not.toHaveBeenCalled();
  });

  it('code saisi : signature envoyée, demande signée émise', async () => {
    await afficher(CODE_DEMANDE);
    await saisir(' 123456 ');
    await signer();
    expect(service.signer).toHaveBeenCalledWith('ref-1', '123456');
    expect(emises).toEqual([SIGNEE]);
  });

  it('refus du backend (code incorrect, blocage) : son message est affiché ; 401 sans message', async () => {
    const message = 'Code incorrect : vérifiez-le ou demandez un nouveau code.';
    service.signer.mockReturnValue(refus(400, { message }));
    await afficher(CODE_DEMANDE);
    await saisir('000000');
    await signer();
    expect(page.querySelector('[role=alert]')?.textContent).toBe(message);
    expect(emises).toEqual([]);

    service.envoyerCodeSignature.mockReturnValue(refus(401, null));
    fixture.componentInstance['erreur'].set(null);
    bouton('Recevoir un nouveau code').click();
    await fixture.whenStable();
    expect(page.querySelector('[role=alert]')).toBeNull();
  });

  it('refus sans message : message par défaut', async () => {
    service.envoyerCodeSignature.mockReturnValue(refus(503, null));
    await afficher();
    bouton('Recevoir mon code par SMS').click();
    await fixture.whenStable();
    expect(page.querySelector('[role=alert]')?.textContent).toContain('momentanément indisponible');
  });

  it('convention illisible : message, pas de signature possible', async () => {
    service.convention.mockReturnValue(refus(500, null));
    await afficher();
    expect(page.textContent).toContain(CONVENTION_INDISPONIBLE);
    expect(page.querySelector('button')).toBeNull();
  });
});
