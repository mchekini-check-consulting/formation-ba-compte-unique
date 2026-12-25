package com.example.compteunique.rachat;

import static com.example.compteunique.rachat.RachatsEnMemoire.CLIENTE;
import static com.example.compteunique.rachat.RachatsEnMemoire.CONTRAT;
import static com.example.compteunique.rachat.RachatsEnMemoire.FE;
import static com.example.compteunique.rachat.RachatsEnMemoire.JETON;
import static com.example.compteunique.rachat.RachatsEnMemoire.UC;
import static com.example.compteunique.rachat.RachatsEnMemoire.UC2;
import static com.example.compteunique.rachat.RachatsEnMemoire.demande;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.execution.OrdresExecutes;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.ordres.Ordre;
import com.example.compteunique.ordres.OrdresEnMemoire;
import com.example.compteunique.ordres.TypeOrdre;
import com.example.compteunique.rachat.Rachats.Demande;
import com.example.compteunique.rachat.Rachats.LigneVue;
import com.example.compteunique.rachat.Rachats.Vue;

// AV-11 (CU-340) : saisie, récapitulatif et signature d'un rachat partiel.
class RachatsTest {

	private static final LocalDate LUNDI = LocalDate.of(2026, 11, 30);
	private static final LocalDate MARDI = LocalDate.of(2026, 12, 1);
	private static final LocalDate ANCIEN = LocalDate.of(2017, 6, 1);
	private static final LocalDate RECENT = LocalDate.of(2024, 6, 1);

	private final OrdresEnMemoire ordres = new OrdresEnMemoire();
	private final RachatsEnMemoire r = new RachatsEnMemoire(ordres, mock(OrdresExecutes.class));

	/** Contrat de 50 000 € pour 40 000 € versés : 15 000 € de fonds en euros et 1 000 parts passées de 25 à 35 €. */
	@BeforeEach
	void contratAvecGains() {
		ordres.heure(LUNDI, 9);
		ordres.vl(UC, LUNDI, "25.00");
		r.contrat(CONTRAT, Produit.AV, ModeGestion.LIBRE, ANCIEN);
		ordres.positions.enregistrerPositionTest(CONTRAT, FE, new BigDecimal("15000"), null);
		ordres.positions.enregistrerPositionTest(CONTRAT, UC, null, new BigDecimal("1000"));
		ordres.vl(UC, LUNDI, "35.00");
		ordres.heure(MARDI, 10);
	}

	private void refus(ThrowingCallable appel, HttpStatus statut, String message) {
		assertThatThrownBy(appel).isInstanceOfSatisfying(DemandeRefusee.class, refus -> {
			assertThat(refus).hasMessage(message);
			assertThat(refus.getStatut()).isEqualTo(statut);
		});
	}

	private Vue estimer(String montant, String support, OptionFiscale option) {
		return r.saisir(demande(montant, support, option));
	}

	@Test
	@DisplayName("Critère 1 : contrat de plus de 8 ans, 10 000 € sur 50 000 € (40 000 € versés) : gains 2 000 €, abattement "
			+ "restant 2 600 €, impôt 0 €, prélèvements sociaux 344 €, net 9 656 € ; rien n'est encore passé")
	void critere1() {
		Vue vue = estimer("10000", null, null);

		assertThat(vue.gains()).isEqualByComparingTo("2000");
		assertThat(vue.abattementUtilise()).isEqualByComparingTo("2000");
		assertThat(vue.abattementRestant()).isEqualByComparingTo("2600");
		assertThat(vue.impot()).isEqualByComparingTo("0");
		assertThat(vue.prelevementsSociaux()).isEqualByComparingTo("344");
		assertThat(vue.net()).isEqualByComparingTo("9656");
		assertThat(vue.optionFiscale()).isNull();
		assertThat(vue.compte()).isEqualTo("FR76 •••• 789");
		assertThat(vue.dateExecutionPrevue()).isEqualTo(MARDI);
		assertThat(vue.delai()).isEqualTo("sous 3 jours ouvrés");
		assertThat(vue.anneeSuivante()).isFalse();
		assertThat(vue.repartition()).extracting(LigneVue::codeSupport, LigneVue::nom, LigneVue::montant)
				.containsExactlyInAnyOrder(tuple(FE, "Fonds en euros", new BigDecimal("3000.00")),
						tuple(UC, "Support " + UC, new BigDecimal("7000.00")));
		assertThat(r.nombreOrdres()).isZero();
	}

