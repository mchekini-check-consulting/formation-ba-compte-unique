import { eurosCourts, messageDisponible, messageMinimum, messageReste } from './arbitrage';

// AV-08 / PER-12 : messages des règles, avec les montants comme le serveur (centimes seulement s'il y en a).
describe('arbitrage', () => {
  it('eurosCourts : espace insécable des milliers, centimes seulement s’il y en a', () => {
    expect(eurosCourts(2000)).toBe('2\u00a0000\u00a0€');
    expect(eurosCourts(26.96)).toBe('26,96\u00a0€');
    expect(eurosCourts(0)).toBe('0\u00a0€');
    expect(eurosCourts(1234567.5)).toBe('1\u00a0234\u00a0567,50\u00a0€');
  });

  it('Messages du minimum, du disponible et du reste', () => {
    expect(messageMinimum(50)).toBe('Le montant minimum par support est de 50\u00a0€');
    expect(messageDisponible(2000)).toBe('Montant disponible : 2\u00a0000\u00a0€');
    expect(messageReste(50)).toBe('Il vous resterait moins de 50\u00a0€ sur ce support : arbitrez la totalité.');
  });
});
