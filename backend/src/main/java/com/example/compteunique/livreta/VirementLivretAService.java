package com.example.compteunique.livreta;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.compteunique.beneficiaire.CodesSms;
import com.example.compteunique.beneficiaire.DemandeRefusee;
import com.example.compteunique.compte.Compte;
import com.example.compteunique.compte.CompteInaccessibleException;
import com.example.compteunique.compte.CompteRepository;
import com.example.compteunique.compte.CompteService;
import com.example.compteunique.compte.Mouvement;
import com.example.compteunique.compte.MouvementRepository;
import com.example.compteunique.datemetier.DateMetier;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

// CU-41 (US-30) : virement exceptionnel du compte courant Hi-Tech Bank (seule source pour l'instant, choix BA du
// 15/12/2026 ; l'autre banque viendra plus tard) vers le Livret A de la cliente. Montant : 10 € minimum, sans
// dépasser le plafond de 22 950 € (le montant encore versable est indiqué), au plus le solde du compte courant.
// Confirmation par un code SMS (CodesSms : 5 minutes) ; au 3e code erroné, virements bloqués 30 minutes (comme la
// signature, CU-34). Code correct : compte courant débité (mouvement « Virement vers Livret A »), Livret A crédité
// immédiatement, dans la même opération ; le versement rapporte à partir de la quinzaine suivante.
@Service
@Loggable
public class VirementLivretAService {

	static final Duration BLOCAGE = Duration.ofMinutes(30);

	static final String MINIMUM = "Le montant minimum d'un versement est de 10 €";
	static final String MONTANT_INVALIDE = "Montant invalide : saisissez un montant en euros, par exemple 150 ou 150,50";
	static final String PLAFOND = "Ce versement dépasserait le plafond de 22 950 € de votre Livret A : vous pouvez encore verser %s.";
	static final String PLAFOND_ATTEINT = "Plafond atteint : vous ne pouvez plus effectuer de versement.";
	static final String SOLDE_INSUFFISANT = "Solde de votre compte courant insuffisant pour ce virement.";
	static final String COMPTE_FERME = "Votre compte courant est clôturé : vous ne pouvez pas faire de virement sur votre Livret A.";
	static final String SANS_LIVRET_A = "Vous n'avez pas encore de Livret A.";
	static final String VIREMENT_INTROUVABLE = "Ce virement n'existe pas ou n'est plus en attente : recommencez.";
	static final String CODE_EXPIRE = "Code expiré : demandez un nouveau code.";
	static final String CODE_INCORRECT = "Code incorrect : vérifiez-le ou demandez un nouveau code.";
	static final String BLOQUE = "Trois codes erronés : les virements sur votre Livret A sont bloqués jusqu'à %s.";
	static final String TEXTE_SMS = "Hi-Tech Bank : votre code pour confirmer votre virement de %s sur votre Livret A est %s. Il est valable 5 minutes.";
	static final String LIBELLE_MOUVEMENT = "Virement vers Livret A";
	static final String INTERETS = "Ce versement rapporte des intérêts à partir du %s.";

