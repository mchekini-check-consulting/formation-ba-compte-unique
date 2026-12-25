package com.example.compteunique.conformite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.conformite.Controle.Operation;
import com.example.compteunique.conformite.Controle.Statut;
import com.example.compteunique.conformite.ControleConformite.Verdict;
import com.example.compteunique.conformite.PpeTestController.Decision;
import com.example.compteunique.conformite.ServiceSanctions.Identite;
import com.example.compteunique.conformite.ServiceSanctions.Resultat;
import com.example.compteunique.conformite.ServiceSanctions.SansReponse;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.messagerie.Messagerie;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.recette.ResultatControleTest;
import com.example.compteunique.recette.ScenariosControle;

// CU-10, PER-04 (CU-503), AV-01 (CU-515) et US-PER-21 (CU-494) : contrôle gel des avoirs / PPE par le serveur.
class ControleConformiteTest {

	private static final UUID CLIENTE = UUID.randomUUID();
	private static final ZonedDateTime LE = ZonedDateTime.of(2026, 11, 30, 15, 0, 0, 0, DateMetier.PARIS);

	private final ServiceSanctions sanctions = mock(ServiceSanctions.class);
	private final ControleRepository repository = mock(ControleRepository.class);
	private final CompteService comptes = mock(CompteService.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final ScenariosControle scenarios = mock(ScenariosControle.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final Messagerie messagerie = mock(Messagerie.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final RegistreControles registre = new RegistreControles(repository, comptes, dossiers, scenarios, journal,
			messagerie, dateMetier);
	private final ControleConformite service = new ControleConformite(sanctions, registre);
	private final PpeTestController routes = new PpeTestController(registre, comptes);
	private final List<Controle> base = new ArrayList<>();

	@BeforeEach
	void preparer() {
		Compte compte = mock(Compte.class);
		when(compte.getDossierId()).thenReturn(3L);
		when(comptes.compteDe(CLIENTE)).thenReturn(compte);
		when(comptes.identifiantMasque(CLIENTE)).thenReturn("•••••120");
		Dossier dossier = mock(Dossier.class);
		when(dossier.getNomNaissance()).thenReturn("Martin");
		when(dossier.getPrenoms()).thenReturn("Léa");
		when(dossier.getDateNaissance()).thenReturn(LocalDate.of(1990, 5, 14));
		when(dossier.getNationalite()).thenReturn(Nationalite.FRANCE);
		when(dossier.getEmail()).thenReturn("lea@example.test");
		when(dossiers.findById(3L)).thenReturn(Optional.of(dossier));
		when(scenarios.lire(CLIENTE)).thenReturn(Optional.empty());
		when(dateMetier.maintenant()).thenReturn(LE);
		when(messagerie.envoyerEmail(any(), any(), any())).thenReturn(true);
		when(repository.save(any())).thenAnswer(appel -> {
			base.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
		when(repository.findFirstBySouscriptionIdAndOperationOrderByIdDesc(any(), any())).thenAnswer(appel -> base.reversed().stream()
				.filter(c -> appel.getArgument(0).equals(c.getSouscriptionId())
						&& c.getOperation() == appel.getArgument(1)).findFirst());
		when(repository.findFirstByCustomerIdAndOperationAndProduitAndSouscriptionIdIsNullOrderByIdDesc(eq(CLIENTE), any(), any()))
				.thenAnswer(appel -> base.reversed().stream()
						.filter(c -> c.getSouscriptionId() == null && c.getOperation() == appel.getArgument(1)
								&& c.getProduit() == appel.getArgument(2))
						.findFirst());
		when(repository.findWithLockById(any())).thenAnswer(appel -> base.stream().findFirst());
	}

	private Verdict souscrire() {
		return service.controlerSouscription(CLIENTE, Produit.PER, 7L);
	}

	@Test
	@DisplayName("Aucune correspondance : la souscription continue ; résultat enregistré avec sa date et la demande concernée")
	void conforme() {
		when(sanctions.interroger(any())).thenReturn(Resultat.AUCUNE_CORRESPONDANCE);

		assertThat(souscrire().poursuivre()).isTrue();

		assertThat(base).singleElement().satisfies(c -> {
			assertThat(c.getOperation()).isEqualTo(Operation.SOUSCRIPTION);
			assertThat(c.getSouscriptionId()).isEqualTo(7L);
			assertThat(c.getEssais()).isEqualTo(1);
			assertThat(c.getControleLe()).isEqualTo(LE.toOffsetDateTime());
			assertThat(c.getCustomerId()).isEqualTo(CLIENTE);
		});
		verify(sanctions).interroger(new Identite("Martin", "Léa", LocalDate.of(1990, 5, 14), "FRANCE", null));
		verify(scenarios).consommer(CLIENTE);
		// Refait à chaque demande de code, utilisable une seule fois à la signature.
		souscrire();
		verify(sanctions, times(2)).interroger(any());
		assertThat(service.utiliser(7L)).isTrue();
		assertThat(service.utiliser(7L)).isFalse();
	}

	@Test
	@DisplayName("CU-503 / CU-515 : cliente PPE, demande en attente d'un responsable, message exact ; elle n'est pas rejouée")
	void ppeEnAttente() {
		when(scenarios.lire(CLIENTE)).thenReturn(Optional.of(ResultatControleTest.PPE));
		when(sanctions.interroger(any())).thenReturn(Resultat.CORRESPONDANCE_PEP);

		Verdict verdict = souscrire();

		assertThat(verdict.poursuivre()).isFalse();
		assertThat(verdict.statut()).isEqualTo(Statut.ATTENTE_RESPONSABLE);
		assertThat(verdict.message())
				.isEqualTo("Votre demande est en cours de validation. Vous serez informée de la décision.");
		ArgumentCaptor<Identite> envoyee = ArgumentCaptor.forClass(Identite.class);
		verify(sanctions).interroger(envoyee.capture());
		assertThat(envoyee.getValue().casDeTest()).isEqualTo("PEP");
		assertThat(souscrire().statut()).isEqualTo(Statut.ATTENTE_RESPONSABLE);
		verify(sanctions, times(1)).interroger(any());
		assertThat(service.utiliser(7L)).isFalse();
		assertThatThrownBy(() -> service.nouvelleSaisie(7L)).isInstanceOf(DemandeRefusee.class)
				.hasMessage(ControleConformite.EN_COURS_DE_VALIDATION);
	}

	@Test
	@DisplayName("Accord du responsable : nom, motif et date enregistrés, cliente informée, souscription finalisable une fois")
	void accord() {
		when(sanctions.interroger(any())).thenReturn(Resultat.CORRESPONDANCE_PEP);
		souscrire();

		var decision = routes.decider(1L, new Decision(true, " Responsable Test ", "Origine des fonds vérifiée"));

		assertThat(decision.statut()).isEqualTo(Statut.ACCORDE);
		assertThat(decision.responsable()).isEqualTo("Responsable Test");
		assertThat(decision.motif()).isEqualTo("Origine des fonds vérifiée");
		assertThat(decision.decideLe()).isEqualTo(LE.toOffsetDateTime());
		assertThat(decision.informeeLe()).isEqualTo(LE.toOffsetDateTime());
		assertThat(decision.cliente()).isEqualTo("•••••120");
		verify(messagerie).envoyerEmail("lea@example.test", RegistreControles.OBJET_EMAIL,
				"Votre demande de souscription (PER) est acceptée : vous pouvez la finaliser depuis votre espace.");
		verify(journal).enregistrer("/test/ppe", "SOUSCRIPTION PER, cliente •••••120", Statut.ATTENTE_RESPONSABLE,
				Statut.ACCORDE);
		assertThat(souscrire().poursuivre()).isTrue();
		verify(sanctions, times(1)).interroger(any());
		assertThat(service.utiliser(7L)).isTrue();
		// Déjà décidée : refus.
		assertThatThrownBy(() -> registre.decider(1L, true, "R", "M")).hasMessage(RegistreControles.PAS_EN_ATTENTE);
	}

	@Test
	@DisplayName("Accord puis nouvelle saisie du versement : l'accord ne sert plus, le contrôle est refait")
	void nouvelleSaisieApresAccord() {
		when(sanctions.interroger(any())).thenReturn(Resultat.CORRESPONDANCE_PEP);
		souscrire();
		registre.decider(1L, true, "R", "M");

		service.nouvelleSaisie(7L);

		assertThat(service.utiliser(7L)).isFalse();
		assertThat(base.getFirst().getStatut()).isEqualTo(Statut.ACCORDE);
		assertThat(souscrire().statut()).isEqualTo(Statut.ATTENTE_RESPONSABLE);
		verify(sanctions, times(2)).interroger(any());
	}

	@Test
	@DisplayName("Refus du responsable : aucune souscription, cliente informée ; une nouvelle demande est contrôlée à nouveau")
	void refus() {
		when(sanctions.interroger(any())).thenReturn(Resultat.CORRESPONDANCE_PEP);
		souscrire();
		when(messagerie.envoyerEmail(any(), any(), any())).thenReturn(false);

		assertThat(registre.decider(1L, false, "R", "Motif").getInformeeLe()).isNull();

		verify(messagerie).envoyerEmail(any(), any(),
				eq("Votre demande de souscription (PER) n'est pas acceptée : aucun contrat n'est créé."));
		assertThat(souscrire().message()).isEqualTo(ControleConformite.REFUSEE);
		assertThat(service.utiliser(7L)).isFalse();
		service.nouvelleSaisie(7L);
		assertThat(service.etatSouscription(7L)).isEmpty();
		// CU-10 : la décision reste enregistrée (accord ou refus, responsable, motif, date).
		when(repository.findTop50ByDecideLeIsNotNullOrderByDecideLeDesc()).thenReturn(base);
		assertThat(routes.etat().decisions()).singleElement().satisfies(d -> {
			assertThat(d.statut()).isEqualTo(Statut.REFUSE);
			assertThat(d.responsable()).isEqualTo("R");
			assertThat(d.motif()).isEqualTo("Motif");
		});
		assertThat(souscrire().statut()).isEqualTo(Statut.ATTENTE_RESPONSABLE);
		assertThat(base).hasSize(2);
	}

	@Test
	@DisplayName("Nouvelle saisie après plusieurs contrôles favorables : aucun ancien contrôle ne redevient valable")
	void ancienControleJamaisRepris() {
		when(sanctions.interroger(any())).thenReturn(Resultat.AUCUNE_CORRESPONDANCE);
		souscrire();
		souscrire();

		service.nouvelleSaisie(7L);

		assertThat(service.etatSouscription(7L)).isEmpty();
		assertThat(service.utiliser(7L)).isFalse();
		assertThat(base).extracting(Controle::getStatut).containsExactly(Statut.VALIDE, Statut.VALIDE);
	}

	@Test
	@DisplayName("Décision incomplète ou demande inconnue : refus avec message")
	void decisionInvalide() {
		for (String vide : new String[] { null, " ", "x".repeat(101) }) {
			assertThatThrownBy(() -> registre.decider(1L, true, vide, "M")).hasMessage(RegistreControles.DECISION_INCOMPLETE);
		}
		assertThatThrownBy(() -> registre.decider(1L, true, "R", "x".repeat(301)))
				.hasMessage(RegistreControles.DECISION_INCOMPLETE);
		assertThatThrownBy(() -> registre.decider(1L, true, "R", "M")).hasMessage(RegistreControles.INTROUVABLE);
		assertThat(routes.refus(new DemandeRefusee(HttpStatus.CONFLICT, "x")).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
	}

	@Test
	@DisplayName("Gel des avoirs : bloquée, conformité alertée, la raison n'est pas donnée ; la testeuse peut clore pour rejouer")
	void gel() {
		when(sanctions.interroger(any())).thenReturn(Resultat.CORRESPONDANCE_SANCTIONS);

		Verdict verdict = souscrire();

		assertThat(verdict.statut()).isEqualTo(Statut.BLOQUE);
		assertThat(verdict.message()).isEqualTo(ControleConformite.NE_PEUT_PAS_ABOUTIR).doesNotContain("gel")
				.doesNotContain("avoirs");
		assertThat(base.getFirst().getAlerteConformiteLe()).isEqualTo(LE.toOffsetDateTime());
		when(repository.findTop100ByStatutInAndClosLeIsNullOrderByIdDesc(any())).thenReturn(base);
		assertThat(routes.etat().arretees()).singleElement()
				.satisfies(d -> assertThat(d.alerteConformiteLe()).isNotNull());
		assertThat(routes.clore(1L).statut()).isEqualTo(Statut.BLOQUE);
		assertThat(base.getFirst().estClos()).isTrue();
		verify(journal).enregistrer(any(), any(), eq(Statut.BLOQUE), eq(Statut.CLOS));
		assertThatThrownBy(() -> registre.cloreEnTest(1L)).hasMessage(RegistreControles.PAS_SUSPENDUE);
	}

	@Test
	@DisplayName("Service sans réponse : 1 envoi et 3 relances, puis en attente et conseiller alerté ; aucune signature possible")
	void sansReponse() {
		when(sanctions.interroger(any())).thenThrow(new SansReponse(null));

		Verdict verdict = souscrire();

		verify(sanctions, times(4)).interroger(any());
		assertThat(verdict.statut()).isEqualTo(Statut.EN_ATTENTE);
		assertThat(verdict.message()).isEqualTo(ControleConformite.SANS_RESULTAT);
		assertThat(base.getFirst().getEssais()).isEqualTo(4);
		assertThat(base.getFirst().getConseillerAlerteLe()).isEqualTo(LE.toOffsetDateTime());
		assertThat(service.utiliser(7L)).isFalse();
	}

	@Test
	@DisplayName("Réponse à la 3e relance : le résultat est pris en compte")
	void reponseApresRelances() {
		when(sanctions.interroger(any())).thenThrow(new SansReponse(null)).thenThrow(new SansReponse(null))
				.thenThrow(new SansReponse(null)).thenReturn(Resultat.AUCUNE_CORRESPONDANCE);

		assertThat(souscrire().poursuivre()).isTrue();
		assertThat(base.getFirst().getEssais()).isEqualTo(4);
	}

	@Test
	@DisplayName("Deux envois simultanés : un arrêt déjà enregistré n'est jamais remplacé par un résultat favorable")
	void arretConserve() {
		registre.enregistrer(CLIENTE, Operation.SOUSCRIPTION, Produit.PER, 7L, Statut.ATTENTE_RESPONSABLE, 1);

		assertThat(registre.enregistrer(CLIENTE, Operation.SOUSCRIPTION, Produit.PER, 7L, Statut.VALIDE, 1))
				.isEqualTo(Statut.ATTENTE_RESPONSABLE);
		assertThat(base).hasSize(1);
	}

	@Test
	@DisplayName("CU-494 : cliente PPE qui demande une proposition : en attente ; accordée, elle est proposée sans nouveau contrôle")
	void proposition() {
		when(sanctions.interroger(any())).thenReturn(Resultat.CORRESPONDANCE_PEP);

		assertThat(service.controlerProposition(CLIENTE, Produit.AV).message())
				.isEqualTo(ControleConformite.EN_COURS_DE_VALIDATION);
		assertThat(service.controlerProposition(CLIENTE, Produit.AV).statut()).isEqualTo(Statut.ATTENTE_RESPONSABLE);
		registre.decider(1L, true, "R", "M");
		assertThat(service.controlerProposition(CLIENTE, Produit.AV).poursuivre()).isTrue();
		verify(sanctions, times(1)).interroger(any());
		// L'autre produit a sa propre demande.
		when(sanctions.interroger(any())).thenReturn(Resultat.AUCUNE_CORRESPONDANCE);
		assertThat(service.controlerProposition(CLIENTE, Produit.PER).poursuivre()).isTrue();
		assertThat(service.controlerProposition(CLIENTE, Produit.PER).poursuivre()).isTrue();
		verify(sanctions, times(3)).interroger(any());
	}

	@Test
	@DisplayName("CU-705 : l'accord PPE du produit (ancien contrat, arbitrage) ne sert pas à une souscription, et l'accord "
			+ "d'une souscription ne sert ni à la suivante ni à l'arbitrage")
	void propositionParSouscription() {
		when(sanctions.interroger(any())).thenReturn(Resultat.CORRESPONDANCE_PEP);
		service.controlerProposition(CLIENTE, Produit.AV);
		registre.decider(1L, true, "R", "M");

		assertThat(service.controlerProposition(CLIENTE, Produit.AV, 8L).statut()).isEqualTo(Statut.ATTENTE_RESPONSABLE);
		assertThat(service.etatProposition(CLIENTE, Produit.AV, 8L).orElseThrow().poursuivre()).isFalse();
		assertThat(service.etatProposition(CLIENTE, Produit.AV, null).orElseThrow().poursuivre()).isTrue();
		// Contrôle des supports et contrôle de la souscription ne se confondent pas.
		assertThat(service.etatSouscription(8L)).isEmpty();
		assertThat(service.utiliser(8L)).isFalse();

		base.getLast().decider(true, "R", "M", LE.toOffsetDateTime());
		assertThat(service.controlerProposition(CLIENTE, Produit.AV, 8L).poursuivre()).isTrue();
		assertThat(service.controlerProposition(CLIENTE, Produit.AV, 9L).statut()).isEqualTo(Statut.ATTENTE_RESPONSABLE);
	}

	@Test
	@DisplayName("Proposition sans réponse du service : rien n'est proposé, la demande suivante est contrôlée à nouveau")
	void propositionSansReponse() {
		when(sanctions.interroger(any())).thenThrow(new SansReponse(null));
		assertThat(service.controlerProposition(CLIENTE, Produit.PER).statut()).isEqualTo(Statut.EN_ATTENTE);

		verify(sanctions, times(4)).interroger(any());
		org.mockito.Mockito.reset(sanctions);
		when(sanctions.interroger(any())).thenReturn(Resultat.AUCUNE_CORRESPONDANCE);
		assertThat(service.controlerProposition(CLIENTE, Produit.PER).poursuivre()).isTrue();
	}

	@Test
	@DisplayName("E-mails d'une proposition et décisions listées")
	void emailsProposition() {
		OffsetDateTime le = LE.toOffsetDateTime();
		Controle proposition = new Controle(CLIENTE, Operation.PROPOSITION, Produit.AV, null, Statut.ATTENTE_RESPONSABLE, 1, le);
		assertThat(RegistreControles.texteEmail(proposition, true)).contains("proposition de supports (assurance vie)")
				.contains("acceptée");
		assertThat(RegistreControles.texteEmail(proposition, false)).contains("n'est pas acceptée");
		when(repository.findTop50ByDecideLeIsNotNullOrderByDecideLeDesc()).thenReturn(List.of(proposition));
		assertThat(routes.etat().decisions()).hasSize(1);
		verify(messagerie, never()).envoyerEmail(any(), any(), any());
		assertThat(proposition.getUtiliseLe()).isNull();
		assertThat(proposition.getId()).isNull();
	}


	@Test
	@DisplayName("CU-340 : rachat d'une cliente PPE : il continue, aucune demande à un responsable, accord pour les supports inchangé")
	void rachatPpe() {
		when(sanctions.interroger(any())).thenReturn(Resultat.CORRESPONDANCE_PEP);

		assertThat(service.controlerRachat(CLIENTE, Produit.AV).poursuivre()).isTrue();

		assertThat(base).singleElement().satisfies(c -> {
			assertThat(c.getOperation()).isEqualTo(Operation.RACHAT);
			assertThat(c.getStatut()).isEqualTo(Statut.VALIDE);
		});
		assertThat(registre.derniereProposition(CLIENTE, Produit.AV, null)).isEmpty();
	}

	@Test
	@DisplayName("CU-340 : gel des avoirs : rachat bloqué, sans raison donnée ; il le reste même si le service change d'avis")
	void rachatGele() {
		when(sanctions.interroger(any())).thenReturn(Resultat.CORRESPONDANCE_SANCTIONS, Resultat.AUCUNE_CORRESPONDANCE);

		Verdict verdict = service.controlerRachat(CLIENTE, Produit.AV);

		assertThat(verdict.poursuivre()).isFalse();
		assertThat(verdict.message()).isEqualTo(ControleConformite.NE_PEUT_PAS_ABOUTIR);
		assertThat(service.controlerRachat(CLIENTE, Produit.AV).statut()).isEqualTo(Statut.BLOQUE);
		verify(sanctions, times(1)).interroger(any());
	}

	@Test
	@DisplayName("CU-340 : service sans réponse : rachat en attente, puis contrôle refait ; l'ancien contrôle est clos")
	void rachatSansReponse() {
		when(sanctions.interroger(any())).thenThrow(new SansReponse(null));
		assertThat(service.controlerRachat(CLIENTE, Produit.AV).statut()).isEqualTo(Statut.EN_ATTENTE);

		org.mockito.Mockito.reset(sanctions);
		when(sanctions.interroger(any())).thenReturn(Resultat.AUCUNE_CORRESPONDANCE);
		assertThat(service.controlerRachat(CLIENTE, Produit.AV).poursuivre()).isTrue();
		assertThat(base).hasSize(2);
		assertThat(base.getFirst().estClos()).isTrue();
	}

}
