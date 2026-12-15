package com.example.compteunique.livreta;

import java.time.OffsetDateTime;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

// CU-34 : Livret A ouvert à la signature de sa convention (table créée par db/migration/V46__signature_livret_a.sql).
// Le versement initial, débité du compte courant, devient son solde.
@Entity
@Table(name = "livret_a")
public class LivretA {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 20, unique = true, updatable = false)
	private String numero;

	@Column(name = "customer_id", nullable = false, unique = true, updatable = false)
	private UUID customerId;

	@Column(name = "demande_id", nullable = false, unique = true, updatable = false)
	private Long demandeId;

	@Column(name = "compte_debit_id", nullable = false, updatable = false)
	private Long compteDebitId;

	@Column(name = "solde_centimes", nullable = false)
	private long soldeCentimes;

	@Column(name = "convention_version", nullable = false, length = 20, updatable = false)
	private String conventionVersion;

	@Column(name = "convention_empreinte", nullable = false, length = 64, updatable = false)
	private String conventionEmpreinte;

	@Column(name = "ouvert_le", nullable = false, updatable = false)
	private OffsetDateTime ouvertLe;

	// CU-37 (V53) : dernière mise à jour du solde, affichée avec lui.
	@Column(name = "solde_mis_a_jour_le", nullable = false)
	private OffsetDateTime soldeMisAJourLe;

	protected LivretA() {
	}

	/** Livret A ouvert avec le versement initial comme solde, et la convention signée (version et empreinte). */
	LivretA(String numero, DemandeLivretA demande, Long compteDebitId, long versementCentimes,
			OffsetDateTime ouvertLe) {
		this.numero = numero;
		this.customerId = demande.getCustomerId();
		this.demandeId = demande.getId();
		this.compteDebitId = compteDebitId;
		this.soldeCentimes = versementCentimes;
		this.conventionVersion = ConventionLivretA.VERSION;
		this.conventionEmpreinte = ConventionLivretA.EMPREINTE;
		this.ouvertLe = ouvertLe;
		this.soldeMisAJourLe = ouvertLe;
	}

	/** CU-41 : virement exceptionnel crédité ; le solde et sa date de mise à jour changent. */
	void crediter(long montantCentimes, OffsetDateTime le) {
		soldeCentimes += montantCentimes;
		soldeMisAJourLe = le;
	}

	public Long getId() {
		return id;
	}

	public String getNumero() {
		return numero;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public Long getDemandeId() {
		return demandeId;
	}

	public Long getCompteDebitId() {
		return compteDebitId;
	}

	public long getSoldeCentimes() {
		return soldeCentimes;
	}

	public String getConventionVersion() {
		return conventionVersion;
	}

	public String getConventionEmpreinte() {
		return conventionEmpreinte;
	}

	public OffsetDateTime getOuvertLe() {
		return ouvertLe;
	}

	public OffsetDateTime getSoldeMisAJourLe() {
		return soldeMisAJourLe;
	}

}