	@Test
	@DisplayName("Critères 3 et 4 : moins de 8 ans : PFU par défaut (256 € + 344 €, net 9 400 €) ; barème : impôt non calculé, "
			+ "344 € prélevés ; le premier choix signé vaut pour l'année")
	void criteres3et4() {
		r.contrat(CONTRAT, Produit.AV, ModeGestion.PILOTEE, RECENT);
		assertThat(r.service.preparer(JETON, CONTRAT)).satisfies(p -> {
			assertThat(p.optionPossible()).isTrue();
			assertThat(p.optionFixee()).isNull();
			assertThat(p.supports()).isEmpty();
			assertThat(p.anneeExecution()).isEqualTo(2026);
		});

		Vue pfu = estimer("10000", null, null);
		assertThat(pfu.optionFiscale()).isEqualTo(OptionFiscale.PFU);
		assertThat(pfu.impot()).isEqualByComparingTo("256");
		assertThat(pfu.net()).isEqualByComparingTo("9400");

		Demande bareme = demande("10000", null, OptionFiscale.BAREME);
		Vue vue = r.saisir(bareme);
		assertThat(vue.gains()).isEqualByComparingTo("2000");
		assertThat(vue.impot()).isNull();
		assertThat(vue.prelevementsSociaux()).isEqualByComparingTo("344");
		assertThat(vue.net()).isEqualByComparingTo("9656");
		r.controles.envoyerCode(JETON, bareme.id());
		assertThat(r.signer(bareme.id()).optionFixee()).isFalse();

		assertThat(r.service.preparer(JETON, CONTRAT).optionFixee()).isEqualTo(OptionFiscale.BAREME);
		Vue second = estimer("1000", null, OptionFiscale.PFU);
		assertThat(second.optionFiscale()).isEqualTo(OptionFiscale.BAREME);
		assertThat(second.optionFixee()).isTrue();
		assertThat(second.impot()).isNull();
	}

	@Test
	@DisplayName("Critère 5 : mariée ou pacsée, abattement de 9 200 € ; concubinage ou célibat, 4 600 €")
	void critere5() {
		for (String couple : List.of("MARIE", "PACSE")) {
			r.statutMatrimonial(couple);
			assertThat(estimer("10000", null, null).abattementRestant()).isEqualByComparingTo("7200");
		}
		for (String seule : List.of("CONCUBINAGE", "CELIBATAIRE")) {
			r.statutMatrimonial(seule);
			assertThat(estimer("10000", null, null).abattementRestant()).isEqualByComparingTo("2600");
		}
	}

	@Test
	@DisplayName("Critère 6, au récapitulatif : l'abattement estimé d'un rachat signé, pas encore exécuté, est déjà déduit")
	void critere6Recapitulatif() {
		r.racheter(demande("20000", null, null)); // gains 4 000 €

		Vue second = estimer("10000", null, null);

		assertThat(second.gains()).isEqualByComparingTo("2000");
		assertThat(second.abattementUtilise()).isEqualByComparingTo("600");
		assertThat(second.abattementRestant()).isEqualByComparingTo("0");
		assertThat(second.impot()).isEqualByComparingTo("105"); // 1 400 € à 7,5 %
	}

	@Test
	@DisplayName("CU-705 : deux assurances vie : un seul abattement par an pour la cliente, tous contrats confondus")
	void unSeulAbattementPourDeuxContrats() {
		r.racheter(demande("20000", null, null)); // gains 4 000 €
		String second = "AV-TEST-SECOND";
		r.contrat(second, Produit.AV, ModeGestion.LIBRE, ANCIEN);
		ordres.vl(UC, MARDI, "25.00");
		ordres.positions.enregistrerPositionTest(second, FE, new BigDecimal("15000"), null);
		ordres.positions.enregistrerPositionTest(second, UC, null, new BigDecimal("1000"));
		ordres.vl(UC, MARDI, "35.00");

		Vue vue = r.saisir(new Demande(UUID.randomUUID(), second, new BigDecimal("10000"), null, null));

		assertThat(vue.gains()).isEqualByComparingTo("2000");
		assertThat(vue.abattementUtilise()).isEqualByComparingTo("600");
		assertThat(vue.abattementRestant()).isEqualByComparingTo("0");
	}

