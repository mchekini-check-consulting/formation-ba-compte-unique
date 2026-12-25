package com.example.compteunique.credit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.example.compteunique.credit.BanqueCliente.Banque;
import com.example.compteunique.credit.BanqueCliente.CompteBanque;
import com.example.compteunique.credit.BanqueCliente.CreditBanque;
import com.example.compteunique.credit.CreditDeclare.TypeCredit;
import com.example.compteunique.credit.DossierImmobilier.Avancement;
import com.example.compteunique.credit.DossierImmobilier.Bien;
import com.example.compteunique.credit.DossierImmobilier.Etape;
import com.example.compteunique.credit.EpargneDeclaree.TypeEpargne;
import com.example.compteunique.credit.DossierImmobilier.NatureBien;
import com.example.compteunique.credit.SimulateurImmobilier.SimulationImmoRefusee;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;
import com.example.compteunique.credit.SituationDeclaree.Contrat;
import com.example.compteunique.credit.SituationDeclaree.Salaire;
import com.example.compteunique.credit.SituationsDeclarees.CompteUtilise;
import com.example.compteunique.credit.SituationsDeclarees.SaisieCharges;
import com.example.compteunique.credit.SituationsDeclarees.SaisieCredit;
import com.example.compteunique.credit.SituationsDeclarees.SaisieEpargne;
import com.example.compteunique.credit.SituationsDeclarees.SaisieEpargnes;
import com.example.compteunique.credit.SituationsDeclarees.SaisieRevenus;
import com.example.compteunique.credit.SituationsDeclarees.VueSituation;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.patrimoine.TypeProduit;

// CU-602 : règles de la situation déclarée, sans base ; SituationDeclareeIT les rejoue contre PostgreSQL.
class SituationsDeclareesTest {

	private static final UUID CLIENTE = UUID.randomUUID();
	private static final LocalDate JOUR = LocalDate.of(2026, 12, 24);
	private static final BigDecimal MENSUALITE = d("1240.99");
	private static final Banque VIDE = new Banque(List.of(), List.of(), Set.of());
	private static final Salaire SALAIRE = new Salaire(null, d("4500"), Contrat.CDI, LocalDate.of(2019, 9, 2));

