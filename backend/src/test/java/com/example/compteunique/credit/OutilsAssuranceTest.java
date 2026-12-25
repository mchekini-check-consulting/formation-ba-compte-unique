package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.Assureur.Decision;
import com.example.compteunique.credit.Assureur.Reponse;
import com.example.compteunique.credit.AssuranceEmprunteur.Etat;
import com.example.compteunique.credit.AssuranceEmprunteur.Pret;
import com.example.compteunique.credit.CalculAssurance.GarantieAssurance;
import com.example.compteunique.credit.OutilsAssuranceController.Choix;
import com.example.compteunique.credit.OutilsAssuranceController.Etude;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.recette.JournalRecette;

// CU-619 partie 2 : assureur simulé, sans base ; AssuranceEmprunteurIT le rejoue contre PostgreSQL.
class OutilsAssuranceTest {

	private static final String CLIENTE = "12345678";
	private static final String PAGE = "/test/assurances-pret-immobilier";
	private static final String OBJET = "Réponse simulée sur l'assurance : dossier 7, cliente 12****78";
	private static final OffsetDateTime QUAND = OffsetDateTime.parse("2026-12-25T10:00:00+01:00");

	private final ScenarioAssureurRepository scenarios = mock(ScenarioAssureurRepository.class);
	private final DossierImmobilierRepository dossiers = mock(DossierImmobilierRepository.class);
	private final AssuranceEmprunteurRepository assurances = mock(AssuranceEmprunteurRepository.class);
	private final AssurancesEmprunteur service = mock(AssurancesEmprunteur.class);
	private final CompteService comptes = mock(CompteService.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Compte compte = mock(Compte.class);
	private final UUID cliente = UUID.randomUUID();
	private OutilsAssurance outils;
	private OutilsAssuranceController page;

	@BeforeEach
	void contexte() {
		@SuppressWarnings("unchecked")
		ObjectProvider<AssurancesEmprunteur> fournisseur = mock(ObjectProvider.class);
		when(fournisseur.getObject()).thenReturn(service);
		when(compte.getCustomerId()).thenReturn(cliente);
		when(comptes.compteParIdentifiant(CLIENTE)).thenReturn(compte);
		when(comptes.identifiantMasque(cliente)).thenReturn("12****78");
		when(dateMetier.maintenant()).thenReturn(LocalDateTime.of(2026, 12, 25, 10, 0).atZone(DateMetier.PARIS));
		DossierImmobilier dossier = new DossierImmobilier(cliente, QUAND);
		ReflectionTestUtils.setField(dossier, "id", 7L);
		when(dossiers.findByCustomerIdOrderByIdDesc(cliente)).thenReturn(List.of(dossier));
		when(assurances.dossierDeLaDemande(anyLong())).thenReturn(Optional.of(7L));
		outils = new OutilsAssurance(scenarios, dossiers, assurances, fournisseur, comptes, journal, dateMetier);
		page = new OutilsAssuranceController(outils);
	}

	private AssuranceEmprunteur demande(long numero, UsageBien usage, boolean contrat) {
		Pret pret = new Pret(new BigDecimal("200001"), 20, 0, usage, null);
		AssuranceEmprunteur a = contrat
				? AssuranceEmprunteur.autre(7L, pret, "Assur Test", CalculAssurance.autre(new BigDecimal("7200"), new BigDecimal("2880"), 240), 4L, QUAND)
				: AssuranceEmprunteur.banque(7L, pret, new BigDecimal("0.30"), false, QUAND);
		ReflectionTestUtils.setField(a, "id", numero);
		when(assurances.findById(numero)).thenReturn(Optional.of(a));
		return a;
	}

	private static void refus(String message, Runnable appel) {
		assertThatThrownBy(appel::run).isInstanceOfSatisfying(DemandeRefusee.class,
				r -> assertThat(r.getStatut()).isEqualTo(HttpStatus.BAD_REQUEST)).hasMessage(message);
	}

	@Test
	@DisplayName("Par défaut : acceptée ; réponse choisie : elle sert une fois ; chaque réponse simulée est au journal")
	void prochaineReponse() {
		AssureurSimule assureur = new AssureurSimule(outils);
		assertThat(assureur.demander(cliente, 31)).isEqualTo(new Reponse(Decision.ACCEPTEE, null));
		verify(journal).enregistrer("/test/scenarios", OBJET, null, "ACCEPTEE");

		BigDecimal prix = new BigDecimal("0.45");
		assertThat(page.choisir(new Choix(CLIENTE, Decision.AVEC_CONDITIONS, prix)).nouveauTarif()).isEqualTo(prix);
		verify(scenarios).save(any());
		verify(journal).enregistrer("/test/scenarios", "Assureur simulé, prochaine réponse : cliente 12****78", "ACCEPTEE",
				"AVEC_CONDITIONS (0,45 % par an)");
		when(scenarios.findById(cliente)).thenReturn(Optional.of(new ScenarioAssureur(cliente, new Reponse(Decision.AVEC_CONDITIONS, prix), QUAND)));
		assertThat(page.lire(CLIENTE).reponse()).isEqualTo(Decision.AVEC_CONDITIONS);
		assertThat(assureur.demander(cliente, 32)).isEqualTo(new Reponse(Decision.AVEC_CONDITIONS, prix));
		verify(journal).enregistrer("/test/scenarios", OBJET, null, "AVEC_CONDITIONS (0,45 % par an)");
	}

	@Test
	@DisplayName("Avec conditions : prix obligatoire, de 0,01 à 10 %, deux décimales ; sans conditions, le prix est ignoré")
	void nouveauPrix() {
		for (String prix : new String[] { null, "0", "-1", "10.01", "0.455" }) {
			refus(OutilsAssurance.PRIX, () -> page.choisir(new Choix(CLIENTE, Decision.AVEC_CONDITIONS, prix == null ? null : new BigDecimal(prix))));
		}
		refus(OutilsAssurance.REPONSE, () -> page.choisir(new Choix(CLIENTE, null, null)));
		verify(scenarios, never()).save(any());
		assertThat(page.choisir(new Choix(CLIENTE, Decision.REFUSEE, BigDecimal.ONE)).nouveauTarif()).isNull();
		page.choisir(new Choix(CLIENTE, Decision.ACCEPTEE, null));
		verify(scenarios).deleteById(cliente);
	}

	@Test
	@DisplayName("Réponse après coup : acceptée, avec conditions ou refusée seulement ; transmise avec son numéro")
	void apresCoup() {
		AssuranceEmprunteur attente = demande(31, UsageBien.LOCATION, false);
		attente.attendre();
		AssuranceEmprunteur etude = demande(32, UsageBien.RESIDENCE_PRINCIPALE, true);
		AssuranceEmprunteur aEnvoyer = demande(30, UsageBien.LOCATION, false);
		when(assurances.findByDossierIdOrderById(7L)).thenReturn(List.of(aEnvoyer, attente, etude));
		assertThat(page.lister(CLIENTE)).extracting(d -> d.numero() + " " + d.etat() + " " + d.garanties().size())
				.containsExactly("31 EN_ATTENTE 2", "32 EN_ETUDE 4");

		for (Decision d : new Decision[] { Decision.EN_ATTENTE, Decision.INDISPONIBLE }) {
			refus(OutilsAssurance.REPONSE, () -> page.repondre(31, new Choix(CLIENTE, d, null)));
		}
		verify(service, never()).recevoir(any(), anyLong(), any());
		page.repondre(31, new Choix(CLIENTE, Decision.ACCEPTEE, null));
		verify(service).recevoir(compte, 31, new Reponse(Decision.ACCEPTEE, null));
		verify(journal).enregistrer(PAGE, OBJET, Etat.EN_ATTENTE, "ACCEPTEE");
	}

	@Test
	@DisplayName("Contrat : accepté ; refusé avec une garantie demandée et un texte, jamais recopié dans le journal")
	void contrat() {
		demande(32, UsageBien.LOCATION, true);
		Set<GarantieAssurance> deces = Set.of(GarantieAssurance.DECES);
		for (Set<GarantieAssurance> faux : Arrays.asList(null, Set.<GarantieAssurance>of(), Set.of(GarantieAssurance.INVALIDITE))) {
			refus(OutilsAssurance.GARANTIE, () -> page.etudier(32, new Etude(CLIENTE, false, faux, "Absente")));
		}
		for (String faux : new String[] { null, " ", "x".repeat(501) }) {
			refus(OutilsAssurance.TEXTE, () -> page.etudier(32, new Etude(CLIENTE, false, deces, faux)));
		}
		verify(service, never()).etudier(any(), anyLong(), any(), any());
		page.etudier(32, new Etude(CLIENTE, false, deces, " Absente "));
		verify(service).etudier(compte, 32, deces, "Absente");
		verify(journal).enregistrer(PAGE, OBJET, Etat.EN_ETUDE, "REFUSEE (DECES)");
		page.etudier(32, new Etude(CLIENTE, true, deces, "ignoré"));
		verify(service).etudier(compte, 32, Set.of(), null);
		verify(journal).enregistrer(PAGE, OBJET, Etat.EN_ETUDE, "ACCEPTEE");
		assertThat(page.refus(new DemandeRefusee(HttpStatus.CONFLICT, "x")).getBody().message()).isEqualTo("x");
		assertThat(page.inconnue().getBody().message()).isEqualTo(CompteService.CLIENTE_INCONNUE);
	}

}