	@Test
	@DisplayName("Critère 8 : 50 € refusés, minimum de 60 € affiché ; 60 € acceptés")
	void critere8() {
		refus(() -> estimer("50", null, null), HttpStatus.BAD_REQUEST, "Le montant minimum d'un rachat est de 60 €");
		refus(() -> estimer("60.001", null, null), HttpStatus.BAD_REQUEST, Rachats.MONTANT_INVALIDE);
		refus(() -> estimer("-5", null, null), HttpStatus.BAD_REQUEST, Rachats.MONTANT_INVALIDE);
		assertThat(estimer("60", null, null).montant()).isEqualByComparingTo("60");
	}

	@Test
	@DisplayName("Critère 9 : 50 € restants ou totalité demandée : refus « solde minimum » ; 60 € restants acceptés")
	void critere9() {
		String message = "Le solde minimum est de 60 €. Vous pouvez racheter la totalité du contrat";
		refus(() -> estimer("49950", null, null), HttpStatus.CONFLICT, message);
		refus(() -> estimer("50000", null, null), HttpStatus.CONFLICT, message);
		assertThat(estimer("49940", null, null).montant()).isEqualByComparingTo("49940");
	}

	@Test
	@DisplayName("Critère 10 : 5 000 € d'arbitrage en cours sur 50 000 €, 47 000 € demandés : « Montant disponible : 45 000 € » ; "
			+ "45 000 € acceptés, l'arbitrage en cours compte comme restant")
	void critere10() {
		ordres.passer(CONTRAT, TypeOrdre.ARBITRAGE, FE, UC, "5000");

		assertThat(r.service.preparer(JETON, CONTRAT).disponible()).isEqualByComparingTo("45000");
		refus(() -> estimer("47000", null, null), HttpStatus.UNPROCESSABLE_CONTENT, "Montant disponible : 45 000 €");
		assertThat(estimer("45000", null, null).montant()).isEqualByComparingTo("45000");
	}

	@Test
	@DisplayName("Critère 11 : même demande signée deux fois, ou renvoyée après signature : un seul rachat")
	void critere11() {
		Demande demande = demande("10000", null, null);
		Vue premiere = r.racheter(demande);

		assertThat(r.signer(demande.id())).isEqualTo(premiere);
		assertThat(r.saisir(demande)).isEqualTo(premiere);
		assertThat(r.controles.envoyerCode(JETON, demande.id())).isEqualTo(premiere);

		assertThat(premiere.statut()).isEqualTo(DemandeRachat.Statut.SIGNE);
		assertThat(r.nombreOrdres()).isEqualTo(2);
	}

	@Test
	@DisplayName("Critère 12 : récapitulatif à 11 h 59, confirmation à 12 h 01 : valeur liquidative du jour ouvré suivant")
	void critere12() {
		Demande demande = demande("10000", null, null);
		when(ordres.dateMetier.maintenant()).thenReturn(MARDI.atTime(LocalTime.of(11, 59)).atZone(DateMetier.PARIS));
		assertThat(r.saisir(demande).dateExecutionPrevue()).isEqualTo(MARDI);
		r.controles.envoyerCode(JETON, demande.id());
		when(ordres.dateMetier.maintenant()).thenReturn(MARDI.atTime(LocalTime.of(12, 1)).atZone(DateMetier.PARIS));

		assertThat(r.signer(demande.id()).dateExecutionPrevue()).isEqualTo(MARDI.plusDays(1));
	}

