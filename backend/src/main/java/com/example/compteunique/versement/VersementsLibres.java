package com.example.compteunique.versement;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.catalogue.CatalogueService;
import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.catalogue.CatalogueService.SupportUc;
import com.example.compteunique.catalogue.FondsEuros;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.Dossier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.fiscalite.Fiscalite;
import com.example.compteunique.fiscalite.Fiscalite.Estimation;
import com.example.compteunique.fiscalite.Fiscalite.Origine;
import com.example.compteunique.fonctionnalites.Fonctionnalites;
import com.example.compteunique.gestion.Allocation.AllocationImpossible;
import com.example.compteunique.gestion.ModeDeGestion;
import com.example.compteunique.gestion.ModeDeGestion.ContratIntrouvable;
import com.example.compteunique.gestion.ModeDeGestion.ContratVersement;
import com.example.compteunique.gestion.ModeDeGestion.LigneVersementLibre;
import com.example.compteunique.gestion.ModeDeGestion.ProfilNonValide;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.gestion.RepartitionGestionLibre;
import com.example.compteunique.gestion.RepartitionGestionLibre.Choix;
import com.example.compteunique.gestion.RepartitionGestionLibre.LigneChoisie;
import com.example.compteunique.gestion.RepartitionGestionLibre.Repartition;
import com.example.compteunique.gestion.RepartitionGestionLibre.RepartitionRefusee;
import com.example.compteunique.gestion.RepartitionGestionLibre.Saisie;
import com.example.compteunique.catalogue.Adequation.SupportInadapte;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;
import com.example.compteunique.ordres.OrdresService;
import com.example.compteunique.recette.PanneVersement;
import com.example.compteunique.versement.SignatureVersement.Resultat;

/**
 * AV-03 (CU-332) et PER-05 (CU-350) : versement libre sur un contrat de la cliente connectée, décisions PO du
 * 02/12/2026 :
 * <ul>
 * <li>V1 montant → récapitulatif → signature par code SMS (mêmes règles que la souscription : 5 minutes, 30 minutes de
 * blocage après 3 codes faux) → confirmation ; preuve de signature gardée ;</li>
 * <li>V2 60 € minimum ; V3 seul le compte courant Hi-Tech Bank de la cliente ;</li>
 * <li>V4 à V7 répartition selon le mode de gestion et le profil (module Gestion) ;</li>
 * <li>V8 débit du compte courant et ordres dans la même transaction, seulement après un code valide ; une demande reçue
 * deux fois (double clic) ne débite qu'une fois ;</li>
 * <li>V11 assurance vie : âge à la date d'encaissement, « après 70 ans » dès le jour des 70 ans ; V12 PER : compartiment
 * 1 ;</li>
 * <li>V14 fermé tant que l'interrupteur « versement-libre » est désactivé (preprod, prod).</li>
 * </ul>
 */
@Service
@Loggable
public class VersementsLibres {

	static final String INTERRUPTEUR = "versement-libre";
	static final BigDecimal MINIMUM = new BigDecimal("60");
	static final Duration BLOCAGE = Duration.ofMinutes(30);
	/** Versement quitté avant toute demande de code : abandonné 30 minutes après sa création (PO 03/12/2026). */
	static final Duration SANS_CODE = Duration.ofMinutes(30);
	static final int AGE_SEUIL = 70;
	private static final int MONTANT_ECHELLE_MAX = 2;

