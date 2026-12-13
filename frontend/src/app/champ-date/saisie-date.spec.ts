import { ecrireDate, formaterDate, plusJours, plusMois, positionCurseur, semainesDuMois } from './saisie-date';

describe('Saisie guidée des dates (PO, 13/12/2026)', () => {
  it.each([
    ['1', '1'],
    ['12', '12/'],
    ['123', '12/3'],
    ['1203', '12/03/'],
    ['12031', '12/03/1'],
    ['12031958', '12/03/1958'],
  ])('en frappe, %s devient %s', (brut, attendu) => {
    expect(formaterDate(brut)).toBe(attendu);
  });

  it('n’accepte que des chiffres, 8 au plus', () => {
    expect(formaterDate('1a2b')).toBe('12/');
    expect(formaterDate('120319581234')).toBe('12/03/1958');
    expect(formaterDate('abc')).toBe('');
  });

  it('effacer retire aussi le « / »', () => {
    // « 12/ » + Retour arrière : le navigateur donne « 12 », qui reste « 12 » (pas de « / » rajouté)
    expect(formaterDate('12', true)).toBe('12');
    expect(formaterDate('1', true)).toBe('1');
    expect(formaterDate('12/03', true)).toBe('12/03');
    expect(formaterDate('12/0', true)).toBe('12/0');
    expect(formaterDate('12/03/195', true)).toBe('12/03/195');
  });

  it('un copier-coller de « 12031958 » ou « 12/03/1958 » donne 12/03/1958', () => {
    expect(formaterDate('12031958')).toBe('12/03/1958');
    expect(formaterDate('12/03/1958')).toBe('12/03/1958');
    expect(formaterDate(' 12.03.1958 ')).toBe('12/03/1958');
  });

  it('garde le curseur derrière les mêmes chiffres', () => {
    expect(positionCurseur('12', 2, '12/')).toBe(3);
    expect(positionCurseur('12', 2, '12', true)).toBe(2);
    expect(positionCurseur('12/031958', 6, '12/03/1958')).toBe(7);
    expect(positionCurseur('12/03/1958', 0, '12/03/1958')).toBe(0);
    expect(positionCurseur('12/03/19589', 11, '12/03/1958')).toBe(10);
  });

  it('calcule les jours et les mois du calendrier', () => {
    expect(ecrireDate(new Date(1958, 2, 12))).toBe('12/03/1958');
    expect(plusJours(new Date(2026, 11, 31), 1)).toEqual(new Date(2027, 0, 1));
    expect(plusMois(new Date(2026, 0, 31), 1)).toEqual(new Date(2026, 1, 28));
    // Décembre 2026 commence un mardi : une case vide le lundi, 5 semaines.
    const semaines = semainesDuMois(2026, 11);
    expect(semaines).toHaveLength(5);
    expect(semaines[0][0]).toBeNull();
    expect(semaines[0][1]).toEqual(new Date(2026, 11, 1));
    expect(semaines.flat().filter((j) => j)).toHaveLength(31);
  });
});
