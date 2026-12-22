package com.example.compteunique.registre;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.registre.MouvementRegistre.Sens;
import com.example.compteunique.registre.MouvementRegistre.Type;

/**
 * CU-378 (TECH-10) : positions et primes nettes calculées à partir des seuls mouvements, en décimal exact. Un mouvement
 * annulé et son annulation ne comptent pas, comme si l'erreur n'avait pas eu lieu.
 */
final class CalculPositions {

	/** Prix moyen et montant investi gardés à cette précision (colonnes de l'instantané), arrondis à l'affichage. */
	static final int PRECISION = 15;

	private static final MathContext CALCUL = MathContext.DECIMAL128;

	/**
	 * Position d'un support. Parts et prix moyen vides pour le fonds en euros, dont le montant est le solde ; pour une
	 * unité de compte, le montant est la somme investie sur les parts détenues.
	 */
	record Position(String codeSupport, BigDecimal nombreParts, BigDecimal prixMoyen, BigDecimal montant) {

		boolean vide() {
			return nombreParts == null ? montant.signum() == 0 : nombreParts.signum() == 0;
		}

	}

	private CalculPositions() {
	}

	/** Positions non vides par support, à partir des mouvements dans l'ordre (date de valeur, enregistrement). */
	static List<Position> positions(List<MouvementRegistre> mouvements) {
		Map<String, Cumul> cumuls = new TreeMap<>();
		for (MouvementRegistre m : effectifs(mouvements)) {
			cumuls.computeIfAbsent(m.getCodeSupport(), support -> new Cumul()).ajouter(m);
		}
		return cumuls.entrySet().stream().map(e -> e.getValue().position(e.getKey())).filter(p -> !p.vide()).toList();
	}

	/** Valeur du contrat (argent en transit compris) et primes nettes, en pleine précision. */
	record Situation(BigDecimal valeur, BigDecimal primes) {
	}

	/**
	 * Primes nettes (AV-11, décision PO D5) : versements, moins la part de primes contenue dans chaque rachat, au prorata
	 * des primes sur la valeur du contrat au moment du rachat. Arbitrages sans effet.
	 *
	 * @param vl valeur liquidative d'un support à une date (la dernière connue), vide si inconnue
	 */
	static BigDecimal primesNettes(List<MouvementRegistre> mouvements, BiFunction<String, LocalDate, BigDecimal> vl) {
		Contrat contrat = new Contrat(vl);
		effectifs(mouvements).forEach(contrat::ajouter);
		return Arrondi.euros(contrat.primes);
	}

	/** AV-11 (CU-340) : situation après tous ces mouvements, valorisée à une date (récapitulatif d'un rachat). */
	static Situation situation(List<MouvementRegistre> mouvements, LocalDate jour,
			BiFunction<String, LocalDate, BigDecimal> vl) {
		Contrat contrat = new Contrat(vl);
		effectifs(mouvements).forEach(contrat::ajouter);
		return new Situation(contrat.valeur(Map.of(), jour), contrat.primes);
	}

	/**
	 * AV-11 (CU-340) : situation juste avant un rachat déjà enregistré, quel que soit l'ordre d'arrivée des messages. Les
	 * supports vendus valent leur VL d'exécution. Vide si aucun mouvement ne vient de ces événements.
	 *
	 * @param rachat événements « ordre exécuté » du rachat, pour une nuit
	 * @param avant événements des rachats de la même nuit à compter d'abord, même enregistrés après
	 */
	static Optional<Situation> situationAvant(List<MouvementRegistre> mouvements, Set<UUID> rachat, Set<UUID> avant,
			BiFunction<String, LocalDate, BigDecimal> vl) {
		List<MouvementRegistre> effectifs = effectifs(mouvements);
		List<MouvementRegistre> vendus = effectifs.stream().filter(m -> vientDe(m, rachat)).toList();
		if (vendus.isEmpty()) {
			return Optional.empty();
		}
		int premier = effectifs.indexOf(vendus.getFirst());
		Contrat contrat = new Contrat(vl);
		effectifs.subList(0, premier).forEach(contrat::ajouter);
		effectifs.stream().skip(premier).filter(m -> vientDe(m, avant)).forEach(contrat::ajouter);
		Map<String, BigDecimal> vlExecution = new HashMap<>();
		vendus.forEach(m -> vlExecution.put(m.getCodeSupport(), m.getValeurLiquidative()));
		return Optional.of(new Situation(contrat.valeur(vlExecution, vendus.getFirst().getDateValeur()), contrat.primes));
	}

	private static boolean vientDe(MouvementRegistre m, Set<UUID> evenements) {
		return m.getEvenementOrigine() != null && evenements.contains(m.getEvenementOrigine());
	}

