import { IDENTITE_EXEMPLE as IDENTITE_VALIDE } from './exemple';
import {
  ContextePiece,
  DEPENDANCES,
  Identite,
  Reponses,
  bornesNaissance,
  carteProlongee,
  codePostalValide,
  controleExpiration,
  erreurEnDirect,
  expirationAcceptee,
  finDeValidite,
  saisieComplete,
  TAILLE_MAX_OCTETS,
  emailValide,
  lireDate,
  refusFichier,
  sansErreur,
  validerIdentite,
  validerReponses,
  versIso,
} from './regles';


const AUJOURDHUI = new Date(2026, 10, 3);

describe("Règles de l'étape « M'identifier »", () => {
  it('lit les dates JJ/MM/AAAA et refuse les dates impossibles', () => {
    expect(lireDate('14/05/1990')).toEqual(new Date(1990, 4, 14));
    expect(lireDate('31/02/2020')).toBeNull();
    expect(lireDate('1990-05-14')).toBeNull();
    expect(versIso('14/05/1990')).toBe('1990-05-14');
  });

  it('accepte une identité complète', () => {
    expect(validerIdentite(IDENTITE_VALIDE, AUJOURDHUI)).toEqual({});
  });

  it('signale chaque champ obligatoire manquant (CUB-8)', () => {
    const vide = Object.fromEntries(Object.keys(IDENTITE_VALIDE).map((c) => [c, ''])) as unknown as Identite;
    const erreurs = validerIdentite(vide, AUJOURDHUI);
    expect(Object.keys(erreurs).sort()).toEqual(
      [
        'communeNaissance', 'codePostal', 'dateExpiration', 'dateNaissance', 'email', 'mobile', 'nationalite',
        'nomNaissance', 'numeroPiece', 'prenoms', 'ville', 'voie',
      ].sort(),
    );
  });

  it("refuse un e-mail, un mobile, un fixe ou un code postal mal formés", () => {
    const erreurs = validerIdentite(
      { ...IDENTITE_VALIDE, email: 'marie@', mobile: '01 23', fixe: '12', codePostal: '6900' },
      AUJOURDHUI,
    );
    expect(erreurs).toEqual({
      email: 'Adresse e-mail mal formée',
      mobile: 'Numéro mobile mal formé',
      fixe: 'Numéro de téléphone mal formé',
      codePostal: 'Code postal invalide',
    });
  });

  it.each([
    ['marie.dupont@exemple.fr', true],
    ['m@a.b.c', true],
    ['marie@exemple', false],
    ['marie@@exemple.fr', false],
    ['@exemple.fr', false],
    ['marie@', false],
    ['marie dupont@exemple.fr', false],
    ['marie@exemple..fr', false],
    ['marie@.fr', false],
  ])("contrôle le format de l'e-mail %s", (email, valide) => {
    expect(emailValide(email)).toBe(valide);
  });

  it.each([
    ['01000', 'France', true], ['98999', 'France', true], [' 69003 ', 'France', true],
    ['00000', 'France', false], ['00999', 'France', false], ['99000', 'France', false], ['6900', 'France', false],
    ['6900A', 'France', false],
    ['1000', 'Belgique', true], ['9999', 'Belgique', true], ['0999', 'Belgique', false], ['10000', 'Belgique', false],
    ['SW1A 1AA', 'Autre pays', true], ['10-100', 'Autre pays', true], ['123', 'Autre pays', true],
    ['12', 'Autre pays', false], ['12345678901', 'Autre pays', false], ['000', 'Autre pays', false],
    ['0 0-0', 'Autre pays', false], ['75_001', 'Autre pays', false],
  ])('code postal %s pour %s : valide = %s', (code, pays, valide) => {
    expect(codePostalValide(code, pays)).toBe(valide);
    expect(validerIdentite({ ...IDENTITE_VALIDE, codePostal: code, paysAdresse: pays }, AUJOURDHUI).codePostal).toBe(
      valide ? undefined : 'Code postal invalide',
    );
  });

  it('borne la date de naissance : pas de date future, majeure, 120 ans au plus, date possible', () => {
    const naissance = (d: string) => validerIdentite({ ...IDENTITE_VALIDE, dateNaissance: d }, AUJOURDHUI).dateNaissance;
    expect(naissance('03/11/2008')).toBeUndefined();
    expect(naissance('04/11/2008')).toBe('Vous devez être majeure pour ouvrir un compte');
    expect(naissance('04/11/2026')).toBe('Date de naissance invalide');
    expect(naissance('03/11/1906')).toBeUndefined();
    expect(naissance('02/11/1906')).toBe('Date de naissance invalide');
    expect(naissance('31/02/1990')).toBe('Date de naissance invalide');
    expect(naissance('1990')).toBe('Date de naissance invalide');
    expect(bornesNaissance(AUJOURDHUI)).toEqual({ min: new Date(1906, 10, 3), max: new Date(2008, 10, 3) });
  });

  it("refuse une pièce expirée, mais l'accepte jusqu'au jour de son expiration", () => {
    const expiration = (d: string, i: Partial<Identite> = {}) =>
      validerIdentite({ ...IDENTITE_VALIDE, ...i, dateExpiration: d }, AUJOURDHUI).dateExpiration;
    expect(expiration('03/11/2026')).toBeUndefined();
    expect(expiration('02/11/2026', { typePiece: 'TITRE_SEJOUR' })).toBe("Votre pièce d'identité est expirée");
    expect(expiration('31/02/2031')).toBe("Date d'expiration invalide");
    expect(expiration('2031')).toBe("Date d'expiration invalide");
  });

  describe("exception des cartes d'identité françaises prolongées de 5 ans", () => {
    const CNI: ContextePiece = { typePiece: 'CARTE_NATIONALE_IDENTITE', nationalite: 'FRANCE', dateNaissance: '01/01/1980' };

    it.each([
      ['01/01/2014', false],
      ['02/01/2014', true],
      ['31/12/2023', true],
      ['01/01/2024', false],
    ])('date imprimée %s : prolongée = %s', (imprimee, prolongee) => {
      expect(carteProlongee(lireDate(imprimee)!, CNI)).toBe(prolongee);
    });

    it('seulement pour une carte française délivrée à une majeure (date imprimée moins 10 ans)', () => {
      const imprimee = new Date(2022, 5, 30);
      expect(carteProlongee(imprimee, { ...CNI, typePiece: 'TITRE_SEJOUR' })).toBe(false);
      expect(carteProlongee(imprimee, { ...CNI, nationalite: 'UE_HORS_FRANCE' })).toBe(false);
      expect(carteProlongee(imprimee, { ...CNI, dateNaissance: '' })).toBe(false);
      expect(carteProlongee(imprimee, { ...CNI, dateNaissance: '30/06/1994' })).toBe(true);
      expect(carteProlongee(imprimee, { ...CNI, dateNaissance: '01/07/1994' })).toBe(false);
    });

    it('valable jusqu’à la date imprimée + 5 ans', () => {
      const le13decembre = new Date(2026, 11, 13);
      expect(finDeValidite(new Date(2023, 2, 1), CNI)).toEqual(new Date(2028, 2, 1));
      expect(expirationAcceptee(new Date(2021, 11, 13), CNI, le13decembre)).toBe(true);
      expect(expirationAcceptee(new Date(2021, 11, 12), CNI, le13decembre)).toBe(false);
      expect(controleExpiration('30/06/2022', CNI, le13decembre)).toBeNull();
      expect(controleExpiration('30/06/2022', { ...CNI, typePiece: 'TITRE_SEJOUR' }, le13decembre)).toBe(
        "Votre pièce d'identité est expirée",
      );
    });
  });

  it('contrôle en direct seulement une saisie complète, et donne les dépendances', () => {
    expect(erreurEnDirect('dateNaissance', { ...IDENTITE_VALIDE, dateNaissance: '31/02/19' }, AUJOURDHUI)).toBeNull();
    expect(erreurEnDirect('dateNaissance', { ...IDENTITE_VALIDE, dateNaissance: '31/02/1990' }, AUJOURDHUI)).toBe(
      'Date de naissance invalide',
    );
    expect(erreurEnDirect('codePostal', { ...IDENTITE_VALIDE, codePostal: '' }, AUJOURDHUI)).toBeNull();
    expect(erreurEnDirect('codePostal', { ...IDENTITE_VALIDE, codePostal: '00000' }, AUJOURDHUI)).toBe('Code postal invalide');
    expect(erreurEnDirect('email', IDENTITE_VALIDE, AUJOURDHUI)).toBeNull();
    expect(saisieComplete('dateExpiration', IDENTITE_VALIDE)).toBe(true);
    expect(DEPENDANCES['dateExpiration']).toEqual(['dateNaissance', 'typePiece', 'nationalite']);
  });
});

