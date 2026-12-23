package com.example.compteunique.fiscalite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fiscalite.Fiscalite.AnneeVersements;
import com.example.compteunique.fiscalite.Fiscalite.Estimation;
import com.example.compteunique.fiscalite.Fiscalite.Import;
import com.example.compteunique.fiscalite.Fiscalite.Motif;
import com.example.compteunique.fiscalite.Fiscalite.Origine;
import com.example.compteunique.fiscalite.Fiscalite.Saisie;
import com.example.compteunique.fiscalite.Fiscalite.SaisieRefusee;
import com.example.compteunique.fiscalite.Fiscalite.Situation;
import com.example.compteunique.fiscalite.Fiscalite.VersementSigne;
import com.example.compteunique.fiscalite.Fiscalite.Vue;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.logging.CaptureLogs;
import com.example.compteunique.logging.LogsMetierAspect;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.profil.Reponses;

// PER-08 (CU-315) : un test par critère d'acceptation de la story, puis les décisions PO du 04/12/2026 (1, B, C, D, E,
// F, G, H). Dates fixées dans le test : aucune date métier n'est changée.
class FiscaliteTest {

	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 4, 15, 0, 0, 0, DateMetier.PARIS);
	private static final LocalDate AUJOURDHUI = MAINTENANT.toLocalDate();
	private static final LocalDate NEE_EN_1980 = LocalDate.of(1980, 5, 12);
	private static final UUID CLIENTE = UUID.randomUUID();

	private static Situation situation(long plafond, int annee, int tmi) {
		return new Situation(BigDecimal.valueOf(plafond), annee, tmi, null, Fiscalite.SAISIE, null, null);
	}

	@Test
	@DisplayName("Décision 2 : texte d'information du PO, joint à chaque estimation, quel que soit le cas")
	void informationJointeATouteEstimation() {
		String attendu = "Ces montants sont une estimation. La déduction n'est pas automatique : c'est vous qui la déclarez "
				+ "sur votre déclaration de revenus. Le plafond restant ne tient compte que de vos versements chez "
				+ "Hi-Tech Bank.";

		assertThat(List.of(
				Fiscalite.calculer(BigDecimal.valueOf(1000), AUJOURDHUI, NEE_EN_1980, situation(5_000, 2026, 30),
						BigDecimal.ZERO),
				Fiscalite.calculer(BigDecimal.valueOf(1000), AUJOURDHUI, NEE_EN_1980, null, BigDecimal.ZERO),
				Fiscalite.calculer(BigDecimal.valueOf(1000), AUJOURDHUI, LocalDate.of(1950, 1, 1),
						situation(5_000, 2026, 30), BigDecimal.ZERO)))
				.extracting(Estimation::information)
				.containsOnly(attendu);
	}

	private static BigDecimal euros(String montant) {
		return new BigDecimal(montant);
	}

	@Nested
	@DisplayName("Critères d'acceptation de la story")
	class Criteres {

		@Test
		@DisplayName("Critère 1 : plafond 5 000 €, TMI 30 %, versement de 30 000 € → 5 000 € déductibles, 25 000 € non, économie 1 500 €")
		void plafondAtteint() {
			Estimation e = Fiscalite.calculer(euros("30000"), AUJOURDHUI, NEE_EN_1980, situation(5_000, 2026, 30),
					BigDecimal.ZERO);

			assertThat(e.partDeductible()).isEqualByComparingTo("5000");
			assertThat(e.partNonDeductible()).isEqualByComparingTo("25000");
			assertThat(e.economieEstimee()).isEqualByComparingTo("1500.00");
			assertThat(e.tmi()).isEqualTo(30);
			assertThat(e.motif()).isNull();
			assertThat(e.information()).isEqualTo(Fiscalite.INFORMATION);
		}

		@Test
		@DisplayName("Critère 2 : cliente de 71 ans, versement de 1 000 € → non déductible, avec le message (G)")
		void cliente71Ans() {
			Estimation e = Fiscalite.calculer(euros("1000"), AUJOURDHUI, LocalDate.of(1955, 3, 1),
					situation(5_000, 2026, 30), BigDecimal.ZERO);

			assertThat(e.partDeductible()).isEqualByComparingTo("0");
			assertThat(e.partNonDeductible()).isEqualByComparingTo("1000");
			assertThat(e.economieEstimee()).isEqualByComparingTo("0");
			assertThat(e.motif()).isEqualTo(Motif.APRES_70_ANS);
			assertThat(e.message()).isEqualTo(
					"À partir de 70 ans, vos versements sur le PER ne sont plus déductibles de votre revenu imposable.");
		}

		@Test
		@DisplayName("Critère 7 : plafond non saisi → part déductible nulle et invitation à le saisir")
		void plafondNonSaisi() {
			Estimation e = Fiscalite.calculer(euros("1000"), AUJOURDHUI, NEE_EN_1980, null, BigDecimal.ZERO);

			assertThat(e.partDeductible()).isEqualByComparingTo("0");
			assertThat(e.partNonDeductible()).isEqualByComparingTo("1000");
			assertThat(e.motif()).isEqualTo(Motif.PLAFOND_NON_SAISI);
			assertThat(e.message()).isEqualTo(Fiscalite.MESSAGE_PLAFOND_NON_SAISI);
		}

		@Test
		@DisplayName("Critère 8 : versement encaissé le 28 décembre → rattaché à l'année en cours")
		void encaisse28Decembre() {
			Estimation e = Fiscalite.calculer(euros("1000"), LocalDate.of(2026, 12, 28), NEE_EN_1980,
					situation(5_000, 2026, 30), BigDecimal.ZERO);

			assertThat(e.annee()).isEqualTo(2026);
			assertThat(e.dateEncaissement()).isEqualTo(LocalDate.of(2026, 12, 28));
			assertThat(e.partDeductible()).isEqualByComparingTo("1000");
		}

	}

	@Nested
	@DisplayName("Règles de calcul (décisions PO du 04/12/2026)")
	class Regles {

		@Test
		@DisplayName("Décision 1 : plafond 5 000 €, versements de 3 000 € puis 4 000 € → 3 000 €, puis 2 000 € + 2 000 €")
		void plafondRestant() {
			Estimation premier = Fiscalite.calculer(euros("3000"), AUJOURDHUI, NEE_EN_1980,
					situation(5_000, 2026, 30), BigDecimal.ZERO);
			Estimation second = Fiscalite.calculer(euros("4000"), AUJOURDHUI, NEE_EN_1980,
					situation(5_000, 2026, 30), premier.partDeductible());

			assertThat(premier.partDeductible()).isEqualByComparingTo("3000");
			assertThat(premier.partNonDeductible()).isEqualByComparingTo("0");
			assertThat(second.plafondRestant()).isEqualByComparingTo("2000");
			assertThat(second.partDeductible()).isEqualByComparingTo("2000");
			assertThat(second.partNonDeductible()).isEqualByComparingTo("2000");
			assertThat(second.economieEstimee()).isEqualByComparingTo("600");
		}

		@Test
		@DisplayName("Décision 1 : plafond déjà consommé → plus rien de déductible, plafond restant nul (jamais négatif)")
		void plafondEpuise() {
			Estimation e = Fiscalite.calculer(euros("500"), AUJOURDHUI, NEE_EN_1980, situation(5_000, 2026, 30),
					euros("6000"));

			assertThat(e.plafondRestant()).isEqualByComparingTo("0");
			assertThat(e.partDeductible()).isEqualByComparingTo("0");
			assertThat(e.partNonDeductible()).isEqualByComparingTo("500");
		}

		@Test
		@DisplayName("Décision C, cas 1 : plafond de l'année d'encaissement → calcul normal, sans message")
		void plafondAnneeEnCours() {
			Estimation e = Fiscalite.calculer(euros("1000"), AUJOURDHUI, NEE_EN_1980, situation(5_000, 2026, 30),
					BigDecimal.ZERO);

			assertThat(e.partDeductible()).isEqualByComparingTo("1000");
			assertThat(e.anneePlafond()).isEqualTo(2026);
			assertThat(e.motif()).isNull();
			assertThat(e.message()).isNull();
		}

		@Test
		@DisplayName("Décision C, cas 2 : plafond de l'année précédente → calcul avec ce plafond et message de mise à jour")
		void plafondAnneePrecedente() {
			Estimation e = Fiscalite.calculer(euros("1000"), LocalDate.of(2026, 3, 15), NEE_EN_1980,
					situation(5_000, 2025, 30), BigDecimal.ZERO);

			assertThat(e.partDeductible()).isEqualByComparingTo("1000");
			assertThat(e.economieEstimee()).isEqualByComparingTo("300");
			assertThat(e.motif()).isEqualTo(Motif.PLAFOND_ANNEE_PRECEDENTE);
			assertThat(e.message()).isEqualTo("Estimation calculée avec votre plafond 2025. Mettez-le à jour dès "
					+ "réception de votre nouvel avis d'imposition.");
		}

		@Test
		@DisplayName("Décision C, cas 3 : plafond plus ancien → traité comme non saisi, avec l'invitation")
		void plafondPlusAncien() {
			Estimation e = Fiscalite.calculer(euros("1000"), AUJOURDHUI, NEE_EN_1980, situation(5_000, 2024, 30),
					BigDecimal.ZERO);

			assertThat(e.partDeductible()).isEqualByComparingTo("0");
			assertThat(e.motif()).isEqualTo(Motif.PLAFOND_NON_SAISI);
			assertThat(e.message()).isEqualTo(Fiscalite.MESSAGE_PLAFOND_NON_SAISI);
		}

		@Test
		@DisplayName("PO 04/12/2026 : plafond d'une année future (questionnaire) → non saisi, message dédié avec les deux années")
		void plafondAnneeFuture() {
			Estimation e = Fiscalite.calculer(euros("1000"), AUJOURDHUI, NEE_EN_1980, situation(5_000, 2027, 30),
					BigDecimal.ZERO);

			assertThat(e.partDeductible()).isEqualByComparingTo("0");
			assertThat(e.partNonDeductible()).isEqualByComparingTo("1000");
			assertThat(e.economieEstimee()).isEqualByComparingTo("0");
			assertThat(e.motif()).isEqualTo(Motif.PLAFOND_ANNEE_FUTURE);
			assertThat(e.message()).isEqualTo("Le plafond saisi concerne l'année 2027. Saisissez le plafond indiqué sur "
					+ "votre avis pour les versements de 2026.");
		}

		@Test
		@DisplayName("Décision G : non déductible dès le jour des 70 ans ; la veille, déductible")
		void jourDes70Ans() {
			LocalDate naissance = LocalDate.of(1956, 12, 4);

			assertThat(Fiscalite.calculer(euros("1000"), AUJOURDHUI, naissance, situation(5_000, 2026, 30),
					BigDecimal.ZERO).motif()).isEqualTo(Motif.APRES_70_ANS);
			assertThat(Fiscalite.calculer(euros("1000"), AUJOURDHUI.minusDays(1), naissance,
					situation(5_000, 2026, 30), BigDecimal.ZERO).partDeductible()).isEqualByComparingTo("1000");
		}

		@Test
		@DisplayName("Décision H : économie au centime, arrondi au plus proche (333,33 € × 11 % = 36,67 €)")
		void arrondiAuCentime() {
			Estimation e = Fiscalite.calculer(euros("333.33"), AUJOURDHUI, NEE_EN_1980, situation(5_000, 2026, 11),
					BigDecimal.ZERO);

			assertThat(e.economieEstimee()).isEqualByComparingTo("36.67");
		}

		@Test
		@DisplayName("Décision D : plafond saisi avec espaces et virgule accepté ; négatif, non numérique ou 3 décimales refusés")
		void lectureDuPlafond() {
			assertThat(Fiscalite.montant("52 000")).isEqualByComparingTo("52000");
			assertThat(Fiscalite.montant("1 234,5")).isEqualByComparingTo("1234.50");
			assertThat(Fiscalite.montant("0")).isEqualByComparingTo("0");
			assertThat(Fiscalite.montant("-100")).isNull();
			assertThat(Fiscalite.montant("abc")).isNull();
			assertThat(Fiscalite.montant("12,345")).isNull();
			assertThat(Fiscalite.montant("")).isNull();
			assertThat(Fiscalite.montant(null)).isNull();
		}

	}

	@Nested
	@DisplayName("Service : saisie, historique, récapitulatif et signature")
	class Service {

		private final SituationFiscaleRepository situations = mock(SituationFiscaleRepository.class);
		private final VersementPerRepository versements = mock(VersementPerRepository.class);
		private final ProfilClientService profils = mock(ProfilClientService.class);
		private final CompteService comptes = mock(CompteService.class);
		private final DossierRepository dossiers = mock(DossierRepository.class);
		private final DateMetier dateMetier = mock(DateMetier.class);
		private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
		private final Compte compte = mock(Compte.class);
		private final Dossier dossier = mock(Dossier.class);
		private final List<SituationFiscale> historique = new ArrayList<>();
		private final Map<String, VersementPer> fiches = new HashMap<>();
		private final AtomicReference<ZonedDateTime> maintenant = new AtomicReference<>(MAINTENANT);

		private final Fiscalite service = new Fiscalite(situations, versements, profils, comptes, dossiers,
				dateMetier, fonctionnalites);

		@BeforeEach
		void cliente() {
			when(fonctionnalites.etats()).thenReturn(Map.of(Fiscalite.INTERRUPTEUR, true));
			when(dateMetier.maintenant()).thenAnswer(i -> maintenant.get());
			when(dateMetier.aujourdhui()).thenAnswer(i -> maintenant.get().toLocalDate());
			when(comptes.compteCourant("jeton")).thenReturn(compte);
			when(compte.getCustomerId()).thenReturn(CLIENTE);
			when(compte.getDossierId()).thenReturn(7L);
			when(dossiers.findById(7L)).thenReturn(Optional.of(dossier));
			when(dossier.getDateNaissance()).thenReturn(NEE_EN_1980);
			when(situations.save(any())).thenAnswer(i -> {
				historique.add(0, i.getArgument(0));
				return i.getArgument(0);
			});
			when(situations.findByCustomerIdOrderBySaisieLeDescIdDesc(CLIENTE)).thenAnswer(i -> List.copyOf(historique));
			when(versements.verrouiller(anyString(), anyString()))
					.thenAnswer(i -> Optional.ofNullable(fiches.get(i.getArgument(0) + "/" + i.getArgument(1))));
			when(versements.findByOrigineAndReference(anyString(), anyString()))
					.thenAnswer(i -> Optional.ofNullable(fiches.get(i.getArgument(0) + "/" + i.getArgument(1))));
			when(versements.save(any())).thenAnswer(i -> {
				VersementPer v = i.getArgument(0);
				fiches.put(v.getOrigine() + "/" + v.getReference(), v);
				return v;
			});
			when(versements.findByCustomerIdAndAnneeAndStatutOrderByDateEncaissementAscIdAsc(eq(CLIENTE), anyInt(),
					eq(VersementPer.SIGNE))).thenAnswer(i -> fiches.values().stream()
							.filter(v -> v.estSigne() && v.getAnnee() == (int) i.getArgument(1))
							.sorted(Comparator.comparing(VersementPer::getDateEncaissement)).toList());
			when(versements.anneesSignees(CLIENTE)).thenAnswer(i -> fiches.values().stream()
					.filter(VersementPer::estSigne).map(VersementPer::getAnnee).distinct().toList());
		}

		private void questionnaire(long plafond, int annee, int tmi) {
			ProfilKyc profil = mock(ProfilKyc.class);
			Reponses reponses = mock(Reponses.class);
			when(reponses.plafondRetraiteEuros()).thenReturn(plafond);
			when(reponses.plafondRetraiteAnnee()).thenReturn(annee);
			when(reponses.tmi()).thenReturn(tmi);
			when(profil.getReponses()).thenReturn(reponses);
			when(profil.getValideLe()).thenReturn(MAINTENANT.minusDays(30).toOffsetDateTime());
			questionnaires(profil);
		}

		/** Versions du questionnaire, de la plus récente à la plus ancienne, comme en base. */
		private void questionnaires(ProfilKyc... versions) {
			when(profils.derniereVersion(CLIENTE)).thenReturn(Optional.of(versions[0]));
			when(profils.versionsDe(CLIENTE)).thenReturn(List.of(versions));
		}

		private List<String> lignes() {
			return service.situation("jeton").historique().stream()
					.map(s -> s.origine() + " " + s.plafondEuros().stripTrailingZeros().toPlainString() + " " + s.anneePlafond()
							+ " " + s.tmi() + " " + s.saisieLe().getDayOfMonth())
					.toList();
		}

		private void saisirLe(ZonedDateTime le, String plafond, int tmi) {
			maintenant.set(le);
			saisir(plafond, 2026, tmi);
		}

		@Test
		@DisplayName("CU-576 : toutes les versions du questionnaire, triées par date avec les saisies ; sans plafond, absente")
		void historiqueToutesLesVersions() {
			ProfilKyc premiere = version(5_000L, 2026, 11, LE_29_11.minusDays(8));
			ProfilKyc sansPlafond = version(null, null, null, LE_29_11.minusDays(6));
			ProfilKyc incomplete = version(3_000L, null, null, LE_29_11.minusDays(4));
			ProfilKyc derniere = version(7_000L, 2026, 41, LE_29_11);
			questionnaires(derniere, incomplete, sansPlafond, premiere);
			saisirLe(LE_29_11.minusDays(2), "6000", 30);

			assertThat(lignes()).containsExactly("QUESTIONNAIRE 7000 2026 41 29", "SAISIE 6000 2026 30 27",
					"QUESTIONNAIRE 3000 null null 25", "QUESTIONNAIRE 5000 2026 11 21");
		}

		@Test
		@DisplayName("CU-576 : versions identiques de suite, une seule ligne, à la date la plus ancienne")
		void historiqueVersionsIdentiques() {
			questionnaires(version(5_000L, 2026, 30, LE_29_11), version(5_000L, 2026, 30, LE_29_11.minusDays(4)),
					version(4_000L, 2026, 30, LE_29_11.minusDays(5)), version(5_000L, 2026, 30, LE_29_11.minusDays(8)));

			assertThat(lignes()).containsExactly("QUESTIONNAIRE 5000 2026 30 25", "QUESTIONNAIRE 4000 2026 30 24",
					"QUESTIONNAIRE 5000 2026 30 21");
		}

		@Test
		@DisplayName("CU-576, a : questionnaire 5 000 €, avis 4 710 €, retour à 5 000 € par le profil → trois lignes")
		void historiqueRetourAuPremierPlafond() {
			saisirLe(LE_29_11.minusDays(2), "4710", 30);
			saisirLe(LE_29_11, "5000", 30);
			questionnaires(version(5_000L, 2026, 30, LE_29_11.plusSeconds(1)),
					version(5_000L, 2026, 30, LE_29_11.minusDays(8)));

			assertThat(lignes()).containsExactly("SAISIE 5000 2026 30 29", "SAISIE 4710 2026 30 27",
					"QUESTIONNAIRE 5000 2026 30 21");
		}

		@Test
		@DisplayName("CU-576, b : avis 4 710,60 €, profil validé sans changement, avis 6 000 € → deux lignes, à l'euro inférieur")
		void historiqueProfilValideSansChangement() {
			saisirLe(LE_29_11.minusDays(4), "4710,60", 30);
			questionnaires(version(4_710L, 2026, 30, LE_29_11.minusDays(2)));
			saisirLe(LE_29_11, "6000", 30);

			assertThat(lignes()).containsExactly("SAISIE 6000 2026 30 29", "SAISIE 4710.6 2026 30 25");
		}

		@Test
		@DisplayName("CU-576, c : TMI changée dans le profil → une seule ligne pour ce changement")
		void historiqueTmiChangeeDansLeProfil() {
			saisirLe(LE_29_11.minusDays(4), "4710", 30);
			saisirLe(LE_29_11, "4710", 41);
			questionnaires(version(4_710L, 2026, 41, LE_29_11));

			assertThat(lignes()).containsExactly("SAISIE 4710 2026 41 29", "SAISIE 4710 2026 30 25");
		}

		@Test
		@DisplayName("CU-576 : une saisie ou un avis n'est jamais caché, même répété")
		void historiqueSaisiesJamaisCachees() {
			saisirLe(LE_29_11.minusDays(4), "4710", 30);
			saisirLe(LE_29_11, "4710", 30);

			assertThat(lignes()).containsExactly("SAISIE 4710 2026 30 29", "SAISIE 4710 2026 30 25");
		}

		@Test
		@DisplayName("CU-576 : questionnaire plus récent qu'un avis → l'avis reste en vigueur, parts et reprise CU-564 inchangées")
		void enVigueurInchangee() {
			saisirLe(LE_29_11.minusDays(4), "4710", 30);
			questionnaires(version(9_000L, 2026, 41, LE_29_11));
			maintenant.set(MAINTENANT);

			Vue vue = service.situation("jeton");
			assertThat(vue.historique().getFirst().origine()).isEqualTo(Fiscalite.QUESTIONNAIRE);
			assertThat(vue.enVigueur().plafondEuros()).isEqualByComparingTo("4710");
			assertThat(vue.plafondRestant()).isEqualByComparingTo("4710");
			assertThat(service.estimer(CLIENTE, NEE_EN_1980, Origine.SOUSCRIPTION, "s1", null, euros("6000"), AUJOURDHUI))
					.satisfies(e -> {
						assertThat(e.partDeductible()).isEqualByComparingTo("4710");
						assertThat(e.tmi()).isEqualTo(30);
					});
			assertThat(reprendre("ancien", "6000", LE_29_11.plusHours(1), NEE_EN_1980).getPartDeductible())
					.isEqualByComparingTo("4710");
		}

		private ProfilKyc version(Long plafond, Integer annee, Integer tmi, ZonedDateTime valideLe) {
			ProfilKyc profil = mock(ProfilKyc.class);
			Reponses reponses = mock(Reponses.class);
			when(reponses.plafondRetraiteEuros()).thenReturn(plafond);
			when(reponses.plafondRetraiteAnnee()).thenReturn(annee);
			when(reponses.tmi()).thenReturn(tmi);
			when(profil.getReponses()).thenReturn(reponses);
			when(profil.getValideLe()).thenReturn(valideLe.toOffsetDateTime());
			return profil;
		}

		private VersementPer reprendre(String reference, String montant, ZonedDateTime signeLe, LocalDate naissance) {
			assertThat(service.reprendre(new VersementSigne(CLIENTE, Origine.SOUSCRIPTION, reference, "PER-ANCIEN",
					euros(montant), signeLe.toLocalDate(), signeLe.toOffsetDateTime()), naissance)).isTrue();
			return fiches.get("SOUSCRIPTION/" + reference);
		}

		private static final ZonedDateTime LE_29_11 = ZonedDateTime.of(2026, 11, 29, 10, 0, 0, 0, DateMetier.PARIS);

		@Test
		@DisplayName("CU-564 : 150 € signés le 29/11/2026, plafond 5 000 €, TMI 30 % → 150 € déductibles, 4 850 € restants, 45 €")
		void ancienVersementRepris() {
			saisir("5000", 2026, 30);

			reprendre("1", "150", LE_29_11, NEE_EN_1980);

			Vue vue = service.situation("jeton");
			assertThat(vue.versements()).singleElement().satisfies(v -> {
				assertThat(v.dateEncaissement()).isEqualTo(LocalDate.of(2026, 11, 29));
				assertThat(v.numeroContrat()).isEqualTo("PER-ANCIEN");
			});
			assertThat(vue.totalDeductible()).isEqualByComparingTo("150");
			assertThat(vue.plafondRestant()).isEqualByComparingTo("4850");
			assertThat(vue.economieEstimee()).isEqualByComparingTo("45");
			// Relancée : ligne signée jamais modifiée.
			assertThat(service.reprendre(new VersementSigne(CLIENTE, Origine.SOUSCRIPTION, "1", "AUTRE", euros("999"),
					AUJOURDHUI, MAINTENANT.toOffsetDateTime()), NEE_EN_1980)).isFalse();
			assertThat(fiches.get("SOUSCRIPTION/1").getMontant()).isEqualByComparingTo("150");
		}

		@Test
		@DisplayName("CU-564 : situation de la date de signature : saisie avant questionnaire, puis la plus ancienne ; incomplètes ignorées")
		void situationDeLaDateDeSignature() {
			ProfilKyc incomplet = version(null, null, null, LE_29_11.minusDays(20));
			ProfilKyc sansTmi = version(9_000L, 2026, null, LE_29_11.minusDays(15));
			ProfilKyc avant = version(2_000L, 2026, 11, LE_29_11.minusDays(10));
			ProfilKyc apres = version(3_000L, 2026, 41, LE_29_11.plusDays(1));
			when(profils.versionsDe(CLIENTE)).thenReturn(List.of(apres, avant, sansTmi, incomplet));
			assertThat(reprendre("avant", "10", LE_29_11, NEE_EN_1980).getPlafondEuros()).isEqualByComparingTo("2000");

			// Aucune valeur complète avant la signature : la plus ancienne connue.
			when(profils.versionsDe(CLIENTE)).thenReturn(List.of(apres, sansTmi, incomplet));
			saisir("5000", 2026, 30);
			assertThat(reprendre("ancienne", "10", LE_29_11, NEE_EN_1980).getPlafondEuros()).isEqualByComparingTo("3000");

			// Saisie faite avant la signature : elle passe devant le questionnaire, même plus récent.
			ProfilKyc plusRecent = version(7_000L, 2026, 41, maintenant.get().plusHours(1));
			when(profils.versionsDe(CLIENTE)).thenReturn(List.of(plusRecent));
			assertThat(reprendre("saisie", "10", maintenant.get().plusHours(2), NEE_EN_1980).getPlafondEuros())
					.isEqualByComparingTo("5000");
		}

		@Test
		@DisplayName("CU-564 : 70 ans ou plafond jamais saisi → part déductible nulle ; interrupteur désactivé → rien")
		void repriseSansPartDeductible() {
			assertThat(reprendre("vide", "100", LE_29_11, NEE_EN_1980).getMotif()).isEqualTo("PLAFOND_NON_SAISI");
			saisir("5000", 2026, 30);
			VersementPer apres70 = reprendre("70", "100", LE_29_11, LocalDate.of(1956, 11, 29));
			assertThat(apres70.getMotif()).isEqualTo("APRES_70_ANS");
			assertThat(apres70.getPartDeductible()).isEqualByComparingTo("0");
			assertThat(apres70.getPartNonDeductible()).isEqualByComparingTo("100");

			when(fonctionnalites.etats()).thenReturn(Map.of(Fiscalite.INTERRUPTEUR, false));
			assertThat(service.reprendre(new VersementSigne(CLIENTE, Origine.SOUSCRIPTION, "off", "PER", euros("1"),
					AUJOURDHUI, MAINTENANT.toOffsetDateTime()), NEE_EN_1980)).isFalse();
			assertThat(fiches).doesNotContainKey("SOUSCRIPTION/off");
		}

		@Test
		@DisplayName("CU-564 : l'âge compte à la date du versement : plus de 70 ans → rien ; 69 ans ce jour-là, 70 depuis → déductible")
		void ageALaDateDuVersement() {
			saisir("5000", 2026, 30);

			VersementPer apres70 = reprendre("71", "100", LE_29_11, LocalDate.of(1955, 3, 1));
			assertThat(apres70.getMotif()).isEqualTo("APRES_70_ANS");
			assertThat(apres70.getPartDeductible()).isEqualByComparingTo("0");
			assertThat(apres70.getEconomieEstimee()).isEqualByComparingTo("0");

			VersementPer avant70 = reprendre("69", "100", LE_29_11, LocalDate.of(1956, 12, 1));
			assertThat(avant70.getMotif()).isNull();
			assertThat(avant70.getPartDeductible()).isEqualByComparingTo("100");
		}

		@Test
		@DisplayName("CU-564 : plafond et TMI modifiés après le versement → ceux de la date de signature")
		void plafondModifieApresLeVersement() {
			maintenant.set(LE_29_11.minusDays(1));
			saisir("5000", 2026, 30);
			maintenant.set(MAINTENANT);
			saisir("1000", 2026, 41);

			VersementPer repris = reprendre("1", "2000", LE_29_11, NEE_EN_1980);

			assertThat(repris.getPlafondEuros()).isEqualByComparingTo("5000");
			assertThat(repris.getPartDeductible()).isEqualByComparingTo("2000");
			assertThat(repris.getEconomieEstimee()).isEqualByComparingTo("600");
			// Le plafond actuel est dépassé : le plafond restant affiché n'est jamais négatif.
			assertThat(service.situation("jeton").plafondRestant()).isEqualByComparingTo("0");
		}

		@Test
		@DisplayName("CU-569 : plafond 5 000 €, versement 6 000 € → 600 € remboursés : 5 000 / 400 ; 2 000 € : 4 000 / 0")
		void remboursementReduitDAbordLaPartNonDeductible() {
			saisir("5000", 2026, 30);
			VersementPer v = reprendre("1", "6000", LE_29_11, NEE_EN_1980);

			assertThat(service.rembourser(CLIENTE, Origine.SOUSCRIPTION, "1", euros("600"))).isTrue();
			assertThat(v.getPartDeductible()).isEqualByComparingTo("5000");
			assertThat(v.getPartNonDeductible()).isEqualByComparingTo("400");
			assertThat(v.getEconomieEstimee()).isEqualByComparingTo("1500");
			saisir("5000", 2026, 41); // l'économie du versement garde la TMI de la signature
			assertThat(service.rembourser(CLIENTE, Origine.SOUSCRIPTION, "1", euros("2000"))).isTrue();
			assertThat(v.getPartDeductible()).isEqualByComparingTo("4000");
			assertThat(v.getPartNonDeductible()).isEqualByComparingTo("0");
			assertThat(v.getEconomieEstimee()).isEqualByComparingTo("1200");
			assertThat(v.getMontant()).isEqualByComparingTo("6000");
			// Reçu deux fois, ou total plus ancien : inchangé ; jamais plus que le montant versé.
			assertThat(service.rembourser(CLIENTE, Origine.SOUSCRIPTION, "1", euros("2000"))).isFalse();
			assertThat(service.rembourser(CLIENTE, Origine.SOUSCRIPTION, "1", euros("600"))).isFalse();
			assertThat(service.rembourser(CLIENTE, Origine.SOUSCRIPTION, "1", euros("9000"))).isTrue();
			assertThat(v.getPartDeductible()).isEqualByComparingTo("0");
			assertThat(service.rembourser(CLIENTE, Origine.SOUSCRIPTION, "inconnu", euros("1"))).isFalse();
			when(fonctionnalites.etats()).thenReturn(Map.of(Fiscalite.INTERRUPTEUR, false));
			assertThat(service.rembourser(CLIENTE, Origine.SOUSCRIPTION, "1", euros("9000"))).isFalse();
		}

		private static final ZonedDateTime LE_2_JANVIER_2027 = ZonedDateTime.of(2027, 1, 2, 10, 0, 0, 0, DateMetier.PARIS);

		@Test
		@DisplayName("CU-572 : exemple du PO : TMI de chaque versement, remboursement en janvier, puis nouvelle TMI de 41 %")
		void anneePassee() {
			saisir("800", 2026, 30);
			verser("v1", "PER-A", "1000");
			saisir("1300", 2026, 11);
			verser("v2", "PER-A", "500");
			maintenant.set(LE_2_JANVIER_2027);

			assertThat(service.situation("jeton").annee()).isEqualTo(2027);
			assertThat(service.situation("jeton").versements()).isEmpty();
			assertThat(service.situation("jeton").annees()).containsExactly(2027, 2026);
			assertThat(annee2026("1300", "295").versements()).hasSize(2);

			service.rembourser(CLIENTE, Origine.VERSEMENT_LIBRE, "v1", euros("500"));
			assertThat(annee2026("1000", "205").versements()).anySatisfy(v -> {
				assertThat(v.montant()).isEqualByComparingTo("1000");
				assertThat(v.montantRembourse()).isEqualByComparingTo("500");
				assertThat(v.partDeductible()).isEqualByComparingTo("500");
				assertThat(v.partNonDeductible()).isEqualByComparingTo("0");
			});

			saisir("9000", 2027, 41);
			annee2026("1000", "205");
			service.rembourser(CLIENTE, Origine.VERSEMENT_LIBRE, "v1", euros("1000")); // remboursé en totalité
			annee2026("500", "55");
		}

		private AnneeVersements annee2026(String total, String economie) {
			AnneeVersements annee = service.versements("jeton", 2026);
			assertThat(annee.annee()).isEqualTo(2026);
			assertThat(annee.totalDeductible()).isEqualByComparingTo(total);
			assertThat(annee.economieEstimee()).isEqualByComparingTo(economie);
			assertThat(annee.information()).isEqualTo("Ces montants sont une estimation. La déduction n'est pas automatique : "
					+ "c'est vous qui la déclarez sur votre déclaration de revenus.");
			return annee;
		}

		@Test
		@DisplayName("CU-572 : versement sans TMI enregistrée → économie de 0 € pour ce versement, sans erreur")
		void anneePasseeSansTmi() {
			reprendre("sans", "100", LE_29_11, NEE_EN_1980);
			saisir("5000", 2026, 30);
			verser("avec", "PER-A", "200");
			maintenant.set(LE_2_JANVIER_2027);

			assertThat(annee2026("200", "60").versements()).hasSize(2);
		}

		@Test
		@DisplayName("CU-572 : année en cours comme sur la page (TMI en vigueur) ; versement signé en 2027 dans 2027 seulement")
		void anneeEnCours() {
			saisir("5000", 2026, 11);
			verser("v1", "PER-A", "2000");
			Vue vue = saisir("5000", 2026, 30);

			AnneeVersements annee = service.versements("jeton", 2026);
			assertThat(annee.versements()).isEqualTo(vue.versements());
			assertThat(annee.totalDeductible()).isEqualTo(vue.totalDeductible());
			assertThat(annee.economieEstimee()).isEqualTo(vue.economieEstimee()).isEqualByComparingTo("600");
			assertThat(annee.information()).isEqualTo(Fiscalite.INFORMATION);

			maintenant.set(LE_2_JANVIER_2027);
			reprendre("2027", "300", LE_2_JANVIER_2027, NEE_EN_1980);
			assertThat(service.situation("jeton").versements()).singleElement()
					.satisfies(v -> assertThat(v.montant()).isEqualByComparingTo("300"));
			assertThat(service.versements("jeton", 2026).versements()).hasSize(1);
		}

		@Test
		@DisplayName("CU-572 : année sans versement, future ou seulement estimée → refusée ; une seule année : l'année en cours")
		void anneeRefusee() {
			service.estimer(CLIENTE, NEE_EN_1980, Origine.VERSEMENT_LIBRE, "e", "PER-A", euros("100"), LocalDate.of(2024, 5, 2));
			reprendre("2027", "300", LE_2_JANVIER_2027, NEE_EN_1980); // date métier ramenée en arrière (recette)

			assertThat(service.situation("jeton").annees()).containsExactly(2026);
			for (int annee : new int[] { 2024, 2027 }) {
				assertThatThrownBy(() -> service.versements("jeton", annee)).isInstanceOf(DemandeRefusee.class)
						.hasMessage("Vous n'avez pas de versement PER signé en " + annee + ". Choisissez une autre année.");
			}
			when(fonctionnalites.etats()).thenReturn(Map.of(Fiscalite.INTERRUPTEUR, false));
			assertThatThrownBy(() -> service.versements("jeton", 2026)).hasMessage(Fiscalite.INDISPONIBLE);
		}

		private Vue saisir(String plafond, Integer annee, Integer tmi) {
			maintenant.set(maintenant.get().plusMinutes(1));
			return service.saisir("jeton", new Saisie(plafond, annee, tmi));
		}

		private Estimation verser(String reference, String contrat, String montant) {
			Estimation e = service.estimer(CLIENTE, NEE_EN_1980, Origine.VERSEMENT_LIBRE, reference, contrat,
					euros(montant), AUJOURDHUI);
			assertThat(service.confirmer(CLIENTE, NEE_EN_1980, Origine.VERSEMENT_LIBRE, reference, contrat,
					euros(montant), AUJOURDHUI)).isTrue();
			service.signer(Origine.VERSEMENT_LIBRE, reference, contrat);
			return e;
		}

		@Test
		@DisplayName("Critère 3 : nouveau plafond pour l'année N → il remplace le précédent, l'historique est conservé")
		void nouveauPlafond() {
			saisir("4000", 2026, 30);

			Vue vue = saisir("6000", 2026, 30);

			assertThat(vue.enVigueur().plafondEuros()).isEqualByComparingTo("6000");
			assertThat(vue.historique()).extracting(Situation::plafondEuros)
					.usingElementComparator(BigDecimal::compareTo).containsExactly(euros("6000"), euros("4000"));
			assertThat(vue.historique()).allSatisfy(s -> assertThat(s.saisieLe()).isNotNull());
		}

		@Test
		@DisplayName("Critère 4 : TMI de 11 % à 30 % → économie de l'année recalculée, ancienne TMI dans l'historique (E)")
		void nouvelleTmi() {
			saisir("5000", 2026, 11);
			verser("v1", "PER-A", "2000");
			assertThat(service.situation("jeton").economieEstimee()).isEqualByComparingTo("220");

			Vue vue = saisir("5000", 2026, 30);

			assertThat(vue.economieEstimee()).isEqualByComparingTo("600");
			assertThat(vue.historique()).extracting(Situation::tmi).containsExactly(30, 11);
			// Le versement garde la TMI et l'économie de sa signature.
			assertThat(service.lire(Origine.VERSEMENT_LIBRE, "v1")).get()
					.satisfies(e -> assertThat(e.economieEstimee()).isEqualByComparingTo("220"));
		}

		@Test
		@DisplayName("Critère 5 : plafond de 52 000 € (au-delà de 37 680 €) → accepté et enregistré")
		void plafondAuDelaDuPlafondAnnuel() {
			Vue vue = saisir("52000", 2026, 41);

			assertThat(vue.enVigueur().plafondEuros()).isEqualByComparingTo("52000");
			assertThat(historique).hasSize(1);
		}

		@Test
		@DisplayName("Critère 6 : plafond négatif ou non numérique → « Saisissez le montant indiqué sur votre avis d'imposition », rien d'enregistré")
		void plafondInvalide() {
			for (String saisi : new String[] { "-5000", "abc", null }) {
				assertThatThrownBy(() -> saisir(saisi, 2026, 30)).isInstanceOf(SaisieRefusee.class)
						.hasMessage("Saisissez le montant indiqué sur votre avis d'imposition")
						.satisfies(r -> assertThat(((SaisieRefusee) r).getChamps()).containsOnlyKeys("plafondEuros"));
			}
			verify(situations, never()).save(any());
		}

		@Test
		@DisplayName("Décision D : année hors de l'avis en cours ou précédent, ou TMI hors liste → refus par champ")
		void anneeEtTmiInvalides() {
			assertThatThrownBy(() -> saisir("5000", 2024, 12)).isInstanceOf(SaisieRefusee.class)
					.satisfies(r -> assertThat(((SaisieRefusee) r).getChamps()).containsOnlyKeys("anneePlafond", "tmi"));
			assertThatThrownBy(() -> saisir("5000", 2027, 30)).isInstanceOf(SaisieRefusee.class);
			assertThatThrownBy(() -> service.saisir("jeton", null)).isInstanceOf(SaisieRefusee.class);
			verify(situations, never()).save(any());
		}

		@Test
		@DisplayName("Décision B : sans saisie, plafond et TMI du dernier questionnaire validé, en fin d'historique")
		void valeursDuQuestionnaire() {
			questionnaire(5_000, 2026, 30);

			Vue avant = service.situation("jeton");
			assertThat(avant.enVigueur().origine()).isEqualTo(Fiscalite.QUESTIONNAIRE);
			assertThat(service.estimer(CLIENTE, NEE_EN_1980, Origine.SOUSCRIPTION, "s1", null, euros("30000"),
					AUJOURDHUI).partDeductible()).isEqualByComparingTo("5000");

			Vue apres = saisir("8000", 2026, 30);
			assertThat(apres.enVigueur().origine()).isEqualTo(Fiscalite.SAISIE);
			assertThat(apres.historique()).extracting(Situation::origine).containsExactly(Fiscalite.SAISIE,
					Fiscalite.QUESTIONNAIRE);
		}

		@Test
		@DisplayName("Décisions 1 et 1a : le plafond restant compte les versements signés de tous les PER de la cliente")
		void plafondRestantTousContrats() {
			saisir("5000", 2026, 30);

			assertThat(verser("v1", "PER-A", "3000").partDeductible()).isEqualByComparingTo("3000");
			Estimation second = verser("v2", "PER-B", "4000");

			assertThat(second.partDeductible()).isEqualByComparingTo("2000");
			assertThat(second.partNonDeductible()).isEqualByComparingTo("2000");
			Vue vue = service.situation("jeton");
			assertThat(vue.versements()).hasSize(2);
			assertThat(vue.totalDeductible()).isEqualByComparingTo("5000");
			assertThat(vue.plafondRestant()).isEqualByComparingTo("0");
			assertThat(vue.economieEstimee()).isEqualByComparingTo("1500");
		}

		@Test
		@DisplayName("Décision 1b : un versement seulement estimé (non signé) ne consomme pas le plafond")
		void estimationNonSigneeNeComptePas() {
			saisir("5000", 2026, 30);
			service.estimer(CLIENTE, NEE_EN_1980, Origine.VERSEMENT_LIBRE, "v1", "PER-A", euros("3000"), AUJOURDHUI);

			Estimation autre = service.estimer(CLIENTE, NEE_EN_1980, Origine.SOUSCRIPTION, "s1", null, euros("5000"),
					AUJOURDHUI);

			assertThat(autre.partDeductible()).isEqualByComparingTo("5000");
			verify(versements, org.mockito.Mockito.atLeastOnce()).verrouillerCliente(CLIENTE.toString());
		}

		@Test
		@DisplayName("Décision F : plafond changé entre le récapitulatif et la signature → refus et nouvelle estimation")
		void changementAvantSignature() {
			saisir("5000", 2026, 30);
			service.estimer(CLIENTE, NEE_EN_1980, Origine.VERSEMENT_LIBRE, "v1", "PER-A", euros("8000"), AUJOURDHUI);
			saisir("6000", 2026, 30);

			boolean confirme = service.confirmer(CLIENTE, NEE_EN_1980, Origine.VERSEMENT_LIBRE, "v1", "PER-A",
					euros("8000"), AUJOURDHUI);

			assertThat(confirme).isFalse();
			assertThat(service.lire(Origine.VERSEMENT_LIBRE, "v1")).get()
					.satisfies(e -> assertThat(e.partDeductible()).isEqualByComparingTo("6000"));
			// Le nouveau récapitulatif, lui, se signe.
			assertThat(service.confirmer(CLIENTE, NEE_EN_1980, Origine.VERSEMENT_LIBRE, "v1", "PER-A", euros("8000"),
					AUJOURDHUI)).isTrue();
		}

		@Test
		@DisplayName("Décision F : récapitulatif sans estimation enregistrée → refus, l'estimation est créée")
		void signatureSansRecapitulatif() {
			saisir("5000", 2026, 30);

			assertThat(service.confirmer(CLIENTE, NEE_EN_1980, Origine.SOUSCRIPTION, "s1", null, euros("100"),
					AUJOURDHUI)).isFalse();
			assertThat(service.lire(Origine.SOUSCRIPTION, "s1")).isPresent();
		}

		@Test
		@DisplayName("Signature : l'enregistrement devient définitif avec le numéro du contrat, puis n'est plus recalculé")
		void signatureDefinitive() {
			saisir("5000", 2026, 30);
			service.estimer(CLIENTE, NEE_EN_1980, Origine.SOUSCRIPTION, "s1", null, euros("1000"), AUJOURDHUI);
			service.confirmer(CLIENTE, NEE_EN_1980, Origine.SOUSCRIPTION, "s1", null, euros("1000"), AUJOURDHUI);
			service.signer(Origine.SOUSCRIPTION, "s1", "PER-1234ABCD");
			saisir("0", 2026, 30);

			VersementPer fiche = fiches.get("SOUSCRIPTION/s1");
			assertThat(fiche.getStatut()).isEqualTo(VersementPer.SIGNE);
			assertThat(fiche.getNumeroContrat()).isEqualTo("PER-1234ABCD");
			assertThat(fiche.getCompartiment()).isEqualTo((short) 1);
			assertThat(fiche.getAnnee()).isEqualTo(2026);
			assertThat(service.estimer(CLIENTE, NEE_EN_1980, Origine.SOUSCRIPTION, "s1", null, euros("1000"),
					AUJOURDHUI).partDeductible()).isEqualByComparingTo("1000");
			assertThat(service.confirmer(CLIENTE, NEE_EN_1980, Origine.SOUSCRIPTION, "s1", null, euros("1000"),
					AUJOURDHUI)).isTrue();
		}

		@Test
		@DisplayName("Page : plafond de l'année précédente → message de mise à jour (C) ; cliente de 70 ans → message G")
		void messagesDeLaPage() {
			saisir("5000", 2025, 30);
			assertThat(service.situation("jeton").message()).startsWith("Estimation calculée avec votre plafond 2025.");

			when(dossier.getDateNaissance()).thenReturn(LocalDate.of(1950, 1, 1));
			assertThat(service.situation("jeton").message()).isEqualTo(Fiscalite.MESSAGE_70_ANS);
		}

		@Test
		@DisplayName("PO 04/12/2026 : plafond 2027 du questionnaire → message dédié au récapitulatif, relu à l'identique "
				+ "et sur la page")
		void plafondAnneeFutureEnregistre() {
			questionnaire(5_000, 2027, 30);

			Estimation e = service.estimer(CLIENTE, NEE_EN_1980, Origine.VERSEMENT_LIBRE, "v1", "PER-A", euros("1000"),
					AUJOURDHUI);

			String attendu = "Le plafond saisi concerne l'année 2027. Saisissez le plafond indiqué sur votre avis pour "
					+ "les versements de 2026.";
			assertThat(e.message()).isEqualTo(attendu);
			assertThat(service.lire(Origine.VERSEMENT_LIBRE, "v1")).get()
					.satisfies(l -> assertThat(l.message()).isEqualTo(attendu));
			assertThat(service.confirmer(CLIENTE, NEE_EN_1980, Origine.VERSEMENT_LIBRE, "v1", "PER-A", euros("1000"),
					AUJOURDHUI)).isTrue();
			assertThat(service.situation("jeton").message()).isEqualTo(attendu);
		}

		@Test
		@DisplayName("Page : rien de saisi ni de questionnaire → invitation à saisir le plafond")
		void pageSansSituation() {
			Vue vue = service.situation("jeton");

			assertThat(vue.enVigueur()).isNull();
			assertThat(vue.historique()).isEmpty();
			assertThat(vue.message()).isEqualTo(Fiscalite.MESSAGE_PLAFOND_NON_SAISI);
			assertThat(vue.economieEstimee()).isEqualByComparingTo("0");
			assertThat(vue.annee()).isEqualTo(2026);
		}

		@Test
		@DisplayName("Interrupteur désactivé : rien n'est calculé ni enregistré, la page répond 409")
		void interrupteurDesactive() {
			when(fonctionnalites.etats()).thenReturn(Map.of(Fiscalite.INTERRUPTEUR, false));

			assertThat(service.estimer(CLIENTE, NEE_EN_1980, Origine.SOUSCRIPTION, "s1", null, euros("100"),
					AUJOURDHUI)).isNull();
			assertThat(service.confirmer(CLIENTE, NEE_EN_1980, Origine.SOUSCRIPTION, "s1", null, euros("100"),
					AUJOURDHUI)).isTrue();
			service.signer(Origine.SOUSCRIPTION, "s1", "PER-X");
			assertThat(service.lire(Origine.SOUSCRIPTION, "s1")).isEmpty();
			assertThatThrownBy(() -> service.situation("jeton")).isInstanceOf(DemandeRefusee.class)
					.hasMessage(Fiscalite.INDISPONIBLE);
			verify(versements, never()).save(any());
		}

		@Test
		@DisplayName("CU-545 scénario 2 : import de l'avis → nouvelle version, origine « avis d'imposition », méthode de lecture")
		void importDepuisAvis() {
			saisir("3000", 2026, 11);
			maintenant.set(maintenant.get().plusMinutes(1));

			Vue vue = service.importer("jeton", new Import("4710", 2026, 30, "TEXTE"));

			assertThat(vue.enVigueur()).satisfies(s -> {
				assertThat(s.plafondEuros()).isEqualByComparingTo("4710");
				assertThat(s.tmi()).isEqualTo(30);
				assertThat(s.origine()).isEqualTo(Fiscalite.AVIS_IMPOSITION);
				assertThat(s.methode()).isEqualTo("TEXTE");
				assertThat(s.saisieLe()).isNotNull();
			});
			assertThat(vue.plafondRestant()).isEqualByComparingTo("4710");
			assertThat(vue.historique()).extracting(Situation::origine)
					.containsExactly(Fiscalite.AVIS_IMPOSITION, Fiscalite.SAISIE);
			assertThat(vue.apres70Ans()).isFalse();
			assertThat(historique.getFirst().getMethodeLecture()).isEqualTo("TEXTE");
		}

		@Test
		@DisplayName("CU-545 : mêmes contrôles que la saisie, plus la méthode (TEXTE ou OCR) ; rien d'enregistré si refus")
		void importRefuse() {
			assertThatThrownBy(() -> service.importer("jeton", new Import(null, 2024, 12, "PHOTO")))
					.isInstanceOf(SaisieRefusee.class)
					.satisfies(r -> assertThat(((SaisieRefusee) r).getChamps())
							.containsOnlyKeys("plafondEuros", "anneePlafond", "tmi", "methode"));
			assertThatThrownBy(() -> service.importer("jeton", new Import("4710", 2026, 30, null)))
					.isInstanceOf(SaisieRefusee.class).hasMessage(Fiscalite.MESSAGE_METHODE);
			assertThatThrownBy(() -> service.importer("jeton", new Import("4710", null, 30, "OCR")))
					.isInstanceOf(SaisieRefusee.class);
			verify(situations, never()).save(any());
		}

		@Test
		@DisplayName("CU-545 scénario 8 : cliente de 70 ans ou plus → situation enregistrée, indicateur pour l'économie à 0 €")
		void importApres70Ans() {
			when(dossier.getDateNaissance()).thenReturn(LocalDate.of(1956, 1, 1));

			Vue vue = service.importer("jeton", new Import("4710", 2026, 30, "OCR"));

			assertThat(historique).hasSize(1);
			assertThat(vue.apres70Ans()).isTrue();
			assertThat(vue.enVigueur().methode()).isEqualTo("OCR");
		}

		@Test
		@DisplayName("CU-545 scénario 5 : la ligne de log de l'import ne porte ni montant ni donnée de l'avis")
		void logDeLImport() {
			AspectJProxyFactory fabrique = new AspectJProxyFactory(service);
			fabrique.setProxyTargetClass(true);
			fabrique.addAspect(new LogsMetierAspect());
			Fiscalite avecLogs = fabrique.getProxy();

			try (CaptureLogs logs = CaptureLogs.de(LogsMetierAspect.class)) {
				avecLogs.importer("jeton", new Import("4710", 2026, 30, "OCR"));

				assertThat(logs.lignes()).singleElement().satisfies(ligne -> {
					assertThat(ligne.niveau()).isEqualTo("INFO");
					assertThat(ligne.message()).isEqualTo("situation fiscale importée depuis l'avis");
					assertThat(ligne.mdc()).containsEntry("cliente", CLIENTE.toString())
							.containsEntry("methode", "OCR").containsEntry("annee", "2026")
							.doesNotContainKeys("montant", "montantTotal");
					assertThat(ligne.mdc().values()).noneMatch(v -> v.contains("4710"));
				});
			}
		}

		@Test
		@DisplayName("CU-545 : accès au barème réservé à la cliente connectée, page ouverte")
		void verifierAcces() {
			service.verifierAcces("jeton");
			verify(comptes).compteCourant("jeton");
			when(fonctionnalites.etats()).thenReturn(Map.of(Fiscalite.INTERRUPTEUR, false));
			assertThatThrownBy(() -> service.verifierAcces("jeton")).isInstanceOf(DemandeRefusee.class);
		}

	}

	@Nested
	@DisplayName("CU-545 : corps reçu de l'import de l'avis")
	class CorpsImport {

		@Test
		@DisplayName("Seuls plafond, année, TMI et méthode sont acceptés ; un champ en plus (ex. revenu) refuse l'envoi")
		void champEnPlusRefuse() {
			Map<String, Object> corps = new HashMap<>(Map.of("plafondEuros", "4710", "anneePlafond", 2026, "tmi", 30,
					"methode", "TEXTE"));
			assertThat(Import.depuis(corps)).isEqualTo(new Import("4710", 2026, 30, "TEXTE"));

			corps.put("revenuNetImposable", 42000);
			assertThatThrownBy(() -> Import.depuis(corps)).isInstanceOf(SaisieRefusee.class)
					.hasMessage(Fiscalite.MESSAGE_CHAMP_INTERDIT).hasMessageNotContaining("42000");
		}

		@Test
		@DisplayName("Valeurs de mauvais type ou absentes : vides (refusées ensuite par les contrôles)")
		void valeursMalFormees() {
			assertThat(Import.depuis(null)).isEqualTo(new Import(null, null, null, null));
			assertThat(Import.depuis(Map.of("plafondEuros", 4710.5, "anneePlafond", "2026", "tmi", 30.0, "methode", 1)))
					.isEqualTo(new Import("4710.5", null, null, null));
		}

	}

}
