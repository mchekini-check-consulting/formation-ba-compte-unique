package com.example.compteunique.virement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.Beneficiaire;
import com.example.compteunique.beneficiaire.BeneficiaireService;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.DocumentsImmobiliers.Telechargement;
import com.example.compteunique.credit.FichierDocument.Format;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.virement.OutilsVirementsController.Decision;
import com.example.compteunique.virement.OutilsVirementsController.Fictif;
import com.example.compteunique.virement.SeuilAtteint.Seuil;
import com.example.compteunique.virement.VirementsFictifs.Totaux;

/** CU-707 : /test/virements-a-valider, réponse du conseiller et virements passés fictifs. */
class OutilsVirementsTest {

	private static final String IDENTIFIANT = "TEST-CLIENTE-A";
	private static final LocalDateTime LE = LocalDateTime.of(2026, 12, 14, 10, 0);

	private final CompteService comptes = mock(CompteService.class);
	private final BeneficiaireService beneficiaires = mock(BeneficiaireService.class);
	private final VirementRepository virements = mock(VirementRepository.class);
	private final SeuilsVirement seuils = mock(SeuilsVirement.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final DemandesVirement demandes = mock(DemandesVirement.class);
	private final Compte compte = mock(Compte.class);
	private final Beneficiaire beneficiaire = mock(Beneficiaire.class);
	private final UUID cliente = UUID.randomUUID();
	private final OutilsVirementsController page = new OutilsVirementsController(demandes,
			new VirementsFictifs(comptes, beneficiaires, virements, seuils, journal), comptes);

	@BeforeEach
	void contexte() {
		when(compte.getId()).thenReturn(5L);
		when(compte.getCustomerId()).thenReturn(cliente);
		when(beneficiaire.getId()).thenReturn(8L);
		when(beneficiaire.getNomVerifie()).thenReturn("Garage");
		when(beneficiaire.getIban()).thenReturn("DE89370400440532013000");
		when(comptes.compteParIdentifiant(IDENTIFIANT)).thenReturn(compte);
		when(comptes.identifiantMasque(cliente)).thenReturn("•••••678");
		when(beneficiaires.premierActif(cliente)).thenReturn(Optional.of(beneficiaire));
	}

	@Test
	@DisplayName("Virement fictif : marqué en base, écrit au journal de recette, compté dans les totaux")
	void ajouter() {
		when(virements.countByCompteIdAndFictifTrue(5L)).thenReturn(1L);
		when(seuils.total(eq(Seuil.MOIS), eq(5L), any())).thenReturn(4_500_000L);

		assertThat(page.ajouter(new Fictif(IDENTIFIANT, LE, "45000"))).isEqualTo(new Totaux(1, 0, 0, 4_500_000));

		ArgumentCaptor<Virement> ajoute = ArgumentCaptor.forClass(Virement.class);
		verify(virements).saveAndFlush(ajoute.capture());
		assertThat(ajoute.getValue().isFictif()).isTrue();
		assertThat(ajoute.getValue().getStatut()).isEqualTo(Virement.EXECUTE);
		assertThat(ajoute.getValue().getExecuteLe()).isEqualTo(OffsetDateTime.parse("2026-12-14T10:00:00+01:00"));
		verify(compte, never()).debiter(org.mockito.ArgumentMatchers.anyLong(), any());
		verify(journal).enregistrer(eq(DemandesVirement.PAGE_TEST), eq("Virements fictifs, cliente •••••678"), any(), any());
	}

	@Test
	@DisplayName("Montant invalide, date absente ou future, cliente sans bénéficiaire : rien n'est ajouté")
	void refus() {
		assertThatThrownBy(() -> page.ajouter(new Fictif(IDENTIFIANT, LE, "abc"))).hasMessage(VirementService.MONTANT_INVALIDE);
		assertThatThrownBy(() -> page.ajouter(new Fictif(IDENTIFIANT, null, "1"))).hasMessage(VirementsFictifs.DATE_FUTURE);
		assertThatThrownBy(() -> page.ajouter(new Fictif(IDENTIFIANT, LocalDateTime.now().plusDays(2), "1")))
				.hasMessage(VirementsFictifs.DATE_FUTURE);
		when(beneficiaires.premierActif(cliente)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> page.ajouter(new Fictif(IDENTIFIANT, LE, "1")))
				.hasMessage(VirementsFictifs.SANS_BENEFICIAIRE);
		verify(virements, never()).saveAndFlush(any());
		assertThat(page.refus(new DemandeRefusee(HttpStatus.CONFLICT, "x")).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(page.inconnue().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	@DisplayName("« Effacer » : seulement les virements fictifs de la cliente choisie, écrit au journal de recette")
	void effacer() {
		when(virements.effacerFictifs(5L)).thenReturn(3);
		assertThat(page.effacer(IDENTIFIANT)).isEqualTo(page.totaux(IDENTIFIANT));
		verify(virements).effacerFictifs(5L);
		verify(journal).enregistrer(DemandesVirement.PAGE_TEST, "Virements fictifs, cliente •••••678",
				"3 virement(s) fictif(s)", "effacés");
	}

	@Test
	@DisplayName("Liste du conseiller : cliente et IBAN masqués ; décision et retard transmis")
	void conseiller() {
		OffsetDateTime maintenant = OffsetDateTime.parse("2027-01-08T10:00:00+01:00");
		DemandeVirement demande = new DemandeVirement(UUID.randomUUID(),
				new VirementService.Saisie(compte, beneficiaire, 2_290_000, ""), "Achat",
				new SeuilAtteint(HttpStatus.CONFLICT, Seuil.JOUR, 2_290_000, 1_000_000, false), "Conseiller fictif 1",
				maintenant.plusDays(4), maintenant);
		DemandeVirement decidee = new DemandeVirement(UUID.randomUUID(),
				new VirementService.Saisie(compte, beneficiaire, 2_290_000, ""), "Achat",
				new SeuilAtteint(HttpStatus.CONFLICT, Seuil.JOUR, 2_290_000, 1_000_000, false), "Conseiller fictif 1",
				maintenant.plusDays(4), maintenant);
		decidee.decider(false, "Illisible", maintenant);
		when(demandes.enAttente()).thenReturn(List.of(demande));
		when(demandes.decidees()).thenReturn(List.of(decidee));
		when(demandes.ouvrirJustificatif(3L)).thenReturn(new Telechargement("a.pdf", Format.PDF, new byte[] { 1 }));

		OutilsVirementsController.Etat etat = page.decider(3L, new Decision(false, "Illisible"));
		verify(demandes).decider(3L, false, "Illisible");
		assertThat(etat.enAttente().get(0).cliente()).isEqualTo("•••••678");
		assertThat(etat.enAttente().get(0).ibanMasque()).isEqualTo("•••• 3000");
		assertThat(etat.enAttente().get(0).decideLe()).isNull();
		assertThat(etat.decidees().get(0).motifDecision()).isEqualTo("Illisible");
		page.retard(3L);
		verify(demandes).simulerRetard(3L);
		assertThat(page.justificatif(3L).getBody()).containsExactly(1);
	}

}