	/** Contrat rejoué mouvement par mouvement : supports, primes nettes et argent en transit. */
	private static final class Contrat {

		private final BiFunction<String, LocalDate, BigDecimal> vl;
		private final Map<String, Cumul> cumuls = new TreeMap<>();
		private BigDecimal primes = BigDecimal.ZERO;
		/**
		 * PO 22/12/2026 : arbitrages vendus dont l'achat n'est pas fait (VL suivante, ou décision attendue).
		 * shortcut: une correction de test sur une seule jambe d'arbitrage laisse un écart, à relier par ordre si besoin
		 */
		private BigDecimal enTransit = BigDecimal.ZERO;

		private Contrat(BiFunction<String, LocalDate, BigDecimal> vl) {
			this.vl = vl;
		}

		private void ajouter(MouvementRegistre m) {
			switch (m.getType()) {
				case VERSEMENT, REPRISE_TEST -> primes = primes.add(m.getMontant());
				case RACHAT -> primes = primes.subtract(partDePrimes(m));
				case ARBITRAGE -> enTransit = m.getSens() == Sens.VENTE ? enTransit.add(m.getMontant())
						: enTransit.subtract(m.getMontant());
				case ANNULATION -> throw new IllegalStateException("annulation non retirée");
			}
			cumuls.computeIfAbsent(m.getCodeSupport(), support -> new Cumul()).ajouter(m);
		}

		private BigDecimal partDePrimes(MouvementRegistre rachat) {
			Map<String, BigDecimal> vlExecution = new HashMap<>();
			vlExecution.put(rachat.getCodeSupport(), rachat.getValeurLiquidative());
			BigDecimal valeur = valeur(vlExecution, rachat.getDateValeur());
			return valeur.signum() <= 0 ? primes
					: rachat.getMontant().multiply(primes).divide(valeur, CALCUL).min(primes);
		}

		/** Les supports vendus valent leur VL d'exécution ; les autres, la dernière connue à cette date. */
		private BigDecimal valeur(Map<String, BigDecimal> vlExecution, LocalDate jour) {
			BigDecimal total = enTransit.max(BigDecimal.ZERO);
			for (Map.Entry<String, Cumul> e : cumuls.entrySet()) {
				Cumul cumul = e.getValue();
				if (cumul.derniereVl == null) {
					total = total.add(cumul.cout);
					continue;
				}
				BigDecimal valeur = vlExecution.containsKey(e.getKey()) ? vlExecution.get(e.getKey())
						: vl.apply(e.getKey(), jour);
				total = total.add(cumul.parts.multiply(valeur == null ? cumul.derniereVl : valeur));
			}
			return total;
		}

	}

	static List<MouvementRegistre> effectifs(List<MouvementRegistre> mouvements) {
		Set<UUID> annules = mouvements.stream().map(MouvementRegistre::getMouvementAnnule).filter(id -> id != null)
				.collect(Collectors.toSet());
		return mouvements.stream()
				.filter(m -> m.getType() != Type.ANNULATION && !annules.contains(m.getIdentifiant())).toList();
	}

	/** Parts et coût d'un support au fil des mouvements ; le prix moyen ne change pas à la vente. */
	private static final class Cumul {

		private BigDecimal parts = BigDecimal.ZERO;
		private BigDecimal cout = BigDecimal.ZERO;
		/** Vide tant qu'aucun mouvement en parts : fonds en euros. */
		private BigDecimal derniereVl;

		private void ajouter(MouvementRegistre m) {
			boolean achat = m.getSens() == Sens.ACHAT;
			if (m.getNombreParts() == null) {
				cout = achat ? cout.add(m.getMontant()) : cout.subtract(m.getMontant());
				return;
			}
			derniereVl = m.getValeurLiquidative();
			if (achat) {
				cout = cout.add(m.getMontant());
				parts = parts.add(m.getNombreParts());
				return;
			}
			BigDecimal restantes = parts.subtract(m.getNombreParts());
			cout = restantes.signum() <= 0 ? BigDecimal.ZERO
					: cout.multiply(restantes).divide(parts, CALCUL);
			parts = restantes;
		}

		private Position position(String support) {
			if (derniereVl == null) {
				return new Position(support, null, null, echelle(cout));
			}
			BigDecimal prixMoyen = parts.signum() == 0 ? BigDecimal.ZERO : cout.divide(parts, CALCUL);
			return new Position(support, parts.setScale(6, Arrondi.MODE), echelle(prixMoyen), echelle(cout));
		}

		private static BigDecimal echelle(BigDecimal valeur) {
			return valeur.setScale(PRECISION, Arrondi.MODE);
		}

	}

}
