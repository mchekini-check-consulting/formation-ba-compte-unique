package com.example.compteunique.registre;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.arrondi.DecimalesParts;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.ValeurLiquidative;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.ConfigurationKafka.Topic;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.registre.CalculPositions.Position;
import com.example.compteunique.registre.MouvementRegistre.Operation;
import com.example.compteunique.registre.MouvementRegistre.Sens;
import com.example.compteunique.registre.MouvementRegistre.Type;

/**
 * CU-378 (TECH-10) : fonctions publiques du registre des mouvements (ADR-001, sections 2 à 3 bis). Le registre est en
 * ajout seul ; positions, prix moyen et primes nettes sont calculés à partir des mouvements. Chaque mouvement publie
 * « mouvement enregistré » (clé : contrat) ; l'instantané du jour publie « positions calculées » (clé : date métier).
 */
@Service
@Loggable
public class Registre {

	/**
	 * Position d'un contrat sur un support : parts (vides pour le fonds en euros), montant investi ou solde, et prix moyen
	 * d'achat en pleine précision (vide pour le fonds en euros ; AV-09 CU-334 : il ne change pas à la vente).
	 */
	public record PositionContrat(String codeSupport, BigDecimal nombreParts, BigDecimal montant, BigDecimal prixMoyen) {
	}

	/** AV-09 (CU-334) / PER-10 (CU-317) : un versement exécuté, une ligne par support, avec son événement d'origine. */
	public record VersementExecute(LocalDate dateValeur, String codeSupport, BigDecimal montant,
			UUID evenementOrigine) {
	}

	/** Comparaison d'un recalcul complet avec l'instantané du jour ; vrai s'ils sont identiques. */
	record Comparaison(LocalDate dateInstantane, boolean identique, boolean mouvementsDepuis, List<Position> recalcul,
			List<Position> instantane) {
	}

	private final MouvementRegistreRepository mouvements;
	private final JourneeRepository journees;
	private final InstantanePositionRepository instantanes;
	private final PurgeTestRepository purges;
	private final CatalogueService catalogue;
	private final Evenements evenements;
	private final DateMetier dateMetier;
	private final DecimalesParts decimales;
	private final boolean reprisesActives;

	@Autowired
	@SuppressWarnings("java:S107") // un service de module qui appelle plusieurs fonctions publiques (ADR-001)
	public Registre(MouvementRegistreRepository mouvements, JourneeRepository journees, InstantanePositionRepository instantanes,
			PurgeTestRepository purges, CatalogueService catalogue, Evenements evenements, DateMetier dateMetier,
			DecimalesParts decimales, @Value("${app.test.ordres-simules:false}") boolean reprisesActives) {
		this.mouvements = mouvements;
		this.journees = journees;
		this.instantanes = instantanes;
		this.purges = purges;
		this.catalogue = catalogue;
		this.evenements = evenements;
		this.dateMetier = dateMetier;
		this.decimales = decimales;
		this.reprisesActives = reprisesActives;
	}

	/** Ajoute le mouvement d'un ordre exécuté, puis l'instantané du jour si c'était le dernier attendu. */
	@Transactional
	public void enregistrerOrdreExecute(UUID evenementId, LocalDate jour, Operation operation) {
		mouvements.verrouillerJour(jour.toString());
		ajouter(operation, null, evenementId, jour);
		calculerSiComplet(jour);
	}

	/** « Exécution du jour terminée » : l'instantané est calculé dès que tous les mouvements annoncés sont là. */
	@Transactional
	public void executionTerminee(LocalDate jour, int ordresExecutes) {
		mouvements.verrouillerJour(jour.toString());
		if (!journees.existsById(jour)) {
			journees.saveAndFlush(new Journee(jour, ordresExecutes));
		}
		calculerSiComplet(jour);
	}

	/** Positions du contrat par support (non vides). */
	@Transactional(readOnly = true)
	public List<PositionContrat> positions(String numeroContrat) {
		return positionsAu(numeroContrat, dateMetier.aujourdhui());
	}

