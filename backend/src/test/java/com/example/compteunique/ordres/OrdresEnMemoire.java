package com.example.compteunique.ordres;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.kafka.core.KafkaOperations;

import com.example.compteunique.arrondi.DecimalesParts;
import com.example.compteunique.catalogue.CalendriersSimules;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.CatalogueService.ValeurLiquidative;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.BoiteDEnvoiEnMemoire;
import com.example.compteunique.ordres.OrdresService.DemandeOrdre;
import com.example.compteunique.registre.Registre;
import com.example.compteunique.registre.RegistreEnMemoire;
import com.example.compteunique.souscription.ContratsSouscrits;

/**
 * Pour les tests des modules qui suivent les ordres (CU-377, CU-378) : le vrai module Ordres et la vraie boîte d'envoi,
 * sur une base en mémoire, avec un catalogue dont le test fixe les VL et une date métier que le test avance.
 */
public final class OrdresEnMemoire {

	private final OrdreRepository depot = mock(OrdreRepository.class);
	private final List<Ordre> base = new ArrayList<>();
	private final Map<String, TreeMap<LocalDate, BigDecimal>> vl = new HashMap<>();
	private final List<String> retires = new ArrayList<>();
	/** Périodicité de la VL par support (quotidienne si absent) : AV-08 / PER-12, délai de l'arbitrage. */
	public final Map<String, String> periodicites = new HashMap<>();

	public final CatalogueService catalogue = mock(CatalogueService.class);
	public final DateMetier dateMetier = mock(DateMetier.class);
	@SuppressWarnings("unchecked")
	public final BoiteDEnvoiEnMemoire boite = new BoiteDEnvoiEnMemoire(dateMetier, mock(KafkaOperations.class));
	public final DecimalesParts decimales = new DecimalesParts(6);
	public final RegistreEnMemoire registreEnMemoire = new RegistreEnMemoire(catalogue, boite.evenements(), dateMetier);
	public final Registre registre = registreEnMemoire.registre(true);
	public final ContratsSouscrits contratsSouscrits = mock(ContratsSouscrits.class);
	public final PositionsContrat positions = new PositionsContrat(registre, catalogue, contratsSouscrits, true);
	public final OrdresService service = new OrdresService(depot, positions, boite.evenements(), dateMetier, catalogue,
			LocalTime.NOON, CalendriersSimules.avec());
	public final SuiviOrdres suivi = new SuiviOrdres(depot, dateMetier, LocalTime.NOON);

	public OrdresEnMemoire() {
		when(catalogue.support(anyString())).thenAnswer(appel -> Optional.of(support(appel.getArgument(0))));
		when(catalogue.premiereValeurLiquidative(anyString(), any(), any())).thenAnswer(appel -> {
			LocalDate jusquA = appel.getArgument(2);
			var trouvee = vl.getOrDefault(appel.getArgument(0), new TreeMap<>()).ceilingEntry(appel.getArgument(1));
			return trouvee == null || trouvee.getKey().isAfter(jusquA) ? Optional.empty()
					: Optional.of(new ValeurLiquidative(trouvee.getKey(), trouvee.getValue(), "test"));
		});
		when(depot.findById(any())).thenAnswer(
				appel -> base.stream().filter(o -> o.getId().equals(appel.getArgument(0))).findFirst());
		when(depot.verrouillerOrdre(any())).thenAnswer(
				appel -> base.stream().filter(o -> o.getId().equals(appel.getArgument(0))).findFirst());
		when(depot.saveAndFlush(any())).thenAnswer(appel -> {
			base.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(depot.aExecuter(anyCollection(), any())).thenAnswer(appel -> {
			Collection<StatutOrdre> statuts = appel.getArgument(0);
			LocalDate jour = appel.getArgument(1);
			return base.stream()
					.filter(o -> statuts.contains(o.getStatut()) && !o.getDateExecutionPrevue().isAfter(jour)).toList();
		});
		when(depot.montantEnCours(anyString(), anyString(), anyCollection())).thenAnswer(appel -> somme(
				appel.getArgument(0), appel.getArgument(1), appel.getArgument(2), Ordre::getMontant));
		when(depot.partsEnCours(anyString(), anyString(), anyCollection())).thenAnswer(appel -> somme(
				appel.getArgument(0), appel.getArgument(1), appel.getArgument(2), Ordre::getNombreParts));
		when(catalogue.derniereValeurLiquidative(anyString(), any())).thenAnswer(appel -> {
			var trouvee = vl.getOrDefault(appel.getArgument(0), new TreeMap<>()).floorEntry(appel.getArgument(1));
			return trouvee == null ? Optional.empty()
					: Optional.of(new ValeurLiquidative(trouvee.getKey(), trouvee.getValue(), "test"));
		});
		when(depot.findTop50ByOrderByDemandeLeDesc()).thenAnswer(appel -> base.reversed());
		when(depot.findAllById(any())).thenAnswer(appel -> {
			Collection<UUID> ids = appel.getArgument(0);
			return base.stream().filter(o -> ids.contains(o.getId())).toList();
		});
		when(depot.findByNumeroContrat(anyString())).thenAnswer(
				appel -> base.stream().filter(o -> o.getNumeroContrat().equals(appel.getArgument(0))).toList());
	}

	private BigDecimal somme(String contrat, String support, Collection<StatutOrdre> statuts,
			Function<Ordre, BigDecimal> valeur) {
		return base.stream()
				.filter(o -> o.getNumeroContrat().equals(contrat) && support.equals(o.getSupportDepart())
						&& statuts.contains(o.getStatut()) && o.getMontantVente() == null)
				.map(valeur).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private SupportUc support(String isin) {
		TreeMap<LocalDate, BigDecimal> valeurs = vl.get(isin);
		return new SupportUc(isin, "Support " + isin, "Actions", "Actions monde", "PER|AV", 4, true,
				new BigDecimal("0.80"), retires.contains(isin), valeurs == null ? null : valeurs.lastEntry().getValue(),
				valeurs == null ? null : valeurs.lastKey(), "EUR", periodicites.getOrDefault(isin, "quotidienne"),
				"aucun", "Société de gestion");
	}

	/** Règle la date et l'heure métier (Paris). */
	public void heure(LocalDate jour, int heure) {
		ZonedDateTime instant = jour.atTime(heure, 0).atZone(DateMetier.PARIS);
		when(dateMetier.maintenant()).thenReturn(instant);
		when(dateMetier.aujourdhui()).thenReturn(jour);
	}

	/** Charge une valeur liquidative. */
	public void vl(String isin, LocalDate date, String valeur) {
		vl.computeIfAbsent(isin, i -> new TreeMap<>()).put(date, new BigDecimal(valeur));
	}

	public void retirer(String isin) {
		retires.add(isin);
	}

	public Ordre passer(String contrat, TypeOrdre type, String depart, String arrivee, String montant) {
		return service.passer(
				new DemandeOrdre(UUID.randomUUID(), contrat, type, depart, arrivee, new BigDecimal(montant))).ordre();
	}

	public Ordre passerEnParts(String contrat, TypeOrdre type, String depart, String arrivee, String parts) {
		return service.passer(new DemandeOrdre(UUID.randomUUID(), contrat, type, depart, arrivee, null,
				new BigDecimal(parts))).ordre();
	}

}
