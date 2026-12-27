package com.example.compteunique.virement;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.Beneficiaire;
import com.example.compteunique.beneficiaire.BeneficiaireService;
import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteNonActifException;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.dossier.DossierRepository;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

// CU-147 (US-21) : virement depuis le compte courant de la cliente vers un de ses bénéficiaires actifs (CU-146).
// 1. preparer : contrôles (compte clôturé, bénéficiaire, montant, libellé, premier virement, solde, seuils CU-707), puis
//    code SMS ; rien n'est débité.
// 2. signer : avec le bon code dans les 5 minutes, compte verrouillé, solde contrôlé à nouveau (deux virements
//    simultanés : un seul passe), débit, mouvement du jour et statut « exécuté ».
// 3. refuserParBanque (bouchon de test) : recrédit, mouvement de recrédit et statut « refusé » avec le motif.
// CU-250 : bénéficiaire dont l'IBAN est un compte de la banque (virement interne) : à la signature, dans la même
//    transaction, son compte est crédité avec un mouvement « virement reçu » au nom de l'émettrice ; compte
//    clôturé : virement refusé (AC04), émettrice recréditée, compte du bénéficiaire inchangé.
// CU-707 : un seuil atteint à la préparation ou à la signature arrête le virement ; la cliente envoie une demande à son
//    conseiller (DemandesVirement). Une fois autorisé, le virement se signe comme les autres, une seule fois.
// Pas de découvert : le solde ne devient jamais négatif. Jamais d'IBAN, de nom, de libellé ni de code dans les logs.
@Service
@Loggable
public class VirementService {

	/** Critère 6 : premier virement vers un bénéficiaire ajouté il y a moins de 24 heures (à valider). */
	static final long PREMIER_VIREMENT_MAX_CENTIMES = 50_000;
	static final Duration DELAI_PREMIER_VIREMENT = Duration.ofHours(24);

	static final String COMPTE_CLOTURE = "Compte clôturé";
	static final String IBAN_DE_TEST = "Ce compte n’a pas pu être trouvé. Vérifiez l’IBAN.";
	static final String MONTANT_INVALIDE = "Montant invalide";
	static final String LIBELLE_TROP_LONG = "Libellé trop long";
	static final String PREMIER_VIREMENT = "Premier virement vers ce bénéficiaire : montant limité à 500 €";
	static final String SOLDE_INSUFFISANT = "Solde insuffisant";
	static final String CODE_ENVOYE = "Un code à 6 chiffres vous a été envoyé par SMS. Il est valable 5 minutes.";
	static final String CODE_INCORRECT = "Code incorrect";
	static final String VIREMENT_ANNULE = "Code incorrect. Après trois codes incorrects, le virement est annulé.";
	static final String TROIS_CODES_FAUX = "Trois codes incorrects";
	static final String SEUIL_ATTEINT = "Accord du conseiller nécessaire";
	static final String CODE_EXPIRE = "Code expiré";
	/** CU-707 : l'autorisation du conseiller reste valable. */
	static final Duration ATTENTE_CODES_FAUX = Duration.ofMinutes(30);
	static final String CODES_BLOQUES = "Trois codes incorrects : votre virement n'est pas parti. L'accord de votre conseiller "
			+ "reste valable. Vous pourrez demander un nouveau code dans 30 minutes.";
	static final String DEMANDE_NON_AUTORISEE = "Cette demande n'est plus autorisée. Rechargez la page.";
	static final String VIREMENT_EXECUTE = "Virement exécuté : votre solde a été mis à jour.";
	static final String LIBELLE_PAR_DEFAUT = "Virement";
	static final String NON_EXECUTE = "Seul un virement exécuté peut être refusé par la banque destinataire";
	static final String MOTIF_PAR_DEFAUT = "Refusé par la banque destinataire";
	static final String RECREDITE = "Virement refusé par la banque destinataire : le montant a été recrédité.";
	static final String BENEFICIAIRE_CLOTURE = "Compte clôturé (AC04)";
	static final String REFUSE_BENEFICIAIRE_CLOTURE = "Virement refusé : le compte du bénéficiaire est clôturé (AC04). "
			+ "Le montant a été recrédité.";