describe('Règles du fichier de la pièce (CUB-9)', () => {
  it('accepte PNG, JPEG, BMP, GIF ou PDF de 2 Mo maximum', () => {
    expect(refusFichier({ name: 'recto.jpg', type: 'image/jpeg', size: TAILLE_MAX_OCTETS })).toBeNull();
    expect(refusFichier({ name: 'piece.PDF', type: '', size: 1000 })).toBeNull();
  });

  it('refuse un autre format ou un fichier trop lourd, avec le motif', () => {
    expect(refusFichier({ name: 'piece.docx', type: 'application/msword', size: 1000 })).toBe(
      'Format non accepté : PNG, JPEG, BMP, GIF ou PDF uniquement',
    );
    expect(refusFichier({ name: 'piece.png', type: 'image/png', size: 3.4 * 1024 * 1024 })).toBe(
      'Fichier trop lourd (3,4 Mo) : 2 Mo maximum',
    );
  });
});

describe('Règles des questions obligatoires (CUB-12)', () => {
  const complet: Reponses = {
    origineFonds: 'Salaire',
    origineAutre: '',
    objetRelation: 'Épargne',
    pep: 'Non',
    residenceEtranger: 'Non',
    residences: [{ pays: '', nif: '' }],
    consentementIdentite: true,
    consentementSituation: false,
  };

  it('accepte des réponses complètes, sans le consentement facultatif', () => {
    expect(sansErreur(validerReponses(complet))).toBe(true);
  });

  it('signale chaque question sans réponse et le consentement obligatoire', () => {
    const erreurs = validerReponses({
      ...complet,
      origineFonds: '',
      objetRelation: '',
      pep: '',
      residenceEtranger: '',
      consentementIdentite: false,
    });
    expect(Object.keys(erreurs).sort()).toEqual(
      ['consentementIdentite', 'objetRelation', 'origineFonds', 'pep', 'residenceEtranger'].sort(),
    );
  });

  it('demande de préciser « Autre »', () => {
    expect(validerReponses({ ...complet, origineFonds: 'Autre' }).origineFonds).toBe("Précisez l'origine des fonds");
    expect(validerReponses({ ...complet, origineFonds: 'Autre', origineAutre: 'Gain au jeu' })).toEqual({});
  });

  it('demande chaque pays et numéro fiscal si résidence hors de France', () => {
    const erreurs = validerReponses({
      ...complet,
      residenceEtranger: 'Oui',
      residences: [{ pays: 'Belgique', nif: '' }, { pays: '', nif: '123' }],
    });
    expect(erreurs.residences).toEqual([
      { nif: 'Ce champ est obligatoire' },
      { pays: 'Indiquez chaque pays de résidence fiscale' },
    ]);
    expect(
      validerReponses({ ...complet, residenceEtranger: 'Oui', residences: [{ pays: 'Belgique', nif: 'BE1' }] }),
    ).toEqual({});
  });
});