	/** AV-09 / PER-10 : positions du contrat à une date (mouvements dont la date de valeur est au plus tard ce jour). */
	@Transactional(readOnly = true)
	public List<PositionContrat> positionsAu(String numeroContrat, LocalDate jour) {
		return CalculPositions.positions(auPlusTard(mouvements(numeroContrat), jour)).stream()
				.map(p -> new PositionContrat(p.codeSupport(), p.nombreParts(), p.montant(), p.prixMoyen())).toList();
	}

	/**
	 * AV-09 / PER-10 : versements exécutés du contrat (versement initial de la souscription compris), sans les mouvements
	 * annulés ni les reprises de test, du plus ancien au plus récent ; une ligne par support.
	 */
	@Transactional(readOnly = true)
	public List<VersementExecute> versements(String numeroContrat) {
		return CalculPositions.effectifs(auPlusTard(mouvements(numeroContrat), dateMetier.aujourdhui())).stream()
				.filter(m -> m.getType() == Type.VERSEMENT)
				.map(m -> new VersementExecute(m.getDateValeur(), m.getCodeSupport(), m.getMontant(),
						m.getEvenementOrigine()))
				.toList();
	}

	/** AV-11 (CU-340) : une vente d'un rachat enregistrée au registre, avec son événement d'origine. */
	public record RachatExecute(UUID evenementOrigine, BigDecimal montant, LocalDate dateValeur, LocalDate dateMetier) {
	}

	/** AV-11 : rachats exécutés du contrat jusqu'à cette nuit d'exécution, sans les mouvements annulés. */
	@Transactional(readOnly = true)
	public List<RachatExecute> rachats(String numeroContrat, LocalDate jusquA) {
		return CalculPositions.effectifs(mouvements(numeroContrat)).stream()
				.filter(m -> m.getType() == Type.RACHAT && m.getEvenementOrigine() != null
						&& !m.getDateMetier().isAfter(jusquA))
				.map(m -> new RachatExecute(m.getEvenementOrigine(), m.getMontant(), m.getDateValeur(),
						m.getDateMetier()))
				.toList();
	}

	/** Primes nettes du contrat (AV-11) : versements moins la part de primes des rachats, au prorata. */
	@Transactional(readOnly = true)
	public BigDecimal primesNettes(String numeroContrat) {
		return CalculPositions.primesNettes(auPlusTard(mouvements(numeroContrat), dateMetier.aujourdhui()), this::vl);
	}

	/**
	 * AV-11 (CU-340) : valeur du contrat (argent d'un arbitrage en transit compris) et primes nettes, en pleine
	 * précision, pour le calcul des gains d'un rachat.
	 */
	public record SituationContrat(BigDecimal valeur, BigDecimal primesNettes) {

		private static SituationContrat de(CalculPositions.Situation s) {
			return new SituationContrat(s.valeur(), s.primes());
		}

	}

	/** AV-11 : situation du jour, pour l'estimation du récapitulatif. */
	@Transactional(readOnly = true)
	public SituationContrat situation(String numeroContrat) {
		LocalDate jour = dateMetier.aujourdhui();
		return SituationContrat.de(CalculPositions.situation(auPlusTard(mouvements(numeroContrat), jour), jour, this::vl));
	}

	/**
	 * AV-11 : situation juste avant un rachat exécuté, à lire une fois les mouvements de la nuit tous enregistrés
	 * (« positions calculées »). Même calcul que {@link #situation} ; vide si le rachat n'est pas au registre.
	 *
	 * @param rachat événements « ordre exécuté » du rachat ; avant : ceux des rachats de la même nuit à compter d'abord
	 */
	@Transactional(readOnly = true)
	public Optional<SituationContrat> situationAvant(String numeroContrat, Set<UUID> rachat, Set<UUID> avant) {
		return CalculPositions.situationAvant(mouvements(numeroContrat), rachat, avant, this::vl)
				.map(SituationContrat::de);
	}

