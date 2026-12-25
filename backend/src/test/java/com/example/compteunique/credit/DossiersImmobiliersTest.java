package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.credit.BanqueCliente.Banque;
import com.example.compteunique.credit.DossierImmobilier.Avancement;
import com.example.compteunique.credit.DossierImmobilier.Bien;
import com.example.compteunique.credit.DossierImmobilier.Cout;
import com.example.compteunique.credit.DossierImmobilier.Dpe;
import com.example.compteunique.credit.DossierImmobilier.Etape;
import com.example.compteunique.credit.DossierImmobilier.NatureBien;
import com.example.compteunique.credit.DossierImmobilier.OrigineApport;
import com.example.compteunique.credit.DossiersImmobiliers.Confirmation;
import com.example.compteunique.credit.DossiersImmobiliers.Depart;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieBien;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieCout;
import com.example.compteunique.credit.DossiersImmobiliers.SaisieFinancement;
import com.example.compteunique.credit.DossiersImmobiliers.Vue;
import com.example.compteunique.credit.FraisNotaire.Achat;
import com.example.compteunique.credit.FraisNotaire.Estimation;
import com.example.compteunique.credit.SimulateurImmobilier.OrigineFrais;
import com.example.compteunique.credit.SimulateurImmobilier.SimulationImmoRefusee;
import com.example.compteunique.credit.SimulateurImmobilier.TypeBien;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fonctionnalites.Fonctionnalites;

// CU-600 : règles de chaque étape du dossier, avec les vrais contrôles du simulateur. Base réelle : DossierImmobilierIT.
class DossiersImmobiliersTest {

	private static final String JETON = "jeton";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final LocalDate JOUR = LocalDate.of(2026, 12, 24);
	private static final Map<TypeBareme, BigDecimal> BAREMES = Map.ofEntries(
			Map.entry(TypeBareme.USURE_IMMO_10_A_20_ANS, d("4.68")),
			Map.entry(TypeBareme.USURE_IMMO_20_ANS_ET_PLUS, d("5.40")), Map.entry(TypeBareme.TAUX_IMMO_10_A_15_ANS, d("3.55")),
			Map.entry(TypeBareme.TAUX_IMMO_15_A_20_ANS, d("3.80")), Map.entry(TypeBareme.TAUX_IMMO_20_A_25_ANS, d("3.90")),
			Map.entry(TypeBareme.ASSURANCE_IMMO, d("0.30")), Map.entry(TypeBareme.FRAIS_DOSSIER_IMMO, d("1000")),
			Map.entry(TypeBareme.GARANTIE_IMMO, d("1.33")), Map.entry(TypeBareme.CAUTION_PART_RENDUE, d("0.70")),
			Map.entry(TypeBareme.HYPOTHEQUE_ANCIEN_SANS_TRAVAUX, d("0.80")),
			Map.entry(TypeBareme.HYPOTHEQUE_AUTRES_CAS, d("1.40")));

	private final Compte compte = mock(Compte.class);
	private final CompteService comptes = mock(CompteService.class);
	private final DossierImmobilierRepository depots = mock(DossierImmobilierRepository.class);
	private final SimulationImmobiliereRepository simulations = mock(SimulationImmobiliereRepository.class);
	private final Baremes baremes = mock(Baremes.class);
	private final FraisNotaire frais = mock(FraisNotaire.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final SituationsDeclarees situations = mock(SituationsDeclarees.class);
	private final DossiersImmobiliers dossiers = new DossiersImmobiliers(comptes, depots, simulations,
			new SimulateurImmobilier(comptes, baremes, frais, mock(BudgetCliente.class), simulations, dateMetier,
					fonctionnalites, d("35")),
			situations, new FinancementDossier(baremes, mock(PlanFinancementRepository.class),
					mock(AssuranceEmprunteurRepository.class), situations, mock(DossierRepository.class), dateMetier),
			dateMetier, fonctionnalites);

	private static BigDecimal d(String valeur) {
		return valeur == null ? null : new BigDecimal(valeur);
	}

	@BeforeEach
	void contexte() {
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.isActif()).thenReturn(true);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(dateMetier.aujourdhui()).thenReturn(JOUR);
		when(dateMetier.maintenant()).thenReturn(JOUR.atTime(10, 0).atZone(DateMetier.PARIS));
		when(fonctionnalites.etats()).thenReturn(Map.of("demande-credit-immo", true));
		when(baremes.trouver(any(), any())).thenReturn(Optional.of(BAREMES));
		estimation("20119.95");
		when(depots.save(any())).thenAnswer(a -> {
			DossierImmobilier dossier = a.getArgument(0);
			when(depots.verrouiller(anyLong(), eq(CLIENTE))).thenReturn(Optional.of(dossier));
			when(depots.findByIdAndCustomerId(any(), eq(CLIENTE))).thenReturn(Optional.of(dossier));
			when(depots.findByCustomerIdOrderByIdDesc(CLIENTE)).thenReturn(List.of(dossier));
			return dossier;
		});
	}

