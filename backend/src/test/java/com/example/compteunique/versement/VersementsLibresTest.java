package com.example.compteunique.versement;

import static org.assertj.core.api.Assertions.tuple;
import com.example.compteunique.versement.VersementsLibres.LigneVue;
import com.example.compteunique.gestion.RepartitionGestionLibre.Saisie;
import com.example.compteunique.gestion.RepartitionGestionLibre.RepartitionRefusee;
import com.example.compteunique.gestion.RepartitionGestionLibre.LigneChoisie;
import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ContratIntrouvable;
import com.example.compteunique.gestion.ModeDeGestion.ContratVersement;
import com.example.compteunique.gestion.ModeDeGestion.LigneVersementLibre;
import com.example.compteunique.gestion.ModeDeGestion.ProfilNonValide;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.gestion.RepartitionGestionLibre;
import com.example.compteunique.gestion.RepartitionGestionLibre.Choix;
import com.example.compteunique.gestion.RepartitionGestionLibre.Repartition;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.recette.JournalRecette;
import com.example.compteunique.recette.PanneVersement;
import com.example.compteunique.recette.PanneVersement.PanneSimulee;
import com.example.compteunique.versement.SignatureVersement.Resultat;
import com.example.compteunique.versement.VersementsLibres.Demande;
import com.example.compteunique.versement.VersementsLibres.Vue;

// AV-03 (CU-332) / PER-05 (CU-350) : critères et décisions PO V1 à V14 du 02/12/2026 (base, SMS et gestion simulés).
class VersementsLibresTest {

	private static final ZonedDateTime DEBUT = ZonedDateTime.of(2026, 12, 2, 10, 0, 0, 0, DateMetier.PARIS);
	private static final UUID CLIENTE = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private static final String JETON = "jeton";
	private static final String BON_CODE = "123456";
	private static final String MAUVAIS_CODE = "654321";
	private static final String AV = "AV-0001";
	private static final String PER = "PER-0001";
	private static final String UC = "FR0000000001";
	private static final LocalDate LUNDI_PROCHAIN = LocalDate.of(2026, 12, 2);

	private final VersementLibreRepository versements = mock(VersementLibreRepository.class);
	private final SignatureVersementRepository signatures = mock(SignatureVersementRepository.class);
	private final ModeDeGestion gestion = mock(ModeDeGestion.class);
	private final OrdresService ordres = mock(OrdresService.class);
	private final CatalogueService catalogue = mock(CatalogueService.class);
	private final CompteService comptes = mock(CompteService.class);
	private final CompteRepository comptesVerrouilles = mock(CompteRepository.class);
	private final MouvementRepository mouvements = mock(MouvementRepository.class);
	private final DossierRepository dossiers = mock(DossierRepository.class);
	private final CodesSms codes = mock(CodesSms.class);
	private final Fonctionnalites fonctionnalites = mock(Fonctionnalites.class);
	private final DateMetier dateMetier = mock(DateMetier.class);
	private final RepartitionGestionLibre libre = mock(RepartitionGestionLibre.class);
	/** PER-08 (CU-315) : estimation fiscale ; ses règles sont testées dans FiscaliteTest. */
	private final Fiscalite fiscalite = mock(Fiscalite.class);
	/** CU-543 scénario 3 : panne simulée du prochain versement (outil de recette actif, comme en dev et qualif). */
	private final PanneVersement pannes = new PanneVersement(comptes, mock(JournalRecette.class), true);
	private final Compte compte = mock(Compte.class);
	private final Dossier dossier = mock(Dossier.class);
	private final AtomicReference<ZonedDateTime> maintenant = new AtomicReference<>(DEBUT);
	private final Map<UUID, VersementLibre> base = new HashMap<>();
	private final List<SignatureVersement> preuves = new ArrayList<>();
	private final AtomicReference<List<LigneVersementLibre>> repartition = new AtomicReference<>();

	private final VersementsLibres service = new VersementsLibres(versements, signatures, gestion, ordres, catalogue,
			comptes, comptesVerrouilles, mouvements, dossiers, codes, fonctionnalites, dateMetier, libre, fiscalite, pannes);

