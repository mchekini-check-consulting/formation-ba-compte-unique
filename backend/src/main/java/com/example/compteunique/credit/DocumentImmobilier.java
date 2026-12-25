package com.example.compteunique.credit;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-604 : un document déposé dans un dossier de prêt immobilier (V79). Sans ligne ici, il est « À déposer ». */
@Entity
@Table(schema = "credit", name = "document_immobilier")
public class DocumentImmobilier {

	private static final String UTILITE_APPORT = "Il montre d'où vient cette partie de votre apport.";

	/** logement : à déposer seulement quand la cliente a trouvé son logement. */
	public enum TypeDocument {
		PIECE_IDENTITE("Pièce d'identité", "Votre nouvelle pièce d'identité, recto et verso",
				"Celle que nous avons a expiré : nous devons vérifier votre identité."),
		SALAIRE("Bulletins de salaire", "Vos 3 derniers bulletins de salaire",
				"Ils nous permettent de vérifier votre salaire."),
		INDEPENDANT("Activité indépendante", "Vos bilans ou déclarations des 3 dernières années",
				"Ils nous permettent de vérifier les revenus de votre activité."),
		PENSION_RECUE("Pension reçue", "Un justificatif de la pension que vous recevez",
				"Il nous permet de compter cette pension dans vos revenus."),
		LOYERS_RECUS("Loyers reçus", "Le bail ou un justificatif des loyers que vous recevez",
				"Il nous permet de compter ces loyers dans vos revenus."),
		PENSION_VERSEE("Pension versée", "Un justificatif de versement",
				"Il nous permet de vérifier le montant que vous payez chaque mois."),
		IMPOTS("Avis d'imposition", "Vos 2 derniers avis d'imposition", "Ils confirment les revenus que vous avez déclarés."),
		RELEVES_BANCAIRES("Relevés de vos autres banques", "Les relevés des 3 derniers mois, pour chaque compte",
				"Ils nous permettent de comprendre votre budget."),
		CREDIT("Tableau de remboursement", "Le tableau de remboursement de ce crédit",
				"Il nous permet de vérifier ce qu'il vous reste à payer."),
		EPARGNE("Relevé d'épargne", "Le dernier relevé de cette épargne",
				"Il montre que l'argent de votre apport est disponible."),
		DONATION("Donation", "Un justificatif de la donation", UTILITE_APPORT),
		VENTE("Vente d'un bien", "Un justificatif de la vente", UTILITE_APPORT),
		AUTRE_APPORT("Autre origine de votre apport", "Un justificatif de cette somme",
				UTILITE_APPORT),
		OFFRE("Offre d'achat acceptée", "L'offre d'achat signée par vous et par le vendeur",
				"Elle confirme le logement et son prix.", true),
		PROMESSE("Promesse de vente", "La promesse de vente signée", "Elle confirme le logement, son prix et vos délais.", true),
		DEVIS("Devis des travaux", "Les devis de tous vos travaux", "Ils confirment le montant des travaux à financer.", true),
		DIAGNOSTIC("Diagnostic énergétique", "Le diagnostic énergétique du logement (DPE)",
				"Il indique la consommation d'énergie du logement.", true),
		CONSTRUCTION("Construction", "Le contrat de construction ou les devis",
				"Ils confirment le prix et les étapes de la construction.", true),
		/** CU-606 : contrat ou devis d'un autre assureur, déposé et étudié à l'étape « Mon assurance », jamais dans la liste. */
		CONTRAT_ASSURANCE("Contrat d'assurance", "Votre contrat ou votre devis d'assurance",
				"Il nous permet de vérifier les garanties.");

		final String titre;
		final String aFournir;
		final String utilite;
		final boolean logement;

		TypeDocument(String titre, String aFournir, String utilite) {
			this(titre, aFournir, utilite, false);
		}

		TypeDocument(String titre, String aFournir, String utilite, boolean logement) {
			this.titre = titre;
			this.aFournir = aFournir;
			this.utilite = utilite;
			this.logement = logement;
		}
	}

	/** RECU : déposé, pas encore vérifié. */
	public enum Etat {
		RECU, ACCEPTE, A_REMPLACER
	}

	public enum Raison {
		ILLISIBLE("Le document est illisible."), INCOMPLET("Le document est incomplet."),
		TROP_ANCIEN("Le document est trop ancien."), MAUVAIS_DOCUMENT("Ce n'est pas le document demandé.");

		final String texte;

		Raison(String texte) {
			this.texte = texte;
		}
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "dossier_id", nullable = false, updatable = false)
	private Long dossierId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 30)
	private TypeDocument type;

	@Column(nullable = false, updatable = false)
	private long reference;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Etat etat;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private Raison raison;

	@Column(name = "modifie_le", nullable = false)
	private OffsetDateTime modifieLe;

	protected DocumentImmobilier() {
	}

	DocumentImmobilier(Long dossierId, TypeDocument type, long reference, OffsetDateTime quand) {
		this.dossierId = dossierId;
		this.type = type;
		this.reference = reference;
		recevoir(quand);
	}

	final void recevoir(OffsetDateTime quand) {
		this.etat = Etat.RECU;
		this.raison = null;
		this.modifieLe = quand;
	}

	/** Décision de la banque ; sans raison, le document est accepté. */
	void decider(Raison aRemplacer, OffsetDateTime quand) {
		this.etat = aRemplacer == null ? Etat.ACCEPTE : Etat.A_REMPLACER;
		this.raison = aRemplacer;
		this.modifieLe = quand;
	}

	public Long getId() {
		return id;
	}

	public Long getDossierId() {
		return dossierId;
	}

	public TypeDocument getType() {
		return type;
	}

	public long getReference() {
		return reference;
	}

	public Etat getEtat() {
		return etat;
	}

	public Raison getRaison() {
		return raison;
	}

	public OffsetDateTime getModifieLe() {
		return modifieLe;
	}

}