	private void estimation(String total) {
		when(frais.estimer(any())).thenReturn(Optional.of(new Estimation(d("0"), d("0"), d("0"), d("0"), d(total), d("6"), false)));
	}

	private static Bien cherche(NatureBien nature, UsageBien usage) {
		return new Bien(Avancement.JE_CHERCHE, nature, usage, nature == NatureBien.ANCIEN ? "33" : null, null, null, null,
				usage == UsageBien.LOCATION ? d("900") : null, null);
	}

	private static Bien signe(LocalDate limite) {
		return new Bien(Avancement.SIGNE, NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE, "33", "Bordeaux", d("70"),
				Dpe.INCONNU, null, limite);
	}

	private static Cout cout(String prix, String notaire) {
		return new Cout(d(prix), null, null, d(notaire), null);
	}

	/** Un nouveau dossier à chaque appel. */
	private Vue decrit(Bien bien) {
		Vue v = dossiers.commencer(JETON, new Depart(false, true));
		return dossiers.decrire(JETON, 1, new SaisieBien(v.version(), bien));
	}

	private Vue chiffre(Bien bien, Cout cout) {
		return dossiers.chiffrer(JETON, 1, new SaisieCout(decrit(bien).version(), cout));
	}

	private Vue finance(Vue v, String apport, String duree) {
		return dossiers.financer(JETON, 1, new SaisieFinancement(v.version(), d(apport), Set.of(OrigineApport.EPARGNE), d(duree)));
	}

	private static Map<String, String> champs(Runnable action) {
		return catchThrowableOfType(SimulationImmoRefusee.class, action::run).getChamps();
	}

	@Test
	@DisplayName("Exemple : prix 250 000 €, notaire 20 120 €, apport 70 120 € : prêt de 200 000 €, dossier « En préparation »")
	void exemple() {
		Vue v = finance(chiffre(cherche(NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE), cout("250000", "20120")), "70120", "20");

		assertThat(v.montant()).isEqualByComparingTo("200000");
		assertThat(v.statut()).isEqualTo("EN_PREPARATION");
		assertThat(v.etape()).isEqualTo(Etape.REVENUS);
		assertThat(v.aCompleter()).isEmpty();
		assertThat(v.fraisNotaireOrigine()).isEqualTo(OrigineFrais.SAISIS);
		assertThat(v.messageUsure()).isNull();
		assertThat(v.effaceLe()).isEqualTo("2027-06-24");
	}

	@Test
	@DisplayName("Je cherche : commune, surface et DPE facultatifs ; rien n'est rempli : un message par champ")
	void jeCherche() {
		assertThat(decrit(cherche(NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE)).etape()).isEqualTo(Etape.COUT);
		assertThat(champs(() -> decrit(Bien.VIDE))).containsOnlyKeys("avancement", "natureBien", "usage");
		assertThat(champs(() -> decrit(new Bien(Avancement.JE_CHERCHE, NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE, "99",
				"x".repeat(201), d("0.5"), null, null, null)))).containsOnlyKeys("departement", "commune", "surface");
	}

	@ParameterizedTest
	@EnumSource(value = Avancement.class, names = { "OFFRE_ACCEPTEE", "SIGNE" })
	@DisplayName("Offre acceptée ou promesse signée : commune et surface obligatoires ; signé : date limite aussi")
	void communeEtSurface(Avancement avancement) {
		var champs = champs(() -> decrit(new Bien(avancement, NatureBien.NEUF, UsageBien.RESIDENCE_PRINCIPALE, null, "  ", null,
				null, null, null)));
		assertThat(champs).containsEntry("commune", DossiersImmobiliers.COMMUNE).containsEntry("surface",
				DossiersImmobiliers.SURFACE);
		assertThat(champs.containsKey("dateLimite")).isEqualTo(avancement == Avancement.SIGNE);
	}

