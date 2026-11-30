import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { VirementsService } from '../versement/virements';
import { VirementsTestService } from '../versement/virements-test';
import { RecetteService } from './recette';
import { MOTIF_REFUS_BANQUE, VirementsTestPage } from './virements-test-page';

const COMPTE = { ibanMasque: 'FR76 •••• 0105', executes: [{ virementId: 21, date: '2026-11-11T09:30:00Z', libelle: 'Loyer', montantCentimes: 50000 }] };
const refus = (status: number, error: unknown) => throwError(() => new HttpErrorResponse({ status, error }));

// D4 : simulations de CU-143 (TECH-04) et CU-147 critère 14, sorties de « Faire un virement ».
describe('VirementsTestPage (/test/virements)', () => {
  const recette = { compte: vi.fn() };
  const entrants = { simuler: vi.fn() };
  const virements = { simulerRefus: vi.fn() };

  beforeEach(() => {
    [recette.compte, entrants.simuler, virements.simulerRefus].forEach((f) => f.mockReset());
    recette.compte.mockReturnValue(of(COMPTE));
    TestBed.configureTestingModule({
      imports: [VirementsTestPage],
      providers: [
        provideRouter([]),
        { provide: RecetteService, useValue: recette },
        { provide: VirementsTestService, useValue: entrants },
        { provide: VirementsService, useValue: virements },
      ],
    });
  });

  async function afficher() {
    const fixture = TestBed.createComponent(VirementsTestPage);
    fixture.detectChanges();
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const rafraichir = async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    };
    page.querySelector<HTMLInputElement>('[data-test="cliente"] input')!.value = '29559120';
    page.querySelector('[data-test="cliente"]')!.dispatchEvent(new Event('submit'));
    await rafraichir();
    const simuler = async (montant: string) => {
      const saisir = (id: string, valeur: string) => (page.querySelector<HTMLInputElement>(`#${id}`)!.value = valeur);
      saisir('sim-montant', montant);
      saisir('sim-emetteur', 'Emetteur Test');
      saisir('sim-libelle', 'Premier versement');
      page.querySelector('[data-test="entrant"]')!.dispatchEvent(new Event('submit'));
      await rafraichir();
    };
    return { page, rafraichir, simuler };
  }

  it("simule un virement entrant sur le compte de la cliente saisie (CU-143), puis relit les mouvements", async () => {
    entrants.simuler.mockReturnValue(of({ resultat: 'CREDITE', message: 'Virement reçu' }));
    const { page, simuler } = await afficher();
    expect(recette.compte).toHaveBeenCalledWith('29559120');
    expect(page.querySelector('[data-test="compte"]')!.textContent).toContain('FR76 •••• 0105');
    await simuler('12,50');
    expect(entrants.simuler).toHaveBeenCalledWith({ identifiant: '29559120', montantCentimes: 1250, emetteur: 'Emetteur Test', libelle: 'Premier versement' });
    expect(page.querySelector('[role=status]')?.textContent).toBe('Virement reçu');
    expect(recette.compte).toHaveBeenCalledTimes(2);
  });

  it('montant invalide sans appel ; renvoi à l’émetteur ; message du backend ou générique', async () => {
    const { page, simuler } = await afficher();
    await simuler('-5');
    expect(entrants.simuler).not.toHaveBeenCalled();
    expect(page.querySelector('[role=alert]')?.textContent).toBe('Montant invalide');

    entrants.simuler.mockReturnValueOnce(of({ resultat: 'RENVOYE', message: 'Virement renvoyé (AC04)' }));
    await simuler('10');
    expect(page.querySelector('[role=alert]')?.textContent).toBe('Virement renvoyé (AC04)');

    entrants.simuler.mockReturnValueOnce(refus(404, { message: 'Compte introuvable' }));
    await simuler('10');
    expect(page.querySelector('[role=alert]')?.textContent).toBe('Compte introuvable');

    entrants.simuler.mockReturnValueOnce(refus(0, null));
    await simuler('10');
    expect(page.querySelector('[role=alert]')?.textContent).toBe('La simulation n’a pas pu aboutir. Veuillez réessayer.');
  });

  it('CU-147 critère 14 : refus de la banque simulé sur un virement exécuté, puis relecture ; refus du bouchon', async () => {
    virements.simulerRefus
      .mockReturnValueOnce(of({ message: 'Virement refusé : recrédité', soldeCentimes: 10000 }))
      .mockReturnValueOnce(refus(409, { message: 'Seul un virement exécuté peut être refusé' }));
    const { page, rafraichir } = await afficher();
    const bouton = () => page.querySelector<HTMLButtonElement>('[data-test="executes"] button')!;
    bouton().click();
    await rafraichir();
    expect(virements.simulerRefus).toHaveBeenCalledWith(21, MOTIF_REFUS_BANQUE);
    expect(page.querySelector('[role=status]')?.textContent).toBe('Virement refusé : recrédité');
    bouton().click();
    await rafraichir();
    expect(page.querySelector('[role=alert]')?.textContent).toBe('Seul un virement exécuté peut être refusé');
  });

  it('aucun virement exécuté ; identifiant inconnu : message', async () => {
    recette.compte.mockReturnValue(of({ ...COMPTE, executes: [] }));
    expect((await afficher()).page.textContent).toContain('Aucun virement exécuté');
    recette.compte.mockReturnValue(refus(404, { message: 'Aucune cliente' }));
    expect((await afficher()).page.querySelector('[role=alert]')?.textContent).toBe('Aucune cliente');
  });
});
