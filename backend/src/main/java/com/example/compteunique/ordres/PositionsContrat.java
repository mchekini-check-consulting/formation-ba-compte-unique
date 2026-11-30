package com.example.compteunique.ordres;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.arrondi.DecimalesParts;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.souscription.ContratsSouscrits;

/**
 * CU-376 : fonction publique « positions du contrat » (ADR-001, règle 1). En attendant le registre des mouvements
 * (TECH-10), elle lit les positions de test, enregistrées seulement en dev et qualif (app.test.ordres-simules) ;
 * ailleurs elles ne sont ni enregistrées ni lues. TECH-10 remplacera la lecture sans changer les appelants.
 */
@Service
@Loggable
public class PositionsContrat {

	private static final Pattern NUMERO_DE_TEST = Pattern.compile("^(AV|PER)-(TEST|RECETTE)-");

	private final PositionTestRepository positionsTest;
	private final CatalogueService catalogue;
	private final DateMetier dateMetier;
	private final DecimalesParts decimales;
	private final ContratsSouscrits contratsSouscrits;
	private final boolean positionsDeTestActives;

	@Autowired
	public PositionsContrat(PositionTestRepository positionsTest, CatalogueService catalogue, DateMetier dateMetier,
			DecimalesParts decimales, ContratsSouscrits contratsSouscrits,
			@Value("${app.test.ordres-simules:false}") boolean positionsDeTestActives) {
		this.positionsTest = positionsTest;
		this.catalogue = catalogue;
		this.dateMetier = dateMetier;
		this.decimales = decimales;
		this.contratsSouscrits = contratsSouscrits;
		this.positionsDeTestActives = positionsDeTestActives;
	}

	/** Encours du contrat sur un support, en euros : montants, plus les parts valorisées à la dernière VL. */
	@Transactional(readOnly = true)
	public BigDecimal encours(String numeroContrat, String codeIsin) {
		if (!positionsDeTestActives) {
			return BigDecimal.ZERO;
		}
		BigDecimal total = BigDecimal.ZERO;
		for (PositionTest position : positionsTest.findByNumeroContratAndCodeIsin(numeroContrat, codeIsin)) {
			total = total.add(position.getMontant() != null ? position.getMontant()
					: valoriser(position.getNombreParts(), codeIsin));
		}
		return total.setScale(2, Arrondi.MODE);
	}

	/**
	 * CU-314 / CU-338 : encours du contrat par support détenu (code ISIN → euros), pour le rééquilibrage et le minimum
	 * du mandat. Vide hors dev et qualif, comme {@link #encours(String, String)}.
	 */
	@Transactional(readOnly = true)
	public Map<String, BigDecimal> encoursParSupport(String numeroContrat) {
		Map<String, BigDecimal> parSupport = new TreeMap<>();
		if (!positionsDeTestActives) {
			return parSupport;
		}
		for (PositionTest position : positionsTest.findByNumeroContrat(numeroContrat)) {
			parSupport.merge(position.getCodeIsin(), position.getMontant() != null ? position.getMontant()
					: valoriser(position.getNombreParts(), position.getCodeIsin()), BigDecimal::add);
		}
		parSupport.replaceAll((isin, montant) -> montant.setScale(2, Arrondi.MODE));
		return parSupport;
	}

	/**
	 * CU-377 : parts du contrat détenues sur un support (une vente ne peut pas en vendre plus). Une position de test en
	 * euros est convertie à la dernière VL. Vide si le support n'a pas de VL connue.
	 */
	@Transactional(readOnly = true)
	public BigDecimal parts(String numeroContrat, String codeIsin) {
		BigDecimal total = BigDecimal.ZERO;
		if (!positionsDeTestActives) {
			return total;
		}
		Optional<BigDecimal> vl = catalogue.support(codeIsin).map(SupportUc::valeurLiquidative);
		for (PositionTest position : positionsTest.findByNumeroContratAndCodeIsin(numeroContrat, codeIsin)) {
			if (position.getNombreParts() != null) {
				total = total.add(position.getNombreParts());
			} else if (vl.isPresent()) {
				total = total.add(decimales.parts(position.getMontant(), vl.get()));
			}
		}
		return total;
	}

	private BigDecimal valoriser(BigDecimal parts, String codeIsin) {
		return catalogue.support(codeIsin).map(SupportUc::valeurLiquidative).map(parts::multiply)
				.orElse(BigDecimal.ZERO);
	}

	/** Dev et qualif seulement : enregistre une position de test, en euros ou en nombre de parts. */
	@Transactional
	public void enregistrerPositionTest(String numeroContrat, String codeIsin, BigDecimal montant,
			BigDecimal nombreParts) {
		verifierAutorise();
		positionsTest.save(
				new PositionTest(numeroContrat, codeIsin, montant, nombreParts, dateMetier.maintenant().toOffsetDateTime()));
	}

	/** Dev et qualif seulement : les 50 dernières positions de test. */
	@Transactional(readOnly = true)
	public List<PositionTest> positionsDeTest() {
		verifierAutorise();
		return positionsTest.findTop50ByOrderByIdDesc();
	}

	/**
	 * Dev et qualif seulement : parmi ces contrats, ceux de test (décision PO du 30/11/2026) : une position de test, ou un
	 * numéro AV-TEST-…, PER-TEST-… ou …-RECETTE-…, et jamais un contrat souscrit.
	 */
	@Transactional(readOnly = true)
	public Set<String> contratsDeTest(Collection<String> contrats) {
		verifierAutorise();
		Set<String> avecPosition = new HashSet<>(positionsTest.contrats());
		return contrats.stream()
				.filter(c -> (avecPosition.contains(c) || NUMERO_DE_TEST.matcher(c).find())
						&& !contratsSouscrits.estSouscrit(c))
				.collect(Collectors.toSet());
	}

	/** Dev et qualif seulement : efface les positions de test. */
	@Transactional
	public void viderPositionsDeTest() {
		verifierAutorise();
		positionsTest.deleteAllInBatch();
	}

	/** Refuse une fonction de test en preprod et en prod. */
	void verifierAutorise() {
		if (!positionsDeTestActives) {
			throw new PositionsDeTestRefusees();
		}
	}

	/** Positions de test demandées en preprod ou en prod. */
	public static class PositionsDeTestRefusees extends RuntimeException {

		PositionsDeTestRefusees() {
			super("Les positions de test ne sont pas disponibles dans cet environnement.");
		}

	}

}
