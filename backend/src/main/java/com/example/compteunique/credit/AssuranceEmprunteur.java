package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.Set;

import com.example.compteunique.credit.CalculAssurance.Cout;
import com.example.compteunique.credit.CalculAssurance.GarantieAssurance;
import com.example.compteunique.credit.SimulateurImmobilier.UsageBien;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/**
 * CU-606 : une assurance choisie pour un dossier (V82) : celle qui est confirmée, ou celle en cours. Aucune donnée de santé.
 * « À revoir » n'est pas un état : il est calculé à la lecture ({@link FinancementDossier}).
 */
@Entity
@Table(schema = "credit", name = "assurance_emprunteur")
public class AssuranceEmprunteur {

	public enum TypeAssurance {
		BANQUE, AUTRE
	}

	/** A_ENVOYER : l'assureur n'était pas disponible ; EN_ETUDE : contrat d'un autre assureur étudié par la banque. */
	public enum Etat {
		A_ENVOYER, EN_ATTENTE, EN_ETUDE, ACCEPTEE, AVEC_CONDITIONS, REFUSEE
	}

	/** Prêt au moment de la demande ; dateLimite : vide si le projet n'en a pas. */
	@Embeddable
	record Pret(@Column(nullable = false, precision = 12, scale = 2) BigDecimal montant,
			@Column(name = "duree_ans", nullable = false) int dureeAns,
			@Column(name = "decalage_mois", nullable = false) int decalageMois,
			@Enumerated(EnumType.STRING) @Column(name = "usage_bien", nullable = false, length = 30) UsageBien usage,
			@Column(name = "date_limite") LocalDate dateLimite) {

		int mois() {
			return dureeAns * 12 + decalageMois;
		}

		/** Mêmes montants d'assurance. */
		boolean memesMontants(BigDecimal autreMontant, int autreDuree, int autreDecalage) {
			return montant.compareTo(autreMontant) == 0 && dureeAns == autreDuree && decalageMois == autreDecalage;
		}

	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "dossier_id", nullable = false, updatable = false)
	private Long dossierId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 10)
	private TypeAssurance type;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Etat etat;

	@Column(name = "sans_questionnaire", nullable = false, updatable = false)
	private boolean sansQuestionnaire;

	@Column(name = "tarif_pct", precision = 5, scale = 2)
	private BigDecimal tarifPct;

	@Column(name = "nom_assureur", updatable = false, length = 100)
	private String nomAssureur;

	@Column(name = "document_id", updatable = false)
	private Long documentId;

	@Embedded
	private Cout cout;

	@Embedded
	private Pret pret;

	@Column(name = "demande_le", nullable = false, updatable = false)
	private OffsetDateTime demandeLe;

	@Column(name = "reponse_le")
	private OffsetDateTime reponseLe;

	@Column(name = "texte_refus", length = 500)
	private String texteRefus;

	@ElementCollection
	@CollectionTable(schema = "credit", name = "garantie_manquante", joinColumns = @JoinColumn(name = "assurance_id"))
	@Enumerated(EnumType.STRING)
	@Column(name = "garantie", nullable = false, length = 20)
	private Set<GarantieAssurance> garantiesManquantes = EnumSet.noneOf(GarantieAssurance.class);

	@Column(name = "confirme_le")
	private OffsetDateTime confirmeLe;

	protected AssuranceEmprunteur() {
	}

	private AssuranceEmprunteur(Long dossierId, TypeAssurance type, Pret pret, Cout cout, OffsetDateTime quand) {
		this.dossierId = dossierId;
		this.type = type;
		this.pret = pret;
		this.cout = cout;
		this.demandeLe = quand;
	}

	/** sansQuestionnaire : acceptée tout de suite ; sinon, à envoyer à l'assureur. */
	static AssuranceEmprunteur banque(Long dossierId, Pret pret, BigDecimal tarifPct, boolean sansQuestionnaire,
			OffsetDateTime quand) {
		var a = new AssuranceEmprunteur(dossierId, TypeAssurance.BANQUE, pret,
				CalculAssurance.banque(pret.montant(), pret.mois(), tarifPct), quand);
		a.tarifPct = tarifPct;
		a.sansQuestionnaire = sansQuestionnaire;
		a.etat = sansQuestionnaire ? Etat.ACCEPTEE : Etat.A_ENVOYER;
		a.reponseLe = sansQuestionnaire ? quand : null;
		return a;
	}

	static AssuranceEmprunteur autre(Long dossierId, Pret pret, String nomAssureur, Cout cout, Long documentId,
			OffsetDateTime quand) {
		var a = new AssuranceEmprunteur(dossierId, TypeAssurance.AUTRE, pret, cout, quand);
		a.nomAssureur = nomAssureur;
		a.documentId = documentId;
		a.etat = Etat.EN_ETUDE;
		return a;
	}

	void attendre() {
		this.etat = Etat.EN_ATTENTE;
	}

	/** nouveauTarifPct : seulement avec des conditions. */
	void repondre(Etat reponse, BigDecimal nouveauTarifPct, OffsetDateTime quand) {
		this.etat = reponse;
		this.reponseLe = quand;
		if (reponse == Etat.AVEC_CONDITIONS) {
			this.tarifPct = nouveauTarifPct;
			this.cout = CalculAssurance.banque(pret.montant(), pret.mois(), nouveauTarifPct);
		}
	}

	void refuserLeContrat(Set<GarantieAssurance> manquantes, String texte, OffsetDateTime quand) {
		repondre(Etat.REFUSEE, null, quand);
		this.garantiesManquantes.addAll(manquantes);
		this.texteRefus = texte;
	}

	void confirmer(OffsetDateTime quand) {
		this.confirmeLe = quand;
	}

	boolean estConfirmee() {
		return confirmeLe != null;
	}

	boolean estAcceptee() {
		return etat == Etat.ACCEPTEE || etat == Etat.AVEC_CONDITIONS;
	}

	/** Assurance de la banque à son tarif normal : la seule qui suit les changements de ce tarif. */
	boolean auTarifNormal() {
		return type == TypeAssurance.BANQUE && etat != Etat.AVEC_CONDITIONS;
	}

	boolean estDeLaBanque() {
		return type == TypeAssurance.BANQUE;
	}

	public Long getId() {
		return id;
	}

	public Long getDossierId() {
		return dossierId;
	}

	public TypeAssurance getType() {
		return type;
	}

	public Etat getEtat() {
		return etat;
	}

	public boolean isSansQuestionnaire() {
		return sansQuestionnaire;
	}

	public BigDecimal getTarifPct() {
		return tarifPct;
	}

	public String getNomAssureur() {
		return nomAssureur;
	}

	public Long getDocumentId() {
		return documentId;
	}

	public Cout getCout() {
		return cout;
	}

	Pret getPret() {
		return pret;
	}

	public OffsetDateTime getDemandeLe() {
		return demandeLe;
	}

	public OffsetDateTime getReponseLe() {
		return reponseLe;
	}

	public String getTexteRefus() {
		return texteRefus;
	}

	public Set<GarantieAssurance> getGarantiesManquantes() {
		return garantiesManquantes;
	}

	public OffsetDateTime getConfirmeLe() {
		return confirmeLe;
	}

}