	@BeforeEach
	void cliente() {
		when(fiscalite.confirmer(any(), any(), any(), any(), any(), any(), any())).thenReturn(true);
		when(fonctionnalites.etats()).thenReturn(Map.of(VersementsLibres.INTERRUPTEUR, true));
		when(compte.getCustomerId()).thenReturn(CLIENTE);
		when(compte.getId()).thenReturn(7L);
		when(compte.getDossierId()).thenReturn(3L);
		when(compte.isActif()).thenReturn(true);
		when(compte.getSoldeCentimes()).thenReturn(100_000L);
		when(compte.getIbanMasque()).thenReturn("FR76 **** 1234");
		when(comptes.compteCourant(JETON)).thenReturn(compte);
		when(comptesVerrouilles.verrouiller(7L)).thenReturn(Optional.of(compte));
		naissance(LocalDate.of(1980, 11, 28));
		when(dossiers.findById(3L)).thenReturn(Optional.of(dossier));
		when(dateMetier.maintenant()).thenAnswer(appel -> maintenant.get());
		when(ordres.dateExecutionPrevue()).thenReturn(LUNDI_PROCHAIN);
		when(codes.envoyer(eq(compte), any())).thenAnswer(appel -> CodesSms.hacher(BON_CODE));
		when(gestion.contratDe(CLIENTE, AV)).thenReturn(new ContratVersement(AV, CLIENTE, Produit.AV,
				ModeGestion.PILOTEE, ProfilGestion.DYNAMIQUE));
		when(gestion.contratDe(CLIENTE, PER)).thenReturn(new ContratVersement(PER, CLIENTE, Produit.PER,
				ModeGestion.LIBRE, ProfilGestion.EQUILIBRE));
		when(gestion.contratDe(CLIENTE, "AV-AUTRE")).thenThrow(new ContratIntrouvable());
		repartition.set(List.of(new LigneVersementLibre(FondsEuros.CODE, new BigDecimal("600.00"), false),
				new LigneVersementLibre(UC, new BigDecimal("320.00"), false),
				new LigneVersementLibre("NC0000000001", new BigDecimal("80.00"), true)));
		when(gestion.repartirVersementLibre(anyString(), any())).thenAnswer(appel -> repartition.get());
		when(libre.repartir(anyString(), any(), any()))
				.thenAnswer(appel -> new Repartition(Choix.FONDS_EUROS, repartition.get()));
		when(gestion.passerVersementLibre(anyString(), any(), any())).thenAnswer(appel -> {
			UUID id = appel.getArgument(1);
			List<LigneVersementLibre> lignes = appel.getArgument(2);
			List<UUID> ids = new ArrayList<>();
			for (int i = 0; i < lignes.size(); i++) {
				ids.add(OrdresService.idOrdre(id, i));
			}
			return ids;
		});
		when(versements.verrouiller(any())).thenAnswer(appel -> Optional.ofNullable(base.get(appel.getArgument(0))));
		when(versements.findById(any())).thenAnswer(appel -> Optional.ofNullable(base.get(appel.getArgument(0))));
		when(versements.saveAndFlush(any())).thenAnswer(appel -> {
			VersementLibre v = appel.getArgument(0);
			base.put(v.getId(), v);
			return v;
		});
		when(versements.blocageEnCours(eq(CLIENTE), any())).thenAnswer(appel -> base.values().stream()
				.filter(v -> v.getCustomerId().equals(appel.getArgument(0)) && v.getBloqueJusquAu() != null
						&& v.getBloqueJusquAu().isAfter(appel.getArgument(1)))
				.map(VersementLibre::getBloqueJusquAu).max(OffsetDateTime::compareTo));
		when(versements.sansCodeAbandonnes(any())).thenAnswer(appel -> base.values().stream()
				.filter(v -> VersementLibre.A_SIGNER.equals(v.getStatut()) && v.getCodeEnvoyeLe() == null
						&& v.getCreeLe().isBefore(appel.getArgument(0)))
				.toList());
		when(versements.codesExpires(any())).thenAnswer(appel -> base.values().stream()
				.filter(v -> VersementLibre.A_SIGNER.equals(v.getStatut()) && v.getCodeEnvoyeLe() != null
						&& v.getCodeEnvoyeLe().isBefore(appel.getArgument(0)))
				.toList());
		when(signatures.save(any())).thenAnswer(appel -> {
			preuves.add(appel.getArgument(0));
			return appel.getArgument(0);
		});
	}

	private void naissance(LocalDate date) {
		when(dossier.getDateNaissance()).thenReturn(date);
	}

	private void avancer(int minutes) {
		maintenant.set(maintenant.get().plusMinutes(minutes));
	}

	private Vue saisir(UUID id, String contrat, String montant) {
		return service.saisir(JETON, new Demande(id, contrat, montant == null ? null : new BigDecimal(montant)));
	}

	private Vue verser(UUID id, String contrat, String montant) {
		saisir(id, contrat, montant);
		service.envoyerCode(JETON, id);
		return service.signer(JETON, id, BON_CODE);
	}

	private static DemandeRefusee refus(Runnable action) {
		try {
			action.run();
		} catch (DemandeRefusee refus) {
			return refus;
		}
		throw new AssertionError("refus attendu");
	}

	private List<String> resultats() {
		return preuves.stream().map(SignatureVersement::getResultat).toList();
	}

	private void rienDebite() {
		verify(compte, never()).debiter(anyLong(), any());
		verify(mouvements, never()).save(any());
		verify(gestion, never()).passerVersementLibre(anyString(), any(), any());
	}

	@Test
	@DisplayName("V14 : interrupteur « versement-libre » désactivé (preprod, prod) : toutes les étapes refusées (409)")
	void interrupteurDesactive() {
		when(fonctionnalites.etats()).thenReturn(Map.of(VersementsLibres.INTERRUPTEUR, false));
		UUID id = UUID.randomUUID();

		for (Runnable etape : List.<Runnable>of(() -> service.preparer(JETON, AV), () -> saisir(id, AV, "100"),
				() -> service.envoyerCode(JETON, id), () -> service.signer(JETON, id, BON_CODE))) {
			DemandeRefusee refus = refus(etape);
			assertThat(refus.getStatut()).isEqualTo(HttpStatus.CONFLICT);
			assertThat(refus.getMessage()).isEqualTo(VersementsLibres.INDISPONIBLE);
		}
		rienDebite();
	}

	@Test
	@DisplayName("Étape montant : compte courant débité (V3), 60 € minimum, « non déductible » pour l'assurance vie seule")
	void preparation() {
		var av = service.preparer(JETON, AV);
		var per = service.preparer(JETON, PER);

		assertThat(av.compte()).isEqualTo("FR76 **** 1234");
		assertThat(av.soldeCentimes()).isEqualTo(100_000L);
		assertThat(av.minimum()).isEqualByComparingTo("60");
		assertThat(av.nonDeductible()).isTrue();
		assertThat(per.nonDeductible()).isFalse();
		assertThat(per.mode()).isEqualTo(ModeGestion.LIBRE);
	}

	@Test
	@DisplayName("V3 : le contrat d'une autre cliente (ou inconnu) est refusé (403), rien n'est enregistré")
	void contratDUneAutreCliente() {
		assertThat(refus(() -> service.preparer(JETON, "AV-AUTRE")).getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus(() -> saisir(UUID.randomUUID(), "AV-AUTRE", "100")).getStatut())
				.isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(base).isEmpty();
	}

