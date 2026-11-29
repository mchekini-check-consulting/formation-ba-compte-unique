package com.example.compteunique.registre;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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

	/**
	 * Primes nettes (AV-11, décision PO D5) : versements, moins la part de primes contenue dans chaque rachat, au prorata
	 * des primes sur la valeur du contrat au moment du rachat. Arbitrages sans effet.
	 *
	 * @param vl valeur liquidative d'un support à une date (la dernière connue), vide si inconnue
	 */
	static BigDecimal primesNettes(List<MouvementRegistre> mouvements, BiFunction<String, LocalDate, BigDecimal> vl) {
		Map<String, Cumul> cumuls = new TreeMap<>();
		BigDecimal primes = BigDecimal.ZERO;
		for (MouvementRegistre m : effectifs(mouvements)) {
			if (m.getType() == Type.VERSEMENT || m.getType() == Type.REPRISE_TEST) {
				primes = primes.add(m.getMontant());
			} else if (m.getType() == Type.RACHAT) {
				BigDecimal valeur = valeurDuContrat(cumuls, m, vl);
				BigDecimal part = valeur.signum() <= 0 ? primes
						: m.getMontant().multiply(primes).divide(valeur, CALCUL).min(primes);
				primes = primes.subtract(part);
			}
			cumuls.computeIfAbsent(m.getCodeSupport(), support -> new Cumul()).ajouter(m);
		}
		return Arrondi.euros(primes);
	}

	private static BigDecimal valeurDuContrat(Map<String, Cumul> cumuls, MouvementRegistre rachat,
			BiFunction<String, LocalDate, BigDecimal> vl) {
		BigDecimal total = BigDecimal.ZERO;
		for (Map.Entry<String, Cumul> e : cumuls.entrySet()) {
			Cumul cumul = e.getValue();
			if (cumul.derniereVl == null) {
				total = total.add(cumul.cout);
				continue;
			}
			// Le support racheté vaut sa VL d'exécution ; les autres, la dernière connue à la date du rachat.
			BigDecimal valeur = e.getKey().equals(rachat.getCodeSupport()) ? rachat.getValeurLiquidative()
					: vl.apply(e.getKey(), rachat.getDateValeur());
			total = total.add(cumul.parts.multiply(valeur == null ? cumul.derniereVl : valeur));
		}
		return total;
	}

	private static List<MouvementRegistre> effectifs(List<MouvementRegistre> mouvements) {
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
