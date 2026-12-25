package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.Antivirus.Resultat;
import com.example.compteunique.credit.DocumentImmobilier.Etat;
import com.example.compteunique.credit.DocumentImmobilier.Raison;
import com.example.compteunique.credit.DocumentImmobilier.TypeDocument;
import com.example.compteunique.credit.OutilsDocumentsController.Choix;
import com.example.compteunique.credit.OutilsDocumentsController.Decision;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.messagerie.Messagerie;
import com.example.compteunique.recette.JournalRecette;

// CU-619 : outils de test des justificatifs, sans base ; DocumentImmobilierIT les rejoue contre PostgreSQL.
class OutilsDocumentsTest {

	private static final String PAGE = "/test/documents-pret-immobilier";
	private static final OffsetDateTime QUAND = OffsetDateTime.parse("2026-12-24T10:00:00+01:00");

	private final DossierImmobilierRepository dossiers = mock(DossierImmobilierRepository.class);
	private final DocumentImmobilierRepository documents = mock(DocumentImmobilierRepository.class);
	private final ScenarioAntivirusRepository choix = mock(ScenarioAntivirusRepository.class);
	private final CompteService comptes = mock(CompteService.class);
	private final DossierRepository ouvertures = mock(DossierRepository.class);
	private final Messagerie messagerie = mock(Messagerie.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final UUID cliente = UUID.randomUUID();
	private final DossierImmobilier dossier = new DossierImmobilier(cliente, QUAND);
	private final DocumentImmobilier document = new DocumentImmobilier(7L, TypeDocument.SALAIRE, 12, QUAND);
	private final ScenariosAntivirus scenarios = new ScenariosAntivirus(choix, dossiers, comptes, journal, dateMetier);
	private final OutilsDocumentsController page = new OutilsDocumentsController(scenarios,
			new OutilsDocuments(dossiers, documents, comptes, ouvertures, messagerie, journal, dateMetier), comptes);

	@BeforeEach
	void contexte() {
		ReflectionTestUtils.setField(dossier, "id", 7L);
		ReflectionTestUtils.setField(document, "id", 3L);
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(cliente);
		when(compte.getDossierId()).thenReturn(1L);
		when(comptes.compteParIdentifiant("12345678")).thenReturn(compte);
		when(comptes.identifiantMasque(cliente)).thenReturn("12****78");
		when(dateMetier.maintenant()).thenReturn(LocalDateTime.of(2026, 12, 25, 10, 0).atZone(DateMetier.PARIS));
		when(dossiers.findByCustomerIdOrderByIdDesc(cliente)).thenReturn(List.of(dossier));
		when(dossiers.verrouiller(7L, cliente)).thenReturn(Optional.of(dossier));
		when(documents.findByDossierIdOrderById(7L)).thenReturn(List.of(document));
		when(documents.dossierDuDocument(3)).thenReturn(Optional.of(7L));
		when(documents.findById(3L)).thenReturn(Optional.of(document));
		Dossier ouverture = mock(Dossier.class);
		when(ouverture.getEmail()).thenReturn("cliente@example.test");
		when(ouvertures.findById(1L)).thenReturn(Optional.of(ouverture));
	}

	@Test
	@DisplayName("« À remplacer » : raison gardée, e-mail sans détail, journal « simulé » ; une seule décision par dépôt")
	void aRemplacer() {
		assertThat(page.decider(3, new Decision("12345678", false, Raison.TROP_ANCIEN)).get(0).documents().get(0)).satisfies(d -> {
			assertThat(d.type()).isEqualTo("Bulletins de salaire n° 12");
			assertThat(d.etat()).isEqualTo(Etat.A_REMPLACER);
			assertThat(d.raison()).isEqualTo(Raison.TROP_ANCIEN);
		});
		verify(messagerie).envoyerEmail("cliente@example.test", "Un document est à remplacer dans votre espace", OutilsDocuments.TEXTE);
		assertThat(OutilsDocuments.TEXTE).doesNotContainIgnoringCase("salaire").doesNotContain("12");
		verify(journal).enregistrer(PAGE, "Décision simulée : Bulletins de salaire n° 12, dossier 7, cliente 12****78", Etat.RECU,
				"A_REMPLACER (TROP_ANCIEN)");
		refus(HttpStatus.CONFLICT, 3, new Decision("12345678", true, null));
	}

	@Test
	@DisplayName("« Accepté » : sans raison ni e-mail")
	void accepte() {
		page.decider(3, new Decision("12345678", true, Raison.ILLISIBLE));
		assertThat(document.getEtat()).isEqualTo(Etat.ACCEPTE);
		assertThat(document.getRaison()).isNull();
		assertThat(page.documents("12345678").get(0).id()).isEqualTo(7);
		verify(messagerie, never()).envoyerEmail(any(), any(), any());
		verify(journal).enregistrer(PAGE, "Décision simulée : Bulletins de salaire n° 12, dossier 7, cliente 12****78", Etat.RECU, Etat.ACCEPTE);
	}

	@Test
	@DisplayName("Raison absente, document inconnu ou d'une autre cliente : refusé, rien n'est changé")
	void refuses() {
		refus(HttpStatus.BAD_REQUEST, 3, new Decision("12345678", false, null));
		refus(HttpStatus.NOT_FOUND, 4, new Decision("12345678", true, null));
		when(documents.dossierDuDocument(3)).thenReturn(Optional.of(8L));
		refus(HttpStatus.NOT_FOUND, 3, new Decision("12345678", true, null));
		assertThat(document.getEtat()).isEqualTo(Etat.RECU);
		verify(journal, never()).enregistrer(any(), any(), any(), any());
		assertThat(page.refus(new DemandeRefusee(HttpStatus.CONFLICT, "x")).getBody().message()).isEqualTo("x");
		assertThat(page.inconnue().getBody().message()).isEqualTo(CompteService.CLIENTE_INCONNUE);
		when(comptes.compteParIdentifiant("0")).thenThrow(new CompteInaccessibleException());
		assertThatThrownBy(() -> page.lire("0")).isInstanceOf(CompteInaccessibleException.class);
	}

	private void refus(HttpStatus statut, long id, Decision decision) {
		assertThatThrownBy(() -> page.decider(id, decision)).isInstanceOfSatisfying(DemandeRefusee.class,
				r -> assertThat(r.getStatut()).isEqualTo(statut));
	}

	@Test
	@DisplayName("Antivirus simulé : le résultat choisi sert une fois, puis « aucun virus » ; chaque changement est au journal")
	void antivirus() {
		AntivirusSimule antivirus = new AntivirusSimule(scenarios);
		assertThat(antivirus.controler(cliente, new byte[0])).isEqualTo(Resultat.AUCUN_VIRUS);
		verify(journal, never()).enregistrer(any(), any(), any(), any());

		assertThat(page.choisir(new Choix("12345678", Resultat.VIRUS_TROUVE)).resultat()).isEqualTo(Resultat.VIRUS_TROUVE);
		verify(choix).save(any());
		when(choix.findById(cliente)).thenReturn(Optional.of(new ScenarioAntivirus(cliente, Resultat.VIRUS_TROUVE, QUAND)));
		assertThat(page.lire("12345678").resultat()).isEqualTo(Resultat.VIRUS_TROUVE);
		assertThat(antivirus.controler(cliente, new byte[0])).isEqualTo(Resultat.VIRUS_TROUVE);
		verify(choix).deleteById(cliente);
		String objet = "Antivirus simulé, prochain contrôle : cliente 12****78, dossier 7";
		verify(journal).enregistrer("/test/scenarios", objet, Resultat.AUCUN_VIRUS, Resultat.VIRUS_TROUVE);
		verify(journal).enregistrer("/test/scenarios", objet, Resultat.VIRUS_TROUVE, Resultat.AUCUN_VIRUS);

		when(dossiers.findByCustomerIdOrderByIdDesc(cliente)).thenReturn(List.of());
		page.choisir(new Choix("12345678", Resultat.AUCUN_VIRUS));
		verify(journal).enregistrer("/test/scenarios", "Antivirus simulé, prochain contrôle : cliente 12****78, dossier aucun",
				Resultat.VIRUS_TROUVE, Resultat.AUCUN_VIRUS);
		assertThatThrownBy(() -> page.choisir(new Choix("12345678", null))).isInstanceOf(DemandeRefusee.class);
	}

}