	@Test
	@DisplayName("V2 : 59,99 € refusé avec « Le versement minimum est de 60 € », 60 € accepté ; montant illisible refusé")
	void minimum() {
		DemandeRefusee refus = refus(() -> saisir(UUID.randomUUID(), AV, "59.99"));
		assertThat(refus.getStatut()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(refus.getMessage()).isEqualTo("Le versement minimum est de 60 €");

		assertThat(saisir(UUID.randomUUID(), AV, "60").montant()).isEqualByComparingTo("60");

		for (String montant : new String[] { null, "0", "-60", "60.001" }) {
			assertThat(refus(() -> saisir(UUID.randomUUID(), AV, montant)).getMessage())
					.isEqualTo(VersementsLibres.MONTANT_INVALIDE);
		}
		assertThat(refus(() -> service.saisir(JETON, null)).getMessage()).isEqualTo(VersementsLibres.DEMANDE_INCOMPLETE);
		assertThat(refus(() -> service.saisir(JETON, new Demande(null, AV, BigDecimal.TEN))).getStatut())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		rienDebite();
	}

	@Test
	@DisplayName("V8 : solde insuffisant à la saisie : « Solde de votre compte courant insuffisant », rien de débité")
	void soldeInsuffisantALaSaisie() {
		DemandeRefusee refus = refus(() -> saisir(UUID.randomUUID(), AV, "1000.01"));

		assertThat(refus.getStatut()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(refus.getMessage()).isEqualTo("Solde de votre compte courant insuffisant");
		rienDebite();
	}

	@Test
	@DisplayName("V7 : profil non validé en gestion pilotée ou sous mandat : refus du module Gestion transmis")
	void profilNonValide() {
		when(gestion.repartirVersementLibre(anyString(), any())).thenThrow(new ProfilNonValide());

		assertThatThrownBy(() -> saisir(UUID.randomUUID(), AV, "100")).isInstanceOf(ProfilNonValide.class)
				.hasMessage("Ce versement n'est pas possible tant que votre profil n'est pas validé.");
		rienDebite();
	}

	@Test
	@DisplayName("V1 : récapitulatif (compte débité, répartition, part non cotée, date d'investissement prévue) sans "
			+ "débit ; abandon après le récapitulatif : rien débité")
	void recapitulatif() {
		UUID id = UUID.randomUUID();

		Vue recap = saisir(id, AV, "1000");

		assertThat(recap.statut()).isEqualTo(VersementLibre.A_SIGNER);
		assertThat(recap.compte()).isEqualTo("FR76 **** 1234");
		assertThat(recap.repartition()).extracting(VersementsLibres.LigneVue::nom).first().isEqualTo("Fonds en euros");
		assertThat(recap.repartition()).extracting(VersementsLibres.LigneVue::montant)
				.usingElementComparator(BigDecimal::compareTo)
				.containsExactly(new BigDecimal("600"), new BigDecimal("320"), new BigDecimal("80"));
		assertThat(recap.partNonCotee()).isEqualByComparingTo("80");
		assertThat(recap.dateInvestissementPrevue()).isEqualTo(LUNDI_PROCHAIN);
		assertThat(recap.nonDeductible()).isTrue();
		assertThat(service.consulter(JETON, id)).isEqualTo(recap);
		rienDebite();
	}

	@Test
	@DisplayName("V1 / V8 / V11 : code valide → compte courant débité, mouvement « Versement libre Assurance vie », "
			+ "ordres passés, fiche signée (âge, encaissement) ; preuves « code envoyé » puis « correct »")
	void signatureAssuranceVie() {
		UUID id = UUID.randomUUID();

		Vue confirmation = verser(id, AV, "1000");

		verify(compte).debiter(eq(100_000L), any());
		ArgumentCaptor<Mouvement> mouvement = ArgumentCaptor.forClass(Mouvement.class);
		verify(mouvements).save(mouvement.capture());
		assertThat(mouvement.getValue().getType()).isEqualTo(Mouvement.VERSEMENT_EPARGNE);
		assertThat(mouvement.getValue().getLibelle()).isEqualTo("Versement libre Assurance vie");
		assertThat(mouvement.getValue().getBeneficiaire()).isEqualTo("Assurance vie Hi-Tech Bank " + AV);
		assertThat(mouvement.getValue().getMontantCentimes()).isEqualTo(100_000L);
		verify(gestion).passerVersementLibre(eq(AV), eq(id), any());
		assertThat(confirmation.statut()).isEqualTo(VersementLibre.SIGNE);
		assertThat(confirmation.dateEncaissement()).isEqualTo(DEBUT.toLocalDate());
		VersementLibre fiche = base.get(id);
		assertThat(fiche.getLignes()).extracting(VersementLibre.Ligne::getOrdreId)
				.containsExactly(OrdresService.idOrdre(id, 0), OrdresService.idOrdre(id, 1), OrdresService.idOrdre(id, 2));
		assertThat(fiche.getAgeTitulaire()).isEqualTo((short) 46);
		assertThat(fiche.getApres70Ans()).isFalse();
		assertThat(fiche.getCompartiment()).isNull();
		assertThat(fiche.getCodeHache()).isNull();
		assertThat(resultats()).containsExactly("CODE_ENVOYE", "CORRECT");
		assertThat(preuves).allSatisfy(p -> assertThat(p.getVersementId()).isEqualTo(id));
	}

	@Test
	@DisplayName("V12 : un versement PER est enregistré en compartiment 1, libellé « Versement libre PER », sans âge")
	void signaturePer() {
		UUID id = UUID.randomUUID();
		repartition.set(List.of(new LigneVersementLibre(FondsEuros.CODE, new BigDecimal("100.00"), false)));

		Vue confirmation = verser(id, PER, "100");

		assertThat(base.get(id).getCompartiment()).isEqualTo((short) 1);
		assertThat(base.get(id).getAgeTitulaire()).isNull();
		assertThat(base.get(id).getApres70Ans()).isNull();
		assertThat(confirmation.nonDeductible()).isFalse();
		ArgumentCaptor<Mouvement> mouvement = ArgumentCaptor.forClass(Mouvement.class);
		verify(mouvements).save(mouvement.capture());
		assertThat(mouvement.getValue().getLibelle()).isEqualTo("Versement libre PER");
	}

	@Test
	@DisplayName("PER-08 (CU-315) : PER, part déductible estimée au récapitulatif puis enregistrée à la signature, avec "
			+ "la date d'encaissement")
	void estimationFiscalePer() {
		UUID id = UUID.randomUUID();
		repartition.set(List.of(new LigneVersementLibre(FondsEuros.CODE, new BigDecimal("100.00"), false)));
		Fiscalite.Estimation estimation = mock(Fiscalite.Estimation.class);
		when(fiscalite.lire(Fiscalite.Origine.VERSEMENT_LIBRE, id.toString())).thenReturn(Optional.of(estimation));

		Vue recap = saisir(id, PER, "100");
		service.envoyerCode(JETON, id);
		Vue confirmation = service.signer(JETON, id, BON_CODE);

		LocalDate jour = DEBUT.toLocalDate();
		verify(fiscalite).estimer(eq(CLIENTE), any(), eq(Fiscalite.Origine.VERSEMENT_LIBRE), eq(id.toString()), eq(PER),
				argThat(m -> m.compareTo(new BigDecimal("100")) == 0), eq(jour));
		verify(fiscalite).confirmer(eq(CLIENTE), any(), eq(Fiscalite.Origine.VERSEMENT_LIBRE), eq(id.toString()),
				eq(PER), any(), eq(jour));
		verify(fiscalite).signer(Fiscalite.Origine.VERSEMENT_LIBRE, id.toString(), PER);
		assertThat(recap.estimationFiscale()).isSameAs(estimation);
		assertThat(confirmation.estimationFiscale()).isSameAs(estimation);
	}

	@Test
	@DisplayName("PER-08 (CU-315, décision F) : estimation fiscale changée depuis le récapitulatif : 409, ni débit ni "
			+ "ordre, nouveau code nécessaire")
	void estimationFiscaleChangee() {
		UUID id = UUID.randomUUID();
		repartition.set(List.of(new LigneVersementLibre(FondsEuros.CODE, new BigDecimal("100.00"), false)));
		saisir(id, PER, "100");
		service.envoyerCode(JETON, id);
		when(fiscalite.confirmer(any(), any(), any(), any(), any(), any(), any())).thenReturn(false);

		DemandeRefusee refus = refus(() -> service.signer(JETON, id, BON_CODE));

		assertThat(refus.getStatut()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(refus.getMessage()).isEqualTo(VersementsLibres.ESTIMATION_CHANGEE);
		verify(compte, never()).debiter(anyLong(), any());
		verify(gestion, never()).passerVersementLibre(anyString(), any(), any());
		verify(fiscalite, never()).signer(any(), any(), any());
		assertThat(base.get(id).getStatut()).isEqualTo(VersementLibre.A_SIGNER);
		assertThat(base.get(id).getCodeHache()).isNull();
	}

	@Test
	@DisplayName("PER-08 (CU-315) : assurance vie, aucune estimation fiscale")
	void assuranceVieSansFiscalite() {
		Vue confirmation = verser(UUID.randomUUID(), AV, "1000");

		assertThat(confirmation.estimationFiscale()).isNull();
		verify(fiscalite, never()).estimer(any(), any(), any(), any(), any(), any(), any());
		verify(fiscalite, never()).confirmer(any(), any(), any(), any(), any(), any(), any());
		verify(fiscalite, never()).signer(any(), any(), any());
	}

	@Test
	@DisplayName("CU-543 scénario 3 : panne armée → erreur inattendue avant le débit (ni débit, ni ordre, ni "
			+ "signature) ; elle ne vaut qu'une fois : le versement suivant est signé normalement")
	void panneSimuleeAvantLeDebitPuisDesarmee() {
		UUID id = UUID.randomUUID();
		pannes.choisir(CLIENTE, true);
		assertThat(pannes.armee(CLIENTE)).isTrue();
		saisir(id, AV, "1000");
		service.envoyerCode(JETON, id);

		assertThatThrownBy(() -> service.signer(JETON, id, BON_CODE)).isInstanceOf(PanneSimulee.class);

		verify(compte, never()).debiter(anyLong(), any());
		verify(gestion, never()).passerVersementLibre(anyString(), any(), any());
		verify(mouvements, never()).save(any());
		assertThat(base.get(id).estSigne()).isFalse();
		assertThat(pannes.armee(CLIENTE)).isFalse();

		Vue confirmation = service.signer(JETON, id, BON_CODE);

		assertThat(confirmation.statut()).isEqualTo(VersementLibre.SIGNE);
		verify(compte, times(1)).debiter(eq(100_000L), any());
	}

	@Test
	@DisplayName("CU-543 : la panne peut être annulée avant le versement")
	void panneAnnulee() {
		pannes.choisir(CLIENTE, true);
		pannes.choisir(CLIENTE, false);

		assertThat(pannes.armee(CLIENTE)).isFalse();
		assertThat(verser(UUID.randomUUID(), AV, "1000").statut()).isEqualTo(VersementLibre.SIGNE);
	}

	@Test
	@DisplayName("V8 : double clic sur la validation du code (ou demande reçue deux fois) : un seul débit, un seul "
			+ "passage d'ordres ; une nouvelle saisie après signature renvoie la confirmation")
	void doubleClic() {
		UUID id = UUID.randomUUID();
		verser(id, AV, "1000");

		Vue encore = service.signer(JETON, id, BON_CODE);
		Vue code = service.envoyerCode(JETON, id);
		Vue saisie = saisir(id, AV, "500");

		verify(compte, times(1)).debiter(anyLong(), any());
		verify(gestion, times(1)).passerVersementLibre(anyString(), any(), any());
		verify(mouvements, times(1)).save(any());
		assertThat(encore.statut()).isEqualTo(VersementLibre.SIGNE);
		assertThat(code.statut()).isEqualTo(VersementLibre.SIGNE);
		assertThat(saisie.montant()).isEqualByComparingTo("1000");
		verify(codes, times(1)).envoyer(any(), any());
	}

	@Test
	@DisplayName("V1 : signature sans code demandé refusée ; code faux : 400 et preuve « incorrect », rien débité")
	void codeFaux() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "100");
		assertThat(refus(() -> service.signer(JETON, id, BON_CODE)).getMessage()).isEqualTo(VersementsLibres.CODE_REQUIS);
		service.envoyerCode(JETON, id);

		DemandeRefusee refus = refus(() -> service.signer(JETON, id, MAUVAIS_CODE));

		assertThat(refus.getStatut()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(refus.getMessage()).isEqualTo(VersementsLibres.CODE_INCORRECT);
		assertThat(resultats()).containsExactly("CODE_ENVOYE", "INCORRECT");
		rienDebite();
		assertThat(service.signer(JETON, id, BON_CODE).statut()).isEqualTo(VersementLibre.SIGNE);
	}

	@Test
	@DisplayName("V1 : 3 codes faux : signature bloquée 30 minutes (423), aussi pour un nouveau code ou une nouvelle "
			+ "saisie du même contrat ; rien débité ; le versement bloqué est abandonné (PO 03/12/2026) ; après 30 "
			+ "minutes, un nouveau versement peut être signé")
	void troisCodesFaux() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "100");
		service.envoyerCode(JETON, id);
		refus(() -> service.signer(JETON, id, MAUVAIS_CODE));
		refus(() -> service.signer(JETON, id, MAUVAIS_CODE));

		DemandeRefusee bloque = refus(() -> service.signer(JETON, id, MAUVAIS_CODE));

		assertThat(bloque.getStatut()).isEqualTo(HttpStatus.LOCKED);
		assertThat(bloque.getMessage()).isEqualTo("Trois codes erronés : la signature est bloquée jusqu'à 10 h 30.");
		assertThat(resultats()).containsExactly("CODE_ENVOYE", "INCORRECT", "INCORRECT", "BLOQUE", "ABANDONNE");
		assertThat(base.get(id).getStatut()).isEqualTo(VersementLibre.ABANDONNE);
		assertThat(refus(() -> service.envoyerCode(JETON, id)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		assertThat(refus(() -> service.signer(JETON, id, BON_CODE)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		UUID autre = UUID.randomUUID();
		saisir(autre, AV, "100");
		assertThat(refus(() -> service.envoyerCode(JETON, autre)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		rienDebite();

		avancer(30);
		assertThat(refus(() -> service.envoyerCode(JETON, id)).getStatut()).isEqualTo(HttpStatus.GONE);
		service.envoyerCode(JETON, autre);
		assertThat(base.get(autre).getCodesFaux()).isZero();
		assertThat(service.signer(JETON, autre, BON_CODE).statut()).isEqualTo(VersementLibre.SIGNE);
		assertThat(base.get(id).getStatut()).isEqualTo(VersementLibre.ABANDONNE);
	}

	@Test
	@DisplayName("PO 03/12/2026 : code expiré (plus de 5 minutes) à la signature : 410, versement « abandonné » gardé "
			+ "pour la trace (preuves « expiré » puis « abandonné »), rien débité, aucun ordre ; ni nouveau code, ni "
			+ "signature, ni nouvelle saisie sur ce versement ; une nouvelle tentative crée un nouveau versement")
	void codeExpireAbandon() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "100");
		service.envoyerCode(JETON, id);
		avancer(6);

		DemandeRefusee refus = refus(() -> service.signer(JETON, id, BON_CODE));

		assertThat(refus.getStatut()).isEqualTo(HttpStatus.GONE);
		assertThat(refus.getMessage()).isEqualTo(VersementsLibres.ABANDON);
		assertThat(resultats()).containsExactly("CODE_ENVOYE", "EXPIRE", "ABANDONNE");
		VersementLibre abandonne = base.get(id);
		assertThat(abandonne.getStatut()).isEqualTo(VersementLibre.ABANDONNE);
		assertThat(abandonne.getAbandonneLe()).isEqualTo(maintenant.get().toOffsetDateTime());
		assertThat(abandonne.getCodeHache()).isNull();
		assertThat(abandonne.getMontant()).isEqualByComparingTo("100");
		rienDebite();
		verify(gestion, never()).passerVersementLibre(anyString(), any(), any());

		assertThat(refus(() -> service.envoyerCode(JETON, id)).getStatut()).isEqualTo(HttpStatus.GONE);
		assertThat(refus(() -> service.signer(JETON, id, BON_CODE)).getStatut()).isEqualTo(HttpStatus.GONE);
		assertThat(refus(() -> saisir(id, AV, "100")).getStatut()).isEqualTo(HttpStatus.GONE);
		rienDebite();

		UUID nouveau = UUID.randomUUID();
		saisir(nouveau, AV, "100");
		service.envoyerCode(JETON, nouveau);
		assertThat(service.signer(JETON, nouveau, BON_CODE).statut()).isEqualTo(VersementLibre.SIGNE);
		assertThat(base.get(id).getStatut()).isEqualTo(VersementLibre.ABANDONNE);
		verify(mouvements, times(1)).save(any());
	}

	@Test
	@DisplayName("PO 03/12/2026 : nouveau code demandé après expiration : 410, versement abandonné, aucun SMS envoyé")
	void nouveauCodeApresExpiration() {
		UUID id = UUID.randomUUID();
		saisir(id, PER, "60");
		service.envoyerCode(JETON, id);
		avancer(6);

		assertThat(refus(() -> service.envoyerCode(JETON, id)).getMessage()).isEqualTo(VersementsLibres.ABANDON);

		assertThat(base.get(id).getStatut()).isEqualTo(VersementLibre.ABANDONNE);
		assertThat(resultats()).containsExactly("CODE_ENVOYE", "EXPIRE", "ABANDONNE");
		verify(codes, times(1)).envoyer(any(), any());
		rienDebite();
	}

	@Test
	@DisplayName("PO 03/12/2026 : tâche de chaque minute : un versement « à signer » dont le code a expiré passe à "
			+ "« abandonné » sans action de la cliente ; code encore valide, versement sans code demandé et versement "
			+ "signé inchangés ; jamais rien débité")
	void tacheAbandonDesCodesExpires() {
		UUID expire = UUID.randomUUID();
		saisir(expire, AV, "100");
		service.envoyerCode(JETON, expire);
		UUID signe = UUID.randomUUID();
		saisir(signe, AV, "100");
		service.envoyerCode(JETON, signe);
		service.signer(JETON, signe, BON_CODE);
		avancer(4);
		UUID valide = UUID.randomUUID();
		saisir(valide, AV, "100");
		service.envoyerCode(JETON, valide);
		UUID sansCode = UUID.randomUUID();
		saisir(sansCode, AV, "100");
		avancer(2);

		assertThat(service.abandonnerLesCodesExpires()).isEqualTo(1);

		assertThat(base.get(expire).getStatut()).isEqualTo(VersementLibre.ABANDONNE);
		assertThat(base.get(valide).getStatut()).isEqualTo(VersementLibre.A_SIGNER);
		assertThat(base.get(sansCode).getStatut()).isEqualTo(VersementLibre.A_SIGNER);
		assertThat(base.get(signe).getStatut()).isEqualTo(VersementLibre.SIGNE);
		assertThat(service.abandonnerLesCodesExpires()).isZero();
		verify(mouvements, times(1)).save(any());
		assertThat(service.signer(JETON, valide, BON_CODE).statut()).isEqualTo(VersementLibre.SIGNE);
	}

	@Test
	@DisplayName("PO 03/12/2026 : versement quitté avant toute demande de code : toujours « à signer » à 29 minutes, "
			+ "« abandonné » 30 minutes après sa création (même s'il a été modifié entre-temps) ; rien débité ; une "
			+ "nouvelle tentative crée un nouveau versement")
	void sansCodeAbandonne30MinutesApresCreation() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "100");
		avancer(20);
		saisir(id, AV, "150");
		avancer(9);

		assertThat(service.abandonnerLesCodesExpires()).isZero();
		assertThat(base.get(id).getStatut()).isEqualTo(VersementLibre.A_SIGNER);

		avancer(2);
		assertThat(service.abandonnerLesCodesExpires()).isEqualTo(1);

		VersementLibre abandonne = base.get(id);
		assertThat(abandonne.getStatut()).isEqualTo(VersementLibre.ABANDONNE);
		assertThat(abandonne.getAbandonneLe()).isEqualTo(maintenant.get().toOffsetDateTime());
		assertThat(resultats()).containsExactly("ABANDONNE");
		rienDebite();
		assertThat(refus(() -> service.envoyerCode(JETON, id)).getStatut()).isEqualTo(HttpStatus.GONE);
		UUID nouveau = UUID.randomUUID();
		saisir(nouveau, AV, "150");
		service.envoyerCode(JETON, nouveau);
		assertThat(service.signer(JETON, nouveau, BON_CODE).statut()).isEqualTo(VersementLibre.SIGNE);
	}

	@Test
	@DisplayName("PO 03/12/2026 : 3 codes faux sur l'assurance vie : la signature sur le PER est bloquée aussi (423) "
			+ "jusqu'à la fin des 30 minutes ; rien débité ; après 30 minutes, versement PER signé")
	void blocageSurTousLesContratsDeLaCliente() {
		UUID av = UUID.randomUUID();
		saisir(av, AV, "100");
		service.envoyerCode(JETON, av);
		refus(() -> service.signer(JETON, av, "000000"));
		refus(() -> service.signer(JETON, av, "000000"));
		assertThat(refus(() -> service.signer(JETON, av, "000000")).getStatut()).isEqualTo(HttpStatus.LOCKED);

		UUID per = UUID.randomUUID();
		saisir(per, PER, "60");
		assertThat(refus(() -> service.envoyerCode(JETON, per)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		assertThat(refus(() -> service.signer(JETON, per, BON_CODE)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		avancer(29);
		assertThat(refus(() -> service.envoyerCode(JETON, per)).getStatut()).isEqualTo(HttpStatus.LOCKED);
		rienDebite();

		avancer(1);
		service.envoyerCode(JETON, per);
		assertThat(service.signer(JETON, per, BON_CODE).statut()).isEqualTo(VersementLibre.SIGNE);
		assertThat(base.get(av).getStatut()).isEqualTo(VersementLibre.ABANDONNE);
	}

	@Test
	@DisplayName("Une nouvelle saisie annule le code déjà envoyé (le code reçu ne vaut que pour le montant affiché)")
	void nouvelleSaisieAnnuleLeCode() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "100");
		service.envoyerCode(JETON, id);
		saisir(id, AV, "200");

		assertThat(refus(() -> service.signer(JETON, id, BON_CODE)).getMessage()).isEqualTo(VersementsLibres.CODE_REQUIS);
		rienDebite();
	}

	@Test
	@DisplayName("Répartition changée entre le récapitulatif et la signature (mode, profil, supports) : refus, rien débité")
	void repartitionChangee() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "1000");
		service.envoyerCode(JETON, id);
		repartition.set(List.of(new LigneVersementLibre(FondsEuros.CODE, new BigDecimal("1000.00"), false)));

		DemandeRefusee refus = refus(() -> service.signer(JETON, id, BON_CODE));

		assertThat(refus.getStatut()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(refus.getMessage()).isEqualTo(VersementsLibres.REPARTITION_CHANGEE);
		rienDebite();
	}

	@Test
	@DisplayName("V8 : solde devenu insuffisant (ou compte inactif) au moment de signer : refus, rien débité")
	void soldeInsuffisantALaSignature() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "1000");
		service.envoyerCode(JETON, id);
		when(compte.getSoldeCentimes()).thenReturn(99_999L);

		DemandeRefusee refus = refus(() -> service.signer(JETON, id, BON_CODE));

		assertThat(refus.getMessage()).isEqualTo("Solde de votre compte courant insuffisant");
		rienDebite();
		when(compte.getSoldeCentimes()).thenReturn(100_000L);
		when(compte.isActif()).thenReturn(false);
		service.envoyerCode(JETON, id);
		assertThat(refus(() -> service.signer(JETON, id, BON_CODE)).getStatut()).isEqualTo(HttpStatus.CONFLICT);
		rienDebite();
	}

	@Test
	@DisplayName("V8 : échec au passage des ordres, après le débit : l'erreur remonte (transaction annulée en entier)")
	void echecPendantLaTransaction() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "1000");
		service.envoyerCode(JETON, id);
		doThrow(new IllegalStateException("panne")).when(gestion).passerVersementLibre(anyString(), any(), any());

