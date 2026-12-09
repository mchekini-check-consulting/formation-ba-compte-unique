package com.example.compteunique.livreta;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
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
import com.example.compteunique.documents.MesDocuments;
import com.example.compteunique.documents.NouveauDocument;
import com.example.compteunique.documents.TypeDocument;
import com.example.compteunique.logging.Activite;
import com.example.compteunique.logging.LogMetier;
import com.example.compteunique.logging.Loggable;

// CU-34 : signature de la convention du Livret A, une fois l'ouverture validée (CU-31 ou CU-296) et le versement
// initial choisi (CU-33). Code à 6 chiffres envoyé par SMS (CodesSms : valable 5 minutes, nouveau code possible) ;
// au 3e code erroné, signature bloquée 30 minutes (mêmes règles que le PER et l'assurance vie). Code correct : le
// versement initial est débité du compte courant (mouvement « Versement initial Livret A »), le Livret A est créé
// avec ce solde et la demande passe à « signée ». Solde devenu insuffisant : rien n'est débité ni créé.
// La copie de la convention signée est conservée dans « Mes documents », dans la même opération.
@Service
@Loggable
public class SignatureLivretAService {

	static final Duration BLOCAGE = Duration.ofMinutes(30);

	static final String HORS_ETAPE = "La convention se signe une fois l'ouverture de votre Livret A validée et votre versement initial choisi.";
	static final String CODE_REQUIS = "Demandez un code pour signer.";
	static final String CODE_EXPIRE = "Code expiré : demandez un nouveau code.";
	static final String CODE_INCORRECT = "Code incorrect : vérifiez-le ou demandez un nouveau code.";
	static final String BLOQUEE = "Trois codes erronés : la signature est bloquée jusqu'à %s.";
	static final String SOLDE_INSUFFISANT = "Solde de votre compte courant insuffisant : modifiez le montant de votre versement initial.";
	static final String TEXTE_SMS = "Hi-Tech Bank : votre code pour signer la convention de votre Livret A est %s. Il est valable 5 minutes.";
	static final String LIBELLE_MOUVEMENT = "Versement initial Livret A";
	static final String NOM_LIVRET = "Livret A Hi-Tech Bank ";

	private static final DateTimeFormatter HEURE = DateTimeFormatter.ofPattern("H 'h' mm", Locale.FRENCH);

	private final CompteService comptes;
	private final CompteRepository comptesVerrouilles;
	private final MouvementRepository mouvements;
	private final DemandeLivretARepository demandes;
	private final LivretARepository livrets;
	private final CodesSms codes;
	private final MesDocuments documents;
	private final Clock horloge;

	@Autowired
	public SignatureLivretAService(CompteService comptes, CompteRepository comptesVerrouilles,
			MouvementRepository mouvements, DemandeLivretARepository demandes, LivretARepository livrets,
			CodesSms codes, MesDocuments documents) {
		this(comptes, comptesVerrouilles, mouvements, demandes, livrets, codes, documents, Clock.systemDefaultZone());
	}

	SignatureLivretAService(CompteService comptes, CompteRepository comptesVerrouilles, MouvementRepository mouvements,
			DemandeLivretARepository demandes, LivretARepository livrets, CodesSms codes, MesDocuments documents,
			Clock horloge) {
		this.comptes = comptes;
		this.comptesVerrouilles = comptesVerrouilles;
		this.mouvements = mouvements;
		this.demandes = demandes;
		this.livrets = livrets;
		this.codes = codes;
		this.documents = documents;
		this.horloge = horloge;
	}

	/** Envoie un code de signature par SMS (premier code, ou nouveau code après expiration ou erreur), hors blocage. */
	@Transactional
	public DemandeLivretA envoyerCode(String jetonSession, String reference) {
		Compte compte = LivretAService.compteOuvert(comptes.compteCourant(jetonSession));
		DemandeLivretA demande = demandeASigner(reference, compte);
		OffsetDateTime maintenant = OffsetDateTime.now(horloge);
		refuserSiBloquee(demande, maintenant);
		demande.codeEnvoye(codes.envoyer(compte, code -> TEXTE_SMS.formatted(code)), maintenant);
		return demande;
	}

