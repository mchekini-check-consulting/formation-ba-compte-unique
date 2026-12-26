package com.example.compteunique.virement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import com.example.compteunique.beneficiaire.Beneficiaire;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.EvenementSecurite;
import com.example.compteunique.credit.DocumentsImmobiliers.Telechargement;
import com.example.compteunique.credit.FichierDocument.Chiffre;
import com.example.compteunique.credit.FichierDocument.Format;
import com.example.compteunique.credit.FichiersProteges;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.messagerie.Messagerie;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.securite.JournalSecurite;
import com.example.compteunique.virement.DemandeVirement.Statut;
import com.example.compteunique.virement.DemandesVirement.Stockage;
import com.example.compteunique.virement.DemandesVirement.Suites;
import com.example.compteunique.virement.DemandesVirement.Vue;
import com.example.compteunique.virement.SeuilAtteint.Seuil;
import com.example.compteunique.virement.VirementService.Saisie;

/** CU-707 : règles des demandes au conseiller, sans base ; GrosVirementsIT les rejoue contre PostgreSQL. */
class DemandesVirementTest {

	private static final String JETON = "jeton";
	private static final String CLE = "00000000-0000-4000-8000-0000000000c1";
	private static final long ID = 31;
	/** Vendredi 08/01/2027, 10 h à Paris. */
	private static final Clock HORLOGE = Clock.fixed(Instant.parse("2027-01-08T09:00:00Z"), DateMetier.PARIS);
	private static final OffsetDateTime MAINTENANT = OffsetDateTime.now(HORLOGE);

