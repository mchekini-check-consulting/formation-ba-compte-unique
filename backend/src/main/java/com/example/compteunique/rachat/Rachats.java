package com.example.compteunique.rachat;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.arrondi.Arrondi;
import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.DelaiExecution;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.conformite.ControleConformite;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.fiscalite.FiscaliteAssuranceVie.PrelevementsRachat;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ContratVersement;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.ordres.OrdresService.DemandeOrdre;
import com.example.compteunique.ordres.PositionsContrat;
import com.example.compteunique.ordres.TypeOrdre;
import com.example.compteunique.rachat.AnneeFiscale.Cle;
import com.example.compteunique.rachat.EstimationRachat.Resultat;
import com.example.compteunique.registre.Registre;
import com.example.compteunique.registre.Registre.SituationContrat;

/**
 * AV-11 (CU-340) : rachat partiel d'une assurance vie de la cliente connectée, décisions PO du 22/12/2026 :
 * <ul>
 * <li>montant brut, 60 € minimum, au moins 60 € restant sur le contrat (sinon clôture, CU-341) ; dans les trois modes de
 * gestion, au prorata du disponible de tous les supports, ou un seul support en gestion libre ;</li>
 * <li>aucun contrôle du profil investisseur ni de la qualité PPE ; gel des avoirs : {@link RachatsControles} ;</li>
 * <li>signature par code SMS, mêmes règles que le versement libre ; ordres passés tous ensemble ou aucun ;</li>
 * <li>tout est estimé jusqu'à l'exécution ; le montant réel et le virement : {@link CalculPaiements}.</li>
 * </ul>
 */
@Service
@Loggable
public class Rachats {

	static final String INTERRUPTEUR = "rachat";
	static final BigDecimal MINIMUM = new BigDecimal("60");
	static final Duration BLOCAGE = Duration.ofMinutes(30);
	/** Demande quittée avant tout code : abandonnée 30 minutes après sa création, comme le versement libre. */
	static final Duration SANS_CODE = Duration.ofMinutes(30);

	static final String INDISPONIBLE = "Les rachats sur votre contrat seront bientôt disponibles.";
	static final String CONTRAT_INACCESSIBLE = "Ce contrat n'est pas accessible.";
	static final String RESERVE_AV = "Le rachat est réservé à l'assurance vie.";
	static final String DEMANDE_INCOMPLETE = "Demande incomplète : recommencez votre rachat.";
	static final String MONTANT_INVALIDE = "Saisissez un montant en euros et centimes.";
	static final String MESSAGE_MINIMUM = "Le montant minimum d'un rachat est de 60 €";
	static final String SOLDE_MINIMUM = "Le solde minimum est de 60 €. Vous pouvez racheter la totalité du contrat";
	static final String DISPONIBLE = "Montant disponible : %s €";
	static final String CHOIX_RESERVE_LIBRE = "Choisir un support est réservé à la gestion libre.";
	static final String NON_DETENU = "Ce support n'est pas détenu sur votre contrat.";
	static final String INCONNU = "Ce rachat est introuvable : recommencez votre saisie.";
	static final String CODE_REQUIS = "Demandez un code pour signer.";
	static final String ABANDON = "Code expiré sans signature : ce rachat est abandonné. Recommencez votre rachat.";
	static final String CODE_INCORRECT = "Code incorrect : vérifiez-le ou demandez un nouveau code.";
	static final String BLOQUE = "Trois codes erronés : la signature est bloquée jusqu'à %s.";
	static final String RECAPITULATIF_CHANGE = "Votre rachat a changé depuis le récapitulatif (montants, supports ou "
			+ "fiscalité) : recommencez votre saisie pour voir le nouveau récapitulatif avant de signer.";

