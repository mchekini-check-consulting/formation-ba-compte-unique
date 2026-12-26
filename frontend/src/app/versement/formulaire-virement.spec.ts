import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { Beneficiaire, BeneficiairesService } from '../beneficiaires/beneficiaires';
import { DemandeAccord } from './demande-accord';
import { DemandesConseiller } from './demandes-conseiller';
import { FormulaireVirement } from './formulaire-virement';
import { DemandeConseiller, Recapitulatif, SeuilAtteint, VirementsService } from './virements';

const PAPA: Beneficiaire = {
  id: 5,
  libelle: 'Papa',
  nomVerifie: 'Test Cliente-B',
  ibanMasque: '•••• 0202',
  ajouteLe: '2026-11-11T09:00:00Z',
  verification: 'vérifié',
};
const MAMAN: Beneficiaire = { ...PAPA, id: 6, libelle: 'Maman', nomVerifie: 'Test Cliente-C', ibanMasque: '•••• 0303' };

const RECAP: Recapitulatif = {
  virementId: 21,
  beneficiaire: 'Maman',
  nomBeneficiaire: 'Test Cliente-C',
  ibanMasque: '•••• 0303',
  montantCentimes: 1250,
  libelle: 'Loyer',
  message: 'Un code à 6 chiffres vous a été envoyé par SMS.',
};

const SEUIL: SeuilAtteint = {
  message: 'Avec ce virement, vos virements du jour atteignent 18 000 €.', termine: false, seuil: 'JOUR', totalCentimes: 1_800_000, seuilCentimes: 1_000_000,
  depotPossible: true, messageDepot: null, environnementTest: true,
};
const DEMANDE: DemandeConseiller = {
  id: 31, statut: 'BLOQUE', nomBeneficiaire: 'Test Cliente-B', ibanMasque: '•••• 0202', montantCentimes: 900_000, libelle: '', motif: 'Voiture',
  creeLe: '2027-01-08T09:00:00Z', echeance: '2027-01-12T09:00:00Z', motifDecision: null, codesBloquesJusquAu: null, justificatif: true,
};

const refus = (status: number, error: unknown) => throwError(() => new HttpErrorResponse({ status, error }));

