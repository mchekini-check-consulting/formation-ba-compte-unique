package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.evenements.ConfigurationKafka;
import com.example.compteunique.evenements.ConfigurationKafka.Topic;
import com.example.compteunique.evenements.Evenements;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.souscription.ContratsSouscrits;

// Décision PO V9 du 02/12/2026 : remboursement automatique de tout versement débité puis rejeté, une seule fois.
class RemboursementVersementsTest {

	private static final ZonedDateTime MAINTENANT = ZonedDateTime.of(2026, 12, 3, 22, 0, 0, 0, DateMetier.PARIS);
	private static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private static final String AV = "AV-0001";
	private static final String MOTIF = "Support suspendu";

	private final RemboursementRepository remboursements = mock(RemboursementRepository.class);
	private final VersementLibreRepository versements = mock(VersementLibreRepository.class);
	private final ContratsSouscrits souscrits = mock(ContratsSouscrits.class);
	private final ModeDeGestion gestion = mock(ModeDeGestion.class);
	private final CompteRepository comptes = mock(CompteRepository.class);
	private final MouvementRepository mouvements = mock(MouvementRepository.class);
	private final AlertesEquipe alertes = mock(AlertesEquipe.class);
	private final Evenements evenements = mock(Evenements.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final ConfigurationKafka configuration = new ConfigurationKafka(environnement());
	private final RemboursementVersements lecteur = new RemboursementVersements(remboursements, versements, souscrits,
			gestion, comptes, mouvements, alertes, evenements, configuration, dateMetier,
			mock(ApplicationEventPublisher.class));
	private final Compte compte = mock(Compte.class);
	private final Map<UUID, Remboursement> base = new HashMap<>();
	private final Set<UUID> dejaTraites = new HashSet<>();

	static MockEnvironment environnement() {
		MockEnvironment environnement = new MockEnvironment().withProperty("KAFKA_BOOTSTRAP_SERVERS", "kafka:9092")
				.withProperty("KAFKA_TOPIC_SUFFIXE_ERREURS", ".dlt")
				.withProperty("KAFKA_GROUP_ID_PREFIXE", "cu-epargne");
		for (Topic topic : Topic.values()) {
			environnement.setProperty(topic.variable(), "cu-epargne." + topic.name().toLowerCase());
		}
		return environnement;
	}

	@BeforeEach
	void baseEnMemoire() {
		when(dateMetier.maintenant()).thenReturn(MAINTENANT);
		when(evenements.premiereFois(eq("cu-epargne-versement"), any()))
				.thenAnswer(appel -> dejaTraites.add(appel.getArgument(1)));
		when(remboursements.existsById(any())).thenAnswer(appel -> base.containsKey(appel.getArgument(0)));
		when(remboursements.save(any())).thenAnswer(appel -> {
			Remboursement r = appel.getArgument(0);
			base.put(r.getOrdreId(), r);
			return r;
		});
		when(compte.getId()).thenReturn(7L);
		when(compte.isActif()).thenReturn(true);
		when(comptes.verrouiller(7L)).thenReturn(Optional.of(compte));
		when(comptes.findByCustomerId(CLIENTE)).thenReturn(List.of(compte));
		when(gestion.titulaire(AV)).thenReturn(Optional.of(CLIENTE));
	}

	/** Versement libre signé de 100 €, débité du compte 7, dont l'ordre unique est renvoyé. */
	private UUID versementLibreSigne() {
		UUID id = UUID.randomUUID();
		VersementLibre fiche = new VersementLibre(id, CLIENTE, AV, Produit.AV, 7L, MAINTENANT.toOffsetDateTime());
		fiche.saisir(new BigDecimal("100.00"), ModeGestion.LIBRE, "FONDS_EUROS",
				List.of(new VersementLibre.Ligne(FondsEuros.CODE, new BigDecimal("100.00"), false)),
				LocalDate.of(2026, 12, 4), MAINTENANT.toOffsetDateTime());
		UUID ordre = OrdresService.idOrdre(id, 0);
		fiche.signer(MAINTENANT.toOffsetDateTime(), MAINTENANT.toLocalDate(), LocalDate.of(2026, 12, 4), List.of(ordre),
				(short) 46, false);
		when(versements.parOrdre(ordre)).thenReturn(Optional.of(fiche));
		return ordre;
	}

	private static ConsumerRecord<String, String> message(UUID evenement, String type, UUID ordre, String typeOrdre) {
		String json = "{\"id\":\"" + evenement + "\",\"type\":\"" + type + "\",\"cle\":\"" + AV
				+ "\",\"date\":\"2026-12-03\",\"version\":2,\"contenu\":{\"ordreId\":\"" + ordre + "\",\"type\":\""
				+ typeOrdre + "\",\"numeroContrat\":\"" + AV + "\",\"montant\":\"100.00\",\"motif\":\"" + MOTIF
				+ "\"}}";
		return new ConsumerRecord<>("cu-epargne.ordres_executes", 0, 0L, AV, json);
	}

	@Test
	@DisplayName("V9 : versement libre rejeté → compte courant crédité, mouvement « Remboursement » au nom du contrat, "
			+ "remboursement enregistré avec le motif")
	void versementLibreRembourse() {
		UUID ordre = versementLibreSigne();

		lecteur.recevoir(message(UUID.randomUUID(), "OrdreRejete", ordre, "VERSEMENT"));

		verify(compte).crediter(10_000L, MAINTENANT.toOffsetDateTime());
		ArgumentCaptor<Mouvement> mouvement = ArgumentCaptor.forClass(Mouvement.class);
		verify(mouvements).save(mouvement.capture());
		assertThat(mouvement.getValue().getType()).isEqualTo(Mouvement.REMBOURSEMENT_EPARGNE);
		assertThat(mouvement.getValue().getLibelle()).isEqualTo("Remboursement versement libre rejeté");
		assertThat(mouvement.getValue().getEmetteur()).isEqualTo(AV);
		assertThat(mouvement.getValue().getMontantCentimes()).isEqualTo(10_000L);
		assertThat(mouvement.getValue().isSortant()).isFalse();
		Remboursement r = base.get(ordre);
		assertThat(r.estRembourse()).isTrue();
		assertThat(r.getMotif()).isEqualTo(MOTIF);
		assertThat(r.getMontant()).isEqualByComparingTo("100");
		assertThat(r.getCompteId()).isEqualTo(7L);
		assertThat(r.getNumeroContrat()).isEqualTo(AV);
		assertThat(r.getLe()).isEqualTo(MAINTENANT.toOffsetDateTime());
		verify(alertes, never()).signaler(anyString(), anyString());
	}

	@Test
	@DisplayName("V9 : message reçu deux fois, ou chaîne relancée (nouvel événement pour le même ordre) : un seul "
			+ "remboursement")
	void unSeulRemboursement() {
		UUID ordre = versementLibreSigne();
		UUID evenement = UUID.randomUUID();

		lecteur.recevoir(message(evenement, "OrdreRejete", ordre, "VERSEMENT"));
		lecteur.recevoir(message(evenement, "OrdreRejete", ordre, "VERSEMENT"));
		lecteur.recevoir(message(UUID.randomUUID(), "OrdreRejete", ordre, "VERSEMENT"));

		verify(compte, times(1)).crediter(anyLong(), any());
		verify(mouvements, times(1)).save(any());
	}

	@Test
	@DisplayName("V9 : premier versement de la souscription rejeté → remboursé sur le compte courant de la titulaire")
	void premierVersementRembourse() {
		UUID ordre = UUID.randomUUID();
		when(souscrits.estDuPremierVersement(AV, ordre)).thenReturn(true);

		lecteur.recevoir(message(UUID.randomUUID(), "OrdreRejete", ordre, "VERSEMENT"));

		verify(compte).crediter(10_000L, MAINTENANT.toOffsetDateTime());
		ArgumentCaptor<Mouvement> mouvement = ArgumentCaptor.forClass(Mouvement.class);
		verify(mouvements).save(mouvement.capture());
		assertThat(mouvement.getValue().getLibelle()).isEqualTo("Remboursement versement initial rejeté");
		assertThat(base.get(ordre).estRembourse()).isTrue();
	}

	@Test
	@DisplayName("Contrat de test (rien n'a été débité), rachat ou arbitrage rejeté, ordre exécuté : rien à rembourser")
	void rienARembourser() {
		lecteur.recevoir(message(UUID.randomUUID(), "OrdreRejete", UUID.randomUUID(), "VERSEMENT"));
		lecteur.recevoir(message(UUID.randomUUID(), "OrdreRejete", versementLibreSigne(), "RACHAT"));
		lecteur.recevoir(message(UUID.randomUUID(), "OrdreExecute", versementLibreSigne(), "VERSEMENT"));

		verify(compte, never()).crediter(anyLong(), any());
		verify(mouvements, never()).save(any());
		assertThat(base).isEmpty();
	}

	@Test
	@DisplayName("V9 : remboursement impossible (compte courant inactif ou absent) : « échec » enregistré et alerte à "
			+ "l'équipe, une seule fois")
	void echecAlerteLEquipe() {
		UUID ordre = versementLibreSigne();
		when(compte.isActif()).thenReturn(false);

		lecteur.recevoir(message(UUID.randomUUID(), "OrdreRejete", ordre, "VERSEMENT"));
		lecteur.recevoir(message(UUID.randomUUID(), "OrdreRejete", ordre, "VERSEMENT"));

		verify(compte, never()).crediter(anyLong(), any());
		assertThat(base.get(ordre).getStatut()).isEqualTo(Remboursement.ECHEC);
		verify(alertes, times(1)).signaler(eq(RemboursementVersements.ORIGINE_ALERTE),
				eq("Remboursement automatique impossible (compte courant absent ou inactif) : contrat AV-0001, 100.00 €, "
						+ "à rembourser à la main."));

		UUID sansCompte = UUID.randomUUID();
		when(souscrits.estDuPremierVersement(AV, sansCompte)).thenReturn(true);
		when(comptes.findByCustomerId(CLIENTE)).thenReturn(List.of());
		lecteur.rembourser(sansCompte, AV, new BigDecimal("50"), null);
		assertThat(base.get(sansCompte).getStatut()).isEqualTo(Remboursement.ECHEC);
		assertThat(base.get(sansCompte).getCompteId()).isNull();
	}

	@Test
	@DisplayName("Motif tronqué à 500 caractères ; message incomplet refusé (mis en erreur après 3 essais)")
	void motifLongEtMessageIncomplet() {
		UUID ordre = versementLibreSigne();

		lecteur.rembourser(ordre, AV, new BigDecimal("100.00"), "x".repeat(600));

		assertThat(base.get(ordre).getMotif()).hasSize(500);
		String json = "{\"id\":\"" + UUID.randomUUID() + "\",\"type\":\"OrdreRejete\",\"cle\":\"" + AV
				+ "\",\"date\":\"2026-12-03\",\"version\":2,\"contenu\":{\"type\":\"VERSEMENT\"}}";
		assertThatThrownBy(() -> lecteur.recevoir(new ConsumerRecord<>("t", 0, 0L, AV, json)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("Suivi : ordres du contrat remboursés (pas ceux en échec)")
	void ordresRembourses() {
		UUID ordre = versementLibreSigne();
		lecteur.recevoir(message(UUID.randomUUID(), "OrdreRejete", ordre, "VERSEMENT"));
		UUID echec = UUID.randomUUID();
		base.put(echec, new Remboursement(echec, AV, BigDecimal.TEN, null, Remboursement.ECHEC, null,
				MAINTENANT.toOffsetDateTime()));
		when(remboursements.findByNumeroContrat(AV)).thenAnswer(appel -> List.copyOf(base.values()));

		assertThat(lecteur.rembourses(AV)).containsExactly(ordre);
	}

	@Test
	@DisplayName("Rejeté avant la mise en ligne (alerte D6, remboursé à la main) : relu au premier démarrage, jamais remboursé")
	void reprisD6JamaisRembourse() {
		UUID ordre = UUID.randomUUID();
		base.put(ordre, new Remboursement(ordre, AV, new BigDecimal("100.00"), MOTIF, Remboursement.REPRIS_D6, null,
				MAINTENANT.toOffsetDateTime()));
		when(souscrits.estDuPremierVersement(AV, ordre)).thenReturn(true);

		lecteur.recevoir(message(UUID.randomUUID(), "OrdreRejete", ordre, "VERSEMENT"));

		verify(compte, never()).crediter(anyLong(), any());
		assertThat(base.get(ordre).getStatut()).isEqualTo(Remboursement.REPRIS_D6);
		when(remboursements.findByNumeroContrat(AV)).thenAnswer(appel -> List.copyOf(base.values()));
		assertThat(lecteur.rembourses(AV)).isEmpty();
	}

}
