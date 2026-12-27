package com.example.compteunique.virement;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.example.compteunique.beneficiaire.Beneficiaire;
import com.example.compteunique.virement.SeuilAtteint.Seuil;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** CU-707 : gros virement bloqué jusqu'à l'accord du conseiller (V86). Rien n'est débité tant qu'il n'est pas signé. */
@Entity
@Table(name = "demande_virement")
@SuppressWarnings("PMD.TooManyFields") // une colonne par information demandée par CU-707
public class DemandeVirement {

	static final int MOTIF_MAX = 300;

	/** EXECUTE : autorisation utilisée, elle ne peut plus servir. */
	public enum Statut {
		BLOQUE, AUTORISE, REFUSE, ANNULE, EXECUTE
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private UUID cle;

	@Column(name = "customer_id", nullable = false, updatable = false)
	private UUID customerId;

	@Column(name = "compte_id", nullable = false, updatable = false)
	private Long compteId;

	@Column(name = "beneficiaire_id", nullable = false, updatable = false)
	private Long beneficiaireId;

	@Column(name = "nom_beneficiaire", nullable = false, length = Beneficiaire.NOM_MAX, updatable = false)
	private String nomBeneficiaire;

	@Column(name = "iban_beneficiaire", nullable = false, length = 34, updatable = false)
	private String ibanBeneficiaire;

	@Column(name = "montant_centimes", nullable = false, updatable = false)
	private long montantCentimes;

	@Column(nullable = false, length = Virement.LIBELLE_MAX, updatable = false)
	private String libelle;

	@Column(nullable = false, length = MOTIF_MAX, updatable = false)
	private String motif;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10, updatable = false)
	private Seuil seuil;

	@Column(name = "total_centimes", nullable = false, updatable = false)
	private long totalCentimes;

	@Column(name = "seuil_centimes", nullable = false, updatable = false)
	private long seuilCentimes;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	private Statut statut = Statut.BLOQUE;

	@Column(nullable = false, length = 100)
	private String conseiller;

	@Column(nullable = false)
	private OffsetDateTime echeance;

	@Column(name = "justificatif_ouvert_le")
	private OffsetDateTime justificatifOuvertLe;

	@Column(name = "decide_par", length = 100)
	private String decidePar;

	@Column(name = "decide_le")
	private OffsetDateTime decideLe;

	@Column(name = "motif_decision", length = MOTIF_MAX)
	private String motifDecision;

	@Column(name = "annule_le")
	private OffsetDateTime annuleLe;

	@Column(name = "codes_faux", nullable = false)
	private int codesFaux;

	@Column(name = "codes_bloques_jusqu_au")
	private OffsetDateTime codesBloquesJusquAu;

	@Column(name = "cree_le", nullable = false, updatable = false)
	private OffsetDateTime creeLe;

	protected DemandeVirement() {
	}

	DemandeVirement(UUID cle, VirementService.Saisie saisie, String motif, SeuilAtteint atteint, String conseiller,
			OffsetDateTime echeance, OffsetDateTime creeLe) {
		this.cle = cle;
		this.customerId = saisie.compte().getCustomerId();
		this.compteId = saisie.compte().getId();
		this.beneficiaireId = saisie.beneficiaire().getId();
		this.nomBeneficiaire = saisie.beneficiaire().getNomVerifie();
		this.ibanBeneficiaire = saisie.beneficiaire().getIban();
		this.montantCentimes = saisie.centimes();
		this.libelle = saisie.libelle();
		this.motif = motif;
		this.seuil = atteint.getSeuil();
		this.totalCentimes = atteint.getTotalCentimes();
		this.seuilCentimes = atteint.getSeuilCentimes();
		this.conseiller = conseiller;
		this.echeance = echeance;
		this.creeLe = creeLe;
	}

	void justificatifOuvert(OffsetDateTime le) {
		this.justificatifOuvertLe = le;
	}

	void decider(boolean accord, String motifRetenu, OffsetDateTime le) {
		this.statut = accord ? Statut.AUTORISE : Statut.REFUSE;
		this.decidePar = conseiller;
		this.motifDecision = motifRetenu;
		this.decideLe = le;
	}

	void annuler(OffsetDateTime le) {
		this.statut = Statut.ANNULE;
		this.annuleLe = le;
	}

	/** Le nouveau conseiller doit ouvrir lui-même le justificatif. */
	void confierA(String nouveauConseiller, OffsetDateTime nouvelleEcheance) {
		this.conseiller = nouveauConseiller;
		this.echeance = nouvelleEcheance;
		this.justificatifOuvertLe = null;
	}

	void executer() {
		this.statut = Statut.EXECUTE;
	}

	void codeFaux() {
		codesFaux++;
	}

	/** Trois codes faux : l'autorisation reste, mais pas de nouveau code avant cette date. */
	void bloquerCodes(OffsetDateTime jusquAu) {
		this.codesFaux = 0;
		this.codesBloquesJusquAu = jusquAu;
	}

	boolean codesBloques(OffsetDateTime maintenant) {
		return codesBloquesJusquAu != null && maintenant.isBefore(codesBloquesJusquAu);
	}

	public Long getId() {
		return id;
	}

	UUID getCle() {
		return cle;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public Long getBeneficiaireId() {
		return beneficiaireId;
	}

	public String getNomBeneficiaire() {
		return nomBeneficiaire;
	}

	public String getIbanBeneficiaire() {
		return ibanBeneficiaire;
	}

	public long getMontantCentimes() {
		return montantCentimes;
	}

	public String getLibelle() {
		return libelle;
	}

	public String getMotif() {
		return motif;
	}

	public Seuil getSeuil() {
		return seuil;
	}

	public long getTotalCentimes() {
		return totalCentimes;
	}

	public long getSeuilCentimes() {
		return seuilCentimes;
	}

	public Statut getStatut() {
		return statut;
	}

	public String getConseiller() {
		return conseiller;
	}

	public OffsetDateTime getEcheance() {
		return echeance;
	}

	public OffsetDateTime getJustificatifOuvertLe() {
		return justificatifOuvertLe;
	}

	public String getDecidePar() {
		return decidePar;
	}

	public OffsetDateTime getDecideLe() {
		return decideLe;
	}

	public String getMotifDecision() {
		return motifDecision;
	}

	public int getCodesFaux() {
		return codesFaux;
	}

	public OffsetDateTime getCodesBloquesJusquAu() {
		return codesBloquesJusquAu;
	}

	public OffsetDateTime getCreeLe() {
		return creeLe;
	}

}