		assertThatThrownBy(() -> service.signer(JETON, id, BON_CODE)).isInstanceOf(IllegalStateException.class);
		assertThat(base.get(id).estSigne()).isFalse();
	}

	@Test
	@DisplayName("Versement d'une autre cliente, inconnu ou sans identifiant : refusé")
	void ficheDUneAutreCliente() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "100");
		Compte autre = mock(Compte.class);
		when(autre.getCustomerId()).thenReturn(UUID.randomUUID());
		when(comptes.compteCourant("autre")).thenReturn(autre);

		assertThat(refus(() -> service.consulter("autre", id)).getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus(() -> service.envoyerCode("autre", id)).getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus(() -> service.signer("autre", id, BON_CODE)).getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus(() -> saisir(id, PER, "100")).getStatut()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(refus(() -> service.consulter(JETON, UUID.randomUUID())).getStatut()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(refus(() -> service.envoyerCode(JETON, UUID.randomUUID())).getStatut())
				.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(refus(() -> service.envoyerCode(JETON, null)).getStatut()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	@DisplayName("V11 : « après 70 ans » à partir du jour des 70 ans inclus : veille non, jour et lendemain oui")
	void seuilDes70Ans() {
		LocalDate naissance = LocalDate.of(1956, 12, 2);

		assertThat(VersementsLibres.apres70Ans(naissance, LocalDate.of(2026, 12, 1))).isFalse();
		assertThat(VersementsLibres.apres70Ans(naissance, LocalDate.of(2026, 12, 2))).isTrue();
		assertThat(VersementsLibres.apres70Ans(naissance, LocalDate.of(2026, 12, 3))).isTrue();
	}

	@Test
	@DisplayName("V11 : âge à la date d'encaissement (signature) : veille des 70 ans 69 ans, jour et lendemain 70 ans")
	void ageALEncaissement() {
		naissance(LocalDate.of(1956, 12, 3));
		UUID veille = UUID.randomUUID();
		verser(veille, AV, "100");
		naissance(LocalDate.of(1956, 12, 2));
		UUID jour = UUID.randomUUID();
		verser(jour, AV, "100");
		naissance(LocalDate.of(1956, 12, 1));
		UUID lendemain = UUID.randomUUID();
		verser(lendemain, AV, "100");

		assertThat(base.get(veille).getAgeTitulaire()).isEqualTo((short) 69);
		assertThat(base.get(veille).getApres70Ans()).isFalse();
		assertThat(base.get(jour).getAgeTitulaire()).isEqualTo((short) 70);
		assertThat(base.get(jour).getApres70Ans()).isTrue();
		assertThat(base.get(lendemain).getApres70Ans()).isTrue();
	}

	@Test
	@DisplayName("Fiche : un blocage terminé remet le compteur à zéro ; preuve : résultat et date, jamais le code")
	void preuveSansCode() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "100");
		service.envoyerCode(JETON, id);

		SignatureVersement preuve = preuves.getFirst();
		assertThat(preuve.getResultat()).isEqualTo(Resultat.CODE_ENVOYE.name());
		assertThat(preuve.getLe()).isEqualTo(DEBUT.toOffsetDateTime());
		assertThat(base.get(id).getCodeEnvoyeLe()).isEqualTo(DEBUT.toOffsetDateTime());
		assertThat(base.get(id).getSaisiLe()).isEqualTo(DEBUT.toOffsetDateTime());
		assertThat(base.get(id).getCompteSourceId()).isEqualTo(7L);
		assertThat(base.get(id).getModeGestion()).isEqualTo(ModeGestion.PILOTEE);
		assertThat(base.get(id).getCustomerId()).isEqualTo(CLIENTE);
		assertThat(base.get(id).getProduit()).isEqualTo(Produit.AV);
	}


	// GL-01 (CU-525), décisions PO du 03/12/2026 : versement libre en gestion libre (contrat PER), répartition choisie.

	private Vue saisirLibre(UUID id, String montant, RepartitionGestionLibre.Demande choix) {
		return service.saisir(JETON, new Demande(id, PER, new BigDecimal(montant), choix));
	}

	private void repartitionLibre(Choix choix, LigneVersementLibre... lignes) {
		when(libre.repartir(anyString(), any(), any())).thenReturn(new Repartition(choix, List.of(lignes)));
	}

	@Test
	@DisplayName("GL-01 critère 1 : 1 000 € en gestion libre, 60 % fonds en euros / 40 % unité de compte → deux ordres "
			+ "de 600 € et 400 € à la signature, parts gardées dans la fiche, la répartition devient la dernière validée")
	void gestionLibreNouvelleRepartition() {
		RepartitionGestionLibre.Demande choix = new RepartitionGestionLibre.Demande(Choix.NOUVELLE, Saisie.POURCENTAGE,
				List.of(new LigneChoisie(FondsEuros.CODE, new BigDecimal("60")), new LigneChoisie(UC, new BigDecimal("40"))));
		repartitionLibre(Choix.NOUVELLE,
				new LigneVersementLibre(FondsEuros.CODE, new BigDecimal("600.00"), false, new BigDecimal("60.00")),
				new LigneVersementLibre(UC, new BigDecimal("400.00"), false, new BigDecimal("40.00")));
		UUID id = UUID.randomUUID();

		Vue recap = saisirLibre(id, "1000", choix);
		assertThat(recap.choixRepartition()).isEqualTo("NOUVELLE");
		assertThat(recap.repartition()).extracting(LigneVue::montant, LigneVue::partPct)
				.containsExactly(tuple(new BigDecimal("600.00"), new BigDecimal("60.00")),
						tuple(new BigDecimal("400.00"), new BigDecimal("40.00")));
		verify(libre).repartir(PER, new BigDecimal("1000.00"), choix);
		service.envoyerCode(JETON, id);
		Vue signe = service.signer(JETON, id, BON_CODE);

		assertThat(signe.statut()).isEqualTo(VersementLibre.SIGNE);
		ArgumentCaptor<List<LigneVersementLibre>> ordresPasses = ArgumentCaptor.captor();
		verify(gestion).passerVersementLibre(eq(PER), eq(id), ordresPasses.capture());
		assertThat(ordresPasses.getValue()).extracting(LigneVersementLibre::montant)
				.containsExactly(new BigDecimal("600.00"), new BigDecimal("400.00"));
		verify(libre).valider(PER, ordresPasses.getValue());
		verify(gestion, never()).repartirVersementLibre(anyString(), any());
		// À la signature, la nouvelle répartition est refaite avec les montants affichés.
		verify(libre).repartir(PER, new BigDecimal("1000.00"), new RepartitionGestionLibre.Demande(Choix.NOUVELLE,
				Saisie.MONTANT, List.of(new LigneChoisie(FondsEuros.CODE, new BigDecimal("600.00")),
						new LigneChoisie(UC, new BigDecimal("400.00")))));
	}

	@Test
	@DisplayName("GL-01 critère 6 : « Selon ma répartition actuelle » → ordres de 300 € et 200 €, dernière répartition "
			+ "validée inchangée")
	void gestionLibreRepartitionActuelle() {
		repartitionLibre(Choix.ACTUELLE,
				new LigneVersementLibre(FondsEuros.CODE, new BigDecimal("300.00"), false, new BigDecimal("60.00")),
				new LigneVersementLibre(UC, new BigDecimal("200.00"), false, new BigDecimal("40.00")));
		UUID id = UUID.randomUUID();
		saisirLibre(id, "500", new RepartitionGestionLibre.Demande(Choix.ACTUELLE, null, null));
		service.envoyerCode(JETON, id);

		assertThat(service.signer(JETON, id, BON_CODE).statut()).isEqualTo(VersementLibre.SIGNE);
		verify(libre, never()).valider(anyString(), any());
		verify(libre, times(2)).repartir(PER, new BigDecimal("500.00"),
				new RepartitionGestionLibre.Demande(Choix.ACTUELLE, null, null));
	}

	@Test
	@DisplayName("GL-01 critère 4 et PO 03/12 point 6 : support devenu inadapté entre le récapitulatif et le code → "
			+ "refus « Ce support ne correspond pas à votre profil », versement abandonné, ni débit ni ordre")
	void gestionLibreSupportInadapteALaSignature() {
		repartitionLibre(Choix.NOUVELLE, new LigneVersementLibre(UC, new BigDecimal("500.00"), false, new BigDecimal("100.00")));
		UUID id = UUID.randomUUID();
		saisirLibre(id, "500", null);
		service.envoyerCode(JETON, id);
		when(libre.repartir(anyString(), any(), any())).thenThrow(new SupportInadapte());

		DemandeRefusee refus = refus(() -> service.signer(JETON, id, BON_CODE));

		assertThat(refus.getStatut()).isEqualTo(HttpStatus.GONE);
		assertThat(refus.getMessage()).isEqualTo("Ce support ne correspond pas à votre profil");
		assertThat(base.get(id).getStatut()).isEqualTo(VersementLibre.ABANDONNE);
		verify(compte, never()).debiter(anyLong(), any());
		verify(gestion, never()).passerVersementLibre(anyString(), any(), any());
		verify(libre, never()).valider(anyString(), any());
	}

	@Test
	@DisplayName("GL-01 critère 8 et PO 03/12 point 6 : support retiré du catalogue avant la signature → refus « Un "
			+ "support de votre répartition n'est plus disponible… », versement abandonné, ni débit ni ordre")
	void gestionLibreSupportRetireALaSignature() {
		repartitionLibre(Choix.ACTUELLE, new LigneVersementLibre(UC, new BigDecimal("500.00"), false, new BigDecimal("100.00")));
		UUID id = UUID.randomUUID();
		saisirLibre(id, "500", new RepartitionGestionLibre.Demande(Choix.ACTUELLE, null, null));
		service.envoyerCode(JETON, id);
		String message = "Un support de votre répartition n'est plus disponible. Choisissez une nouvelle répartition.";
		when(libre.repartir(anyString(), any(), any())).thenThrow(new RepartitionRefusee(message, true));

		DemandeRefusee refus = refus(() -> service.signer(JETON, id, BON_CODE));

		assertThat(refus.getStatut()).isEqualTo(HttpStatus.GONE);
		assertThat(refus.getMessage()).isEqualTo(message);
		assertThat(base.get(id).getStatut()).isEqualTo(VersementLibre.ABANDONNE);
		verify(compte, never()).debiter(anyLong(), any());
		verify(gestion, never()).passerVersementLibre(anyString(), any(), any());
	}

	@Test
	@DisplayName("GL-01 : contrat passé en gestion pilotée entre le récapitulatif et la signature → « Votre versement a "
			+ "changé depuis le récapitulatif… », rien débité ; un refus en gestion pilotée n'abandonne pas le versement")
	void gestionLibreModeChangeAvantLaSignature() {
		repartitionLibre(Choix.FONDS_EUROS,
				new LigneVersementLibre(FondsEuros.CODE, new BigDecimal("1000.00"), false, new BigDecimal("100.00")));
		UUID id = UUID.randomUUID();
		saisirLibre(id, "1000", null);
		service.envoyerCode(JETON, id);
		when(gestion.contratDe(CLIENTE, PER)).thenReturn(new ContratVersement(PER, CLIENTE, Produit.PER,
				ModeGestion.PILOTEE, ProfilGestion.EQUILIBRE));
		repartition.set(List.of(new LigneVersementLibre(FondsEuros.CODE, new BigDecimal("1000.00"), false)));

		assertThat(refus(() -> service.signer(JETON, id, BON_CODE)).getStatut()).isEqualTo(HttpStatus.CONFLICT);
		verify(compte, never()).debiter(anyLong(), any());

		when(gestion.repartirVersementLibre(anyString(), any())).thenThrow(new SupportInadapte());
		UUID autre = UUID.randomUUID();
		assertThatThrownBy(() -> saisirLibre(autre, "1000", null)).isInstanceOf(SupportInadapte.class);
	}

	@Test
	@DisplayName("GL-01 : étape montant d'un contrat en gestion libre → état de la répartition (actuelle, minimum) ; "
			+ "gestion pilotée : rien")
	void preparationGestionLibre() {
		RepartitionGestionLibre.Etat etat = new RepartitionGestionLibre.Etat(true, true, new BigDecimal("50.00"),
				List.of(), null);
		when(libre.etat(PER)).thenReturn(etat);

		assertThat(service.preparer(JETON, PER).repartitionLibre()).isEqualTo(etat);
		assertThat(service.preparer(JETON, AV).repartitionLibre()).isNull();
	}

	@Test
	@DisplayName("Recette PO 04/12/2026 : SMS du versement avec l'espace des milliers (« 1 000,00 € »), comme ailleurs")
	void smsAvecEspaceDesMilliers() {
		UUID id = UUID.randomUUID();
		saisir(id, AV, "1000");
		service.envoyerCode(JETON, id);

		ArgumentCaptor<java.util.function.UnaryOperator<String>> texte = ArgumentCaptor.captor();
		verify(codes).envoyer(eq(compte), texte.capture());
		assertThat(texte.getValue().apply("123456")).contains("votre versement de 1 000,00 € sur ")
				.contains(" est 123456. Il est valable 5 minutes.");
		assertThat(VersementsLibres.euros(new BigDecimal("1234567.5"))).isEqualTo("1 234 567,50");
		assertThat(VersementsLibres.euros(new BigDecimal("60"))).isEqualTo("60,00");
	}

}