	@Test
	@DisplayName("Critère 16 : code faux, expiré, absent ou trois fois faux : aucun ordre")
	void critere16() {
		Demande demande = demande("10000", null, null);
		r.saisir(demande);
		refus(() -> r.signer(demande.id()), HttpStatus.CONFLICT, Rachats.CODE_REQUIS);
		r.controles.envoyerCode(JETON, demande.id());
		refus(() -> r.service.signer(JETON, demande.id(), "000000"), HttpStatus.BAD_REQUEST, Rachats.CODE_INCORRECT);
		when(ordres.dateMetier.maintenant()).thenReturn(MARDI.atTime(10, 6).atZone(DateMetier.PARIS));
		refus(() -> r.signer(demande.id()), HttpStatus.GONE, Rachats.ABANDON);
		refus(() -> r.saisir(demande), HttpStatus.GONE, Rachats.ABANDON);
		refus(() -> r.controles.envoyerCode(JETON, demande.id()), HttpStatus.GONE, Rachats.ABANDON);

		Demande autre = demande("10000", null, null);
		r.saisir(autre);
		r.controles.envoyerCode(JETON, autre.id());
		refus(() -> r.service.signer(JETON, autre.id(), "000000"), HttpStatus.BAD_REQUEST, Rachats.CODE_INCORRECT);
		refus(() -> r.service.signer(JETON, autre.id(), null), HttpStatus.BAD_REQUEST, Rachats.CODE_INCORRECT);
		refus(() -> r.service.signer(JETON, autre.id(), "000000"), HttpStatus.LOCKED,
				"Trois codes erronés : la signature est bloquée jusqu'à 10 h 36.");
		// Le blocage vaut pour toute la cliente.
		Demande suivante = demande("10000", null, null);
		r.saisir(suivante);
		refus(() -> r.controles.envoyerCode(JETON, suivante.id()), HttpStatus.LOCKED,
				"Trois codes erronés : la signature est bloquée jusqu'à 10 h 36.");
		assertThat(r.nombreOrdres()).isZero();
		assertThat(r.signatures).extracting(SignatureRachat::getResultat).contains(SignatureRachat.Resultat.EXPIRE,
				SignatureRachat.Resultat.BLOQUE, SignatureRachat.Resultat.ABANDONNE);
	}

	@Test
	@DisplayName("Demande quittée : abandonnée à l'expiration du code, ou 30 minutes après sa création sans code")
	void abandon() {
		r.saisir(demande("10000", null, null));
		ordres.heure(MARDI, 11);
		Demande recente = demande("10000", null, null);
		r.saisir(recente);

		assertThat(r.service.abandonnerLesCodesExpires()).isEqualTo(1);
		assertThat(r.demandes.get(recente.id()).estAbandonne()).isFalse();
	}

	@Test
	@DisplayName("Critère 17 : sans profil valide, rachat accepté ; le profil valide n'est jamais demandé")
	void critere17() {
		when(r.profils.profilValide(CLIENTE)).thenReturn(Optional.empty());

		assertThat(r.racheter(demande("10000", null, null)).statut()).isEqualTo(DemandeRachat.Statut.SIGNE);

		verify(r.profils, never()).profilValide(any());
	}

	@Test
	@DisplayName("Critère 18 : PER, contrat d'une autre cliente, inconnu ou vide : refus à la préparation, au récapitulatif et à la "
			+ "validation")
	void critere18() {
		r.contrat("PER-1", Produit.PER, ModeGestion.LIBRE, ANCIEN);
		when(r.gestion.titulaire("AV-AUTRE")).thenReturn(Optional.of(UUID.randomUUID()));
		refus(() -> r.service.preparer(JETON, "PER-1"), HttpStatus.CONFLICT, Rachats.RESERVE_AV);
		refus(() -> r.saisir(new Demande(UUID.randomUUID(), "PER-1", new BigDecimal("100"), null, null)),
				HttpStatus.CONFLICT, Rachats.RESERVE_AV);
		for (String numero : new String[] { "AV-AUTRE", "AV-INCONNU", "", null }) {
			refus(() -> r.service.preparer(JETON, numero), HttpStatus.FORBIDDEN, Rachats.CONTRAT_INACCESSIBLE);
			refus(() -> r.saisir(new Demande(UUID.randomUUID(), numero, new BigDecimal("100"), null, null)),
					HttpStatus.FORBIDDEN, Rachats.CONTRAT_INACCESSIBLE);
		}
		// Le rachat d'une autre cliente : ni code, ni signature.
		Demande demande = demande("10000", null, null);
		r.saisir(demande);
		r.controles.envoyerCode(JETON, demande.id());
		when(r.compte.getCustomerId()).thenReturn(UUID.randomUUID());
		refus(() -> r.controles.envoyerCode(JETON, demande.id()), HttpStatus.FORBIDDEN, Rachats.CONTRAT_INACCESSIBLE);
		refus(() -> r.signer(demande.id()), HttpStatus.FORBIDDEN, Rachats.CONTRAT_INACCESSIBLE);
		refus(() -> r.signer(UUID.randomUUID()), HttpStatus.NOT_FOUND, Rachats.INCONNU);
		assertThat(r.nombreOrdres()).isZero();
	}

