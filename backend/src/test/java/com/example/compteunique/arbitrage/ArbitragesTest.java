package com.example.compteunique.arbitrage;

import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.FE;
import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.JETON;
import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.UC;
import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.UC2;
import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.demande;
import static com.example.compteunique.arbitrage.ArbitragesEnMemoire.tout;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;

import com.example.compteunique.arbitrage.Arbitrages.Demande;
import com.example.compteunique.arbitrage.Arbitrages.Preparation;
import com.example.compteunique.arbitrage.Arbitrages.SupportDepart;
import com.example.compteunique.arbitrage.Arbitrages.Vue;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.execution.OrdresExecutes;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.ordres.Ordre;
import com.example.compteunique.ordres.OrdresEnMemoire;
import com.example.compteunique.ordres.StatutOrdre;
import com.example.compteunique.ordres.TypeOrdre;

// AV-08 (CU-339) et PER-12 (CU-319) : règles de la saisie, du récapitulatif et de la validation, pour l'assurance vie et
// pour le PER (même service). Le vrai module Ordres en mémoire ; exécution : execution/ArbitragesExecutionTest.
class ArbitragesTest {

	private static final LocalDate MARDI = LocalDate.of(2026, 12, 1);
	private static final LocalDate MERCREDI = LocalDate.of(2026, 12, 2);

	private final OrdresEnMemoire ordres = new OrdresEnMemoire();
	private final ArbitragesEnMemoire arbitrages = new ArbitragesEnMemoire(ordres, mock(OrdresExecutes.class));
	private final Arbitrages service = arbitrages.service;

	@BeforeEach
	void mardiMatin() {
		ordres.heure(MARDI, 10);
		ordres.vl(UC, LocalDate.of(2026, 11, 30), "25.00");
		ordres.vl(UC2, LocalDate.of(2026, 11, 30), "50.00");
	}

	/** Contrat en gestion libre de ce produit, avec ces positions : fonds en euros en euros, UC en parts. */
	private String contrat(Produit produit) {
		String numero = produit.name() + "-TEST-ARB1";
		arbitrages.contrat(numero, produit, ModeGestion.LIBRE);
		return numero;
	}

	private void fondsEuros(String contrat, String montant) {
		ordres.positions.enregistrerPositionTest(contrat, FE, new BigDecimal(montant), null);
	}

	private void parts(String contrat, String support, String parts) {
		ordres.positions.enregistrerPositionTest(contrat, support, null, new BigDecimal(parts));
	}

	private List<Ordre> arbitragesPasses(String contrat) {
		return ordres.service.derniers().stream()
				.filter(o -> o.getNumeroContrat().equals(contrat) && o.getType() == TypeOrdre.ARBITRAGE).toList();
	}

	private static void refuse(Runnable appel, HttpStatus statut, String message) {
		assertThatThrownBy(appel::run).isInstanceOfSatisfying(DemandeRefusee.class, refus -> {
			assertThat(refus.getStatut()).isEqualTo(statut);
			assertThat(refus.getMessage()).isEqualTo(message);
		});
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 1 : 5 000 € sur le fonds en euros, 2 000 € vers une UC éligible : ordre ARBITRAGE de 2 000 € "
			+ "(pas une estimation), sans frais, demande enregistrée")
	void critere1FondsEurosVersUc(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "5000");

		Vue vue = arbitrages.demander(demande(contrat, FE, UC, "2000"));

