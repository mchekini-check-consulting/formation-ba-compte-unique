package com.example.compteunique.fiscalite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fiscalite.BaremesImpot.Annee;
import com.example.compteunique.fiscalite.BaremesImpot.Tranche;

// CU-545 (PER-26) : barème de l'impôt par année de revenus, paramètre modifiable sur /test/parametres.
class BaremesImpotTest {

	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 11, 10, 0, 0, 0, DateMetier.PARIS);
	private static final List<Tranche> BAREME_2025 = List.of(new Tranche(0, 0), new Tranche(11601, 11),
			new Tranche(29580, 30), new Tranche(84578, 41), new Tranche(181918, 45));

	private final BaremeImpotRepository repository = mock(BaremeImpotRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final BaremesImpot baremes = new BaremesImpot(repository, dateMetier);

	private static BaremeImpot ligne(int annee, int debut, int taux) {
		return new BaremeImpot(annee, debut, taux, MAINTENANT.toOffsetDateTime());
	}

	@Test
	@DisplayName("Tranches d'une année, de la plus basse à la plus haute ; année absente : 404 (TMI à saisir)")
	void tranches() {
		when(repository.findByAnneeRevenusOrderByDebutEurosAsc(2025))
				.thenReturn(List.of(ligne(2025, 0, 0), ligne(2025, 11601, 11)));

		assertThat(baremes.tranches(2025)).containsExactly(new Tranche(0, 0), new Tranche(11601, 11));
		assertThatThrownBy(() -> baremes.tranches(2019)).isInstanceOf(DemandeRefusee.class)
				.hasMessage("Barème indisponible pour les revenus 2019")
				.satisfies(r -> assertThat(((DemandeRefusee) r).getStatut()).isEqualTo(HttpStatus.NOT_FOUND));
	}

	@Test
	@DisplayName("Toutes les années, regroupées, de la plus récente à la plus ancienne")
	void annees() {
		when(repository.findAllByOrderByAnneeRevenusDescDebutEurosAsc()).thenReturn(List.of(ligne(2025, 0, 0),
				ligne(2025, 11601, 11), ligne(2024, 0, 0)));

		assertThat(baremes.annees()).containsExactly(
				new Annee(2025, List.of(new Tranche(0, 0), new Tranche(11601, 11))),
				new Annee(2024, List.of(new Tranche(0, 0))));
	}

	@Test
	@DisplayName("Modifier ou ajouter une année : ses tranches sont remplacées, datées")
	@SuppressWarnings("unchecked")
	void enregistrer() {
		when(dateMetier.maintenant()).thenReturn(MAINTENANT);

		assertThat(baremes.enregistrer(2026, BAREME_2025)).isEqualTo(new Annee(2026, BAREME_2025));

		verify(repository).supprimerAnnee(2026);
		ArgumentCaptor<List<BaremeImpot>> enregistrees = ArgumentCaptor.forClass(List.class);
		verify(repository).saveAll(enregistrees.capture());
		assertThat(enregistrees.getValue()).hasSize(5).allSatisfy(b -> {
			assertThat(b.getAnneeRevenus()).isEqualTo(2026);
			assertThat(b.getModifieLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		}).extracting(BaremeImpot::getDebutEuros, BaremeImpot::getTaux).first()
				.isEqualTo(org.assertj.core.groups.Tuple.tuple(0, 0));
	}

	@Test
	@DisplayName("Barème refusé (400) : année, tranche vide, première tranche, ordre, taux hors liste ; rien d'enregistré")
	void refus() {
		List<Tranche> desordre = new ArrayList<>(BAREME_2025);
		desordre.set(2, new Tranche(11000, 30));
		List<Tranche> tauxDecroissant = new ArrayList<>(BAREME_2025);
		tauxDecroissant.set(2, new Tranche(29580, 0));

		assertThat(BaremesImpot.refus(1999, BAREME_2025)).isEqualTo("Année de revenus invalide.");
		assertThat(BaremesImpot.refus(2101, BAREME_2025)).isEqualTo("Année de revenus invalide.");
		assertThat(BaremesImpot.refus(2026, null)).isEqualTo("Le barème doit avoir au moins une tranche.");
		assertThat(BaremesImpot.refus(2026, List.of())).isEqualTo("Le barème doit avoir au moins une tranche.");
		assertThat(BaremesImpot.refus(2026, List.of(new Tranche(10, 0)))).isEqualTo("La première tranche commence à 0 €.");
		assertThat(BaremesImpot.refus(2026, List.of(new Tranche(0, 12))))
				.isEqualTo("Chaque tranche a un début en euros et un taux parmi 0, 11, 30, 41 et 45 %.");
		assertThat(BaremesImpot.refus(2026, List.of(new Tranche(null, 0))))
				.startsWith("Chaque tranche");
		assertThat(BaremesImpot.refus(2026, java.util.Arrays.asList(new Tranche(0, 0), null))).startsWith("Chaque tranche");
		assertThat(BaremesImpot.refus(2026, desordre))
				.isEqualTo("Les tranches sont rangées par début croissant, avec des taux croissants.");
		assertThat(BaremesImpot.refus(2026, tauxDecroissant)).startsWith("Les tranches sont rangées");
		assertThat(BaremesImpot.refus(2026, BAREME_2025)).isNull();

		assertThatThrownBy(() -> baremes.enregistrer(2026, List.of())).isInstanceOf(DemandeRefusee.class)
				.satisfies(r -> assertThat(((DemandeRefusee) r).getStatut()).isEqualTo(HttpStatus.BAD_REQUEST));
		verify(repository, never()).supprimerAnnee(org.mockito.ArgumentMatchers.anyInt());
		verify(repository, never()).saveAll(any());
	}

}