	/** CU-543 : code lisible de chaque refus, pour le champ motif de la ligne « rachat refusé ». */
	private static final Map<String, String> MOTIFS = Map.ofEntries(Map.entry(INDISPONIBLE, "FONCTION_INDISPONIBLE"),
			Map.entry(CONTRAT_INACCESSIBLE, "CONTRAT_INACCESSIBLE"), Map.entry(RESERVE_AV, "PRODUIT_NON_RACHETABLE"),
			Map.entry(DEMANDE_INCOMPLETE, "DEMANDE_INCOMPLETE"), Map.entry(MONTANT_INVALIDE, "MONTANT_INVALIDE"),
			Map.entry(MESSAGE_MINIMUM, "MONTANT_SOUS_MINIMUM"), Map.entry(SOLDE_MINIMUM, "RESTE_SOUS_MINIMUM"),
			Map.entry(CHOIX_RESERVE_LIBRE, "GESTION_NON_LIBRE"), Map.entry(NON_DETENU, "SUPPORT_NON_DETENU"),
			Map.entry(INCONNU, "RACHAT_INCONNU"), Map.entry(CODE_REQUIS, "CODE_NON_DEMANDE"),
			Map.entry(ABANDON, "CODE_EXPIRE"), Map.entry(CODE_INCORRECT, "CODE_SMS_FAUX"),
			Map.entry(RECAPITULATIF_CHANGE, "RECAPITULATIF_CHANGE"),
			Map.entry(ControleConformite.NE_PEUT_PAS_ABOUTIR, "CONFORMITE_BLOQUE"),
			Map.entry(ControleConformite.SANS_RESULTAT, "CONFORMITE_SANS_REPONSE"));