	static final String INDISPONIBLE = "Les versements sur votre contrat seront bientôt disponibles.";
	static final String CONTRAT_INACCESSIBLE = "Ce contrat n'est pas accessible.";
	static final String DEMANDE_INCOMPLETE = "Demande incomplète : recommencez votre versement.";
	static final String MONTANT_INVALIDE = "Saisissez un montant en euros et centimes.";
	static final String MESSAGE_MINIMUM = "Le versement minimum est de 60 €";
	static final String SOLDE_INSUFFISANT = "Solde de votre compte courant insuffisant";
	static final String INCONNU = "Ce versement est introuvable : recommencez votre saisie.";
	static final String CODE_REQUIS = "Demandez un code pour signer.";
	static final String ABANDON = "Code expiré sans signature : ce versement est abandonné. Recommencez votre "
			+ "versement.";
	static final String CODE_INCORRECT = "Code incorrect : vérifiez-le ou demandez un nouveau code.";
	static final String BLOQUE = "Trois codes erronés : la signature est bloquée jusqu'à %s.";
	static final String ESTIMATION_CHANGEE = "Votre versement a changé depuis le récapitulatif (estimation fiscale) : "
			+ "vérifiez le nouveau récapitulatif avant de signer.";
	static final String REPARTITION_CHANGEE = "Votre versement a changé depuis le récapitulatif (mode de gestion, profil "
			+ "ou supports) : vérifiez le nouveau récapitulatif avant de signer.";

	/** CU-543 (PO 09/12/2026) : code lisible de chaque refus, pour le champ motif de la ligne « versement refusé ». */
	private static final Map<String, String> MOTIFS = Map.ofEntries(Map.entry(INDISPONIBLE, "FONCTION_INDISPONIBLE"),
			Map.entry(CONTRAT_INACCESSIBLE, "CONTRAT_INACCESSIBLE"), Map.entry(DEMANDE_INCOMPLETE, "DEMANDE_INCOMPLETE"),
			Map.entry(MONTANT_INVALIDE, "MONTANT_INVALIDE"), Map.entry(MESSAGE_MINIMUM, "MONTANT_SOUS_MINIMUM"),
			Map.entry(SOLDE_INSUFFISANT, "SOLDE_INSUFFISANT"), Map.entry(INCONNU, "VERSEMENT_INCONNU"),
			Map.entry(CODE_REQUIS, "CODE_NON_DEMANDE"), Map.entry(ABANDON, "CODE_EXPIRE"),
			Map.entry(CODE_INCORRECT, "CODE_SMS_FAUX"), Map.entry(ESTIMATION_CHANGEE, "ESTIMATION_CHANGEE"),
			Map.entry(REPARTITION_CHANGEE, "REPARTITION_CHANGEE"));

