package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.example.compteunique.alertes.AlertesEquipe;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.EvenementSecurite;
import com.example.compteunique.credit.Antivirus.Resultat;
import com.example.compteunique.credit.DocumentImmobilier.Etat;
import com.example.compteunique.credit.DocumentImmobilier.Raison;
import com.example.compteunique.credit.DocumentImmobilier.TypeDocument;
import com.example.compteunique.credit.DocumentRefuse.Refus;
import com.example.compteunique.credit.DocumentsDemandes.Demande;
import com.example.compteunique.credit.DocumentsImmobiliers.AutresBanques;
import com.example.compteunique.credit.DocumentsImmobiliers.EtatAffiche;
import com.example.compteunique.credit.DocumentsImmobiliers.Protection;
import com.example.compteunique.credit.DocumentsImmobiliers.Stockage;
import com.example.compteunique.credit.DocumentsImmobiliers.Vue;
import com.example.compteunique.credit.DocumentsImmobiliers.VueDocument;
import com.example.compteunique.credit.DossierImmobilier.Avancement;
import com.example.compteunique.credit.DossierImmobilier.Bien;
import com.example.compteunique.credit.FichierDocumentRepository.Proprietaire;
import com.example.compteunique.credit.FichierDocumentRepository.Resume;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.securite.JournalSecurite;

// CU-604 : règles des justificatifs, sans base ; DocumentImmobilierIT les rejoue contre PostgreSQL.
class DocumentsImmobiliersTest {

	private static final String JETON = "jeton";
	private static final long ID = 7;
	private static final String IMPOTS = "IMPOTS-0";
	private static final OffsetDateTime QUAND = OffsetDateTime.parse("2026-12-24T10:00:00+01:00");

