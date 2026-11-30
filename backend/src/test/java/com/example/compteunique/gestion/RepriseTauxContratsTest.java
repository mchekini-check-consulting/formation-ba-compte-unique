package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.tarifs.JournalReprise;
import com.example.compteunique.tarifs.TauxDuContrat;

// CU-529, critère 4 : reprise des contrats existants, rejouable sans doublon et journalisée.
class RepriseTauxContratsTest {

	private static final OffsetDateTime LE = OffsetDateTime.parse("2026-11-28T10:00:00+01:00");

	private final ContratGestionRepository contrats = mock(ContratGestionRepository.class);
	private final TauxDuContrat taux = mock(TauxDuContrat.class);
	private final AlertesEquipe alertes = mock(AlertesEquipe.class);
	private final List<JournalReprise> journal = new ArrayList<>();
	private final RepriseTauxContrats reprise = new RepriseTauxContrats(contrats, taux, alertes);
	private final Set<String> renseignes = new HashSet<>(Set.of("AV-2652FFF8"));

	@BeforeEach
	void preparer() {
		when(contrats.findAllByOrderByIdAsc()).thenReturn(List.of(contrat("AV-20288744", Produit.AV),
				contrat("AV-2652FFF8", Produit.AV), contrat("PER-1E093D88", Produit.PER)));
		when(taux.contratsRenseignes()).thenAnswer(appel -> Set.copyOf(renseignes));
		when(taux.reprises()).thenAnswer(appel -> List.copyOf(journal));
		doAnswer(appel -> journal.add(mock(JournalReprise.class))).when(taux).journaliserReprise(any(), anyInt());
		when(taux.reprendre(any(), any(), any())).thenAnswer(appel -> renseignes.add(appel.getArgument(0)));
	}

	private static ContratGestion contrat(String numero, Produit produit) {
		return new ContratGestion(numero, UUID.randomUUID(), produit, null, ProfilGestion.PRUDENT, LE);
	}

	@Test
	@DisplayName("Rejouée deux fois : les contrats sans taux sont repris une seule fois, à leur date de création")
	void rejouable() {
		assertThat(reprise.executer()).isEqualTo(
				new RepriseTauxContrats.Resultat(List.of("AV-20288744", "PER-1E093D88"), 1));
		assertThat(reprise.executer()).isEqualTo(new RepriseTauxContrats.Resultat(List.of(), 3));

		verify(taux).reprendre("AV-20288744", Produit.AV, LE);
		verify(taux).reprendre("PER-1E093D88", Produit.PER, LE);
		verify(taux).journaliserReprise(List.of("AV-20288744", "PER-1E093D88"), 1);
		verify(taux).journaliserReprise(List.of(), 3);
		verifyNoInteractions(alertes); // première reprise : aucune alerte
	}

	@Test
	@DisplayName("Automatique : première reprise journalisée même vide, puis seulement s'il y a des contrats à reprendre ; "
			+ "contrat trouvé sans taux après la première reprise : alerte à l'équipe (PO 30/11)")
	void automatique() {
		renseignes.addAll(Set.of("AV-20288744", "PER-1E093D88"));
		reprise.automatique();
		reprise.automatique();
		verify(taux).journaliserReprise(List.of(), 3);
		verifyNoInteractions(alertes);

		renseignes.remove("PER-1E093D88");
		reprise.automatique();
		verify(taux).journaliserReprise(List.of("PER-1E093D88"), 2);
		verify(alertes).signaler("Taux de frais du contrat",
				"Contrats trouvés sans taux de frais, repris : PER-1E093D88");
	}

	@Test
	@DisplayName("Contrat repris au même moment par un autre réplica : compté comme déjà renseigné, les autres continuent")
	void deuxReplicas() {
		when(taux.reprendre("AV-20288744", Produit.AV, LE)).thenThrow(new DataIntegrityViolationException("doublon"));

		assertThat(reprise.executer()).isEqualTo(
				new RepriseTauxContrats.Resultat(List.of("PER-1E093D88"), 2));
	}

}
