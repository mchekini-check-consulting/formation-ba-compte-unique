package com.example.compteunique.souscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.clausedeces.AcceptationTest;
import com.example.compteunique.clausedeces.Beneficiaire;
import com.example.compteunique.clausedeces.ClausesDeces;
import com.example.compteunique.clausedeces.TypeClause;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.conformite.ServiceSanctions;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.decouverte.DocumentsProduits;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.dossier.Categories.Nationalite;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ContratOuvert;
import com.example.compteunique.profil.ProfilClientService;
import com.example.compteunique.profil.ProfilKyc;
import com.example.compteunique.profil.Reponses;
import com.example.compteunique.souscription.SouscriptionService.DemandeVersement;
import com.example.compteunique.souscription.SouscriptionService.Etape;
import com.example.compteunique.souscription.SouscriptionService.Etat;
import com.example.compteunique.souscription.SouscriptionService.VersionsVues;
import com.example.compteunique.tarifs.ParametresTarifaires;
import com.example.compteunique.tarifs.TauxDuContrat;
import com.example.compteunique.tarifs.TypeFrais;

// CU-312 et CU-330 contre un vrai PostgreSQL : le service enregistre la souscription (CU-521 : montant et origine
// présents dès l'insertion), la clause bénéficiaire et l'âge de la titulaire ; migrations V38 et V39 conformes aux
// entités (ddl-auto: validate). Compte, profil, dossier, SMS et gestion sont simulés.
@SpringBootTest(properties = { "FONCTIONNALITE_BENEFICIAIRES_DECES=true", "app.test.ordres-simules=true" })
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class SouscriptionIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	private static final String JETON = "jeton-it";

	@Autowired
	private SouscriptionService service;

	@Autowired
	private SouscriptionControlee controlee;

	@MockitoBean
	private ServiceSanctions sanctions;

	@Autowired
	private SouscriptionRepository souscriptions;

	@Autowired
	private ClausesDeces clausesDeces;

	@Autowired
	private AcceptationTest acceptation;

	@Autowired
	private JdbcTemplate base;

	@Autowired
	private ParametresTarifaires tarifs;

	@Autowired
	private TauxDuContrat taux;

	@Autowired
	private DateMetier dateMetier;

	@MockitoBean
	private CompteService comptes;

	@MockitoBean
	private CompteRepository comptesVerrouilles;

	@MockitoBean
	private MouvementRepository mouvements;

	@MockitoBean
	private DossierRepository dossiers;

	@MockitoBean
	private ProfilClientService profils;

	@MockitoBean
	private ModeDeGestion gestion;

	@MockitoBean
	private CodesSms codes;

	@MockitoBean
	private DocumentsProduits documents;

	/** CU-343 / CU-620 : clause de la souscription lue par la page du contrat ; l'acceptation de test la copie telle quelle. */
	private void clausesReprises(UUID cliente, String per, String av) {
		OffsetDateTime ouvertLe = dateMetier.maintenant().toOffsetDateTime();
		when(gestion.contratOuvert(per)).thenReturn(Optional.of(new ContratOuvert(per, cliente, Produit.PER, ouvertLe)));
		when(gestion.contratOuvert(av)).thenReturn(Optional.of(new ContratOuvert(av, cliente, Produit.AV, ouvertLe)));
		assertThat(clausesDeces.consulter(JETON, per).enVigueur().type()).isEqualTo(TypeClause.STANDARD);

		var avant = clausesDeces.consulter(JETON, av);
		assertThat(avant.enVigueur().beneficiaires()).extracting(b -> b.prenom()).containsExactly("Léa", "Hugo");
		acceptation.choisir(av, 2, true);
		var apres = clausesDeces.consulter(JETON, av);
		assertThat(apres.nonModifiable()).isNotNull();
		assertThat(apres.enVigueur().debut()).isEqualTo(avant.enVigueur().debut());
		assertThat(apres.enVigueur().beneficiaires()).extracting(b -> b.accepte()).containsExactly(false, true);
		assertThat(clausesDeces.consulter(JETON, per).nonModifiable()).isNull();
	}

	private Etat signer(Produit produit, Etat affiche) {
		return service.signer(JETON, produit, affiche.souscriptionId(), "123456",
				new VersionsVues(affiche.versionConditions(), affiche.gestion().version()));
	}

	@Test
	void souscriptionsPerEtAssuranceVieEnregistreesEnBase(CapturedOutput logs) {
		UUID cliente = UUID.randomUUID();
		Compte compte = mock(Compte.class);
		when(compte.getCustomerId()).thenReturn(cliente);
		when(compte.getId()).thenReturn(1L);
		when(compte.getDossierId()).thenReturn(1L);
		when(compte.isActif()).thenReturn(true);
		when(compte.getSoldeCentimes()).thenReturn(500_000L);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(comptesVerrouilles.verrouiller(1L)).thenReturn(Optional.of(compte));
		Dossier dossier = mock(Dossier.class);
		when(dossier.getDateNaissance()).thenReturn(LocalDate.of(1980, 1, 15));
		when(dossiers.findById(1L)).thenReturn(Optional.of(dossier));
		when(dossier.getNationalite()).thenReturn(Nationalite.FRANCE);
		when(comptes.compteDe(cliente)).thenReturn(compte);
		when(comptes.identifiantMasque(cliente)).thenReturn("•••••001");
		when(sanctions.interroger(any())).thenReturn(ServiceSanctions.Resultat.AUCUNE_CORRESPONDANCE);
		ProfilKyc kyc = mock(ProfilKyc.class);
		Reponses reponses = mock(Reponses.class);
		when(kyc.getReponses()).thenReturn(reponses);
		when(kyc.getProfilInvestisseur()).thenReturn("EQUILIBRE");
		when(profils.profilValide(cliente)).thenReturn(Optional.of(kyc));
		when(documents.peutContinuer(eq(cliente), any())).thenReturn(true);
		when(codes.envoyer(eq(compte), any())).thenAnswer(appel -> CodesSms.hacher("123456"));

		// CU-521 : la première saisie du PER (montant 500 €, salaire) est enregistrée sans erreur.
		assertThat(service.choisirVersement(JETON, Produit.PER,
				new DemandeVersement(new BigDecimal("500"), "REVENUS", null, TypeClause.STANDARD, null)).etape())
				.isEqualTo(Etape.SIGNATURE);
		assertThat(souscriptions.findFirstByCustomerIdAndProduitOrderByIdDesc(cliente, Produit.PER)).get()
				.satisfies(s -> assertThat(s.getCompartiment()).isEqualTo((short) 1));

		service.choisirVersement(JETON, Produit.AV, new DemandeVersement(new BigDecimal("1000"), "EPARGNE", null, null,
				List.of(new Beneficiaire("Martin", "Léa", LocalDate.of(2010, 5, 1), new BigDecimal("70")),
						new Beneficiaire("Martin", "Hugo", LocalDate.of(2012, 3, 9), new BigDecimal("30")))));
		controlee.envoyerCode(JETON, Produit.AV);
		var signe = signer(Produit.AV, service.etat(JETON, Produit.AV));

		assertThat(signe.etape()).isEqualTo(Etape.SIGNEE);
		// CU-343, règle 14 : la souscription est bien dans les logs, sans nom ni date de naissance de bénéficiaire.
		assertThat(logs.getAll()).contains(signe.numeroContrat()).doesNotContainIgnoringCase("Martin")
				.doesNotContain("Hugo", "2010-05-01", "2012-03-09");
		assertThat(signe.beneficiaires()).extracting(Beneficiaire::prenom).containsExactly("Léa", "Hugo");
		assertThat(souscriptions.findFirstByCustomerIdAndProduitOrderByIdDesc(cliente, Produit.AV)).get().satisfies(s -> {
			assertThat(s.getCompartiment()).isNull();
			assertThat(s.getAgeTitulaire()).isNotNull().isPositive();
			assertThat(s.getNumeroContrat()).startsWith("AV-");
		});
		assertThat(base.queryForObject("select pg_get_constraintdef(oid) from pg_constraint "
				+ "where conname = 'mouvement_contrepartie'", String.class)).contains("VERSEMENT_EPARGNE");

		// CU-539 (PO 03/12/2026) : tarif changé entre l'affichage du récapitulatif et la signature du PER → refus, ni
		// contrat ni débit ; après le nouvel affichage, signature acceptée et nouveaux taux enregistrés dans le contrat
		// (copie faite par le module Gestion à la signature, ModeDeGestion.initialiser, simulé ici).
		doAnswer(appel -> {
			taux.enregistrer(appel.getArgument(0), appel.getArgument(2), dateMetier.maintenant().toOffsetDateTime());
			return null;
		}).when(gestion).initialiser(any(), any(), any(), any(), any(), any(), any());
		Etat affiche = service.etat(JETON, Produit.PER);
		controlee.envoyerCode(JETON, Produit.PER);
		tarifs.modifier(Produit.PER, TypeFrais.UNITES_DE_COMPTE, new BigDecimal("0.55"));
		try {
			assertThatThrownBy(() -> signer(Produit.PER, affiche))
					.hasMessage("Les frais de votre contrat ont été mis à jour. Vérifiez-les avant de signer.");
			assertThat(souscriptions.findFirstByCustomerIdAndProduitOrderByIdDesc(cliente, Produit.PER)).get()
					.satisfies(s -> assertThat(s.getNumeroContrat()).isNull());

			Etat nouvelAffichage = service.etat(JETON, Produit.PER);
			assertThat(nouvelAffichage.frais()).anySatisfy(f -> {
				assertThat(f.type()).isEqualTo(TypeFrais.UNITES_DE_COMPTE);
				assertThat(f.tauxPct()).isEqualByComparingTo("0.55");
			});
			assertThat(signer(Produit.PER, nouvelAffichage).etape())
					.isEqualTo(Etape.SIGNEE);
			String per = souscriptions.findFirstByCustomerIdAndProduitOrderByIdDesc(cliente, Produit.PER).orElseThrow().getNumeroContrat();
			clausesReprises(cliente, per, signe.numeroContrat());
			assertThat(taux.taux(per, TypeFrais.UNITES_DE_COMPTE)).hasValueSatisfying(
					t -> assertThat(t).isEqualByComparingTo("0.55"));
			assertThat(taux.lire(per)).allSatisfy(
					t -> assertThat(t.getVersion()).isEqualTo(nouvelAffichage.versionConditions()));
		} finally {
			tarifs.revenirAuxTauxInitiaux(Produit.PER);
		}
	}

}
