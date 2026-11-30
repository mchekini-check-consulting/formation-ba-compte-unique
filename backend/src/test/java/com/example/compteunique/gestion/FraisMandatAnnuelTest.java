package com.example.compteunique.gestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.gestion.FraisDuMandat.Echeance;
import com.example.compteunique.gestion.FraisMandat.Nature;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.tarifs.TauxDuContrat;
import com.example.compteunique.tarifs.TypeFrais;

// CU-470 (PER-07 CA10) et CU-480 (AV-07 CA10) : frais du mandat du 31/12, une seule fois par contrat et par année.
class FraisMandatAnnuelTest {

	private static final String NUMERO = "PER-TEST-F2427778";
	private static final String UC29 = "QZ0000000868";
	private static final String UC145 = "QZ0000000298";

	private final ContratGestionRepository contrats = mock(ContratGestionRepository.class);
	private final FraisMandatRepository base = mock(FraisMandatRepository.class);
	private final TauxDuContrat taux = mock(TauxDuContrat.class);
	private final PositionsContrat positions = mock(PositionsContrat.class);
	private final CatalogueService catalogue = mock(CatalogueService.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final ChangementGestionRepository changements = mock(ChangementGestionRepository.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final FraisDuMandat service = new FraisDuMandat(contrats, base, taux, positions, catalogue, dateMetier,
			changements, journal);
	private final TacheFraisMandat tache = new TacheFraisMandat(service);
	private final List<FraisMandat> enregistres = new ArrayList<>();
	private final List<ChangementGestion> historique = new ArrayList<>();
	private ContratGestion contrat;

	@BeforeEach
	void preparer() {
		contrat = new ContratGestion(NUMERO, UUID.randomUUID(), Produit.PER, 2050, ProfilGestion.EQUILIBRE, le(2026, 11, 26));
		when(contrats.findByNumeroContrat(NUMERO)).thenReturn(Optional.of(contrat));
		when(taux.taux(NUMERO, TypeFrais.MANDAT)).thenReturn(Optional.of(new BigDecimal("1.50")));
		when(changements.contratsPassesEn(ModeGestion.MANDAT)).thenReturn(List.of(NUMERO));
		when(changements.findByNumeroContratOrderByIdDesc(NUMERO)).thenAnswer(appel -> historique.reversed());
		when(positions.encoursParSupport(NUMERO)).thenReturn(
				Map.of(UC29, new BigDecimal("45000.00"), UC145, new BigDecimal("10000.00")));
		when(catalogue.support(UC29)).thenReturn(Optional.of(support(UC29, "2.90")));
		when(catalogue.support(UC145)).thenReturn(Optional.of(support(UC145, "1.45")));
		when(base.save(any())).thenAnswer(appel -> {
			enregistres.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(base.existsByNumeroContratAndAnneeAndNature(anyString(), anyShort(), any())).thenAnswer(
				appel -> enregistres.stream().anyMatch(f -> f.getNumeroContrat().equals(appel.getArgument(0))
						&& f.getAnnee() == (short) appel.getArgument(1) && f.getNature() == appel.getArgument(2)));
		changer(ModeGestion.PILOTEE, 2026, 11, 26);
		changer(ModeGestion.MANDAT, 2026, 11, 30);
	}

	private static OffsetDateTime le(int annee, int mois, int jour) {
		return LocalDate.of(annee, mois, jour).atTime(12, 0).atZone(DateMetier.PARIS).toOffsetDateTime();
	}

	private void changer(ModeGestion mode, int annee, int mois, int jour) {
		historique.add(new ChangementGestion(NUMERO, mode, ProfilGestion.EQUILIBRE, 24, le(annee, mois, jour)));
		contrat.changer(mode, ProfilGestion.EQUILIBRE, 2050, le(annee, mois, jour));
	}

	private void dateMetier(int annee, int mois, int jour) {
		LocalDate date = LocalDate.of(annee, mois, jour);
		when(dateMetier.aujourdhui()).thenReturn(date);
		when(dateMetier.maintenant()).thenReturn(ZonedDateTime.of(date, LocalTime.of(8, 0), DateMetier.PARIS));
	}

	private static SupportUc support(String isin, String frais) {
		return new SupportUc(isin, isin, "OPCVM", "Actions", "PER", 5, true, new BigDecimal(frais), false,
				BigDecimal.TEN, LocalDate.of(2026, 11, 25), "EUR", "quotidienne", "aucun", "Gestion");
	}

	@Test
	@DisplayName("Vidage (PO 30/11) : calculs annuel et test d'un contrat de test supprimés et journalisés, le 31/12 recalcule ; "
			+ "jamais un contrat souscrit")
	void suppressionDesFraisDeTest() {
		dateMetier(2026, 12, 31);
		tache.verifier();
		when(positions.contratsDeTest(List.of(NUMERO))).thenReturn(java.util.Set.of(NUMERO));
		when(positions.contratsDeTest(List.of("PER-CCCFDF85"))).thenReturn(java.util.Set.of());
		when(base.findByNumeroContratOrderById(NUMERO)).thenAnswer(appel -> List.copyOf(enregistres));
		org.mockito.Mockito.doAnswer(appel -> enregistres.removeAll(appel.<List<FraisMandat>>getArgument(0))).when(base)
				.deleteAll(any());

		assertThat(service.supprimerTest(" " + NUMERO + " ")).isEqualTo(1);

		assertThat(enregistres).isEmpty();
		verify(journal).enregistrer("/test/frais-mandat", NUMERO + ", frais 2026 (ANNUEL)",
				"encours 55000.00 €, cliente 825.00 €, établissement 625.00 €", "supprimés");
		tache.verifier();
		assertThat(enregistres).hasSize(1);
		for (String autre : new String[] { "PER-CCCFDF85", null }) {
			assertThatThrownBy(() -> service.supprimerTest(autre)).isInstanceOf(ModeDeGestion.DemandeInvalide.class)
					.hasMessageContaining("réservée aux contrats de test");
		}
		assertThat(enregistres).hasSize(1);
	}

	@Test
	@DisplayName("Mandat de 55 000 € dont 45 000 € à 2,9 % : au 31/12, 825 € (1,5 %) à la cliente, 625 € à l'établissement")
	void calculDu31Decembre() {
		dateMetier(2026, 12, 30);
		tache.verifier();
		assertThat(enregistres).isEmpty();

		dateMetier(2026, 12, 31);
		tache.verifier();

		assertThat(enregistres).singleElement().satisfies(f -> {
			assertThat(f.getNature()).isEqualTo(Nature.ANNUEL);
			assertThat(f.getAnnee()).isEqualTo(2026);
			assertThat(f.getEncours()).isEqualByComparingTo("55000.00");
			// 45 000 × 2,9 % + 10 000 × 1,45 %
			assertThat(f.getCoutReelSupports()).isEqualByComparingTo("1450.00");
			assertThat(f.getFraisCliente()).isEqualByComparingTo("825.00");
			assertThat(f.getEcartEtablissement()).isEqualByComparingTo("625.00");
		});
		// Relancé, il ne double jamais les frais.
		tache.verifier();
		assertThat(service.calculerAnnuel(new Echeance(NUMERO, 2026))).isEmpty();
		assertThat(enregistres).hasSize(1);
		verify(journal, never()).enregistrer(any(), any(), any(), any());
	}

	@Test
	@DisplayName("Date métier passée directement au 01/01/2027 : les frais de 2026 sont calculés au traitement suivant, une fois")
	void rattrapage() {
		dateMetier(2027, 1, 1);
		tache.verifier();
		tache.verifier();

		assertThat(enregistres).singleElement().satisfies(f -> assertThat(f.getAnnee()).isEqualTo(2026));
		// L'année suivante a son propre calcul.
		dateMetier(2027, 12, 31);
		tache.verifier();
		assertThat(enregistres).extracting(FraisMandat::getAnnee).containsExactly(2026, 2027);
	}

	@Test
	@DisplayName("Seuls les contrats sous mandat au 31/12 sont calculés ; ni avant leur mandat, ni après leur sortie")
	void sousMandatAu31Decembre() {
		historique.clear();
		changer(ModeGestion.PILOTEE, 2025, 6, 1);
		changer(ModeGestion.MANDAT, 2026, 3, 1);
		changer(ModeGestion.LIBRE, 2027, 1, 2);
		dateMetier(2028, 2, 1);

		assertThat(service.echeancesACalculer()).containsExactly(new Echeance(NUMERO, 2026));
	}

	@Test
	@DisplayName("Sans encours, rien n'est enregistré : le calcul reste possible plus tard")
	void sansEncours() {
		when(positions.encoursParSupport(NUMERO)).thenReturn(Map.of());
		dateMetier(2026, 12, 31);

		tache.verifier();

		assertThat(enregistres).isEmpty();
		assertThat(service.echeancesACalculer()).hasSize(1);
	}

	@Test
	@DisplayName("Un contrat en échec n'empêche pas les autres")
	void echecIsole() {
		FraisDuMandat autre = mock(FraisDuMandat.class);
		Echeance enEchec = new Echeance("A", 2026);
		Echeance suivante = new Echeance("B", 2026);
		when(autre.echeancesACalculer()).thenReturn(List.of(enEchec, suivante));
		doThrow(new IllegalStateException()).when(autre).calculerAnnuel(enEchec);

		new TacheFraisMandat(autre).verifier();

		verify(autre).calculerAnnuel(suivante);
	}

	@Test
	@DisplayName("Bouton « Calculer les frais de l'année » : calcul « test » remplacé à chaque clic, sans empêcher celui du 31/12")
	void calculDeTest() {
		dateMetier(2026, 11, 30);
		when(contrats.findByModeOrderByNumeroContrat(ModeGestion.MANDAT)).thenReturn(List.of(contrat));

		assertThat(service.calculerTest()).singleElement().satisfies(f -> {
			assertThat(f.getNature()).isEqualTo(Nature.TEST);
			assertThat(f.getFraisCliente()).isEqualByComparingTo("825.00");
		});
		service.calculerTest();
		verify(base, org.mockito.Mockito.times(2)).deleteByNumeroContratAndAnneeAndNature(NUMERO, (short) 2026, Nature.TEST);
		verify(journal, org.mockito.Mockito.times(2)).enregistrer(eq("/test/frais-mandat"), any(), any(),
				eq("cliente 825.00 €, établissement 625.00 €"));

		dateMetier(2026, 12, 31);
		tache.verifier();
		assertThat(enregistres).extracting(FraisMandat::getNature).containsExactly(Nature.TEST, Nature.TEST, Nature.ANNUEL);
	}

}
