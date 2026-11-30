import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { SupportsService } from '../supports/supports';
import { EtiquetteFondsEuros } from './etiquette-fonds-euros';

describe('EtiquetteFondsEuros (PO, 30/11/2026)', () => {
  async function afficher(parametres: unknown) {
    TestBed.configureTestingModule({
      imports: [EtiquetteFondsEuros],
      providers: [{ provide: SupportsService, useValue: { parametresPublics: () => parametres } }],
    });
    const fixture = TestBed.createComponent(EtiquetteFondsEuros);
    await fixture.whenStable();
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('[data-test="etiquette-fonds-euros"]');
  }

  it('affiche l’étiquette et la mention complète, lues dans les paramètres', async () => {
    const etiquette = await afficher(of({ mentions: { 'etiquette-fonds-euros': 'Capital garanti', 'capital-garanti-fonds-euros': 'Le capital net investi est garanti.' } }));
    expect(etiquette!.textContent).toBe('Capital garanti');
    expect(etiquette!.title).toBe('Le capital net investi est garanti.');
  });

  it('paramètre vide ou illisible : rien ne s’affiche', async () => {
    expect(await afficher(of({ mentions: { 'etiquette-fonds-euros': 'Capital garanti' } }))).toBeNull();
    TestBed.resetTestingModule();
    expect(await afficher(throwError(() => new Error('indisponible')))).toBeNull();
  });
});