	/**
	 * Code correct dans les 5 minutes : débit du versement initial, Livret A créé, demande signée. Sinon le refus
	 * (code erroné, expiré, blocage) est enregistré et la cliente peut demander un nouveau code.
	 */
	@Transactional(noRollbackFor = DemandeRefusee.class)
	@LogMetier(message = "Livret A ouvert", messageEchec = "ouverture du Livret A refusée")
	public DemandeLivretA signer(String jetonSession, String reference, String code) {
		Compte compte = LivretAService.compteOuvert(comptes.compteCourant(jetonSession));
		Activite.cliente(compte.getCustomerId());
		// Compte verrouillé dès le début : deux signatures simultanées de la même cliente passent l'une après l'autre.
		Compte aDebiter = comptesVerrouilles.verrouiller(compte.getId()).orElseThrow(CompteInaccessibleException::new);
		DemandeLivretA demande = demandeASigner(reference, compte);
		OffsetDateTime maintenant = OffsetDateTime.now(horloge);
		refuserSiBloquee(demande, maintenant);
		if (demande.getCodeHache() == null) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, CODE_REQUIS);
		}
		switch (CodesSms.controler(demande.getCodeHache(), demande.getCodeEnvoyeLe(), demande.getCodesFaux(), code,
				maintenant)) {
			case EXPIRE -> {
				demande.codeExpire();
				throw new DemandeRefusee(HttpStatus.GONE, CODE_EXPIRE);
			}
			case INCORRECT -> {
				demande.codeFaux();
				throw new DemandeRefusee(HttpStatus.BAD_REQUEST, CODE_INCORRECT);
			}
			case INCORRECT_DERNIER -> {
				demande.bloquer(maintenant, BLOCAGE);
				throw bloquee(demande);
			}
			case CORRECT -> {
				// suite ci-dessous
			}
		}
		// Contrôle du solde avant la première écriture : un refus ici ne laisse ni débit ni Livret A.
		long centimes = demande.getVersementInitialCentimes();
		if (!aDebiter.isActif() || centimes > aDebiter.getSoldeCentimes()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, SOLDE_INSUFFISANT);
		}
		String numero = numero();
		aDebiter.debiter(centimes, maintenant);
		mouvements.save(Mouvement.versementEpargne(aDebiter.getId(), centimes, LIBELLE_MOUVEMENT, NOM_LIVRET + numero,
				maintenant));
		LivretA livret = new LivretA(numero, demande, aDebiter.getId(), centimes, maintenant);
		livrets.save(livret);
		demande.signer(maintenant);
		documents.conserver(demande.getCustomerId(),
				new NouveauDocument(TypeDocument.CONVENTION_LIVRET_A, ConventionLivretA.TITRE, ConventionLivretA.VERSION,
						ConventionLivretA.copieSignee(numero, centimes, demande.getAttestationLe(), maintenant), maintenant,
						livret.getId()));
		return demande;
	}

	/** Demande de la cliente, à l'étape de la signature (ouverture validée et versement initial choisi). */
	private DemandeLivretA demandeASigner(String reference, Compte compte) {
		DemandeLivretA demande = demandes.findByReferenceAndCustomerId(reference, compte.getCustomerId())
				.orElseThrow(() -> new DemandeRefusee(HttpStatus.NOT_FOUND, LivretAService.DEMANDE_INTROUVABLE));
		if (!demande.attendSignature()) {
			throw new DemandeRefusee(HttpStatus.CONFLICT, HORS_ETAPE);
		}
		return demande;
	}

	/** Numéro du Livret A : « LA- » suivi de 8 caractères. */
	static String numero() {
		return "LA-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
	}

	private static void refuserSiBloquee(DemandeLivretA demande, OffsetDateTime maintenant) {
		if (demande.estBloquee(maintenant)) {
			throw bloquee(demande);
		}
	}

	private static DemandeRefusee bloquee(DemandeLivretA demande) {
		return new DemandeRefusee(HttpStatus.LOCKED,
				String.format(BLOQUEE, DateMetier.heureDeParis(demande.getBloqueeJusquAu()).format(HEURE)));
	}

}