	private final CompteService compteService = mock(CompteService.class);
	private final CompteRepository comptes = mock(CompteRepository.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final VirementService virements = mock(VirementService.class);
	private final SeuilsVirement seuils = mock(SeuilsVirement.class);
	private final DemandeVirementRepository demandes = mock(DemandeVirementRepository.class);
	private final ChangementConseillerRepository changements = mock(ChangementConseillerRepository.class);
	private final JustificatifVirementRepository fichiers = mock(JustificatifVirementRepository.class);
	private final FichiersProteges proteges = mock(FichiersProteges.class);
	private final Messagerie messagerie = mock(Messagerie.class);
	private final JournalSecurite securite = mock(JournalSecurite.class);
	private final JournalRecette recette = mock(JournalRecette.class);
	private final TransactionTemplate transaction = mock(TransactionTemplate.class);
	private final UUID cliente = UUID.randomUUID();
	private final Compte compte = mock(Compte.class);
	private final Beneficiaire beneficiaire = mock(Beneficiaire.class);
	private Saisie saisie;
	private DemandesVirement service;

	@BeforeEach
	void contexte() {
		when(compte.getId()).thenReturn(5L);
		when(compte.getCustomerId()).thenReturn(cliente);
		when(compte.getDossierId()).thenReturn(3L);
		when(beneficiaire.getId()).thenReturn(8L);
		when(beneficiaire.getNomVerifie()).thenReturn("Garage Martin");
		when(beneficiaire.getIban()).thenReturn("FR7699999000019900000000202");
		when(compteService.compteCourant(JETON)).thenReturn(compte);
		when(compteService.compteDe(cliente)).thenReturn(compte);
		when(comptes.verrouiller(5L)).thenReturn(Optional.of(compte));
		Dossier dossier = mock(Dossier.class);
		when(dossier.getEmail()).thenReturn("cliente@example.test");
		when(dossiers.findById(3L)).thenReturn(Optional.of(dossier));
		when(seuils.actif()).thenReturn(true);
		saisie = new Saisie(compte, beneficiaire, 2_290_000, "Voiture");
		when(virements.controler(eq(JETON), any(), any(), any(), any())).thenReturn(saisie);
		seuil(Optional.of(atteint()));
		when(proteges.disponible()).thenReturn(true);
		when(proteges.preparer(any(), anyString(), any()))
				.thenReturn(new Chiffre(Format.PDF, 10, 1, new byte[] { 1 }, new byte[] { 2 }));
		when(transaction.execute(any())).thenAnswer(a -> a.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
		when(demandes.saveAndFlush(any())).thenAnswer(a -> avecId(a.getArgument(0)));
		service = service(100L);
	}

	private DemandesVirement service(Long limiteMo) {
		return new DemandesVirement(compteService, comptes, dossiers, virements, seuils,
				new Stockage(demandes, changements, new JustificatifsVirement(proteges, fichiers, limiteMo), fichiers),
				new Suites(messagerie, securite, recette), 2, transaction, HORLOGE);
	}

	private static SeuilAtteint atteint() {
		return new SeuilAtteint(HttpStatus.UNPROCESSABLE_CONTENT, Seuil.JOUR, 2_290_000, 1_000_000, false);
	}

	private void seuil(Optional<SeuilAtteint> atteint) {
		when(seuils.atteint(anyLong(), anyLong(), any(), any(), anyBoolean())).thenReturn(atteint);
	}

	private static DemandeVirement avecId(DemandeVirement demande) {
		ReflectionTestUtils.setField(demande, "id", ID);
		return demande;
	}

	private DemandeVirement enBase() {
		DemandeVirement demande = avecId(new DemandeVirement(UUID.fromString(CLE), saisie, "Achat", atteint(),
				DemandesVirement.CONSEILLERS.get(0), MAINTENANT.plusDays(4), MAINTENANT));
		when(demandes.verrouiller(ID)).thenReturn(Optional.of(demande));
		when(demandes.findById(ID)).thenReturn(Optional.of(demande));
		when(demandes.existsById(ID)).thenReturn(true);
		when(demandes.existsByIdAndCustomerId(ID, cliente)).thenReturn(true);
		return demande;
	}

	private Vue creer(String motif) {
		return service.creer(JETON, CLE, 8L, "22900", "Voiture", motif, List.of());
	}

	private Vue creerAvecFichier() {
		return service.creer(JETON, CLE, 8L, "22900", "Voiture", " Achat ", List.of(mock(org.springframework.web.multipart.MultipartFile.class)));
	}

	private static void refuse(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, HttpStatus statut, String message) {
		assertThatThrownBy(action).isInstanceOf(DemandeRefusee.class).hasMessage(message)
				.satisfies(e -> assertThat(((DemandeRefusee) e).getStatut()).isEqualTo(statut));
	}

	@Test
	@DisplayName("Demande créée : bloquée, réponse attendue mardi 10 h, IBAN masqué, aucun code SMS")
	void creation() {
		Vue vue = creerAvecFichier();

		assertThat(vue.statut()).isEqualTo(Statut.BLOQUE);
		assertThat(vue.ibanMasque()).isEqualTo("•••• 0202");
		assertThat(vue.motif()).isEqualTo("Achat");
		assertThat(vue.justificatif()).isTrue();
		assertThat(vue.echeance()).isEqualTo(MAINTENANT.plusDays(4));
		verify(fichiers).save(any(JustificatifVirement.class));
		verify(virements, never()).preparerAutorise(any(), any());
	}

	@Test
	@DisplayName("Le même envoi reçu deux fois rend la première demande, sans contrôler ni enregistrer de nouveau")
	void doubleEnvoi() {
		DemandeVirement premiere = enBase();
		when(demandes.findByCustomerIdAndCle(cliente, UUID.fromString(CLE))).thenReturn(Optional.of(premiere));
		when(fichiers.presents(any())).thenReturn(Set.of(ID));
		assertThat(creer("Achat").id()).isEqualTo(ID);

		// Second envoi arrivé pendant le premier : retrouvé une fois le compte verrouillé.
		when(demandes.findByCustomerIdAndCle(cliente, UUID.fromString(CLE))).thenReturn(Optional.empty(), Optional.of(premiere));
		assertThat(creerAvecFichier().id()).isEqualTo(ID);
		verify(demandes, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("Sans motif, sans justificatif, sans clé valable ou interrupteur désactivé : rien n'est enregistré")
	void saisiesRefusees() {
		refuse(() -> creer("  "), HttpStatus.BAD_REQUEST, DemandesVirement.MOTIF_MANQUANT);
		refuse(() -> creer("x".repeat(301)), HttpStatus.BAD_REQUEST, DemandesVirement.MOTIF_TROP_LONG);
		refuse(() -> creer("Achat"), HttpStatus.BAD_REQUEST, JustificatifsVirement.MANQUANT);
		refuse(() -> service.creer(JETON, "abc", 8L, "1", "", "x", null), HttpStatus.BAD_REQUEST, DemandesVirement.CLE_INVALIDE);
		seuil(Optional.empty());
		refuse(() -> creer("Achat"), HttpStatus.CONFLICT, DemandesVirement.PLUS_NECESSAIRE);
		when(seuils.actif()).thenReturn(false);
		refuse(() -> creer("Achat"), HttpStatus.CONFLICT, DemandesVirement.INDISPONIBLE);
		assertThat(service.lister(JETON)).isEmpty();
		verify(demandes, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("Dépôt impossible sans clé, sans limite ou sans place : message clair, rien n'est enregistré")
	void depotImpossible() {
		when(proteges.disponible()).thenReturn(false);
		refuse(this::creerAvecFichier, HttpStatus.SERVICE_UNAVAILABLE, JustificatifsVirement.DEPOT_IMPOSSIBLE);
		when(proteges.disponible()).thenReturn(true);
		assertThat(service.depotPossible()).isTrue();
		assertThat(service(null).depotPossible()).isFalse();
		when(fichiers.placeTotale()).thenReturn(100L * 1024 * 1024 - 5);
		refuse(this::creerAvecFichier, HttpStatus.SERVICE_UNAVAILABLE, JustificatifsVirement.DEPOT_IMPOSSIBLE);
		verify(demandes, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("Annulation : justificatif effacé, code en attente annulé ; la réponse du conseiller arrivée avant gagne")
	void annulation() {
		DemandeVirement demande = enBase();
		assertThat(service.annuler(JETON, ID, Statut.BLOQUE).statut()).isEqualTo(Statut.ANNULE);
		verify(fichiers).effacer(ID);
		verify(virements).annulerEnAttente(demande);
		refuse(() -> service.annuler(JETON, ID, Statut.BLOQUE), HttpStatus.CONFLICT, DemandesVirement.PLUS_ANNULABLE);

		enBase().decider(true, "Vu", MAINTENANT);
		refuse(() -> service.annuler(JETON, ID, Statut.BLOQUE), HttpStatus.CONFLICT, DemandesVirement.DEJA_REPONDU);
		assertThat(service.annuler(JETON, ID, Statut.AUTORISE).statut()).isEqualTo(Statut.ANNULE);
		enBase().decider(false, "Non", MAINTENANT);
		refuse(() -> service.annuler(JETON, ID, Statut.BLOQUE), HttpStatus.CONFLICT, DemandesVirement.DEJA_REPONDU);
	}

	@Test
	@DisplayName("Demande d'une autre cliente : même réponse qu'une demande inconnue, tracée dans le journal de sécurité")
	void autreCliente() {
		enBase();
		when(demandes.existsByIdAndCustomerId(ID, cliente)).thenReturn(false);
		refuse(() -> service.annuler(JETON, ID, Statut.BLOQUE), HttpStatus.NOT_FOUND, DemandesVirement.INTROUVABLE);
		refuse(() -> service.envoyerCode(JETON, ID), HttpStatus.NOT_FOUND, DemandesVirement.INTROUVABLE);
		refuse(() -> service.justificatif(JETON, ID), HttpStatus.NOT_FOUND, DemandesVirement.INTROUVABLE);
		refuse(() -> service.justificatif(JETON, 99L), HttpStatus.NOT_FOUND, DemandesVirement.INTROUVABLE);
		verify(securite, times(3)).enregistrer(any(EvenementSecurite.class));
	}

	@Test
	@DisplayName("Décision : justificatif ouvert d'abord, motif obligatoire, e-mail sans montant ni IBAN, journal de recette")
	void decision() {
		DemandeVirement demande = enBase();
		when(fichiers.findById(ID)).thenReturn(Optional.of(new JustificatifVirement(ID,
				new Chiffre(Format.PDF, 10, 1, new byte[] { 1 }, new byte[] { 2 }), MAINTENANT)));
		Telechargement fichier = new Telechargement("devis.pdf", Format.PDF, new byte[] { 3 });
		when(proteges.lire(any(), any(), eq(1), any(), any())).thenReturn(fichier);

		refuse(() -> service.decider(ID, true, "Vu"), HttpStatus.CONFLICT, DemandesVirement.JUSTIFICATIF_A_OUVRIR);
		refuse(() -> service.decider(ID, true, " "), HttpStatus.BAD_REQUEST, DemandesVirement.MOTIF_DECISION);
		assertThat(service.ouvrirJustificatif(ID)).isEqualTo(fichier);
		assertThat(service.justificatif(JETON, ID)).isEqualTo(fichier);
		service.decider(ID, true, "Facture vue");

		assertThat(demande.getStatut()).isEqualTo(Statut.AUTORISE);
		assertThat(demande.getDecidePar()).isEqualTo("Conseiller fictif 1");
		ArgumentCaptor<String> texte = ArgumentCaptor.forClass(String.class);
		verify(messagerie).envoyerEmail(eq("cliente@example.test"), eq("Votre virement est autorisé"), texte.capture());
		assertThat(texte.getValue()).doesNotContainPattern("\\d").doesNotContain("€", "Martin");
		verify(recette).enregistrer(DemandesVirement.PAGE_TEST, "Demande de virement 31", Statut.BLOQUE,
				"AUTORISE, Conseiller fictif 1");
		refuse(() -> service.decider(ID, false, "Non"), HttpStatus.CONFLICT, DemandesVirement.PLUS_EN_ATTENTE);

		enBase().justificatifOuvert(MAINTENANT);
		service.decider(ID, false, "Facture illisible");
		verify(messagerie).envoyerEmail(any(), eq("Votre virement est refusé"), any());
	}

	@Test
	@DisplayName("La cliente reçoit le motif d'un refus, jamais la note du conseiller sur une autorisation, même annulée ou signée")
	void noteDuConseiller() {
		DemandeVirement autorisee = enBase();
		autorisee.decider(true, "Note interne", MAINTENANT);
		DemandeVirement refusee = enBase();
		refusee.decider(false, "Facture illisible", MAINTENANT);
		when(demandes.findByCustomerIdOrderByIdDesc(cliente)).thenReturn(List.of(autorisee, refusee));
		assertThat(service.lister(JETON)).extracting(Vue::motifDecision).containsExactly(null, "Facture illisible");

		enBase().decider(true, "Note interne", MAINTENANT);
		assertThat(service.annuler(JETON, ID, Statut.AUTORISE).motifDecision()).isNull();
	}

	@Test
	@DisplayName("Délai dépassé : autre conseiller, nouveau délai, justificatif à rouvrir, un e-mail ; rien si déjà traité ou décidé")
	void retard() {
		DemandeVirement demande = enBase();
		when(demandes.enRetard(any())).thenReturn(List.of(ID));
		// Un autre serveur l'a déjà traitée : la date limite n'est plus passée.
		service.traiterRetards();
		verify(changements, never()).save(any());

		demande.justificatifOuvert(MAINTENANT);
		demande.confierA("Conseiller fictif 1", MAINTENANT);
		service.traiterRetards();
		assertThat(demande.getConseiller()).isEqualTo("Conseiller fictif 2");
		assertThat(demande.getEcheance()).isEqualTo(MAINTENANT.plusDays(4));
		assertThat(demande.getJustificatifOuvertLe()).isNull();
		assertThat(demande.getStatut()).isEqualTo(Statut.BLOQUE);
		service.simulerRetard(ID);
		assertThat(demande.getConseiller()).isEqualTo("Conseiller fictif 1");
		verify(changements, times(2)).save(any());
		verify(messagerie, times(2)).envoyerEmail(any(), eq("Votre demande de virement prend plus de temps"), any());

		demande.annuler(MAINTENANT);
		service.traiterRetards();
		refuse(() -> service.simulerRetard(ID), HttpStatus.CONFLICT, DemandesVirement.PLUS_EN_ATTENTE);
		verify(changements, times(2)).save(any());
	}

	@Test
	@DisplayName("Tâche des retards : une panne n'arrête pas l'application")
	void tache() {
		when(demandes.enRetard(any())).thenThrow(new IllegalStateException("panne"));
		new TacheRetardsConseiller(service).verifier();
		verify(messagerie, never()).envoyerEmail(any(), any(), any());
	}

}