	@ParameterizedTest
	@CsvSource({ "0, true", "1, true", "29, true", "30, false", "31, false" })
	@DisplayName("Date limite dans moins de 30 jours : conseil de prévenir le notaire, sans bloquer ; à 30 jours : rien")
	void dateLimiteProche(int jours, boolean message) {
		assertThat(decrit(signe(JOUR.plusDays(jours))).messageDateLimite())
				.isEqualTo(message ? DossiersImmobiliers.DELAI_COURT : null);
	}

	@Test
	@DisplayName("Date limite passée : refusée à la saisie ; passée depuis, elle est signalée et à corriger")
	void dateLimitePassee() {
		assertThat(champs(() -> decrit(signe(JOUR.minusDays(1))))).containsOnly(Map.entry("dateLimite", DossiersImmobiliers.DATE_PASSEE));
		decrit(signe(JOUR));
		when(dateMetier.aujourdhui()).thenReturn(JOUR.plusDays(1));
		Vue v = dossiers.consulter(JETON, 1);
		assertThat(v.messageDateLimite()).isEqualTo(DossiersImmobiliers.DELAI_PASSE);
		assertThat(v.aCompleter()).contains(Etape.PROJET);
	}

	@Test
	@DisplayName("À louer : loyer prévu obligatoire et enregistré ; il disparaît si l'usage change")
	void logementALouer() {
		assertThat(champs(() -> decrit(new Bien(Avancement.JE_CHERCHE, NatureBien.NEUF, UsageBien.LOCATION, null, null, null,
				null, d("0"), null)))).containsOnly(Map.entry("loyerPrevu", DossiersImmobiliers.LOYER));
		Vue v = decrit(cherche(NatureBien.NEUF, UsageBien.LOCATION));
		assertThat(v.bien().loyerPrevu()).isEqualByComparingTo("900");
		Bien autre = new Bien(Avancement.JE_CHERCHE, NatureBien.NEUF, UsageBien.RESIDENCE_SECONDAIRE, null, null, null, Dpe.A,
				d("900"), JOUR);
		assertThat(dossiers.decrire(JETON, 1, new SaisieBien(v.version(), autre)).bien())
				.isEqualTo(new Bien(Avancement.JE_CHERCHE, NatureBien.NEUF, UsageBien.RESIDENCE_SECONDAIRE, null, null, null, null,
						null, null));
	}

	@Test
	@DisplayName("Sur plan : frais estimés comme pour le neuf, sans département ; construction : frais à saisir")
	void surPlan() {
		Vue v = chiffre(cherche(NatureBien.SUR_PLAN, UsageBien.RESIDENCE_PRINCIPALE), cout("250000", null));
		assertThat(v.fraisNotaireOrigine()).isEqualTo(OrigineFrais.ESTIMES);
		assertThat(v.coutTotal()).isEqualByComparingTo("270119.95");
		verify(frais).estimer(new Achat(TypeBien.NEUF, UsageBien.RESIDENCE_PRINCIPALE, d("250000"), null, null));

		assertThat(champs(() -> chiffre(cherche(NatureBien.CONSTRUCTION, UsageBien.RESIDENCE_PRINCIPALE), cout("250000", null))))
				.containsOnly(Map.entry("fraisNotaire", SimulateurImmobilier.FRAIS_CONSTRUCTION));
	}

	@Test
	@DisplayName("Premier achat : réponse gardée pour une résidence principale dans l'ancien ; bien changé : frais estimés à nouveau")
	void premierAchatEtNouveauBien() {
		Vue v = chiffre(cherche(NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE), new Cout(d("250000"), null, null, null, false));
		assertThat(v.cout().proprietaireRecent()).isFalse();
		assertThat(v.cout().travaux()).isZero();

		estimation("6111.20");
		v = dossiers.decrire(JETON, 1, new SaisieBien(v.version(), cherche(NatureBien.NEUF, UsageBien.RESIDENCE_PRINCIPALE)));
		assertThat(v.cout().fraisNotaire()).isEqualByComparingTo("6111.20");
		assertThat(v.cout().proprietaireRecent()).isNull();

		v = dossiers.decrire(JETON, 1, new SaisieBien(v.version(), cherche(NatureBien.CONSTRUCTION, UsageBien.RESIDENCE_PRINCIPALE)));
		assertThat(v.cout().fraisNotaire()).isNull();
		assertThat(v.aCompleter()).contains(Etape.COUT);
		assertThat(v.montant()).isNull();
	}

