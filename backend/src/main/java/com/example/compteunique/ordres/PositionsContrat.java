package com.example.compteunique.ordres;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.OrdresService.DemandeInvalide;
import com.example.compteunique.registre.Registre;
import com.example.compteunique.registre.Registre.PositionContrat;
import com.example.compteunique.souscription.ContratsSouscrits;

/**
 * CU-376 : fonction publique « positions du contrat » (ADR-001, règle 1). Depuis CU-378 (TECH-10), elle lit le registre
 * des mouvements : encours = parts × dernière VL, ou solde du fonds en euros. Les appelants n'ont pas changé. Une
 * position de test (dev et qualif, app.test.ordres-simules) est un mouvement « reprise de test » du registre.
 */
@Service
@Loggable
public class PositionsContrat {

	/** Une position de test enregistrée, en euros et en parts (parts vides pour le fonds en euros). */
	public record RepriseTest(String numeroContrat, String codeIsin, BigDecimal montant, BigDecimal nombreParts,
			OffsetDateTime enregistreeLe) {
	}

	private static final Pattern NUMERO_DE_TEST = Pattern.compile("^(AV|PER)-(TEST|RECETTE)-");

	private final Registre registre;
	private final CatalogueService catalogue;
	private final ContratsSouscrits contratsSouscrits;
	private final boolean positionsDeTestActives;

	@Autowired
	public PositionsContrat(Registre registre, CatalogueService catalogue, ContratsSouscrits contratsSouscrits,
			@Value("${app.test.ordres-simules:false}") boolean positionsDeTestActives) {
		this.registre = registre;
		this.catalogue = catalogue;
		this.contratsSouscrits = contratsSouscrits;
		this.positionsDeTestActives = positionsDeTestActives;
	}

	/** Encours du contrat sur un support, en euros. */
	@Transactional(readOnly = true)
	public BigDecimal encours(String numeroContrat, String codeIsin) {
		return encoursParSupport(numeroContrat).getOrDefault(codeIsin, Arrondi.euros(BigDecimal.ZERO));
	}

	/** CU-314 / CU-338 : encours du contrat par support détenu, pour le rééquilibrage et le minimum du mandat. */
	@Transactional(readOnly = true)
	public Map<String, BigDecimal> encoursParSupport(String numeroContrat) {
		Map<String, BigDecimal> parSupport = new TreeMap<>();
		for (PositionContrat position : registre.positions(numeroContrat)) {
			parSupport.put(position.codeSupport(), Arrondi.euros(valoriser(position)));
		}
		return parSupport;
	}

	/** CU-377 : parts du contrat détenues sur un support (une vente ne peut pas en vendre plus). */
	@Transactional(readOnly = true)
	public BigDecimal parts(String numeroContrat, String codeIsin) {
		return registre.positions(numeroContrat).stream()
				.filter(p -> p.codeSupport().equals(codeIsin) && p.nombreParts() != null)
				.map(PositionContrat::nombreParts).findFirst().orElse(BigDecimal.ZERO);
	}

	private BigDecimal valoriser(PositionContrat position) {
		return position.nombreParts() == null ? position.montant()
				: catalogue.support(position.codeSupport()).map(SupportUc::valeurLiquidative)
						.map(position.nombreParts()::multiply).orElse(BigDecimal.ZERO);
	}

	/** Dev et qualif seulement : enregistre une position de test, en euros ou en nombre de parts. */
	@Transactional
	public void enregistrerPositionTest(String numeroContrat, String codeIsin, BigDecimal montant,
			BigDecimal nombreParts) {
		verifierAutorise();
		BigDecimal vl = null;
		if (!FondsEuros.est(codeIsin)) {
			vl = catalogue.support(codeIsin).map(SupportUc::valeurLiquidative).orElseThrow(() -> new DemandeInvalide(
					"Aucune valeur liquidative connue pour " + codeIsin + " : chargez le catalogue avant la position."));
		}
		registre.reprendre(numeroContrat, codeIsin, montant, nombreParts, vl);
	}

	/** Dev et qualif seulement : les 50 dernières positions de test. */
	@Transactional(readOnly = true)
	public List<RepriseTest> positionsDeTest() {
		verifierAutorise();
		return registre.reprises().stream().map(m -> new RepriseTest(m.getNumeroContrat(), m.getCodeSupport(),
				m.getMontant(), m.getNombreParts(), m.getEnregistreLe())).toList();
	}

	/**
	 * Dev et qualif seulement : parmi ces contrats, ceux de test (décision PO du 30/11/2026) : une reprise de test, ou un
	 * numéro AV-TEST-…, PER-TEST-… ou …-RECETTE-…, et jamais un contrat souscrit.
	 */
	@Transactional(readOnly = true)
	public Set<String> contratsDeTest(Collection<String> contrats) {
		verifierAutorise();
		Set<String> avecReprise = new HashSet<>(registre.contratsAvecReprise());
		return contrats.stream()
				.filter(c -> (avecReprise.contains(c) || NUMERO_DE_TEST.matcher(c).find())
						&& !contratsSouscrits.estSouscrit(c))
				.collect(Collectors.toSet());
	}

	/** Dev et qualif seulement : purge des contrats de test (décision PO D10). */
	@Transactional
	public void viderPositionsDeTest() {
		verifierAutorise();
		registre.purgerTest(contratsSouscrits::estSouscrit);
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
