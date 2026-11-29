package com.example.compteunique.registre;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.arrondi.DecimalesParts;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.registre.MouvementRegistre.Type;

/** Pour les tests (CU-376 à CU-378) : le vrai registre des mouvements, sur des tables en mémoire. */
public final class RegistreEnMemoire {

	final MouvementRegistreRepository depot = mock(MouvementRegistreRepository.class);
	final JourneeRepository depotJournees = mock(JourneeRepository.class);
	final InstantanePositionRepository depotInstantanes = mock(InstantanePositionRepository.class);
	final PurgeTestRepository depotPurges = mock(PurgeTestRepository.class);

	final List<MouvementRegistre> base = new ArrayList<>();
	final Map<LocalDate, Journee> journees = new TreeMap<>();
	final List<InstantanePosition> instantanes = new ArrayList<>();
	final List<PurgeTest> purges = new ArrayList<>();
	private long sequence;

	private final CatalogueService catalogue;
	private final Evenements evenements;
	private final DateMetier dateMetier;

	public RegistreEnMemoire(CatalogueService catalogue, Evenements evenements, DateMetier dateMetier) {
		this.catalogue = catalogue;
		this.evenements = evenements;
		this.dateMetier = dateMetier;
		when(depot.saveAndFlush(any())).thenAnswer(appel -> {
			MouvementRegistre m = appel.getArgument(0);
			ReflectionTestUtils.setField(m, "id", ++sequence);
			base.add(m);
			return m;
		});
		when(depot.findByNumeroContratOrderByDateValeurAscIdAsc(anyString())).thenAnswer(appel -> base.stream()
				.filter(m -> m.getNumeroContrat().equals(appel.getArgument(0)))
				.sorted(Comparator.comparing(MouvementRegistre::getDateValeur).thenComparing(MouvementRegistre::getId)).toList());
		when(depot.findByIdentifiant(any())).thenAnswer(
				appel -> base.stream().filter(m -> m.getIdentifiant().equals(appel.getArgument(0))).findFirst());
		when(depot.existsByMouvementAnnule(any())).thenAnswer(
				appel -> base.stream().anyMatch(m -> appel.getArgument(0).equals(m.getMouvementAnnule())));
		when(depot.countByDateMetierAndEvenementOrigineIsNotNull(any())).thenAnswer(appel -> base.stream()
				.filter(m -> m.getDateMetier().equals(appel.getArgument(0)) && m.getEvenementOrigine() != null).count());
		when(depot.findTop50ByTypeOrderByIdDesc(any())).thenAnswer(
				appel -> base.reversed().stream().filter(m -> m.getType() == appel.getArgument(0)).toList());
		when(depot.contrats())
				.thenAnswer(appel -> base.stream().map(MouvementRegistre::getNumeroContrat).distinct().sorted().toList());
		when(depot.contratsAvec(any())).thenAnswer(appel -> base.stream()
				.filter(m -> m.getType() == appel.getArgument(0)).map(MouvementRegistre::getNumeroContrat).distinct().sorted()
				.toList());
		when(depot.dernierId()).thenAnswer(appel -> sequence);
		when(depot.supprimerContrats(anyCollection())).thenAnswer(appel -> {
			Collection<String> contrats = appel.getArgument(0);
			return supprimer(m -> contrats.contains(m.getNumeroContrat()));
		});
		when(depot.supprimerReprises()).thenAnswer(appel -> {
			List<UUID> reprises = base.stream().filter(m -> m.getType() == Type.REPRISE_TEST)
					.map(MouvementRegistre::getIdentifiant).toList();
			return supprimer(m -> reprises.contains(m.getIdentifiant()) || reprises.contains(m.getMouvementAnnule()));
		});
		when(depotJournees.existsById(any())).thenAnswer(appel -> journees.containsKey(appel.getArgument(0)));
		when(depotJournees.findById(any()))
				.thenAnswer(appel -> Optional.ofNullable(journees.get(appel.getArgument(0))));
		when(depotJournees.saveAndFlush(any())).thenAnswer(appel -> {
			Journee j = appel.getArgument(0);
			journees.put(j.getDateMetier(), j);
			return j;
		});
		when(depotJournees.findFirstByCalculeeLeIsNotNullOrderByCalculeeLeDesc()).thenAnswer(appel -> journees.values()
				.stream().filter(Journee::estCalculee).max(Comparator.comparing(Journee::getCalculeeLe)));
		when(depotInstantanes.save(any())).thenAnswer(appel -> {
			instantanes.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(depotInstantanes.findByDateMetierAndNumeroContratOrderByCodeSupport(any(), anyString()))
				.thenAnswer(appel -> instantanes.stream()
						.filter(i -> ReflectionTestUtils.getField(i, "dateMetier").equals(appel.getArgument(0))
								&& i.getNumeroContrat().equals(appel.getArgument(1)))
						.toList());
		doAnswer(appel -> {
			Collection<String> contrats = appel.getArgument(0);
			instantanes.removeIf(i -> contrats.contains(i.getNumeroContrat()));
			return null;
		}).when(depotInstantanes).deleteByNumeroContratIn(anyCollection());
		when(depotPurges.save(any())).thenAnswer(appel -> {
			purges.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(depotPurges.findTop10ByOrderByIdDesc()).thenAnswer(appel -> purges.reversed());
	}

	private int supprimer(java.util.function.Predicate<MouvementRegistre> filtre) {
		int avant = base.size();
		base.removeIf(filtre);
		return avant - base.size();
	}

	/** Le registre ; reprises de test lues et acceptées (dev, qualif) ou jamais lues (preprod, prod). */
	public Registre registre(boolean reprisesActives) {
		return new Registre(depot, depotJournees, depotInstantanes, depotPurges, catalogue, evenements, dateMetier,
				new DecimalesParts(6), reprisesActives);
	}

	/** Nombre de mouvements enregistrés. */
	public int taille() {
		return base.size();
	}

}