	@ParameterizedTest
	@CsvSource({ "220120, 20, ", "220120.01, 20, montant", "0, 20, ", "300000, 20, apport", "70120, 9, dureeAns",
			"70120, 10, ", "70120, 25, ", "70120, 26, dureeAns", "70120, 12.5, dureeAns" })
	@DisplayName("Limites du simulateur : prêt de 50 000 € à 1 500 000 €, durée entière de 10 à 25 ans")
	void limites(String apport, String duree, String champ) {
		Vue v = chiffre(cherche(NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE), cout("250000", "20120"));
		if (champ == null) {
			assertThat(finance(v, apport, duree).montant()).isEqualByComparingTo(d("270120").subtract(d(apport)));
		} else {
			assertThat(champs(() -> finance(v, apport, duree))).containsOnlyKeys(champ);
		}
	}

	@Test
	@DisplayName("Apport : une origine au moins, sauf sans apport ; coût pas encore rempli : le montant n'est pas calculable")
	void origines() {
		Vue v = chiffre(cherche(NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE), cout("250000", "20120"));
		assertThat(champs(() -> dossiers.financer(JETON, 1, new SaisieFinancement(v.version(), d("1000"), Set.of(), d("20")))))
				.containsOnly(Map.entry("origines", DossiersImmobiliers.ORIGINES));
		Vue sansApport = dossiers.financer(JETON, 1, new SaisieFinancement(v.version(), null, Set.of(OrigineApport.VENTE), d("20")));
		assertThat(sansApport.origines()).isEmpty();
		assertThat(sansApport.apport()).isZero();

		Vue vide = dossiers.commencer(JETON, new Depart(false, true));
		assertThat(champs(() -> finance(vide, "0", "20"))).containsOnly(Map.entry("montant", DossiersImmobiliers.COUT_D_ABORD));
	}

	@Test
	@DisplayName("Au-dessus du taux d'usure : information, jamais de refus ; barème périmé : aucun message, dossier enregistré")
	void tauxUsure() {
		Vue v = chiffre(cherche(NatureBien.NEUF, UsageBien.RESIDENCE_PRINCIPALE), cout("50000", "0"));
		Vue finance = finance(v, "0", "10");
		assertThat(finance.messageUsure()).contains("4,91 %", "4,68 %", "Vous pouvez continuer")
				.doesNotContainIgnoringCase("refus").doesNotContainIgnoringCase("accept");
		when(baremes.trouver(any(), any())).thenReturn(Optional.empty());
		assertThat(dossiers.consulter(JETON, 1).messageUsure()).isNull();
	}

	private static SimulationImmobiliere simulation(OrigineFrais origine, String notaire, String agence) {
		SimulationImmobiliere s = mock(SimulationImmobiliere.class);
		when(s.getCustomerId()).thenReturn(CLIENTE);
		when(s.getTypeBien()).thenReturn(TypeBien.ANCIEN);
		when(s.getUsageBien()).thenReturn(UsageBien.RESIDENCE_PRINCIPALE);
		when(s.getDepartement()).thenReturn("33");
		when(s.getPrix()).thenReturn(d("250000"));
		when(s.getTravaux()).thenReturn(d("10000"));
		when(s.getFraisAgence()).thenReturn(d(agence));
		when(s.getFraisNotaire()).thenReturn(d(notaire));
		when(s.getFraisNotaireOrigine()).thenReturn(origine);
		when(s.getApport()).thenReturn(d("50000"));
		when(s.getDureeAns()).thenReturn(20);
		when(s.getSimuleeLe()).thenReturn(OffsetDateTime.parse("2026-12-20T10:00:00+01:00"));
		return s;
	}

	private Vue depuis(SimulationImmobiliere s) {
		when(simulations.findFirstByCustomerIdOrderByIdDesc(CLIENTE)).thenReturn(Optional.of(s));
		return dossiers.commencer(JETON, new Depart(true, false));
	}

