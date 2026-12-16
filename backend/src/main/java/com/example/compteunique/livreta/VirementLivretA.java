package com.example.compteunique.livreta;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-41 (US-30) : virement exceptionnel du compte courant vers le Livret A (db/migration/V61__virement_livret_a.sql).
// Préparé avec un code SMS (EN_ATTENTE), puis EFFECTUE au bon code, ou ANNULE (nouveau virement, 3e code erroné).
@Entity
@Table(name = "virement_livret_a")
public class VirementLivretA {

	static final String EN_ATTENTE = "EN_ATTENTE";
	static final String EFFECTUE = "EFFECTUE";
	static final String ANNULE = "ANNULE";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "livret_a_id", nullable = false, updatable = false)
	private Long livretAId;

	@Column(name = "customer_id", nullable = false, updatable = false)
	private UUID customerId;

	@Column(name = "compte_debit_id", nullable = false, updatable = false)
	private Long compteDebitId;

	@Column(name = "montant_centimes", nullable = false, updatable = false)
	private long montantCentimes;

	@Column(nullable = false, length = 20)
	private String statut;

	@Column(name = "code_hache", length = 100)
	private String codeHache;

	@Column(name = "code_envoye_le")
	private OffsetDateTime codeEnvoyeLe;

	@Column(name = "codes_faux", nullable = false)
	private int codesFaux;

	@Column(name = "bloque_jusqu_au")
	private OffsetDateTime bloqueJusquAu;

	@Column(name = "prepare_le", nullable = false, updatable = false)
	private OffsetDateTime prepareLe;

	@Column(name = "effectue_le")
	private OffsetDateTime effectueLe;

	protected VirementLivretA() {
	}

	VirementLivretA(LivretA livret, Long compteDebitId, long montantCentimes, OffsetDateTime prepareLe) {
		this.livretAId = livret.getId();
		this.customerId = livret.getCustomerId();
		this.compteDebitId = compteDebitId;
		this.montantCentimes = montantCentimes;
		this.statut = EN_ATTENTE;
		this.prepareLe = prepareLe;
	}

	boolean enAttente() {
		return EN_ATTENTE.equals(statut);
	}

	boolean estEffectue() {
		return EFFECTUE.equals(statut);
	}

	/** Vrai pendant le blocage de 30 minutes qui suit le 3e code erroné. */
	boolean estBloque(OffsetDateTime maintenant) {
		return bloqueJusquAu != null && maintenant.isBefore(bloqueJusquAu);
	}

	void codeEnvoye(String empreinte, OffsetDateTime le) {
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

	/** 3e code erroné : le virement est annulé et les virements bloqués pour la durée donnée. */
	void bloquer(OffsetDateTime maintenant, Duration duree) {
		codesFaux++;
		codeExpire();
		statut = ANNULE;
		bloqueJusquAu = maintenant.plus(duree);
	}

	/** Remplacé par un nouveau virement. */
	void annuler() {
		codeExpire();
		statut = ANNULE;
	}

	void effectuer(OffsetDateTime le) {
		codeExpire();
		statut = EFFECTUE;
		effectueLe = le;
	}

	public Long getId() {
		return id;
	}

	public Long getLivretAId() {
		return livretAId;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public Long getCompteDebitId() {
		return compteDebitId;
	}

	public long getMontantCentimes() {
		return montantCentimes;
	}

	public String getStatut() {
		return statut;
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

	public OffsetDateTime getBloqueJusquAu() {
		return bloqueJusquAu;
	}

	public OffsetDateTime getPrepareLe() {
		return prepareLe;
	}

	public OffsetDateTime getEffectueLe() {
		return effectueLe;
	}

}