	private final DossiersImmobiliers acces = mock(DossiersImmobiliers.class);
	private final SituationsDeclarees situations = mock(SituationsDeclarees.class);
	private final DocumentsDemandes demandes = mock(DocumentsDemandes.class);
	private final DossierImmobilierRepository dossiers = mock(DossierImmobilierRepository.class);
	private final DocumentImmobilierRepository documents = mock(DocumentImmobilierRepository.class);
	private final FichierDocumentRepository fichiers = mock(FichierDocumentRepository.class);
	private final AccesDocumentRepository traces = mock(AccesDocumentRepository.class);
	private final JournalSecurite securite = mock(JournalSecurite.class);
	private final AlertesEquipe alertes = mock(AlertesEquipe.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Antivirus antivirus = mock(Antivirus.class);
	private final Compte compte = mock(Compte.class);

	private final UUID cliente = UUID.randomUUID();
	private final DossierImmobilier dossier = new DossierImmobilier(cliente, QUAND);
	private final List<DocumentImmobilier> documentsEnBase = new ArrayList<>();
	private final List<FichierDocument> fichiersEnBase = new ArrayList<>();
	private long prochainId = 1;
	private DocumentsImmobiliers service;

	@BeforeEach
	void contexte() {
		ReflectionTestUtils.setField(dossier, "id", ID);
		projet(Avancement.SIGNE);
		dossier.confirmer(3, QUAND);
		when(acces.compte(JETON)).thenReturn(compte);
		when(compte.getCustomerId()).thenReturn(cliente);
		when(compte.isActif()).thenReturn(true);
		when(situations.version(cliente)).thenReturn(3L);
		when(dateMetier.maintenant()).thenReturn(QUAND.plusDays(10).atZoneSameInstant(DateMetier.PARIS));
		when(dateMetier.aujourdhui()).thenReturn(LocalDate.of(2027, 1, 3));
		when(antivirus.controler(any(), any())).thenReturn(Resultat.AUCUN_VIRUS);
		demander(new Demande(TypeDocument.IMPOTS), new Demande(TypeDocument.PROMESSE));
		base();
		service = service("cle-fictive", antivirus, 500L);
	}

	private void base() {
		when(dossiers.findByIdAndCustomerId(ID, cliente)).thenReturn(Optional.of(dossier));
		when(dossiers.verrouiller(ID, cliente)).thenReturn(Optional.of(dossier));
		when(documents.findByDossierIdOrderById(ID)).thenAnswer(a -> List.copyOf(documentsEnBase));
		when(documents.findByDossierIdAndTypeAndReference(any(), any(), anyLong())).thenAnswer(a -> documentsEnBase.stream()
				.filter(d -> d.getType() == a.getArgument(1) && d.getReference() == a.<Long>getArgument(2)).findFirst());
		when(documents.findById(any())).thenAnswer(a -> documentsEnBase.stream().filter(d -> d.getId().equals(a.getArgument(0))).findFirst());
		when(documents.save(any())).thenAnswer(a -> ajouter(documentsEnBase, a.getArgument(0)));
		doAnswer(a -> documentsEnBase.remove(a.<DocumentImmobilier>getArgument(0))).when(documents).delete(any());
		when(fichiers.save(any())).thenAnswer(a -> ajouter(fichiersEnBase, a.getArgument(0)));
		when(fichiers.findById(any())).thenAnswer(a -> fichiersEnBase.stream().filter(f -> id(f).equals(a.getArgument(0))).findFirst());
		when(fichiers.countByDocumentId(any())).thenAnswer(a -> duDocument(a.getArgument(0)).count());
		when(fichiers.placeDuDossier(ID)).thenAnswer(a -> fichiersEnBase.stream().mapToLong(DocumentsImmobiliersTest::taille).sum());
		when(fichiers.placeTotale()).thenAnswer(a -> fichiersEnBase.stream().mapToLong(DocumentsImmobiliersTest::taille).sum());
		doAnswer(a -> fichiersEnBase.removeAll(duDocument(a.getArgument(0)).toList())).when(fichiers).effacerDuDocument(any());
		doAnswer(a -> fichiersEnBase.removeIf(f -> id(f).equals(a.getArgument(0)))).when(fichiers).effacer(any());
		when(fichiers.resumes(ID)).thenAnswer(a -> fichiersEnBase.stream().map(f -> new Resume(id(f), documentId(f), f.getNom(),
				f.getFormat(), taille(f), f.getVersionCle(), QUAND)).toList());
		when(fichiers.proprietaire(any())).thenAnswer(a -> fichiersEnBase.stream().filter(f -> id(f).equals(a.getArgument(0)))
				.findFirst().map(f -> new Proprietaire(documentId(f), ID, cliente, TypeDocument.IMPOTS)));
	}

	private <T> T ajouter(List<T> table, T ligne) {
		ReflectionTestUtils.setField(ligne, "id", prochainId++);
		table.add(ligne);
		return ligne;
	}

	private Stream<FichierDocument> duDocument(Long documentId) {
		return fichiersEnBase.stream().filter(f -> documentId(f).equals(documentId));
	}

	private static Long id(FichierDocument f) {
		return (Long) ReflectionTestUtils.getField(f, "id");
	}

	private static Long documentId(FichierDocument f) {
		return (Long) ReflectionTestUtils.getField(f, "documentId");
	}

	private static int taille(FichierDocument f) {
		return (int) ReflectionTestUtils.getField(f, "taille");
	}

	private void projet(Avancement avancement) {
		dossier.decrire(new Bien(avancement, null, null, null, null, null, null, null, null));
	}

	private void demander(Demande... liste) {
		when(demandes.lister(any(), any())).thenReturn(List.of(liste));
	}

	private DocumentsImmobiliers service(String cle, Antivirus branche, Long limiteMo) {
		@SuppressWarnings("unchecked")
		ObjectProvider<Antivirus> fourni = mock(ObjectProvider.class);
		when(fourni.getIfAvailable()).thenReturn(branche);
		return new DocumentsImmobiliers(acces, situations, demandes, new Stockage(dossiers, documents, fichiers),
				new ControleFichier(), new Protection(new ChiffrementDocuments("", cle, true), fourni, limiteMo, true),
				new TraceDocuments(traces, securite, dateMetier), alertes, dateMetier,
				new TransactionTemplate(mock(PlatformTransactionManager.class)));
	}

	private static MockMultipartFile fichier(String nom, byte[] contenu) {
		return new MockMultipartFile("fichier", nom, "text/html", contenu);
	}

	private Vue deposer(String cle) {
		return service.deposer(JETON, ID, cle, List.of(fichier("C:\\Documents\\avis\u202e.pdf", FichiersFictifs.pdf())));
	}

	private Refus refus(Consumer<DocumentsImmobiliers> action) {
		DocumentRefuse refus = catchThrowableOfType(DocumentRefuse.class, () -> action.accept(service));
		return refus == null ? null : refus.getRefus();
	}

	private Refus refusDepot(String cle) {
		return refus(s -> deposer(cle));
	}

	private void decider(Etat etat, Raison raison) {
		ReflectionTestUtils.setField(documentsEnBase.get(0), "etat", etat);
		ReflectionTestUtils.setField(documentsEnBase.get(0), "raison", raison);
	}

	private List<String> traces() {
		ArgumentCaptor<AccesDocument> ecrites = ArgumentCaptor.forClass(AccesDocument.class);
		verify(traces, atLeast(0)).save(ecrites.capture());
		return ecrites.getAllValues().stream().map(t -> t.getAcces() + " " + t.getResultat()).toList();
	}

	@Test
	@DisplayName("Dépôt : reçu et daté, nom nettoyé, effacement repoussé, confirmation inchangée ; puis téléchargement et suppression")
	void parcours() {
		Vue avant = service.consulter(JETON, ID);
		assertThat(avant.recus()).isZero();
		assertThat(avant.obligatoires()).isEqualTo(2);
		assertThat(avant.environnementTest()).isTrue();
		assertThat(avant.documents()).extracting(VueDocument::etat).containsOnly(EtatAffiche.A_DEPOSER);
		long version = dossier.getVersion();

		Vue vue = deposer(IMPOTS);
		VueDocument recu = vue.documents().get(0);
		assertThat(recu.etat()).isEqualTo(EtatAffiche.RECU);
		assertThat(recu.le()).isEqualTo(QUAND.plusDays(10));
		assertThat(recu.fichiers()).extracting(DocumentsImmobiliers.VueFichier::nom).containsExactly("avis.pdf");
		assertThat(recu.suppression()).isTrue();
		assertThat(vue.recus()).isEqualTo(1);
		assertThat(vue.complet()).isFalse();
		assertThat(dossier.getEffaceLe()).isEqualTo(LocalDate.of(2027, 7, 3));
		assertThat(dossier.getVersion()).isEqualTo(version);
		assertThat(dossier.estConfirme(3)).isTrue();

		assertThat(deposer("PROMESSE-0").complet()).isTrue();
		long id = recu.fichiers().get(0).id();
		assertThat(service.telecharger(JETON, ID, id)).satisfies(t -> {
			assertThat(t.nom()).isEqualTo("avis.pdf");
			assertThat(t.contenu()).startsWith("%PDF".getBytes(StandardCharsets.US_ASCII));
		});
		assertThat(service.supprimer(JETON, ID, id).documents().get(0).etat()).isEqualTo(EtatAffiche.A_DEPOSER);
		assertThat(documentsEnBase).hasSize(1);
		assertThat(traces()).containsExactly("DEPOT REUSSI", "DEPOT REUSSI", "TELECHARGEMENT REUSSI", "SUPPRESSION REUSSI");
	}

	@Test
	@DisplayName("Virus, antivirus en panne ou indisponible, fichier refusé : rien n'est enregistré, la raison est tracée")
	void refusDuFichier() throws IOException {
		when(antivirus.controler(any(), any())).thenReturn(Resultat.VIRUS_TROUVE, Resultat.INDISPONIBLE)
				.thenThrow(new IllegalStateException("panne"));
		assertThat(refusDepot(IMPOTS)).isEqualTo(Refus.VIRUS);
		assertThat(refusDepot(IMPOTS)).isEqualTo(Refus.ANTIVIRUS_INDISPONIBLE);
		assertThat(refusDepot(IMPOTS)).isEqualTo(Refus.ANTIVIRUS_INDISPONIBLE);
		MockMultipartFile vide = fichier("a.pdf", new byte[0]);
		assertThat(refus(s -> s.deposer(JETON, ID, IMPOTS, List.of(vide)))).isEqualTo(Refus.VIDE);
		assertThat(refus(s -> s.deposer(JETON, ID, IMPOTS, List.of(vide, vide)))).isEqualTo(Refus.UN_SEUL_FICHIER);
		assertThat(refus(s -> s.deposer(JETON, ID, IMPOTS, null))).isEqualTo(Refus.UN_SEUL_FICHIER);
		MultipartFile coupe = mock(MultipartFile.class);
		when(coupe.getBytes()).thenThrow(new IOException("coupé"));
		assertThat(refus(s -> s.deposer(JETON, ID, IMPOTS, List.of(coupe)))).isEqualTo(Refus.ABIME);
		when(coupe.getSize()).thenReturn(10L * 1024 * 1024 + 1);
		assertThat(refus(s -> s.deposer(JETON, ID, IMPOTS, List.of(coupe)))).isEqualTo(Refus.TROP_LOURD);
		assertThat(documentsEnBase).isEmpty();
		assertThat(fichiersEnBase).isEmpty();
		assertThat(traces()).startsWith("DEPOT VIRUS", "DEPOT ANTIVIRUS_INDISPONIBLE").hasSize(8);
	}

	@Test
	@DisplayName("Sans clé, sans antivirus ou sans limite totale : aucun dépôt, message affiché avant même d'essayer")
	void protectionIncomplete() {
		for (DocumentsImmobiliers incomplet : List.of(service("", antivirus, 500L), service("cle-fictive", null, 500L),
				service("cle-fictive", antivirus, null))) {
			service = incomplet;
			assertThat(refusDepot(IMPOTS)).isEqualTo(Refus.DEPOT_INDISPONIBLE);
			Vue vue = service.consulter(JETON, ID);
			assertThat(vue.messageDepot()).isEqualTo("Le dépôt est indisponible pour le moment. Réessayez plus tard.");
			assertThat(vue.documents()).noneMatch(VueDocument::depot);
		}
		assertThat(fichiersEnBase).isEmpty();
	}

	@Test
	@DisplayName("Compte clôturé ou informations à confirmer : télécharger et supprimer seulement")
	void lectureSeule() {
		long id = deposer(IMPOTS).documents().get(0).fichiers().get(0).id();
		when(situations.version(cliente)).thenReturn(4L);
		assertThat(refusDepot(IMPOTS)).isEqualTo(Refus.A_CONFIRMER);
		assertThat(refus(s -> s.declarerAutresBanques(JETON, ID, new AutresBanques(true)))).isEqualTo(Refus.A_CONFIRMER);
		when(compte.isActif()).thenReturn(false);
		assertThat(refusDepot(IMPOTS)).isEqualTo(Refus.COMPTE_CLOTURE);
		assertThat(service.consulter(JETON, ID).choixComptesPossible()).isFalse();
		assertThat(service.telecharger(JETON, ID, id).contenu()).isNotEmpty();
		service.supprimer(JETON, ID, id);
		assertThat(fichiersEnBase).isEmpty();
	}

	@Test
	@DisplayName("5 fichiers au plus ; accepté : ni ajout ni suppression")
	void cinqFichiers() {
		for (int i = 0; i < 5; i++) {
			deposer(IMPOTS);
		}
		assertThat(service.consulter(JETON, ID).documents().get(0).depot()).isFalse();
		assertThat(refusDepot(IMPOTS)).isEqualTo(Refus.NOMBRE_MAX);
		decider(Etat.ACCEPTE, null);
		VueDocument accepte = service.consulter(JETON, ID).documents().get(0);
		assertThat(accepte.etat()).isEqualTo(EtatAffiche.ACCEPTE);
		assertThat(accepte.depot() || accepte.suppression()).isFalse();
		assertThat(refusDepot(IMPOTS)).isEqualTo(Refus.ACCEPTE);
		assertThat(refus(s -> s.supprimer(JETON, ID, id(fichiersEnBase.get(0))))).isEqualTo(Refus.ACCEPTE);
	}

	@Test
	@DisplayName("À remplacer : les anciens fichiers restent si le nouveau est refusé, et partent tous s'il est enregistré")
	void remplacement() {
		deposer(IMPOTS);
		deposer(IMPOTS);
		decider(Etat.A_REMPLACER, Raison.ILLISIBLE);
		assertThat(service.consulter(JETON, ID).documents().get(0).raison()).isEqualTo("Le document est illisible.");
		assertThat(refus(s -> s.supprimer(JETON, ID, id(fichiersEnBase.get(0))))).isEqualTo(Refus.A_REMPLACER);
		when(antivirus.controler(any(), any())).thenReturn(Resultat.VIRUS_TROUVE, Resultat.AUCUN_VIRUS);
		assertThat(refusDepot(IMPOTS)).isEqualTo(Refus.VIRUS);
		assertThat(fichiersEnBase).hasSize(2);
		assertThat(documentsEnBase.get(0).getEtat()).isEqualTo(Etat.A_REMPLACER);

		// Place : les fichiers qui partent ne comptent plus.
		fichiersEnBase.forEach(f -> ReflectionTestUtils.setField(f, "taille", 50 * 1024 * 1024));
		VueDocument remplace = deposer(IMPOTS).documents().get(0);
		assertThat(remplace.etat()).isEqualTo(EtatAffiche.RECU);
		assertThat(remplace.raison()).isNull();
		assertThat(fichiersEnBase).hasSize(1);
		assertThat(traces()).endsWith("REMPLACEMENT VIRUS", "REMPLACEMENT REUSSI");
	}

	@Test
	@DisplayName("100 Mo par dossier, puis limite totale : refusés, et l'équipe est alertée avec le jour dans le message")
	void place() {
		deposer(IMPOTS);
		ReflectionTestUtils.setField(fichiersEnBase.get(0), "taille", 100 * 1024 * 1024);
		assertThat(refusDepot("PROMESSE-0")).isEqualTo(Refus.PLACE_DOSSIER);
		verify(alertes, never()).signalerUneFois(any(), any());
		ReflectionTestUtils.setField(fichiersEnBase.get(0), "taille", 1024 * 1024);
		service = service("cle-fictive", antivirus, 1L);
		assertThat(refusDepot("PROMESSE-0")).isEqualTo(Refus.LIMITE_TOTALE);
		assertThat(Refus.LIMITE_TOTALE.message).isEqualTo("Le dépôt est indisponible pour le moment. Réessayez plus tard.");
		verify(alertes).signalerUneFois(eq("Documents du prêt immobilier"), contains("03/01/2027"));
		assertThat(fichiersEnBase).hasSize(1);
	}

	@Test
	@DisplayName("Document devenu inutile : « n'est plus demandé », supprimable même accepté ; redemandé, il retrouve son état")
	void plusDemande() {
		deposer(IMPOTS);
		decider(Etat.ACCEPTE, null);
		demander(new Demande(TypeDocument.PROMESSE));
		Vue vue = service.consulter(JETON, ID);
		assertThat(vue.obligatoires()).isEqualTo(1);
		assertThat(vue.recus()).isZero();
		VueDocument inutile = vue.documents().get(1);
		assertThat(inutile.etat()).isEqualTo(EtatAffiche.PLUS_DEMANDE);
		assertThat(inutile.titre()).isEqualTo("Avis d'imposition");
		assertThat(inutile.suppression()).isTrue();
		assertThat(refusDepot(IMPOTS)).isEqualTo(Refus.PLUS_DEMANDE);
		demander(new Demande(TypeDocument.IMPOTS));
		assertThat(service.consulter(JETON, ID).documents().get(0).etat()).isEqualTo(EtatAffiche.ACCEPTE);
		demander();
		service.supprimer(JETON, ID, id(fichiersEnBase.get(0)));
		assertThat(documentsEnBase).isEmpty();
	}

	@Test
	@DisplayName("Recette : « n'est plus demandé », un seul texte ; deux salaires ou crédits retirés ont un titre différent")
	void retires() {
		demander(new Demande(TypeDocument.SALAIRE, 12, "Salaire 1", ""), new Demande(TypeDocument.SALAIRE, 13, "Salaire 2", ""),
				new Demande(TypeDocument.CREDIT, 5, "Crédit 1", ""), new Demande(TypeDocument.CREDIT, 6, "Crédit 2", ""),
				new Demande(TypeDocument.EPARGNE, 9, "Épargne", ""), new Demande(TypeDocument.IMPOTS));
		for (String cle : List.of("SALAIRE-13", "SALAIRE-12", "CREDIT-5", "CREDIT-6", "EPARGNE-9", IMPOTS)) {
			deposer(cle);
		}
		demander(new Demande(TypeDocument.IMPOTS));
		List<VueDocument> vus = service.consulter(JETON, ID).documents();
		assertThat(vus.get(0).utilite()).isNotBlank();
		assertThat(vus.subList(1, 6)).allSatisfy(d -> {
			assertThat(d.aFournir()).isEqualTo("Ce document n'est plus utile pour votre dossier. Vous pouvez le supprimer.");
			assertThat(d.utilite()).isNull();
			assertThat(d.suppression()).isTrue();
		}).extracting(VueDocument::titre).containsExactly("Bulletins de salaire : salaire retiré 1",
				"Bulletins de salaire : salaire retiré 2", "Tableau de remboursement : crédit retiré 1",
				"Tableau de remboursement : crédit retiré 2", "Relevé d'épargne");
	}

	@Test
	@DisplayName("« Je cherche » : documents du logement plus tard ; déjà déposés, ils sont gardés, sans ajout, et le dossier n'est pas complet")
	void jeCherche() {
		deposer("PROMESSE-0");
		deposer(IMPOTS);
		projet(Avancement.JE_CHERCHE);
		demander(new Demande(TypeDocument.IMPOTS), new Demande(TypeDocument.OFFRE));
		Vue vue = service.consulter(JETON, ID);
		assertThat(vue.documents()).extracting(VueDocument::etat).containsExactly(EtatAffiche.RECU, EtatAffiche.PLUS_TARD,
				EtatAffiche.RECU);
		assertThat(vue.documents().get(2).depot()).isFalse();
		assertThat(vue.documents().get(2).suppression()).isTrue();
		assertThat(refusDepot("PROMESSE-0")).isEqualTo(Refus.PLUS_TARD);
		demander(new Demande(TypeDocument.IMPOTS));
		assertThat(service.consulter(JETON, ID).complet()).isFalse();
		decider(Etat.A_REMPLACER, Raison.INCOMPLET);
		assertThat(service.consulter(JETON, ID).documents().get(1).suppression()).isTrue();
	}

	@Test
	@DisplayName("Autre cliente : introuvable, tentative tracée et gardée dans le journal de sécurité ; numéro inconnu : introuvable")
	void autreCliente() {
		long id = deposer(IMPOTS).documents().get(0).fichiers().get(0).id();
		when(dossiers.existsById(8L)).thenReturn(true);
		assertThat(refus(s -> s.consulter(JETON, 8))).isEqualTo(Refus.INTROUVABLE);
		assertThat(refus(s -> s.consulter(JETON, 9))).isEqualTo(Refus.INTROUVABLE);
		when(fichiers.proprietaire(99L)).thenReturn(Optional.of(new Proprietaire(5L, 8L, UUID.randomUUID(), TypeDocument.IMPOTS)));
		assertThat(refus(s -> s.telecharger(JETON, ID, 99))).isEqualTo(Refus.INTROUVABLE);
		assertThat(refus(s -> s.supprimer(JETON, ID, 1234))).isEqualTo(Refus.INTROUVABLE);
		assertThat(refus(s -> s.telecharger(JETON, 9, id))).isEqualTo(Refus.INTROUVABLE);
		assertThat(traces()).containsExactly("DEPOT REUSSI", "CONSULTATION INTROUVABLE", "TELECHARGEMENT INTROUVABLE");
		ArgumentCaptor<EvenementSecurite> journal = ArgumentCaptor.forClass(EvenementSecurite.class);
		verify(securite, times(2)).enregistrer(journal.capture());
		assertThat(journal.getValue().getEvenement()).isEqualTo(EvenementSecurite.ACCES_DOCUMENT_REFUSE);
		for (String faux : new String[] { "RIEN-0", "IMPOTS", "IMPOTS-x", "" }) {
			assertThat(refusDepot(faux)).isEqualTo(Refus.INTROUVABLE);
		}
	}

	@Test
	@DisplayName("Aucun compte dans une autre banque ; interrupteur désactivé : rien n'est lu ; clé retirée : nom absent, téléchargement refusé")
	void autresCas() {
		assertThat(service.declarerAutresBanques(JETON, ID, new AutresBanques(true)).aucunCompteAilleurs()).isTrue();
		assertThat(service.declarerAutresBanques(JETON, ID, new AutresBanques(null)).aucunCompteAilleurs()).isFalse();

		long id = service.deposer(JETON, ID, IMPOTS, List.of(fichier("photo.png", FichiersFictifs.image("jpg", 30, 20)))).documents()
				.get(0).fichiers().get(0).id();
		assertThat(service.telecharger(JETON, ID, id).nom()).isEqualTo("photo.jpg");
		service = service("autre-cle-fictive", antivirus, 500L);
		assertThat(service.consulter(JETON, ID).documents().get(0).fichiers().get(0).nom()).isNull();
		assertThat(refus(s -> s.telecharger(JETON, ID, id))).isEqualTo(Refus.ILLISIBLE);

		when(acces.compte(JETON)).thenThrow(new DemandeRefusee(HttpStatus.CONFLICT, DossiersImmobiliers.INDISPONIBLE));
		assertThat(catchThrowableOfType(DemandeRefusee.class, () -> service.telecharger(JETON, ID, id))).isNotNull();
	}

}