	@Test
	@DisplayName("Départ d'une simulation : tout est repris avec sa date ; frais estimés recalculés, premier achat à redemander")
	void depuisUneSimulation() {
		Vue v = depuis(simulation(OrigineFrais.ESTIMES, "18840.33", "5000"));
		assertThat(v.simuleeLe()).isEqualTo("2026-12-20T10:00:00+01:00");
		assertThat(v.bien()).isEqualTo(new Bien(null, NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE, "33", null, null, null, null, null));
		assertThat(v.cout()).isEqualTo(new Cout(d("250000"), d("10000"), d("5000"), null, null));
		assertThat(v.dureeAns()).isEqualTo(20);
		assertThat(v.fraisACompleter()).isFalse();
		assertThat(v.etape()).isEqualTo(Etape.PROJET);

		v = dossiers.decrire(JETON, 1, new SaisieBien(v.version(), cherche(NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE)));
		assertThat(v.cout().fraisNotaire()).isEqualByComparingTo("20119.95");
	}

	@Test
	@DisplayName("Frais saisis dans la simulation : gardés ; ancienne simulation sans détail : frais à compléter")
	void simulationsSaisieEtAncienne() {
		assertThat(depuis(simulation(OrigineFrais.SAISIS, "20120", "0")).cout().fraisNotaire()).isEqualByComparingTo("20120");
		when(depots.findByCustomerIdOrderByIdDesc(CLIENTE)).thenReturn(List.of());
		Vue ancienne = depuis(simulation(null, null, null));
		assertThat(ancienne.fraisACompleter()).isTrue();
		assertThat(ancienne.cout().fraisNotaire()).isNull();
		assertThat(ancienne.aCompleter()).contains(Etape.COUT);
	}

	@Test
	@DisplayName("Deuxième dossier : à confirmer ; aucune simulation : départ refusé, un dossier vide reste possible")
	void deuxiemeDossier() {
		assertThatThrownBy(() -> dossiers.commencer(JETON, new Depart(true, false))).hasMessage(DossiersImmobiliers.SANS_SIMULATION);
		dossiers.commencer(JETON, null);
		assertThatThrownBy(() -> dossiers.commencer(JETON, new Depart(false, false))).hasMessage(DossiersImmobiliers.AUTRE_PROJET);
		assertThat(dossiers.commencer(JETON, new Depart(false, true)).etape()).isEqualTo(Etape.PROJET);
	}

	@Test
	@DisplayName("Deux onglets : une version dépassée ou absente est refusée, rien n'est écrasé")
	void deuxOnglets() {
		Vue lue = dossiers.commencer(JETON, null);
		Bien premier = cherche(NatureBien.NEUF, UsageBien.RESIDENCE_PRINCIPALE);
		dossiers.decrire(JETON, 1, new SaisieBien(lue.version(), premier));
		Bien second = cherche(NatureBien.CONSTRUCTION, UsageBien.LOCATION);
		for (Long version : new Long[] { lue.version(), null }) {
			assertThatThrownBy(() -> dossiers.decrire(JETON, 1, new SaisieBien(version, second)))
					.isInstanceOfSatisfying(DemandeRefusee.class, r -> assertThat(r.getStatut().value()).isEqualTo(412))
					.hasMessage(DossiersImmobiliers.VERSION_DEPASSEE);
		}
		assertThat(dossiers.consulter(JETON, 1).bien()).isEqualTo(premier);
	}

	@Test
	@DisplayName("Compte clôturé : aucun dossier créé ni modifié ; lecture et suppression possibles")
	void compteCloture() {
		Vue v = dossiers.commencer(JETON, null);
		when(compte.isActif()).thenReturn(false);
		assertThatThrownBy(() -> dossiers.commencer(JETON, new Depart(false, true))).hasMessage(DossiersImmobiliers.COMPTE_REQUIS);
		assertThatThrownBy(() -> dossiers.decrire(JETON, 1, new SaisieBien(v.version(), Bien.VIDE)))
				.hasMessage(DossiersImmobiliers.COMPTE_REQUIS);
		assertThat(dossiers.accueil(JETON).compteRequis()).isEqualTo(DossiersImmobiliers.COMPTE_REQUIS);
		assertThat(dossiers.consulter(JETON, 1).compteRequis()).isEqualTo(DossiersImmobiliers.COMPTE_REQUIS);
		dossiers.supprimer(JETON, 1);
		verify(depots).delete(any());
	}

