import { CONSERVATION_MS, SimulationPerGardee, effacerSimulationPer, garderSimulationPer, lireSimulationPer } from './simulateur-per';

const SIMULATION: SimulationPerGardee = { versementInitial: 5000, versementMensuel: 100, versementAnnuel: 1000, ageDepart: 64 };

// CU-555 (BA, 17/12/2026) : simulation PER gardée dans ce navigateur 24 heures au plus, sans revenu, plafond ni identité.
describe('Simulation PER gardée dans le navigateur', () => {
  afterEach(() => localStorage.clear());

  it('est relue telle quelle pendant 24 heures, puis effacée à l’expiration', () => {
    garderSimulationPer(SIMULATION, 1_000);

    expect(Object.keys(JSON.parse(localStorage.getItem('simulation-per')!)).sort()).toEqual(
      ['ageDepart', 'expireLe', 'versementAnnuel', 'versementInitial', 'versementMensuel']);
    expect(lireSimulationPer(1_000 + CONSERVATION_MS - 1)).toEqual(SIMULATION);
    expect(lireSimulationPer(1_000 + CONSERVATION_MS)).toBeNull();
    expect(localStorage.getItem('simulation-per')).toBeNull();
  });

  it('illisible ou incomplète : ignorée et effacée ; stockage refusé : aucune erreur', () => {
    localStorage.setItem('simulation-per', '{pas du json');
    expect(lireSimulationPer()).toBeNull();
    localStorage.setItem('simulation-per', JSON.stringify({ versementInitial: 5000, expireLe: Date.now() + 1000 }));
    expect(lireSimulationPer()).toBeNull();

    const ecrire = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('quota');
    });
    expect(() => garderSimulationPer(SIMULATION)).not.toThrow();
    ecrire.mockRestore();
    const retirer = vi.spyOn(Storage.prototype, 'removeItem').mockImplementation(() => {
      throw new Error('refus');
    });
    expect(() => effacerSimulationPer()).not.toThrow();
    retirer.mockRestore();
  });

  it('CU-708 : simulation gardée par l’ancienne version → lue sans son capital, versement annuel à 0', () => {
    localStorage.setItem('simulation-per', JSON.stringify({ versementInitial: 5000, versementMensuel: 100, ageDepart: 64, capital: 52000, expireLe: Date.now() + 1000 }));
    expect(lireSimulationPer()).toEqual({ ...SIMULATION, versementAnnuel: 0 });
  });
});
