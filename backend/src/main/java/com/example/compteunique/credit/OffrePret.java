package com.example.compteunique.credit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-368 : offre de prêt d'une demande acceptée (V64), conditions figées à la préparation. ENVOYEE (valable jusqu'à
// expire_le) ou BLOQUEE (TAEG au-dessus du taux d'usure : rien n'est envoyé).
@Entity
@Table(schema = "credit", name = "offre_pret")
public class OffrePret {

	static final String ENVOYEE = "ENVOYEE";
	static final String BLOQUEE = "BLOQUEE";
	static final String ACCEPTEE = "ACCEPTEE";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "demande_id", nullable = false, unique = true, updatable = false)
	private Long demandeId;

	@Column(name = "customer_id", nullable = false, updatable = false)
	private UUID customerId;

	@Column(nullable = false, precision = 12, scale = 2, updatable = false)
	private BigDecimal montant;

	@Column(name = "duree_mois", nullable = false, updatable = false)
	private int dureeMois;

	@Column(name = "taux_nominal", nullable = false, precision = 5, scale = 2, updatable = false)
	private BigDecimal tauxNominal;

	@Column(name = "taux_assurance", nullable = false, precision = 5, scale = 2, updatable = false)
	private BigDecimal tauxAssurance;

	@Column(nullable = false, precision = 12, scale = 2, updatable = false)
	private BigDecimal mensualite;

	@Column(nullable = false, precision = 5, scale = 2, updatable = false)
	private BigDecimal taeg;

	@Column(name = "cout_total", nullable = false, precision = 12, scale = 2, updatable = false)
	private BigDecimal coutTotal;

	@Column(name = "taux_usure", nullable = false, precision = 5, scale = 2, updatable = false)
	private BigDecimal tauxUsure;

	@Column(nullable = false, length = 20)
	private String statut;

	@Column(nullable = false, length = 30, updatable = false)
	private String version;

	@Column(name = "preparee_le", nullable = false, updatable = false)
	private OffsetDateTime prepareeLe;

	@Column(name = "envoyee_le")
	private OffsetDateTime envoyeeLe;

	@Column(name = "expire_le")
	private OffsetDateTime expireLe;

	// CU-369 (V66) : signature par code SMS (empreinte seulement, jamais le code).
	@Column(name = "code_hache", length = 100)
	private String codeHache;

	@Column(name = "code_envoye_le")
	private OffsetDateTime codeEnvoyeLe;

	@Column(name = "codes_faux", nullable = false)
	private int codesFaux;

	@Column(name = "bloquee_jusqu_au")
	private OffsetDateTime bloqueeJusquAu;

	@Column(name = "acceptee_le")
	private OffsetDateTime accepteeLe;

	protected OffrePret() {
	}

	/** CU-369 : vrai pendant le blocage de 30 minutes qui suit le 3e code erroné. */
	boolean estBloqueeSignature(OffsetDateTime maintenant) {
		return bloqueeJusquAu != null && maintenant.isBefore(bloqueeJusquAu);
	}

	/** CU-369 : nouveau code envoyé ; un blocage terminé remet le compteur de codes erronés à zéro. */
	void codeEnvoye(String empreinte, OffsetDateTime le) {
		if (bloqueeJusquAu != null) {
			bloqueeJusquAu = null;
			codesFaux = 0;
		}
		codeHache = empreinte;
		codeEnvoyeLe = le;
	}

	void codeExpire() {
		codeHache = null;
		codeEnvoyeLe = null;
	}

	void codeFaux() {
		codesFaux++;
	}

	/** CU-369 : 3e code erroné, le code est annulé et la signature bloquée pour la durée donnée. */
	void bloquer(OffsetDateTime maintenant, java.time.Duration duree) {
		codesFaux++;
		codeExpire();
		bloqueeJusquAu = maintenant.plus(duree);
	}

	/** CU-369 : bon code, offre acceptée. */
	void accepter(OffsetDateTime le) {
		codeExpire();
		statut = ACCEPTEE;
		accepteeLe = le;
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

	public OffsetDateTime getAccepteeLe() {
		return accepteeLe;
	}

	/** Offre préparée depuis la demande et sa simulation ; envoyee() ou bloquee() ensuite. */
	OffrePret(DemandeCredit demande, SimulationCredit simulation, BigDecimal tauxUsure, OffsetDateTime prepareeLe) {
		this.demandeId = demande.getId();
		this.customerId = simulation.getCustomerId();
		this.montant = demande.getMontant();
		this.dureeMois = demande.getDureeMois();
		this.tauxNominal = simulation.getTauxNominalPct();
		this.tauxAssurance = simulation.getTauxAssurancePct();
		this.mensualite = simulation.getMensualite();
		this.taeg = simulation.getTaegPct();
		this.coutTotal = simulation.getCoutTotal();
		this.tauxUsure = tauxUsure;
		this.version = OffrePretTexte.VERSION;
		this.prepareeLe = prepareeLe;
		this.statut = BLOQUEE;
	}

	void envoyer(OffsetDateTime le, OffsetDateTime expire) {
		statut = ENVOYEE;
		envoyeeLe = le;
		expireLe = expire;
	}

	/** Critère 3 : envoyée il y a plus de 15 jours (expire_le dépassé). */
	boolean estExpiree(OffsetDateTime maintenant) {
		return ENVOYEE.equals(statut) && maintenant.isAfter(expireLe);
	}

	public Long getId() {
		return id;
	}

	public Long getDemandeId() {
		return demandeId;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public BigDecimal getMontant() {
		return montant;
	}

	public int getDureeMois() {
		return dureeMois;
	}

	public BigDecimal getTauxNominal() {
		return tauxNominal;
	}

	public BigDecimal getTauxAssurance() {
		return tauxAssurance;
	}

	public BigDecimal getMensualite() {
		return mensualite;
	}

	public BigDecimal getTaeg() {
		return taeg;
	}

	public BigDecimal getCoutTotal() {
		return coutTotal;
	}

	public BigDecimal getMontantTotalDu() {
		return montant.add(coutTotal);
	}

	public BigDecimal getTauxUsure() {
		return tauxUsure;
	}

	public String getStatut() {
		return statut;
	}

	public String getVersion() {
		return version;
	}

	public OffsetDateTime getPrepareeLe() {
		return prepareeLe;
	}

	public OffsetDateTime getEnvoyeeLe() {
		return envoyeeLe;
	}

	public OffsetDateTime getExpireLe() {
		return expireLe;
	}

}