	@Test
	@DisplayName("Dernier dossier supprimé : la situation est gardée jusqu'à une date annoncée, ou effacée après 12 mois")
	void messageDeSuppression() {
		assertThat(dossiers.commencer(JETON, null).messageSuppression()).isNull();
		when(situations.effaceeLe(CLIENTE)).thenReturn(LocalDate.of(2027, 12, 24));
		assertThat(dossiers.consulter(JETON, 1).messageSuppression()).contains("est gardée jusqu'au 24/12/2027");
		when(situations.effaceeLe(CLIENTE)).thenReturn(JOUR);
		assertThat(dossiers.consulter(JETON, 1).messageSuppression()).contains("sera aussi effacée");
		DossierImmobilier dossier = depots.verrouiller(1L, CLIENTE).orElseThrow();
		when(depots.findByCustomerIdOrderByIdDesc(CLIENTE)).thenReturn(List.of(dossier, dossier));
		assertThat(dossiers.consulter(JETON, 1).messageSuppression()).isNull();
	}

	@Test
	@DisplayName("Confirmation : case à cocher, étapes complètes, soldes suffisants et dernière version de la situation")
	void confirmation() {
		Vue v = finance(chiffre(cherche(NatureBien.ANCIEN, UsageBien.RESIDENCE_PRINCIPALE), cout("250000", "20120")), "70120", "20");
		when(situations.version(CLIENTE)).thenReturn(3L);
		for (Long version : new Long[] { 2L, null }) {
			assertThatThrownBy(() -> dossiers.confirmer(JETON, 1, new Confirmation(v.version(), version, true), Banque.ILLISIBLE))
					.hasMessage(SituationsDeclarees.VERSION_DEPASSEE);
		}
		assertThat(champs(() -> dossiers.confirmer(JETON, 1, new Confirmation(v.version(), 3L, false), Banque.ILLISIBLE)))
				.containsOnlyKeys("exact");
		when(situations.aCompleter(any())).thenReturn(List.of(Etape.CHARGES));
		assertThatThrownBy(() -> dossiers.confirmer(JETON, 1, new Confirmation(v.version(), 3L, true), Banque.ILLISIBLE))
				.hasMessage(DossiersImmobiliers.CONFIRMATION_IMPOSSIBLE);
		when(situations.aCompleter(any())).thenReturn(List.of());
		when(situations.soldeInsuffisant(any(), any())).thenReturn(true, false);
		assertThatThrownBy(() -> dossiers.confirmer(JETON, 1, new Confirmation(v.version(), 3L, true), Banque.ILLISIBLE))
				.hasMessage(DossiersImmobiliers.SOLDE_INSUFFISANT);

		Vue confirme = dossiers.confirmer(JETON, 1, new Confirmation(v.version(), 3L, true), Banque.ILLISIBLE).dossier();
		assertThat(confirme.confirmeLe()).isEqualTo("2026-12-24T10:00:00+01:00");
		assertThat(confirme.statut()).isEqualTo("EN_PREPARATION");
		when(situations.version(CLIENTE)).thenReturn(4L);
		assertThat(dossiers.consulter(JETON, 1)).satisfies(d -> {
			assertThat(d.confirmeLe()).isNull();
			assertThat(d.confirmationARefaire()).isTrue();
		});
	}

	@Test
	@DisplayName("Interrupteur désactivé ou non réglé : toutes les demandes sont refusées, rien n'est lu")
	void interrupteur() {
		for (Map<String, Boolean> etats : List.of(Map.of("demande-credit-immo", false), Map.<String, Boolean>of())) {
			when(fonctionnalites.etats()).thenReturn(etats);
			for (Runnable demande : List.<Runnable>of(() -> dossiers.accueil(JETON), () -> dossiers.commencer(JETON, null),
					() -> dossiers.consulter(JETON, 1), () -> dossiers.decrire(JETON, 1, null),
					() -> dossiers.chiffrer(JETON, 1, null), () -> dossiers.financer(JETON, 1, null),
					() -> dossiers.consulterSituation(JETON, 1, Banque.ILLISIBLE),
					() -> dossiers.confirmer(JETON, 1, new Confirmation(1L, 0L, true), Banque.ILLISIBLE),
					() -> dossiers.supprimer(JETON, 1))) {
				assertThatThrownBy(demande::run).hasMessage(DossiersImmobiliers.INDISPONIBLE);
			}
		}
		verify(depots, never()).verrouiller(anyLong(), any());
	}

}
