import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { SuiviSession } from '../session/suivi-session';
import { DocumentPage, INDISPONIBLE, INTROUVABLE } from './document-page';
import { DocumentSigne, DocumentsService } from './documents';

const COPIE: DocumentSigne = {
  reference: 'doc-1',
  type: 'CONVENTION_LIVRET_A',
  titre: 'Convention de Livret A',
  signeLe: '2026-12-02T10:00:00Z',
  version: 'V1',
  contenu: 'Convention de Livret A Hi-Tech Bank.\n\nConditions particulières\nLivret A n° LA-1234ABCD',
  empreinte: 'a'.repeat(64),
};

// CU-34 : copie d'un document signé, ouverte par « Consulter » dans « Mes documents ».
describe('DocumentPage', () => {
  const documents = { lire: vi.fn() };
  const suivi = { ouvrir: vi.fn(() => of({ identifiant: 'ABC', expireDansSecondes: 600 })), arreter: vi.fn() };

  async function afficher() {
    TestBed.configureTestingModule({
      imports: [DocumentPage],
      providers: [
        provideRouter([]),
        { provide: DocumentsService, useValue: documents },
        { provide: SuiviSession, useValue: suivi },
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ reference: 'doc-1' }) } } },
      ],
    });
    const fixture = TestBed.createComponent(DocumentPage);
    await fixture.whenStable();
    return { fixture, page: fixture.nativeElement as HTMLElement };
  }

  beforeEach(() => documents.lire.mockReset());

  it('affiche la copie signée, sa date et son empreinte ; impression par le navigateur', async () => {
    documents.lire.mockReturnValue(of(COPIE));
    const { page } = await afficher();
    expect(documents.lire).toHaveBeenCalledWith('doc-1');
    expect(page.querySelector('h1')?.textContent).toBe('Convention de Livret A');
    expect(page.textContent).toContain('Signée le 02/12/2026 · version V1');
    expect(page.querySelector('.contenu')?.textContent).toBe(COPIE.contenu);
    expect(page.querySelector('.empreinte')?.textContent).toContain(COPIE.empreinte);

    const fenetre = TestBed.inject(DOCUMENT).defaultView!;
    const imprimer = vi.spyOn(fenetre, 'print').mockImplementation(() => undefined);
    page.querySelector<HTMLButtonElement>('button')!.click();
    expect(imprimer).toHaveBeenCalled();
  });

  it('CU-367 : courrier d’explication d’un refus de crédit, « Établie le »', async () => {
    documents.lire.mockReturnValue(of({ ...COPIE, type: 'EXPLICATION_REFUS_CREDIT', titre: 'Explication du refus de votre demande de crédit' }));
    const { page } = await afficher();
    expect(page.textContent).toContain('Établie le 02/12/2026 · version V1');
    expect(page.textContent).not.toContain('Signée le');
  });

  it.each([
    [404, INTROUVABLE],
    [503, INDISPONIBLE],
  ])('refus %s : message, rien du document', async (status, message) => {
    documents.lire.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));
    const { page } = await afficher();
    expect(page.querySelector('[role=alert]')?.textContent).toBe(message);
    expect(page.querySelector('.contenu')).toBeNull();
  });

  it('session fermée (401) : pas de message, retour à la connexion par l’intercepteur', async () => {
    documents.lire.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 401 })));
    const { page } = await afficher();
    expect(page.querySelector('[role=alert]')).toBeNull();
  });
});