	@Test
	@DisplayName("Un seul support : en gestion libre seulement, dans la limite de son disponible ; support non détenu refusé")
	void unSeulSupport() {
		assertThat(r.service.preparer(JETON, CONTRAT).supports()).extracting(Rachats.SupportDisponible::codeSupport)
				.containsExactlyInAnyOrder(FE, UC);
		assertThat(estimer("10000", UC, null).repartition()).singleElement()
				.satisfies(l -> assertThat(l.montant()).isEqualByComparingTo("10000"));
		refus(() -> estimer("16000", FE, null), HttpStatus.UNPROCESSABLE_CONTENT, "Montant disponible : 15 000 €");
		refus(() -> estimer("100", UC2, null), HttpStatus.BAD_REQUEST, Rachats.NON_DETENU);
	}

	@ParameterizedTest
	@EnumSource(value = ModeGestion.class, names = "LIBRE", mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("Gestion pilotée et sous mandat : rachat au prorata accepté, choix d'un support refusé")
	void autresModes(ModeGestion mode) {
		r.contrat(CONTRAT, Produit.AV, mode, ANCIEN);

		assertThat(estimer("10000", " ", null).repartition()).hasSize(2);
		refus(() -> estimer("10000", UC, null), HttpStatus.CONFLICT, Rachats.CHOIX_RESERVE_LIBRE);
	}

	@Test
	@DisplayName("Répartition : 6 000 € et 4 000 €, 1 000 € demandés : ordres de 600 € et 400 €")
	void repartitionDeLUs() {
		assertThat(RepartitionRachat.repartir(new BigDecimal("1000.00"),
				Map.of("A", new BigDecimal("6000.00"), "B", new BigDecimal("4000.00"))))
				.containsEntry("A", new BigDecimal("600.00")).containsEntry("B", new BigDecimal("400.00"));
	}

	@Test
	@DisplayName("Répartition : somme exacte au centime, aucune ligne à 0 €, jamais plus que le disponible")
	void repartitionExacte() {
		Map<String, BigDecimal> disponibles = Map.of("A", new BigDecimal("33333.33"), "B", new BigDecimal("33333.34"),
				"C", new BigDecimal("0.01"), "D", new BigDecimal("0.00"), "E", new BigDecimal("17.77"));
		for (String montant : List.of("60.00", "60.01", "100.00", "999.99", "66684.44", "66684.45")) {
			Map<String, BigDecimal> parts = RepartitionRachat.repartir(new BigDecimal(montant), disponibles);
			assertThat(parts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(montant);
			assertThat(parts).allSatisfy((code, part) -> assertThat(part).isPositive()
					.isLessThanOrEqualTo(disponibles.get(code)));
		}
	}

	@Test
	@DisplayName("Support au prix mensuel : plusieurs virements annoncés avant la signature, avec le net estimé de chacun")
	void plusieursVirementsAnnonces() {
		ordres.periodicites.put(UC, "mensuelle");

		Vue vue = estimer("10000", null, null);

		assertThat(vue.aPartirDu()).isTrue();
		assertThat(vue.virements()).satisfiesExactly(v -> {
			assertThat(v.plusTard()).isFalse();
			assertThat(v.montant()).isEqualByComparingTo("3000");
			assertThat(v.net()).isEqualByComparingTo("2896.80");
		}, v -> {
			assertThat(v.plusTard()).isTrue();
			assertThat(v.montant()).isEqualByComparingTo("7000");
			assertThat(v.net()).isEqualByComparingTo("6759.20");
			assertThat(v.delai()).isEqualTo("selon la prochaine valeur liquidative (mensuelle)");
		});
		assertThat(estimer("10000", UC, null).virements()).singleElement()
				.satisfies(v -> assertThat(v.plusTard()).isTrue());
	}

	@Test
	@DisplayName("Exécution prévue l'année suivante : dit au récapitulatif, avec l'année qui compte")
	void anneeSuivante() {
		LocalDate dernierJour = LocalDate.of(2026, 12, 31);
		ordres.vl(UC, dernierJour, "35.00");
		ordres.heure(dernierJour, 15);

		Vue vue = estimer("10000", null, null);

		assertThat(vue.anneeSuivante()).isTrue();
		assertThat(vue.anneeExecution()).isEqualTo(2027);
	}

	@Test
	@DisplayName("Gel des avoirs avant le code : refus sans la raison, aucun code envoyé ; service sans réponse : même arrêt")
	void gelAvantLeCode() {
		Demande demande = demande("10000", null, null);
		r.saisir(demande);
		r.conformite(Statut.BLOQUE, ControleConformite.NE_PEUT_PAS_ABOUTIR);
		refus(() -> r.controles.envoyerCode(JETON, demande.id()), HttpStatus.CONFLICT,
				ControleConformite.NE_PEUT_PAS_ABOUTIR);
		r.conformite(Statut.EN_ATTENTE, ControleConformite.SANS_RESULTAT);
		refus(() -> r.controles.envoyerCode(JETON, demande.id()), HttpStatus.CONFLICT, ControleConformite.SANS_RESULTAT);

		verify(r.codes, never()).envoyer(any(), any());
	}

	@Test
	@DisplayName("Montants changés depuis le récapitulatif : aucun ordre, nouveau récapitulatif demandé")
	void recapitulatifChange() {
		Demande demande = demande("10000", null, null);
		r.saisir(demande);
		r.controles.envoyerCode(JETON, demande.id());
		ordres.vl(UC, MARDI, "36.00");

		refus(() -> r.signer(demande.id()), HttpStatus.CONFLICT, Rachats.RECAPITULATIF_CHANGE);

		assertThat(r.nombreOrdres()).isZero();
		assertThat(r.saisir(demande).gains()).isEqualByComparingTo("2156.86"); // 10 000 × 11 000 / 51 000
	}

	@Test
	@DisplayName("Interrupteur désactivé, demande incomplète : refus")
	void refusGeneraux() {
		refus(() -> r.saisir(null), HttpStatus.BAD_REQUEST, Rachats.DEMANDE_INCOMPLETE);
		refus(() -> r.saisir(new Demande(null, CONTRAT, BigDecimal.TEN, null, null)), HttpStatus.BAD_REQUEST,
				Rachats.DEMANDE_INCOMPLETE);
		refus(() -> r.saisir(new Demande(UUID.randomUUID(), CONTRAT, null, null, null)), HttpStatus.BAD_REQUEST,
				Rachats.DEMANDE_INCOMPLETE);
		when(r.fonctionnalites.etats()).thenReturn(Map.of());
		refus(() -> r.service.preparer(JETON, CONTRAT), HttpStatus.CONFLICT, Rachats.INDISPONIBLE);
		refus(() -> estimer("100", null, null), HttpStatus.CONFLICT, Rachats.INDISPONIBLE);
	}

	@Test
	@DisplayName("CU-543 : motif lisible de chaque refus, jamais le montant ni la cliente")
	void motifs() {
		assertThat(Rachats.motif(new DemandeRefusee(HttpStatus.UNPROCESSABLE_CONTENT, "Montant disponible : 45 000 €")))
				.isEqualTo("MONTANT_INDISPONIBLE");
		assertThat(Rachats.motif(new DemandeRefusee(HttpStatus.LOCKED, String.format(Rachats.BLOQUE, "10 h 36"))))
				.isEqualTo("SIGNATURE_BLOQUEE");
		assertThat(Rachats.motif(new DemandeRefusee(HttpStatus.CONFLICT, Rachats.SOLDE_MINIMUM)))
				.isEqualTo("RESTE_SOUS_MINIMUM");
		assertThat(Rachats.motif(new DemandeRefusee(HttpStatus.CONFLICT, "autre"))).isEqualTo("AUTRE");
		assertThat(Rachats.motif(new IllegalStateException("panne"))).isNull();
	}

	@Test
	@DisplayName("Les ordres passés : un RACHAT par support, sans arrivée, à la date de la vue")
	void ordresPasses() {
		Demande demande = demande("10000", null, null);
		Vue vue = r.racheter(demande);

		assertThat(ordres.service.derniers()).allSatisfy(o -> {
			assertThat(o.getType()).isEqualTo(TypeOrdre.RACHAT);
			assertThat(o.getSupportArrivee()).isNull();
			assertThat(o.getDateExecutionPrevue()).isEqualTo(vue.dateExecutionPrevue());
		}).extracting(Ordre::getSupportDepart).containsExactlyInAnyOrder(FE, UC);
		assertThat(r.service.preparer(JETON, CONTRAT).disponible()).isEqualByComparingTo("40000");
	}

}
