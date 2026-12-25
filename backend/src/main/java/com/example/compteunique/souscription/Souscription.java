package com.example.compteunique.souscription;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.example.compteunique.catalogue.CatalogueService.Produit;
import com.example.compteunique.clausedeces.Clause;
import com.example.compteunique.clausedeces.TypeClause;
import com.example.compteunique.gestion.ModeGestion;
import com.example.compteunique.gestion.ProfilGestion;
import com.example.compteunique.gestion.RepartitionGestionLibre.Choix;
import com.example.compteunique.gestion.RepartitionGestionLibre.Saisie;

// CU-312 (PER-04) : souscription d'une cliente (premier versement, signature par code SMS, contrat créé).
@Entity
@Table(schema = "souscription", name = "souscription")
public class Souscription {

	static final String EN_COURS = "EN_COURS";
	static final String SIGNEE = "SIGNEE";
	static final String ABANDONNEE = "ABANDONNEE";
	static final short COMPARTIMENT_VOLONTAIRE = 1;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private UUID customerId;

	@Enumerated(EnumType.STRING)
	private Produit produit;

	private String statut;

	private BigDecimal montant;

	private String origineFonds;

	private String originePrecision;

	/** PER seulement (vide pour l'assurance vie). */
	private Short compartiment;

	/** Assurance vie : âge de la titulaire à la signature, donc au moment du versement initial. */
	private Short ageTitulaire;

	private String codeHache;

	private OffsetDateTime codeEnvoyeLe;

	private int codesFaux;

	private OffsetDateTime bloqueeJusquAu;

	private String numeroContrat;

	private OffsetDateTime creeLe;

	private OffsetDateTime signeeLe;

	private OffsetDateTime abandonneeLe;

	/** CU-528 : gestion choisie avant la signature ; vide : gestion pilotée par défaut. */
	@Enumerated(EnumType.STRING)
	private ModeGestion modeGestion;

	/** Vide en gestion libre. */
	@Enumerated(EnumType.STRING)
	private ProfilGestion profilGestion;

	private OffsetDateTime gestionChoisieLe;

	/** Gestion libre : fonds en euros ou nouvelle répartition (lignes dans {@link RepartitionChoisie}). */
	@Enumerated(EnumType.STRING)
	private Choix choixRepartition;

	@Enumerated(EnumType.STRING)
	private Saisie saisieRepartition;

	/** CU-343 : version du texte de la clause standard choisie ; vide : personnes nommées, ou aucun bénéficiaire. */
	private String clauseStandardVersion;

	protected Souscription() {
	}

	Souscription(UUID customerId, Produit produit, OffsetDateTime le) {
		this.customerId = customerId;
		this.produit = produit;
		this.statut = EN_COURS;
		this.compartiment = produit == Produit.PER ? COMPARTIMENT_VOLONTAIRE : null;
		this.creeLe = le;
	}

	void ageTitulaire(int age) {
		this.ageTitulaire = (short) age;
	}

	public Long getId() {
		return id;
	}

	public Short getAgeTitulaire() {
		return ageTitulaire;
	}

	/** Premier versement saisi ou modifié. */
	void versement(BigDecimal montant, String origineFonds, String originePrecision) {
		this.montant = montant;
		this.origineFonds = origineFonds;
		this.originePrecision = originePrecision;
	}

	/** Vrai si cette saisie est déjà celle de la souscription. */
	boolean memeVersement(BigDecimal montant, String origineFonds, String originePrecision) {
		return this.montant.compareTo(montant) == 0 && this.origineFonds.equals(origineFonds)
				&& Objects.equals(this.originePrecision, originePrecision);
	}

	void clauseStandard(String version) {
		this.clauseStandardVersion = version;
	}

	/** Clause choisie, à partir des personnes nommées de la souscription. */
	Clause clause(List<BeneficiaireClause> nommes) {
		if (!nommes.isEmpty()) {
			return new Clause(TypeClause.NOMMEE, null, nommes.stream().map(BeneficiaireClause::beneficiaire).toList());
		}
		return clauseStandardVersion == null ? Clause.AUCUNE
				: new Clause(TypeClause.STANDARD, clauseStandardVersion, List.of());
	}