	static final String NOM_FONDS_EUROS = "Fonds en euros";
	private static final int ECHELLE = 2;
	private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRENCH);

	/** Un support détenu et son montant disponible (hors ordres en cours). */
	public record SupportDisponible(String codeSupport, String nom, BigDecimal disponible) {
	}

	/**
	 * Étape « saisie ». supports : à choisir, en gestion libre seulement ; optionPossible : contrat de moins de 8 ans à
	 * l'exécution ; optionFixee : choix déjà fait pour l'année d'exécution, vide sinon.
	 */
	public record Preparation(String numeroContrat, ModeGestion mode, BigDecimal minimum, BigDecimal disponible,
			String compte, List<SupportDisponible> supports, boolean optionPossible, OptionFiscale optionFixee,
			int anneeExecution) {
	}

	/** Saisie : montant brut ; support vide = tous les supports ; option sans effet à partir de 8 ans. */
	public record Demande(UUID id, String numeroContrat, BigDecimal montant, String support, OptionFiscale option) {
	}

	public record LigneVue(String codeSupport, String nom, BigDecimal montant) {
	}

	/** Un virement prévu ; plusTard : supports dont la valeur liquidative n'est pas publiée chaque jour. */
	public record VirementPrevu(BigDecimal montant, BigDecimal net, String delai, boolean plusTard) {
	}

	/**
	 * Récapitulatif (à signer) ou confirmation (signé). impot vide : option barème ; optionFiscale vide : 8 ans ou plus ;
	 * optionFixee : choix déjà fait par un autre rachat de l'année ; anneeSuivante : exécution prévue l'année suivante.
	 */
	public record Vue(UUID id, String numeroContrat, BigDecimal montant, List<LigneVue> repartition,
			OptionFiscale optionFiscale, boolean optionFixee, BigDecimal gains, BigDecimal abattementUtilise,
			BigDecimal abattementRestant, BigDecimal impot, BigDecimal prelevementsSociaux, BigDecimal net,
			String compte, LocalDate dateExecutionPrevue, boolean aPartirDu, String delai,
			List<VirementPrevu> virements, int anneeExecution, boolean anneeSuivante, DemandeRachat.Statut statut,
			OffsetDateTime codeEnvoyeLe, OffsetDateTime signeLe) {
	}

	/** Contrôles réussis : ce qui serait signé maintenant. */
	private record Evaluation(Map<String, BigDecimal> repartition, Resultat fiscalite, LocalDate execution) {
	}

	private final Fonctionnalites fonctionnalites;
	private final CompteService comptes;
	private final ModeDeGestion gestion;
	private final OrdresService ordres;
	private final PositionsContrat positions;
	private final CatalogueService catalogue;
	private final Registre registre;
	private final EstimationRachat estimation;
	private final DemandeRachatRepository demandes;
	private final SignatureRachatRepository signatures;
	private final AnneeFiscaleRepository annees;
	private final CodesSms codes;
	private final DateMetier dateMetier;

	@SuppressWarnings("java:S107") // un service de module qui appelle plusieurs fonctions publiques (ADR-001)
	public Rachats(Fonctionnalites fonctionnalites, CompteService comptes, ModeDeGestion gestion, OrdresService ordres,
			PositionsContrat positions, CatalogueService catalogue, Registre registre, EstimationRachat estimation,
			DemandeRachatRepository demandes, SignatureRachatRepository signatures, AnneeFiscaleRepository annees,
			CodesSms codes, DateMetier dateMetier) {
		this.fonctionnalites = fonctionnalites;
		this.comptes = comptes;
		this.gestion = gestion;
		this.ordres = ordres;
		this.positions = positions;
		this.catalogue = catalogue;
		this.registre = registre;
		this.estimation = estimation;
		this.demandes = demandes;
		this.signatures = signatures;
		this.annees = annees;
		this.codes = codes;
		this.dateMetier = dateMetier;
	}

	/** Étape « saisie » d'une assurance vie de la cliente connectée (lecture seule). */
	@Transactional(readOnly = true)
	public Preparation preparer(String jetonSession, String numeroContrat) {
		exigerOuvert();
		Compte compte = comptes.compteCourant(jetonSession);
		ContratVersement contrat = contrat(compte, numeroContrat);
		Map<String, BigDecimal> disponibles = disponibles(contrat.numeroContrat());
		LocalDate execution = ordres.dateExecutionPrevue();
		List<SupportDisponible> supports = contrat.mode() == ModeGestion.LIBRE
				? disponibles.entrySet().stream().map(e -> new SupportDisponible(e.getKey(), nom(e.getKey()), e.getValue()))
						.toList()
				: List.of();
		return new Preparation(contrat.numeroContrat(), contrat.mode(), MINIMUM, total(disponibles),
				compte.getIbanMasque(), supports,
				estimation.optionPossible(compte.getCustomerId(), contrat.numeroContrat(), execution),
				estimation.optionFixee(compte.getCustomerId(), execution).orElse(null), execution.getYear());
	}

	/**
	 * Récapitulatif : tous les contrôles, répartition et estimation, sans aucun ordre. Une nouvelle saisie remplace la
	 * précédente et annule le code envoyé ; un rachat déjà signé est renvoyé tel quel (même demande reçue deux fois).
	 */
	@Transactional
	@LogMetier(message = "rachat saisi", messageEchec = "rachat refusé")
	public Vue saisir(String jetonSession, Demande demande) {
		Activite.sansLigne(); // l'action est la signature ; seul un refus a sa ligne (comme le versement)
		try {
			return saisirControle(jetonSession, demande);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	private Vue saisirControle(String jetonSession, Demande demande) {
		exigerOuvert();
		if (demande == null || demande.id() == null || demande.montant() == null) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, DEMANDE_INCOMPLETE);
		}
		Compte compte = comptes.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		ContratVersement contrat = contrat(compte, demande.numeroContrat());
		Activite.contrat(contrat.numeroContrat());
		DemandeRachat existante = demandes.verrouiller(demande.id()).orElse(null);
		if (existante != null) {
			exigerA(existante, compte, contrat.numeroContrat());
			if (existante.estSigne()) {
				return vue(existante, compte);
			}
			if (existante.estAbandonne()) {
				throw new DemandeRefusee(HttpStatus.GONE, ABANDON);
			}
		}
		String support = demande.support() == null || demande.support().isBlank() ? null : demande.support().strip();
		BigDecimal montant = montantValide(demande.montant());
		Evaluation evaluation = evaluer(contrat, demande.id(), montant, support, demande.option());
		OffsetDateTime maintenant = maintenant();
		DemandeRachat fiche = existante != null ? existante
				: new DemandeRachat(demande.id(), compte.getCustomerId(), contrat.numeroContrat(), compte.getId(),
						maintenant);
		fiche.saisir(montant, support, evaluation.fiscalite().option(), evaluation.repartition(),
				evaluation.fiscalite().prelevements(), evaluation.execution(), maintenant);
		return vue(demandes.saveAndFlush(fiche), compte);
	}

	/** Montant, disponible et reste contrôlés, puis répartition et estimation à la date d'exécution prévue. */
	private Evaluation evaluer(ContratVersement contrat, UUID rachat, BigDecimal montant, String support,
			OptionFiscale choix) {
		Map<String, BigDecimal> disponibles = disponibles(contrat.numeroContrat());
		if (support != null) {
			if (contrat.mode() != ModeGestion.LIBRE) {
				throw new DemandeRefusee(HttpStatus.CONFLICT, CHOIX_RESERVE_LIBRE);
			}
			if (!disponibles.containsKey(support)) {
				throw new DemandeRefusee(HttpStatus.BAD_REQUEST, NON_DETENU);
			}
			disponibles.keySet().retainAll(List.of(support));
		}
		BigDecimal disponible = total(disponibles);
		if (montant.compareTo(disponible) > 0) {
			throw new DemandeRefusee(HttpStatus.UNPROCESSABLE_CONTENT, String.format(DISPONIBLE, euros(disponible)));
		}
		SituationContrat situation = registre.situation(contrat.numeroContrat());
		BigDecimal reste = Arrondi.euros(situation.valeur()).subtract(ordres.rachatsEnCours(contrat.numeroContrat()))
				.subtract(montant);
		if (reste.compareTo(MINIMUM) < 0) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SOLDE_MINIMUM);
		}
		LocalDate execution = ordres.dateExecutionPrevue();
		OptionFiscale option = estimation.optionFixee(contrat.customerId(), execution).orElse(choix);
		return new Evaluation(RepartitionRachat.repartir(montant, disponibles), estimation.estimer(contrat.customerId(),
				contrat.numeroContrat(), rachat, montant, situation, option, execution), execution);
	}

	/** Avant le contrôle de conformité et l'envoi du code : la fiche peut-elle encore être signée ? Vide si déjà signée. */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	Optional<UUID> clienteAControler(String jetonSession, UUID id) {
		Compte compte = comptes.compteCourant(jetonSession);
		DemandeRachat fiche = signable(compte, id, maintenant());
		return fiche.estSigne() ? Optional.empty() : Optional.of(compte.getCustomerId());
	}

	/** Envoie un code de signature par SMS (nouveau code après un code erroné), sauf pendant un blocage. */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	public Vue envoyerCode(String jetonSession, UUID id) {
		Compte compte = comptes.compteCourant(jetonSession);
		OffsetDateTime maintenant = maintenant();
		DemandeRachat fiche = signable(compte, id, maintenant);
		if (!fiche.estSigne()) {
			fiche.codeEnvoye(codes.envoyer(compte, code -> "Hi-Tech Bank : votre code pour signer votre rachat de "
					+ euros(fiche.getMontant()) + " € sur votre assurance vie est " + code
					+ ". Il est valable 5 minutes."), maintenant);
			tracer(fiche, SignatureRachat.Resultat.CODE_ENVOYE, maintenant);
		}
		return vue(fiche, compte);
	}

	/** Fiche signée, ou à signer : ni bloquée, ni abandonnée, ni code expiré (alors abandonnée, avec sa preuve). */
	private DemandeRachat signable(Compte compte, UUID id, OffsetDateTime maintenant) {
		exigerOuvert();
		DemandeRachat fiche = fiche(compte, id);
		if (fiche.estSigne()) {
			return fiche;
		}
		demandes.blocageEnCours(fiche.getCustomerId(), maintenant).ifPresent(jusquAu -> {
			throw bloque(jusquAu);
		});
		if (fiche.estAbandonne()) {
			throw new DemandeRefusee(HttpStatus.GONE, ABANDON);
		}
		if (fiche.getCodeEnvoyeLe() != null && maintenant.isAfter(fiche.getCodeEnvoyeLe().plus(CodesSms.VALIDITE))) {
			tracer(fiche, SignatureRachat.Resultat.EXPIRE, maintenant);
			abandonner(fiche, maintenant);
			throw new DemandeRefusee(HttpStatus.GONE, ABANDON);
		}
		return fiche;
	}

	/**
	 * Signature. Code correct dans les 5 minutes, puis tous les contrôles refaits sous le verrou du contrat et de l'année
	 * fiscale, avant le premier ordre : tous les ordres sont passés, ou aucun. Un refus et sa preuve sont enregistrés.
	 * Déjà signé (double clic) : renvoyé tel quel.
	 */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	@LogMetier(message = "rachat signé", messageEchec = "rachat refusé")
	public Vue signer(String jetonSession, UUID id, String code) {
		try {
			return signerControle(jetonSession, id, code);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	private Vue signerControle(String jetonSession, UUID id, String code) {
		Compte compte = comptes.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		OffsetDateTime maintenant = maintenant();
		DemandeRachat fiche = signable(compte, id, maintenant);
		Activite.contrat(fiche.getNumeroContrat());
		Activite.produit(Produit.AV);
		Activite.montant(fiche.getMontant());
		if (fiche.estSigne()) {
			Activite.sansLigne(); // double clic : la ligne « rachat signé » est déjà écrite
			return vue(fiche, compte);
		}
		exigerCodeCorrect(fiche, code, maintenant);
		String contrat = fiche.getNumeroContrat();
		ordres.verrouiller(contrat);
		int annee = ordres.dateExecutionPrevue().getYear();
		AnneeFiscale anneeFiscale = verrouiller(annees, fiche.getCustomerId(), annee);
		Evaluation evaluation = evaluer(contrat(compte, contrat), fiche.getId(), fiche.getMontant(),
				fiche.getSupportChoisi(), fiche.getOptionFiscale());
		if (!memeRecapitulatif(evaluation, fiche)) {
			fiche.codeExpire();
			throw new DemandeRefusee(HttpStatus.CONFLICT, RECAPITULATIF_CHANGE);
		}
		List<UUID> ids = new ArrayList<>();
		LocalDate execution = evaluation.execution();
		for (DemandeRachat.Ligne ligne : fiche.getLignes()) {
			UUID ordreId = OrdresService.idOrdre(fiche.getId(), ids.size());
			execution = ordres.passer(new DemandeOrdre(ordreId, contrat, TypeOrdre.RACHAT, ligne.getCodeSupport(), null,
					ligne.getMontant())).ordre().getDateExecutionPrevue();
			ids.add(ordreId);
		}
		if (fiche.getOptionFiscale() != null) {
			anneeFiscale.fixer(fiche.getOptionFiscale(), fiche.getId());
		}
		fiche.signer(maintenant, execution, ids);
		return vue(fiche, compte);
	}

	private void exigerCodeCorrect(DemandeRachat fiche, String code, OffsetDateTime maintenant) {
		if (fiche.getCodeHache() == null) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, CODE_REQUIS);
		}
		switch (CodesSms.controler(fiche.getCodeHache(), fiche.getCodeEnvoyeLe(), fiche.getCodesFaux(), code,
				maintenant)) {
			case CORRECT -> tracer(fiche, SignatureRachat.Resultat.CORRECT, maintenant);
			case EXPIRE -> {
				tracer(fiche, SignatureRachat.Resultat.EXPIRE, maintenant);
				abandonner(fiche, maintenant);
				throw new DemandeRefusee(HttpStatus.GONE, ABANDON);
			}
			case INCORRECT -> {
				fiche.codeFaux();
				tracer(fiche, SignatureRachat.Resultat.INCORRECT, maintenant);
				throw new DemandeRefusee(HttpStatus.BAD_REQUEST, CODE_INCORRECT);
			}
			case INCORRECT_DERNIER -> {
				fiche.bloquer(maintenant, BLOCAGE);
				tracer(fiche, SignatureRachat.Resultat.BLOQUE, maintenant);
				abandonner(fiche, maintenant);
				throw bloque(fiche.getBloqueJusquAu());
			}
		}
	}

	/** Mêmes supports, montants et prélèvements qu'au récapitulatif ; la date peut avoir passé 12 h. */
	private static boolean memeRecapitulatif(Evaluation e, DemandeRachat fiche) {
		Map<String, BigDecimal> affichee = new LinkedHashMap<>();
		fiche.getLignes().forEach(l -> affichee.put(l.getCodeSupport(), l.getMontant()));
		return e.repartition().equals(affichee) && e.fiscalite().prelevements().equals(fiche.estimation())
				&& e.fiscalite().option() == fiche.getOptionFiscale();
	}

	/** Chaque minute : demandes au code expiré, ou sans code 30 minutes après leur création. */
	@Scheduled(fixedDelayString = "${app.rachats.abandon-ms:60000}")
	@Transactional
	public int abandonnerLesCodesExpires() {
		OffsetDateTime maintenant = maintenant();
		List<DemandeRachat> expirees = demandes.aAbandonner(maintenant.minus(CodesSms.VALIDITE),
				maintenant.minus(SANS_CODE));
		expirees.forEach(fiche -> abandonner(fiche, maintenant));
		return expirees.size();
	}

	/** Année fiscale de la cliente, créée au besoin et verrouillée jusqu'à la fin de la transaction. */
	static AnneeFiscale verrouiller(AnneeFiscaleRepository annees, UUID cliente, int annee) {
		annees.creerSiAbsente(cliente, annee);
		return annees.verrouiller(new Cle(cliente, annee)).orElseThrow();
	}

	/** CU-543 : motif lisible d'un refus (jamais de donnée de la cliente) ; null pour une erreur technique. */
	static String motif(RuntimeException refus) {
		if (!(refus instanceof DemandeRefusee) || refus.getMessage() == null) {
			return null;
		}
		String message = refus.getMessage();
		if (message.startsWith(DISPONIBLE.substring(0, DISPONIBLE.indexOf('%')))) {
			return "MONTANT_INDISPONIBLE";
		}
		if (message.startsWith(BLOQUE.substring(0, BLOQUE.indexOf('%')))) {
			return "SIGNATURE_BLOQUEE";
		}
		return MOTIFS.getOrDefault(message, "AUTRE");
	}

	private void exigerOuvert() {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, INDISPONIBLE);
		}
	}

	/** Titulaire vérifié avant contratDe, dont l'exception annulerait la transaction (erreur 500 au lieu du refus). */
	private ContratVersement contrat(Compte compte, String numeroContrat) {
		String numero = numeroContrat == null ? "" : numeroContrat.strip();
		if (gestion.titulaire(numero).filter(compte.getCustomerId()::equals).isEmpty()) {
			throw new DemandeRefusee(HttpStatus.FORBIDDEN, CONTRAT_INACCESSIBLE);
		}
		ContratVersement contrat = gestion.contratDe(compte.getCustomerId(), numero);
		if (contrat.produit() != Produit.AV) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, RESERVE_AV);
		}
		return contrat;
	}

	private DemandeRachat fiche(Compte compte, UUID id) {
		DemandeRachat fiche = demandes.verrouiller(id)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, INCONNU));
		exigerA(fiche, compte, fiche.getNumeroContrat());
		return fiche;
	}

	private static void exigerA(DemandeRachat fiche, Compte compte, String numeroContrat) {
		if (!fiche.getCustomerId().equals(compte.getCustomerId()) || !fiche.getNumeroContrat().equals(numeroContrat)) {
			throw new DemandeRefusee(HttpStatus.FORBIDDEN, CONTRAT_INACCESSIBLE);
		}
	}

	private void abandonner(DemandeRachat fiche, OffsetDateTime maintenant) {
		fiche.abandonner(maintenant);
		tracer(fiche, SignatureRachat.Resultat.ABANDONNE, maintenant);
	}

	private void tracer(DemandeRachat fiche, SignatureRachat.Resultat resultat, OffsetDateTime le) {
		signatures.save(new SignatureRachat(fiche.getId(), resultat, le));
	}

	private static DemandeRefusee bloque(OffsetDateTime jusquAu) {
		return new DemandeRefusee(HttpStatus.LOCKED,
				String.format(BLOQUE, DateMetier.heureDeParis(jusquAu).format(HEURE)));
	}

	private static BigDecimal montantValide(BigDecimal montant) {
		if (montant.signum() <= 0 || montant.stripTrailingZeros().scale() > ECHELLE) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MONTANT_INVALIDE);
		}
		if (montant.compareTo(MINIMUM) < 0) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MESSAGE_MINIMUM);
		}
		return montant.setScale(ECHELLE);
	}

	/** Supports détenus et leur disponible (0 € si tout est déjà engagé). */
	private Map<String, BigDecimal> disponibles(String contrat) {
		Map<String, BigDecimal> disponibles = new LinkedHashMap<>();
		positions.encoursParSupport(contrat).forEach((code, encours) -> {
			if (encours.signum() > 0) {
				disponibles.put(code, Arrondi.euros(ordres.montantDisponible(contrat, code)));
			}
		});
		return disponibles;
	}

	private static BigDecimal total(Map<String, BigDecimal> montants) {
		return montants.values().stream().reduce(Arrondi.euros(BigDecimal.ZERO), BigDecimal::add);
	}

	private Vue vue(DemandeRachat fiche, Compte compte) {
		PrelevementsRachat p = fiche.estimation();
		LocalDate execution = fiche.getDateExecutionPrevue();
		List<String> supports = fiche.getLignes().stream().map(DemandeRachat.Ligne::getCodeSupport).toList();
		Optional<String> rythme = DelaiExecution.rythme(catalogue, supports);
		boolean fixeeAilleurs = fiche.getOptionFiscale() != null
				&& annees.findById(new Cle(fiche.getCustomerId(), execution.getYear()))
						.map(AnneeFiscale::getOptionRachatId).filter(id -> !id.equals(fiche.getId())).isPresent();
		return new Vue(fiche.getId(), fiche.getNumeroContrat(), fiche.getMontant(),
				fiche.getLignes().stream()
						.map(l -> new LigneVue(l.getCodeSupport(), nom(l.getCodeSupport()), l.getMontant())).toList(),
				fiche.getOptionFiscale(), fixeeAilleurs, p.gains(), p.abattementUtilise(), p.abattementRestant(),
				p.impot(), p.prelevementsSociaux(), p.net(), compte.getIbanMasque(), execution, rythme.isPresent(),
				DelaiExecution.delai(Produit.AV, rythme), virements(fiche, rythme), execution.getYear(),
				execution.getYear() > DateMetier.heureDeParis(fiche.getSaisiLe()).getYear(), fiche.getStatut(),
				fiche.getCodeEnvoyeLe(), fiche.getSigneLe());
	}

	/** Un virement pour les supports au prix quotidien, un autre annoncé plus tard pour les autres ; net au prorata. */
	private List<VirementPrevu> virements(DemandeRachat fiche, Optional<String> rythme) {
		BigDecimal plusTard = fiche.getLignes().stream()
				.filter(l -> DelaiExecution.rythme(catalogue, List.of(l.getCodeSupport())).isPresent())
				.map(DemandeRachat.Ligne::getMontant).reduce(BigDecimal.ZERO, BigDecimal::add);
		BigDecimal net = fiche.estimation().net();
		BigDecimal netPlusTard = Arrondi.euros(net.multiply(plusTard), fiche.getMontant());
		List<VirementPrevu> virements = new ArrayList<>();
		if (plusTard.compareTo(fiche.getMontant()) < 0) {
			virements.add(new VirementPrevu(fiche.getMontant().subtract(plusTard), net.subtract(netPlusTard),
					DelaiExecution.delai(Produit.AV, Optional.empty()), false));
		}
		if (plusTard.signum() > 0) {
			virements.add(new VirementPrevu(plusTard, netPlusTard, DelaiExecution.delai(Produit.AV, rythme), true));
		}
		return virements;
	}

	private String nom(String code) {
		return FondsEuros.est(code) ? NOM_FONDS_EUROS : catalogue.support(code).map(SupportUc::nom).orElse(code);
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	/** « 45 000 », « 26,96 » : centimes seulement s'il y en a, espace des milliers. */
	static String euros(BigDecimal montant) {
		DecimalFormatSymbols symboles = new DecimalFormatSymbols();
		symboles.setGroupingSeparator(' ');
		symboles.setDecimalSeparator(',');
		boolean rond = montant.stripTrailingZeros().scale() <= 0;
		return new DecimalFormat(rond ? "#,##0" : "#,##0.00", symboles).format(montant);
	}

}