	private final SituationDeclareeRepository depot = mock(SituationDeclareeRepository.class);
	private final CreditDeclareRepository credits = mock(CreditDeclareRepository.class);
	private final EpargneDeclareeRepository epargnes = mock(EpargneDeclareeRepository.class);
	private final SituationFinanciereRepository conso = mock(SituationFinanciereRepository.class);
	private final Baremes baremes = mock(Baremes.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final SituationsDeclarees situations = new SituationsDeclarees(depot, credits, epargnes, conso, baremes,
			dateMetier, d("35"));

	private final SituationDeclaree situation = SituationDeclaree.vide();
	private final List<CreditDeclare> creditsEnBase = new ArrayList<>();
	private final List<EpargneDeclaree> epargnesEnBase = new ArrayList<>();
	private long prochainId = 1;

	private static BigDecimal d(String valeur) {
		return valeur == null ? null : new BigDecimal(valeur);
	}

	@BeforeEach
	void contexte() {
		le(JOUR);
		when(depot.findById(CLIENTE)).thenReturn(Optional.of(situation));
		when(depot.verrouiller(CLIENTE)).thenReturn(Optional.of(situation));
		when(baremes.trouver(any(), any())).thenReturn(Optional.of(Map.of(TypeBareme.LOYERS_RECUS_COMPTES, d("70"))));
		when(depot.nouveauNumeroSalaire()).thenReturn(1L, 2L, 3L, 4L);
		when(credits.findByCustomerIdOrderById(CLIENTE)).thenAnswer(a -> List.copyOf(creditsEnBase));
		when(credits.save(any())).thenAnswer(a -> ajouter(creditsEnBase, a.getArgument(0)));
		when(epargnes.findByCustomerIdOrderById(CLIENTE)).thenAnswer(a -> List.copyOf(epargnesEnBase));
		when(epargnes.save(any())).thenAnswer(a -> ajouter(epargnesEnBase, a.getArgument(0)));
		doAnswer(a -> creditsEnBase.removeAll(List.copyOf(a.<Collection<CreditDeclare>>getArgument(0))))
				.when(credits).deleteAll(any());
	}

	private <T> T ajouter(List<T> table, T ligne) {
		ReflectionTestUtils.setField(ligne, "id", prochainId++);
		table.add(ligne);
		return ligne;
	}

	private void le(LocalDate jour) {
		when(dateMetier.aujourdhui()).thenReturn(jour);
		when(dateMetier.maintenant()).thenReturn(jour.atTime(10, 0).atZone(DateMetier.PARIS));
	}

	private static DossierImmobilier dossier(UsageBien usage) {
		DossierImmobilier d = new DossierImmobilier(CLIENTE, OffsetDateTime.parse("2026-12-24T10:00:00+01:00"));
		d.decrire(new Bien(Avancement.JE_CHERCHE, NatureBien.ANCIEN, usage, "33", null, null, null, null, null));
		return d;
	}

	private final DossierImmobilier principale = dossier(UsageBien.RESIDENCE_PRINCIPALE);

	private void revenus(DossierImmobilier d, String loyersRecus) {
		situations.declarerRevenus(d, new SaisieRevenus(1L, situation.getVersion(), List.of(SALAIRE), null, null, null, d(loyersRecus)));
	}

	private void charges(DossierImmobilier d, Boolean aucun, List<SaisieCredit> saisis, String loyer, String pension) {
		situations.declarerCharges(d, new SaisieCharges(1L, situation.getVersion(), aucun, saisis, d(loyer), d(pension)));
	}

	private static SaisieCredit auto(Long id, Boolean solde) {
		return new SaisieCredit(id, TypeCredit.AUTO, d("200"), d("5000"), LocalDate.of(2028, 6, 30), " ", solde);
	}

	private void epargne(DossierImmobilier d, List<SaisieEpargne> saisies, List<CompteUtilise> comptes, Banque banque) {
		situations.declarerEpargne(d, new SaisieEpargnes(1L, situation.getVersion(), saisies, comptes, 2, 1), banque);
	}

	private void salaires(Salaire... saisis) {
		situations.declarerRevenus(principale,
				new SaisieRevenus(1L, situation.getVersion(), List.of(saisis), null, null, null, null));
	}

	private List<Long> numeros() {
		return situation.getSalaires().stream().map(Salaire::numero).toList();
	}

	@Test
	@DisplayName("CU-604 : chaque salaire garde son numéro, même modifié, déplacé ou renvoyé sans numéro ; jamais réutilisé")
	void numerosDesSalaires() {
		Salaire autre = new Salaire(null, d("900"), Contrat.CDD, LocalDate.of(2025, 1, 6));
		salaires(SALAIRE, autre);
		assertThat(numeros()).containsExactly(1L, 2L);
		long version = situation.getVersion();
		salaires(SALAIRE, autre);
		assertThat(numeros()).containsExactly(1L, 2L);
		assertThat(situation.getVersion()).as("rien n'a changé : la confirmation reste valable").isEqualTo(version);

		salaires(new Salaire(2L, d("950"), Contrat.CDI, LocalDate.of(2025, 1, 6)));
		assertThat(numeros()).containsExactly(2L);
		salaires(new Salaire(2L, d("950"), Contrat.CDI, LocalDate.of(2025, 1, 6)), SALAIRE,
				new Salaire(2L, d("950"), Contrat.CDI, LocalDate.of(2025, 1, 6)));
		assertThat(numeros()).doesNotHaveDuplicates().startsWith(2L, 3L);
	}

	private VueSituation vue(DossierImmobilier d) {
		return situations.vue(d, MENSUALITE, null, VIDE);
	}

	private static Map<String, String> champs(Runnable action) {
		return catchThrowableOfType(SimulationImmoRefusee.class, action::run).getChamps();
	}

	@Test
	@DisplayName("Exemples : 32,02 %, loyers reçus 29,29 %, loyer actuel 52,02 % en secondaire, pension 34,31 %, soldé 27,58 %")
	void exemples() {
		assertThat(vue(principale).aCalculer()).contains("Complétez");
		revenus(principale, null);
		charges(principale, false, List.of(auto(null, false)), "900", null);
		assertThat(vue(principale).calcul().tauxEffortPct()).isEqualByComparingTo("32.02");
		assertThat(vue(principale).messageEffort()).isNull();
		VueSituation secondaire = vue(dossier(UsageBien.RESIDENCE_SECONDAIRE));
		assertThat(secondaire.calcul().tauxEffortPct()).isEqualByComparingTo("52.02");
		assertThat(secondaire.messageEffort()).contains("Vous pouvez continuer").doesNotContainIgnoringCase("refus")
				.endsWith(" peut le faire baisser. Une durée plus longue augmente le coût total.");
		// Question pas encore posée pour cet autre dossier : le crédit est compté.
		assertThat(secondaire.charges().credits().getFirst().solde()).isNull();

		revenus(principale, "600");
		assertThat(vue(principale).calcul().tauxEffortPct()).isEqualByComparingTo("29.29");
		revenus(principale, null);
		charges(principale, false, List.of(auto(1L, false)), null, "300");
		assertThat(vue(principale).calcul().tauxEffortPct()).isEqualByComparingTo("34.31");
		charges(principale, false, List.of(auto(1L, true)), null, null);
		assertThat(vue(principale).calcul().tauxEffortPct()).isEqualByComparingTo("27.58");
		assertThat(vue(principale).charges().credits()).hasSize(1);
	}

	@Test
	@DisplayName("Version : change avec le contenu, pas avec la date seule ; version dépassée ou absente : message, rien n'est écrit")
	void versions() {
		revenus(principale, null);
		assertThat(situations.version(CLIENTE)).isEqualTo(1);
		le(JOUR.plusDays(3));
		revenus(principale, null);
		assertThat(situations.version(CLIENTE)).isEqualTo(1);
		assertThat(situations.effaceeLe(CLIENTE)).isEqualTo("2027-12-27");
		charges(principale, false, List.of(auto(null, false)), null, null);
		charges(principale, false, List.of(auto(1L, true)), null, null);
		assertThat(situations.version(CLIENTE)).isEqualTo(2);
		charges(principale, true, null, null, null);
		assertThat(situations.version(CLIENTE)).isEqualTo(3);
		assertThat(creditsEnBase).isEmpty();
		for (Long version : new Long[] { 2L, null }) {
			assertThatThrownBy(() -> situations.declarerCharges(principale, new SaisieCharges(1L, version, true, null, null, null)))
					.hasMessage(SituationsDeclarees.VERSION_DEPASSEE);
		}
		assertThatThrownBy(() -> charges(principale, false, List.of(auto(99L, true)), null, null))
				.hasMessage(SituationsDeclarees.VERSION_DEPASSEE);
	}

	@Test
	@DisplayName("Revenus : primes et activité par année, erreurs par champ, 30 lignes au plus")
	void revenusAnnuels() {
		situations.declarerRevenus(principale, new SaisieRevenus(1L, 0L, null, Map.of(2025, d("3000"), 2024, d("1800")),
				Map.of(2025, d("30000"), 2024, d("36000"), 2023, d("42000")), null, null));
		assertThat(vue(principale).calcul().primes()).isEqualByComparingTo("200");
		assertThat(vue(principale).calcul().independant()).isEqualByComparingTo("3000");
		Salaire faux = new Salaire(null, d("0"), null, JOUR.plusDays(1));
		assertThat(champs(() -> situations.declarerRevenus(principale, new SaisieRevenus(1L, 1L,
				List.of(faux, new Salaire(null, null, Contrat.CDD, null)), Map.of(2026, d("1"), 2025, d("1.234")), Map.of(2022, d("5")), d("-1"), null))))
				.containsOnlyKeys("salaires-0-montant", "salaires-0-contrat", "salaires-0-debut", "salaires-1-montant",
						"salaires-1-debut", "primes-2026", "primes-2025", "independant-2022", "pensionsRecues");
		assertThat(champs(() -> situations.declarerRevenus(principale,
				new SaisieRevenus(1L, 1L, Collections.nCopies(31, SALAIRE), null, null, null, null)))).containsOnlyKeys("salaires");
	}

	@Test
	@DisplayName("Crédits : erreurs par champ ; fin avant le premier remboursement (4 mois) : signalé, toujours compté")
	void credits() {
		assertThat(champs(() -> charges(principale, null, null, "-1", null))).containsOnlyKeys("credits", "loyerActuel");
		assertThat(champs(() -> charges(principale, true, List.of(auto(null, true)), null, null)))
				.containsEntry("credits", SituationsDeclarees.CREDITS_OU_AUCUN);
		assertThat(champs(() -> charges(principale, false, List.of(new SaisieCredit(null, null, null, null, JOUR.minusDays(1),
				"x".repeat(101), null)), null, null))).containsOnlyKeys("credits-0-type", "credits-0-mensualite",
						"credits-0-capitalRestant", "credits-0-dateFin", "credits-0-banque", "credits-0-solde");
		revenus(principale, null);
		charges(principale, false, List.of(fini(LocalDate.of(2027, 4, 23)), fini(LocalDate.of(2027, 4, 24))), null, null);
		assertThat(vue(principale).charges().credits()).extracting(SituationsDeclarees.VueCredit::finitAvant).containsExactly(true, false);
		assertThat(vue(principale).calcul().credits()).isEqualByComparingTo("400");
	}

	private static SaisieCredit fini(LocalDate fin) {
		return new SaisieCredit(null, TypeCredit.AUTO, d("200"), d("5000"), fin, "Banque", false);
	}

	@Test
	@DisplayName("Épargne : jamais plus que le solde ou le montant déclaré ; PER en résidence principale seulement ; compte illisible gardé")
	void epargneUtilisee() {
		CompteBanque courant = new CompteBanque("COMPTE_COURANT:1", TypeProduit.COMPTE_COURANT, "FR", d("1000"));
		CompteBanque per = new CompteBanque("PER:2", TypeProduit.PER, "PER-2", d("500"));
		Banque banque = new Banque(List.of(courant, per), List.of(), Set.of());
		epargne(principale, List.of(new SaisieEpargne(null, TypeEpargne.PER, d("8000"), d("3000"))),
				List.of(new CompteUtilise(courant.cle(), d("1000")), new CompteUtilise(per.cle(), d("0"))), banque);
		assertThat(situations.vue(principale, MENSUALITE, null, banque).epargne()).satisfies(e -> {
			assertThat(e.comptes()).extracting(SituationsDeclarees.VueCompte::utilise).containsExactly(d("1000.00"), d("0"));
			assertThat(e.epargnes().getFirst().utilise()).isEqualByComparingTo("3000");
			assertThat(e.adultes()).isEqualTo(2);
		});
		assertThat(situations.soldeInsuffisant(principale, banque)).isFalse();
		assertThat(situations.soldeInsuffisant(principale, new Banque(
				List.of(new CompteBanque(courant.cle(), TypeProduit.COMPTE_COURANT, "FR", d("999.99"))), List.of(), Set.of()))).isTrue();

		epargne(principale, List.of(new SaisieEpargne(1L, TypeEpargne.PER, d("8000"), null)), null, Banque.ILLISIBLE);
		assertThat(principale.getComptesUtilises()).containsOnlyKeys(courant.cle());
		assertThat(principale.getEpargnesUtilisees()).isEmpty();

		DossierImmobilier secondaire = dossier(UsageBien.RESIDENCE_SECONDAIRE);
		assertThat(situations.vue(secondaire, MENSUALITE, null, banque).epargne()).satisfies(e -> {
			assertThat(e.epargnes()).isEmpty();
			assertThat(e.comptes()).hasSize(1);
			assertThat(e.perPropose()).isFalse();
		});
		assertThat(champs(() -> situations.declarerEpargne(secondaire, new SaisieEpargnes(1L, situation.getVersion(),
				List.of(new SaisieEpargne(null, TypeEpargne.PER, d("1"), d("2"))),
				List.of(new CompteUtilise(per.cle(), d("1")), new CompteUtilise(courant.cle(), d("1001")), new CompteUtilise("AV:9", d("1"))),
				0, null), banque))).containsOnlyKeys("comptes-PER:2", "comptes-COMPTE_COURANT:1", "comptes-AV:9", "epargnes-0-type",
						"epargnes-0-utilise", "adultes", "enfants");
	}

	@Test
	@DisplayName("Étapes à compléter : rien de déclaré, question sans réponse dans l'autre dossier, puis 12 mois")
	void aCompleter() {
		assertThat(situations.aCompleter(principale)).containsExactly(Etape.REVENUS, Etape.CHARGES, Etape.EPARGNE);
		revenus(principale, null);
		charges(principale, false, List.of(auto(null, true)), null, null);
		epargne(principale, List.of(new SaisieEpargne(null, TypeEpargne.LIVRET, d("5000"), d("4000"))), null, VIDE);
		assertThat(situations.aCompleter(principale)).isEmpty();
		DossierImmobilier autre = dossier(UsageBien.RESIDENCE_PRINCIPALE);
		assertThat(situations.aCompleter(autre)).containsExactly(Etape.CHARGES);
		// L'autre dossier ramène l'épargne déclarée sous le montant utilisé ici.
		epargne(autre, List.of(new SaisieEpargne(2L, TypeEpargne.LIVRET, d("3000"), null)), null, VIDE);
		assertThat(situations.aCompleter(principale)).containsExactly(Etape.EPARGNE);
		le(LocalDate.of(2027, 12, 24));
		assertThat(situations.aCompleter(principale)).containsExactly(Etape.REVENUS, Etape.CHARGES, Etape.EPARGNE);
		assertThat(vue(principale).revenus().declaration().aVerifier()).isTrue();
	}

	@Test
	@DisplayName("Crédit signé chez nous compté ; lecture en échec, barème absent ou revenus nuls : messages, sans blocage")
	void messages() {
		revenus(principale, "600");
		charges(principale, true, null, null, null);
		Banque signe = new Banque(List.of(), List.of(new CreditBanque("12", d("10000"), d("193.51"))), Set.of());
		assertThat(situations.vue(principale, MENSUALITE, null, signe).calcul().credits()).isEqualByComparingTo("193.51");
		VueSituation illisible = situations.vue(principale, null, "Raison du projet", Banque.ILLISIBLE);
		assertThat(illisible.messageCredits()).contains("Vous pouvez continuer");
		assertThat(illisible.messageComptes()).contains("Vous pouvez continuer");
		assertThat(illisible.aCalculer()).isEqualTo("Raison du projet");
		when(baremes.trouver(any(), any())).thenReturn(Optional.empty());
		assertThat(vue(principale).aCalculer()).isEqualTo(DossiersImmobiliers.BAREME_ABSENT);
		situations.declarerRevenus(principale, new SaisieRevenus(1L, situation.getVersion(), null, null, null, null, null));
		assertThat(vue(principale).aCalculer()).contains("supérieurs à 0 €");
	}

	@Test
	@DisplayName("Totaux du crédit conso : simple rappel daté, tant que les revenus ne sont pas détaillés")
	void rappelConso() {
		when(conso.findFirstByCustomerIdOrderByIdDesc(CLIENTE)).thenReturn(Optional.of(new SituationFinanciere(CLIENTE,
				new BudgetCliente.Budget(d("3200"), d("700"), d("150")), OffsetDateTime.parse("2026-11-02T10:00:00+01:00"))));
		assertThat(vue(principale).rappelConso().revenusNets()).isEqualByComparingTo("3200");
		assertThat(vue(principale).calcul().tauxEffortPct()).isNull();
		revenus(principale, null);
		assertThat(vue(principale).rappelConso()).isNull();
	}

}