	/** CU-528 : mode de gestion choisi avant la signature, avec la date du choix. */
	void choisirGestion(ModeGestion mode, ProfilGestion profil, Choix repartition, Saisie saisie, OffsetDateTime le) {
		this.modeGestion = mode;
		this.profilGestion = profil;
		this.choixRepartition = repartition;
		this.saisieRepartition = saisie;
		this.gestionChoisieLe = le;
	}

	/** Vrai pendant le blocage de 30 minutes qui suit le 3e code erroné. */
	boolean estBloquee(OffsetDateTime maintenant) {
		return bloqueeJusquAu != null && maintenant.isBefore(bloqueeJusquAu);
	}

	/** Nouveau code envoyé ; un blocage terminé remet le compteur de codes erronés à zéro. */
	void codeEnvoye(String codeHache, OffsetDateTime le) {
		if (bloqueeJusquAu != null) {
			bloqueeJusquAu = null;
			codesFaux = 0;
		}
		this.codeHache = codeHache;
		this.codeEnvoyeLe = le;
	}

	void codeExpire() {
		codeHache = null;
		codeEnvoyeLe = null;
	}

	void codeFaux() {
		codesFaux++;
	}

	void bloquer(OffsetDateTime maintenant, Duration duree) {
		codesFaux++;
		codeExpire();
		bloqueeJusquAu = maintenant.plus(duree);
	}

	void signer(String numeroContrat, OffsetDateTime le) {
		this.statut = SIGNEE;
		this.numeroContrat = numeroContrat;
		this.signeeLe = le;
		codeExpire();
	}

	/** CU-705 : abandon ; le code ne marche plus, la précision libre est effacée, le reste est gardé. */
	void abandonner(OffsetDateTime le) {
		this.statut = ABANDONNEE;
		this.abandonneeLe = le;
		this.originePrecision = null;
		codeExpire();
	}

	/** CU-705 : abandonner n'efface ni les codes erronés ni le blocage de 30 minutes. */
	void reprendreBlocage(Souscription abandonnee) {
		this.codesFaux = abandonnee.codesFaux;
		this.bloqueeJusquAu = abandonnee.bloqueeJusquAu;
	}

	boolean estAbandonnee() {
		return ABANDONNEE.equals(statut);
	}

	boolean estSignee() {
		return SIGNEE.equals(statut);
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public Produit getProduit() {
		return produit;
	}

	public String getStatut() {
		return statut;
	}

	public BigDecimal getMontant() {
		return montant;
	}

	public String getOrigineFonds() {
		return origineFonds;
	}

	public String getOriginePrecision() {
		return originePrecision;
	}

	public Short getCompartiment() {
		return compartiment;
	}

	public String getCodeHache() {
		return codeHache;
	}

	public OffsetDateTime getCodeEnvoyeLe() {
		return codeEnvoyeLe;
	}

	public int getCodesFaux() {
		return codesFaux;
	}

	public OffsetDateTime getBloqueeJusquAu() {
		return bloqueeJusquAu;
	}

	public String getNumeroContrat() {
		return numeroContrat;
	}

	public OffsetDateTime getCreeLe() {
		return creeLe;
	}

	public OffsetDateTime getAbandonneeLe() {
		return abandonneeLe;
	}

	public OffsetDateTime getSigneeLe() {
		return signeeLe;
	}

	public ModeGestion getModeGestion() {
		return modeGestion;
	}

	public ProfilGestion getProfilGestion() {
		return profilGestion;
	}

	public OffsetDateTime getGestionChoisieLe() {
		return gestionChoisieLe;
	}

	public Choix getChoixRepartition() {
		return choixRepartition;
	}

	public Saisie getSaisieRepartition() {
		return saisieRepartition;
	}

}