	private BigDecimal vl(String support, LocalDate jour) {
		return catalogue.derniereValeurLiquidative(support, jour).map(ValeurLiquidative::valeur).orElse(null);
	}

	/**
	 * Positions du jour, avec leur prix moyen en pleine précision. Décision PO du 30/11/2026 : un mouvement dont la date
	 * de valeur est postérieure à la date métier ne compte pas encore.
	 */
	@Transactional(readOnly = true)
	List<Position> positionsDetaillees(String numeroContrat) {
		return CalculPositions.positions(auPlusTard(mouvements(numeroContrat), dateMetier.aujourdhui()));
	}

	/** Mouvements du contrat, annulés compris, dans l'ordre. Hors dev et qualif, jamais de reprise de test. */
	@Transactional(readOnly = true)
	List<MouvementRegistre> mouvements(String numeroContrat) {
		return mouvements.findByNumeroContratOrderByDateValeurAscIdAsc(numeroContrat).stream()
				.filter(m -> reprisesActives || m.getType() != Type.REPRISE_TEST).toList();
	}

	/** Contrats qui ont au moins un mouvement. */
	@Transactional(readOnly = true)
	List<String> contrats() {
		return mouvements.contrats();
	}

	/**
	 * Corrige une erreur : un mouvement d'annulation, puis un nouveau mouvement avec la bonne quantité ; l'original reste
	 * dans l'historique. Quantité : parts pour une unité de compte (à la même VL), euros pour le fonds en euros.
	 */
	@Transactional
	public MouvementRegistre corriger(UUID identifiant, BigDecimal quantite) {
		MouvementRegistre errone = mouvements.findByIdentifiant(identifiant).orElseThrow(MouvementIntrouvable::new);
		if (errone.getType() == Type.ANNULATION || mouvements.existsByMouvementAnnule(identifiant)) {
			throw new CorrectionImpossible("Ce mouvement est une annulation, ou il est déjà annulé.");
		}
		boolean fonds = errone.getNombreParts() == null;
		int echelleMax = fonds ? 2 : 6;
		if (quantite == null || quantite.signum() <= 0 || quantite.stripTrailingZeros().scale() > echelleMax) {
			throw new CorrectionImpossible("Indiquez une quantité positive (" + (fonds ? "euros et centimes"
					: "6 décimales au plus") + ").");
		}
		LocalDate jour = dateMetier.aujourdhui();
		ajouter(new Operation(errone.getNumeroContrat(), errone.getCodeSupport(), Type.ANNULATION,
				errone.getSens().inverse(), errone.getNombreParts(), errone.getValeurLiquidative(), errone.getMontant(),
				errone.getDateValeur()), identifiant, null, jour);
		BigDecimal montant = fonds ? quantite : Arrondi.euros(quantite.multiply(errone.getValeurLiquidative()));
		return ajouter(new Operation(errone.getNumeroContrat(), errone.getCodeSupport(), errone.getType(),
				errone.getSens(), fonds ? null : quantite, errone.getValeurLiquidative(), montant,
				errone.getDateValeur()), null, null, jour);
	}

	/** Recalcul complet depuis les mouvements, comparé au dernier instantané (vide sans instantané). */
	@Transactional(readOnly = true)
	Optional<Comparaison> comparer(String numeroContrat) {
		return journees.findFirstByCalculeeLeIsNotNullOrderByCalculeeLeDesc().map(journee -> {
			List<MouvementRegistre> tous = mouvements(numeroContrat);
			List<MouvementRegistre> jusquALInstantane = jusquA(tous, journee.getDateMetier(), journee.getDernierMouvementId());
			List<Position> recalcul = CalculPositions.positions(jusquALInstantane);
			List<Position> instantane = instantane(journee.getDateMetier(), numeroContrat);
			return new Comparaison(journee.getDateMetier(), identiques(recalcul, instantane),
					jusquALInstantane.size() < tous.size(), recalcul, instantane);
		});
	}

