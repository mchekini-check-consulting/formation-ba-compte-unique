import { MESSAGE_FONDS_EUROS, TOTAL, calculer, convertir, messageMinimum, messageMinimumActuelle, partager, selonMontants, selonParts } from './repartition';

// GL-01 (CU-525), décisions PO du 03/12/2026 : mêmes règles d'arrondi que le serveur (RepartitionGestionLibreTest).
describe('Répartition en gestion libre', () => {
  it('critère 1 : 1 000 € à 60 % fonds en euros / 40 % UC → 600 € et 400 €', () => {
    expect(selonParts(1000, ['FONDS_EUROS', 'QZ1'], [60, 40]).map((l) => l.montant)).toEqual([600, 400]);
  });

  it('PO : 33,33 / 33,33 / 33,34 % sur 100 € avec le fonds en euros : le centime restant va au fonds en euros', () => {
    expect(selonParts(100, ['QZ1', 'FONDS_EUROS', 'QZ2'], [33.33, 33.33, 33.34]).map((l) => l.montant)).toEqual([33.33, 33.33, 33.34]);
    expect(selonParts(100, ['QZ1', 'FONDS_EUROS', 'QZ2'], [33.34, 33.33, 33.33]).map((l) => l.montant)).toEqual([33.34, 33.33, 33.33]);
    expect(selonParts(100.01, ['QZ1', 'FONDS_EUROS', 'QZ2'], [33.33, 33.33, 33.34]).map((l) => l.montant)).toEqual([33.33, 33.34, 33.34]);
  });

  it('PO : sans fonds en euros, le centime restant va à la plus grosse ligne de la saisie (la première si égalité)', () => {
    expect(selonParts(100.01, ['QZ1', 'QZ2', 'QZ3'], [33.33, 33.33, 33.34]).map((l) => l.montant)).toEqual([33.33, 33.33, 33.35]);
    expect(selonParts(0.02, ['QZ1', 'QZ2', 'QZ3'], [33.33, 33.33, 33.34]).map((l) => l.montant)).toEqual([0, 0, 0.02]);
    expect(partager(1, ['QZ1', 'QZ2'], [50, 50], 100)).toEqual([1, 0]);
  });

  it('PO : saisie en € : parts en % au centième, total exact, reste à la plus grosse ligne', () => {
    expect(selonMontants(1000, ['QZ1', 'QZ3', 'QZ2'], [333.33, 333.33, 333.34]).map((l) => l.partPct)).toEqual([33.33, 33.33, 33.34]);
  });

  it('critères 2 et 3 : total différent de 100 %, ligne sous le minimum, saisie invalide', () => {
    expect(calculer(500, 'POURCENTAGE', ['FONDS_EUROS', 'QZ1'], [60, 30], 50).erreur).toBe(TOTAL);
    expect(calculer(500, 'MONTANT', ['FONDS_EUROS', 'QZ1'], [470, 30], 50).erreur).toBe('Le montant minimum par support est de 50 €');
    expect(calculer(500, 'MONTANT', ['FONDS_EUROS', 'QZ1'], [400, 50], 50).erreur).toBe(TOTAL);
    expect(calculer(500, 'POURCENTAGE', ['FONDS_EUROS', 'QZ1'], [60, 40], 50)).toEqual({
      lignes: [{ codeSupport: 'FONDS_EUROS', montant: 300, partPct: 60 }, { codeSupport: 'QZ1', montant: 200, partPct: 40 }],
      erreur: '',
    });
    expect(calculer(500, 'POURCENTAGE', [], [], 50).erreur).toBe(TOTAL);
    expect(calculer(500, 'POURCENTAGE', ['', 'QZ1'], [60, 40], 50).erreur).toContain('Choisissez un support');
    expect(calculer(500, 'POURCENTAGE', ['QZ1', 'QZ1'], [60, 40], 50).erreur).toContain('qu’une fois');
    expect(calculer(500, 'POURCENTAGE', ['FONDS_EUROS', 'QZ1'], [Number.NaN, 40], 50).erreur).toContain('part positive');
    expect(calculer(500, 'POURCENTAGE', ['FONDS_EUROS', 'QZ1'], [100, 0], 50).erreur).toContain('part positive');
  });

  it('paramètre : le message suit le minimum (75 €, 62,50 €)', () => {
    expect(messageMinimum(75)).toBe('Le montant minimum par support est de 75 €');
    expect(messageMinimumActuelle(62.5)).toContain('moins de 62,50 € sur un support');
    expect(MESSAGE_FONDS_EUROS).toBe('Votre versement est placé sur le fonds en euros. Vous pouvez choisir vos supports à tout moment.');
  });

  it('PO : bascule % ↔ € pour le même montant ; montant manquant : lignes vidées', () => {
    expect(convertir(100, 'MONTANT', ['QZ1', 'FONDS_EUROS', 'QZ2'], [33.33, 33.33, 33.34])).toEqual([33.33, 33.33, 33.34]);
    expect(convertir(1000, 'POURCENTAGE', ['FONDS_EUROS', 'QZ1'], [600, 400])).toEqual([60, 40]);
    expect(convertir(Number.NaN, 'MONTANT', ['QZ1'], [100])).toEqual([Number.NaN]);
    // Recette PO du 04/12 : une répartition incomplète n'est jamais complétée par la bascule.
    expect(convertir(500, 'MONTANT', ['FONDS_EUROS', 'QZ1'], [60, 30])).toEqual([300, 150]);
    expect(convertir(1000, 'POURCENTAGE', ['FONDS_EUROS', 'QZ1'], [470, 30])).toEqual([47, 3]);
    expect(convertir(300, 'POURCENTAGE', ['QZ1', 'QZ2'], [100, 100])).toEqual([33.33, 33.33]);
    expect(convertir(100, 'MONTANT', ['QZ1'], [Number.NaN])).toEqual([Number.NaN]);
  });
});
