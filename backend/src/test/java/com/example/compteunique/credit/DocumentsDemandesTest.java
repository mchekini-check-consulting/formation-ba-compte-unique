package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.compte.Compte;
import com.example.compteunique.credit.CreditDeclare.TypeCredit;
import com.example.compteunique.credit.DocumentImmobilier.TypeDocument;
import com.example.compteunique.credit.DocumentsDemandes.Demande;
import com.example.compteunique.credit.DossierImmobilier.Avancement;
import com.example.compteunique.credit.DossierImmobilier.Bien;
import com.example.compteunique.credit.DossierImmobilier.Cout;
import com.example.compteunique.credit.DossierImmobilier.NatureBien;
import com.example.compteunique.credit.DossierImmobilier.OrigineApport;
import com.example.compteunique.credit.EpargneDeclaree.TypeEpargne;
import com.example.compteunique.credit.SituationDeclaree.Contrat;
import com.example.compteunique.credit.SituationDeclaree.Salaire;
import com.example.compteunique.credit.SituationsDeclarees.AJustifier;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;

// CU-604 : documents demandés selon le projet et la situation (exemples du PO).
class DocumentsDemandesTest {

	private static final LocalDate JOUR = LocalDate.of(2026, 12, 24);
	private static final Salaire CDI = new Salaire(4L, new BigDecimal("4500"), Contrat.CDI, LocalDate.of(2019, 9, 2));

	private final SituationsDeclarees situations = mock(SituationsDeclarees.class);
	private final DossierRepository ouvertures = mock(DossierRepository.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Compte compte = mock(Compte.class);
	private final Dossier ouverture = mock(Dossier.class);
	private final DocumentsDemandes demandes = new DocumentsDemandes(situations, ouvertures, dateMetier);
	private final DossierImmobilier dossier = new DossierImmobilier(UUID.randomUUID(),
			OffsetDateTime.parse("2026-12-24T10:00:00+01:00"));

	@BeforeEach
	void contexte() {
		when(dateMetier.aujourdhui()).thenReturn(JOUR);
		when(compte.getDossierId()).thenReturn(3L);
		when(ouvertures.findById(3L)).thenReturn(Optional.of(ouverture));
		situation(List.of(), false);
	}

	private void situation(List<Salaire> salaires, boolean independante) {
		when(situations.aJustifier(any())).thenReturn(
				new AJustifier(salaires, independante, false, false, false, List.of(), List.of()));
	}

	private void projet(Avancement avancement, NatureBien nature, String travaux) {
		dossier.decrire(new Bien(avancement, nature, null, null, null, null, null, null, null));
		dossier.chiffrer(new Cout(null, travaux == null ? null : new BigDecimal(travaux), null, null, null), null);
	}

	private List<TypeDocument> types() {
		return demandes.lister(dossier, compte).stream().map(Demande::type).toList();
	}

	private String titre(TypeDocument type) {
		return demandes.lister(dossier, compte).stream().filter(d -> d.type() == type).findFirst().orElseThrow().titre();
	}

	@Test
	@DisplayName("Salariée, bien ancien avec travaux, promesse signée")
	void salariee() {
		situation(List.of(CDI), false);
		projet(Avancement.SIGNE, NatureBien.ANCIEN, "20000");
		assertThat(types()).containsExactly(TypeDocument.SALAIRE, TypeDocument.IMPOTS, TypeDocument.RELEVES_BANCAIRES,
				TypeDocument.PROMESSE, TypeDocument.DEVIS, TypeDocument.DIAGNOSTIC);
		assertThat(titre(TypeDocument.PROMESSE)).isEqualTo("Promesse de vente");
		assertThat(demandes.lister(dossier, compte).get(0)).extracting(Demande::reference, Demande::titre, Demande::aFournir)
				.containsExactly(4L, "Bulletins de salaire : salaire 1 (CDI)", "Vos 3 derniers bulletins de salaire");
	}

	@Test
	@DisplayName("Indépendante, bien sur plan : bilans et contrat de réservation, ni bulletin ni diagnostic")
	void independante() {
		situation(List.of(), true);
		projet(Avancement.SIGNE, NatureBien.SUR_PLAN, "0");
		assertThat(types()).containsExactly(TypeDocument.INDEPENDANT, TypeDocument.IMPOTS, TypeDocument.RELEVES_BANCAIRES,
				TypeDocument.PROMESSE);
		assertThat(titre(TypeDocument.PROMESSE)).isEqualTo("Contrat de réservation");
		projet(Avancement.SIGNE, NatureBien.NEUF, null);
		assertThat(titre(TypeDocument.PROMESSE)).isEqualTo("Promesse de vente ou contrat de réservation");
	}

	@Test
	@DisplayName("Pièce d'identité : demandée seulement si celle de la banque a expiré")
	void piece() {
		projet(Avancement.OFFRE_ACCEPTEE, NatureBien.NEUF, null);
		assertThat(types()).doesNotContain(TypeDocument.PIECE_IDENTITE).contains(TypeDocument.OFFRE);
		when(ouverture.pieceExpireeLe(JOUR)).thenReturn(true);
		assertThat(types()).contains(TypeDocument.PIECE_IDENTITE);
	}

	@Test
	@DisplayName("Toutes les autres demandes : revenus, crédits, épargne, apport, construction avec travaux ; aucun compte ailleurs")
	void toutes() {
		CreditDeclare auto = new CreditDeclare(null, new CreditDeclare.Contenu(TypeCredit.AUTO, null, null, null, "Banque A"));
		CreditDeclare reserve = new CreditDeclare(null, new CreditDeclare.Contenu(TypeCredit.RENOUVELABLE, null, null, null, null));
		EpargneDeclaree livret = new EpargneDeclaree(null, new EpargneDeclaree.Contenu(TypeEpargne.LIVRET, null));
		ReflectionTestUtils.setField(auto, "id", 5L);
		ReflectionTestUtils.setField(reserve, "id", 6L);
		ReflectionTestUtils.setField(livret, "id", 9L);
		when(situations.aJustifier(any()))
				.thenReturn(new AJustifier(List.of(), false, true, true, true, List.of(auto, reserve), List.of(livret)));
		projet(Avancement.JE_CHERCHE, NatureBien.CONSTRUCTION, "1");
		dossier.financer(BigDecimal.TEN, Set.of(OrigineApport.values()), 20);
		dossier.declarerAucunCompteAilleurs(true);
		assertThat(types()).containsExactly(TypeDocument.PENSION_RECUE, TypeDocument.LOYERS_RECUS, TypeDocument.PENSION_VERSEE,
				TypeDocument.IMPOTS, TypeDocument.CREDIT, TypeDocument.CREDIT, TypeDocument.EPARGNE, TypeDocument.DONATION,
				TypeDocument.VENTE, TypeDocument.AUTRE_APPORT, TypeDocument.OFFRE, TypeDocument.DEVIS, TypeDocument.CONSTRUCTION);
		assertThat(demandes.lister(dossier, compte)).extracting(Demande::titre, Demande::aFournir)
				.contains(tuple("Tableau de remboursement : crédit auto, Banque A",
						"Le tableau de remboursement de ce crédit"),
						tuple("Relevé : crédit renouvelable", "Le dernier relevé de ce crédit"));
	}

}
