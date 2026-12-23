package com.example.compteunique.clausedeces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.clausedeces.ClausesDeces.Consultation;
import com.example.compteunique.clausedeces.ClausesDeces.Demande;
import com.example.compteunique.clausedeces.ClausesDeces.Vue;
import com.example.compteunique.clausedeces.SignatureClause.Resultat;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.documents.NouveauDocument;
import com.example.compteunique.documents.TypeDocument;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ContratOuvert;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.souscription.ContratsSouscrits;
import com.example.compteunique.souscription.ContratsSouscrits.ClauseInitiale;

// CU-343 / CU-620 : consultation, modification et signature d'une clause ; outil de test « acceptation ».
class ClausesDecesTest {

	private static final String JETON = "jeton";
	private static final String AV = "AV-1";
	private static final String CODE = "123456";
	private static final String SERVICE_CLIENT = "Service client — 01 23 45 67 89";
	private static final UUID CLIENTE = UUID.randomUUID();
	private static final ZonedDateTime DEBUT = ZonedDateTime.of(2026, 12, 23, 10, 0, 0, 0, DateMetier.PARIS);
	private static final OffsetDateTime SIGNEE_LE = OffsetDateTime.parse("2026-11-30T09:00:00+01:00");
	private static final Beneficiaire LEA = new Beneficiaire("Martin", "Léa", LocalDate.of(2010, 5, 1),
			new BigDecimal("100.00"));

	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final CompteService comptes = mock(CompteService.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final ModeDeGestion gestion = mock(ModeDeGestion.class);
	private final ContratsSouscrits souscriptions = mock(ContratsSouscrits.class);
	private final ClauseSigneeRepository clauses = mock(ClauseSigneeRepository.class);
	private final DemandeClauseRepository demandes = mock(DemandeClauseRepository.class);
	private final SignatureClauseRepository signatures = mock(SignatureClauseRepository.class);
	private final MesDocuments documents = mock(MesDocuments.class);
	private final CodesSms codes = mock(CodesSms.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final JournalRecette journal = mock(JournalRecette.class);
	private final Compte compte = mock(Compte.class);

	private final List<ClauseSignee> baseClauses = new ArrayList<>();
	private final Map<UUID, DemandeClause> baseDemandes = new HashMap<>();
	private final List<Resultat> preuves = new ArrayList<>();
	private ZonedDateTime maintenant = DEBUT;

	private final ClausesContrat contrats = new ClausesContrat(clauses, souscriptions);
	private final ClausesDeces service = new ClausesDeces(fonctionnalites, comptes, dossiers, gestion, contrats, clauses,
			demandes, signatures, documents, codes, dateMetier, SERVICE_CLIENT);
	private final AcceptationTest acceptation = new AcceptationTest(gestion, contrats, journal, dateMetier);

	@BeforeEach
	void cliente() {
		when(fonctionnalites.etats()).thenReturn(Map.of("beneficiaires-deces", true));
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.getDossierId()).thenReturn(3L);
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		Dossier dossier = mock(Dossier.class);
		when(dossier.getDateNaissance()).thenReturn(LocalDate.of(1980, 11, 28));
		when(dossiers.findById(3L)).thenReturn(Optional.of(dossier));
		when(dateMetier.maintenant()).thenAnswer(appel -> maintenant);
		when(codes.envoyer(eq(compte), any())).thenAnswer(appel -> CodesSms.hacher(CODE));
		contrat(AV, CLIENTE, Produit.AV);
		when(clauses.findByNumeroContratOrderByVersionDesc(any())).thenAnswer(appel -> baseClauses.stream()
				.filter(c -> appel.getArgument(0).equals(numero(c)))
				.sorted(Comparator.comparing(ClauseSignee::getVersion).reversed()).toList());
		when(clauses.save(any())).thenAnswer(appel -> enregistrer(appel.getArgument(0)));
		when(clauses.saveAndFlush(any())).thenAnswer(appel -> enregistrer(appel.getArgument(0)));
		when(demandes.saveAndFlush(any())).thenAnswer(appel -> {
			DemandeClause d = appel.getArgument(0);
			baseDemandes.put(d.getId(), d);
			return d;
		});
		when(demandes.verrouiller(any())).thenAnswer(appel -> Optional.ofNullable(baseDemandes.get(appel.<UUID>getArgument(0))));
		when(demandes.blocageEnCours(any(), any())).thenAnswer(appel -> baseDemandes.values().stream()
				.map(DemandeClause::getBloqueJusquAu)
				.filter(b -> b != null && b.isAfter(appel.getArgument(1))).findFirst());
		when(signatures.save(any())).thenAnswer(appel -> {
			preuves.add(appel.<SignatureClause>getArgument(0).getResultat());
			return appel.getArgument(0);
		});
	}

	private static String numero(ClauseSignee c) {
		return (String) org.springframework.test.util.ReflectionTestUtils.getField(c, "numeroContrat");
	}

	private ClauseSignee enregistrer(ClauseSignee clause) {
		if (!baseClauses.contains(clause)) {
			baseClauses.add(clause);
		}
		return clause;
	}

	private void contrat(String numero, UUID cliente, Produit produit) {
		when(gestion.contratOuvert(numero)).thenReturn(Optional.of(new ContratOuvert(numero, cliente, produit, SIGNEE_LE)));
	}

	private void souscrite(Clause clause) {
		when(souscriptions.clauseInitiale(AV)).thenReturn(Optional.of(new ClauseInitiale(clause, SIGNEE_LE)));
	}

	private static Clause nommee(Beneficiaire... personnes) {
		return new Clause(TypeClause.NOMMEE, null, List.of(personnes));
	}

	private Vue saisir(UUID id, int versionVue, TypeClause type, Beneficiaire... personnes) {
		return service.saisir(JETON, new Demande(id, AV, versionVue, type, List.of(personnes)));
	}

	private UUID demandeAvecCode(TypeClause type, Beneficiaire... personnes) {
		UUID id = UUID.randomUUID();
		saisir(id, 1, type, personnes);
		service.envoyerCode(JETON, id);
		return id;
	}

	private static DemandeRefusee refus(Runnable action) {
		try {
			action.run();
		} catch (DemandeRefusee refus) {
			return refus;
		}
		throw new AssertionError("refus attendu");
	}

	private void ancienneClauseEnVigueur() {
		Consultation page = service.consulter(JETON, AV);
		assertThat(page.enVigueur().version()).isEqualTo(1);
		assertThat(page.historique()).isEmpty();
		verify(documents, never()).conserver(any(), any());
	}

	@Test
	@DisplayName("Consultation : clause de la souscription à la date de signature ; sans souscription : aucun bénéficiaire, à la "
			+ "date d'ouverture ; rien n'est copié en base")
	void consultation() {
		assertThat(service.consulter(JETON, AV).enVigueur().type()).isEqualTo(TypeClause.AUCUN);
		souscrite(nommee(LEA));

		Consultation page = service.consulter(JETON, AV);

		assertThat(page.produit()).isEqualTo(Produit.AV);
		assertThat(page.enVigueur().debut()).isEqualTo(SIGNEE_LE);
		assertThat(page.enVigueur().beneficiaires()).singleElement()
				.satisfies(b -> assertThat(b.prenom()).isEqualTo("Léa"));
		assertThat(page.nonModifiable()).isNull();
		assertThat(page.serviceClient()).isNull();
		assertThat(baseClauses).isEmpty();
	}

	@Test
	@DisplayName("Signature : l'ancienne clause reste en vigueur jusqu'au bon code, puis se termine à la date de la nouvelle ; "
			+ "document au nom du contrat ; aucun nom dans le SMS ; double clic : une seule version")
	void signature() {
		souscrite(nommee(LEA));
		UUID id = demandeAvecCode(TypeClause.STANDARD);
		ancienneClauseEnVigueur();

		Vue signee = service.signer(JETON, id, CODE);
		assertThat(service.signer(JETON, id, CODE)).isEqualTo(signee);
		assertThat(service.envoyerCode(JETON, id)).isEqualTo(signee);
		assertThat(saisir(id, 1, TypeClause.AUCUN)).isEqualTo(signee);

		Consultation page = service.consulter(JETON, AV);
		assertThat(page.enVigueur().version()).isEqualTo(2);
		assertThat(page.enVigueur().texte()).isEqualTo(ClauseStandard.ACTUELLE.texte());
		assertThat(page.enVigueur().fin()).isNull();
		assertThat(page.historique()).singleElement().satisfies(c -> {
			assertThat(c.fin()).isEqualTo(page.enVigueur().debut());
			assertThat(c.beneficiaires()).hasSize(1);
		});
		ArgumentCaptor<NouveauDocument> document = ArgumentCaptor.forClass(NouveauDocument.class);
		verify(documents, times(1)).conserver(eq(CLIENTE), document.capture());
		assertThat(document.getValue().type()).isEqualTo(TypeDocument.CLAUSE_BENEFICIAIRES_DECES);
		assertThat(document.getValue().titre()).contains(AV);
		assertThat(document.getValue().contenu()).contains(AV, ClauseStandard.ACTUELLE.texte(), "23/12/2026");
		assertThat(preuves).containsExactly(Resultat.CODE_ENVOYE, Resultat.CORRECT);
		ArgumentCaptor<UnaryOperator<String>> sms = ArgumentCaptor.captor();
		verify(codes).envoyer(eq(compte), sms.capture());
		assertThat(sms.getValue().apply(CODE)).contains(CODE).doesNotContain("Martin", "Léa");
	}

	@Test
	@DisplayName("Document : personnes désignées avec leur quote-part, ou message sur la succession")
	void documentSelonLeChoix() {
		service.signer(JETON, demandeAvecCode(TypeClause.NOMMEE, LEA), CODE);
		UUID id = UUID.randomUUID();
		saisir(id, 2, TypeClause.AUCUN);
		service.envoyerCode(JETON, id);
		service.signer(JETON, id, CODE);

		ArgumentCaptor<NouveauDocument> document = ArgumentCaptor.forClass(NouveauDocument.class);
		verify(documents, times(2)).conserver(any(), document.capture());
		assertThat(document.getAllValues().getFirst().contenu())
				.contains("Léa Martin, date de naissance : 01/05/2010, quote-part : 100 %");
		assertThat(document.getAllValues().getLast().contenu()).contains(ClausesDeces.AUCUN_BENEFICIAIRE);
		assertThat(service.consulter(JETON, AV).historique()).hasSize(2);
	}

	@Test
	@DisplayName("Précision 3 : clause identique (accents, majuscules) : ni demande, ni code, ni version")
	void identique() {
		souscrite(nommee(LEA));
		assertThat(refus(() -> saisir(UUID.randomUUID(), 1, TypeClause.NOMMEE,
				new Beneficiaire("MARTIN", "lea", LEA.dateNaissance(), new BigDecimal("100")))).getMessage())
				.isEqualTo(ClausesDeces.IDENTIQUE);
		assertThat(baseDemandes).isEmpty();
		verify(codes, never()).envoyer(any(), any());
	}

	@Test
	@DisplayName("Précisions 1 et 2 : code expiré : demande abandonnée, noms effacés, preuve gardée, ancienne clause en vigueur ; "
			+ "une nouvelle demande peut suivre")
	void codeExpire() {
		UUID id = demandeAvecCode(TypeClause.NOMMEE, LEA);
		maintenant = DEBUT.plusMinutes(6);

		assertThat(refus(() -> service.signer(JETON, id, CODE)).getStatut()).isEqualTo(HttpStatus.GONE);

		assertThat(baseDemandes.get(id).clause().beneficiaires()).isEmpty();
		assertThat(preuves).containsExactly(Resultat.CODE_ENVOYE, Resultat.EXPIRE, Resultat.ABANDONNE);
		ancienneClauseEnVigueur();
		assertThat(refus(() -> service.envoyerCode(JETON, id)).getStatut()).isEqualTo(HttpStatus.GONE);
		assertThat(refus(() -> saisir(id, 1, TypeClause.NOMMEE, LEA)).getStatut()).isEqualTo(HttpStatus.GONE);
		assertThat(service.signer(JETON, demandeAvecCode(TypeClause.NOMMEE, LEA), CODE).signeLe()).isNotNull();
	}

	@Test
	@DisplayName("Précision 2 : trois codes faux : blocage de 30 minutes sur tous les contrats, noms effacés, ancienne clause en "
			+ "vigueur ; chaque saisie laisse une preuve")
	void troisCodesFaux() {
		UUID id = demandeAvecCode(TypeClause.NOMMEE, LEA);
		assertThat(refus(() -> service.signer(JETON, id, "000000")).getMessage()).isEqualTo(ClausesDeces.CODE_INCORRECT);
		assertThat(refus(() -> service.signer(JETON, id, "000000")).getMessage()).isEqualTo(ClausesDeces.CODE_INCORRECT);
		assertThat(baseDemandes.get(id).clause().beneficiaires()).hasSize(1);

		DemandeRefusee bloque = refus(() -> service.signer(JETON, id, "000000"));

		assertThat(bloque.getStatut()).isEqualTo(HttpStatus.LOCKED);
		assertThat(bloque.getMessage()).isEqualTo("Trois codes erronés : la signature est bloquée jusqu'à 10 h 30.");
		assertThat(ClausesDeces.motif(bloque)).isEqualTo("SIGNATURE_BLOQUEE");
		assertThat(baseDemandes.get(id).clause().beneficiaires()).isEmpty();
		assertThat(preuves).containsExactly(Resultat.CODE_ENVOYE, Resultat.INCORRECT, Resultat.INCORRECT, Resultat.BLOQUE,
				Resultat.ABANDONNE);
		ancienneClauseEnVigueur();
		UUID autre = UUID.randomUUID();
		saisir(autre, 1, TypeClause.STANDARD);
		assertThat(refus(() -> service.envoyerCode(JETON, autre)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		maintenant = DEBUT.plusMinutes(31);
		assertThat(service.envoyerCode(JETON, autre).codeEnvoyeLe()).isNotNull();
	}

	@Test
	@DisplayName("Précision 2 : demandes quittées : abandonnées chaque minute, noms effacés")
	void abandonProgramme() {
		UUID id = demandeAvecCode(TypeClause.NOMMEE, LEA);
		when(demandes.aAbandonner(any(), any())).thenReturn(List.of(baseDemandes.get(id)));

		assertThat(service.abandonnerLesCodesExpires()).isEqualTo(1);

		verify(demandes).aAbandonner(DEBUT.minusMinutes(5).toOffsetDateTime(), DEBUT.minusMinutes(30).toOffsetDateTime());
		assertThat(baseDemandes.get(id).clause().beneficiaires()).isEmpty();
		assertThat(preuves).endsWith(Resultat.ABANDONNE);
	}

	@Test
	@DisplayName("Règle 12, deux onglets : clause changée depuis l'affichage : signature refusée, la seconde demande est abandonnée")
	void deuxOnglets() {
		UUID premier = demandeAvecCode(TypeClause.STANDARD);
		UUID second = demandeAvecCode(TypeClause.NOMMEE, LEA);
		service.signer(JETON, premier, CODE);

		DemandeRefusee refus = refus(() -> service.signer(JETON, second, CODE));

		assertThat(refus.getMessage()).isEqualTo(ClausesDeces.CHANGEE);
		assertThat(refus.isTermine()).isTrue();
		assertThat(baseDemandes.get(second).clause().beneficiaires()).isEmpty();
		assertThat(service.consulter(JETON, AV).enVigueur().type()).isEqualTo(TypeClause.STANDARD);
		assertThat(refus(() -> saisir(UUID.randomUUID(), 1, TypeClause.AUCUN)).isTermine()).isTrue();
	}

	@Test
	@DisplayName("Précision 4 : acceptation arrivée après l'envoi du code : signature refusée ; l'outil de test copie la clause de "
			+ "souscription ; annulée, la clause redevient modifiable")
	void accepteeAvantLaSignature() {
		souscrite(nommee(LEA));
		UUID id = demandeAvecCode(TypeClause.STANDARD);
		assertThat(acceptation.lire(AV).getBeneficiaires().getFirst().aAccepte()).isFalse();

		acceptation.choisir(AV, 1, true);
		acceptation.choisir(AV, 1, true);

		assertThat(baseClauses).hasSize(1);
		DemandeRefusee refus = refus(() -> service.signer(JETON, id, CODE));
		assertThat(refus.getMessage()).isEqualTo(ClausesDeces.ACCEPTEE);
		assertThat(refus.isTermine()).isTrue();
		Consultation page = service.consulter(JETON, AV);
		assertThat(page.nonModifiable()).isEqualTo(ClausesDeces.ACCEPTEE);
		assertThat(page.serviceClient()).isEqualTo(SERVICE_CLIENT);
		assertThat(page.enVigueur().beneficiaires().getFirst().accepte()).isTrue();
		assertThat(refus(() -> saisir(UUID.randomUUID(), 1, TypeClause.AUCUN)).getMessage())
				.isEqualTo(ClausesDeces.ACCEPTEE);
		verify(journal, times(1)).enregistrer("/test/clauses-deces", "Bénéficiaire n° 1, AV-1", "non acceptée",
				"acceptée");

		acceptation.choisir(AV, 1, false);
		assertThat(service.consulter(JETON, AV).nonModifiable()).isNull();
	}

	@Test
	@DisplayName("Outil de test : contrat inconnu, rang absent ou clause sans personne nommée : refus")
	void outilDeTestRefus() {
		assertThat(refus(() -> acceptation.lire("AV-INCONNU")).getStatut()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(refus(() -> acceptation.choisir(AV, 1, true)).getMessage()).isEqualTo(AcceptationTest.SANS_BENEFICIAIRE);
		assertThat(refus(() -> acceptation.choisir(AV, null, true)).getStatut()).isEqualTo(HttpStatus.CONFLICT);
	}

	@Test
	@DisplayName("Règle 15 : contrat d'une autre cliente, inconnu, ou demande d'une autre cliente : refus 403")
	void autreCliente() {
		contrat("AV-AUTRE", UUID.randomUUID(), Produit.AV);
		for (String numero : new String[] { "AV-AUTRE", "AV-INCONNU", null }) {
			assertThat(refus(() -> service.consulter(JETON, numero)).getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
			assertThat(refus(() -> service.saisir(JETON, new Demande(UUID.randomUUID(), numero, 1, TypeClause.AUCUN, null)))
					.getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
		}
		UUID autre = UUID.randomUUID();
		baseDemandes.put(autre, new DemandeClause(autre, UUID.randomUUID(), "AV-AUTRE", SIGNEE_LE));
		assertThat(refus(() -> service.envoyerCode(JETON, autre)).getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus(() -> service.signer(JETON, autre, CODE)).getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus(() -> saisir(autre, 1, TypeClause.STANDARD)).getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	@DisplayName("Règle 15 : modifier un contrat ne change pas l'autre ; une demande ne passe pas d'un contrat à l'autre")
	void autreContrat() {
		contrat("PER-1", CLIENTE, Produit.PER);
		UUID id = demandeAvecCode(TypeClause.STANDARD);
		assertThat(refus(() -> service.saisir(JETON, new Demande(id, "PER-1", 1, TypeClause.STANDARD, null))).getStatut())
				.isEqualTo(HttpStatus.FORBIDDEN);
		service.signer(JETON, id, CODE);
		assertThat(service.consulter(JETON, "PER-1").enVigueur().type()).isEqualTo(TypeClause.AUCUN);
	}

	@Test
	@DisplayName("Interrupteur désactivé : consultation, saisie, code et signature refusés")
	void interrupteurDesactive() {
		when(fonctionnalites.etats()).thenReturn(Map.of("beneficiaires-deces", false));
		UUID id = UUID.randomUUID();
		for (Runnable action : List.<Runnable>of(() -> service.consulter(JETON, AV),
				() -> saisir(id, 1, TypeClause.STANDARD), () -> service.envoyerCode(JETON, id),
				() -> service.signer(JETON, id, CODE))) {
			assertThat(refus(action).getMessage()).isEqualTo(ClausesDeces.INDISPONIBLE);
		}
	}

	@Test
	@DisplayName("Demande incomplète, inconnue ou sans code : refus ; motifs lisibles, aucun pour une erreur technique")
	void refusDivers() {
		assertThat(refus(() -> service.saisir(JETON, null)).getMessage()).isEqualTo(ClausesDeces.DEMANDE_INCOMPLETE);
		assertThat(refus(() -> service.signer(JETON, UUID.randomUUID(), CODE)).getStatut()).isEqualTo(HttpStatus.NOT_FOUND);
		UUID id = UUID.randomUUID();
		saisir(id, 1, TypeClause.STANDARD);
		assertThat(refus(() -> service.signer(JETON, id, CODE)).getMessage()).isEqualTo(ClausesDeces.CODE_REQUIS);
		assertThat(ClausesDeces.motif(new DemandeRefusee(HttpStatus.CONFLICT, ClausesDeces.ACCEPTEE)))
				.isEqualTo("CLAUSE_ACCEPTEE");
		assertThat(ClausesDeces.motif(new DemandeRefusee(HttpStatus.BAD_REQUEST, Clause.EN_DOUBLE)))
				.isEqualTo("BENEFICIAIRE_EN_DOUBLE");
		assertThat(ClausesDeces.motif(new DemandeRefusee(HttpStatus.CONFLICT, "autre"))).isEqualTo("AUTRE");
		assertThat(ClausesDeces.motif(new IllegalStateException("panne"))).isNull();
	}

	@Test
	@DisplayName("Panne pendant l'enregistrement du document : l'erreur remonte (tout est annulé, vérifié en base par "
			+ "ClausesDecesIT)")
	void panneDuDocument() {
		UUID id = demandeAvecCode(TypeClause.STANDARD);
		when(documents.conserver(any(), any())).thenThrow(new IllegalStateException("panne"));
		assertThatThrownBy(() -> service.signer(JETON, id, CODE)).isInstanceOf(IllegalStateException.class);
	}

}