		assertThat(vue.montant()).isEqualByComparingTo("2000");
		assertThat(vue.estimation()).isFalse();
		assertThat(vue.frais()).isEqualByComparingTo("0");
		assertThat(vue.statut()).isEqualTo("demandé");
		assertThat(arbitragesPasses(contrat)).singleElement().satisfies(o -> {
			assertThat(o.getSupportDepart()).isEqualTo(FE);
			assertThat(o.getSupportArrivee()).isEqualTo(UC);
			assertThat(o.getMontant()).isEqualByComparingTo("2000");
		});
		assertThat(arbitrages.base.get(vue.id())).satisfies(d -> {
			assertThat(d.getProduit()).isEqualTo(produit);
			assertThat(d.getMontantDemande()).isEqualByComparingTo("2000");
			assertThat(d.isTotalite()).isFalse();
		});
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 2 : 1 000 € sur une UC (40 parts), « Tout arbitrer » vers le fonds en euros : ordre en nombre "
			+ "de parts (aucun reste), montant estimé 1 000 €")
	void critere2ToutVersFondsEuros(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "40");

		Vue vue = arbitrages.demander(tout(contrat, UC, FE));

		assertThat(vue.estimation()).isTrue();
		assertThat(vue.montant()).isEqualByComparingTo("1000");
		assertThat(vue.ordreEnCours()).isFalse();
		assertThat(arbitragesPasses(contrat)).singleElement().satisfies(o -> {
			assertThat(o.getNombreParts()).isEqualByComparingTo("40");
			assertThat(o.getMontant()).isNull();
		});
		assertThat(arbitrages.base.get(vue.id()).getMontantDemande()).isNull();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 3 : support d'arrivée retiré du catalogue : refus avec le motif, rien n'est enregistré")
	void critere3SupportRetire(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "5000");
		ordres.retirer(UC2);

		refuse(() -> arbitrages.demander(demande(contrat, FE, UC2, "1000")), HttpStatus.UNPROCESSABLE_CONTENT,
				Arbitrages.ARRIVEE_INDISPONIBLE);
		refuse(() -> service.recapituler(JETON, demande(contrat, FE, UC2, "1000")), HttpStatus.UNPROCESSABLE_CONTENT,
				Arbitrages.ARRIVEE_INDISPONIBLE);
		assertThat(arbitragesPasses(contrat)).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 4 : profil non validé : vers une UC refusé (« Votre profil doit être validé… »), rien n'est "
			+ "retiré ; vers le fonds en euros accepté")
	void critere4ProfilNonValide(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "120");
		arbitrages.sansProfilValide();

		refuse(() -> arbitrages.demander(demande(contrat, UC, UC2, "1000")), HttpStatus.CONFLICT,
				"Votre profil doit être validé pour investir en unités de compte");
		assertThat(arbitragesPasses(contrat)).isEmpty();
		assertThat(ordres.service.montantDisponible(contrat, UC)).isEqualByComparingTo("3000");

		arbitrages.demander(demande(contrat, UC, FE, "1000"));
		assertThat(arbitragesPasses(contrat)).hasSize(1);
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 5 : 40 € qui ne sont pas la totalité du support : refus « Le montant minimum par support est "
			+ "de 50 € » (au récapitulatif comme à la validation)")
	void critere5Minimum(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "5000");

		String message = "Le montant minimum par support est de 50 €";
		refuse(() -> service.recapituler(JETON, demande(contrat, FE, UC, "40")), HttpStatus.BAD_REQUEST, message);
		refuse(() -> arbitrages.demander(demande(contrat, FE, UC, "40")), HttpStatus.BAD_REQUEST, message);
		assertThat(arbitragesPasses(contrat)).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 6 : 26,96 € sur une UC, « Tout arbitrer » : accepté malgré le minimum de 50 €")
	void critere6ToutSousLeMinimum(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "1.0784"); // 1,0784 × 25 € = 26,96 €

		Vue vue = arbitrages.demander(tout(contrat, UC, FE));

		assertThat(vue.montant()).isEqualByComparingTo("26.96");
		assertThat(arbitragesPasses(contrat)).singleElement()
				.satisfies(o -> assertThat(o.getNombreParts()).isEqualByComparingTo("1.0784"));
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Recette 7 (PO 22/12/2026) : VL non quotidienne au départ ou à l'arrivée (périodicité du catalogue) : délai "
			+ "« selon la prochaine valeur liquidative (…) », le rythme le moins fréquent des deux, et date « à partir du » au "
			+ "récapitulatif, à la confirmation et dans « Mes arbitrages » ; support quotidien et fonds en euros inchangés")
	void delaiSelonLaPeriodiciteDeLaVl(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "5000");
		parts(contrat, UC2, "40");
		String delaiProduit = produit == Produit.AV ? "sous 3 jours ouvrés" : "sous 3 à 6 jours ouvrés";

		verifierDelai(contrat, FE, UC, delaiProduit, false); // support quotidien : inchangé
		ordres.periodicites.put(UC, "hebdomadaire"); // une SCI
		verifierDelai(contrat, FE, UC, "selon la prochaine valeur liquidative (hebdomadaire)", true);
		ordres.periodicites.put(UC, "bimensuelle"); // un OPCI
		verifierDelai(contrat, FE, UC, "selon la prochaine valeur liquidative (bimensuelle)", true);
		ordres.periodicites.put(UC2, "mensuelle"); // une SCPI, au départ
		verifierDelai(contrat, UC2, FE, "selon la prochaine valeur liquidative (mensuelle)", true);
		ordres.periodicites.put(UC, "hebdomadaire"); // de la SCPI vers une SCI, puis d'une SCI vers la SCPI
		verifierDelai(contrat, UC2, UC, "selon la prochaine valeur liquidative (mensuelle)", true);
		parts(contrat, UC, "40");
		verifierDelai(contrat, UC, UC2, "selon la prochaine valeur liquidative (mensuelle)", true);
		ordres.retirer(UC2); // SCPI retirée du catalogue, au départ : sa périodicité compte toujours
		verifierDelai(contrat, UC2, FE, "selon la prochaine valeur liquidative (mensuelle)", true);
	}

	/** Délai et « à partir du » au récapitulatif, à la confirmation et dans « Mes arbitrages ». */
	private void verifierDelai(String contrat, String depart, String arrivee, String delai, boolean aPartirDu) {
		Vue recapitulatif = service.recapituler(JETON, demande(contrat, depart, arrivee, "100"));
		Vue confirmation = arbitrages.demander(demande(contrat, depart, arrivee, "100"));
		String cas = depart + " → " + arrivee;
		assertThat(recapitulatif.delai()).as(cas).isEqualTo(delai);
		assertThat(recapitulatif.aPartirDu()).as(cas).isEqualTo(aPartirDu);
		assertThat(confirmation.delai()).as(cas).isEqualTo(delai);
		assertThat(confirmation.aPartirDu()).as(cas).isEqualTo(aPartirDu);
		assertThat(confirmation.dateExecutionPrevue()).as(cas).isEqualTo(recapitulatif.dateExecutionPrevue());
		assertThat(service.duContrat(contrat)).filteredOn(s -> s.id().equals(confirmation.id())).singleElement()
				.satisfies(s -> assertThat(s.aPartirDu()).as(cas).isEqualTo(aPartirDu));
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Recette 4 :un montant saisi égal au disponible vaut « Tout arbitrer », même sous 50 € (UC : en parts ; "
			+ "fonds en euros : en euros) ; le même envoi reçu deux fois reste un seul arbitrage")
	void montantEgalAuDisponibleVautTotalite(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "1.0784"); // 26,96 €
		fondsEuros(contrat, "30");

		service.recapituler(JETON, demande(contrat, UC, FE, "26.96"));
		Demande depuisUc = demande(contrat, UC, FE, "26.96");
		arbitrages.demander(depuisUc);
		arbitrages.demander(depuisUc);
		arbitrages.demander(demande(contrat, FE, UC, "30"));

		assertThat(arbitragesPasses(contrat)).hasSize(2).anySatisfy(o -> {
			assertThat(o.getNombreParts()).isEqualByComparingTo("1.0784");
			assertThat(o.getMontant()).isNull();
		}).anySatisfy(o -> assertThat(o.getMontant()).isEqualByComparingTo("30"));
		assertThat(arbitrages.base.values()).filteredOn(d -> d.getSupportDepart().equals(UC)).singleElement()
				.satisfies(d -> assertThat(d.getMontantDemande()).isEqualByComparingTo("26.96"));
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 7 : 120 € sur un support, 90 € saisis : invitée à tout arbitrer (il resterait 30 €) ; la "
			+ "totalité est acceptée")
	void critere7ResteSousLeMinimum(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "120");

		refuse(() -> service.recapituler(JETON, demande(contrat, FE, UC, "90")), HttpStatus.BAD_REQUEST,
				"Il vous resterait moins de 50 € sur ce support : arbitrez la totalité.");

		Vue vue = arbitrages.demander(tout(contrat, FE, UC));
		assertThat(vue.montant()).isEqualByComparingTo("120");
		assertThat(arbitragesPasses(contrat)).singleElement()
				.satisfies(o -> assertThat(o.getMontant()).isEqualByComparingTo("120"));
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 8 : 3 000 € sur une UC dont 1 000 € déjà en cours de vente, 2 500 € demandés : refus "
			+ "« Montant disponible : 2 000 € »")
	void critere8MontantDisponible(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "120");
		ordres.passer(contrat, TypeOrdre.RACHAT, UC, null, "1000");

		refuse(() -> arbitrages.demander(demande(contrat, UC, FE, "2500")), HttpStatus.UNPROCESSABLE_CONTENT,
				"Montant disponible : 2 000 €");
		assertThat(arbitragesPasses(contrat)).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Précision PO 4 : 3 000 € sur une UC dont 1 000 € en cours de vente, « Tout arbitrer » : ordre de 2 000 € "
			+ "en euros (le disponible), avec la mention « ordre en cours »")
	void toutAvecOrdreEnCours(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "120");
		ordres.passer(contrat, TypeOrdre.RACHAT, UC, null, "1000");

		Vue recap = service.recapituler(JETON, tout(contrat, UC, FE));
		assertThat(recap.ordreEnCours()).isTrue();
		assertThat(recap.statut()).isNull();
		arbitrages.demander(tout(contrat, UC, FE));

		assertThat(arbitragesPasses(contrat)).singleElement().satisfies(o -> {
			assertThat(o.getMontant()).isEqualByComparingTo("2000");
			assertThat(o.getNombreParts()).isNull();
		});
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Précision PO 3 : montant disponible de 0 € : refus « Montant disponible : 0 € », même pour tout arbitrer")
	void disponibleNul(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "40");
		ordres.passer(contrat, TypeOrdre.RACHAT, UC, null, "1000");

		refuse(() -> arbitrages.demander(tout(contrat, UC, FE)), HttpStatus.UNPROCESSABLE_CONTENT,
				"Montant disponible : 0 €");
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 9 : la même demande reçue deux fois : un seul arbitrage enregistré, la seconde réponse est la "
			+ "même confirmation")
	void critere9Doublon(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "5000");
		Demande demande = demande(contrat, FE, UC, "2000");

		Vue premiere = arbitrages.demander(demande);
		Vue seconde = arbitrages.demander(demande);

		assertThat(seconde.id()).isEqualTo(premiere.id());
		assertThat(seconde.montant()).isEqualByComparingTo("2000");
		assertThat(seconde.dateExecutionPrevue()).isEqualTo(premiere.dateExecutionPrevue());
		assertThat(arbitragesPasses(contrat)).hasSize(1);
		assertThat(arbitrages.base).hasSize(1);
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Précision PO 6 : même identifiant avec une autre demande (autre montant, autre contrat, ou identifiant "
			+ "d'un autre ordre) : refus, rien de plus n'est enregistré")
	void doublonDifferent(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "5000");
		Demande demande = demande(contrat, FE, UC, "2000");
		arbitrages.demander(demande);
		String autreContrat = produit.name() + "-TEST-ARB2";
		arbitrages.contrat(autreContrat, produit, ModeGestion.LIBRE);
		fondsEuros(autreContrat, "5000");

		refuse(() -> arbitrages.demander(new Demande(demande.id(), contrat, FE, UC, new BigDecimal("1000"), false)),
				HttpStatus.CONFLICT, Arbitrages.DEJA_ENVOYEE);
		refuse(() -> arbitrages.demander(new Demande(demande.id(), autreContrat, FE, UC, new BigDecimal("2000"),
				false)), HttpStatus.CONFLICT, Arbitrages.DEJA_ENVOYEE);
		Ordre versement = ordres.passer(contrat, TypeOrdre.VERSEMENT, null, UC, "100");
		refuse(() -> arbitrages.demander(new Demande(versement.getId(), contrat, FE, UC, new BigDecimal("1000"),
				false)), HttpStatus.CONFLICT, Arbitrages.DEJA_ENVOYEE);
		assertThat(arbitragesPasses(contrat)).hasSize(1);
		assertThat(arbitragesPasses(autreContrat)).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 10 et précision PO 8 : récapitulatif à 11 h 59 (VL du jour), validation un jour ouvré à 12 h 01 : "
			+ "la confirmation affiche la VL suivante, celle de l'ordre")
	void critere10HeureLimite(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "5000");
		Demande demande = demande(contrat, FE, UC, "2000");
		when(ordres.dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 1, 11, 59, 0, 0, DateMetier.PARIS));
		assertThat(service.recapituler(JETON, demande).dateExecutionPrevue()).isEqualTo(MARDI);

		when(ordres.dateMetier.maintenant()).thenReturn(ZonedDateTime.of(2026, 12, 1, 12, 1, 0, 0, DateMetier.PARIS));
		Vue vue = arbitrages.demander(demande);

		assertThat(vue.dateExecutionPrevue()).isEqualTo(MERCREDI);
		assertThat(arbitragesPasses(contrat).getFirst().getDateExecutionPrevue()).isEqualTo(MERCREDI);
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 13 : gestion pilotée ou sous mandat : préparation fermée (aucun support), récapitulatif et "
			+ "validation refusés côté serveur")
	void critere13GestionNonLibre(Produit produit) {
		for (ModeGestion mode : List.of(ModeGestion.PILOTEE, ModeGestion.MANDAT)) {
			String contrat = produit.name() + "-TEST-" + mode;
			arbitrages.contrat(contrat, produit, mode);
			fondsEuros(contrat, "5000");

			Preparation preparation = service.preparer(JETON, contrat);
			assertThat(preparation.ouvert()).isFalse();
			assertThat(preparation.mode()).isEqualTo(mode);
			assertThat(preparation.departs()).isEmpty();
			assertThat(preparation.arrivees()).isEmpty();
			refuse(() -> service.recapituler(JETON, demande(contrat, FE, UC, "1000")), HttpStatus.CONFLICT,
					Arbitrages.RESERVE_LIBRE);
			refuse(() -> arbitrages.demander(demande(contrat, FE, UC, "1000")), HttpStatus.CONFLICT,
					Arbitrages.RESERVE_LIBRE);
			assertThat(arbitragesPasses(contrat)).isEmpty();
		}
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Critère 15 : contrat d'une autre cliente : préparation, récapitulatif et validation refusés (403)")
	void critere15AutreCliente(Produit produit) {
		String autre = produit.name() + "-AUTRE-CLIENTE";
		fondsEuros(autre, "5000");

		refuse(() -> service.preparer(JETON, autre), HttpStatus.FORBIDDEN, Arbitrages.CONTRAT_INACCESSIBLE);
		refuse(() -> service.recapituler(JETON, demande(autre, FE, UC, "1000")), HttpStatus.FORBIDDEN,
				Arbitrages.CONTRAT_INACCESSIBLE);
		refuse(() -> arbitrages.demander(demande(autre, FE, UC, "1000")), HttpStatus.FORBIDDEN,
				Arbitrages.CONTRAT_INACCESSIBLE);
		assertThat(arbitragesPasses(autre)).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Précision PO 10 : PPE sans accord d'un responsable : vers une UC refusé avec le message de la conformité, "
			+ "rien n'est retiré ; vers le fonds en euros accepté ; préparation sans UC avec ce message")
	void ppeEnAttente(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "120");
		arbitrages.ppe(Statut.ATTENTE_RESPONSABLE, ControleConformite.EN_COURS_DE_VALIDATION);

		refuse(() -> service.recapituler(JETON, demande(contrat, UC, UC2, "1000")), HttpStatus.CONFLICT,
				"Votre demande est en cours de validation. Vous serez informée de la décision.");
		refuse(() -> arbitrages.demander(demande(contrat, UC, UC2, "1000")), HttpStatus.CONFLICT,
				ControleConformite.EN_COURS_DE_VALIDATION);
		assertThat(ordres.service.montantDisponible(contrat, UC)).isEqualByComparingTo("3000");
		Preparation preparation = service.preparer(JETON, contrat);
		assertThat(preparation.arrivees()).isEmpty();
		assertThat(preparation.messageArrivees()).isEqualTo(ControleConformite.EN_COURS_DE_VALIDATION);

		arbitrages.demander(demande(contrat, UC, FE, "1000"));
		assertThat(arbitragesPasses(contrat)).hasSize(1);
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Précision PO 10 : PPE après l'accord du responsable : arbitrage vers une UC accepté")
	void ppeAccorde(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "120");
		arbitrages.ppe(Statut.ACCORDE, null);

		arbitrages.demander(demande(contrat, UC, UC2, "1000"));

		assertThat(arbitragesPasses(contrat)).hasSize(1);
		assertThat(service.preparer(JETON, contrat).arrivees()).isNotEmpty();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Précision PO 10 : profil à compléter ou à revalider : préparation sans UC avec « Votre profil doit être "
			+ "validé… », sans contrôle PPE")
	void preparationProfilNonValide(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "5000");
		arbitrages.sansProfilValide();

		Preparation preparation = service.preparer(JETON, contrat);

		assertThat(preparation.arrivees()).isEmpty();
		assertThat(preparation.messageArrivees()).isEqualTo(Arbitrages.PROFIL_A_VALIDER);
		verify(arbitrages.conformite, never()).controlerProposition(any(), any());
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Préparation : supports détenus (fonds en euros d'abord), même retirés, avec leur disponible ; UC "
			+ "éligibles en arrivée et rapport d'adéquation ; minimum, date, délai du produit")
	void preparation(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "500");
		parts(contrat, UC, "120");
		parts(contrat, UC2, "10");
		ordres.passer(contrat, TypeOrdre.RACHAT, UC, null, "1000");
		ordres.retirer(UC2);

		Preparation p = service.preparer(JETON, contrat);

		assertThat(p.ouvert()).isTrue();
		assertThat(p.produit()).isEqualTo(produit);
		assertThat(p.minimum()).isEqualByComparingTo("50");
		assertThat(p.dateExecutionPrevue()).isEqualTo(MARDI);
		assertThat(p.delai()).isEqualTo(produit == Produit.AV ? "sous 3 jours ouvrés" : "sous 3 à 6 jours ouvrés");
		assertThat(p.codeFondsEuros()).isEqualTo(FE);
		assertThat(p.departs()).extracting(SupportDepart::codeSupport).containsExactly(FE, UC, UC2);
		assertThat(p.departs().get(0).nom()).isEqualTo("Fonds en euros");
		assertThat(p.departs().get(1)).satisfies(d -> {
			assertThat(d.encours()).isEqualByComparingTo("3000");
			assertThat(d.disponible()).isEqualByComparingTo("2000");
			assertThat(d.ordreEnCours()).isTrue();
		});
		assertThat(p.departs().get(2).ordreEnCours()).isFalse();
		assertThat(p.arrivees()).hasSize(2);
		assertThat(p.messageArrivees()).isNull();
		verify(arbitrages.adequation).rapporter(any(), any(), any(), any());
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Précision PO 2 : sortir d'une UC retirée du catalogue reste possible, vers le fonds en euros ou une UC "
			+ "éligible")
	void departRetire(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "120");
		ordres.retirer(UC);

		arbitrages.demander(demande(contrat, UC, FE, "1000"));
		arbitrages.demander(demande(contrat, UC, UC2, "1000"));

		assertThat(arbitragesPasses(contrat)).hasSize(2);
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Adéquation : UC non éligible au profil refusée « Ce support ne correspond pas à votre profil »")
	void ucInadaptee(Produit produit) {
		String contrat = contrat(produit);
		fondsEuros(contrat, "5000");

		refuse(() -> arbitrages.demander(demande(contrat, FE, "QZ0000000033", "1000")), HttpStatus.UNPROCESSABLE_CONTENT,
				"Ce support ne correspond pas à votre profil");
		assertThat(arbitragesPasses(contrat)).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(Produit.class)
	@DisplayName("Récapitulatif : rien n'est enregistré ; vente d'une UC en euros = estimation ; délai du produit")
	void recapitulatif(Produit produit) {
		String contrat = contrat(produit);
		parts(contrat, UC, "120");

		Vue vue = service.recapituler(JETON, demande(contrat, UC, UC2, "1000"));

		assertThat(vue.estimation()).isTrue();
		assertThat(vue.nomDepart()).isEqualTo("Support " + UC);
		assertThat(vue.nomArrivee()).isEqualTo("Support " + UC2);
		assertThat(vue.frais()).isEqualByComparingTo("0");
		assertThat(vue.delai()).isEqualTo(produit == Produit.AV ? "sous 3 jours ouvrés" : "sous 3 à 6 jours ouvrés");
		assertThat(vue.statut()).isNull();
		assertThat(arbitragesPasses(contrat)).isEmpty();
		assertThat(arbitrages.base).isEmpty();
	}

	@Test
	@DisplayName("Demandes incomplètes ou invalides : refus 400, interrupteur désactivé : 409")
	void demandesInvalides() {
		String contrat = contrat(Produit.AV);
		fondsEuros(contrat, "5000");
		parts(contrat, UC, "40");

		refuse(() -> arbitrages.demander(null), HttpStatus.BAD_REQUEST, Arbitrages.DEMANDE_INCOMPLETE);
		refuse(() -> arbitrages.demander(new Demande(UUID.randomUUID(), contrat, FE, UC, null, false)),
				HttpStatus.BAD_REQUEST, Arbitrages.DEMANDE_INCOMPLETE);
		refuse(() -> arbitrages.demander(demande(contrat, FE, FE, "100")), HttpStatus.BAD_REQUEST,
				Arbitrages.MEME_SUPPORT);
		refuse(() -> arbitrages.demander(demande(contrat, FE, UC, "100.001")), HttpStatus.BAD_REQUEST,
				Arbitrages.MONTANT_INVALIDE);
		refuse(() -> arbitrages.demander(demande(contrat, FE, UC, "-5")), HttpStatus.BAD_REQUEST,
				Arbitrages.MONTANT_INVALIDE);
		refuse(() -> arbitrages.demander(demande(contrat, UC2, FE, "100")), HttpStatus.BAD_REQUEST,
				Arbitrages.NON_DETENU);
		when(arbitrages.fonctionnalites.etats()).thenReturn(Map.of(Arbitrages.INTERRUPTEUR, false));
		refuse(() -> service.preparer(JETON, contrat), HttpStatus.CONFLICT, Arbitrages.INDISPONIBLE);
		assertThat(arbitragesPasses(contrat)).isEmpty();
	}

	@Test
	@DisplayName("CU-543 : motif codé de chaque refus (jamais de donnée de la cliente)")
	void motifs() {
		assertThat(Arbitrages.motif(new DemandeRefusee(HttpStatus.CONFLICT, Arbitrages.RESERVE_LIBRE)))
				.isEqualTo("GESTION_NON_LIBRE");
		assertThat(Arbitrages.motif(new DemandeRefusee(HttpStatus.BAD_REQUEST, "Montant disponible : 2 000 €")))
				.isEqualTo("MONTANT_INDISPONIBLE");
		assertThat(Arbitrages.motif(new DemandeRefusee(HttpStatus.BAD_REQUEST,
				"Le montant minimum par support est de 50 €"))).isEqualTo("MONTANT_SOUS_MINIMUM");
		assertThat(Arbitrages.motif(new DemandeRefusee(HttpStatus.BAD_REQUEST,
				"Il vous resterait moins de 50 € sur ce support : arbitrez la totalité."))).isEqualTo("RESTE_SOUS_MINIMUM");
		assertThat(Arbitrages.motif(new DemandeRefusee(HttpStatus.CONFLICT, ControleConformite.EN_COURS_DE_VALIDATION)))
				.isEqualTo("PPE_EN_ATTENTE");
		assertThat(Arbitrages.motif(new DemandeRefusee(HttpStatus.CONFLICT, "inconnu"))).isEqualTo("AUTRE");
		assertThat(Arbitrages.motif(new IllegalStateException("panne"))).isNull();
	}

	@Test
	@DisplayName("Montants des messages : centimes seulement s'il y en a, espace des milliers")
	void euros() {
		assertThat(Arbitrages.euros(new BigDecimal("2000.00"))).isEqualTo("2 000");
		assertThat(Arbitrages.euros(new BigDecimal("26.96"))).isEqualTo("26,96");
		assertThat(Arbitrages.euros(BigDecimal.ZERO)).isEqualTo("0");
	}

	@Test
	@DisplayName("Critère 9 (deux envois simultanés) : le second trouve l'ordre déjà passé et renvoie la même "
			+ "confirmation")
	void doublonSimultane() {
		String contrat = contrat(Produit.PER);
		fondsEuros(contrat, "5000");
		Demande demande = demande(contrat, FE, UC, "2000");
		Vue premiere = arbitrages.demander(demande);
		// Le second envoi a lu la table des demandes avant que le premier ne l'écrive.
		DemandeArbitrage fiche = arbitrages.base.remove(premiere.id());
		when(arbitrages.demandes.findById(premiere.id())).thenReturn(java.util.Optional.empty(),
				java.util.Optional.of(fiche));

		Vue seconde = arbitrages.demander(demande);

		assertThat(seconde.id()).isEqualTo(premiere.id());
		assertThat(arbitragesPasses(contrat)).hasSize(1);
		assertThat(arbitragesPasses(contrat).getFirst().getStatut()).isEqualTo(StatutOrdre.DEMANDE);
	}

}
