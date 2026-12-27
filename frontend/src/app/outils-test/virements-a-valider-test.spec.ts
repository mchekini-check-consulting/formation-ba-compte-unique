import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { RecetteService, VirementAValider } from './recette';
import { VirementsAValiderTest } from './virements-a-valider-test';

const DEMANDE: VirementAValider = {
  id: 31, cliente: '•••••678', montantCentimes: 2_290_000, nomBeneficiaire: 'Garage', ibanMasque: '•••• 3000', seuil: 'JOUR', totalCentimes: 2_290_000,
  seuilCentimes: 1_000_000, motif: 'Achat', echeance: '2027-01-12T09:00:00Z', conseiller: 'Conseiller fictif 1', justificatifOuvert: false,
  statut: 'BLOQUE', decidePar: null, decideLe: null, motifDecision: null,
};
const ETAT = { enAttente: [DEMANDE], decidees: [] };
const TOTAUX = { fictifs: 1, jourCentimes: 0, semaineCentimes: 4_500_000, moisCentimes: 4_500_000 };

describe('/test/virements-a-valider (CU-707)', () => {
  const service = {
    virementsAValider: vi.fn(), ouvrirJustificatif: vi.fn(), deciderVirement: vi.fn(), retarderVirement: vi.fn(),
    totauxVirements: vi.fn(), ajouterVirementFictif: vi.fn(), effacerVirementsFictifs: vi.fn(),
  };

  async function ouvrir() {
    TestBed.configureTestingModule({ imports: [VirementsAValiderTest], providers: [provideRouter([]), { provide: RecetteService, useValue: service }] });
    const fixture = TestBed.createComponent(VirementsAValiderTest);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const el = <T extends HTMLElement = HTMLElement>(nom: string) => page.querySelector<T>(`[data-test="${nom}"]`)!;
    const cliquer = async (nom: string) => {
      el(nom).click();
      await fixture.whenStable();
    };
    return { page, el, cliquer };
  }

  beforeEach(() => {
    service.virementsAValider.mockReturnValue(of(ETAT));
    URL.createObjectURL = vi.fn(() => 'blob:x');
    URL.revokeObjectURL = vi.fn();
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
  });
  afterEach(() => vi.restoreAllMocks());

  it('justificatif à ouvrir avant de décider, délai dépassé, puis accord avec son motif', async () => {
    const { page, el, cliquer } = await ouvrir();
    const ligne = el('attente').textContent!.replace(/\s/g, ' ');
    for (const texte of ['•••••678', '•••• 3000', 'par jour', 'Achat', 'Conseiller fictif 1']) {
      expect(ligne).toContain(texte);
    }
    expect(el<HTMLButtonElement>('autoriser').disabled).toBe(true);
    expect(el<HTMLButtonElement>('refuser').disabled).toBe(true);

    service.ouvrirJustificatif.mockReturnValue(of(new Blob(['x'], { type: 'application/pdf' })));
    await cliquer('justificatif');
    expect(el<HTMLButtonElement>('autoriser').disabled).toBe(false);

    service.retarderVirement.mockReturnValue(of({ enAttente: [{ ...DEMANDE, conseiller: 'Conseiller fictif 2' }], decidees: [] }));
    await cliquer('retard');
    expect(el('attente').textContent).toContain('Conseiller fictif 2');
    expect(el<HTMLButtonElement>('refuser').disabled).toBe(true);
    await cliquer('justificatif');

    const motif = el<HTMLInputElement>('motif');
    motif.value = 'Facture vue';
    motif.dispatchEvent(new Event('input'));
    service.deciderVirement.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409, error: { message: 'Déjà annulée.' } })));
    await cliquer('refuser');
    expect(page.querySelector('[role=alert]')?.textContent).toContain('Déjà annulée.');
    service.deciderVirement.mockReturnValue(of({ enAttente: [], decidees: [{ ...DEMANDE, statut: 'AUTORISE', decidePar: 'Conseiller fictif 2', decideLe: '2027-01-11T09:00:00Z', motifDecision: 'Facture vue' }] }));
    await cliquer('autoriser');
    expect(service.deciderVirement).toHaveBeenLastCalledWith(31, true, 'Facture vue');
    expect(el('aucune')).not.toBeNull();
    expect(el('decidees').textContent).toContain('Autorisé, pas encore signé');
  });

  it('virements passés fictifs : ajouter, voir les totaux, effacer', async () => {
    const { el, cliquer } = await ouvrir();
    el<HTMLInputElement>('identifiant').value = ' 12345678 ';
    el<HTMLInputElement>('le').value = '2027-01-04T10:00';
    el<HTMLInputElement>('montant').value = '45000';
    service.ajouterVirementFictif.mockReturnValue(of(TOTAUX));
    await cliquer('ajouter');
    expect(service.ajouterVirementFictif).toHaveBeenCalledWith('12345678', '2027-01-04T10:00', '45000');
    expect(el('totaux').textContent).toMatch(/45\s000/);
    service.totauxVirements.mockReturnValue(of({ ...TOTAUX, fictifs: 2 }));
    await cliquer('totaux-lire');
    expect(el('totaux').textContent).toContain('Virements fictifs : 2');
    service.effacerVirementsFictifs.mockReturnValue(of({ ...TOTAUX, fictifs: 0 }));
    await cliquer('effacer');
    expect(service.effacerVirementsFictifs).toHaveBeenCalledWith('12345678');
    expect(el('totaux').textContent).toContain('Virements fictifs : 0');
  });

  it('page absente (preprod, prod) : message d’erreur', async () => {
    service.virementsAValider.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
    const { page } = await ouvrir();
    expect(page.querySelector('[role=alert]')?.textContent).toContain('indisponible');
  });
});