	/** Dernier instantané calculé, s'il y en a un. */
	@Transactional(readOnly = true)
	Optional<Journee> dernierInstantane() {
		return journees.findFirstByCalculeeLeIsNotNullOrderByCalculeeLeDesc();
	}

	@Transactional(readOnly = true)
	List<Position> instantane(LocalDate jour, String numeroContrat) {
		return instantanes.findByDateMetierAndNumeroContratOrderByCodeSupport(jour, numeroContrat).stream()
				.map(InstantanePosition::position).toList();
	}

	/**
	 * Dev et qualif seulement (contrôlé par l'appelant) : position de test, enregistrée comme un mouvement « reprise de
	 * test ». En euros (convertis en parts à la VL) ou en parts ; le fonds en euros reste en euros.
	 */
	@Transactional
	public MouvementRegistre reprendre(String numeroContrat, String codeSupport, BigDecimal montant, BigDecimal parts,
			BigDecimal valeurLiquidative) {
		LocalDate jour = dateMetier.aujourdhui();
		if (FondsEuros.est(codeSupport)) {
			return ajouter(new Operation(numeroContrat, codeSupport, Type.REPRISE_TEST, Sens.ACHAT, null, null,
					Arrondi.euros(montant), jour), null, null, jour);
		}
		BigDecimal nombre = parts != null ? parts.setScale(6, Arrondi.MODE) : decimales.parts(montant, valeurLiquidative);
		BigDecimal euros = montant != null ? Arrondi.euros(montant) : Arrondi.euros(parts.multiply(valeurLiquidative));
		return ajouter(new Operation(numeroContrat, codeSupport, Type.REPRISE_TEST, Sens.ACHAT, nombre,
				valeurLiquidative, euros, jour), null, null, jour);
	}

	/** Contrats qui ont au moins une reprise de test. */
	@Transactional(readOnly = true)
	public List<String> contratsAvecReprise() {
		return mouvements.contratsAvec(Type.REPRISE_TEST);
	}

	/** Les 50 dernières reprises de test. */
	@Transactional(readOnly = true)
	public List<MouvementRegistre> reprises() {
		return mouvements.findTop50ByTypeOrderByIdDesc(Type.REPRISE_TEST);
	}

	/**
	 * Purge de test (décision PO D10), dev et qualif seulement (contrôlé par l'appelant) : supprime tous les mouvements
	 * des contrats de test qui ont une reprise de test. Sur un contrat souscrit, seules les reprises sont supprimées :
	 * ses mouvements réels restent. Seule exception à l'ajout seul, journalisée.
	 */
	@Transactional
	public void purgerTest(Predicate<String> contratSouscrit) {
		List<String> avecReprise = mouvements.contratsAvec(Type.REPRISE_TEST);
		if (avecReprise.isEmpty()) {
			return;
		}
		List<String> deTest = avecReprise.stream().filter(contratSouscrit.negate()).toList();
		List<String> souscrits = avecReprise.stream().filter(contratSouscrit).toList();
		instantanes.deleteByNumeroContratIn(avecReprise);
		mouvements.ouvrirPurge();
		int supprimes = 0;
		if (!deTest.isEmpty()) {
			supprimes += mouvements.supprimerContrats(deTest);
		}
		if (!souscrits.isEmpty()) {
			supprimes += mouvements.supprimerReprises();
		}
		mouvements.fermerPurge();
		List<String> libelles = new ArrayList<>(deTest);
		souscrits.forEach(contrat -> libelles.add(contrat + " (reprises seulement)"));
		purges.save(new PurgeTest(maintenant(), String.join(", ", libelles), supprimes));
	}

	/** Les 10 dernières purges de test. */
	@Transactional(readOnly = true)
	List<PurgeTest> purges() {
		return purges.findTop10ByOrderByIdDesc();
	}