	/** Euros, avec au plus deux décimales (virgule ou point). */
	private static final Pattern MONTANT = Pattern.compile("^\\d{1,9}([.,]\\d{1,2})?$");
	private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRENCH);
	private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH);

	/** Ce que la page affiche avant la saisie : compte à débiter par défaut, son solde, ce qui reste versable. */
	public record Preparation(String compteDebite, long soldeDisponibleCentimes, long versableCentimes,
			long minimumCentimes, boolean plafondAtteint) {
	}

	/** Virement en attente du code, ou effectué (récapitulatif). */
	public record Virement(long id, String statut, String compteDebite, long montantCentimes,
			long nouveauSoldeCentimes, OffsetDateTime codeEnvoyeLe, OffsetDateTime effectueLe,
			LocalDate interetsAPartirDu, String information) {
	}

	private final CompteService comptes;
	private final CompteRepository comptesVerrouilles;
	private final MouvementRepository mouvements;
	private final LivretARepository livrets;
	private final VirementLivretARepository virements;
	private final CodesSms codes;
	private final DateMetier dateMetier;

	public VirementLivretAService(CompteService comptes, CompteRepository comptesVerrouilles,
			MouvementRepository mouvements, LivretARepository livrets, VirementLivretARepository virements,
			CodesSms codes, DateMetier dateMetier) {
		this.comptes = comptes;
		this.comptesVerrouilles = comptesVerrouilles;
		this.mouvements = mouvements;
		this.livrets = livrets;
		this.virements = virements;
		this.codes = codes;
		this.dateMetier = dateMetier;
	}

	/** Compte courant proposé par défaut, avec son solde disponible, et montant encore versable. */
	@Transactional(readOnly = true)
	public Preparation preparer(String jetonSession) {
		Compte compte = compteOuvert(jetonSession);
		LivretA livret = livret(compte);
		long versable = versable(livret);
		return new Preparation(compte.getIbanMasque(), compte.getSoldeCentimes(), versable,
				ParametresLivretA.minimumCentimes(), versable == 0);
	}

	/**
	 * Montant contrôlé, virement enregistré en attente (un virement encore en attente est remplacé) et code envoyé
	 * par SMS. Hors blocage.
	 */
	@Transactional
	public Virement demander(String jetonSession, String montant) {
		Compte compte = compteOuvert(jetonSession);
		LivretA livret = livret(compte);
		OffsetDateTime maintenant = maintenant();
		refuserSiBloque(livret, maintenant);
		long centimes = centimes(montant);
		controler(centimes, livret, compte);
		virements.findByLivretAIdAndStatut(livret.getId(), VirementLivretA.EN_ATTENTE)
				.forEach(VirementLivretA::annuler);
		VirementLivretA virement = virements.save(new VirementLivretA(livret, compte.getId(), centimes, maintenant));
		virement.codeEnvoye(codes.envoyer(compte, code -> TEXTE_SMS.formatted(DemandeLivretAVue.euros(centimes), code)),
				maintenant);
		return vue(virement, compte, livret);
	}

	/** Nouveau code pour un virement en attente (après expiration ou erreur), hors blocage. */
	@Transactional
	public Virement nouveauCode(String jetonSession, long virementId) {
		Compte compte = compteOuvert(jetonSession);
		LivretA livret = livret(compte);
		OffsetDateTime maintenant = maintenant();
		refuserSiBloque(livret, maintenant);
		VirementLivretA virement = enAttente(virementId, livret);
		virement.codeEnvoye(codes.envoyer(compte,
				code -> TEXTE_SMS.formatted(DemandeLivretAVue.euros(virement.getMontantCentimes()), code)), maintenant);
		return vue(virement, compte, livret);
	}

	/**
	 * Code correct dans les 5 minutes : débit du compte courant et crédit du Livret A. Sinon le refus (code erroné,
	 * expiré, blocage) est enregistré.
	 */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	@LogMetier(message = "virement vers le Livret A effectué", messageEchec = "virement vers le Livret A refusé")
	public Virement confirmer(String jetonSession, long virementId, String code) {
		Compte compte = compteOuvert(jetonSession);
		Activite.cliente(compte.getCustomerId());
		// Compte verrouillé dès le début : deux confirmations simultanées de la même cliente passent l'une après l'autre.
		Compte aDebiter = comptesVerrouilles.verrouiller(compte.getId()).orElseThrow(CompteInaccessibleException::new);
		LivretA livret = livret(compte);
		OffsetDateTime maintenant = maintenant();
		refuserSiBloque(livret, maintenant);
		VirementLivretA virement = enAttente(virementId, livret);
		if (virement.getCodeHache() == null) {
			throw new DemandeRefusee(HttpStatus.GONE, CODE_EXPIRE);
		}
		switch (CodesSms.controler(virement.getCodeHache(), virement.getCodeEnvoyeLe(), virement.getCodesFaux(), code,
				maintenant)) {
			case EXPIRE -> {
				virement.codeExpire();
				throw new DemandeRefusee(HttpStatus.GONE, CODE_EXPIRE);
			}
			case INCORRECT -> {
				virement.codeFaux();
				throw new DemandeRefusee(HttpStatus.BAD_REQUEST, CODE_INCORRECT);
			}
			case INCORRECT_DERNIER -> {
				virement.bloquer(maintenant, BLOCAGE);
				throw bloque(virement.getBloqueJusquAu());
			}
			case CORRECT -> {
				// suite ci-dessous
			}
		}
		// Solde et plafond revérifiés avant la première écriture : un refus ici ne laisse ni débit ni crédit, et le
		// virement est annulé (la cliente recommence avec un autre montant).
		long centimes = virement.getMontantCentimes();
		try {
			controler(centimes, livret, aDebiter);
		} catch (DemandeRefusee refus) {
			virement.annuler();
			throw refus;
		}
		aDebiter.debiter(centimes, maintenant);
		mouvements.save(Mouvement.versementEpargne(aDebiter.getId(), centimes, LIBELLE_MOUVEMENT,
				SignatureLivretAService.NOM_LIVRET + livret.getNumero(), maintenant));
		livret.crediter(centimes, maintenant);
		virement.effectuer(maintenant);
		return vue(virement, aDebiter, livret);
	}

	private Compte compteOuvert(String jetonSession) {
		Compte compte = comptes.compteCourant(jetonSession);
		if (!compte.isActif()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, COMPTE_FERME, true);
		}
		return compte;
	}

	private LivretA livret(Compte compte) {
		return livrets.findByCustomerId(compte.getCustomerId())
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, SANS_LIVRET_A, true));
	}

	private VirementLivretA enAttente(long virementId, LivretA livret) {
		return virements.findByIdAndLivretAId(virementId, livret.getId()).filter(VirementLivretA::enAttente)
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, VIREMENT_INTROUVABLE));
	}

	private OffsetDateTime maintenant() {
		return dateMetier.maintenant().toOffsetDateTime();
	}

	private void refuserSiBloque(LivretA livret, OffsetDateTime maintenant) {
		virements.findFirstByLivretAIdAndBloqueJusquAuAfterOrderByBloqueJusquAuDesc(livret.getId(), maintenant)
				.ifPresent(v -> {
					throw bloque(v.getBloqueJusquAu());
				});
	}

	private static DemandeRefusee bloque(OffsetDateTime jusquAu) {
		return new DemandeRefusee(HttpStatus.LOCKED, BLOQUE.formatted(DateMetier.heureDeParis(jusquAu).format(HEURE)));
	}

	private static long versable(LivretA livret) {
		return Math.max(0, ParametresLivretA.plafondCentimes() - livret.getSoldeCentimes());
	}

	/** Plafond (montant encore versable indiqué) puis solde du compte courant. */
	private static void controler(long centimes, LivretA livret, Compte compte) {
		long versable = versable(livret);
		if (versable == 0) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, PLAFOND_ATTEINT);
		}
		if (centimes > versable) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, PLAFOND.formatted(DemandeLivretAVue.euros(versable)));
		}
		if (!compte.isActif() || centimes > compte.getSoldeCentimes()) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, SOLDE_INSUFFISANT);
		}
	}

	/** Montant saisi -> centimes. Vide, négatif, non numérique, plus de deux décimales : invalide ; sous 10 € : minimum. */
	static long centimes(String saisie) {
		String lu = saisie == null ? "" : saisie.replaceAll("[\\s\\u00A0\\u202F]", "");
		if (!MONTANT.matcher(lu).matches()) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MONTANT_INVALIDE);
		}
		long centimes = new BigDecimal(lu.replace(',', '.')).movePointRight(2).longValueExact();
		if (centimes < ParametresLivretA.minimumCentimes()) {
			throw new DemandeRefusee(HttpStatus.BAD_REQUEST, MINIMUM);
		}
		return centimes;
	}

	private static Virement vue(VirementLivretA virement, Compte compte, LivretA livret) {
		boolean effectue = virement.estEffectue();
		long nouveauSolde = effectue ? livret.getSoldeCentimes()
				: livret.getSoldeCentimes() + virement.getMontantCentimes();
		LocalDate jour = DateMetier.heureDeParis(effectue ? virement.getEffectueLe() : virement.getPrepareLe())
				.toLocalDate();
		LocalDate interets = InteretsLivretA.quinzaineSuivante(jour);
		return new Virement(virement.getId(), virement.getStatut(), compte.getIbanMasque(),
				virement.getMontantCentimes(), nouveauSolde, virement.getCodeEnvoyeLe(), virement.getEffectueLe(),
				interets, INTERETS.formatted(jour(interets)));
	}

	/** « 1er janvier 2027 », « 16 décembre 2026 ». */
	static String jour(LocalDate date) {
		String texte = date.format(JOUR);
		return date.getDayOfMonth() == 1 ? "1er" + texte.substring(1) : texte;
	}

}