describe('FormulaireVirement (CU-147)', () => {
  const beneficiaires = { lister: vi.fn() };
  const virements = { preparer: vi.fn(), signer: vi.fn(), demandes: vi.fn(), demander: vi.fn(), annulerDemande: vi.fn(), codeDemande: vi.fn(), justificatif: vi.fn() };

  beforeEach(async () => {
    beneficiaires.lister.mockReset().mockReturnValue(of([PAPA, MAMAN]));
    virements.preparer.mockReset().mockReturnValue(of(RECAP));
    virements.demandes.mockReset().mockReturnValue(of([]));
    virements.demander.mockReset().mockReturnValue(of(DEMANDE));
    virements.annulerDemande.mockReset().mockReturnValue(of({ ...DEMANDE, statut: 'ANNULE' }));
    virements.codeDemande.mockReset().mockReturnValue(of({ ...RECAP, virementId: 40 }));
    virements.justificatif.mockReset().mockReturnValue(of(new Blob(['x'], { type: 'image/png' })));
    virements.signer.mockReset().mockReturnValue(of({ message: 'Virement exécuté', soldeCentimes: 7000 }));
    await TestBed.configureTestingModule({
      imports: [FormulaireVirement],
      providers: [
        provideRouter([]),
        { provide: BeneficiairesService, useValue: beneficiaires },
        { provide: VirementsService, useValue: virements },
      ],
    }).compileComponents();
  });

  async function afficher() {
    const fixture = TestBed.createComponent(FormulaireVirement);
    const execute = vi.fn();
    fixture.componentInstance.execute.subscribe(execute);
    await fixture.whenStable();
    const page = fixture.nativeElement as HTMLElement;
    const saisir = (id: string, valeur: string) => {
      (page.querySelector(`#${id}`) as HTMLInputElement).value = valeur;
    };
    const envoyer = async (selecteur: string) => {
      page.querySelector(selecteur)?.dispatchEvent(new Event('submit'));
      await fixture.whenStable();
    };
    const choisir = async (id: string) => {
      const select = page.querySelector('#vir-beneficiaire') as HTMLSelectElement;
      select.value = id;
      select.dispatchEvent(new Event('change'));
      await fixture.whenStable();
    };
    return { fixture, page, execute, saisir, envoyer, choisir };
  }

  it('critères 1 et 2 : choix d’un bénéficiaire de la liste, nom et IBAN masqué affichés sans saisie', async () => {
    const { page, choisir } = await afficher();
    const options = [...page.querySelectorAll('option')].map((o) => o.textContent?.trim());
    expect(options).toEqual(['Papa', 'Maman']);
    expect(page.querySelector('.verifie')?.textContent).toBe('Test Cliente-B · •••• 0202');
    await choisir('6');
    expect(page.querySelector('.verifie')?.textContent).toBe('Test Cliente-C · •••• 0303');
    expect(page.querySelector('#vir-iban')).toBeNull();
  });

  it('critères 9 et 10 : récapitulatif, code SMS, puis virement exécuté', async () => {
    const { page, execute, saisir, envoyer, choisir } = await afficher();
    await choisir('6');
    saisir('vir-montant', '12,50');
    saisir('vir-libelle', 'Loyer');
    await envoyer('form.saisie');
    expect(virements.preparer).toHaveBeenCalledWith({ beneficiaireId: 6, montant: '12,50', libelle: 'Loyer' });
    const recap = page.querySelector('.recap')?.textContent ?? '';
    expect(recap).toContain('Maman (Test Cliente-C)');
    expect(recap).toContain('•••• 0303');
    expect(recap).toContain('12,50');
    expect(recap).toContain('Loyer');

    saisir('vir-code', ' 123456 ');
    await envoyer('form.signature');
    expect(virements.signer).toHaveBeenCalledWith(21, '123456');
    expect(page.querySelector('[role=status]')?.textContent).toBe('Virement exécuté');
    expect(page.querySelector('form.saisie')).not.toBeNull();
    expect(execute).toHaveBeenCalledOnce();
  });

  it.each(['0', '-5', '12,505', 'abc'])('critère 3 : « %s » est un montant invalide, sans appel', async (montant) => {
    const { page, saisir, envoyer } = await afficher();
    saisir('vir-montant', montant);
    await envoyer('form.saisie');
    expect(virements.preparer).not.toHaveBeenCalled();
    expect(page.querySelector('[role=alert]')?.textContent).toBe('Montant invalide');
    // Lot 7 : sous le champ Montant, relié à lui.
    expect(page.querySelector('#vir-montant-erreur')?.textContent).toBe('Montant invalide');
    expect(page.querySelector('#vir-montant')?.getAttribute('aria-describedby')).toBe('vir-montant-erreur');
  });

  it('critère 7 : un libellé de plus de 140 caractères est refusé, sans appel', async () => {
    const { page, saisir, envoyer } = await afficher();
    saisir('vir-montant', '10');
    saisir('vir-libelle', 'x'.repeat(141));
    await envoyer('form.saisie');
    expect(virements.preparer).not.toHaveBeenCalled();
    expect(page.querySelector('[role=alert]')?.textContent).toBe('Libellé trop long');
    expect(page.querySelector('[data-erreur^="vir-libelle"], [data-erreur^="libelle-"]')?.textContent).toBe('Libellé trop long');
  });

  it.each([
    'Solde insuffisant',
    'Premier virement vers ce bénéficiaire : montant limité à 500 €',
    'Compte clôturé',
  ])('critères 4 à 8 : affiche le refus « %s » du backend', async (message) => {
    virements.preparer.mockReturnValue(refus(422, { message, termine: false }));
    const { page, saisir, envoyer } = await afficher();
    saisir('vir-montant', '600');
    await envoyer('form.saisie');
    expect(page.querySelector('[role=alert]')?.textContent).toBe(message);
    expect(page.querySelector('.recap')).toBeNull();
  });

  it('critères 11 et 12 : code incorrect -> on reste sur le code ; virement annulé -> retour à la saisie', async () => {
    const { page, saisir, envoyer, execute } = await afficher();
    saisir('vir-montant', '10');
    await envoyer('form.saisie');

    virements.signer.mockReturnValue(refus(400, { message: 'Code incorrect', termine: false }));
    await envoyer('form.signature');
    expect(page.querySelector('[role=alert]')?.textContent).toBe('Code incorrect');
    expect(page.querySelector('.recap')).not.toBeNull();

    virements.signer.mockReturnValue(refus(410, { message: 'Code expiré', termine: true }));
    await envoyer('form.signature');
    expect(page.querySelector('[role=alert]')?.textContent).toBe('Code expiré');
    expect(page.querySelector('.recap')).toBeNull();
    expect(execute).not.toHaveBeenCalled();
  });

  it('« Annuler » revient à la saisie ; une session fermée (401) ne montre rien', async () => {
    const { fixture, page, saisir, envoyer } = await afficher();
    saisir('vir-montant', '10');
    await envoyer('form.saisie');
    ([...page.querySelectorAll('button')].find((b) => b.textContent?.includes('Annuler')) as HTMLButtonElement).click();
    await fixture.whenStable();
    expect(page.querySelector('form.saisie')).not.toBeNull();

    virements.preparer.mockReturnValue(refus(401, null));
    saisir('vir-montant', '10');
    await envoyer('form.saisie');
    expect(page.querySelector('[role=alert]')).toBeNull();
  });

  // CU-707 : gros virements.

  type Affichage = Awaited<ReturnType<typeof afficher>>;
  const bouton = (page: HTMLElement, texte: string) => [...page.querySelectorAll('button')].find((b) => b.textContent?.trim() === texte)!;
  const cliquer = async ({ page, fixture }: Affichage, texte: string) => {
    bouton(page, texte).click();
    await fixture.whenStable();
  };
  const deposer = async ({ fixture }: Affichage, fichier: File) => {
    const accord = fixture.debugElement.query(By.directive(DemandeAccord));
    accord.query(By.css('#acc-fichier')).triggerEventHandler('change', { target: { files: [fichier] } });
    await fixture.whenStable();
  };
  const atteindreSeuil = async (seuil: Partial<SeuilAtteint> = {}) => {
    virements.preparer.mockReturnValue(refus(422, { ...SEUIL, ...seuil }));
    const ecran = await afficher();
    document.body.appendChild(ecran.page);
    ecran.saisir('vir-montant', '9000');
    await ecran.envoyer('form.saisie');
    return ecran;
  };

  it('CU-707 : seuil atteint -> motif et justificatif obligatoires, puis « Bloqué, en attente de votre conseiller »', async () => {
    const ecran = await atteindreSeuil();
    const { page, saisir, envoyer, execute } = ecran;
    expect(page.querySelector('[data-test="seuil"]')?.textContent).toBe(SEUIL.message);
    expect(page.textContent).toContain('uniquement des documents fictifs');
    expect(page.querySelector('#vir-code')).toBeNull();
    expect(document.activeElement?.textContent).toBe('Accord de votre conseiller nécessaire');

    await envoyer('app-demande-accord form');
    expect(page.querySelector('#acc-motif-erreur')?.textContent).toBe('Indiquez le motif de votre virement.');
    expect(document.activeElement?.id).toBe('acc-motif');
    saisir('acc-motif', ' Voiture ');
    await envoyer('app-demande-accord form');
    expect(page.querySelector('#acc-fichier-erreur')?.textContent).toBe('Ajoutez un justificatif.');
    const lourd = new File(['x'], 'a.pdf');
    Object.defineProperty(lourd, 'size', { value: 10 * 1024 * 1024 + 1 });
    await deposer(ecran, lourd);
    await envoyer('app-demande-accord form');
    expect(page.querySelector('#acc-fichier-erreur')?.textContent).toBe('Fichier trop lourd : 10 Mo maximum.');
    expect(virements.demander).not.toHaveBeenCalled();

    // Envoi interrompu, puis nouvel essai : la même clé, donc une seule demande.
    const fichier = new File(['x'], 'facture.pdf');
    await deposer(ecran, fichier);
    virements.demander.mockReturnValueOnce(refus(0, null)).mockReturnValueOnce(refus(400, { message: 'Fichier refusé', termine: false }));
    await envoyer('app-demande-accord form');
    expect(page.querySelector('#acc-fichier-erreur')?.textContent).toContain('ne sera pas envoyée deux fois');
    await envoyer('app-demande-accord form');
    expect(page.querySelector('#acc-fichier-erreur')?.textContent).toBe('Fichier refusé');
    virements.demandes.mockReturnValue(of([DEMANDE]));
    await envoyer('app-demande-accord form');
    const cles = virements.demander.mock.calls.map((c) => c[3]);
    expect(cles).toHaveLength(3);
    expect(new Set(cles).size).toBe(1);
    expect(virements.demander).toHaveBeenLastCalledWith({ beneficiaireId: 5, montant: '9000', libelle: '' }, 'Voiture', fichier, cles[0]);
    expect(page.querySelector('.message')?.textContent).toBe('Bloqué, en attente de votre conseiller. Rien n’a été débité. Réponse au plus tard le 12/01/2027 à 10:00.');
    expect(document.activeElement).toBe(page.querySelector('.message'));
    expect(page.querySelector('[data-test="demande-31"]')?.textContent).toContain('Bloqué, en attente de votre conseiller');
    expect(execute).not.toHaveBeenCalled();
    page.remove();
  });

  it('CU-707 : dépôt impossible -> message, pas de formulaire ; « Retour » revient à la saisie', async () => {
    const ecran = await atteindreSeuil({ depotPossible: false, messageDepot: 'Le dépôt de documents est indisponible.', environnementTest: false });
    expect(ecran.page.querySelector('[data-test="depot-impossible"]')?.textContent).toBe('Le dépôt de documents est indisponible.');
    expect(ecran.page.querySelector('#acc-fichier')).toBeNull();
    await cliquer(ecran, 'Retour');
    expect(document.activeElement?.id).toBe('vir-montant');
    ecran.page.remove();
  });

  it('CU-707 : « Retour » garde le bénéficiaire, le montant et le libellé ; le virement suivant repart vide', async () => {
    virements.preparer.mockReturnValueOnce(refus(422, SEUIL)).mockReturnValueOnce(refus(422, { message: 'Solde insuffisant', termine: false }));
    const ecran = await afficher();
    const { page, saisir, envoyer, choisir } = ecran;
    const champs = () => ['vir-beneficiaire', 'vir-montant', 'vir-libelle'].map((id) => page.querySelector<HTMLInputElement>(`#${id}`)!.value);
    await choisir('6');
    saisir('vir-montant', '22 900,50');
    saisir('vir-libelle', 'Voiture');
    await envoyer('form.saisie');
    await cliquer(ecran, 'Retour');
    expect(champs()).toEqual(['6', '22 900,50', 'Voiture']);
    // Un refus sous le champ ne vide pas la saisie reprise.
    await envoyer('form.saisie');
    expect(champs()).toEqual(['6', '22 900,50', 'Voiture']);
    await envoyer('form.saisie');
    await cliquer(ecran, 'Annuler');
    expect(champs()).toEqual(['6', '', '']);
  });

  it('CU-707 : accord devenu inutile -> retour à la saisie avec le message ; 401 ne montre rien', async () => {
    const ecran = await atteindreSeuil();
    ecran.saisir('acc-motif', 'Voiture');
    await deposer(ecran, new File(['x'], 'a.pdf'));
    virements.demander.mockReturnValueOnce(refus(401, null)).mockReturnValueOnce(refus(409, { message: 'Accord inutile.', termine: true }));
    await ecran.envoyer('app-demande-accord form');
    expect(ecran.page.querySelector('app-demande-accord [role=alert]')).toBeNull();
    await ecran.envoyer('app-demande-accord form');
    expect(ecran.page.querySelector('.message')?.textContent).toBe('Accord inutile.');
    expect(ecran.page.querySelector('form.saisie')).not.toBeNull();
    ecran.page.remove();
  });

  it('CU-707 : seuil atteint à la signature -> le même virement est proposé au conseiller', async () => {
    const { page, saisir, envoyer } = await afficher();
    saisir('vir-montant', '9000');
    await envoyer('form.saisie');
    virements.signer.mockReturnValue(refus(409, { ...SEUIL, termine: true }));
    await envoyer('form.signature');
    expect(page.querySelector('[data-test="seuil"]')?.textContent).toBe(SEUIL.message);
    expect(page.querySelector('app-demande-accord .recap')?.textContent).toMatch(/9\s000,00/);
    expect(page.querySelector('#vir-code')).toBeNull();
  });

  it('CU-707 : connexion coupée à la signature -> saisie fermée, message en haut avec le focus, tout est relu, rien n’est renvoyé', async () => {
    const { page, saisir, envoyer, execute } = await afficher();
    document.body.appendChild(page);
    saisir('vir-montant', '10');
    await envoyer('form.saisie');
    virements.demandes.mockReturnValue(refus(0, null));
    virements.signer.mockReturnValue(refus(0, new TypeError('Failed to fetch')));
    saisir('vir-code', '123456');
    await envoyer('form.signature');
    const message = page.querySelector('.virement > .message');
    expect(message?.textContent).toBe('La connexion a été coupée. Votre virement est peut-être déjà parti : vérifiez l’historique de vos mouvements avant de recommencer.');
    expect(document.activeElement).toBe(message);
    expect(page.querySelector('#vir-code')).toBeNull();
    expect(page.querySelector<HTMLInputElement>('#vir-montant')?.value).toBe('');
    expect(execute).toHaveBeenCalledOnce();
    expect(virements.demandes).toHaveBeenCalledTimes(2);
    expect(virements.signer).toHaveBeenCalledOnce();
    page.remove();
  });

  it('CU-707 : statuts de mes demandes ; signer un virement autorisé ; annuler après confirmation', async () => {
    const jusquAu = '2027-01-08T10:30:00Z';
    virements.demandes.mockReturnValue(of([
      { ...DEMANDE, id: 1, statut: 'AUTORISE' }, { ...DEMANDE, id: 2 }, { ...DEMANDE, id: 3, statut: 'REFUSE', motifDecision: 'Facture illisible' },
      { ...DEMANDE, id: 4, statut: 'ANNULE', justificatif: false }, { ...DEMANDE, id: 5, statut: 'EXECUTE' }, { ...DEMANDE, id: 6, statut: 'AUTORISE', codesBloquesJusquAu: jusquAu },
    ]));
    const ecran = await afficher();
    const { page, fixture, envoyer, saisir, execute } = ecran;
    const ligne = (id: number) => page.querySelector<HTMLElement>(`[data-test="demande-${id}"]`)!;
    expect(ligne(1).textContent).toContain('Autorisé, à signer');
    expect(ligne(2).textContent).toContain('Réponse au plus tard le 12/01/2027 à 10:00');
    expect(ligne(3).textContent).toContain('Motif du refus : Facture illisible');
    expect(ligne(4).querySelectorAll('button')).toHaveLength(0);
    expect(ligne(5).textContent).toContain('Signé');
    expect(ligne(6).textContent).toContain('nouveau code possible à partir du 08/01/2027 à 11:30');
    expect(bouton(ligne(2), 'Signer mon virement')).toBeUndefined();
    expect(bouton(ligne(5), 'Annuler ma demande')).toBeUndefined();

    bouton(ligne(1), 'Signer mon virement').click();
    await fixture.whenStable();
    expect(virements.codeDemande).toHaveBeenCalledWith(1);
    saisir('vir-code', '123456');
    await envoyer('form.signature');
    expect(virements.signer).toHaveBeenCalledWith(40, '123456');
    expect(execute).toHaveBeenCalledOnce();
    expect(virements.demandes).toHaveBeenCalledTimes(2);

    bouton(ligne(2), 'Annuler ma demande').click();
    await fixture.whenStable();
    bouton(ligne(2), 'Non, la garder').click();
    await fixture.whenStable();
    expect(virements.annulerDemande).not.toHaveBeenCalled();
    bouton(ligne(2), 'Annuler ma demande').click();
    await fixture.whenStable();
    bouton(ligne(2), 'Oui, annuler ma demande').click();
    await fixture.whenStable();
    expect(virements.annulerDemande.mock.calls[0][0].statut).toBe('BLOQUE');
    expect(page.querySelector('app-demandes-conseiller .message')?.textContent).toBe('Votre demande est annulée. Rien n’a été débité.');
  });

  it('CU-707 : refus du serveur, justificatif et liste illisible -> messages clairs', async () => {
    virements.demandes.mockReturnValue(of([{ ...DEMANDE, statut: 'AUTORISE' }]));
    const ecran = await afficher();
    const { page, fixture } = ecran;
    const message = () => page.querySelector('app-demandes-conseiller .message')?.textContent;
    virements.codeDemande.mockReturnValueOnce(refus(409, { message: 'Solde insuffisant', termine: false }));
    await cliquer(ecran, 'Signer mon virement');
    expect(message()).toBe('Solde insuffisant');
    expect(page.querySelector('#vir-code')).toBeNull();

    URL.createObjectURL = vi.fn(() => 'blob:x');
    URL.revokeObjectURL = vi.fn();
    const clic = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    await cliquer(ecran, 'Voir mon justificatif');
    expect((clic.mock.contexts[0] as HTMLAnchorElement).download).toBe('justificatif-demande-31.png');
    clic.mockRestore();
    virements.justificatif.mockReturnValueOnce(refus(503, new Blob()));
    await cliquer(ecran, 'Voir mon justificatif');
    expect(message()).toContain('ne peut pas être lu');

    virements.demandes.mockReturnValue(refus(500, null));
    const autre = TestBed.createComponent(DemandesConseiller);
    await autre.whenStable();
    expect((autre.nativeElement as HTMLElement).textContent).toContain('momentanément indisponibles');
    virements.demandes.mockReturnValue(refus(401, null));
    const fermee = TestBed.createComponent(DemandesConseiller);
    await fermee.whenStable();
    expect((fermee.nativeElement as HTMLElement).textContent?.trim()).toBe('');
    await fixture.whenStable();
  });

  it('un backend qui ne répond pas donne un message compréhensible', async () => {
    virements.preparer.mockReturnValue(refus(0, null));
    const { page, saisir, envoyer } = await afficher();
    saisir('vir-montant', '10');
    await envoyer('form.saisie');
    expect(page.querySelector('[role=alert]')?.textContent).toBe(
      'Le virement est momentanément indisponible. Veuillez réessayer plus tard.',
    );
  });

  it('critère 16 : sans bénéficiaire, invite à en ajouter un ; liste indisponible -> message', async () => {
    beneficiaires.lister.mockReturnValue(of([]));
    let { page } = await afficher();
    expect(page.querySelector('.vide')?.textContent).toContain('Aucun bénéficiaire enregistré.');
    expect(page.querySelector('a[href="/beneficiaires"]')).not.toBeNull();

    beneficiaires.lister.mockReturnValue(refus(500, null));
    ({ page } = await afficher());
    expect(page.querySelector('[role=alert]')?.textContent).toBe('Vos bénéficiaires sont momentanément indisponibles.');

    beneficiaires.lister.mockReturnValue(refus(401, null));
    ({ page } = await afficher());
    expect(page.querySelector('[role=alert]')).toBeNull();
  });
});