	private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("HH 'h' mm", Locale.FRANCE);

	/** CU-543 (PO 09/12/2026) : code lisible de chaque refus, pour le champ motif de la ligne « virement refusé ». */
	private static final Map<String, String> MOTIFS = Map.ofEntries(Map.entry(COMPTE_CLOTURE, "COMPTE_CLOTURE"),
			Map.entry(IBAN_DE_TEST, "IBAN_INTROUVABLE"), Map.entry(MONTANT_INVALIDE, "MONTANT_INVALIDE"),
			Map.entry(LIBELLE_TROP_LONG, "LIBELLE_TROP_LONG"),
			Map.entry(PREMIER_VIREMENT, "PREMIER_VIREMENT_LIMITE"), Map.entry(SOLDE_INSUFFISANT, "SOLDE_INSUFFISANT"),
			Map.entry(CODE_INCORRECT, "CODE_SMS_FAUX"), Map.entry(VIREMENT_ANNULE, "TROIS_CODES_FAUX"),
			Map.entry(CODE_EXPIRE, "CODE_EXPIRE"),
			Map.entry(CODES_BLOQUES, "TROIS_CODES_FAUX"), Map.entry(DEMANDE_NON_AUTORISEE, "DEMANDE_NON_AUTORISEE"));

	private final CompteService compteService;
	private final CompteRepository comptes;
	private final DossierRepository dossiers;
	private final MouvementRepository mouvements;
	private final VirementRepository virements;
	private final BeneficiaireService beneficiaires;
	private final CodesSms codes;
	private final boolean ibanDeTestAcceptes;
	private final SeuilsVirement seuils;
	private final DemandeVirementRepository demandes;
	private final Clock horloge;

	/** Récapitulatif affiché avant la saisie du code (critère 9) : jamais l'IBAN complet. */
	public record Recapitulatif(Long virementId, String beneficiaire, String nomBeneficiaire, String ibanMasque,
			long montantCentimes, String libelle, String message) {
	}

	/** Saisie contrôlée, avant les seuils. */
	record Saisie(Compte compte, Beneficiaire beneficiaire, long centimes, String libelle) {
	}

	/** Résultat d'un virement exécuté ou recrédité, avec le nouveau solde. */
	public record Execution(String message, long soldeCentimes) {
	}

	@Autowired
	public VirementService(CompteService compteService, CompteRepository comptes, DossierRepository dossiers,
			MouvementRepository mouvements, VirementRepository virements, BeneficiaireService beneficiaires,
			CodesSms codes, @Value("${app.test.virements-simules}") boolean ibanDeTestAcceptes,
			SeuilsVirement seuils, DemandeVirementRepository demandes) {
		this(compteService, comptes, dossiers, mouvements, virements, beneficiaires, codes, ibanDeTestAcceptes,
				seuils, demandes, Clock.systemDefaultZone());
	}

	VirementService(CompteService compteService, CompteRepository comptes, DossierRepository dossiers,
			MouvementRepository mouvements, VirementRepository virements, BeneficiaireService beneficiaires,
			CodesSms codes, boolean ibanDeTestAcceptes, SeuilsVirement seuils,
			DemandeVirementRepository demandes, Clock horloge) {
		this.compteService = compteService;
		this.comptes = comptes;
		this.dossiers = dossiers;
		this.mouvements = mouvements;
		this.virements = virements;
		this.beneficiaires = beneficiaires;
		this.codes = codes;
		this.ibanDeTestAcceptes = ibanDeTestAcceptes;
		this.seuils = seuils;
		this.demandes = demandes;
		this.horloge = horloge;
	}

