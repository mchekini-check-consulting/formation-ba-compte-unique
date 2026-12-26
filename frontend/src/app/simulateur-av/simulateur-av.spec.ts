import { CONSERVATION_MS, SimulationGardee, effacerSimulation, garderSimulation, lireSimulation } from './simulateur-av';

const SIMULATION: SimulationGardee = { versementInitial: 10000, versementProgramme: 100, frequence: 'MENSUELLE', dureeAns: 8 };

// CU-548 scénario 6 (BA, 17/12/2026) : simulation gardée dans ce navigateur 24 heures au plus, sans donnée d'identité.
describe('Simulation d’assurance vie gardée dans le navigateur', () => {
  afterEach(() => localStorage.clear());

  it('est relue telle quelle pendant 24 heures, puis effacée à l’expiration', () => {
    garderSimulation(SIMULATION, 1_000);

    expect(Object.keys(JSON.parse(localStorage.getItem('simulation-assurance-vie')!)).sort()).toEqual(
      ['dureeAns', 'expireLe', 'frequence', 'versementInitial', 'versementProgramme']);
    expect(lireSimulation(1_000 + CONSERVATION_MS - 1)).toEqual(SIMULATION);
    expect(lireSimulation(1_000 + CONSERVATION_MS)).toBeNull();
    expect(localStorage.getItem('simulation-assurance-vie')).toBeNull();
  });

  it('illisible ou incomplète : ignorée et effacée ; effacerSimulation la retire', () => {
    localStorage.setItem('simulation-assurance-vie', '{pas du json');
    expect(lireSimulation()).toBeNull();
    localStorage.setItem('simulation-assurance-vie', JSON.stringify({ ...SIMULATION, frequence: 'ANNUELLE', expireLe: Date.now() + 1000 }));
    expect(lireSimulation()).toBeNull();
    expect(lireSimulation()).toBeNull();

    garderSimulation(SIMULATION);
    effacerSimulation();
    expect(lireSimulation()).toBeNull();
  });

  it('stockage refusé par le navigateur : aucune erreur', () => {
    const ecrire = vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('quota');
    });
    expect(() => garderSimulation(SIMULATION)).not.toThrow();
    ecrire.mockRestore();
    const lire = vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('refus');
    });
    const retirer = vi.spyOn(Storage.prototype, 'removeItem').mockImplementation(() => {
      throw new Error('refus');
    });
    expect(lireSimulation()).toBeNull();
    lire.mockRestore();
    retirer.mockRestore();
  });

  it('CU-708 : simulation gardée par l’ancienne version → lue sans son capital', () => {
    localStorage.setItem('simulation-assurance-vie', JSON.stringify({ ...SIMULATION, capital: 22000, expireLe: Date.now() + 1000 }));
    expect(lireSimulation()).toEqual(SIMULATION);
  });
});