	private static final String NOM_FONDS_EUROS = "Fonds en euros";
	private static final Map<Produit, String> NOMS = Map.of(Produit.PER, "PER", Produit.AV, "Assurance vie");
	private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRENCH);

	/** Étape « montant » : contrat, compte débité et règles affichées avant la saisie. */
	public record Preparation(String numeroContrat, Produit produit, ModeGestion mode, ProfilGestion profil,
			BigDecimal minimum, String compte, long soldeCentimes, boolean nonDeductible,
			RepartitionGestionLibre.Etat repartitionLibre) {
	}

	/** Montant saisi et, en gestion libre (GL-01), choix de répartition (vide : fonds en euros). */
	public record Demande(UUID id, String numeroContrat, BigDecimal montant, RepartitionGestionLibre.Demande repartition) {

		public Demande(UUID id, String numeroContrat, BigDecimal montant) {
			this(id, numeroContrat, montant, null);
		}

	}

	public record LigneVue(String codeSupport, String nom, BigDecimal montant, boolean nonCote, BigDecimal partPct) {
	}

	/** Récapitulatif (à signer) ou confirmation (signé) d'un versement. */
	public record Vue(UUID id, String numeroContrat, Produit produit, ModeGestion mode, BigDecimal montant,
			String compte, List<LigneVue> repartition, BigDecimal partNonCotee, LocalDate dateInvestissementPrevue,
			String statut, OffsetDateTime codeEnvoyeLe, OffsetDateTime signeLe, LocalDate dateEncaissement,
			boolean nonDeductible, String choixRepartition, Estimation estimationFiscale) {
	}

	private final VersementLibreRepository versements;
	private final SignatureVersementRepository signatures;
	private final ModeDeGestion gestion;
	private final OrdresService ordres;
	private final CatalogueService catalogue;
	private final CompteService comptes;
	private final CompteRepository comptesVerrouilles;
	private final MouvementRepository mouvements;
	private final DossierRepository dossiers;
	private final CodesSms codes;
	private final Fonctionnalites fonctionnalites;
	private final DateMetier dateMetier;
	private final RepartitionGestionLibre libre;
	private final Fiscalite fiscalite;
	private final PanneVersement pannes;

	@SuppressWarnings("java:S107") // un service de module qui appelle plusieurs fonctions publiques (ADR-001)
	public VersementsLibres(VersementLibreRepository versements, SignatureVersementRepository signatures,
			ModeDeGestion gestion, OrdresService ordres, CatalogueService catalogue, CompteService comptes,
			CompteRepository comptesVerrouilles, MouvementRepository mouvements, DossierRepository dossiers,
			CodesSms codes, Fonctionnalites fonctionnalites, DateMetier dateMetier, RepartitionGestionLibre libre,
			Fiscalite fiscalite, PanneVersement pannes) {
		this.pannes = pannes;
		this.libre = libre;
		this.fiscalite = fiscalite;
		this.versements = versements;
		this.signatures = signatures;
		this.gestion = gestion;
		this.ordres = ordres;
		this.catalogue = catalogue;
		this.comptes = comptes;
		this.comptesVerrouilles = comptesVerrouilles;
		this.mouvements = mouvements;
		this.dossiers = dossiers;
		this.codes = codes;
		this.fonctionnalites = fonctionnalites;
		this.dateMetier = dateMetier;
	}

	/**
	 * Étape « montant » d'un contrat de la cliente connectée. Transaction en écriture (recette PO du 04/12/2026) : en
	 * gestion libre, la lecture du profil enregistre « à revalider » quand il vient d'échoir (CU-415).
	 */
	@Transactional
	public Preparation preparer(String jetonSession, String numeroContrat) {
		exigerOuvert();
		Compte compte = comptes.compteCourant(jetonSession);
		ContratVersement contrat = contrat(compte, numeroContrat);
		return new Preparation(contrat.numeroContrat(), contrat.produit(), contrat.mode(), contrat.profil(), MINIMUM,
				compte.getIbanMasque(), compte.getSoldeCentimes(), contrat.produit() == Produit.AV,
				contrat.mode() == ModeGestion.LIBRE ? libre.etat(contrat.numeroContrat()) : null);
	}

	/**
	 * Montant saisi : contrôles (60 € minimum, solde, profil), répartition et date d'investissement prévue, sans rien
	 * débiter. Une nouvelle saisie remplace la précédente et annule le code déjà envoyé ; un versement déjà signé est
	 * renvoyé tel quel (même demande reçue deux fois).
	 */
	@Transactional
	@LogMetier(message = "versement saisi", messageEchec = "versement refusé")
	public Vue saisir(String jetonSession, Demande demande) {
		// CU-543 (PO 09/12/2026) : une saisie acceptée n'a pas de ligne (l'action est la signature) ; un refus (montant
		// sous le minimum, solde, profil...) a sa ligne warn avec son motif.
		Activite.sansLigne();
		try {
			return saisirControle(jetonSession, demande);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	private Vue saisirControle(String jetonSession, Demande demande) {
		exigerOuvert();
		if (demande == null || demande.id() == null) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, DEMANDE_INCOMPLETE);
		}
		Compte compte = comptes.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		BigDecimal montant = montantValide(demande.montant());
		ContratVersement contrat = contrat(compte, demande.numeroContrat());
		Activite.contrat(contrat.numeroContrat());
		Activite.produit(contrat.produit());
		VersementLibre existant = versements.verrouiller(demande.id()).orElse(null);
		if (existant != null) {
			exigerA(existant, compte, contrat.numeroContrat());
			if (existant.estSigne()) {
				return vue(existant, compte);
			}
			if (existant.estAbandonne()) {
				// PO 03/12/2026 : une nouvelle tentative crée un nouveau versement (nouvel identifiant côté écran).
				throw new DemandeRefusee(HttpStatus.GONE, ABANDON);
			}
		}
		if (centimes(montant) > compte.getSoldeCentimes()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SOLDE_INSUFFISANT);
		}
		Repartition repartition = repartir(contrat.numeroContrat(), contrat.mode(), montant, demande.repartition());
		OffsetDateTime maintenant = maintenant();
		VersementLibre fiche = existant != null ? existant
				: new VersementLibre(demande.id(), compte.getCustomerId(), contrat.numeroContrat(), contrat.produit(),
						compte.getId(), maintenant);
		fiche.saisir(montant, contrat.mode(), repartition.choix() == null ? null : repartition.choix().name(),
				lignes(repartition.lignes()), ordres.dateExecutionPrevue(), maintenant);
		VersementLibre enregistre = versements.saveAndFlush(fiche);
		if (enregistre.getProduit() == Produit.PER) {
			// PER-08 (CU-315) : part déductible estimée au récapitulatif, encaissement prévu aujourd'hui.
			fiscalite.estimer(compte.getCustomerId(), naissance(compte), Origine.VERSEMENT_LIBRE,
					enregistre.getId().toString(), enregistre.getNumeroContrat(), montant, encaissement(maintenant));
		}
		return vue(enregistre, compte);
	}

	/**
	 * V1 : envoie un code de signature par SMS (nouveau code après un code erroné), sauf pendant un blocage. Code déjà
	 * expiré sans signature valide : le versement est abandonné, la cliente recommence (PO 03/12/2026).
	 */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	public Vue envoyerCode(String jetonSession, UUID id) {
		exigerOuvert();
		Compte compte = comptes.compteCourant(jetonSession);
		VersementLibre fiche = fiche(compte, id);
		if (fiche.estSigne()) {
			return vue(fiche, compte);
		}
		OffsetDateTime maintenant = maintenant();
		refuserSiBloque(fiche, maintenant);
		if (fiche.estAbandonne()) {
			throw new DemandeRefusee(HttpStatus.GONE, ABANDON);
		}
		if (codeExpire(fiche, maintenant)) {
			signatures.save(new SignatureVersement(fiche.getId(), Resultat.EXPIRE, maintenant));
			throw abandonner(fiche, maintenant);
		}
		String produit = fiche.getProduit() == Produit.PER ? "votre PER" : "votre assurance vie";
		fiche.codeEnvoye(codes.envoyer(compte, code -> "Hi-Tech Bank : votre code pour signer votre versement de "
				+ euros(fiche.getMontant()) + " € sur " + produit + " est " + code + ". Il est valable 5 minutes."),
				maintenant);
		signatures.save(new SignatureVersement(fiche.getId(), Resultat.CODE_ENVOYE, maintenant));
		return vue(fiche, compte);
	}

	/**
	 * V1 et V8 : signature. Code correct dans les 5 minutes → débit du compte courant, ordres de versement et fiche
	 * signée, dans une seule transaction ; sinon le refus (code faux, expiré, blocage) et sa preuve sont enregistrés,
	 * sans débit ni ordre. Déjà signé (double clic) : renvoyé tel quel.
	 */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	@LogMetier(message = "versement signé", messageEchec = "versement refusé")
	public Vue signer(String jetonSession, UUID id, String code) {
		try {
			return signerControle(jetonSession, id, code);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	/**
	 * CU-543 (PO 09/12/2026) : motif lisible d'un refus de versement, pour la ligne « versement refusé » (jamais de
	 * donnée de la cliente). null : pas un refus métier connu (erreur technique : seul son type, err, est écrit).
	 */
	static String motif(RuntimeException refus) {
		if (refus instanceof DemandeRefusee demande) {
			String message = demande.getMessage();
			if (message != null && message.startsWith(BLOQUE.substring(0, BLOQUE.indexOf('%')))) {
				return "SIGNATURE_BLOQUEE";
			}
			return MOTIFS.getOrDefault(message, "AUTRE");
		}
		if (refus instanceof ProfilNonValide) {
			return "PROFIL_NON_VALIDE";
		}
		if (refus instanceof RepartitionRefusee) {
			return "REPARTITION_REFUSEE";
		}
		if (refus instanceof SupportInadapte) {
			return "SUPPORT_INADAPTE";
		}
		if (refus instanceof AllocationImpossible) {
			return "ALLOCATION_IMPOSSIBLE";
		}
		return null;
	}

	private Vue signerControle(String jetonSession, UUID id, String code) {
		exigerOuvert();
		Compte compte = comptes.compteCourant(jetonSession);
		VersementLibre fiche = fiche(compte, id);
		Activite.cliente(compte.getCustomerId());
		Activite.contrat(fiche.getNumeroContrat());
		Activite.produit(fiche.getProduit());
		Activite.montant(fiche.getMontant());
		if (fiche.estSigne()) {
			Activite.sansLigne(); // double clic : la ligne « versement signé » est déjà écrite
			return vue(fiche, compte);
		}
		OffsetDateTime maintenant = maintenant();
		refuserSiBloque(fiche, maintenant);
		if (fiche.estAbandonne()) {
			throw new DemandeRefusee(HttpStatus.GONE, ABANDON);
		}
		if (fiche.getCodeHache() == null) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, CODE_REQUIS);
		}
		switch (CodesSms.controler(fiche.getCodeHache(), fiche.getCodeEnvoyeLe(), fiche.getCodesFaux(), code,
				maintenant)) {
			case EXPIRE -> {
				signatures.save(new SignatureVersement(fiche.getId(), Resultat.EXPIRE, maintenant));
				throw abandonner(fiche, maintenant);
			}
			case INCORRECT -> {
				fiche.codeFaux();
				signatures.save(new SignatureVersement(fiche.getId(), Resultat.INCORRECT, maintenant));
				throw new DemandeRefusee(HttpStatus.BAD_REQUEST, CODE_INCORRECT);
			}
			case INCORRECT_DERNIER -> {
				// Le blocage de 30 minutes vaut pour le contrat (toute nouvelle saisie) ; ce versement est abandonné.
				fiche.bloquer(maintenant, BLOCAGE);
				signatures.save(new SignatureVersement(fiche.getId(), Resultat.BLOQUE, maintenant));
				abandonner(fiche, maintenant);
				throw bloque(fiche.getBloqueJusquAu());
			}
			case CORRECT -> {
				// suite ci-dessous
			}
		}
		// Tous les contrôles avant le débit : un refus ici ne débite rien et ne crée aucun ordre.
		signatures.save(new SignatureVersement(fiche.getId(), Resultat.CORRECT, maintenant));
		ModeGestion mode = contrat(compte, fiche.getNumeroContrat()).mode();
		List<LigneVersementLibre> lignes = repartirALaSignature(fiche, mode, maintenant);
		if (mode != fiche.getModeGestion() || !memeRepartition(lignes, fiche.getLignes())) {
			fiche.codeExpire();
			throw new DemandeRefusee(HttpStatus.CONFLICT, REPARTITION_CHANGEE);
		}
		LocalDate encaissement = encaissement(maintenant);
		exigerEstimationInchangee(fiche, compte, encaissement);
		// CU-543 scénario 3 : panne simulée (local, dev, qualif) avant le débit ; la transaction est annulée.
		pannes.declencherSiArmee(compte.getCustomerId());
		Compte aDebiter = comptesVerrouilles.verrouiller(compte.getId()).orElseThrow(CompteInaccessibleException::new);
		long centimes = centimes(fiche.getMontant());
		if (!aDebiter.isActif() || centimes > aDebiter.getSoldeCentimes()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SOLDE_INSUFFISANT);
		}
		aDebiter.debiter(centimes, maintenant);
		String nom = NOMS.get(fiche.getProduit());
		mouvements.save(Mouvement.versementEpargne(aDebiter.getId(), centimes, "Versement libre " + nom,
				nom + " Hi-Tech Bank " + fiche.getNumeroContrat(), maintenant));
		List<UUID> ids = gestion.passerVersementLibre(fiche.getNumeroContrat(), fiche.getId(), lignes);
		signerEstimation(fiche);
		if (Choix.NOUVELLE.name().equals(fiche.getChoixRepartition())) {
			libre.valider(fiche.getNumeroContrat(), lignes);
		}
		Short age = null;
		Boolean apres70 = null;
		if (fiche.getProduit() == Produit.AV) {
			LocalDate naissance = naissance(compte);
			age = (short) Period.between(naissance, encaissement).getYears();
			apres70 = apres70Ans(naissance, encaissement);
		}
		fiche.signer(maintenant, encaissement, ordres.dateExecutionPrevue(), ids, age, apres70);
		return vue(fiche, compte);
	}

	/**
	 * PER-08 (CU-315, décision F) : estimation fiscale changée depuis le récapitulatif (plafond, TMI, autre versement
	 * signé) : refus, nouveau code à demander, rien n'est débité. Sans objet pour l'assurance vie.
	 */
	/** PER-08 (CU-315) : l'estimation du récapitulatif devient celle du versement signé (PER seulement). */
	private void signerEstimation(VersementLibre fiche) {
		if (fiche.getProduit() == Produit.PER) {
			fiscalite.signer(Origine.VERSEMENT_LIBRE, fiche.getId().toString(), fiche.getNumeroContrat());
		}
	}

	private void exigerEstimationInchangee(VersementLibre fiche, Compte compte, LocalDate encaissement) {
		if (fiche.getProduit() == Produit.PER && !fiscalite.confirmer(compte.getCustomerId(), naissance(compte), Origine.VERSEMENT_LIBRE,
				fiche.getId().toString(), fiche.getNumeroContrat(), fiche.getMontant(), encaissement)) {
			fiche.codeExpire();
			throw new DemandeRefusee(HttpStatus.CONFLICT, ESTIMATION_CHANGEE);
		}
	}

	/**
	 * PO 03/12/2026 : chaque minute, un versement « à signer » passe à « abandonné » (jamais débité, aucun ordre, gardé
	 * pour la trace) si son code a expiré sans signature valide, ou si aucun code n'a été demandé 30 minutes après sa
	 * création. Renvoie le nombre de versements abandonnés.
	 */
	@Scheduled(fixedDelayString = "${app.versements.abandon-ms:60000}")
	@Transactional
	public int abandonnerLesCodesExpires() {
		OffsetDateTime maintenant = maintenant();
		List<VersementLibre> expires = versements.codesExpires(maintenant.minus(CodesSms.VALIDITE));
		List<VersementLibre> sansCode = versements.sansCodeAbandonnes(maintenant.minus(SANS_CODE));
		expires.forEach(fiche -> abandonner(fiche, maintenant));
		sansCode.forEach(fiche -> abandonner(fiche, maintenant));
		return expires.size() + sansCode.size();
	}

	/** Versement d'une cliente de cette fiche (lecture seule) ; refus pour une autre cliente. */
	@Transactional(readOnly = true)
	public Vue consulter(String jetonSession, UUID id) {
		Compte compte = comptes.compteCourant(jetonSession);
		VersementLibre fiche = versements.findById(id).orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND,
				INCONNU));
		exigerA(fiche, compte, fiche.getNumeroContrat());
		return vue(fiche, compte);
	}

	/** V11 : « après 70 ans » à partir du jour des 70 ans inclus. */
	static boolean apres70Ans(LocalDate naissance, LocalDate le) {
		return !le.isBefore(naissance.plusYears(AGE_SEUIL));
	}

	private void exigerOuvert() {
		if (!Boolean.TRUE.equals(fonctionnalites.etats().get(INTERRUPTEUR))) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, INDISPONIBLE);
		}
	}

	private ContratVersement contrat(Compte compte, String numeroContrat) {
		try {
			return gestion.contratDe(compte.getCustomerId(), numeroContrat);
		} catch (ContratIntrouvable inconnu) {
			throw new DemandeRefusee(HttpStatus.FORBIDDEN, CONTRAT_INACCESSIBLE);
		}
	}

	/** Fiche de la cliente, verrouillée jusqu'à la fin de la transaction. */
	private VersementLibre fiche(Compte compte, UUID id) {
		if (id == null) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, DEMANDE_INCOMPLETE);
		}
		VersementLibre fiche = versements.verrouiller(id)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, INCONNU));
		exigerA(fiche, compte, fiche.getNumeroContrat());
		return fiche;
	}

	private static void exigerA(VersementLibre fiche, Compte compte, String numeroContrat) {
		if (!fiche.getCustomerId().equals(compte.getCustomerId()) || !fiche.getNumeroContrat().equals(numeroContrat)) {
			throw new DemandeRefusee(HttpStatus.FORBIDDEN, CONTRAT_INACCESSIBLE);
		}
	}

	/** Blocage de 30 minutes après 3 codes faux : pour la cliente, sur tous ses contrats (PO 03/12/2026). */
	private void refuserSiBloque(VersementLibre fiche, OffsetDateTime maintenant) {
		var jusquAu = versements.blocageEnCours(fiche.getCustomerId(), maintenant);
		if (jusquAu.isPresent()) {
			throw bloque(jusquAu.get());
		}
	}

	/** Abandon et sa preuve ; renvoie le refus à transmettre à l'écran (410 : recommencer le versement). */
	private DemandeRefusee abandonner(VersementLibre fiche, OffsetDateTime maintenant) {
		fiche.abandonner(maintenant);
		signatures.save(new SignatureVersement(fiche.getId(), Resultat.ABANDONNE, maintenant));
		return new DemandeRefusee(HttpStatus.GONE, ABANDON);
	}

	private static boolean codeExpire(VersementLibre fiche, OffsetDateTime maintenant) {
		return fiche.getCodeEnvoyeLe() != null && maintenant.isAfter(fiche.getCodeEnvoyeLe().plus(CodesSms.VALIDITE));
	}

	private static DemandeRefusee bloque(OffsetDateTime jusquAu) {
		return new DemandeRefusee(HttpStatus.LOCKED,
				String.format(BLOQUE, DateMetier.heureDeParis(jusquAu).format(HEURE)));
	}

	private static BigDecimal montantValide(BigDecimal montant) {
		if (montant == null || montant.signum() <= 0 || montant.stripTrailingZeros().scale() > MONTANT_ECHELLE_MAX) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MONTANT_INVALIDE);
		}
		if (montant.compareTo(MINIMUM) < 0) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MESSAGE_MINIMUM);
		}
		return montant.setScale(MONTANT_ECHELLE_MAX);
	}

	private LocalDate naissance(Compte compte) {
		return dossiers.findById(compte.getDossierId()).map(Dossier::getDateNaissance)
				.orElseThrow(CompteInaccessibleException::new);
	}

	private static List<VersementLibre.Ligne> lignes(List<LigneVersementLibre> lignes) {
		return lignes.stream().map(l -> new VersementLibre.Ligne(l.codeIsin(), l.montant(), l.nonCote(), l.partPct()))
				.toList();
	}

	/** Répartition refaite à la signature, avec le choix enregistré au récapitulatif. */
	private List<LigneVersementLibre> repartirALaSignature(VersementLibre fiche, ModeGestion mode,
			OffsetDateTime maintenant) {
		try {
			return repartir(fiche.getNumeroContrat(), mode, fiche.getMontant(), demandeDe(fiche)).lignes();
		} catch (SupportInadapte | RepartitionRefusee refus) {
			if (mode != ModeGestion.LIBRE || fiche.getModeGestion() != ModeGestion.LIBRE) {
				throw refus;
			}
			// GL-01 (PO 03/12/2026) : support devenu inadapté ou retiré depuis le récapitulatif : versement abandonné, ni
			// débit ni ordre, message selon le cas.
			abandonner(fiche, maintenant);
			Activite.motif(refus instanceof SupportInadapte ? "SUPPORT_INADAPTE" : "REPARTITION_REFUSEE");
			throw new DemandeRefusee(HttpStatus.GONE, refus.getMessage());
		}
	}

	/** Gestion libre : choix de la cliente (GL-01) ; gestion pilotée ou mandat : allocation du profil (V4, V6). */
	private Repartition repartir(String numeroContrat, ModeGestion mode, BigDecimal montant,
			RepartitionGestionLibre.Demande demande) {
		if (mode == ModeGestion.LIBRE) {
			return libre.repartir(numeroContrat, montant, demande);
		}
		return new Repartition(null, gestion.repartirVersementLibre(numeroContrat, montant));
	}

	/** Choix enregistré au récapitulatif, refait à la signature (nouvelle répartition : les montants affichés). */
	private static RepartitionGestionLibre.Demande demandeDe(VersementLibre fiche) {
		if (fiche.getChoixRepartition() == null) {
			return null;
		}
		Choix choix = Choix.valueOf(fiche.getChoixRepartition());
		if (choix != Choix.NOUVELLE) {
			return new RepartitionGestionLibre.Demande(choix, null, null);
		}
		return new RepartitionGestionLibre.Demande(choix, Saisie.MONTANT, fiche.getLignes().stream()
				.map(l -> new LigneChoisie(l.getCodeSupport(), l.getMontant())).toList());
	}

	/** Même répartition qu'au récapitulatif : mêmes supports, dans le même ordre, mêmes montants, même part non cotée. */
	static boolean memeRepartition(List<LigneVersementLibre> calculee, List<VersementLibre.Ligne> affichee) {
		if (calculee.size() != affichee.size()) {
			return false;
		}
		for (int i = 0; i < calculee.size(); i++) {
			LigneVersementLibre a = calculee.get(i);
			VersementLibre.Ligne b = affichee.get(i);
			if (!a.codeIsin().equals(b.getCodeSupport()) || a.montant().compareTo(b.getMontant()) != 0
					|| a.nonCote() != b.isNonCote()) {
				return false;
			}
		}
		return true;
	}

	private Vue vue(VersementLibre fiche, Compte compte) {
		List<LigneVue> repartition = fiche.getLignes().stream()
				.map(l -> new LigneVue(l.getCodeSupport(), nom(l.getCodeSupport()), l.getMontant(), l.isNonCote(),
						l.getPartPct()))
				.toList();
		return new Vue(fiche.getId(), fiche.getNumeroContrat(), fiche.getProduit(), fiche.getModeGestion(),
				fiche.getMontant(), compte.getIbanMasque(), repartition, fiche.getPartNonCotee(),
				fiche.getDateInvestissementPrevue(), fiche.getStatut(), fiche.getCodeEnvoyeLe(), fiche.getSigneLe(),
				fiche.getDateEncaissement(), fiche.getProduit() == Produit.AV, fiche.getChoixRepartition(),
				fiche.getProduit() == Produit.PER
						? fiscalite.lire(Origine.VERSEMENT_LIBRE, fiche.getId().toString()).orElse(null)
						: null);
	}

	private static LocalDate encaissement(OffsetDateTime maintenant) {
		return maintenant.atZoneSameInstant(DateMetier.PARIS).toLocalDate();
	}

	private String nom(String codeSupport) {
		return FondsEuros.est(codeSupport) ? NOM_FONDS_EUROS
				: catalogue.support(codeSupport).map(SupportUc::nom).orElse(codeSupport);
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	private static long centimes(BigDecimal montant) {
		return montant.movePointRight(2).longValueExact();
	}

	/** Montant du SMS avec espace des milliers, comme ailleurs (« 1 000,00 », recette PO du 04/12/2026). */
	static String euros(BigDecimal montant) {
		DecimalFormatSymbols symboles = new DecimalFormatSymbols();
		symboles.setGroupingSeparator(' ');
		symboles.setDecimalSeparator(',');
		return new DecimalFormat("#,##0.00", symboles).format(montant);
	}

}