	/** Critères 1 à 9 et 17 : contrôles, puis code SMS. montant : en euros, tel que saisi (« 12,50 »). */
	@Transactional
	@LogMetier(message = "virement préparé", messageEchec = "virement refusé")
	public Recapitulatif preparer(String jetonSession, Long beneficiaireId, String montant, String libelle) {
		// CU-543 (PO 09/12/2026) : une préparation acceptée n'a pas de ligne (l'action est la signature) ; un refus
		// (plafond, solde, montant...) a sa ligne warn avec son motif.
		Activite.sansLigne();
		try {
			OffsetDateTime maintenant = maintenant();
			Saisie saisie = controler(jetonSession, beneficiaireId, montant, libelle, maintenant);
			Compte compte = saisie.compte();
			seuils.atteint(compte.getId(), saisie.centimes(), maintenant, HttpStatus.UNPROCESSABLE_CONTENT, false)
					.ifPresent(atteint -> {
						throw atteint;
					});
			return envoyerCode(saisie, code -> new Virement(compte.getId(), saisie.beneficiaire(), saisie.centimes(),
					saisie.libelle(), code, maintenant));
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	/** Critères 3 à 8 et 17, partagés avec la demande au conseiller (CU-707). */
	Saisie controler(String jetonSession, Long beneficiaireId, String montant, String libelle,
			OffsetDateTime maintenant) {
		Compte compte = compteService.compteCourant(jetonSession);
		Activite.cliente(compte.getCustomerId());
		Beneficiaire beneficiaire = beneficiaireDe(compte, beneficiaireId);
		Long centimes = enCentimes(montant);
		if (centimes == null) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MONTANT_INVALIDE);
		}
		String libelleSaisi = libelle == null ? "" : libelle.strip();
		if (libelleSaisi.length() > Virement.LIBELLE_MAX) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, LIBELLE_TROP_LONG);
		}
		if (centimes > PREMIER_VIREMENT_MAX_CENTIMES && premierVirementRecent(beneficiaire, maintenant)) {
			throw new DemandeRefusee(HttpStatus.UNPROCESSABLE_CONTENT, PREMIER_VIREMENT);
		}
		exigerSolde(compte, centimes);
		return new Saisie(compte, beneficiaire, centimes, libelleSaisi.isEmpty() ? LIBELLE_PAR_DEFAUT : libelleSaisi);
	}

	/** CU-707 : code SMS d'un virement autorisé ; compte, bénéficiaire et solde sont contrôlés de nouveau. */
	Recapitulatif preparerAutorise(Compte compte, DemandeVirement demande) {
		OffsetDateTime maintenant = maintenant();
		if (demande.getStatut() != DemandeVirement.Statut.AUTORISE) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, DEMANDE_NON_AUTORISEE, true);
		}
		if (demande.codesBloques(maintenant)) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, "Trois codes incorrects : vous pourrez demander un nouveau code à "
					+ HEURE.format(demande.getCodesBloquesJusquAu().atZoneSameInstant(DateMetier.PARIS)) + ".");
		}
		Beneficiaire beneficiaire = beneficiaireDe(compte, demande.getBeneficiaireId());
		exigerSolde(compte, demande.getMontantCentimes());
		// Un seul code valable à la fois.
		annulerEnAttente(demande);
		return envoyerCode(new Saisie(compte, beneficiaire, demande.getMontantCentimes(), demande.getLibelle()),
				code -> Virement.autorise(demande, compte.getId(), beneficiaire, code, maintenant));
	}

	/** CU-707 : le code déjà envoyé pour cette demande ne sert plus. */
	void annulerEnAttente(DemandeVirement demande) {
		virements.findByDemandeIdAndStatut(demande.getId(), Virement.EN_ATTENTE_SIGNATURE).forEach(v -> v.annuler(CODE_EXPIRE));
	}

	private Recapitulatif envoyerCode(Saisie saisie, Function<String, Virement> creer) {
		String codeHache = codes.envoyer(saisie.compte(), code -> "Hi-Tech Bank : votre code pour valider le virement de "
				+ euros(saisie.centimes()) + " est " + code + ". Il est valable 5 minutes. Ne le communiquez à personne.");
		Virement virement = virements.save(creer.apply(codeHache));
		Beneficiaire beneficiaire = saisie.beneficiaire();
		return new Recapitulatif(virement.getId(), beneficiaire.getLibelle(), beneficiaire.getNomVerifie(),
				IbanBeneficiaire.masquer(beneficiaire.getIban()), saisie.centimes(), saisie.libelle(), CODE_ENVOYE);
	}

	private Beneficiaire beneficiaireDe(Compte compte, Long beneficiaireId) {
		if (!compte.isActif()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, COMPTE_CLOTURE);
		}
		Beneficiaire beneficiaire = beneficiaires.actif(compte.getCustomerId(), beneficiaireId);
		if (!ibanDeTestAcceptes && IbanBeneficiaire.estDeTest(beneficiaire.getIban())) {
			throw new DemandeRefusee(HttpStatus.UNPROCESSABLE_CONTENT, IBAN_DE_TEST);
		}
		return beneficiaire;
	}

	private static void exigerSolde(Compte compte, long centimes) {
		if (centimes > compte.getSoldeCentimes()) {
			throw new DemandeRefusee(HttpStatus.UNPROCESSABLE_CONTENT, SOLDE_INSUFFISANT);
		}
	}

	/** Critères 10 à 13 : exécution avec le bon code saisi dans les 5 minutes. */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	@LogMetier(message = "virement émis", messageEchec = "virement refusé")
	public Execution signer(String jetonSession, Long virementId, String code) {
		try {
			return signerControle(jetonSession, virementId, code);
		} catch (RuntimeException refus) {
			Activite.motifSiAbsent(motif(refus));
			throw refus;
		}
	}

	/**
	 * CU-543 (PO 09/12/2026) : motif lisible d'un refus de virement, pour la ligne « virement refusé » (jamais de
	 * donnée de la cliente ni d'IBAN). null : pas un refus métier (erreur technique : seul son type, err, est écrit).
	 */
	static String motif(RuntimeException refus) {
		if (!(refus instanceof DemandeRefusee demande)) {
			return null;
		}
		if (refus instanceof SeuilAtteint atteint) {
			return "SEUIL_" + atteint.getSeuil();
		}
		return MOTIFS.getOrDefault(demande.getMessage(), "AUTRE");
	}

	private Execution signerControle(String jetonSession, Long virementId, String code) {
		Long compteId = compteService.compteCourantId(jetonSession);
		// La demande d'abord, puis le virement, puis les comptes : même ordre que l'annulation par la cliente.
		DemandeVirement demande = virements.demandeDe(virementId, compteId).flatMap(demandes::verrouiller).orElse(null);
		Virement virement = virements.verrouiller(virementId, compteId)
				.filter(Virement::isEnAttenteDeSignature)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.GONE, CODE_EXPIRE, true));
		OffsetDateTime maintenant = maintenant();
		controlerCode(virement, demande, code, maintenant);
		// Comptes relus verrouillés : un autre virement signé en même temps attend la fin de celui-ci. CU-250 :
		// le compte du bénéficiaire, s'il est dans la banque, est verrouillé aussi, toujours dans l'ordre des
		// identifiants (deux virements croisés A -> B et B -> A ne s'attendent pas mutuellement).
		Optional<Long> interneId = comptes.idParIban(virement.getIbanBeneficiaire());
		Compte destinataire = null;
		if (interneId.isPresent() && interneId.get() < compteId) {
			destinataire = verrouiller(interneId.get());
		}
		Compte compte = verrouiller(compteId);
		Activite.cliente(compte.getCustomerId());
		SeuilAtteint atteint = demande != null ? null
				: seuils.atteint(compteId, virement.getMontantCentimes(), maintenant, HttpStatus.CONFLICT, true).orElse(null);
		if (atteint == null) {
			Activite.montantCentimes(virement.getMontantCentimes());
		}
		if (interneId.isPresent() && destinataire == null) {
			destinataire = interneId.get().equals(compteId) ? compte : verrouiller(interneId.get());
		}
		if (!compte.isActif()) {
			virement.annuler(COMPTE_CLOTURE);
			throw new DemandeRefusee(HttpStatus.CONFLICT, COMPTE_CLOTURE, true);
		}
		if (virement.getMontantCentimes() > compte.getSoldeCentimes()) {
			virement.annuler(SOLDE_INSUFFISANT);
			throw new DemandeRefusee(HttpStatus.CONFLICT, SOLDE_INSUFFISANT, true);
		}
		if (atteint != null) {
			virement.annuler(SEUIL_ATTEINT);
			throw atteint;
		}
		if (demande != null) {
			utiliser(demande, compte, virement);
		}
		compte.debiter(virement.getMontantCentimes(), maintenant);
		mouvements.save(Mouvement.virementSortant(compteId, virement.getMontantCentimes(), virement.getLibelle(),
				virement.getNomBeneficiaire(), virement.getIbanBeneficiaire(), false, maintenant)
				.duVirement(virement.getId()));
		virement.executer(maintenant);
		if (destinataire != null) {
			return verserEnInterne(virement, compte, destinataire, maintenant);
		}
		return new Execution(VIREMENT_EXECUTE, compte.getSoldeCentimes());
	}

	/** Code expiré ou faux : essai compté, virement annulé si besoin, puis refus. demande : null pour un virement ordinaire. */
	private static void controlerCode(Virement virement, DemandeVirement demande, String code, OffsetDateTime maintenant) {
		switch (CodesSms.controler(virement.getCodeHache(), virement.getCodeEnvoyeLe(),
				demande == null ? virement.getCodesFaux() : demande.getCodesFaux(), code, maintenant)) {
			case EXPIRE -> {
				virement.annuler(CODE_EXPIRE);
				throw new DemandeRefusee(HttpStatus.GONE, CODE_EXPIRE, true);
			}
			case INCORRECT -> {
				virement.codeFaux();
				if (demande != null) {
					demande.codeFaux();
				}
				throw new DemandeRefusee(HttpStatus.BAD_REQUEST, CODE_INCORRECT);
			}
			case INCORRECT_DERNIER -> {
				virement.codeFaux();
				virement.annuler(TROIS_CODES_FAUX);
				if (demande != null) {
					demande.bloquerCodes(maintenant.plus(ATTENTE_CODES_FAUX));
					throw new DemandeRefusee(HttpStatus.BAD_REQUEST, CODES_BLOQUES, true);
				}
				throw new DemandeRefusee(HttpStatus.BAD_REQUEST, VIREMENT_ANNULE, true);
			}
			case CORRECT -> {
				// la signature continue
			}
		}
	}

	/** CU-707 : l'autorisation sert une seule fois, même si la banque du bénéficiaire refuse ensuite le virement. */
	private void utiliser(DemandeVirement demande, Compte compte, Virement virement) {
		if (demande.getStatut() != DemandeVirement.Statut.AUTORISE) {
			virement.annuler(DEMANDE_NON_AUTORISEE);
			throw new DemandeRefusee(HttpStatus.CONFLICT, DEMANDE_NON_AUTORISEE, true);
		}
		try {
			beneficiaireDe(compte, demande.getBeneficiaireId());
		} catch (DemandeRefusee refus) {
			virement.annuler(refus.getMessage());
			throw new DemandeRefusee(refus.getStatut(), refus.getMessage(), true);
		}
		demande.executer();
	}

	/**
	 * CU-250 : virement interne déjà débité. Compte du bénéficiaire actif : crédité, avec un mouvement « virement
	 * reçu » au nom de l'émettrice. Clôturé : virement refusé (AC04) et émettrice recréditée ; le compte du
	 * bénéficiaire n'est pas modifié.
	 */
	private Execution verserEnInterne(Virement virement, Compte compte, Compte destinataire,
			OffsetDateTime maintenant) {
		long montant = virement.getMontantCentimes();
		if (!destinataire.isActif()) {
			compte.crediter(montant, maintenant);
			virement.refuser(BENEFICIAIRE_CLOTURE);
			mouvements.save(Mouvement.recredit(compte.getId(), montant, virement.getLibelle(),
					virement.getNomBeneficiaire(), virement.getIbanBeneficiaire(), virement.getId(), maintenant));
			Activite.refus("virement refusé", "AC04");
			return new Execution(REFUSE_BENEFICIAIRE_CLOTURE, compte.getSoldeCentimes());
		}
		destinataire.crediter(montant, maintenant);
		Activite.autreCliente("VirementService.signer", "virement reçu", destinataire.getCustomerId(), montant);
		mouvements.save(new Mouvement(destinataire.getId(), montant, virement.getLibelle(), emettrice(compte), false,
				maintenant));
		return new Execution(VIREMENT_EXECUTE, compte.getSoldeCentimes());
	}

	/** Nom de l'émettrice affiché au bénéficiaire : prénoms et nom de naissance du dossier (70 caractères au plus). */
	private String emettrice(Compte compte) {
		String nom = dossiers.findById(compte.getDossierId())
				.map(dossier -> (dossier.getPrenoms() + " " + dossier.getNomNaissance()).strip())
				.filter(texte -> !texte.isEmpty())
				.orElse("Cliente de la banque");
		return nom.length() > VirementEntrant.EMETTEUR_MAX ? nom.substring(0, VirementEntrant.EMETTEUR_MAX) : nom;
	}

	private Compte verrouiller(Long id) {
		return comptes.verrouiller(id).orElseThrow(CompteInaccessibleException::new);
	}

	/**
	 * Critère 14 : refus par la banque destinataire (bouchon de test, en attendant un vrai partenaire) : montant
	 * recrédité, mouvement de recrédit, statut « refusé » avec le motif.
	 */
	@Transactional
	public Execution refuserParBanque(Long virementId, String motif) {
		Virement virement = virements.verrouiller(virementId).filter(Virement::isExecute)
				.filter(v -> !v.isFictif())
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.CONFLICT, NON_EXECUTE));
		Compte compte = comptes.verrouiller(virement.getCompteId()).orElseThrow(CompteInaccessibleException::new);
		OffsetDateTime maintenant = maintenant();
		try {
			compte.crediter(virement.getMontantCentimes(), maintenant);
		} catch (CompteNonActifException cloture) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, COMPTE_CLOTURE);
		}
		String motifRetenu = motif == null || motif.isBlank() ? MOTIF_PAR_DEFAUT : motif.strip();
		virement.refuser(motifRetenu.length() > 140 ? motifRetenu.substring(0, 140) : motifRetenu);
		mouvements.save(Mouvement.recredit(compte.getId(), virement.getMontantCentimes(), virement.getLibelle(),
				virement.getNomBeneficiaire(), virement.getIbanBeneficiaire(), virement.getId(), maintenant));
		return new Execution(RECREDITE, compte.getSoldeCentimes());
	}

	/** Critère 6 : bénéficiaire ajouté il y a moins de 24 heures, sans virement exécuté vers lui. */
	private boolean premierVirementRecent(Beneficiaire beneficiaire, OffsetDateTime maintenant) {
		return beneficiaire.getAjouteLe().isAfter(maintenant.minus(DELAI_PREMIER_VIREMENT))
				&& !virements.existsByBeneficiaireIdAndStatut(beneficiaire.getId(), Virement.EXECUTE);
	}

	/**
	 * Critère 3 : montant en euros saisi (« 1 000,5 », « 12.50 ») -> centimes ; vide si absent, nul, négatif, avec
	 * plus de deux décimales ou trop grand.
	 */
	static Long enCentimes(String montant) {
		if (montant == null) {
			return null;
		}
		String texte = montant.replaceAll("[\\s\\u00a0\\u202f]", "").replace(',', '.');
		if (!texte.matches("\\d{1,13}(\\.\\d+)?")) {
			return null;
		}
		BigDecimal valeur = new BigDecimal(texte);
		if (valeur.stripTrailingZeros().scale() > 2) {
			return null;
		}
		long centimes = valeur.movePointRight(2).longValue();
		return centimes > 0 ? centimes : null;
	}

	/** 125050 -> « 1250,50 € » (texte du SMS). */
	static String euros(long centimes) {
		return centimes / 100 + "," + String.format("%02d", centimes % 100) + " €";
	}

	private OffsetDateTime maintenant() {
		return OffsetDateTime.now(horloge);
	}

}