	private MouvementRegistre ajouter(Operation operation, UUID annule, UUID origine, LocalDate jour) {
		MouvementRegistre mouvement = mouvements.saveAndFlush(new MouvementRegistre(operation, annule, origine, jour, maintenant()));
		Map<String, Object> contenu = new LinkedHashMap<>();
		contenu.put("mouvementId", mouvement.getIdentifiant().toString());
		contenu.put("numeroContrat", operation.numeroContrat());
		contenu.put("support", operation.codeSupport());
		contenu.put("type", operation.type().name());
		contenu.put("sens", operation.sens().name());
		contenu.put("montant", mouvement.getMontant().toPlainString());
		contenu.put("dateValeur", operation.dateValeur().toString());
		if (operation.nombreParts() != null) {
			contenu.put("nombreParts", mouvement.getNombreParts().toPlainString());
			contenu.put("valeurLiquidative", operation.valeurLiquidative().toPlainString());
		}
		if (annule != null) {
			contenu.put("mouvementAnnule", annule.toString());
		}
		evenements.enregistrer(Topic.MOUVEMENTS, "MouvementEnregistre", operation.numeroContrat(), contenu);
		return mouvement;
	}

	private void calculerSiComplet(LocalDate jour) {
		Journee journee = journees.findById(jour).orElse(null);
		if (journee == null || journee.estCalculee()
				|| mouvements.countByDateMetierAndEvenementOrigineIsNotNull(jour) < journee.getMouvementsAttendus()) {
			return;
		}
		long dernier = mouvements.dernierId();
		int positions = 0;
		int contrats = 0;
		for (String contrat : mouvements.contrats()) {
			List<Position> calculees = CalculPositions.positions(jusquA(mouvements(contrat), jour, dernier));
			calculees.forEach(p -> instantanes.save(new InstantanePosition(jour, contrat, p)));
			positions += calculees.size();
			contrats += calculees.isEmpty() ? 0 : 1;
		}
		journee.calculer(dernier, maintenant());
		Map<String, Object> contenu = new LinkedHashMap<>();
		contenu.put("contrats", contrats);
		contenu.put("positions", positions);
		evenements.enregistrer(Topic.MOUVEMENTS, "PositionsCalculees", jour.toString(), contenu);
		Activite.traitement("Registre.calculerSiComplet", "positions calculées", jour, contrats);
	}

	/** Mouvements connus à l'instantané : enregistrés avant lui, et pas datés d'un jour métier postérieur. */
	private static List<MouvementRegistre> jusquA(List<MouvementRegistre> tous, LocalDate jour, long dernier) {
		return auPlusTard(tous, jour).stream().filter(m -> m.getId() <= dernier && !m.getDateMetier().isAfter(jour)).toList();
	}

	/**
	 * CU-378 (décision PO du 30/11/2026) : un mouvement ne produit d'effet qu'à partir de sa date de valeur. Tout calcul
	 * dérivé du registre passe par ce filtre ; l'historique, lui, montre tous les mouvements.
	 */
	private static List<MouvementRegistre> auPlusTard(List<MouvementRegistre> tous, LocalDate jour) {
		return tous.stream().filter(m -> !m.getDateValeur().isAfter(jour)).toList();
	}

	private static boolean identiques(List<Position> a, List<Position> b) {
		if (a.size() != b.size()) {
			return false;
		}
		for (int i = 0; i < a.size(); i++) {
			Position x = a.get(i);
			Position y = b.get(i);
			if (!x.codeSupport().equals(y.codeSupport()) || !egaux(x.nombreParts(), y.nombreParts())
					|| !egaux(x.prixMoyen(), y.prixMoyen()) || !egaux(x.montant(), y.montant())) {
				return false;
			}
		}
		return true;
	}

	private static boolean egaux(BigDecimal a, BigDecimal b) {
		return a == null || b == null ? a == b : a.compareTo(b) == 0;
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	/** MouvementRegistre inconnu (404). */
	public static class MouvementIntrouvable extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public MouvementIntrouvable() {
			super("MouvementRegistre introuvable.");
		}

	}

	/** Correction refusée (409), avec le message à afficher. */
	public static class CorrectionImpossible extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public CorrectionImpossible(String message) {
			super(message);
		}

	}

}
